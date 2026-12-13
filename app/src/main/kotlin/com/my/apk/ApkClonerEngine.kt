package com.my.apk

import android.content.Context
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.Inflater

internal object ApkClonerEngine {

    private const val IO_BUFFER_SIZE = 64 * 1024
    private const val CHUNK_SIZE_BYTES = 1024 * 1024
    private const val APK_SIG_BLOCK_V2_ID = 0x7109871a
    private const val SIG_RSA_PKCS1_V15_SHA256 = 0x0103
    private val APK_SIG_BLOCK_MAGIC = "APK Sig Block 42".toByteArray(StandardCharsets.US_ASCII)

    private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    private const val CHUNK_AXML_FILE = 0x0003
    private const val CHUNK_STRING_POOL = 0x0001
    private const val CHUNK_XML_START_ELEMENT = 0x0102
    private const val TYPE_STRING = 0x03
    private const val UTF8_FLAG = 0x00000100
    private const val SORTED_FLAG = 0x00000001

    private const val ZIP_STORED = 0
    private const val ZIP_DEFLATED = 8
    private const val FLAG_DATA_DESCRIPTOR = 0x0008
    private const val ALIGN_SO_BYTES = 16384
    private const val ALIGN_STORED_BYTES = 4

    data class CloneResult(
        val apkFile: File,
        val packageName: String,
        val appLabel: String
    )

    private data class ZipCdEntry(
        val versionMadeBy: Int,
        val versionNeeded: Int,
        val flags: Int,
        val method: Int,
        val modTime: Int,
        val modDate: Int,
        val crc: Long,
        val compressedSize: Long,
        val uncompressedSize: Long,
        val nameBytes: ByteArray,
        val name: String,
        val srcLocalHeaderOffset: Long
    )

    private data class OutputZipRecord(
        val versionMadeBy: Int,
        val versionNeeded: Int,
        val flags: Int,
        val method: Int,
        val modTime: Int,
        val modDate: Int,
        val crc: Long,
        val compressedSize: Long,
        val uncompressedSize: Long,
        val nameBytes: ByteArray,
        val localHeaderOffset: Long
    )

    fun cloneCurrentApkForMetaCreate(
        context: Context,
        onProgress: ((String) -> Unit)? = null
    ): CloneResult {
        val sourcePath = context.applicationInfo.sourceDir
        val sourceApk = File(sourcePath)
        require(sourceApk.exists() && sourceApk.isFile) {
            "Source APK পাওয়া যায়নি।"
        }

        val cloneDir = File(context.cacheDir, "clones").apply { mkdirs() }
        pruneOldClones(cloneDir, keepCount = 2)

        var newPkg = CloneModeHelper.generateRandomPackageName()
        while (newPkg == context.packageName || newPkg in CloneModeHelper.BASE_PACKAGE_NAMES) {
            newPkg = CloneModeHelper.generateRandomPackageName()
        }
        val shortTag = CloneModeHelper.shortCloneTag(newPkg)
        val appLabel = "META CREATE $shortTag"
        val outApk = File(cloneDir, "meta_create_${shortTag.lowercase()}.apk")
        if (outApk.exists()) outApk.delete()

        return cloneApkFile(
            sourceApk = sourceApk,
            outApk = outApk,
            newPackageName = newPkg,
            newAppLabel = appLabel,
            onProgress = onProgress
        )
    }

    internal fun cloneApkFile(
        sourceApk: File,
        outApk: File,
        newPackageName: String,
        newAppLabel: String,
        onProgress: ((String) -> Unit)? = null
    ): CloneResult {
        val tempUnsigned = File(
            outApk.parentFile ?: sourceApk.parentFile,
            ".unsigned_${System.nanoTime()}.apk"
        )
        try {
            onProgress?.invoke("Manifest ও APK স্ট্রাকচার প্রস্তুত হচ্ছে...")
            rebuildUnsignedAlignedApk(
                sourceApk = sourceApk,
                tempUnsignedApk = tempUnsigned,
                newPackageName = newPackageName,
                newAppLabel = newAppLabel,
                onProgress = onProgress
            )

            onProgress?.invoke("APK v2 Signature তৈরি হচ্ছে...")
            val keyPair = KeyPairGenerator.getInstance("RSA").apply {
                initialize(2048, SecureRandom())
            }.generateKeyPair()
            val certDer = buildSelfSignedX509CertDer(keyPair, "CN=$newAppLabel")
            // Validate DER structure on JVM/Android before signing
            CertificateFactory.getInstance("X.509").generateCertificate(certDer.inputStream())

            signApkV2(
                unsignedApk = tempUnsigned,
                signedApk = outApk,
                keyPair = keyPair,
                certDer = certDer
            )
            return CloneResult(
                apkFile = outApk,
                packageName = newPackageName,
                appLabel = newAppLabel
            )
        } finally {
            try {
                if (tempUnsigned.exists()) tempUnsigned.delete()
            } catch (_: Exception) {
            }
        }
    }

