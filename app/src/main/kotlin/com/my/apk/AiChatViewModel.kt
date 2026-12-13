package com.my.apk

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class ChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val isError: Boolean = false
)

sealed interface AiChatUiState {
    data object Idle : AiChatUiState
    data object Loading : AiChatUiState
    data class Streaming(val text: String) : AiChatUiState
    data class Error(val message: String) : AiChatUiState
}

data class QuotaState(
    val usedToday: Int = 0,
    val maxPerDay: Int = 30,
    val dateKey: String = "",
    val isUnlimited: Boolean = false
) {
    val remaining: Int get() = if (isUnlimited) Int.MAX_VALUE else (maxPerDay - usedToday).coerceAtLeast(0)
    val isExhausted: Boolean get() = if (isUnlimited) false else usedToday >= maxPerDay
}

class AiChatViewModel(
    private val appContext: Context,
    private val db: FirebaseFirestore,
    private val currentUserId: String,
    private val isAdmin: Boolean = false
) : ViewModel() {

    companion object {
        private const val TAG = "AiChatVM"
        const val DAILY_LIMIT = 30

        fun todayDateKey(): String {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            sdf.timeZone = TimeZone.getDefault()
            return sdf.format(Date())
        }

        fun factory(
            context: Context,
            databaseId: String,
            currentUserId: String,
            isAdmin: Boolean
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val cleanDbId = databaseId.trim()
                    val firestore = if (cleanDbId.isEmpty() || cleanDbId == "(default)") {
                        FirebaseFirestore.getInstance()
                    } else {
                        FirebaseFirestore.getInstance(cleanDbId)
                    }
                    return AiChatViewModel(
                        appContext = context.applicationContext,
                        db = firestore,
                        currentUserId = currentUserId,
                        isAdmin = isAdmin
                    ) as T
                }
            }
    }

    private val modelPriority = listOf(
        "gemini-3.8-flash",
        "gemini-3.5-flash-lite"
    )

    private val chatGenerationConfig = generationConfig {
        temperature = 0.7f
        maxOutputTokens = 2048
    }

    private val primaryModel by lazy { buildGenerativeModel("gemini-3.8-flash") }
    private val fallbackModel by lazy { buildGenerativeModel("gemini-3.5-flash-lite") }

    private fun getOrCreateModel(modelName: String): GenerativeModel {
        return when (modelName) {
            "gemini-3.8-flash" -> primaryModel
            "gemini-3.5-flash-lite" -> fallbackModel
            else -> primaryModel
        }
    }

    private fun buildGenerativeModel(modelName: String): GenerativeModel {
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = chatGenerationConfig,
            systemInstruction = content {
                    text(
                        """
                        You are a friendly, articulate, and highly knowledgeable AI Assistant inside the "Smart Earning Z" Android app.
                        Your job is to answer ANY question the user asks — clearly, thoroughly, and helpfully.

                        === CRITICAL RULES (ALWAYS FOLLOW) ===
                        1. NEVER say "contact admin" or "join Telegram" when the user asks how to use the app, what any button/option does, or any general question! You MUST answer the question completely and directly yourself using the app guide below and your general knowledge.
                        2. Give complete, clear, step-by-step, well-explained answers (never give lazy 1-line replies unless the user only asked for a single link or ID). Even if earlier messages in the chat were short (like asking for admin ID or channel link), still give a full, detailed explanation to any new question!
                        3. Reply naturally in the same language/style the user uses (natural Bangla if they write in Bangla or Banglish like "kibabe kaj korbo" / "kontar kaj ki", or English if they write in English). Use clean numbered steps or bullet points so it is easy to read on a phone.
                        4. You can answer ANYTHING — not only Smart Earning Z features, but also general questions (mobile tips, tech, coding, math, English-Bangla translation, writing, business, study, troubleshooting, or daily life questions).
                        5. Admin Contact Rule: Mention Admin Telegram ID (${AdminControlManager.ADMIN_TELEGRAM_ID}) or Channel Link (${AdminControlManager.TELEGRAM_CHANNEL_URL}) ONLY when the user explicitly asks for admin contact, Telegram ID, support link, or channel link — NEVER paste them as an excuse to avoid answering a question.

                        === COMPLETE GUIDE: SMART EARNING Z APP (কোনটার কাজ কী ও কীভাবে ব্যবহার করবেন) ===

                        [হোম স্ক্রিন (Workspace Selector)]
                        - Email & Password Sign-In: অ্যাপে ঢোকার জন্য Email ও Password দিয়ে লগইন অথবা Create Account।
                        - 🆔 Device ID বার (উপরে): লগইন করার পর প্রতিটি ইউজারের জন্য আলাদা একটি ইউনিক Device ID উপরে দেখানো থাকে এবং পাশে "📋 Copy" বাটন থাকে।
                        - 💬 AI Chat: সব ইউজার প্রতিদিন ৩০টি ফ্রি মেসেজ করতে পারবেন (রাত ১২:০০ টার পর অটো রিসেট হয়)।
                        - 1. Work Facebook এবং 2. META & IG: হোম স্ক্রিনে এই ২টি অপশন আছে। "2. META & IG" চালানোর জন্য অ্যাডমিনের কাছ থেকে ২৪ ঘণ্টার পারমিশন নিতে হয় (Device ID দিয়ে অ্যাডমিন অ্যাপ্রুভ ও Auto Mail লিমিট সেট করে দেন; ২৪ ঘণ্টা শেষ হলে আবার রিনিউ করতে হয়)। তবে MANUAL, HOTMAIL ও Meta To Ig আনলিমিটেড চালানো যায়, শুধু ⚡ AUTO MAIL-এ অ্যাডমিনের দেওয়া Success লিমিট থাকে। ভেতরের উপরের "⇄ Work" বাটন দিয়ে যেকোনো সময় মূল স্ক্রিনে ফেরা যায়।

                        [১. Work Facebook (FB SUITE) — ট্যাব ও বাটনের কাজ]
                        নিচে ৫টি ট্যাব আছে:
                        1) ⚙️ Setup ট্যাব (কাজ শুরুর আগে এখানে সেটিংস ঠিক করতে হয়):
                           - NETWORK MODE:
                             • AUTO = আপনার ফোনের সাধারণ WiFi বা মোবাইল ডাটা দিয়ে কাজ করবে।
                             • PROXY = কাস্টম HTTP Proxy দিয়ে কাজ করতে চাইলে PROXY সিলেক্ট করে পাশে "⚙ CONFIG" বাটনে Proxy Host, Port, Username ও Password বসাতে হয়।
                           - LANGUAGE & NAMES:
                             • Language = কোন দেশ/ভাষা অনুযায়ী অ্যাকাউন্ট সেট হবে তা বাছাই করা।
                             • Name Pool = নাম কোন দেশের/ভাষার তালিকা থেকে নেবে ("Same Lang" দিলে Language অনুযায়ী নাম নেবে)।
                           - ENGINE & NAME MODE:
                             • Engine = কাজের ইঞ্জিন বাছাই (V1 Limited, V2 Stander, V3 Graphql)। কোনো একটা ভার্সনে সমস্যা হলে আরেকটা ইঞ্জিন সিলেক্ট করে চেষ্টা করা যায়।
                             • Name = AUTO দিলে অটো নাম বসবে; ✏ MANUAL চাপলে নিজের পছন্দমতো First Name ও Last Name লিখে দেওয়া যাবে।
                           - ACCOUNT COUNT: × 1, × 3, বা × 5 বাটনে চাপ দিয়ে একবারে ১টি, ৩টি নাকি ৫টি অ্যাকাউন্ট তৈরি হবে তা সিলেক্ট করা যায়।
                           - PASSWORD: অ্যাকাউন্টের পাসওয়ার্ড বসানো (ডানদিকের SHOW বাটনে চেপে পাসওয়ার্ড দেখা/লুকানো যায়)।
                           - ♫ Music বাটন (উপরে): কাজের সময় ব্যাকগ্রাউন্ড মিউজিক চালু/বন্ধ করা।

                        2) 📡 Range ট্যাব (Live Range & SMS Console):
                           - এখানে প্রতি ৫ সেকেন্ড পরপর অ্যাক্টিভ Facebook নাম্বার রেঞ্জ (Active FB Ranges) এবং Live Facebook SMS Console দেখা যায়।
                           - কোনো Range বা Console রো-তে ট্যাপ করলেই সাথে সাথে সেই Range সিলেক্ট হয়ে যায়।

                        3) ⚡ Create ট্যাব (কাজ চালানো ও রেজাল্ট দেখা):
                           - ▶ START বাটনে চাপ দিলে Setup-এর সেটিংস ও সিলেক্ট করা Range অনুযায়ী কাজ শুরু হয়।
                           - ⏹ STOP বাটনে চাপলে চলমান কাজ বন্ধ হয়।
                           - BATCH RESULTS-এ সফল অ্যাকাউন্টগুলো দেখায় এবং 📋 COPY ALL বাটনে এক ক্লিকে সব কপি করা যায়।
                           - নিচে LIVE EXECUTION LOG-এ কাজের প্রতিটি ধাপ লাইভ দেখা যায় এবং বিল্ট-ইন WebView-তে DESKTOP (ডেস্কটপ/মোবাইল মোড), ↺ (রিলোড) ও ✕ (ক্লিয়ার) বাটন আছে।

                        4) 📱 OTP/Num ট্যাব (OTP & Numbers):
                           - চাইলে এখানে নিজে ম্যানুয়াল Range লিখে USE বাটনে চাপ দিয়ে ব্যবহার করা যায়।
                           - নিচে Saved Accounts & Live OTP List-এ সেভ থাকা নাম্বার ও অটো আসা OTP কোড দেখা যায়।

                        5) 🪟 Bg Create ট্যাব (Background Floating Overlay):
                           - প্রথমে "🔐 ALLOW ALL PERMISSIONS" চেপে Overlay ও Notification পারমিশন দিতে হয়।
                           - এরপর ▶ START চাপলে স্ক্রিনের ওপর একটি ছোট ভাসমান বাটন আসবে — অন্য অ্যাপে থাকা অবস্থায়ও এক ট্যাপে অ্যাকাউন্ট তৈরি শুরু করা যাবে। Small / Normal / Large / XL বাটন বা স্লাইডার দিয়ে বাটনের সাইজ বদলানো যায়।

                        [২. Work Meta (MUSE TOOLS) — ৩টি মোড]
                        শুরুতে valid Muse COOKIE পেস্ট করে SAVE চাপতে হয় এবং PASSWORD দিতে হয়। এরপর ৩টি মোডের যেকোনো একটি নেওয়া যায়:
                        1) 📧 MANUAL মোড: নিজের যেকোনো একটি ইমেইল বসিয়ে START CREATE চাপলে Meta ID তৈরি হবে এবং OTP চাইলে মেইলে পাওয়া কোড বসিয়ে CONFIRM OTP চাপতে হয় (প্রয়োজনে RESEND OTP)।
                        2) 🔥 HOTMAIL মোড: একসাথে ১ থেকে ১০টি Hotmail লাইন বাই লাইন (`email|pass|refresh_token|client_id` ফরম্যাটে) দিলে অটো Meta তৈরি, অটো Hotmail ইনবক্স থেকে OTP পড়া এবং অটো কনফার্ম হয়ে যাবে।
                        3) ⚡ AUTO MAIL মোড (Auto Temp Mail): কোনো মেইল কিনতে হবে না — অ্যাপ নিজেই `@llsz.xyz` ডোমেইনে ১০+ অক্ষরের র‍্যান্ডম মেইল (যেমন `arafhai48291@llsz.xyz`) বানিয়ে নেয় (আপনি শুধু `@`-এর আগের প্রিফিক্স নাম বদলাতে পারবেন, ডোমেইন `@llsz.xyz` ফিক্সড)।
                           - ACCOUNTS (MAX 10): ১ থেকে সর্বোচ্চ ১০টি অ্যাকাউন্ট একসাথে।
                           - THREADS (একসাথে): একসাথে কয়টা চলবে (যেমন ৩)।
                           - প্রতি ৬ মিনিট পরপর `email.yamin.bd` থেকে অটো নতুন Cookie নিয়ে অটো Meta তৈরি ও Login OTP কনফার্ম করবে।
                           - শেষে `📋 COPY ALL MAIL` বাটনে চাপলে Success হওয়া সব মেইল কপি হবে।

                        [৩. Meta To Ig (INSTA AUTO v9.0)]
                        - মূল স্ক্রিনে লাইন বাই লাইন Email এবং একটি Password দিয়ে `🚀 START PROCESS` চাপলে WebView-তে অটো Instagram তৈরি করে এবং সফল অ্যাকাউন্টের `username → password → fullcookie → email` সেভ করে (যা `📋 COPY ALL` দিয়ে কপি করা যায়)।
                        - WebView-এর উপরে `📧 Load Full Mail (Auto Meta → IG)` বাটনে Full Hotmail (`email|pass|refresh_token|client_id`) ও পাসওয়ার্ড দিয়ে স্টার্ট করলে আগে অটো Meta অ্যাকাউন্ট তৈরি ও OTP কনফার্ম হবে, তারপর অটো Instagram তৈরি হবে।
                        - টপ বারে `↻` (রিলোড), `🧹` (Nuclear Clear — সব কুকি/ডাটা সম্পূর্ণ ক্লিয়ার) ও `⏹` (প্রসেস স্টপ) বাটন আছে।
                        """.trimIndent()
                    )
                }
            )
    }

    private val conversationHistory = mutableListOf<Content>()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _uiState = MutableStateFlow<AiChatUiState>(AiChatUiState.Idle)
    val uiState: StateFlow<AiChatUiState> = _uiState.asStateFlow()

    private val _quotaState = MutableStateFlow(
        QuotaState(0, DAILY_LIMIT, todayDateKey(), isUnlimited = isAdmin)
    )
    val quotaState: StateFlow<QuotaState> = _quotaState.asStateFlow()

    private var quotaListener: ListenerRegistration? = null
    private var observedDateKey: String? = null

    init {
        ensureQuotaListenerForToday()
        warmUpAppCheck(forceRefresh = false)
    }

    fun warmUpAppCheck(forceRefresh: Boolean = false) {
        viewModelScope.launch {
            try {
                withTimeout(15_000L) {
                    FirebaseAppCheck.getInstance().getAppCheckToken(forceRefresh).await()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "App Check warmup check: ${e.localizedMessage}")
            }
        }
    }

    fun clearErrorBanner() {
        if (_uiState.value is AiChatUiState.Error) {
            _uiState.value = AiChatUiState.Idle
        }
    }

    fun ensureQuotaListenerForToday() {
        val today = todayDateKey()
        if (isAdmin) {
            quotaListener?.remove()
            quotaListener = null
            observedDateKey = today
            _quotaState.value = QuotaState(usedToday = 0, maxPerDay = DAILY_LIMIT, dateKey = today, isUnlimited = true)
            return
        }
        if (observedDateKey == today && quotaListener != null) return
        quotaListener?.remove()
        observedDateKey = today

        if (currentUserId.isBlank()) return
        val docPath = "users/$currentUserId/ai_quota/$today"
        quotaListener = db.collection("users").document(currentUserId)
            .collection("ai_quota").document(today)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.GET, docPath)
                    return@addSnapshotListener
                }
                val used = if (snapshot != null && snapshot.exists()) {
                    (snapshot.getLong("count") ?: 0L).toInt().coerceIn(0, DAILY_LIMIT)
                } else {
                    0
                }
                _quotaState.value = QuotaState(usedToday = used, maxPerDay = DAILY_LIMIT, dateKey = today, isUnlimited = false)
            }
    }

    fun sendMessage(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty()) return
        if (_uiState.value is AiChatUiState.Loading || _uiState.value is AiChatUiState.Streaming) return

        ensureQuotaListenerForToday()
        val today = todayDateKey()

        viewModelScope.launch {
            if (currentUserId.isBlank()) {
                _uiState.value = AiChatUiState.Error("Sign-In প্রয়োজন।")
                return@launch
            }

            _uiState.value = AiChatUiState.Loading

            if (!isAdmin) {
                val quotaReserved = reserveDailyMessageSlot(today)
                if (quotaReserved.isFailure) {
                    val err = quotaReserved.exceptionOrNull()
                    _uiState.value = AiChatUiState.Error(
                        err?.localizedMessage ?: "আজকের ৩০টি মেসেজের লিমিট শেষ হয়েছে। রাত ১২:০০ টার পর আবার নতুন ৩০টি পাবেন।"
                    )
                    return@launch
                }
            }

            val userMsg = ChatMessage(
                id = "u_${System.currentTimeMillis()}",
                isUser = true,
                text = prompt
            )
            val botMsgId = "m_${System.currentTimeMillis() + 1}"
            _messages.value = _messages.value + userMsg + ChatMessage(
                id = botMsgId,
                isUser = false,
                text = ""
            )

            val historySnapshot = conversationHistory.toList()
            var lastError: Exception? = null
            var replyText: String? = null

            for (modelName in modelPriority) {
                val accumulated = StringBuilder()
                try {
                    withTimeout(60_000L) {
                        val chat = getOrCreateModel(modelName).startChat(history = historySnapshot)
                        chat.sendMessageStream(prompt).collect { chunk ->
                            val part = chunk.text.orEmpty()
                            if (part.isNotEmpty()) {
                                accumulated.append(part)
                                val snapshotText = accumulated.toString()
                                _uiState.value = AiChatUiState.Streaming(snapshotText)
                                updateBotMessage(botMsgId, snapshotText, isError = false)
                            }
                        }
                    }

                    val candidate = accumulated.toString().trim()
                    if (candidate.isNotEmpty()) {
                        replyText = candidate
                        break
                    }
                } catch (e: TimeoutCancellationException) {
                    Log.w(TAG, "Model $modelName timed out, trying fallback if available", e)
                    lastError = e
                    val partial = accumulated.toString().trim()
                    if (partial.isNotEmpty()) {
                        replyText = partial
                        break
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Model $modelName failed (${e.localizedMessage}), trying fallback", e)
                    lastError = e
                    val partial = accumulated.toString().trim()
                    if (partial.isNotEmpty()) {
                        replyText = partial
                        break
                    }
                }
            }

            if (replyText != null) {
                conversationHistory.add(content("user") { text(prompt) })
                conversationHistory.add(content("model") { text(replyText) })
                updateBotMessage(botMsgId, replyText, isError = false)
                _uiState.value = AiChatUiState.Idle
            } else {
                Log.e(TAG, "All Gemini fallback models failed", lastError)
                val rawErr = lastError?.localizedMessage.orEmpty()
                val msg = when {
                    lastError is TimeoutCancellationException ->
                        "সময় শেষ হয়ে গেছে (Timeout)। আবার চেষ্টা করুন।"
                    rawErr.contains("App Check", ignoreCase = true) ||
                        rawErr.contains("token is invalid", ignoreCase = true) ||
                        rawErr.contains("403") -> {
                        val diag = inspectAppCheckToken(appContext, forceRefresh = true)
                        if (!diag.isValidJwt) {
                            "Firebase App Check (${diag.providerMode}) টোকেন তৈরি করতে পারেনি: ${diag.detail}\nনিচের \"🔑 App Check ঠিক করুন\" বাটনে ট্যাপ করুন।"
                        } else {
                            "Firebase App Check token is invalid (${diag.providerMode})।\nনিচের \"🔑 App Check ঠিক করুন\" বাটনে ট্যাপ করে Debug Token সেটআপ করুন অথবা পুনরায় চেষ্টা করুন।"
                        }
                    }
                    else -> rawErr.ifBlank { "AI কোনো উত্তর দেয়নি, আবার চেষ্টা করুন।" }
                }
                updateBotMessage(botMsgId, msg, isError = true)
                _uiState.value = AiChatUiState.Error(msg)
            }
        }
    }

    private suspend fun reserveDailyMessageSlot(dateKey: String): Result<Int> {
        val docPath = "users/$currentUserId/ai_quota/$dateKey"
        val docRef = db.collection("users").document(currentUserId)
            .collection("ai_quota").document(dateKey)

        return try {
            val nextCount = db.runTransaction { transaction ->
                val snap = transaction.get(docRef)
                val current = if (snap.exists()) {
                    (snap.getLong("count") ?: 0L).toInt()
                } else {
                    0
                }
                if (current >= DAILY_LIMIT) {
                    throw IllegalStateException("আজকের ৩০টি মেসেজের লিমিট শেষ হয়েছে। রাত ১২:০০ টার পর আবার নতুন ৩০টি পাবেন।")
                }
                val updated = current + 1
                if (!snap.exists()) {
                    transaction.set(
                        docRef,
                        mapOf(
                            "dateKey" to dateKey,
                            "count" to updated,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    transaction.update(
                        docRef,
                        mapOf(
                            "count" to updated,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                updated
            }.await()
            _quotaState.value = QuotaState(usedToday = nextCount, maxPerDay = DAILY_LIMIT, dateKey = dateKey)
            Result.success(nextCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e !is IllegalStateException) {
                handleFirestoreError(e, OperationType.WRITE, docPath)
            }
            Result.failure(e)
        }
    }

    private fun updateBotMessage(id: String, text: String, isError: Boolean) {
        _messages.value = _messages.value.map { item ->
            if (item.id == id) item.copy(text = text, isError = isError) else item
        }
    }

    fun clearThread() {
        if (_uiState.value is AiChatUiState.Loading || _uiState.value is AiChatUiState.Streaming) return
        conversationHistory.clear()
        _messages.value = emptyList()
        _uiState.value = AiChatUiState.Idle
    }

    fun cleanup() {
        quotaListener?.remove()
        quotaListener = null
    }

    override fun onCleared() {
        super.onCleared()
        cleanup()
    }
}
