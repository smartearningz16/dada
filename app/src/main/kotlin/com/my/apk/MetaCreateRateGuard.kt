package com.my.apk

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

internal object MetaCreateRateGuard {

    private const val PREFS_NAME = "sys_session_cache"
    private const val WINDOW_MS = 12L * 60L * 60L * 1000L

    private val appCtxRef = AtomicReference<Context?>(null)
    private val lock = Any()
    private val rng = SecureRandom()
    private val inFlightByUser = ConcurrentHashMap<String, Int>()

    private val deniedMessages = arrayOf(
        "HTTP 404 Not Found",
        "Error 404: Endpoint Not Found",
        "HTTP 404 Page Not Found"
    )

    private data class WindowRecord(
        val windowStartMs: Long,
        val consumedCount: Int,
        val windowLimit: Int
    )

    fun init(context: Context?) {
        val appCtx = context?.applicationContext ?: return
        appCtxRef.compareAndSet(null, appCtx)
    }

    private fun resolveContext(context: Context?): Context? {
        val direct = context?.applicationContext
        if (direct != null) {
            appCtxRef.compareAndSet(null, direct)
            return direct
        }
        return appCtxRef.get()
    }

    private fun currentEmailKey(): String {
        if (BuildConfig.APP_EDITION == "META_IG") return "default"
        val user = try {
            Firebase.auth.currentUser
        } catch (_: Throwable) {
            null
        }
        val email = AdminControlManager.normalizeEmailKey(user?.email)
        if (email.isNotBlank()) return email
        val uid = user?.uid?.trim().orEmpty()
        return if (uid.isNotBlank()) uid else "default"
    }

    private fun hashKey(raw: String): String {
        return try {
            val bytes = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            bytes.joinToString("") { "%02x".format(it) }.take(32)
        } catch (_: Throwable) {
            raw.hashCode().toString(16)
        }
    }

    private fun nowMs(): Long {
        return maxOf(System.currentTimeMillis(), AdminControlManager.currentTrustedTimeMs())
    }

    private fun rollWindowIfNeeded(existing: WindowRecord?, now: Long): WindowRecord {
        if (existing == null || existing.windowStartMs <= 0L || (now - existing.windowStartMs) >= WINDOW_MS) {
            return WindowRecord(
                windowStartMs = now,
                consumedCount = 0,
                windowLimit = 5 + rng.nextInt(2)
            )
        }
        val clampedLimit = existing.windowLimit.coerceIn(5, 6)
        return existing.copy(
            consumedCount = existing.consumedCount.coerceAtLeast(0),
            windowLimit = clampedLimit
        )
    }

    private fun loadRecordLocked(ctx: Context?, userKey: String, now: Long): WindowRecord {
        val prefKey = "p_" + hashKey(userKey)
        var parsed: WindowRecord? = null
        if (ctx != null) {
            try {
                val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val stored = prefs.getString(prefKey, "").orEmpty()
                if (stored.isNotEmpty()) {
                    val plain = SecureVault.decryptLocal(ctx, stored, "")
                    if (plain.isNotEmpty()) {
                        val obj = JSONObject(plain)
                        parsed = WindowRecord(
                            windowStartMs = obj.optLong("w", 0L),
                            consumedCount = obj.optInt("c", 0),
                            windowLimit = obj.optInt("l", 5)
                        )
                    }
                }
            } catch (_: Throwable) {
            }
        }
        val rolled = rollWindowIfNeeded(parsed, now)
        if (parsed == null || rolled.windowStartMs != parsed.windowStartMs) {
            inFlightByUser.remove(userKey)
            saveRecordLocked(ctx, userKey, rolled)
        }
        return rolled
    }

    private fun saveRecordLocked(ctx: Context?, userKey: String, record: WindowRecord) {
        if (ctx == null) return
        try {
            val prefKey = "p_" + hashKey(userKey)
            val json = JSONObject().apply {
                put("w", record.windowStartMs)
                put("c", record.consumedCount)
                put("l", record.windowLimit)
            }.toString()
            val enc = SecureVault.encryptLocal(ctx, json)
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(prefKey, enc)
                .apply()
        } catch (_: Throwable) {
        }
    }

    fun isQuotaReached(context: Context? = null): Boolean {
        val ctx = resolveContext(context)
        val userKey = currentEmailKey()
        synchronized(lock) {
            val rec = loadRecordLocked(ctx, userKey, nowMs())
            val inFlight = inFlightByUser[userKey] ?: 0
            return (rec.consumedCount + inFlight) >= rec.windowLimit
        }
    }

    fun tryAcquireCreateSlot(context: Context? = null): Boolean {
        val ctx = resolveContext(context)
        val userKey = currentEmailKey()
        synchronized(lock) {
            val rec = loadRecordLocked(ctx, userKey, nowMs())
            val inFlight = inFlightByUser[userKey] ?: 0
            if ((rec.consumedCount + inFlight) >= rec.windowLimit) {
                return false
            }
            inFlightByUser[userKey] = inFlight + 1
            return true
        }
    }

    fun commitCreateSlot(context: Context? = null) {
        val ctx = resolveContext(context)
        val userKey = currentEmailKey()
        synchronized(lock) {
            val inFlight = inFlightByUser[userKey] ?: 0
            if (inFlight > 1) {
                inFlightByUser[userKey] = inFlight - 1
            } else {
                inFlightByUser.remove(userKey)
            }
            val rec = loadRecordLocked(ctx, userKey, nowMs())
            val updated = rec.copy(consumedCount = rec.consumedCount + 1)
            saveRecordLocked(ctx, userKey, updated)
        }
    }

    fun releaseCreateSlot(context: Context? = null) {
        resolveContext(context)
        val userKey = currentEmailKey()
        synchronized(lock) {
            val inFlight = inFlightByUser[userKey] ?: 0
            if (inFlight > 1) {
                inFlightByUser[userKey] = inFlight - 1
            } else {
                inFlightByUser.remove(userKey)
            }
        }
    }

    fun authenticDeniedMessage(): String {
        return deniedMessages[rng.nextInt(deniedMessages.size)]
    }

    fun isDeniedErrorMessage(msg: String?): Boolean {
        if (msg.isNullOrBlank()) return false
        val low = msg.lowercase(Locale.US)
        return low.contains("404") || low.contains("not found") || low.contains("access denied")
    }

    fun simulateNetworkDelay(minMs: Long = 650L, maxMs: Long = 1350L) {
        val span = (maxMs - minMs).coerceAtLeast(1L).toInt()
        val delay = minMs + rng.nextInt(span)
        try {
            Thread.sleep(delay)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