    private fun pruneOldClones(cloneDir: File, keepCount: Int) {
        try {
            val files = cloneDir.listFiles { f -> f.isFile && f.name.endsWith(".apk") }
                ?.sortedByDescending { it.lastModified() }
                ?: return
            for (i in keepCount until files.size) {
                files[i].delete()
            }
        } catch (_: Exception) {
        }
    }

    private fun rebuildUnsignedAlignedApk(
        sourceApk: File,
        tempUnsignedApk: File,
        newPackageName: String,
        newAppLabel: String,
        onProgress: ((String) -> Unit)?
    ) {
        RandomAccessFile(sourceApk, "r").use { raf ->
            val entries = readCentralDirectory(raf)
            val outputRecords = ArrayList<OutputZipRecord>(entries.size)
            val copyBuf = ByteArray(IO_BUFFER_SIZE)

            BufferedOutputStream(FileOutputStream(tempUnsignedApk), IO_BUFFER_SIZE).use { out ->
                var currentOffset = 0L

                for (entry in entries) {
                    if (shouldSkipSignatureEntry(entry.name)) continue

                    val cleanFlags = entry.flags and FLAG_DATA_DESCRIPTOR.inv()
                    if (entry.name == "AndroidManifest.xml") {
                        val rawManifest = readDecompressedEntryBytes(raf, entry)
                        val patchedManifest = patchBinaryManifest(
                            axmlBytes = rawManifest,
                            newPackageName = newPackageName,
                            newAppLabel = newAppLabel
                        )
                        val crcVal = CRC32().apply { update(patchedManifest) }.value
                        val compressed = deflateRaw(patchedManifest)
                        val useStored = compressed.size >= patchedManifest.size
                        val payload = if (useStored) patchedManifest else compressed
                        val outMethod = if (useStored) ZIP_STORED else ZIP_DEFLATED
                        val extraLen = if (useStored) {
                            computeAlignPadding(currentOffset + 30 + entry.nameBytes.size, ALIGN_STORED_BYTES)
                        } else {
                            0
                        }

                        val localOffset = currentOffset
                        writeLocalFileHeader(
                            out = out,
                            versionNeeded = entry.versionNeeded.coerceAtLeast(20),
                            flags = cleanFlags,
                            method = outMethod,
                            modTime = entry.modTime,
                            modDate = entry.modDate,
                            crc = crcVal,
                            compressedSize = payload.size.toLong(),
                            uncompressedSize = patchedManifest.size.toLong(),
                            nameBytes = entry.nameBytes,
                            extraPadLen = extraLen
                        )
                        out.write(payload)
                        currentOffset += 30L + entry.nameBytes.size + extraLen + payload.size

                        outputRecords.add(
                            OutputZipRecord(
                                versionMadeBy = entry.versionMadeBy,
                                versionNeeded = entry.versionNeeded.coerceAtLeast(20),
                                flags = cleanFlags,
                                method = outMethod,
                                modTime = entry.modTime,
                                modDate = entry.modDate,
                                crc = crcVal,
                                compressedSize = payload.size.toLong(),
                                uncompressedSize = patchedManifest.size.toLong(),
                                nameBytes = entry.nameBytes,
                                localHeaderOffset = localOffset
                            )
                        )
                    } else {
                        val align = when {
                            entry.method == ZIP_STORED && entry.name.endsWith(".so", ignoreCase = true) -> ALIGN_SO_BYTES
                            entry.method == ZIP_STORED -> ALIGN_STORED_BYTES
                            else -> 1
                        }
                        val extraLen = if (align > 1) {
                            computeAlignPadding(currentOffset + 30 + entry.nameBytes.size, align)
                        } else {
                            0
                        }
                        val localOffset = currentOffset
                        writeLocalFileHeader(
                            out = out,
                            versionNeeded = entry.versionNeeded,
                            flags = cleanFlags,
                            method = entry.method,
                            modTime = entry.modTime,
                            modDate = entry.modDate,
                            crc = entry.crc,
                            compressedSize = entry.compressedSize,
                            uncompressedSize = entry.uncompressedSize,
                            nameBytes = entry.nameBytes,
                            extraPadLen = extraLen
                        )

                        val srcDataOffset = resolveLocalDataOffset(raf, entry.srcLocalHeaderOffset)
                        raf.seek(srcDataOffset)
                        var remaining = entry.compressedSize
                        while (remaining > 0L) {
                            val toRead = minOf(remaining, copyBuf.size.toLong()).toInt()
                            raf.readFully(copyBuf, 0, toRead)
                            out.write(copyBuf, 0, toRead)
                            remaining -= toRead
                        }

                        currentOffset += 30L + entry.nameBytes.size + extraLen + entry.compressedSize
                        outputRecords.add(
                            OutputZipRecord(
                                versionMadeBy = entry.versionMadeBy,
                                versionNeeded = entry.versionNeeded,
                                flags = cleanFlags,
                                method = entry.method,
                                modTime = entry.modTime,
                                modDate = entry.modDate,
                                crc = entry.crc,
                                compressedSize = entry.compressedSize,
                                uncompressedSize = entry.uncompressedSize,
                                nameBytes = entry.nameBytes,
                                localHeaderOffset = localOffset
                            )
                        )
                    }
                }

                onProgress?.invoke("ZIP ইনডেক্স সংরক্ষণ হচ্ছে...")
                val cdOffset = currentOffset
                val cdBytes = buildCentralDirectoryBytes(outputRecords)
                out.write(cdBytes)
                val eocdBytes = buildEocdBytes(
                    entryCount = outputRecords.size,
                    cdSize = cdBytes.size.toLong(),
                    cdOffset = cdOffset
                )
                out.write(eocdBytes)
                out.flush()
            }
        }
    }

