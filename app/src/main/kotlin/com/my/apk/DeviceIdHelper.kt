package com.my.apk

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.provider.Settings
import android.widget.Toast
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale

object DeviceIdHelper {

    @SuppressLint("HardwareIds")
    fun getDeviceIdForUser(context: Context, uid: String): String {
        val cleanUid = uid.trim()
        if (cleanUid.isEmpty()) return ""

        val androidId = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
                ?.trim()
                .orEmpty()
        } catch (_: Exception) {
            ""
        }

        val prefs = context.getSharedPreferences("smart_earning_z_device_id", Context.MODE_PRIVATE)
        val fallbackSalt = prefs.getString("fallback_salt", null) ?: run {
            val generated = java.util.UUID.randomUUID().toString().replace("-", "").take(12)
            prefs.edit().putString("fallback_salt", generated).apply()
            generated
        }

        val hwPart = androidId.ifEmpty { fallbackSalt }
        val seed = "$hwPart|$cleanUid|SMART_EARNING_Z"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(seed.toByteArray(StandardCharsets.UTF_8))

        val hex = digest.joinToString("") { "%02X".format(it) }.take(12)
        return "SEZ-${hex.substring(0, 4)}-${hex.substring(4, 8)}-${hex.substring(8, 12)}"
    }

    fun normalizeDeviceId(raw: String): String {
        return raw.trim()
            .uppercase(Locale.US)
            .replace(Regex("\\s+"), "")
    }

    fun isValidDeviceId(deviceId: String): Boolean {
        return deviceId.length in 6..64 && deviceId.matches(Regex("^[a-zA-Z0-9_\\-]+$"))
    }

    fun copyToClipboard(context: Context, deviceId: String) {
        if (deviceId.isBlank()) return
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("DeviceId", deviceId))
        Toast.makeText(context, "✅ Device ID কপি হয়েছে: $deviceId", Toast.LENGTH_SHORT).show()
    }
}
