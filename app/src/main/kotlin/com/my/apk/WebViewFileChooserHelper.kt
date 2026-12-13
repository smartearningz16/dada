package com.my.apk

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.util.Locale

/**
 * Google Play compliant (zero-permission) Gallery / Photo Picker & File Upload helper for WebViews.
 * Supports single and multiple photo selection via Android Photo Picker / ACTION_GET_CONTENT
 * whenever any website triggers <input type="file"> or drag-and-drop upload zones.
 */
class WebViewFileChooserHelper(private val activity: AppCompatActivity) {

    private var pendingCallback: ValueCallback<Array<Uri>>? = null

    private val launcher: ActivityResultLauncher<Intent> =
        activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = pendingCallback
            pendingCallback = null
            if (callback == null) return@registerForActivityResult

            try {
                if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                    val data = result.data!!
                    val uris = ArrayList<Uri>()
                    val clip = data.clipData
                    if (clip != null) {
                        for (i in 0 until clip.itemCount) {
                            clip.getItemAt(i)?.uri?.let { uris.add(it) }
                        }
                    }
                    if (uris.isEmpty()) {
                        data.data?.let { uris.add(it) }
                    }
                    if (uris.isEmpty()) {
                        val parsed = WebChromeClient.FileChooserParams.parseResult(result.resultCode, data)
                        if (parsed != null && parsed.isNotEmpty()) {
                            callback.onReceiveValue(parsed)
                            return@registerForActivityResult
                        }
                    }
                    callback.onReceiveValue(if (uris.isNotEmpty()) uris.toTypedArray() else null)
                } else {
                    callback.onReceiveValue(null)
                }
            } catch (_: Throwable) {
                try {
                    callback.onReceiveValue(null)
                } catch (_: Throwable) {
                }
            }
        }

    fun enableUploadSettings(webView: WebView) {
        try {
            webView.settings.allowContentAccess = true
            webView.settings.allowFileAccess = true
        } catch (_: Throwable) {
        }
    }

    fun createWebChromeClient(): WebChromeClient {
        return object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                return handleShowFileChooser(filePathCallback, fileChooserParams)
            }
        }
    }

    fun handleShowFileChooser(
        filePathCallback: ValueCallback<Array<Uri>>?,
        fileChooserParams: WebChromeClient.FileChooserParams?
    ): Boolean {
        if (filePathCallback == null) return false

        pendingCallback?.let { stale ->
            try {
                stale.onReceiveValue(null)
            } catch (_: Throwable) {
            }
        }
        pendingCallback = filePathCallback

        val allowMultiple = fileChooserParams?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
        val normalizedTypes = normalizeAcceptTypes(fileChooserParams?.acceptTypes)

        return try {
            val intent = buildChooserIntent(normalizedTypes, allowMultiple)
            launcher.launch(intent)
            true
        } catch (_: Throwable) {
            try {
                val fallback = buildGetContentIntent("*/*", emptyArray(), allowMultiple)
                launcher.launch(Intent.createChooser(fallback, "Select Photo from Gallery"))
                true
            } catch (_: Throwable) {
                pendingCallback = null
                try {
                    filePathCallback.onReceiveValue(null)
                } catch (_: Throwable) {
                }
                false
            }
        }
    }

    private fun buildChooserIntent(acceptTypes: List<String>, allowMultiple: Boolean): Intent {
        val isWildcardOrEmpty = acceptTypes.isEmpty() || acceptTypes.any { it == "*/*" }
        val hasImage = acceptTypes.any { it.startsWith("image/") }
        val hasVideo = acceptTypes.any { it.startsWith("video/") }
        val isMediaOnly = !isWildcardOrEmpty &&
            acceptTypes.all { it.startsWith("image/") || it.startsWith("video/") }

        if (isMediaOnly) {
            val mediaMime = when {
                hasImage && !hasVideo -> "image/*"
                hasVideo && !hasImage -> "video/*"
                else -> "*/*"
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val pickIntent = Intent(MediaStore.ACTION_PICK_IMAGES).apply {
                    if (mediaMime != "*/*") {
                        type = mediaMime
                    }
                    if (allowMultiple) {
                        putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, MediaStore.getPickImagesMaxLimit())
                    }
                }
                if (pickIntent.resolveActivity(activity.packageManager) != null) {
                    return pickIntent
                }
            }
            val getContent = buildGetContentIntent(
                mediaMime,
                if (mediaMime == "*/*") arrayOf("image/*", "video/*") else emptyArray(),
                allowMultiple
            )
            return Intent.createChooser(getContent, "Select Photo from Gallery")
        }

        if (isWildcardOrEmpty) {
            val getContent = buildGetContentIntent("*/*", arrayOf("image/*", "video/*", "*/*"), allowMultiple)
            val chooser = Intent.createChooser(getContent, "Select Photo / File")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val galleryPicker = Intent(MediaStore.ACTION_PICK_IMAGES).apply {
                    type = "image/*"
                    if (allowMultiple) {
                        putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, MediaStore.getPickImagesMaxLimit())
                    }
                }
                if (galleryPicker.resolveActivity(activity.packageManager) != null) {
                    chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(galleryPicker))
                }
            }
            return chooser
        }

        val mimeArray = acceptTypes.toTypedArray()
        val primaryType = if (mimeArray.size == 1) mimeArray[0] else "*/*"
        val extraMimes = if (mimeArray.size > 1) mimeArray else emptyArray()
        val getContent = buildGetContentIntent(primaryType, extraMimes, allowMultiple)
        return Intent.createChooser(getContent, "Select File")
    }

    private fun buildGetContentIntent(
        primaryMime: String,
        extraMimes: Array<String>,
        allowMultiple: Boolean
    ): Intent {
        return Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = primaryMime
            if (extraMimes.isNotEmpty()) {
                putExtra(Intent.EXTRA_MIME_TYPES, extraMimes)
            }
            if (allowMultiple) {
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
        }
    }

    private fun normalizeAcceptTypes(rawTypes: Array<String>?): List<String> {
        if (rawTypes == null || rawTypes.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        val mimeMap = MimeTypeMap.getSingleton()
        for (raw in rawTypes) {
            val parts = raw.split(",")
            for (part in parts) {
                val clean = part.trim().lowercase(Locale.US)
                if (clean.isEmpty()) continue
                if (clean.startsWith(".")) {
                    val ext = clean.substring(1)
                    val mapped = mimeMap.getMimeTypeFromExtension(ext)
                    if (!mapped.isNullOrBlank()) {
                        out.add(mapped.lowercase(Locale.US))
                    } else if (ext in setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "svg")) {
                        out.add("image/*")
                    }
                } else {
                    out.add(clean)
                }
            }
        }
        return out.toList()
    }
}