    private fun shouldSkipSignatureEntry(name: String): Boolean {
        if (!name.startsWith("META-INF/", ignoreCase = true)) return false
        val upper = name.uppercase()
        return upper == "META-INF/MANIFEST.MF" ||
            upper.endsWith(".SF") ||
            upper.endsWith(".RSA") ||
            upper.endsWith(".DSA") ||
            upper.endsWith(".EC")
    }

    private fun computeAlignPadding(unpaddedDataStart: Long, align: Int): Int {
        val rem = (unpaddedDataStart % align).toInt()
        return if (rem == 0) 0 else (align - rem)
    }

    private fun readCentralDirectory(raf: RandomAccessFile): List<ZipCdEntry> {
        val len = raf.length()
        require(len >= 22L) { "অবৈধ APK ফাইল।" }
        val maxSearch = minOf(len, 65558L).toInt()
        val tailStart = len - maxSearch
        val tail = ByteArray(maxSearch)
        raf.seek(tailStart)
        raf.readFully(tail)

        var eocdLocal = -1
        for (i in (maxSearch - 22) downTo 0) {
            if (tail[i] == 0x50.toByte() &&
                tail[i + 1] == 0x4b.toByte() &&
                tail[i + 2] == 0x05.toByte() &&
                tail[i + 3] == 0x06.toByte()
            ) {
                val commentLen = u16(tail, i + 20)
                if (i + 22 + commentLen == maxSearch) {
                    eocdLocal = i
                    break
                }
            }
        }
        require(eocdLocal >= 0) { "ZIP EOCD পাওয়া যায়নি।" }

        val entryCount = u16(tail, eocdLocal + 10)
        val cdSize = u32(tail, eocdLocal + 12).toInt()
        val cdOffset = u32(tail, eocdLocal + 16)
        val cdBuf = ByteArray(cdSize)
        raf.seek(cdOffset)
        raf.readFully(cdBuf)

        val list = ArrayList<ZipCdEntry>(entryCount)
        var pos = 0
        while (pos < cdBuf.size) {
            val sig = s32(cdBuf, pos)
            require(sig == 0x02014b50) { "অবৈধ Central Directory signature" }
            val versionMadeBy = u16(cdBuf, pos + 4)
            val versionNeeded = u16(cdBuf, pos + 6)
            val flags = u16(cdBuf, pos + 8)
            val method = u16(cdBuf, pos + 10)
            val modTime = u16(cdBuf, pos + 12)
            val modDate = u16(cdBuf, pos + 14)
            val crc = u32(cdBuf, pos + 16)
            val compSize = u32(cdBuf, pos + 20)
            val uncompSize = u32(cdBuf, pos + 24)
            val nameLen = u16(cdBuf, pos + 28)
            val extraLen = u16(cdBuf, pos + 30)
            val commentLen = u16(cdBuf, pos + 32)
            val localHeaderOff = u32(cdBuf, pos + 42)
            val nameBytes = cdBuf.copyOfRange(pos + 46, pos + 46 + nameLen)
            val name = String(nameBytes, StandardCharsets.UTF_8)
            list.add(
                ZipCdEntry(
                    versionMadeBy = versionMadeBy,
                    versionNeeded = versionNeeded,
                    flags = flags,
                    method = method,
                    modTime = modTime,
                    modDate = modDate,
                    crc = crc,
                    compressedSize = compSize,
                    uncompressedSize = uncompSize,
                    nameBytes = nameBytes,
                    name = name,
                    srcLocalHeaderOffset = localHeaderOff
                )
            )
            pos += 46 + nameLen + extraLen + commentLen
        }
        return list
    }

    private fun resolveLocalDataOffset(raf: RandomAccessFile, localHeaderOffset: Long): Long {
        val hdr = ByteArray(30)
        raf.seek(localHeaderOffset)
        raf.readFully(hdr)
        require(s32(hdr, 0) == 0x04034b50) { "অবৈধ Local File Header" }
        val nameLen = u16(hdr, 26)
        val extraLen = u16(hdr, 28)
        return localHeaderOffset + 30L + nameLen + extraLen
    }

