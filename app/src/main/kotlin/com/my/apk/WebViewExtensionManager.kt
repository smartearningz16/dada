package com.my.apk

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Base64
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * Full-featured Browser Extension Runtime for WebView tabs:
 * - Supports MV2 & MV3 (.zip with manifest.json or .js)
 * - Persistent Background WebView engine per enabled extension (classic + ES module + importScripts + offscreen.html)
 * - Cross-origin / Cross-iframe chrome.runtime.sendMessage, chrome.runtime.connect Ports, chrome.tabs.sendMessage
 * - Native OkHttp CORS/CSP-bypassing fetch & XHR + Base64 local asset reader + WebAssembly.instantiateStreaming polyfill
 * - Persistent chrome.storage.local / sync / session with live storage.onChanged broadcast across background, popups & tabs
 * - chrome.scripting.executeScript / insertCSS, chrome.tabs.captureVisibleTab, chrome.alarms, chrome.i18n, popup/options UI
 */
object WebViewExtensionManager {

    private const val PREFS_NAME = "custom_webview_extensions_prefs"
    private const val KEY_REGISTRY_JSON = "installed_extensions_v1"
    private const val KEY_STORAGE_PREFIX = "ext_kv_"
    private const val EXT_ASSET_HOST = "ext-assets.local"
    private const val MAX_EXTRACT_BYTES = 250L * 1024L * 1024L
    private const val MAX_SINGLE_SCRIPT_CHARS = 10_000_000
    private const val MAX_LOGS_PER_EXT = 120

    private val BLOCKED_EXTENSIONS = setOf("dex", "jar", "so", "apk", "exe", "dll", "sh", "bat", "elf")

    private const val CHROME_UA =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/148.0.0.0 Mobile Safari/537.36"

    data class InstalledExtension(
        val id: String,
        val name: String,
        val version: String,
        val description: String,
        val manifestVersion: Int,
        val scriptCount: Int,
        val cssCount: Int,
        val enabled: Boolean,
        val dirPath: String,
        val installedAtMs: Long,
        val popupPath: String = "",
        val optionsPath: String = "",
        val hasBackground: Boolean = false
    )

    data class ImportResult(
        val success: Boolean,
        val extension: InstalledExtension? = null,
        val error: String = ""
    )

    private data class ContentScriptRule(
        val matches: List<String>,
        val excludeMatches: List<String>,
        val includeGlobs: List<String>,
        val excludeGlobs: List<String>,
        val jsFiles: List<String>,
        val cssFiles: List<String>,
        val runAt: String,
        val allFrames: Boolean,
        val matchAboutBlank: Boolean
    )

    private data class RegisteredTab(
        val tabId: Int,
        val webViewRef: WeakReference<WebView>,
        @Volatile var currentUrl: String = ""
    )

    private val lock = Any()
    private val uiHandler = Handler(Looper.getMainLooper())
    private val fetchExecutor = Executors.newCachedThreadPool()
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val registeredTabs = ConcurrentHashMap<Int, RegisteredTab>()
    private val bgWebViews = ConcurrentHashMap<String, WebView>()
    private val extLogs = ConcurrentHashMap<String, CopyOnWriteArrayList<String>>()
    private var bgHostRef: WeakReference<ViewGroup>? = null
    @Volatile private var activePopupWebViewRef: WeakReference<WebView>? = null
    @Volatile private var activePopupExtId: String? = null

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun extensionsRootDir(context: Context): File {
        val dir = File(context.applicationContext.filesDir, "webview_extensions")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun appendLog(extId: String, level: String, message: String) {
        val list = extLogs.getOrPut(extId) { CopyOnWriteArrayList() }
        val ts = java.text.SimpleDateFormat("HH:mm:ss", Locale.US).format(java.util.Date())
        list.add("[$ts][$level] ${message.take(400)}")
        while (list.size > MAX_LOGS_PER_EXT) {
            try { list.removeAt(0) } catch (_: Exception) { break }
        }
    }

    fun getExtensionLogs(extId: String): List<String> =
        extLogs[extId]?.toList().orEmpty()

    fun clearExtensionLogs(extId: String) {
        extLogs[extId]?.clear()
    }

    fun isBackgroundActive(extId: String): Boolean = bgWebViews.containsKey(extId)

    fun listExtensions(context: Context): List<InstalledExtension> = synchronized(lock) {
        val raw = prefs(context).getString(KEY_REGISTRY_JSON, "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
        val result = mutableListOf<InstalledExtension>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val dir = File(o.optString("dirPath", ""))
            if (!dir.exists() || !dir.isDirectory) continue

            var popupPath = o.optString("popupPath", "")
            var optionsPath = o.optString("optionsPath", "")
            var hasBg = o.optBoolean("hasBackground", false)
            if (popupPath.isEmpty() && optionsPath.isEmpty() && !o.has("hasBackground")) {
                val mf = File(dir, "manifest.json")
                if (mf.exists()) {
                    try {
                        val m = JSONObject(mf.readText())
                        popupPath = resolvePopupRelPath(m, dir)
                        optionsPath = resolveOptionsRelPath(m, dir)
                        hasBg = hasBackgroundEntry(m, dir)
                    } catch (_: Exception) {}
                }
            }

            result.add(
                InstalledExtension(
                    id = o.optString("id"),
                    name = o.optString("name", "Custom Extension"),
                    version = o.optString("version", "1.0"),
                    description = o.optString("description", ""),
                    manifestVersion = o.optInt("manifestVersion", 3),
                    scriptCount = o.optInt("scriptCount", 0),
                    cssCount = o.optInt("cssCount", 0),
                    enabled = o.optBoolean("enabled", true),
                    dirPath = dir.absolutePath,
                    installedAtMs = o.optLong("installedAtMs", 0L),
                    popupPath = popupPath,
                    optionsPath = optionsPath,
                    hasBackground = hasBg
                )
            )
        }
        result
    }

    fun getRunningCount(context: Context): Int = listExtensions(context).count { it.enabled }

    private fun saveRegistry(context: Context, list: List<InstalledExtension>) {
        val arr = JSONArray()
        for (ext in list) {
            arr.put(JSONObject().apply {
                put("id", ext.id)
                put("name", ext.name)
                put("version", ext.version)
                put("description", ext.description)
                put("manifestVersion", ext.manifestVersion)
                put("scriptCount", ext.scriptCount)
                put("cssCount", ext.cssCount)
                put("enabled", ext.enabled)
                put("dirPath", ext.dirPath)
                put("installedAtMs", ext.installedAtMs)
                put("popupPath", ext.popupPath)
                put("optionsPath", ext.optionsPath)
                put("hasBackground", ext.hasBackground)
            })
        }
        prefs(context).edit().putString(KEY_REGISTRY_JSON, arr.toString()).apply()
    }

    fun setExtensionEnabled(context: Context, extId: String, enabled: Boolean): List<InstalledExtension> =
        synchronized(lock) {
            val updated = listExtensions(context).map {
                if (it.id == extId) it.copy(enabled = enabled) else it
            }
            saveRegistry(context, updated)
            uiHandler.post { syncBackgroundEngines(context.applicationContext, bgHostRef?.get()) }
            updated
        }

    fun setAllExtensionsEnabled(context: Context, enabled: Boolean): List<InstalledExtension> =
        synchronized(lock) {
            val updated = listExtensions(context).map { it.copy(enabled = enabled) }
            saveRegistry(context, updated)
            uiHandler.post { syncBackgroundEngines(context.applicationContext, bgHostRef?.get()) }
            updated
        }

    fun removeExtension(context: Context, extId: String): List<InstalledExtension> = synchronized(lock) {
        val current = listExtensions(context)
        val target = current.firstOrNull { it.id == extId }
        val remaining = current.filterNot { it.id == extId }
        saveRegistry(context, remaining)
        prefs(context).edit().remove(KEY_STORAGE_PREFIX + extId).apply()
        extLogs.remove(extId)
        uiHandler.post { destroyBackgroundEngine(extId) }
        if (target != null) {
            try { File(target.dirPath).deleteRecursively() } catch (_: Exception) {}
        }
        remaining
    }

    fun importFromUri(context: Context, uri: Uri, autoEnable: Boolean = true): ImportResult {
        val appCtx = context.applicationContext
        val displayName = resolveDisplayName(appCtx, uri)
        val extId = "ext_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        val targetDir = File(extensionsRootDir(appCtx), extId)
        if (!targetDir.mkdirs() && !targetDir.exists()) {
            return ImportResult(false, error = AppLanguageManager.trSys("Could not create extension folder.", "এক্সটেনশন ফোল্ডার তৈরি করা যায়নি।"))
        }

        try {
            val lowerName = displayName.lowercase(Locale.US)
            val input = appCtx.contentResolver.openInputStream(uri)
                ?: return ImportResult(false, error = AppLanguageManager.trSys("Could not read file.", "ফাইল পড়া যায়নি।")).also { targetDir.deleteRecursively() }

            if (lowerName.endsWith(".js") || lowerName.endsWith(".mjs")) {
                val jsFile = File(targetDir, displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_"))
                input.use { ins ->
                    FileOutputStream(jsFile).use { out -> ins.copyTo(out) }
                }
                val manifest = JSONObject().apply {
                    put("manifest_version", 3)
                    put("name", displayName.removeSuffix(".js").removeSuffix(".mjs"))
                    put("version", "1.0")
                    put("content_scripts", JSONArray().put(JSONObject().apply {
                        put("matches", JSONArray().put("<all_urls>"))
                        put("js", JSONArray().put(jsFile.name))
                        put("run_at", "document_idle")
                        put("all_frames", true)
                    }))
                }
                File(targetDir, "manifest.json").writeText(manifest.toString(2))
            } else {
                var totalBytes = 0L
                var extractedFiles = 0
                val rootCanonical = targetDir.canonicalPath + File.separator

                input.use { rawIn ->
                    ZipInputStream(rawIn).use { zis ->
                        var entry = zis.nextEntry
                        while (entry != null) {
                            val rawEntryName = entry.name.replace('\\', '/')
                            if (!entry.isDirectory &&
                                !rawEntryName.startsWith("__MACOSX/") &&
                                !rawEntryName.contains("/__MACOSX/") &&
                                !rawEntryName.endsWith(".DS_Store")
                            ) {
                                val ext = rawEntryName.substringAfterLast('.', "").lowercase(Locale.US)
                                if (ext !in BLOCKED_EXTENSIONS) {
                                    val outFile = File(targetDir, rawEntryName)
                                    val outCanonical = outFile.canonicalPath
                                    if (!outCanonical.startsWith(rootCanonical)) {
                                        throw SecurityException("Invalid zip path entry")
                                    }
                                    outFile.parentFile?.mkdirs()
                                    val buf = ByteArray(8192)
                                    FileOutputStream(outFile).use { fos ->
                                        while (true) {
                                            val read = zis.read(buf)
                                            if (read <= 0) break
                                            totalBytes += read
                                            if (totalBytes > MAX_EXTRACT_BYTES) {
                                                throw IllegalStateException(
                                                    AppLanguageManager.trSys(
                                                        "ZIP unpack size exceeds 250MB limit!",
                                                        "ZIP ফাইল আনপ্যাক হয়ে 250MB এর বেশি বড়!"
                                                    )
                                                )
                                            }
                                            fos.write(buf, 0, read)
                                        }
                                    }
                                    extractedFiles++
                                }
                            }
                            zis.closeEntry()
                            entry = zis.nextEntry
                        }
                    }
                }
                if (extractedFiles == 0) {
                    targetDir.deleteRecursively()
                    return ImportResult(
                        false,
                        error = AppLanguageManager.trSys(
                            "Please provide a valid .zip extension file (empty or invalid ZIP).",
                            "সঠিক .zip এক্সটেনশন ফাইল দিন (ফাইল খালি বা অবৈধ ZIP)।"
                        )
                    )
                }
            }

            val extRoot = resolveExtensionRoot(targetDir)
            val manifestFile = File(extRoot, "manifest.json")
            val manifestObj = if (manifestFile.exists()) {
                try { JSONObject(manifestFile.readText()) } catch (_: Exception) { null }
            } else null

            val extName: String
            val extVersion: String
            val extDesc: String
            val manifestVer: Int
            val jsCount: Int
            val cssCount: Int
            var popupPath = ""
            var optionsPath = ""
            var hasBg = false

            if (manifestObj != null) {
                extName = resolveManifestLocalizedName(extRoot, manifestObj.optString("name", "")).ifBlank {
                    displayName.substringBeforeLast('.')
                }
                extVersion = manifestObj.optString("version", "1.0").ifBlank { "1.0" }
                extDesc = resolveManifestLocalizedName(extRoot, manifestObj.optString("description", "")).take(120)
                manifestVer = manifestObj.optInt("manifest_version", 3)
                val rules = parseContentScriptRules(manifestObj, extRoot)
                val bgScripts = parseBackgroundScripts(manifestObj, extRoot)
                val bgPage = parseBackgroundPage(manifestObj, extRoot)
                hasBg = bgScripts.isNotEmpty() || bgPage.isNotEmpty()
                popupPath = resolvePopupRelPath(manifestObj, extRoot)
                optionsPath = resolveOptionsRelPath(manifestObj, extRoot)
                jsCount = rules.sumOf { it.jsFiles.size } + bgScripts.size
                cssCount = rules.sumOf { it.cssFiles.size }
            } else {
                val jsRelFiles = collectRelativeFiles(extRoot, "js")
                val cssRelFiles = collectRelativeFiles(extRoot, "css")
                if (jsRelFiles.isEmpty()) {
                    targetDir.deleteRecursively()
                    return ImportResult(
                        false,
                        error = AppLanguageManager.trSys(
                            "No manifest.json or .js script found inside the ZIP file.",
                            "ZIP ফাইলের ভেতর manifest.json বা কোনো .js স্ক্রিপ্ট পাওয়া যায়নি।"
                        )
                    )
                }
                val synth = JSONObject().apply {
                    put("manifest_version", 3)
                    put("name", displayName.substringBeforeLast('.'))
                    put("version", "1.0")
                    put("content_scripts", JSONArray().put(JSONObject().apply {
                        put("matches", JSONArray().put("<all_urls>"))
                        put("js", JSONArray(jsRelFiles))
                        put("css", JSONArray(cssRelFiles))
                        put("run_at", "document_idle")
                        put("all_frames", true)
                    }))
                }
                File(extRoot, "manifest.json").writeText(synth.toString(2))
                extName = displayName.substringBeforeLast('.')
                extVersion = "1.0"
                extDesc = "Custom JS bundle"
                manifestVer = 3
                jsCount = jsRelFiles.size
                cssCount = cssRelFiles.size
            }

            if (jsCount == 0 && cssCount == 0 && !hasBg) {
                targetDir.deleteRecursively()
                return ImportResult(
                    false,
                    error = AppLanguageManager.trSys(
                        "No Content Script or Background Script found in this extension.",
                        "এই এক্সটেনশনে কোনো Content Script বা Background Script পাওয়া যায়নি।"
                    )
                )
            }

            val installed = InstalledExtension(
                id = extId,
                name = extName,
                version = extVersion,
                description = extDesc,
                manifestVersion = manifestVer,
                scriptCount = jsCount,
                cssCount = cssCount,
                enabled = autoEnable,
                dirPath = extRoot.absolutePath,
                installedAtMs = System.currentTimeMillis(),
                popupPath = popupPath,
                optionsPath = optionsPath,
                hasBackground = hasBg
            )
            synchronized(lock) {
                val updated = listExtensions(appCtx).toMutableList().apply { add(0, installed) }
                saveRegistry(appCtx, updated)
            }
            appendLog(extId, "INFO", "Installed $extName v$extVersion (MV$manifestVer, JS=$jsCount, BG=$hasBg)")
            uiHandler.post { syncBackgroundEngines(appCtx, bgHostRef?.get()) }
            return ImportResult(true, extension = installed)
        } catch (e: Exception) {
            try { targetDir.deleteRecursively() } catch (_: Exception) {}
            return ImportResult(
                false,
                error = e.message ?: AppLanguageManager.trSys("Extension import failed.", "এক্সটেনশন ইম্পোর্ট ব্যর্থ হয়েছে।")
            )
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val n = c.getString(idx)?.trim().orEmpty()
                        if (n.isNotEmpty()) return n
                    }
                }
            }
        } catch (_: Exception) {}
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "extension.zip"
    }

    private fun resolveExtensionRoot(dir: File): File {
        if (File(dir, "manifest.json").exists()) return dir
        val children = dir.listFiles()?.filter { !it.name.startsWith(".") && it.name != "__MACOSX" } ?: return dir
        if (children.size == 1 && children[0].isDirectory) {
            val nested = children[0]
            if (File(nested, "manifest.json").exists()) return nested
            val deep = nested.listFiles()?.firstOrNull { it.isDirectory && File(it, "manifest.json").exists() }
            if (deep != null) return deep
        }
        val anyManifest = dir.walkTopDown().maxDepth(3).firstOrNull { it.isFile && it.name == "manifest.json" }
        return anyManifest?.parentFile ?: dir
    }

    private fun loadLocalesMessagesJson(extRoot: File, manifestObj: JSONObject?): JSONObject {
        val defaultLocale = manifestObj?.optString("default_locale", "").orEmpty().trim()
        val candidates = mutableListOf<File>()
        if (defaultLocale.isNotEmpty()) {
            candidates.add(File(extRoot, "_locales/$defaultLocale/messages.json"))
        }
        candidates.add(File(extRoot, "_locales/en/messages.json"))
        candidates.add(File(extRoot, "_locales/en_US/messages.json"))
        candidates.add(File(extRoot, "_locales/en_GB/messages.json"))
        for (f in candidates) {
            if (f.exists() && f.isFile) {
                try { return JSONObject(f.readText()) } catch (_: Exception) {}
            }
        }
        return JSONObject()
    }

    private fun resolveManifestLocalizedName(extRoot: File, rawName: String): String {
        val trimmed = rawName.trim()
        val msgKey = Regex("^__MSG_(.+)__$").find(trimmed)?.groupValues?.getOrNull(1) ?: return trimmed
        val j = loadLocalesMessagesJson(extRoot, null)
        val entry = j.optJSONObject(msgKey) ?: j.keys().asSequence()
            .firstOrNull { it.equals(msgKey, ignoreCase = true) }
            ?.let { j.optJSONObject(it) }
        val msg = entry?.optString("message", "").orEmpty().trim()
        return msg.ifEmpty { trimmed }
    }

    private fun collectRelativeFiles(root: File, ext: String): List<String> {
        val base = root.canonicalPath
        return root.walkTopDown()
            .filter { it.isFile && it.extension.equals(ext, ignoreCase = true) }
            .map { it.canonicalPath.removePrefix(base).trimStart(File.separatorChar).replace(File.separatorChar, '/') }
            .sorted()
            .toList()
    }

    private fun parseContentScriptRules(manifest: JSONObject, extRoot: File): List<ContentScriptRule> {
        val out = mutableListOf<ContentScriptRule>()
        val csArr = manifest.optJSONArray("content_scripts") ?: return out
        for (i in 0 until csArr.length()) {
            val item = csArr.optJSONObject(i) ?: continue
            val matches = jsonStringList(item.optJSONArray("matches")).ifEmpty { listOf("<all_urls>") }
            val excludes = jsonStringList(item.optJSONArray("exclude_matches"))
            val includeGlobs = jsonStringList(item.optJSONArray("include_globs"))
            val excludeGlobs = jsonStringList(item.optJSONArray("exclude_globs"))
            val jsFiles = jsonStringList(item.optJSONArray("js"))
                .filter { safeResolveAsset(extRoot, it)?.isFile == true }
            val cssFiles = jsonStringList(item.optJSONArray("css"))
                .filter { safeResolveAsset(extRoot, it)?.isFile == true }
            val runAt = item.optString("run_at", "document_idle").ifBlank { "document_idle" }
            val allFrames = item.optBoolean("all_frames", false)
            val matchAboutBlank = item.optBoolean("match_about_blank", false)
            if (jsFiles.isNotEmpty() || cssFiles.isNotEmpty()) {
                out.add(
                    ContentScriptRule(
                        matches = matches,
                        excludeMatches = excludes,
                        includeGlobs = includeGlobs,
                        excludeGlobs = excludeGlobs,
                        jsFiles = jsFiles,
                        cssFiles = cssFiles,
                        runAt = runAt,
                        allFrames = allFrames,
                        matchAboutBlank = matchAboutBlank
                    )
                )
            }
        }
        return out
    }

    private fun parseBackgroundScripts(manifest: JSONObject, extRoot: File): List<String> {
        val bg = manifest.optJSONObject("background") ?: return emptyList()
        val list = mutableListOf<String>()
        val sw = bg.optString("service_worker", "").trim()
        if (sw.isNotEmpty() && safeResolveAsset(extRoot, sw)?.isFile == true) {
            list.add(sw)
        }
        val scriptsArr = bg.optJSONArray("scripts")
        if (scriptsArr != null) {
            for (i in 0 until scriptsArr.length()) {
                val p = scriptsArr.optString(i, "").trim()
                if (p.isNotEmpty() && safeResolveAsset(extRoot, p)?.isFile == true) {
                    list.add(p)
                }
            }
        }
        return list
    }

    private fun parseBackgroundPage(manifest: JSONObject, extRoot: File): String {
        val bg = manifest.optJSONObject("background") ?: return ""
        val page = bg.optString("page", "").trim()
        return if (page.isNotEmpty() && safeResolveAsset(extRoot, page)?.isFile == true) {
            page.trimStart('/')
        } else ""
    }

    private fun hasBackgroundEntry(manifest: JSONObject, extRoot: File): Boolean =
        parseBackgroundScripts(manifest, extRoot).isNotEmpty() || parseBackgroundPage(manifest, extRoot).isNotEmpty()

    private fun resolvePopupRelPath(manifest: JSONObject, extRoot: File): String {
        val candidates = listOf(
            manifest.optJSONObject("action")?.optString("default_popup", "").orEmpty(),
            manifest.optJSONObject("browser_action")?.optString("default_popup", "").orEmpty(),
            manifest.optJSONObject("page_action")?.optString("default_popup", "").orEmpty()
        )
        for (c in candidates) {
            val clean = c.trim().trimStart('/')
            if (clean.isNotEmpty() && safeResolveAsset(extRoot, clean)?.isFile == true) {
                return clean
            }
        }
        return ""
    }

    private fun resolveOptionsRelPath(manifest: JSONObject, extRoot: File): String {
        val candidates = listOf(
            manifest.optJSONObject("options_ui")?.optString("page", "").orEmpty(),
            manifest.optString("options_page", "")
        )
        for (c in candidates) {
            val clean = c.trim().trimStart('/')
            if (clean.isNotEmpty() && safeResolveAsset(extRoot, clean)?.isFile == true) {
                return clean
            }
        }
        return ""
    }

    private fun jsonStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val s = arr.optString(i, "").trim()
            if (s.isNotEmpty()) out.add(s)
        }
        return out
    }

    private fun safeResolveAsset(extRoot: File, relPath: String): File? {
        return try {
            val clean = relPath.trim().substringBefore('#').substringBefore('?').trimStart('/')
            if (clean.isEmpty()) return null
            val f = File(extRoot, clean)
            val rootCanon = extRoot.canonicalPath + File.separator
            if (f.canonicalPath.startsWith(rootCanon)) f else null
        } catch (_: Exception) {
            null
        }
    }

    // =========================================================================
    // PERSISTENT BACKGROUND ENGINE (HEADLESS WEBVIEW AT https://ext-assets.local)
    // =========================================================================

    @SuppressLint("SetJavaScriptEnabled")
    fun syncBackgroundEngines(context: Context, hostContainer: ViewGroup?) {
        val appCtx = context.applicationContext
        if (hostContainer != null) {
            bgHostRef = WeakReference(hostContainer)
        }
        val host = hostContainer ?: bgHostRef?.get() ?: return

        uiHandler.post {
            val enabled = listExtensions(appCtx).filter { it.enabled && it.hasBackground }
            val enabledIds = enabled.map { it.id }.toSet()

            // Stop any disabled or removed extensions
            for (runningId in bgWebViews.keys.toList()) {
                if (!enabledIds.contains(runningId)) {
                    destroyBackgroundEngine(runningId)
                }
            }

            // Start missing enabled background engines
            for (ext in enabled) {
                if (bgWebViews.containsKey(ext.id)) continue
                try {
                    val wv = WebView(appCtx)
                    wv.layoutParams = ViewGroup.LayoutParams(2, 2)
                    wv.alpha = 0.01f
                    wv.isClickable = false
                    wv.isFocusable = false
                    wv.settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                        cacheMode = WebSettings.LOAD_NO_CACHE
                        mediaPlaybackRequiresUserGesture = false
                        javaScriptCanOpenWindowsAutomatically = true
                        userAgentString = CHROME_UA
                    }
                    wv.addJavascriptInterface(
                        ExtensionNativeBridge(appCtx, fixedExtId = ext.id, tabId = 0, isBackground = true),
                        "AndroidCustomExtBridge"
                    )
                    wv.webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(msg: ConsoleMessage?): Boolean {
                            if (msg != null) {
                                val lvl = if (msg.messageLevel() == ConsoleMessage.MessageLevel.ERROR) "BG_ERR" else "BG"
                                appendLog(ext.id, lvl, "${msg.message()} (${msg.sourceId().substringAfterLast('/')}:${msg.lineNumber()})")
                            }
                            return true
                        }
                    }
                    wv.webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                            val resp = interceptExtensionAssetRequest(appCtx, request)
                            if (resp != null) return resp
                            return super.shouldInterceptRequest(view, request)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            appendLog(ext.id, "BG", "Background engine ready: ${url.orEmpty().substringAfterLast('/')}")
                        }
                    }
                    bgWebViews[ext.id] = wv
                    host.addView(wv)
                    wv.loadUrl("https://$EXT_ASSET_HOST/${ext.id}/__bg.html")
                } catch (e: Throwable) {
                    appendLog(ext.id, "BG_ERR", "Start failed: ${e.message}")
                }
            }
        }
    }

    private fun destroyBackgroundEngine(extId: String) {
        val wv = bgWebViews.remove(extId) ?: return
        try {
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.stopLoading()
            wv.destroy()
        } catch (_: Throwable) {}
    }

    fun detachHost() {
        uiHandler.post {
            for (extId in bgWebViews.keys.toList()) {
                destroyBackgroundEngine(extId)
            }
            bgHostRef = null
        }
    }

    // =========================================================================
    // POPUP / OPTIONS WEBVIEW CONFIGURATOR (FOR SETTINGS DIALOG)
    // =========================================================================

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    fun configureExtensionPageWebView(context: Context, ext: InstalledExtension, wv: WebView, relPagePath: String) {
        val appCtx = context.applicationContext
        wv.isFocusable = true
        wv.isFocusableInTouchMode = true
        wv.isLongClickable = true
        wv.setOnTouchListener { v, event ->
            if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_UP) {
                if (!v.hasFocus()) {
                    v.requestFocus()
                }
            }
            false
        }
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_NO_CACHE
            useWideViewPort = true
            loadWithOverviewMode = true
            loadsImagesAutomatically = true
            blockNetworkImage = false
            allowFileAccess = true
            allowContentAccess = true
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            textZoom = 100
            userAgentString = CHROME_UA
        }
        wv.setInitialScale(0)
        activePopupWebViewRef = WeakReference(wv)
        activePopupExtId = ext.id
        wv.addJavascriptInterface(
            ExtensionNativeBridge(appCtx, fixedExtId = ext.id, tabId = 0, isBackground = false),
            "AndroidCustomExtBridge"
        )
        wv.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(msg: ConsoleMessage?): Boolean {
                if (msg != null && msg.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                    appendLog(ext.id, "UI_ERR", msg.message())
                }
                return true
            }
        }
        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val resp = interceptExtensionAssetRequest(appCtx, request)
                if (resp != null) return resp
                return super.shouldInterceptRequest(view, request)
            }
        }
        val cleanPath = relPagePath.trimStart('/')
        wv.loadUrl("https://$EXT_ASSET_HOST/${ext.id}/$cleanPath")
    }

    // =========================================================================
    // TAB REGISTRATION & CONTENT SCRIPT BUNDLE
    // =========================================================================

    fun registerTabWebView(context: Context, tabId: Int, webView: WebView, initialUrl: String = ""): ScriptHandler? {
        return registerTabExtensionScripts(context, tabId, webView, initialUrl).firstOrNull()
    }

    fun registerTabExtensionScripts(context: Context, tabId: Int, webView: WebView, initialUrl: String = ""): List<ScriptHandler> {
        val appCtx = context.applicationContext
        registeredTabs[tabId] = RegisteredTab(tabId, WeakReference(webView), initialUrl)
        try {
            webView.addJavascriptInterface(
                ExtensionNativeBridge(appCtx, fixedExtId = "", tabId = tabId, isBackground = false),
                "AndroidCustomExtBridge"
            )
        } catch (_: Throwable) {}

        return registerTabDocumentStartScripts(appCtx, webView, tabId)
    }

    fun registerTabDocumentStartScripts(context: Context, webView: WebView, tabId: Int): List<ScriptHandler> {
        val appCtx = context.applicationContext
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            return emptyList()
        }
        val chunks = buildActiveExtensionScriptChunks(appCtx, tabId)
        if (chunks.isEmpty()) return emptyList()
        val handlers = mutableListOf<ScriptHandler>()
        for (chunk in chunks) {
            if (chunk.isBlank()) continue
            try {
                handlers.add(WebViewCompat.addDocumentStartJavaScript(webView, chunk, setOf("*")))
            } catch (_: Throwable) {
                // Fallback evaluateJavascript in injectIntoWebView handles oversized scripts
            }
        }
        return handlers
    }

    fun unregisterTabWebView(tabId: Int) {
        registeredTabs.remove(tabId)
    }

    fun updateTabUrl(tabId: Int, url: String) {
        registeredTabs[tabId]?.currentUrl = url
    }

    /**
     * Kept for backwards compatibility if called without tabId.
     */
    fun attachToWebView(context: Context, webView: WebView): ScriptHandler? =
        registerTabWebView(context, tabId = 1, webView = webView)

    fun injectIntoWebView(context: Context, webView: WebView, tabId: Int = 1) {
        val chunks = buildActiveExtensionScriptChunks(context.applicationContext, tabId)
        for (chunk in chunks) {
            if (chunk.isBlank()) continue
            try {
                webView.evaluateJavascript(chunk, null)
            } catch (_: Throwable) {}
        }
    }

    fun buildActiveExtensionScriptChunks(context: Context, tabId: Int = 1): List<String> {
        val enabledList = listExtensions(context).filter { it.enabled }
        if (enabledList.isEmpty()) return emptyList()

        val chunks = mutableListOf<String>()
        chunks.add(buildCoreChromeRuntimeJs(isBackground = false, tabId = tabId))

        for (ext in enabledList) {
            val extJs = buildSingleExtensionBundleJs(ext)
            if (extJs.isNotBlank()) {
                chunks.add(extJs)
            }
        }
        return chunks
    }

    fun buildActiveExtensionsBundleJs(context: Context, tabId: Int = 1): String {
        val chunks = buildActiveExtensionScriptChunks(context, tabId)
        if (chunks.isEmpty()) return ""
        return chunks.joinToString("\n")
    }

    private fun buildSingleExtensionBundleJs(ext: InstalledExtension): String {
        val extRoot = File(ext.dirPath)
        val manifestFile = File(extRoot, "manifest.json")
        if (!manifestFile.exists()) return ""
        val manifestObj = try { JSONObject(manifestFile.readText()) } catch (_: Exception) { return "" }
        val rules = parseContentScriptRules(manifestObj, extRoot)
        if (rules.isEmpty()) return ""

        val localesJson = loadLocalesMessagesJson(extRoot, manifestObj).toString()
        val safeIdKey = ext.id.replace(Regex("[^a-zA-Z0-9_]"), "_")
        val manifestJsonStr = JSONObject.quote(manifestObj.toString())

        val sb = StringBuilder(16_384)
        sb.append("(function(){\n")
        sb.append("  var __url = (window.location && window.location.href) ? window.location.href : '';\n")
        sb.append("  var __isTop = (window.self === window.top);\n")
        sb.append("  var __extApi = window.__extBuildApi(${JSONObject.quote(ext.id)}, JSON.parse($manifestJsonStr), ${JSONObject.quote(localesJson)}, false);\n")
        sb.append("  var chrome = __extApi;\n")
        sb.append("  var browser = __extApi;\n")
        sb.append("  var fetch = window.__extScopedFetch;\n")
        sb.append("  var XMLHttpRequest = window.__extScopedXHR;\n")
        sb.append("  try {\n")
        sb.append("    if (!window.chrome || !window.chrome.runtime) window.chrome = __extApi;\n")
        sb.append("    if (!window.browser || !window.browser.runtime) window.browser = __extApi;\n")
        sb.append("  } catch(e){}\n")

        var totalInjectedForExt = 0
        for ((rIdx, rule) in rules.withIndex()) {
            val ruleGuard = "__cext_${safeIdKey}_r${rIdx}"
            val matchesJson = JSONArray(rule.matches).toString()
            val excludesJson = JSONArray(rule.excludeMatches).toString()
            val incGlobsJson = JSONArray(rule.includeGlobs).toString()
            val excGlobsJson = JSONArray(rule.excludeGlobs).toString()

            sb.append("  if ((${rule.allFrames} || __isTop) && window.__extMatchesRule(__url, $matchesJson, $excludesJson, $incGlobsJson, $excGlobsJson, ${rule.matchAboutBlank})) {\n")
            sb.append("    if (window['$ruleGuard'] !== __url) {\n")
            sb.append("      window['$ruleGuard'] = __url;\n")
            for ((cIdx, cssRel) in rule.cssFiles.withIndex()) {
                val f = safeResolveAsset(extRoot, cssRel) ?: continue
                val css = readFileBounded(f) ?: continue
                sb.append("      window.__extInjectCss('${ruleGuard}_c$cIdx', ${JSONObject.quote(css)});\n")
            }
            sb.append("      window.__extRunAt(${JSONObject.quote(rule.runAt)}, function(){\n")
            for (jsRel in rule.jsFiles) {
                val f = safeResolveAsset(extRoot, jsRel) ?: continue
                val code = readFileBounded(f) ?: continue
                totalInjectedForExt += code.length
                if (totalInjectedForExt > MAX_SINGLE_SCRIPT_CHARS) break
                sb.append("        try {\n")
                sb.append(code)
                sb.append("\n        } catch(__csErr) { window.__extReportError(${JSONObject.quote(ext.id)}, 'CS(${jsRel.substringAfterLast('/')})', __csErr); }\n")
            }
            sb.append("      });\n")
            sb.append("    }\n")
            sb.append("  }\n")
        }
        sb.append("})();\n")
        return sb.toString()
    }

    /**
     * Shared full-featured Chrome Extension API JS runtime used by:
     * - Background WebView (`__bg.html`)
     * - Offscreen / Popup / Options WebViews
     * - Content Scripts across top frame & cross-origin iframes (reCAPTCHA/hCaptcha/Turnstile)
     */
    private fun buildCoreChromeRuntimeJs(isBackground: Boolean, tabId: Int): String {
        return """
        (function(){
        if (typeof window === 'undefined') return;
        if (window.__extRuntimeBootstrapped) return;
        window.__extRuntimeBootstrapped = true;

        var __TAB_ID = $tabId;
        var __IS_BG = $isBackground;
        var __IS_TOP = (function(){ try { return window.self === window.top; } catch(e){ return false; } })();
        var __FRAME_ID = __IS_TOP ? 0 : (1 + Math.floor(Math.random() * 2000000000));

        function __extReportError(extId, tag, err) {
            try {
                var msg = (err && (err.stack || err.message)) ? String(err.stack || err.message) : String(err);
                if (window.AndroidCustomExtBridge && window.AndroidCustomExtBridge.logEvent) {
                    window.AndroidCustomExtBridge.logEvent(extId || '', 'ERR', tag + ': ' + msg);
                }
            } catch(e){}
        }

        window.addEventListener('error', function(ev) {
            try {
                if (__IS_BG && window.__CURRENT_EXT_ID && ev) {
                    __extReportError(window.__CURRENT_EXT_ID, 'Uncaught', ev.message || ev.error || 'Error');
                }
            } catch(e){}
        });
        window.addEventListener('unhandledrejection', function(ev) {
            try {
                if (__IS_BG && window.__CURRENT_EXT_ID && ev) {
                    __extReportError(window.__CURRENT_EXT_ID, 'PromiseReject', ev.reason || 'Rejection');
                }
            } catch(e){}
        });

        function __extMatchPatternToRegex(pat) {
            if (!pat || pat === '<all_urls>') {
                return /^https?:\/\/.*/i;
            }
            var m = /^(\*|https?|file|ftp):\/\/([^\/]+)(\/.*)$/i.exec(pat);
            if (!m) {
                var escRaw = pat.replace(/[.+?^${'$'}{}()|[\]\\]/g, '\\$&').replace(/\*/g, '.*');
                return new RegExp('^' + escRaw + '$', 'i');
            }
            var schemeRe = (m[1] === '*') ? 'https?' : m[1].replace(/[.+?^${'$'}{}()|[\]\\]/g, '\\$&');
            var host = m[2];
            var hostRe;
            if (host === '*') {
                hostRe = '[^\\/]+';
            } else if (host.indexOf('*.') === 0) {
                var baseHost = host.slice(2).replace(/[.+?^${'$'}{}()|[\]\\]/g, '\\$&');
                hostRe = '(?:[^\\/]+\\.)*' + baseHost;
            } else {
                hostRe = host.replace(/[.+?^${'$'}{}()|[\]\\]/g, '\\$&').replace(/\*/g, '[^\\/]*');
            }
            var pathRe = m[3].replace(/[.+?^${'$'}{}()|[\]\\]/g, '\\$&').replace(/\*/g, '.*');
            return new RegExp('^' + schemeRe + ':\/\/' + hostRe + pathRe + '$', 'i');
        }

        function __extGlobToRegex(glob) {
            var out = '^';
            for (var i = 0; i < glob.length; i++) {
                var ch = glob[i];
                if (ch === '*') out += '.*';
                else if (ch === '?') out += '.';
                else if ('/.+^${'$'}{}()|[]\\'.indexOf(ch) !== -1) out += '\\' + ch;
                else out += ch;
            }
            return new RegExp(out + '$', 'i');
        }

        function __extMatchesRule(url, matches, excludes, incGlobs, excGlobs, matchAboutBlank) {
            if (!url) return false;
            if (url === 'about:blank' || url.indexOf('about:') === 0) {
                if (!matchAboutBlank) return false;
            } else if (!/^https?:\/\//i.test(url)) {
                return false;
            }
            if (excludes && excludes.length) {
                for (var j = 0; j < excludes.length; j++) {
                    try { if (__extMatchPatternToRegex(excludes[j]).test(url)) return false; } catch(e){}
                }
            }
            if (excGlobs && excGlobs.length) {
                for (var eg = 0; eg < excGlobs.length; eg++) {
                    try { if (__extGlobToRegex(excGlobs[eg]).test(url)) return false; } catch(e){}
                }
            }
            var matched = false;
            if (!matches || !matches.length) {
                matched = true;
            } else {
                for (var i = 0; i < matches.length; i++) {
                    try { if (__extMatchPatternToRegex(matches[i]).test(url)) { matched = true; break; } } catch(e){}
                }
            }
            if (!matched) return false;
            if (incGlobs && incGlobs.length) {
                var globHit = false;
                for (var ig = 0; ig < incGlobs.length; ig++) {
                    try { if (__extGlobToRegex(incGlobs[ig]).test(url)) { globHit = true; break; } } catch(e){}
                }
                if (!globHit) return false;
            }
            return true;
        }

        function __extInjectCss(idKey, cssText) {
            var apply = function() {
                try {
                    if (document.getElementById(idKey)) return;
                    var target = document.head || document.documentElement || document.body;
                    if (!target) { setTimeout(apply, 30); return; }
                    var st = document.createElement('style');
                    st.id = idKey;
                    st.textContent = cssText;
                    target.appendChild(st);
                } catch(e){}
            };
            apply();
        }

        function __extRunAt(runAt, fn) {
            if (runAt === 'document_start') {
                try { fn(); } catch(e){}
                return;
            }
            if (document.readyState === 'complete' || (runAt === 'document_end' && document.readyState !== 'loading')) {
                try { fn(); } catch(e){}
                return;
            }
            var called = false;
            var wrap = function() {
                if (called) return;
                called = true;
                try { fn(); } catch(e){}
            };
            if (runAt === 'document_end') {
                document.addEventListener('DOMContentLoaded', wrap, { once: true });
                window.addEventListener('load', wrap, { once: true });
                setTimeout(wrap, 800);
            } else {
                document.addEventListener('DOMContentLoaded', function(){ setTimeout(wrap, 60); }, { once: true });
                window.addEventListener('load', wrap, { once: true });
                setTimeout(wrap, 1400);
            }
        }

        // Base64 <-> Uint8Array helpers for binary WASM/ONNX/Audio/Image transfer
        function __b64ToBytes(b64) {
            if (!b64) return new Uint8Array(0);
            var bin = atob(b64);
            var len = bin.length;
            var arr = new Uint8Array(len);
            for (var i = 0; i < len; i++) arr[i] = bin.charCodeAt(i);
            return arr;
        }
        function __bytesToB64(buf) {
            var bytes = (buf instanceof Uint8Array) ? buf : new Uint8Array(buf);
            var chunk = 0x8000;
            var parts = [];
            for (var i = 0; i < bytes.length; i += chunk) {
                parts.push(String.fromCharCode.apply(null, bytes.subarray(i, i + chunk)));
            }
            return btoa(parts.join(''));
        }
        function __rewriteExtUrl(rawUrl) {
            var u = String(rawUrl || '');
            if (u.indexOf('chrome-extension://') === 0) {
                return 'https://$EXT_ASSET_HOST/' + u.slice('chrome-extension://'.length);
            }
            return u;
        }

        var __nativeFetchWaiters = {};
        var __nativeFetchSeq = 0;
        window.__extDeliverNativeFetch = function(fetchId, payloadJson) {
            try {
                var cb = __nativeFetchWaiters[fetchId];
                if (!cb) return;
                delete __nativeFetchWaiters[fetchId];
                var data = JSON.parse(payloadJson || '{}');
                cb(data);
            } catch(e){}
        };

        var __origFetch = (typeof window.fetch === 'function') ? window.fetch.bind(window) : null;
        var __origXHR = window.XMLHttpRequest;

        function __makeSyntheticResponse(url, data) {
            var status = data.status || 200;
            var statusText = data.statusText || 'OK';
            var hdrObj = data.headers || {};
            var rawBytes = data.bodyB64 ? __b64ToBytes(data.bodyB64) : new Uint8Array(0);
            var hdrs = new Headers();
            try {
                Object.keys(hdrObj).forEach(function(k){ hdrs.set(k, String(hdrObj[k])); });
            } catch(e){}
            return new Response(rawBytes, { status: status, statusText: statusText, headers: hdrs });
        }

        function __nativeFetchPromise(url, init) {
            return new Promise(function(resolve, reject) {
                try {
                    if (!window.AndroidCustomExtBridge || !window.AndroidCustomExtBridge.nativeFetchAsync) {
                        if (__origFetch) { __origFetch(url, init).then(resolve, reject); return; }
                        reject(new Error('No native bridge'));
                        return;
                    }
                    var opts = init || {};
                    var method = (opts.method || 'GET').toUpperCase();
                    var headersMap = {};
                    if (opts.headers) {
                        if (typeof opts.headers.forEach === 'function') {
                            opts.headers.forEach(function(v, k){ headersMap[k] = String(v); });
                        } else if (typeof opts.headers === 'object') {
                            Object.keys(opts.headers).forEach(function(k){ headersMap[k] = String(opts.headers[k]); });
                        }
                    }
                    var fid = 'nf_' + (++__nativeFetchSeq) + '_' + Math.random().toString(36).slice(2, 7);
                    var handleBody = function(bodyB64) {
                        __nativeFetchWaiters[fid] = function(res) {
                            if (res.error) { reject(new Error(res.error)); return; }
                            resolve(__makeSyntheticResponse(url, res));
                        };
                        window.AndroidCustomExtBridge.nativeFetchAsync(
                            window.__CURRENT_EXT_ID || '',
                            __IS_BG ? 0 : __TAB_ID,
                            __IS_BG,
                            fid,
                            url,
                            method,
                            JSON.stringify(headersMap),
                            bodyB64 || ''
                        );
                    };
                    var body = opts.body;
                    if (body == null) {
                        handleBody('');
                    } else if (typeof body === 'string') {
                        handleBody(__bytesToB64(new TextEncoder().encode(body)));
                    } else if (body instanceof ArrayBuffer || ArrayBuffer.isView(body)) {
                        var view = body instanceof ArrayBuffer ? new Uint8Array(body) : new Uint8Array(body.buffer, body.byteOffset, body.byteLength);
                        handleBody(__bytesToB64(view));
                    } else if (typeof URLSearchParams !== 'undefined' && body instanceof URLSearchParams) {
                        if (!headersMap['Content-Type'] && !headersMap['content-type']) {
                            headersMap['Content-Type'] = 'application/x-www-form-urlencoded;charset=UTF-8';
                        }
                        handleBody(__bytesToB64(new TextEncoder().encode(body.toString())));
                    } else if (typeof Blob !== 'undefined' && body instanceof Blob) {
                        body.arrayBuffer().then(function(ab){ handleBody(__bytesToB64(ab)); }).catch(function(){ handleBody(''); });
                    } else {
                        handleBody(__bytesToB64(new TextEncoder().encode(String(body))));
                    }
                } catch(e) {
                    reject(e);
                }
            });
        }

        function __extScopedFetch(input, init) {
            var rawUrl = (typeof input === 'string') ? input : ((input && input.url) ? input.url : String(input));
            var url = __rewriteExtUrl(rawUrl);
            try {
                if (location.hostname === '$EXT_ASSET_HOST' && window.__CURRENT_EXT_ID) {
                    if (url.charAt(0) === '/' && url.charAt(1) !== '/') {
                        url = 'https://$EXT_ASSET_HOST/' + window.__CURRENT_EXT_ID + url;
                    } else if (!/^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(url)) {
                        url = new URL(url, location.href).href;
                    }
                }
            } catch(e){}
            if (!init && input && typeof input === 'object' && input.method) {
                init = { method: input.method, headers: input.headers, body: input.body };
            }
            // Route extension local assets directly from Android disk (bypasses site CSP connect-src!)
            if (url.indexOf('https://$EXT_ASSET_HOST/') === 0 && window.AndroidCustomExtBridge && window.AndroidCustomExtBridge.readLocalUrlBase64) {
                try {
                    var resJson = window.AndroidCustomExtBridge.readLocalUrlBase64(url);
                    if (resJson) {
                        var parsed = JSON.parse(resJson);
                        if (parsed && parsed.ok) {
                            return Promise.resolve(__makeSyntheticResponse(url, parsed));
                        }
                    }
                } catch(e){}
            }
            var sameOrigin = false;
            try { sameOrigin = (new URL(url, location.href).origin === location.origin); } catch(e){}
            // In background/extension pages, cross-origin fetch must bypass CORS just like host_permissions
            if (__IS_BG && !sameOrigin) {
                return __nativeFetchPromise(url, init);
            }
            // In content scripts, try native page fetch for same-origin cookies, fallback to nativeFetch on CSP/CORS error
            if (__origFetch && sameOrigin) {
                return __origFetch(url, init).catch(function(){ return __nativeFetchPromise(url, init); });
            }
            if (__origFetch && !sameOrigin) {
                return __nativeFetchPromise(url, init).catch(function(){ return __origFetch(url, init); });
            }
            return __nativeFetchPromise(url, init);
        }

        function __extScopedXHR() {
            var selfXhr = this;
            this.readyState = 0;
            this.status = 0;
            this.statusText = '';
            this.responseText = '';
            this.response = '';
            this.responseType = '';
            this.responseURL = '';
            this.timeout = 0;
            this._headers = {};
            this._resHeaders = {};
            this._listeners = {};
            this.open = function(method, url) {
                this._method = (method || 'GET').toUpperCase();
                this._url = __rewriteExtUrl(url);
                this.readyState = 1;
            };
            this.setRequestHeader = function(k, v) { this._headers[k] = String(v); };
            this.addEventListener = function(t, fn) {
                if (!this._listeners[t]) this._listeners[t] = [];
                this._listeners[t].push(fn);
            };
            this.removeEventListener = function(t, fn) {
                if (this._listeners[t]) this._listeners[t] = this._listeners[t].filter(function(x){ return x !== fn; });
            };
            this.getResponseHeader = function(k) {
                var kl = String(k || '').toLowerCase();
                for (var h in this._resHeaders) { if (h.toLowerCase() === kl) return this._resHeaders[h]; }
                return null;
            };
            this.getAllResponseHeaders = function() {
                return Object.keys(this._resHeaders).map(function(k){ return k + ': ' + selfXhr._resHeaders[k]; }).join('\r\n');
            };
            this.abort = function() {};
            this.send = function(body) {
                var emit = function(t) {
                    var cb = selfXhr['on' + t];
                    if (typeof cb === 'function') { try { cb.call(selfXhr, { target: selfXhr }); } catch(e){} }
                    (selfXhr._listeners[t] || []).forEach(function(fn){ try { fn.call(selfXhr, { target: selfXhr }); } catch(e){} });
                };
                __extScopedFetch(selfXhr._url, { method: selfXhr._method || 'GET', headers: selfXhr._headers, body: body })
                    .then(function(resp) {
                        selfXhr.status = resp.status;
                        selfXhr.statusText = resp.statusText;
                        selfXhr.responseURL = selfXhr._url;
                        resp.headers.forEach(function(v, k){ selfXhr._resHeaders[k] = v; });
                        return resp.arrayBuffer();
                    })
                    .then(function(ab) {
                        selfXhr.readyState = 4;
                        emit('readystatechange');
                        if (selfXhr.responseType === 'arraybuffer') {
                            selfXhr.response = ab;
                        } else if (selfXhr.responseType === 'blob') {
                            selfXhr.response = new Blob([ab]);
                        } else if (selfXhr.responseType === 'json') {
                            var txt = new TextDecoder().decode(ab);
                            selfXhr.responseText = txt;
                            try { selfXhr.response = JSON.parse(txt); } catch(e){ selfXhr.response = null; }
                        } else {
                            var txt2 = new TextDecoder().decode(ab);
                            selfXhr.responseText = txt2;
                            selfXhr.response = txt2;
                        }
                        emit('load');
                        emit('loadend');
                    })
                    .catch(function(){
                        selfXhr.readyState = 4;
                        emit('error');
                        emit('loadend');
                    });
            };
        }

        // Route window.fetch for chrome-extension:// & ext-assets.local directly through local asset reader (CSP-safe)
        if (__origFetch) {
            window.fetch = function(input, init) {
                try {
                    var rawU = (typeof input === 'string') ? input : ((input && input.url) ? input.url : '');
                    if (rawU.indexOf('chrome-extension://') === 0 || rawU.indexOf('https://$EXT_ASSET_HOST/') === 0) {
                        return __extScopedFetch(input, init);
                    }
                } catch(e){}
                return __origFetch(input, init);
            };
        }

        // Polyfill WebAssembly.instantiateStreaming so synthetic Fetch Responses always compile cleanly
        try {
            if (typeof WebAssembly !== 'undefined' && WebAssembly.instantiate) {
                var __origWasmStream = WebAssembly.instantiateStreaming;
                WebAssembly.instantiateStreaming = function(source, importObject) {
                    return Promise.resolve(source).then(function(resp) {
                        if (resp && typeof resp.arrayBuffer === 'function') {
                            return resp.arrayBuffer().then(function(ab){ return WebAssembly.instantiate(ab, importObject); });
                        }
                        if (__origWasmStream) return __origWasmStream.call(WebAssembly, source, importObject);
                        throw new Error('Invalid WASM source');
                    });
                };
            }
        } catch(e){}

        // Cross-frame & Background Message Bus Registry
        var __extApisById = {};
        var __pendingTabReqs = {};
        var __pendingBgTabReqs = {};
        var __portsById = {};
        var __reqSeq = 0;

        function __broadcastDown(envelope) {
            try {
                for (var i = 0; i < window.frames.length; i++) {
                    try { window.frames[i].postMessage(envelope, '*'); } catch(e){}
                }
            } catch(e){}
        }

        window.addEventListener('message', function(ev) {
            var d = ev && ev.data;
            if (!d || d.__extBus !== true) return;
            if (d.kind === 'resp') {
                window.__extDeliverResponseLocal(d.reqId, d.respJson, d.errStr, true);
            } else if (d.kind === 'tabMsg') {
                window.__extDeliverTabMessageLocal(d.extId, d.frameId, d.bgReqId, d.msgJson, true);
            } else if (d.kind === 'portMsg') {
                window.__extDeliverPortMessageLocal(d.portId, d.msgJson, true);
            } else if (d.kind === 'portDisc') {
                window.__extDeliverPortDisconnectLocal(d.portId, true);
            } else if (d.kind === 'storageChanged') {
                window.__extNotifyStorageChangedLocal(d.extId, d.changesJson, d.areaName, true);
            } else if (d.kind === 'execScript') {
                window.__extExecScriptLocal(d.extId, d.frameId, d.code, true);
            } else if (d.kind === 'injectCss') {
                window.__extInjectCssLocal(d.extId, d.frameId, d.css, true);
            } else if (d.kind === 'fetchDone') {
                window.__extDeliverNativeFetch(d.fetchId, d.payloadJson);
                __broadcastDown(d);
            }
        });

        window.__extDeliverResponse = function(reqId, respJson, errStr) {
            window.__extDeliverResponseLocal(reqId, respJson, errStr, false);
        };
        window.__extDeliverResponseLocal = function(reqId, respJson, errStr, fromBus) {
            var fn = __pendingTabReqs[reqId];
            if (fn) {
                delete __pendingTabReqs[reqId];
                fn(respJson, errStr);
            } else if (!fromBus || !__IS_TOP) {
                __broadcastDown({ __extBus: true, kind: 'resp', reqId: reqId, respJson: respJson, errStr: errStr });
            }
        };

        window.__extDeliverTabMessage = function(extId, frameId, bgReqId, msgJson) {
            window.__extDeliverTabMessageLocal(extId, frameId, bgReqId, msgJson, false);
        };
        window.__extDeliverTabMessageLocal = function(extId, frameId, bgReqId, msgJson, fromBus) {
            var targetMatch = (frameId == null || frameId < 0 || frameId === __FRAME_ID);
            var api = __extApisById[extId];
            if (targetMatch && api && api._msgListeners.length > 0) {
                var msg = null;
                try { msg = JSON.parse(msgJson); } catch(e) { msg = msgJson; }
                var replied = false;
                var sendResp = function(resp) {
                    if (replied) return;
                    replied = true;
                    try {
                        if (window.AndroidCustomExtBridge && window.AndroidCustomExtBridge.deliverTabResponseToBackground) {
                            window.AndroidCustomExtBridge.deliverTabResponseToBackground(extId, bgReqId, JSON.stringify(resp === undefined ? null : resp), '');
                        }
                    } catch(e){}
                };
                var keepAsync = false;
                for (var i = 0; i < api._msgListeners.length; i++) {
                    try {
                        var ret = api._msgListeners[i](msg, { id: extId, tab: { id: __TAB_ID, url: location.href }, frameId: __FRAME_ID, url: location.href }, sendResp);
                        if (ret === true) keepAsync = true;
                        else if (ret && typeof ret.then === 'function') {
                            keepAsync = true;
                            ret.then(sendResp).catch(function(){ sendResp(null); });
                        }
                    } catch(e){ __extReportError(extId, 'onMessage', e); }
                }
                if (!keepAsync && !replied) sendResp(null);
            }
            if (!fromBus || !__IS_TOP) {
                __broadcastDown({ __extBus: true, kind: 'tabMsg', extId: extId, frameId: frameId, bgReqId: bgReqId, msgJson: msgJson });
            }
        };

        window.__extBgReceiveMessage = function(extId, tabId, frameId, frameUrl, reqId, msgJson) {
            var api = __extApisById[extId];
            if (!api) {
                try { AndroidCustomExtBridge.deliverResponseToTab(tabId, reqId, 'null', 'Extension not initialized'); } catch(e){}
                return;
            }
            var msg = null;
            try { msg = JSON.parse(msgJson); } catch(e) { msg = msgJson; }
            var sender = { id: extId, url: frameUrl, frameId: frameId, tab: { id: tabId, url: frameUrl, active: true } };
            var replied = false;
            var sendResp = function(resp) {
                if (replied) return;
                replied = true;
                try {
                    AndroidCustomExtBridge.deliverResponseToTab(tabId, reqId, JSON.stringify(resp === undefined ? null : resp), '');
                } catch(e){}
            };
            var keepAsync = false;
            for (var i = 0; i < api._msgListeners.length; i++) {
                try {
                    var ret = api._msgListeners[i](msg, sender, sendResp);
                    if (ret === true) keepAsync = true;
                    else if (ret && typeof ret.then === 'function') {
                        keepAsync = true;
                        ret.then(sendResp).catch(function(err){
                            __extReportError(extId, 'bgAsyncMsg', err);
                            sendResp(null);
                        });
                    }
                } catch(e) {
                    __extReportError(extId, 'bgOnMessage', e);
                }
            }
            // Also notify any offscreen iframes hosted inside __bg.html
            if (window.__extBgOffscreenFrames) {
                for (var f = 0; f < window.__extBgOffscreenFrames.length; f++) {
                    try {
                        window.__extBgOffscreenFrames[f].postMessage({ __extBus: true, kind: 'bgMsg', extId: extId, tabId: tabId, frameId: frameId, frameUrl: frameUrl, reqId: reqId, msgJson: msgJson }, '*');
                    } catch(e){}
                }
            }
            if (!keepAsync && !replied) sendResp(null);
        };

        window.__extBgDeliverTabResponse = function(bgReqId, respJson, errStr) {
            var fn = __pendingBgTabReqs[bgReqId];
            if (fn) {
                delete __pendingBgTabReqs[bgReqId];
                fn(respJson, errStr);
            }
        };

        window.__extBgReceiveConnect = function(extId, tabId, frameId, frameUrl, portId, portName) {
            var api = __extApisById[extId];
            if (!api) return;
            var port = __createPortObj(extId, portId, portName, true, { id: extId, frameId: frameId, url: frameUrl, tab: { id: tabId, url: frameUrl } });
            __portsById[portId] = port;
            for (var i = 0; i < api._connectListeners.length; i++) {
                try { api._connectListeners[i](port); } catch(e){ __extReportError(extId, 'onConnect', e); }
            }
        };

        window.__extDeliverPortMessage = function(portId, msgJson) {
            window.__extDeliverPortMessageLocal(portId, msgJson, false);
        };
        window.__extDeliverPortMessageLocal = function(portId, msgJson, fromBus) {
            var p = __portsById[portId];
            if (p) {
                var msg = null;
                try { msg = JSON.parse(msgJson); } catch(e) { msg = msgJson; }
                p._msgListeners.forEach(function(fn){ try { fn(msg, p); } catch(e){} });
            } else if (!fromBus || !__IS_TOP) {
                __broadcastDown({ __extBus: true, kind: 'portMsg', portId: portId, msgJson: msgJson });
            }
        };

        window.__extDeliverPortDisconnect = function(portId) {
            window.__extDeliverPortDisconnectLocal(portId, false);
        };
        window.__extDeliverPortDisconnectLocal = function(portId, fromBus) {
            var p = __portsById[portId];
            if (p) {
                delete __portsById[portId];
                p._discListeners.forEach(function(fn){ try { fn(p); } catch(e){} });
            } else if (!fromBus || !__IS_TOP) {
                __broadcastDown({ __extBus: true, kind: 'portDisc', portId: portId });
            }
        };

        window.__extNotifyStorageChanged = function(extId, changesJson, areaName) {
            window.__extNotifyStorageChangedLocal(extId, changesJson, areaName, false);
        };
        window.__extNotifyStorageChangedLocal = function(extId, changesJson, areaName, fromBus) {
            var api = __extApisById[extId];
            if (api && api._storageListeners.length > 0) {
                var changes = {};
                try { changes = JSON.parse(changesJson || '{}'); } catch(e){}
                api._storageListeners.forEach(function(fn){ try { fn(changes, areaName || 'local'); } catch(e){} });
            }
            if (!fromBus || !__IS_TOP) {
                __broadcastDown({ __extBus: true, kind: 'storageChanged', extId: extId, changesJson: changesJson, areaName: areaName });
            }
        };

        window.__extExecScript = function(extId, frameId, code) {
            window.__extExecScriptLocal(extId, frameId, code, false);
        };
        window.__extExecScriptLocal = function(extId, frameId, code, fromBus) {
            var targetMatch = (frameId == null || frameId < 0 || frameId === __FRAME_ID);
            if (targetMatch && code) {
                try { (0, eval)(code); } catch(e){ __extReportError(extId, 'execScript', e); }
            }
            if (!fromBus || !__IS_TOP) {
                __broadcastDown({ __extBus: true, kind: 'execScript', extId: extId, frameId: frameId, code: code });
            }
        };

        window.__extInjectCssMsg = function(extId, frameId, css) {
            window.__extInjectCssLocal(extId, frameId, css, false);
        };
        window.__extInjectCssLocal = function(extId, frameId, css, fromBus) {
            var targetMatch = (frameId == null || frameId < 0 || frameId === __FRAME_ID);
            if (targetMatch && css) {
                __extInjectCss('dyn_css_' + extId + '_' + Math.random().toString(36).slice(2), css);
            }
            if (!fromBus || !__IS_TOP) {
                __broadcastDown({ __extBus: true, kind: 'injectCss', extId: extId, frameId: frameId, css: css });
            }
        };

        function __createPortObj(extId, portId, name, isBgSide, senderObj) {
            var msgL = [];
            var discL = [];
            var p = {
                name: name || '',
                sender: senderObj || null,
                _msgListeners: msgL,
                _discListeners: discL,
                onMessage: {
                    addListener: function(fn){ if (typeof fn === 'function') msgL.push(fn); },
                    removeListener: function(fn){ var i = msgL.indexOf(fn); if (i >= 0) msgL.splice(i, 1); },
                    hasListener: function(fn){ return msgL.indexOf(fn) !== -1; }
                },
                onDisconnect: {
                    addListener: function(fn){ if (typeof fn === 'function') discL.push(fn); },
                    removeListener: function(fn){ var i = discL.indexOf(fn); if (i >= 0) discL.splice(i, 1); }
                },
                postMessage: function(msg) {
                    try {
                        if (window.AndroidCustomExtBridge && window.AndroidCustomExtBridge.portPostMessage) {
                            window.AndroidCustomExtBridge.portPostMessage(extId, isBgSide, __IS_BG ? 0 : __TAB_ID, portId, JSON.stringify(msg === undefined ? null : msg));
                        }
                    } catch(e){}
                },
                disconnect: function() {
                    delete __portsById[portId];
                    try {
                        if (window.AndroidCustomExtBridge && window.AndroidCustomExtBridge.disconnectPort) {
                            window.AndroidCustomExtBridge.disconnectPort(extId, isBgSide, __IS_BG ? 0 : __TAB_ID, portId);
                        }
                    } catch(e){}
                }
            };
            return p;
        }

        function __extBuildApi(extId, manifestObj, localesJsonStr, isBgInstance) {
            var msgListeners = [];
            var connectListeners = [];
            var storageListeners = [];
            var alarmListeners = [];
            var alarmsMap = {};
            var localesObj = {};
            try { localesObj = JSON.parse(localesJsonStr || '{}'); } catch(e){}

            function readStore() {
                try {
                    if (window.AndroidCustomExtBridge && window.AndroidCustomExtBridge.getStorageJson) {
                        return JSON.parse(window.AndroidCustomExtBridge.getStorageJson(extId) || '{}');
                    }
                } catch(e){}
                try { return JSON.parse(localStorage.getItem('__cext_' + extId) || '{}'); } catch(e){ return {}; }
            }
            function writeStore(obj, changesObj) {
                var raw = JSON.stringify(obj || {});
                try {
                    if (window.AndroidCustomExtBridge && window.AndroidCustomExtBridge.setStorageJson) {
                        window.AndroidCustomExtBridge.setStorageJson(extId, raw, JSON.stringify(changesObj || {}));
                        return;
                    }
                } catch(e){}
                try { localStorage.setItem('__cext_' + extId, raw); } catch(e){}
            }

            var storageArea = {
                get: function(keys, cb) {
                    var all = readStore();
                    var out = {};
                    if (keys == null) { out = all; }
                    else if (typeof keys === 'string') { if (keys in all) out[keys] = all[keys]; }
                    else if (Array.isArray(keys)) { keys.forEach(function(k){ if (k in all) out[k] = all[k]; }); }
                    else if (typeof keys === 'object') {
                        Object.keys(keys).forEach(function(k){ out[k] = (k in all) ? all[k] : keys[k]; });
                    }
                    if (typeof cb === 'function') { try { cb(out); } catch(e){} }
                    return Promise.resolve(out);
                },
                set: function(items, cb) {
                    var all = readStore();
                    var changes = {};
                    if (items && typeof items === 'object') {
                        Object.keys(items).forEach(function(k){
                            changes[k] = { oldValue: all[k], newValue: items[k] };
                            all[k] = items[k];
                        });
                        writeStore(all, changes);
                    }
                    if (typeof cb === 'function') { try { cb(); } catch(e){} }
                    return Promise.resolve();
                },
                remove: function(keys, cb) {
                    var all = readStore();
                    var changes = {};
                    var list = Array.isArray(keys) ? keys : [keys];
                    list.forEach(function(k){
                        if (k in all) changes[k] = { oldValue: all[k] };
                        delete all[k];
                    });
                    writeStore(all, changes);
                    if (typeof cb === 'function') { try { cb(); } catch(e){} }
                    return Promise.resolve();
                },
                clear: function(cb) {
                    writeStore({}, {});
                    if (typeof cb === 'function') { try { cb(); } catch(e){} }
                    return Promise.resolve();
                }
            };

            var runtime = {
                id: extId,
                lastError: null,
                getManifest: function() { return manifestObj; },
                getURL: function(path) {
                    var p = String(path || '').replace(/^\/+/, '');
                    return 'https://$EXT_ASSET_HOST/' + extId + '/' + p;
                },
                onMessage: {
                    addListener: function(fn) { if (typeof fn === 'function') msgListeners.push(fn); },
                    removeListener: function(fn) { var i = msgListeners.indexOf(fn); if (i >= 0) msgListeners.splice(i, 1); },
                    hasListener: function(fn) { return msgListeners.indexOf(fn) !== -1; }
                },
                onConnect: {
                    addListener: function(fn) { if (typeof fn === 'function') connectListeners.push(fn); },
                    removeListener: function(fn) { var i = connectListeners.indexOf(fn); if (i >= 0) connectListeners.splice(i, 1); }
                },
                onInstalled: {
                    addListener: function(fn) {
                        if (isBgInstance && typeof fn === 'function') {
                            setTimeout(function(){ try { fn({ reason: 'install' }); } catch(e){} }, 50);
                        }
                    }
                },
                onStartup: {
                    addListener: function(fn) {
                        if (isBgInstance && typeof fn === 'function') {
                            setTimeout(function(){ try { fn(); } catch(e){} }, 50);
                        }
                    }
                },
                onMessageExternal: { addListener: function(){} },
                onSuspend: { addListener: function(){} },
                connect: function(arg1, arg2) {
                    var opts = (typeof arg1 === 'object' && arg1) ? arg1 : ((typeof arg2 === 'object' && arg2) ? arg2 : {});
                    var portId = 'p_' + (++__reqSeq) + '_' + Math.random().toString(36).slice(2, 6);
                    var p = __createPortObj(extId, portId, opts.name || '', isBgInstance, { id: extId, frameId: __FRAME_ID, url: location.href });
                    __portsById[portId] = p;
                    try {
                        if (window.AndroidCustomExtBridge && window.AndroidCustomExtBridge.openPort) {
                            window.AndroidCustomExtBridge.openPort(extId, __IS_BG ? 0 : __TAB_ID, __FRAME_ID, location.href, portId, opts.name || '');
                        }
                    } catch(e){}
                    return p;
                },
                sendMessage: function(arg1, arg2, arg3) {
                    var msg = (typeof arg1 === 'string' && arg2 !== undefined && typeof arg2 !== 'function') ? arg2 : arg1;
                    var cb = (typeof arg2 === 'function') ? arg2 : (typeof arg3 === 'function' ? arg3 : null);
                    return new Promise(function(resolve) {
                        if (!isBgInstance && window.AndroidCustomExtBridge && window.AndroidCustomExtBridge.sendMessageToBackground) {
                            var reqId = 'r_' + (++__reqSeq) + '_' + Math.random().toString(36).slice(2, 6);
                            var done = false;
                            var timer = setTimeout(function() {
                                if (!done) {
                                    done = true;
                                    delete __pendingTabReqs[reqId];
                                    if (cb) { try { cb(undefined); } catch(e){} }
                                    resolve(undefined);
                                }
                            }, 35000);
                            __pendingTabReqs[reqId] = function(respJson, errStr) {
                                if (done) return;
                                done = true;
                                clearTimeout(timer);
                                var val = undefined;
                                try { val = (respJson && respJson !== 'null') ? JSON.parse(respJson) : (respJson === 'null' ? undefined : respJson); } catch(e){ val = respJson; }
                                if (errStr) runtime.lastError = { message: errStr }; else runtime.lastError = null;
                                if (cb) { try { cb(val); } catch(e){} }
                                runtime.lastError = null;
                                resolve(val);
                            };
                            window.AndroidCustomExtBridge.sendMessageToBackground(extId, __TAB_ID, __FRAME_ID, location.href, reqId, JSON.stringify(msg === undefined ? null : msg));
                            return;
                        }
                        // Local fallback (inside background/offscreen/popup)
                        var responded = false;
                        var sendResp = function(resp) {
                            if (responded) return;
                            responded = true;
                            if (cb) { try { cb(resp); } catch(e){} }
                            resolve(resp);
                        };
                        var asyncKeep = false;
                        for (var i = 0; i < msgListeners.length; i++) {
                            try {
                                var ret = msgListeners[i](msg, { id: extId, url: location.href, frameId: __FRAME_ID }, sendResp);
                                if (ret === true) asyncKeep = true;
                                else if (ret && typeof ret.then === 'function') {
                                    asyncKeep = true;
                                    ret.then(sendResp).catch(function(){ sendResp(undefined); });
                                }
                            } catch(e){}
                        }
                        if (!asyncKeep && !responded) sendResp(undefined);
                    });
                }
            };

            var tabsApi = {
                query: function(queryInfo, cb) {
                    var res = [{ id: __TAB_ID || 1, index: 0, url: location.href, active: true, windowId: 1 }];
                    try {
                        if (window.AndroidCustomExtBridge && window.AndroidCustomExtBridge.queryTabsJson) {
                            res = JSON.parse(window.AndroidCustomExtBridge.queryTabsJson(JSON.stringify(queryInfo || {})) || '[]');
                        }
                    } catch(e){}
                    if (typeof cb === 'function') { try { cb(res); } catch(e){} }
                    return Promise.resolve(res);
                },
                get: function(tabId, cb) {
                    return tabsApi.query({}, function(list){
                        var found = (list || []).filter(function(t){ return t.id === tabId; })[0] || list[0] || { id: tabId, url: '', active: true };
                        if (typeof cb === 'function') cb(found);
                    }).then(function(list){
                        return (list || []).filter(function(t){ return t.id === tabId; })[0] || list[0] || { id: tabId, url: '', active: true };
                    });
                },
                sendMessage: function(targetTabId, msg, arg3, arg4) {
                    var opts = (typeof arg3 === 'object' && arg3) ? arg3 : {};
                    var cb = (typeof arg3 === 'function') ? arg3 : (typeof arg4 === 'function' ? arg4 : null);
                    var frameId = (opts.frameId != null) ? opts.frameId : -1;
                    return new Promise(function(resolve) {
                        if (window.AndroidCustomExtBridge && window.AndroidCustomExtBridge.sendMessageToTab) {
                            var bgReqId = 'br_' + (++__reqSeq) + '_' + Math.random().toString(36).slice(2, 6);
                            var done = false;
                            var timer = setTimeout(function() {
                                if (!done) {
                                    done = true;
                                    delete __pendingBgTabReqs[bgReqId];
                                    if (cb) { try { cb(undefined); } catch(e){} }
                                    resolve(undefined);
                                }
                            }, 25000);
                            __pendingBgTabReqs[bgReqId] = function(respJson) {
                                if (done) return;
                                done = true;
                                clearTimeout(timer);
                                var val = undefined;
                                try { val = (respJson && respJson !== 'null') ? JSON.parse(respJson) : undefined; } catch(e){ val = respJson; }
                                if (cb) { try { cb(val); } catch(e){} }
                                resolve(val);
                            };
                            window.AndroidCustomExtBridge.sendMessageToTab(extId, targetTabId || 0, frameId, bgReqId, JSON.stringify(msg === undefined ? null : msg));
                        } else {
                            if (cb) cb(undefined);
                            resolve(undefined);
                        }
                    });
                },
                captureVisibleTab: function(arg1, arg2, arg3) {
                    var cb = (typeof arg1 === 'function') ? arg1 : ((typeof arg2 === 'function') ? arg2 : (typeof arg3 === 'function' ? arg3 : null));
                    return new Promise(function(resolve) {
                        try {
                            if (window.AndroidCustomExtBridge && window.AndroidCustomExtBridge.captureVisibleTabAsync) {
                                var capId = 'cap_' + (++__reqSeq);
                                __pendingBgTabReqs[capId] = function(dataUrl) {
                                    if (cb) { try { cb(dataUrl); } catch(e){} }
                                    resolve(dataUrl);
                                };
                                window.AndroidCustomExtBridge.captureVisibleTabAsync(extId, capId);
                                return;
                            }
                        } catch(e){}
                        if (cb) cb('');
                        resolve('');
                    });
                },
                create: function(props, cb) { var t = { id: 1, url: (props && props.url) || '' }; if (cb) cb(t); return Promise.resolve(t); },
                update: function(tid, props, cb) { var t = { id: tid || 1, url: (props && props.url) || '' }; if (cb) cb(t); return Promise.resolve(t); },
                remove: function(tid, cb) { if (cb) cb(); return Promise.resolve(); },
                onUpdated: { addListener: function(){} },
                onRemoved: { addListener: function(){} },
                onActivated: { addListener: function(){} },
                executeScript: function(arg1, arg2, arg3) {
                    var tid = (typeof arg1 === 'number') ? arg1 : 0;
                    var det = (typeof arg1 === 'object') ? arg1 : (arg2 || {});
                    var cb = (typeof arg2 === 'function') ? arg2 : (typeof arg3 === 'function' ? arg3 : null);
                    var files = det.file ? [det.file] : [];
                    var code = det.code || '';
                    try {
                        if (window.AndroidCustomExtBridge && window.AndroidCustomExtBridge.executeScriptInTab) {
                            window.AndroidCustomExtBridge.executeScriptInTab(extId, tid, det.allFrames ? -1 : 0, JSON.stringify(files), code);
                        }
                    } catch(e){}
                    if (cb) cb([]);
                    return Promise.resolve([]);
                },
                insertCSS: function(arg1, arg2, arg3) {
                    var tid = (typeof arg1 === 'number') ? arg1 : 0;
                    var det = (typeof arg1 === 'object') ? arg1 : (arg2 || {});
                    var cb = (typeof arg2 === 'function') ? arg2 : (typeof arg3 === 'function' ? arg3 : null);
                    var files = det.file ? [det.file] : [];
                    try {
                        if (window.AndroidCustomExtBridge && window.AndroidCustomExtBridge.insertCssInTab) {
                            window.AndroidCustomExtBridge.insertCssInTab(extId, tid, det.allFrames ? -1 : 0, JSON.stringify(files), det.code || '');
                        }
                    } catch(e){}
                    if (cb) cb();
                    return Promise.resolve();
                }
            };

            var scriptingApi = {
                executeScript: function(inj, cb) {
                    var target = (inj && inj.target) || {};
                    var tid = target.tabId || 0;
                    var fid = (target.allFrames) ? -1 : ((target.frameIds && target.frameIds.length) ? target.frameIds[0] : 0);
                    var files = (inj && inj.files) || [];
                    var code = '';
                    if (inj && typeof inj.func === 'function') {
                        var argsJson = JSON.stringify(inj.args || []);
                        code = '(' + inj.func.toString() + ').apply(null, ' + argsJson + ');';
                    }
                    try {
                        if (window.AndroidCustomExtBridge && window.AndroidCustomExtBridge.executeScriptInTab) {
                            window.AndroidCustomExtBridge.executeScriptInTab(extId, tid, fid, JSON.stringify(files), code);
                        }
                    } catch(e){}
                    var r = [{ frameId: 0, result: null }];
                    if (typeof cb === 'function') { try { cb(r); } catch(e){} }
                    return Promise.resolve(r);
                },
                insertCSS: function(inj, cb) {
                    var target = (inj && inj.target) || {};
                    var tid = target.tabId || 0;
                    var fid = (target.allFrames) ? -1 : 0;
                    try {
                        if (window.AndroidCustomExtBridge && window.AndroidCustomExtBridge.insertCssInTab) {
                            window.AndroidCustomExtBridge.insertCssInTab(extId, tid, fid, JSON.stringify((inj && inj.files) || []), (inj && inj.css) || '');
                        }
                    } catch(e){}
                    if (typeof cb === 'function') { try { cb(); } catch(e){} }
                    return Promise.resolve();
                },
                registerContentScripts: function(s, cb){ if (cb) cb(); return Promise.resolve(); },
                unregisterContentScripts: function(f, cb){ if (cb) cb(); return Promise.resolve(); }
            };

            var offscreenApi = {
                createDocument: function(opts, cb) {
                    if (isBgInstance && opts && opts.url && document && document.body) {
                        try {
                            var clean = String(opts.url).replace(/^\/+/, '');
                            var fullUrl = runtime.getURL(clean);
                            var host = document.getElementById('__ext_offscreen_host') || document.body;
                            var existing = document.querySelector('iframe[data-offscreen="' + clean + '"]');
                            if (!existing) {
                                var ifr = document.createElement('iframe');
                                ifr.setAttribute('data-offscreen', clean);
                                ifr.style.cssText = 'width:1px;height:1px;border:0;position:absolute;left:-9999px;';
                                ifr.src = fullUrl;
                                host.appendChild(ifr);
                                if (!window.__extBgOffscreenFrames) window.__extBgOffscreenFrames = [];
                                if (ifr.contentWindow) window.__extBgOffscreenFrames.push(ifr.contentWindow);
                                ifr.addEventListener('load', function(){
                                    if (ifr.contentWindow && window.__extBgOffscreenFrames.indexOf(ifr.contentWindow) === -1) {
                                        window.__extBgOffscreenFrames.push(ifr.contentWindow);
                                    }
                                });
                            }
                        } catch(e){}
                    }
                    if (typeof cb === 'function') cb();
                    return Promise.resolve();
                },
                closeDocument: function(cb){ if (cb) cb(); return Promise.resolve(); },
                hasDocument: function(cb){
                    var has = !!(document && document.querySelector && document.querySelector('iframe[data-offscreen]'));
                    if (cb) cb(has);
                    return Promise.resolve(has);
                }
            };

            var alarmsApi = {
                create: function(name, info) {
                    var n = (typeof name === 'string') ? name : '';
                    var cfg = (typeof name === 'object') ? name : (info || {});
                    alarmsApi.clear(n);
                    var delayMs = cfg.delayInMinutes ? (cfg.delayInMinutes * 60000) : (cfg.when ? Math.max(0, cfg.when - Date.now()) : 60000);
                    var timer = setTimeout(function() {
                        var alarmObj = { name: n, scheduledTime: Date.now() };
                        alarmListeners.forEach(function(fn){ try { fn(alarmObj); } catch(e){} });
                        if (cfg.periodInMinutes) {
                            alarmsMap[n] = setInterval(function() {
                                alarmListeners.forEach(function(fn){ try { fn({ name: n, scheduledTime: Date.now() }); } catch(e){} });
                            }, cfg.periodInMinutes * 60000);
                        }
                    }, Math.min(delayMs, 2147483647));
                    alarmsMap[n] = timer;
                },
                get: function(n, cb){ var a = alarmsMap[n] ? { name: n } : null; if (cb) cb(a); return Promise.resolve(a); },
                getAll: function(cb){ var list = Object.keys(alarmsMap).map(function(n){ return { name: n }; }); if (cb) cb(list); return Promise.resolve(list); },
                clear: function(n, cb){
                    if (alarmsMap[n]) { clearTimeout(alarmsMap[n]); clearInterval(alarmsMap[n]); delete alarmsMap[n]; }
                    if (cb) cb(true);
                    return Promise.resolve(true);
                },
                clearAll: function(cb){ Object.keys(alarmsMap).forEach(function(k){ alarmsApi.clear(k); }); if (cb) cb(true); return Promise.resolve(true); },
                onAlarm: { addListener: function(fn){ if (typeof fn === 'function') alarmListeners.push(fn); } }
            };

            var actionStub = {
                setBadgeText: function(d, cb){ if (cb) cb(); return Promise.resolve(); },
                setBadgeBackgroundColor: function(d, cb){ if (cb) cb(); return Promise.resolve(); },
                setTitle: function(d, cb){ if (cb) cb(); return Promise.resolve(); },
                setIcon: function(d, cb){ if (cb) cb(); return Promise.resolve(); },
                setPopup: function(d, cb){ if (cb) cb(); return Promise.resolve(); },
                onClicked: { addListener: function(){} }
            };

            var dnrStub = {
                updateDynamicRules: function(o, cb){ if (cb) cb(); return Promise.resolve(); },
                updateSessionRules: function(o, cb){ if (cb) cb(); return Promise.resolve(); },
                getDynamicRules: function(cb){ if (cb) cb([]); return Promise.resolve([]); },
                getSessionRules: function(cb){ if (cb) cb([]); return Promise.resolve([]); },
                updateEnabledRulesets: function(o, cb){ if (cb) cb(); return Promise.resolve(); },
                getEnabledRulesets: function(cb){ if (cb) cb([]); return Promise.resolve([]); }
            };

            var api = {
                runtime: runtime,
                extension: { getURL: runtime.getURL, getBackgroundPage: function(){ return window; } },
                storage: {
                    local: storageArea,
                    sync: storageArea,
                    session: storageArea,
                    managed: storageArea,
                    onChanged: {
                        addListener: function(fn){ if (typeof fn === 'function') storageListeners.push(fn); },
                        removeListener: function(fn){ var i = storageListeners.indexOf(fn); if (i >= 0) storageListeners.splice(i, 1); }
                    }
                },
                tabs: tabsApi,
                scripting: scriptingApi,
                offscreen: offscreenApi,
                alarms: alarmsApi,
                action: actionStub,
                browserAction: actionStub,
                pageAction: actionStub,
                declarativeNetRequest: dnrStub,
                contextMenus: { create: function(){}, removeAll: function(cb){ if (cb) cb(); return Promise.resolve(); }, onClicked: { addListener: function(){} } },
                notifications: { create: function(a, b, cb){ if (cb) cb(''); return Promise.resolve(''); }, clear: function(a, cb){ if (cb) cb(true); return Promise.resolve(true); }, onClicked: { addListener: function(){} } },
                permissions: { contains: function(p, cb){ if (cb) cb(true); return Promise.resolve(true); }, request: function(p, cb){ if (cb) cb(true); return Promise.resolve(true); } },
                webRequest: { onBeforeRequest: { addListener: function(){} }, onBeforeSendHeaders: { addListener: function(){} }, onHeadersReceived: { addListener: function(){} } },
                webNavigation: { onCompleted: { addListener: function(){} }, onCommitted: { addListener: function(){} }, getAllFrames: function(d, cb){ var r = [{ frameId: 0, url: location.href }]; if (cb) cb(r); return Promise.resolve(r); } },
                i18n: {
                    getMessage: function(k, subs) {
                        var entry = localesObj[k];
                        var msg = (entry && entry.message) ? String(entry.message) : '';
                        if (!msg) return '';
                        if (subs != null) {
                            var arr = Array.isArray(subs) ? subs : [subs];
                            for (var s = 0; s < arr.length; s++) {
                                msg = msg.replace(new RegExp('\\$' + (s + 1), 'g'), String(arr[s]));
                            }
                        }
                        return msg;
                    },
                    getUILanguage: function(){ return navigator.language || 'en-US'; }
                }
            };
            api._msgListeners = msgListeners;
            api._connectListeners = connectListeners;
            api._storageListeners = storageListeners;
            __extApisById[extId] = api;
            return api;
        }

        window.__extReportError = __extReportError;
        window.__extMatchesRule = __extMatchesRule;
        window.__extInjectCss = __extInjectCss;
        window.__extRunAt = __extRunAt;
        window.__extScopedFetch = __extScopedFetch;
        window.__extScopedXHR = __extScopedXHR;
        window.__extBuildApi = __extBuildApi;
        })();
        """.trimIndent()
    }

    private fun buildBackgroundPageHtml(context: Context, ext: InstalledExtension): String {
        val extRoot = File(ext.dirPath)
        val manifestFile = File(extRoot, "manifest.json")
        val manifestObj = try { JSONObject(manifestFile.readText()) } catch (_: Exception) { JSONObject() }
        val localesJson = loadLocalesMessagesJson(extRoot, manifestObj).toString()
        val bg = manifestObj.optJSONObject("background")
        val isModuleType = bg?.optString("type", "")?.equals("module", ignoreCase = true) == true
        val bgPage = parseBackgroundPage(manifestObj, extRoot)
        val bgScripts = parseBackgroundScripts(manifestObj, extRoot)

        val shimJs = buildPageExtensionShimJs(context, ext, manifestObj, localesJson, isBgInstance = true)

        if (bgPage.isNotEmpty()) {
            val pageFile = safeResolveAsset(extRoot, bgPage)
            val rawHtml = pageFile?.let { readFileBounded(it) }.orEmpty()
            if (rawHtml.isNotEmpty()) {
                return injectShimIntoHtml(rawHtml, "<script>$shimJs</script><div id=\"__ext_offscreen_host\" style=\"display:none\"></div>")
            }
        }

        val scriptTags = StringBuilder()
        for (rel in bgScripts) {
            val clean = rel.trimStart('/')
            val fileObj = safeResolveAsset(extRoot, clean)
            val codeText = fileObj?.let { readFileBounded(it) }.orEmpty()
            val looksLikeModule = isModuleType || Regex("""^\s*(import\s+|export\s+)""", RegexOption.MULTILINE).containsMatchIn(codeText)
            val typeAttr = if (looksLikeModule) " type=\"module\"" else ""
            scriptTags.append("<script$typeAttr src=\"https://$EXT_ASSET_HOST/${ext.id}/$clean\"></script>\n")
        }

        return """
        <!doctype html>
        <html>
        <head>
        <meta charset="utf-8">
        <script>$shimJs</script>
        </head>
        <body>
        <div id="__ext_offscreen_host" style="display:none"></div>
        $scriptTags
        </body>
        </html>
        """.trimIndent()
    }

    private fun buildPageExtensionShimJs(
        context: Context,
        ext: InstalledExtension,
        manifestObj: JSONObject,
        localesJson: String,
        isBgInstance: Boolean
    ): String {
        val core = buildCoreChromeRuntimeJs(isBackground = isBgInstance, tabId = 0)
        val manifestStr = JSONObject.quote(manifestObj.toString())
        val localesStr = JSONObject.quote(localesJson)
        val extIdQuoted = JSONObject.quote(ext.id)
        return """
        $core
        window.__CURRENT_EXT_ID = $extIdQuoted;
        (function(){
            var __extApi = window.__extBuildApi($extIdQuoted, JSON.parse($manifestStr), $localesStr, $isBgInstance);
            window.chrome = __extApi;
            window.browser = __extApi;
            window.fetch = window.__extScopedFetch;
            window.XMLHttpRequest = window.__extScopedXHR;
            if (typeof self !== 'undefined') {
                try {
                    self.chrome = __extApi;
                    self.browser = __extApi;
                    self.fetch = window.__extScopedFetch;
                    self.XMLHttpRequest = window.__extScopedXHR;
                    self.clients = {
                        matchAll: function(){ return Promise.resolve([]); },
                        claim: function(){ return Promise.resolve(); },
                        openWindow: function(){ return Promise.resolve(null); }
                    };
                    self.skipWaiting = function(){ return Promise.resolve(); };
                    self.importScripts = function() {
                        for (var i = 0; i < arguments.length; i++) {
                            var rel = String(arguments[i] || '').replace(/^(?:chrome-extension|https?):\/\/[^\/]+\/[^\/]+\//, '');
                            if (window.AndroidCustomExtBridge && window.AndroidCustomExtBridge.readLocalFileText) {
                                var txt = window.AndroidCustomExtBridge.readLocalFileText($extIdQuoted, rel);
                                if (txt) { (0, eval)(txt); }
                            }
                        }
                    };
                } catch(e){}
            }
            // Receive forwarded background messages when running inside offscreen.html iframe
            window.addEventListener('message', function(ev) {
                var d = ev && ev.data;
                if (d && d.__extBus === true && d.kind === 'bgMsg' && d.extId === $extIdQuoted) {
                    window.__extBgReceiveMessage(d.extId, d.tabId, d.frameId, d.frameUrl, d.reqId, d.msgJson);
                }
            });

            // Clipboard polyfill & auto-fit layout for Popup/Options UI pages
            if (!$isBgInstance) {
                try {
                    var clipProxy = {
                        readText: function() {
                            try {
                                if (window.AndroidCustomExtBridge && window.AndroidCustomExtBridge.readClipboardText) {
                                    return Promise.resolve(String(window.AndroidCustomExtBridge.readClipboardText() || ''));
                                }
                            } catch(e){}
                            return Promise.resolve('');
                        },
                        writeText: function(txt) {
                            try {
                                if (window.AndroidCustomExtBridge && window.AndroidCustomExtBridge.writeClipboardText) {
                                    window.AndroidCustomExtBridge.writeClipboardText(String(txt || ''));
                                    return Promise.resolve();
                                }
                            } catch(e){}
                            return Promise.resolve();
                        }
                    };
                    if (!navigator.clipboard) {
                        Object.defineProperty(navigator, 'clipboard', { value: clipProxy, configurable: true });
                    } else {
                        try {
                            navigator.clipboard.readText = clipProxy.readText;
                            navigator.clipboard.writeText = clipProxy.writeText;
                        } catch(e){}
                    }
                } catch(e){}

                var __fitExtPage = function() {
                    try {
                        var root = document.documentElement;
                        if (!root) return;
                        root.style.zoom = '';
                        var cw = root.clientWidth || window.innerWidth || 0;
                        var sw = Math.max(root.scrollWidth || 0, document.body ? (document.body.scrollWidth || 0) : 0);
                        if (document.body) {
                            var nodes = document.body.querySelectorAll('*');
                            var limit = Math.min(nodes.length, 300);
                            for (var i = 0; i < limit; i++) {
                                var r = nodes[i].getBoundingClientRect();
                                if (r && r.width > 0 && r.right > sw) {
                                    sw = Math.ceil(r.right);
                                }
                            }
                        }
                        if (cw > 0 && sw > cw + 1) {
                            var ratio = (cw - 2) / sw;
                            if (ratio < 0.35) ratio = 0.35;
                            root.style.zoom = String(ratio);
                        }
                    } catch(e){}
                };
                document.addEventListener('DOMContentLoaded', function() {
                    __fitExtPage();
                    setTimeout(__fitExtPage, 120);
                    setTimeout(__fitExtPage, 450);
                });
                window.addEventListener('load', __fitExtPage);
                window.addEventListener('resize', __fitExtPage);
            }
        })();
        """.trimIndent()
    }

    private fun injectShimIntoHtml(html: String, scriptSnippet: String): String {
        val headMatch = Regex("(?is)<head[^>]*>").find(html)
        return if (headMatch != null) {
            html.substring(0, headMatch.range.last + 1) + "\n" + scriptSnippet + "\n" + html.substring(headMatch.range.last + 1)
        } else {
            scriptSnippet + "\n" + html
        }
    }

    private fun readFileBounded(file: File): String? {
        return try {
            if (!file.exists() || !file.isFile || file.length() > MAX_SINGLE_SCRIPT_CHARS) return null
            file.readText(Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Serves extension assets & virtual background/shim HTMLs over https://ext-assets.local/<extId>/<path>.
     */
    fun interceptExtensionAssetRequest(context: Context, request: WebResourceRequest?): WebResourceResponse? {
        val uri = request?.url ?: return null
        if (!EXT_ASSET_HOST.equals(uri.host, ignoreCase = true)) return null

        val corsHeaders = mapOf(
            "Access-Control-Allow-Origin" to "*",
            "Access-Control-Allow-Methods" to "GET, POST, OPTIONS",
            "Access-Control-Allow-Headers" to "*",
            "Cross-Origin-Resource-Policy" to "cross-origin",
            "Cache-Control" to "no-cache"
        )

        if ("OPTIONS".equals(request.method, ignoreCase = true)) {
            return WebResourceResponse("text/plain", "UTF-8", 204, "No Content", corsHeaders, ByteArrayInputStream(ByteArray(0)))
        }

        val path = uri.path?.trimStart('/') ?: return null
        val allExts = listExtensions(context)
        val slash = path.indexOf('/')
        var extId = if (slash > 0) path.substring(0, slash) else ""
        var relPath = if (slash > 0) path.substring(slash + 1) else path
        var ext = if (extId.isNotEmpty()) allExts.firstOrNull { it.id == extId } else null
        if (ext == null) {
            val ref = request.requestHeaders?.entries?.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
            val refUri = try { if (!ref.isNullOrBlank()) Uri.parse(ref) else null } catch (_: Exception) { null }
            val refPath = refUri?.path?.trimStart('/') ?: ""
            val refSlash = refPath.indexOf('/')
            if (refSlash > 0) {
                extId = refPath.substring(0, refSlash)
                ext = allExts.firstOrNull { it.id == extId }
                if (ext != null) relPath = path
            }
        }
        if (ext == null && !activePopupExtId.isNullOrBlank()) {
            ext = allExts.firstOrNull { it.id == activePopupExtId }
            if (ext != null) relPath = path
        }
        if (ext == null) return null

        if (relPath == "__bg.html") {
            val html = buildBackgroundPageHtml(context, ext)
            return WebResourceResponse("text/html", "UTF-8", 200, "OK", corsHeaders, ByteArrayInputStream(html.toByteArray(Charsets.UTF_8)))
        }

        val extRoot = File(ext.dirPath)
        val assetFile = safeResolveAsset(extRoot, relPath)
            ?: return WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", corsHeaders, ByteArrayInputStream(ByteArray(0)))
        if (!assetFile.exists() || !assetFile.isFile) {
            return WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", corsHeaders, ByteArrayInputStream(ByteArray(0)))
        }

        val mime = guessMimeType(assetFile.name)
        val assetBaseUrl = "https://$EXT_ASSET_HOST/${ext.id}/"
        // Automatically inject chrome.* runtime shim & mobile viewport into extension HTML pages (popup, options, offscreen)
        if (mime == "text/html") {
            val rawHtml = readFileBounded(assetFile).orEmpty()
                .replace(Regex("""chrome-extension://[^/"'\s)]+/""", RegexOption.IGNORE_CASE), assetBaseUrl)
            val manifestFile = File(extRoot, "manifest.json")
            val manifestObj = try { JSONObject(manifestFile.readText()) } catch (_: Exception) { JSONObject() }
            val localesJson = loadLocalesMessagesJson(extRoot, manifestObj).toString()
            val shimJs = buildPageExtensionShimJs(context, ext, manifestObj, localesJson, isBgInstance = false)
            val responsiveMetaAndCss = """
                <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=2.0, user-scalable=yes">
                <style>
                html, body {
                    width: 100% !important;
                    min-width: 0 !important;
                    max-width: 100% !important;
                    overflow-x: auto !important;
                    margin: 0 !important;
                    padding-right: 4px !important;
                    box-sizing: border-box !important;
                }
                *, *::before, *::after {
                    box-sizing: border-box !important;
                }
                </style>
                <script>$shimJs</script>
            """.trimIndent()
            val injected = injectShimIntoHtml(rawHtml, responsiveMetaAndCss)
            return WebResourceResponse("text/html", "UTF-8", 200, "OK", corsHeaders, ByteArrayInputStream(injected.toByteArray(Charsets.UTF_8)))
        }

        if (mime == "text/css") {
            val cssText = readFileBounded(assetFile)
            if (cssText != null && cssText.contains("chrome-extension://", ignoreCase = true)) {
                val rewritten = cssText.replace(Regex("""chrome-extension://[^/"'\s)]+/""", RegexOption.IGNORE_CASE), assetBaseUrl)
                return WebResourceResponse("text/css", "UTF-8", 200, "OK", corsHeaders, ByteArrayInputStream(rewritten.toByteArray(Charsets.UTF_8)))
            }
        }

        return try {
            WebResourceResponse(mime, if (mime.startsWith("text/") || mime.contains("javascript") || mime.contains("json")) "UTF-8" else null, 200, "OK", corsHeaders, FileInputStream(assetFile))
        } catch (_: Exception) {
            WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", corsHeaders, ByteArrayInputStream(ByteArray(0)))
        }
    }

    private fun guessMimeType(fileName: String): String {
        return when (fileName.substringAfterLast('.', "").lowercase(Locale.US)) {
            "js", "mjs" -> "application/javascript"
            "css" -> "text/css"
            "json" -> "application/json"
            "html", "htm" -> "text/html"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "svg" -> "image/svg+xml"
            "wasm" -> "application/wasm"
            "onnx", "tflite", "bin", "ort" -> "application/octet-stream"
            else -> "application/octet-stream"
        }
    }

    private fun evalOnWebView(wv: WebView?, js: String) {
        if (wv == null) return
        uiHandler.post {
            try { wv.evaluateJavascript(js, null) } catch (_: Throwable) {}
        }
    }

    // =========================================================================
    // NATIVE ANDROID BRIDGE (@JavascriptInterface)
    // =========================================================================

    private class ExtensionNativeBridge(
        private val appContext: Context,
        private val fixedExtId: String,
        private val tabId: Int,
        private val isBackground: Boolean
    ) {
        private fun sanitizeId(raw: String): String =
            raw.ifBlank { fixedExtId }.replace(Regex("[^a-zA-Z0-9_-]"), "")

        @JavascriptInterface
        fun logEvent(extId: String, level: String, message: String) {
            val id = sanitizeId(extId)
            if (id.isNotEmpty()) appendLog(id, level, message)
        }

        @JavascriptInterface
        fun readClipboardText(): String {
            return try {
                val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val clip = cm?.primaryClip
                if (clip != null && clip.itemCount > 0) {
                    clip.getItemAt(0)?.coerceToText(appContext)?.toString().orEmpty()
                } else ""
            } catch (_: Exception) {
                ""
            }
        }

        @JavascriptInterface
        fun writeClipboardText(text: String): Boolean {
            return try {
                val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
                cm.setPrimaryClip(ClipData.newPlainText("ext_copy", text))
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun getStorageJson(extId: String): String {
            return try {
                val safeId = sanitizeId(extId)
                prefs(appContext).getString(KEY_STORAGE_PREFIX + safeId, "{}") ?: "{}"
            } catch (_: Exception) {
                "{}"
            }
        }

        @JavascriptInterface
        fun setStorageJson(extId: String, jsonStr: String, changesJson: String) {
            try {
                val safeId = sanitizeId(extId)
                prefs(appContext).edit().putString(KEY_STORAGE_PREFIX + safeId, jsonStr).apply()
                val js = "window.__extNotifyStorageChanged && window.__extNotifyStorageChanged(${JSONObject.quote(safeId)}, ${JSONObject.quote(changesJson)}, 'local');"
                bgWebViews[safeId]?.let { evalOnWebView(it, js) }
                activePopupWebViewRef?.get()?.let { evalOnWebView(it, js) }
                for (tab in registeredTabs.values) {
                    evalOnWebView(tab.webViewRef.get(), js)
                }
            } catch (_: Exception) {}
        }

        @JavascriptInterface
        fun setStorageJson(extId: String, jsonStr: String) {
            setStorageJson(extId, jsonStr, "{}")
        }

        @JavascriptInterface
        fun readLocalFileText(extId: String, relPath: String): String {
            return try {
                val id = sanitizeId(extId)
                val ext = listExtensions(appContext).firstOrNull { it.id == id } ?: return ""
                val f = safeResolveAsset(File(ext.dirPath), relPath) ?: return ""
                readFileBounded(f).orEmpty()
            } catch (_: Exception) {
                ""
            }
        }

        @JavascriptInterface
        fun readLocalUrlBase64(urlStr: String): String {
            return try {
                val uri = Uri.parse(urlStr)
                if (!EXT_ASSET_HOST.equals(uri.host, ignoreCase = true)) return ""
                val path = uri.path?.trimStart('/') ?: return ""
                val slash = path.indexOf('/')
                if (slash <= 0) return ""
                val extId = path.substring(0, slash)
                val relPath = path.substring(slash + 1)
                val ext = listExtensions(appContext).firstOrNull { it.id == extId } ?: return ""
                val f = safeResolveAsset(File(ext.dirPath), relPath) ?: return ""
                if (!f.exists() || !f.isFile || f.length() > 35L * 1024L * 1024L) return ""
                val bytes = f.readBytes()
                val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                JSONObject().apply {
                    put("ok", true)
                    put("status", 200)
                    put("statusText", "OK")
                    put("headers", JSONObject().put("Content-Type", guessMimeType(f.name)))
                    put("bodyB64", b64)
                }.toString()
            } catch (_: Exception) {
                ""
            }
        }

        @JavascriptInterface
        fun sendMessageToBackground(extId: String, senderTabId: Int, frameId: Int, frameUrl: String, reqId: String, msgJson: String) {
            val id = sanitizeId(extId)
            val effectiveTab = if (senderTabId > 0) senderTabId else tabId
            val bgWv = bgWebViews[id]
            if (bgWv == null) {
                deliverResponseToTab(effectiveTab, reqId, "null", "")
                return
            }
            val js = "window.__extBgReceiveMessage && window.__extBgReceiveMessage(${JSONObject.quote(id)}, $effectiveTab, $frameId, ${JSONObject.quote(frameUrl)}, ${JSONObject.quote(reqId)}, ${JSONObject.quote(msgJson)});"
            evalOnWebView(bgWv, js)
        }

        @JavascriptInterface
        fun deliverResponseToTab(targetTabId: Int, reqId: String, respJson: String, errStr: String) {
            val js = "window.__extDeliverResponse && window.__extDeliverResponse(${JSONObject.quote(reqId)}, ${JSONObject.quote(respJson)}, ${JSONObject.quote(errStr)});"
            if (targetTabId == 0) {
                activePopupWebViewRef?.get()?.let { evalOnWebView(it, js) }
                return
            }
            val target = registeredTabs[targetTabId]?.webViewRef?.get()
            if (target != null) {
                evalOnWebView(target, js)
            } else {
                for (tab in registeredTabs.values) {
                    evalOnWebView(tab.webViewRef.get(), js)
                }
            }
        }

        @JavascriptInterface
        fun sendMessageToTab(extId: String, targetTabId: Int, frameId: Int, bgReqId: String, msgJson: String) {
            val id = sanitizeId(extId)
            val tab = if (targetTabId > 0) registeredTabs[targetTabId] else registeredTabs.values.firstOrNull()
            val wv = tab?.webViewRef?.get()
            if (wv == null) {
                deliverTabResponseToBackground(id, bgReqId, "null", "Tab not found")
                return
            }
            val js = "window.__extDeliverTabMessage && window.__extDeliverTabMessage(${JSONObject.quote(id)}, $frameId, ${JSONObject.quote(bgReqId)}, ${JSONObject.quote(msgJson)});"
            evalOnWebView(wv, js)
        }

        @JavascriptInterface
        fun deliverTabResponseToBackground(extId: String, bgReqId: String, respJson: String, errStr: String) {
            val id = sanitizeId(extId)
            val bgWv = bgWebViews[id] ?: return
            val js = "window.__extBgDeliverTabResponse && window.__extBgDeliverTabResponse(${JSONObject.quote(bgReqId)}, ${JSONObject.quote(respJson)}, ${JSONObject.quote(errStr)});"
            evalOnWebView(bgWv, js)
        }

        @JavascriptInterface
        fun openPort(extId: String, senderTabId: Int, frameId: Int, frameUrl: String, portId: String, portName: String) {
            val id = sanitizeId(extId)
            val effectiveTab = if (senderTabId > 0) senderTabId else tabId
            val bgWv = bgWebViews[id] ?: return
            val js = "window.__extBgReceiveConnect && window.__extBgReceiveConnect(${JSONObject.quote(id)}, $effectiveTab, $frameId, ${JSONObject.quote(frameUrl)}, ${JSONObject.quote(portId)}, ${JSONObject.quote(portName)});"
            evalOnWebView(bgWv, js)
        }

        @JavascriptInterface
        fun portPostMessage(extId: String, fromBgSide: Boolean, senderTabId: Int, portId: String, msgJson: String) {
            val id = sanitizeId(extId)
            val js = "window.__extDeliverPortMessage && window.__extDeliverPortMessage(${JSONObject.quote(portId)}, ${JSONObject.quote(msgJson)});"
            if (fromBgSide) {
                if (senderTabId == 0) {
                    activePopupWebViewRef?.get()?.let { evalOnWebView(it, js) }
                }
                val target = if (senderTabId > 0) registeredTabs[senderTabId]?.webViewRef?.get() else null
                if (target != null) evalOnWebView(target, js) else {
                    for (t in registeredTabs.values) evalOnWebView(t.webViewRef.get(), js)
                }
            } else {
                bgWebViews[id]?.let { evalOnWebView(it, js) }
            }
        }

        @JavascriptInterface
        fun disconnectPort(extId: String, fromBgSide: Boolean, senderTabId: Int, portId: String) {
            val id = sanitizeId(extId)
            val js = "window.__extDeliverPortDisconnect && window.__extDeliverPortDisconnect(${JSONObject.quote(portId)});"
            if (fromBgSide) {
                activePopupWebViewRef?.get()?.let { evalOnWebView(it, js) }
                for (t in registeredTabs.values) evalOnWebView(t.webViewRef.get(), js)
            } else {
                bgWebViews[id]?.let { evalOnWebView(it, js) }
            }
        }

        @JavascriptInterface
        fun queryTabsJson(queryJson: String): String {
            val arr = JSONArray()
            val tabs = registeredTabs.values.sortedBy { it.tabId }
            for ((idx, t) in tabs.withIndex()) {
                arr.put(JSONObject().apply {
                    put("id", t.tabId)
                    put("index", idx)
                    put("active", idx == 0)
                    put("url", t.currentUrl)
                    put("windowId", 1)
                })
            }
            if (arr.length() == 0) {
                arr.put(JSONObject().apply {
                    put("id", 1)
                    put("index", 0)
                    put("active", true)
                    put("url", "")
                    put("windowId", 1)
                })
            }
            return arr.toString()
        }

        @JavascriptInterface
        fun executeScriptInTab(extId: String, targetTabId: Int, frameId: Int, filesJson: String, codeStr: String) {
            val id = sanitizeId(extId)
            val ext = listExtensions(appContext).firstOrNull { it.id == id } ?: return
            val extRoot = File(ext.dirPath)
            val fullCode = StringBuilder()
            try {
                val arr = JSONArray(filesJson)
                for (i in 0 until arr.length()) {
                    val rel = arr.optString(i, "")
                    val f = safeResolveAsset(extRoot, rel) ?: continue
                    val txt = readFileBounded(f) ?: continue
                    fullCode.append(txt).append('\n')
                }
            } catch (_: Exception) {}
            if (codeStr.isNotBlank()) {
                fullCode.append(codeStr)
            }
            val finalCode = fullCode.toString()
            if (finalCode.isBlank()) return
            val js = "window.__extExecScript && window.__extExecScript(${JSONObject.quote(id)}, $frameId, ${JSONObject.quote(finalCode)});"
            val wv = if (targetTabId > 0) registeredTabs[targetTabId]?.webViewRef?.get() else registeredTabs.values.firstOrNull()?.webViewRef?.get()
            evalOnWebView(wv, js)
        }

        @JavascriptInterface
        fun insertCssInTab(extId: String, targetTabId: Int, frameId: Int, filesJson: String, cssStr: String) {
            val id = sanitizeId(extId)
            val ext = listExtensions(appContext).firstOrNull { it.id == id } ?: return
            val extRoot = File(ext.dirPath)
            val fullCss = StringBuilder()
            try {
                val arr = JSONArray(filesJson)
                for (i in 0 until arr.length()) {
                    val rel = arr.optString(i, "")
                    val f = safeResolveAsset(extRoot, rel) ?: continue
                    val txt = readFileBounded(f) ?: continue
                    fullCss.append(txt).append('\n')
                }
            } catch (_: Exception) {}
            if (cssStr.isNotBlank()) fullCss.append(cssStr)
            val finalCss = fullCss.toString()
            if (finalCss.isBlank()) return
            val js = "window.__extInjectCssMsg && window.__extInjectCssMsg(${JSONObject.quote(id)}, $frameId, ${JSONObject.quote(finalCss)});"
            val wv = if (targetTabId > 0) registeredTabs[targetTabId]?.webViewRef?.get() else registeredTabs.values.firstOrNull()?.webViewRef?.get()
            evalOnWebView(wv, js)
        }

        @JavascriptInterface
        fun captureVisibleTabAsync(extId: String, capId: String) {
            val id = sanitizeId(extId)
            uiHandler.post {
                val wv = registeredTabs.values.firstOrNull()?.webViewRef?.get()
                val bgWv = bgWebViews[id]
                if (wv == null || wv.width <= 0 || wv.height <= 0 || bgWv == null) {
                    evalOnWebView(bgWv, "window.__extBgDeliverTabResponse && window.__extBgDeliverTabResponse(${JSONObject.quote(capId)}, '', '');")
                    return@post
                }
                try {
                    val bmp = Bitmap.createBitmap(wv.width, wv.height, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    wv.draw(canvas)
                    fetchExecutor.execute {
                        val dataUrl = try {
                            val baos = ByteArrayOutputStream()
                            bmp.compress(Bitmap.CompressFormat.JPEG, 88, baos)
                            bmp.recycle()
                            "data:image/jpeg;base64," + Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                        } catch (_: Exception) {
                            ""
                        }
                        evalOnWebView(bgWv, "window.__extBgDeliverTabResponse && window.__extBgDeliverTabResponse(${JSONObject.quote(capId)}, ${JSONObject.quote(dataUrl)}, '');")
                    }
                } catch (_: Throwable) {
                    evalOnWebView(bgWv, "window.__extBgDeliverTabResponse && window.__extBgDeliverTabResponse(${JSONObject.quote(capId)}, '', '');")
                }
            }
        }

        @JavascriptInterface
        fun nativeFetchAsync(
            extId: String,
            callerTabId: Int,
            fromBg: Boolean,
            fetchId: String,
            url: String,
            method: String,
            headersJson: String,
            bodyB64: String
        ) {
            val id = sanitizeId(extId)
            fetchExecutor.execute {
                val payloadStr = try {
                    val reqBuilder = Request.Builder().url(url)
                    var contentType = ""
                    val hdrsObj = try { JSONObject(headersJson) } catch (_: Exception) { JSONObject() }
                    val keys = hdrsObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = hdrsObj.optString(k, "")
                        if (k.equals("content-type", ignoreCase = true)) contentType = v
                        if (!k.equals("host", ignoreCase = true) && !k.equals("content-length", ignoreCase = true)) {
                            reqBuilder.header(k, v)
                        }
                    }
                    if (!hdrsObj.has("User-Agent") && !hdrsObj.has("user-agent")) {
                        reqBuilder.header("User-Agent", CHROME_UA)
                    }
                    val upperMethod = method.uppercase(Locale.US)
                    val reqBody = if (upperMethod == "GET" || upperMethod == "HEAD") {
                        null
                    } else {
                        val rawBytes = if (bodyB64.isNotEmpty()) Base64.decode(bodyB64, Base64.DEFAULT) else ByteArray(0)
                        rawBytes.toRequestBody(contentType.ifEmpty { "application/octet-stream" }.toMediaTypeOrNull())
                    }
                    reqBuilder.method(upperMethod, reqBody)
                    httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                        val respBytes = resp.body?.bytes() ?: ByteArray(0)
                        val respB64 = Base64.encodeToString(respBytes, Base64.NO_WRAP)
                        val respHeaders = JSONObject()
                        for (name in resp.headers.names()) {
                            respHeaders.put(name, resp.header(name) ?: "")
                        }
                        JSONObject().apply {
                            put("status", resp.code)
                            put("statusText", resp.message)
                            put("headers", respHeaders)
                            put("bodyB64", respB64)
                        }.toString()
                    }
                } catch (e: Exception) {
                    if (id.isNotEmpty()) appendLog(id, "NET_ERR", "${url.take(80)} -> ${e.message}")
                    JSONObject().put("error", e.message ?: "Network error").toString()
                }

                val js = if (fromBg) {
                    "window.__extDeliverNativeFetch && window.__extDeliverNativeFetch(${JSONObject.quote(fetchId)}, ${JSONObject.quote(payloadStr)});"
                } else {
                    "window.__extDeliverNativeFetch && window.__extDeliverNativeFetch(${JSONObject.quote(fetchId)}, ${JSONObject.quote(payloadStr)}); window.postMessage({__extBus:true, kind:'fetchDone', fetchId:${JSONObject.quote(fetchId)}, payloadJson:${JSONObject.quote(payloadStr)}}, '*');"
                }
                val targetWv = if (fromBg) {
                    bgWebViews[id]
                } else {
                    registeredTabs[callerTabId]?.webViewRef?.get() ?: registeredTabs.values.firstOrNull()?.webViewRef?.get()
                }
                evalOnWebView(targetWv, js)
            }
        }
    }
}