    private fun readDecompressedEntryBytes(raf: RandomAccessFile, entry: ZipCdEntry): ByteArray {
        val dataOff = resolveLocalDataOffset(raf, entry.srcLocalHeaderOffset)
        val raw = ByteArray(entry.compressedSize.toInt())
        raf.seek(dataOff)
        raf.readFully(raw)
        if (entry.method == ZIP_STORED) return raw
        require(entry.method == ZIP_DEFLATED) { "Unsupported compression method: ${entry.method}" }
        val inflater = Inflater(true)
        try {
            inflater.setInput(raw)
            val out = ByteArray(entry.uncompressedSize.toInt())
            var offset = 0
            while (!inflater.finished() && offset < out.size) {
                val read = inflater.inflate(out, offset, out.size - offset)
                if (read == 0) {
                    if (inflater.needsInput()) break
                    if (inflater.needsDictionary()) error("Dictionary needed")
                }
                offset += read
            }
            return if (offset == out.size) out else out.copyOf(offset)
        } finally {
            inflater.end()
        }
    }

    private fun deflateRaw(data: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        try {
            deflater.setInput(data)
            deflater.finish()
            val out = ByteArrayOutputStream(data.size)
            val buf = ByteArray(8192)
            while (!deflater.finished()) {
                val count = deflater.deflate(buf)
                if (count > 0) out.write(buf, 0, count)
            }
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun writeLocalFileHeader(
        out: BufferedOutputStream,
        versionNeeded: Int,
        flags: Int,
        method: Int,
        modTime: Int,
        modDate: Int,
        crc: Long,
        compressedSize: Long,
        uncompressedSize: Long,
        nameBytes: ByteArray,
        extraPadLen: Int
    ) {
        val buf = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(0x04034b50)
        buf.putShort(versionNeeded.toShort())
        buf.putShort(flags.toShort())
        buf.putShort(method.toShort())
        buf.putShort(modTime.toShort())
        buf.putShort(modDate.toShort())
        buf.putInt(crc.toInt())
        buf.putInt(compressedSize.toInt())
        buf.putInt(uncompressedSize.toInt())
        buf.putShort(nameBytes.size.toShort())
        buf.putShort(extraPadLen.toShort())
        out.write(buf.array())
        out.write(nameBytes)
        if (extraPadLen > 0) {
            out.write(ByteArray(extraPadLen))
        }
    }

    private fun buildCentralDirectoryBytes(records: List<OutputZipRecord>): ByteArray {
        val baos = ByteArrayOutputStream(records.size * 96)
        val hdr = ByteBuffer.allocate(46).order(ByteOrder.LITTLE_ENDIAN)
        for (rec in records) {
            hdr.clear()
            hdr.putInt(0x02014b50)
            hdr.putShort(rec.versionMadeBy.toShort())
            hdr.putShort(rec.versionNeeded.toShort())
            hdr.putShort(rec.flags.toShort())
            hdr.putShort(rec.method.toShort())
            hdr.putShort(rec.modTime.toShort())
            hdr.putShort(rec.modDate.toShort())
            hdr.putInt(rec.crc.toInt())
            hdr.putInt(rec.compressedSize.toInt())
            hdr.putInt(rec.uncompressedSize.toInt())
            hdr.putShort(rec.nameBytes.size.toShort())
            hdr.putShort(0) // extra len
            hdr.putShort(0) // comment len
            hdr.putShort(0) // disk start
            hdr.putShort(0) // internal attrs
            hdr.putInt(0)   // external attrs
            hdr.putInt(rec.localHeaderOffset.toInt())
            baos.write(hdr.array())
            baos.write(rec.nameBytes)
        }
        return baos.toByteArray()
    }

    private fun buildEocdBytes(entryCount: Int, cdSize: Long, cdOffset: Long): ByteArray {
        val buf = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(0x06054b50)
        buf.putShort(0) // disk num
        buf.putShort(0) // cd start disk
        buf.putShort(entryCount.toShort())
        buf.putShort(entryCount.toShort())
        buf.putInt(cdSize.toInt())
        buf.putInt(cdOffset.toInt())
        buf.putShort(0) // comment len
        return buf.array()
    }

    // -------------------------------------------------------------------------
    // Binary AXML Manifest Rewriter
    // -------------------------------------------------------------------------

    internal fun patchBinaryManifest(
        axmlBytes: ByteArray,
        newPackageName: String,
        newAppLabel: String
    ): ByteArray {
        val fileType = u16(axmlBytes, 0)
        require(fileType == CHUNK_AXML_FILE) { "Invalid AXML header type: $fileType" }

        val spStart = 8
        val spType = u16(axmlBytes, spStart)
        require(spType == CHUNK_STRING_POOL) { "Missing AXML StringPool chunk" }
        val spHeaderSize = u16(axmlBytes, spStart + 2)
        val spChunkSize = s32(axmlBytes, spStart + 4)
        val stringCount = s32(axmlBytes, spStart + 8)
        val styleCount = s32(axmlBytes, spStart + 12)
        val flags = s32(axmlBytes, spStart + 16)
        val stringsStart = s32(axmlBytes, spStart + 20)
        val stylesStart = s32(axmlBytes, spStart + 24)
        val isUtf8 = (flags and UTF8_FLAG) != 0

        val strings = ArrayList<String>(stringCount + 16)
        val offsetTableStart = spStart + spHeaderSize
        for (i in 0 until stringCount) {
            val strRelOff = s32(axmlBytes, offsetTableStart + i * 4)
            val absOff = spStart + stringsStart + strRelOff
            strings.add(if (isUtf8) readUtf8String(axmlBytes, absOff) else readUtf16String(axmlBytes, absOff))
        }

        val stylesData = if (styleCount > 0 && stylesStart > 0) {
            axmlBytes.copyOfRange(spStart + stylesStart, spStart + spChunkSize)
        } else {
            ByteArray(0)
        }
        val styleOffsetsBytes = if (styleCount > 0) {
            axmlBytes.copyOfRange(offsetTableStart + stringCount * 4, offsetTableStart + stringCount * 4 + styleCount * 4)
        } else {
            ByteArray(0)
        }

        val restChunks = axmlBytes.copyOfRange(spStart + spChunkSize, axmlBytes.size)
        val appendedIndexMap = HashMap<String, Int>()
        fun appendString(value: String): Int {
            appendedIndexMap[value]?.let { return it }
            val idx = strings.size
            strings.add(value)
            appendedIndexMap[value] = idx
            return idx
        }

        fun strAt(idx: Int): String? = if (idx in strings.indices) strings[idx] else null

        // Pass 1: discover current manifest package name
        var oldPackageName = CloneModeHelper.BASE_PACKAGE_NAME
        run {
            var p = 0
            while (p + 8 <= restChunks.size) {
                val cType = u16(restChunks, p)
                val cHdr = u16(restChunks, p + 2)
                val cSize = s32(restChunks, p + 4)
                if (cSize <= 0 || p + cSize > restChunks.size) break
                if (cType == CHUNK_XML_START_ELEMENT) {
                    val tagNs = s32(restChunks, p + 16)
                    val tagName = strAt(s32(restChunks, p + 20))
                    if (tagNs == -1 && tagName == "manifest") {
                        val attrStart = u16(restChunks, p + 24)
                        val attrSize = u16(restChunks, p + 26)
                        val attrCount = u16(restChunks, p + 28)
                        val attrsBase = p + cHdr + attrStart
                        for (a in 0 until attrCount) {
                            val ao = attrsBase + a * attrSize
                            val aNs = s32(restChunks, ao)
                            val aName = strAt(s32(restChunks, ao + 4))
                            if (aNs == -1 && aName == "package") {
                                val rawVal = strAt(s32(restChunks, ao + 8)) ?: strAt(s32(restChunks, ao + 16))
                                if (!rawVal.isNullOrBlank()) oldPackageName = rawVal
                                break
                            }
                        }
                        break
                    }
                }
                p += cSize
            }
        }

        val newPkgIdx = appendString(newPackageName)
        val newLabelIdx = appendString(newAppLabel)

        fun writeAttrStringValue(attrOffset: Int, strIdx: Int) {
            writeS32(restChunks, attrOffset + 8, strIdx)  // rawValue
            restChunks[attrOffset + 15] = TYPE_STRING.toByte()
            writeS32(restChunks, attrOffset + 16, strIdx) // data
        }

        // Pass 2: rewrite manifest package, application label, providers, permissions, and relative class names
        var p = 0
        while (p + 8 <= restChunks.size) {
            val cType = u16(restChunks, p)
            val cHdr = u16(restChunks, p + 2)
            val cSize = s32(restChunks, p + 4)
            if (cSize <= 0 || p + cSize > restChunks.size) break
            if (cType == CHUNK_XML_START_ELEMENT) {
                val tagNs = s32(restChunks, p + 16)
                val tagName = strAt(s32(restChunks, p + 20))
                val attrStart = u16(restChunks, p + 24)
                val attrSize = u16(restChunks, p + 26)
                val attrCount = u16(restChunks, p + 28)
                val attrsBase = p + cHdr + attrStart

                for (a in 0 until attrCount) {
                    val ao = attrsBase + a * attrSize
                    val aNs = strAt(s32(restChunks, ao))
                    val aName = strAt(s32(restChunks, ao + 4))
                    val curVal = strAt(s32(restChunks, ao + 8)) ?: strAt(s32(restChunks, ao + 16))

                    when {
                        tagNs == -1 && tagName == "manifest" && aNs == null && aName == "package" -> {
                            writeAttrStringValue(ao, newPkgIdx)
                        }
                        tagName == "application" && aNs == ANDROID_NS && aName == "label" -> {
                            writeAttrStringValue(ao, newLabelIdx)
                        }
                        (tagName == "application" ||
                            tagName == "activity" ||
                            tagName == "activity-alias" ||
                            tagName == "service" ||
                            tagName == "receiver" ||
                            tagName == "provider") && aNs == ANDROID_NS && aName == "name" -> {
                            if (curVal != null && curVal.startsWith(".")) {
                                val fullClassIdx = appendString("$oldPackageName$curVal")
                                writeAttrStringValue(ao, fullClassIdx)
                            }
                        }
                        tagName == "provider" && aNs == ANDROID_NS && aName == "authorities" && curVal != null -> {
                            val rewritten = curVal.split(';').joinToString(";") { token ->
                                when {
                                    token == oldPackageName -> newPackageName
                                    token.startsWith("$oldPackageName.") -> "$newPackageName.${token.removePrefix("$oldPackageName.")}"
                                    token.startsWith("${CloneModeHelper.BASE_PACKAGE_NAME}.") ->
                                        "$newPackageName.${token.removePrefix("${CloneModeHelper.BASE_PACKAGE_NAME}.")}"
                                    else -> token
                                }
                            }
                            if (rewritten != curVal) {
                                writeAttrStringValue(ao, appendString(rewritten))
                            }
                        }
                        (tagName == "permission" || tagName == "uses-permission") &&
                            aNs == ANDROID_NS && aName == "name" && curVal != null -> {
                            val rewritten = when {
                                curVal.startsWith("$oldPackageName.") ->
                                    "$newPackageName.${curVal.removePrefix("$oldPackageName.")}"
                                curVal.startsWith("${CloneModeHelper.BASE_PACKAGE_NAME}.") ->
                                    "$newPackageName.${curVal.removePrefix("${CloneModeHelper.BASE_PACKAGE_NAME}.")}"
                                else -> curVal
                            }
                            if (rewritten != curVal) {
                                writeAttrStringValue(ao, appendString(rewritten))
                            }
                        }
                    }
                }
            }
            p += cSize
        }

        // Rebuild StringPool chunk
        val strDataBaos = ByteArrayOutputStream()
        val newStringOffsets = IntArray(strings.size)
        for (i in strings.indices) {
            newStringOffsets[i] = strDataBaos.size()
            if (isUtf8) {
                writeUtf8PoolString(strDataBaos, strings[i])
            } else {
                writeUtf16PoolString(strDataBaos, strings[i])
            }
        }
        while (strDataBaos.size() % 4 != 0) {
            strDataBaos.write(0)
        }
        val strDataBytes = strDataBaos.toByteArray()

        val newSpHeaderSize = 28
        val newStringsStart = newSpHeaderSize + strings.size * 4 + styleOffsetsBytes.size
        val newStylesStart = if (styleCount > 0) newStringsStart + strDataBytes.size else 0
        val newSpChunkSize = newStringsStart + strDataBytes.size + stylesData.size
        val newFlags = flags and SORTED_FLAG.inv()

        val totalAxmlSize = 8 + newSpChunkSize + restChunks.size
        val out = ByteBuffer.allocate(totalAxmlSize).order(ByteOrder.LITTLE_ENDIAN)
        // AXML header
        out.putShort(CHUNK_AXML_FILE.toShort())
        out.putShort(8)
        out.putInt(totalAxmlSize)
        // StringPool header
        out.putShort(CHUNK_STRING_POOL.toShort())
        out.putShort(newSpHeaderSize.toShort())
        out.putInt(newSpChunkSize)
        out.putInt(strings.size)
        out.putInt(styleCount)
        out.putInt(newFlags)
        out.putInt(newStringsStart)
        out.putInt(newStylesStart)
        for (off in newStringOffsets) out.putInt(off)
        out.put(styleOffsetsBytes)
        out.put(strDataBytes)
        out.put(stylesData)
        out.put(restChunks)
        return out.array()
    }

    private fun readUtf8String(buf: ByteArray, offset: Int): String {
        var pos = offset
        // Skip UTF-16 length (1 or 2 bytes)
        val firstCharLen = buf[pos].toInt() and 0xFF
        pos += if ((firstCharLen and 0x80) != 0) 2 else 1
        // Read UTF-8 byte length (1 or 2 bytes)
        var byteLen = buf[pos].toInt() and 0xFF
        pos++
        if ((byteLen and 0x80) != 0) {
            val low = buf[pos].toInt() and 0xFF
            pos++
            byteLen = ((byteLen and 0x7F) shl 8) or low
        }
        return String(buf, pos, byteLen, StandardCharsets.UTF_8)
    }

    private fun readUtf16String(buf: ByteArray, offset: Int): String {
        var pos = offset
        var charLen = u16(buf, pos)
        pos += 2
        if ((charLen and 0x8000) != 0) {
            val low = u16(buf, pos)
            pos += 2
            charLen = ((charLen and 0x7FFF) shl 16) or low
        }
        return String(buf, pos, charLen * 2, StandardCharsets.UTF_16LE)
    }

    private fun writeUtf8PoolString(out: ByteArrayOutputStream, str: String) {
        val utf16Len = str.length
        val utf8Bytes = str.toByteArray(StandardCharsets.UTF_8)
        val utf8Len = utf8Bytes.size
        if (utf16Len >= 0x80) {
            out.write(0x80 or ((utf16Len ushr 8) and 0x7F))
            out.write(utf16Len and 0xFF)
        } else {
            out.write(utf16Len)
        }
        if (utf8Len >= 0x80) {
            out.write(0x80 or ((utf8Len ushr 8) and 0x7F))
            out.write(utf8Len and 0xFF)
        } else {
            out.write(utf8Len)
        }
        out.write(utf8Bytes)
        out.write(0)
    }

    private fun writeUtf16PoolString(out: ByteArrayOutputStream, str: String) {
        val len = str.length
        if (len >= 0x8000) {
            val hi = 0x8000 or ((len ushr 16) and 0x7FFF)
            val lo = len and 0xFFFF
            out.write(hi and 0xFF)
            out.write((hi ushr 8) and 0xFF)
            out.write(lo and 0xFF)
            out.write((lo ushr 8) and 0xFF)
        } else {
            out.write(len and 0xFF)
            out.write((len ushr 8) and 0xFF)
        }
        val bytes = str.toByteArray(StandardCharsets.UTF_16LE)
        out.write(bytes)
        out.write(0)
        out.write(0)
    }

    // -------------------------------------------------------------------------
    // Self-Signed X.509 v3 DER Builder + APK Signature Scheme v2 Signer
    // -------------------------------------------------------------------------

    private fun buildSelfSignedX509CertDer(keyPair: KeyPair, cn: String): ByteArray {
        val sha256WithRsaOid = derOid(byteArrayOf(0x2a, 0x86.toByte(), 0x48, 0x86.toByte(), 0xf7.toByte(), 0x0d, 0x01, 0x01, 0x0b))
        val sigAlgId = derSequence(sha256WithRsaOid + byteArrayOf(0x05, 0x00))

        val cnOid = derOid(byteArrayOf(0x55, 0x04, 0x03))
        val cnValue = derUtf8String(cn.removePrefix("CN=").take(48))
        val rdn = derSet(derSequence(cnOid + cnValue))
        val name = derSequence(rdn)

        val validity = derSequence(
            derUtcTime("240101000000Z") + derUtcTime("491231235959Z")
        )
        val serial = BigInteger(63, SecureRandom()).abs().add(BigInteger.ONE)
        val version = derTaggedExplicit(0, derInteger(BigInteger.valueOf(2)))

        val tbsCert = derSequence(
            version +
                derInteger(serial) +
                sigAlgId +
                name +
                validity +
                name +
                keyPair.public.encoded
        )

        val signatureBytes = signSha256WithRsa(keyPair.private, tbsCert)
        val bitString = derBitString(signatureBytes)
        return derSequence(tbsCert + sigAlgId + bitString)
    }

    private fun signSha256WithRsa(privateKey: PrivateKey, data: ByteArray): ByteArray {
        val sig = Signature.getInstance("SHA256withRSA")
        sig.initSign(privateKey)
        sig.update(data)
        return sig.sign()
    }

    private fun signApkV2(
        unsignedApk: File,
        signedApk: File,
        keyPair: KeyPair,
        certDer: ByteArray
    ) {
        RandomAccessFile(unsignedApk, "r").use { raf ->
            val len = raf.length()
            val eocdOffset = len - 22L
            val eocd = ByteArray(22)
            raf.seek(eocdOffset)
            raf.readFully(eocd)
            require(s32(eocd, 0) == 0x06054b50) { "Invalid temp EOCD" }
            val cdOffset = u32(eocd, 16)
            val cdSize = eocdOffset - cdOffset

            // Compute APK Signature Scheme v2 Merkle SHA-256 digest over:
            // Section 1: [0, cdOffset)
            // Section 3: [cdOffset, eocdOffset)
            // Section 4: EOCD (with cdOffset pointing to cdOffset before signing block)
            val chunkDigests = ArrayList<ByteArray>()
            digestRegionChunks(raf, 0L, cdOffset, chunkDigests)
            digestRegionChunks(raf, cdOffset, cdSize, chunkDigests)
            chunkDigests.add(digestSingleChunk(eocd, 0, eocd.size))

            val topDigestMd = MessageDigest.getInstance("SHA-256")
            topDigestMd.update(0x5A.toByte())
            topDigestMd.update(le32(chunkDigests.size))
            for (d in chunkDigests) topDigestMd.update(d)
            val rootDigest = topDigestMd.digest()

            val digestsSeq = lenPrefixed(
                lenPrefixed(le32(SIG_RSA_PKCS1_V15_SHA256) + lenPrefixed(rootDigest))
            )
            val certsSeq = lenPrefixed(lenPrefixed(certDer))
            val attrsSeq = lenPrefixed(ByteArray(0))
            val signedData = digestsSeq + certsSeq + attrsSeq

            val sigBytes = signSha256WithRsa(keyPair.private, signedData)
            val signaturesSeq = lenPrefixed(
                lenPrefixed(le32(SIG_RSA_PKCS1_V15_SHA256) + lenPrefixed(sigBytes))
            )
            val signerEntry = lenPrefixed(signedData) + signaturesSeq + lenPrefixed(keyPair.public.encoded)
            val signersBlock = lenPrefixed(lenPrefixed(signerEntry))

            // APK Signing Block:
            // uint64 sizeExclFirst8 | pair(uint64 pairLen | uint32 id | value) | uint64 sizeExclFirst8 | 16B magic
            val pairPayloadSize = 4L + signersBlock.size.toLong()
            val blockSizeExclFirst8 = 8L + pairPayloadSize + 8L + APK_SIG_BLOCK_MAGIC.size.toLong()
            val signingBlockTotalSize = 8L + blockSizeExclFirst8
            val signingBlock = ByteBuffer.allocate(signingBlockTotalSize.toInt()).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(blockSizeExclFirst8)
                putLong(pairPayloadSize)
                putInt(APK_SIG_BLOCK_V2_ID)
                put(signersBlock)
                putLong(blockSizeExclFirst8)
                put(APK_SIG_BLOCK_MAGIC)
            }.array()

            val updatedEocd = eocd.copyOf()
            writeS32(updatedEocd, 16, (cdOffset + signingBlockTotalSize).toInt())

            BufferedOutputStream(FileOutputStream(signedApk), IO_BUFFER_SIZE).use { out ->
                copyRange(raf, 0L, cdOffset, out)
                out.write(signingBlock)
                copyRange(raf, cdOffset, cdSize, out)
                out.write(updatedEocd)
                out.flush()
            }
        }
    }

    private fun digestRegionChunks(
        raf: RandomAccessFile,
        startOffset: Long,
        length: Long,
        outDigests: MutableList<ByteArray>
    ) {
        raf.seek(startOffset)
        var remaining = length
        val buf = ByteArray(CHUNK_SIZE_BYTES)
        while (remaining > 0L) {
            val chunkLen = minOf(remaining, CHUNK_SIZE_BYTES.toLong()).toInt()
            raf.readFully(buf, 0, chunkLen)
            outDigests.add(digestSingleChunk(buf, 0, chunkLen))
            remaining -= chunkLen
        }
    }

    private fun digestSingleChunk(data: ByteArray, offset: Int, len: Int): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(0xA5.toByte())
        md.update(le32(len))
        md.update(data, offset, len)
        return md.digest()
    }

    private fun copyRange(
        raf: RandomAccessFile,
        startOffset: Long,
        length: Long,
        out: BufferedOutputStream
    ) {
        raf.seek(startOffset)
        var remaining = length
        val buf = ByteArray(IO_BUFFER_SIZE)
        while (remaining > 0L) {
            val toRead = minOf(remaining, buf.size.toLong()).toInt()
            raf.readFully(buf, 0, toRead)
            out.write(buf, 0, toRead)
            remaining -= toRead
        }
    }

    private fun lenPrefixed(data: ByteArray): ByteArray {
        val out = ByteArray(4 + data.size)
        writeS32(out, 0, data.size)
        System.arraycopy(data, 0, out, 4, data.size)
        return out
    }

    private fun le32(v: Int): ByteArray = ByteArray(4).also { writeS32(it, 0, v) }

    // DER helpers
    private fun derTag(tag: Int, content: ByteArray): ByteArray {
        val lenBytes = encodeDerLength(content.size)
        val out = ByteArray(1 + lenBytes.size + content.size)
        out[0] = tag.toByte()
        System.arraycopy(lenBytes, 0, out, 1, lenBytes.size)
        System.arraycopy(content, 0, out, 1 + lenBytes.size, content.size)
        return out
    }

    private fun encodeDerLength(len: Int): ByteArray {
        if (len < 128) return byteArrayOf(len.toByte())
        val tmp = ByteArrayOutputStream()
        var v = len
        val stack = ByteArray(4)
        var idx = 0
        while (v > 0) {
            stack[idx++] = (v and 0xFF).toByte()
            v = v ushr 8
        }
        tmp.write(0x80 or idx)
        for (i in idx - 1 downTo 0) tmp.write(stack[i].toInt() and 0xFF)
        return tmp.toByteArray()
    }

    private fun derSequence(content: ByteArray) = derTag(0x30, content)
    private fun derSet(content: ByteArray) = derTag(0x31, content)
    private fun derOid(content: ByteArray) = derTag(0x06, content)
    private fun derInteger(value: BigInteger) = derTag(0x02, value.toByteArray())
    private fun derUtf8String(text: String) = derTag(0x0C, text.toByteArray(StandardCharsets.UTF_8))
    private fun derUtcTime(utc: String) = derTag(0x17, utc.toByteArray(StandardCharsets.US_ASCII))
    private fun derTaggedExplicit(tagNum: Int, content: ByteArray) = derTag(0xA0 or tagNum, content)
    private fun derBitString(bytes: ByteArray): ByteArray {
        val padded = ByteArray(1 + bytes.size)
        padded[0] = 0
        System.arraycopy(bytes, 0, padded, 1, bytes.size)
        return derTag(0x03, padded)
    }

    // Little-endian primitives
    private fun u16(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

    private fun s32(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or
            ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or
            ((b[o + 3].toInt() and 0xFF) shl 24)

    private fun u32(b: ByteArray, o: Int): Long = s32(b, o).toLong() and 0xFFFFFFFFL

    private fun writeS32(b: ByteArray, o: Int, v: Int) {
        b[o] = (v and 0xFF).toByte()
        b[o + 1] = ((v ushr 8) and 0xFF).toByte()
        b[o + 2] = ((v ushr 16) and 0xFF).toByte()
        b[o + 3] = ((v ushr 24) and 0xFF).toByte()
    }
}
