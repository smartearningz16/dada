package com.my.apk

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch

class AiChatActivity : AppCompatActivity() {

    private var adminGuard: AdminControlManager.GuardHandle? = null
    private lateinit var viewModel: AiChatViewModel

    private lateinit var tvQuotaBadge: TextView
    private lateinit var tvStatusBanner: TextView
    private lateinit var btnAppCheckHelp: Button
    private lateinit var chatScroll: ScrollView
    private lateinit var messagesContainer: LinearLayout
    private lateinit var etPrompt: EditText
    private lateinit var btnSend: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        AdminControlManager.init(this)

        val user = Firebase.auth.currentUser
        if (user == null || user.uid.isBlank()) {
            Toast.makeText(this, "AI Chat ব্যবহার করতে আগে Sign-In করুন।", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val isAdminUser = AdminControlManager.isCurrentUserAdmin()
        viewModel = ViewModelProvider(
            this,
            AiChatViewModel.factory(
                context = this,
                databaseId = getString(R.string.firestore_database_id),
                currentUserId = user.uid,
                isAdmin = isAdminUser
            )
        )[AiChatViewModel::class.java]

        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0D0E"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }

        // Top Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0E1315"))
            setPadding((12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val btnBack = Button(this).apply {
            text = "←"
            contentDescription = "Back to workspace"
            textSize = 16f
            setTextColor(Color.parseColor("#67E8F9"))
            setBackgroundResource(R.drawable.bg_btn_blue_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            minimumWidth = (48 * d).toInt()
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                (48 * d).toInt(),
                (48 * d).toInt()
            ).apply { marginEnd = (10 * d).toInt() }
            setOnClickListener { finish() }
        }
        header.addView(btnBack)

        val headerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerCol.addView(TextView(this).apply {
            text = "SMART EARNING Z • AI CHAT"
            textSize = 15f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
        })
        tvQuotaBadge = TextView(this).apply {
            text = if (isAdminUser) {
                "👑 Admin Mode • Unlimited Chat"
            } else {
                "বাকি: 30 / 30 • রাত ১২টায় রিসেট"
            }
            textSize = 11f
            setTextColor(Color.parseColor(if (isAdminUser) "#FBBF24" else "#34D399"))
            setTypeface(monoFont, Typeface.BOLD)
            if (BuildConfig.DEBUG) {
                setOnLongClickListener {
                    showAppCheckHelpDialog()
                    true
                }
            }
        }
        headerCol.addView(tvQuotaBadge)
        header.addView(headerCol)

        val btnClear = Button(this).apply {
            text = "New"
            contentDescription = "Start new chat conversation"
            textSize = 12f
            setTextColor(Color.parseColor("#E2E8F0"))
            setBackgroundResource(R.drawable.bg_btn_unselected)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumWidth = (48 * d).toInt()
            minimumHeight = (48 * d).toInt()
            setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (48 * d).toInt()
            )
            setOnClickListener { viewModel.clearThread() }
        }
        header.addView(btnClear)
        root.addView(header)

        // Telegram Contact Strip
        val tgStrip = TextView(this).apply {
            text = "Admin: ${AdminControlManager.ADMIN_TELEGRAM_ID}  •  Official Channel ↗"
            contentDescription = "Open official channel"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#67E8F9"))
            setBackgroundColor(Color.parseColor("#12171A"))
            setTypeface(monoFont, Typeface.BOLD)
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AdminControlManager.TELEGRAM_CHANNEL_URL)))
                } catch (_: Exception) {
                }
            }
        }
        root.addView(tgStrip)

        // Error / Limit Banner
        tvStatusBanner = TextView(this).apply {
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FDA4AF"))
            setBackgroundResource(R.drawable.bg_card_rose)
            setTypeface(sansFont, Typeface.BOLD)
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins((12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt(), 0)
            }
        }
        root.addView(tvStatusBanner)

        btnAppCheckHelp = Button(this).apply {
            text = "🔑 App Check ঠিক করুন (Debug Token / Retry)"
            contentDescription = "Fix Firebase App Check token"
            textSize = 12f
            setTextColor(Color.parseColor("#FCD34D"))
            setBackgroundResource(R.drawable.bg_btn_amber_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            ).apply {
                setMargins((12 * d).toInt(), (6 * d).toInt(), (12 * d).toInt(), 0)
            }
            setOnClickListener { showAppCheckHelpDialog() }
        }
        root.addView(btnAppCheckHelp)

        // Scrollable Messages Thread
        chatScroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        messagesContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
        }
        chatScroll.addView(messagesContainer)
        root.addView(chatScroll)

        // Composer Row
        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0E1315"))
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        etPrompt = EditText(this).apply {
            hint = "যেকোনো প্রশ্ন লিখুন..."
            contentDescription = "Enter chat message"
            setBackgroundResource(R.drawable.bg_input_surface)
            setTextColor(Color.parseColor("#FFFFFF"))
            setHintTextColor(Color.parseColor("#64748B"))
            textSize = 14f
            typeface = sansFont
            maxLines = 4
            imeOptions = EditorInfo.IME_ACTION_SEND
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            ).apply { marginEnd = (8 * d).toInt() }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    submitPrompt()
                    true
                } else {
                    false
                }
            }
        }
        composer.addView(etPrompt)

        btnSend = Button(this).apply {
            text = "Send"
            contentDescription = "Send message to Gemini AI"
            textSize = 13f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumWidth = (64 * d).toInt()
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (48 * d).toInt()
            )
            setOnClickListener { submitPrompt() }
        }
        composer.addView(btnSend)
        root.addView(composer)

        setContentView(root)

        adminGuard = AdminControlManager.attachActivityGuard(
            activity = this,
            workKey = AdminControlManager.WORK_AI_CHAT,
            allowSwitchWork = true
        )

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.messages.collect { list ->
                        renderMessages(list, d, sansFont, monoFont)
                    }
                }
                launch {
                    viewModel.quotaState.collect { quota ->
                        if (quota.isUnlimited) {
                            tvQuotaBadge.text = "👑 Admin Mode • Unlimited Chat"
                            tvQuotaBadge.setTextColor(Color.parseColor("#FBBF24"))
                            if (viewModel.uiState.value !is AiChatUiState.Error) {
                                tvStatusBanner.visibility = View.GONE
                            }
                            updateComposerEnabled(viewModel.uiState.value, quota)
                        } else {
                            tvQuotaBadge.text = "বাকি: ${quota.remaining} / ${quota.maxPerDay} • রাত ১২টায় রিসেট"
                            if (quota.isExhausted) {
                                tvQuotaBadge.setTextColor(Color.parseColor("#FDA4AF"))
                                tvStatusBanner.text = "আজকের ৩০টি মেসেজের লিমিট শেষ হয়েছে। রাত ১২:০০ টার পর আবার নতুন ৩০টি পাবেন।"
                                tvStatusBanner.visibility = View.VISIBLE
                                btnSend.isEnabled = false
                                btnSend.alpha = 0.5f
                            } else {
                                tvQuotaBadge.setTextColor(Color.parseColor("#34D399"))
                                if (viewModel.uiState.value !is AiChatUiState.Error) {
                                    tvStatusBanner.visibility = View.GONE
                                }
                                updateComposerEnabled(viewModel.uiState.value, quota)
                            }
                        }
                    }
                }
                launch {
                    viewModel.uiState.collect { state ->
                        val quota = viewModel.quotaState.value
                        updateComposerEnabled(state, quota)
                        when (state) {
                            is AiChatUiState.Error -> {
                                tvStatusBanner.text = state.message
                                tvStatusBanner.visibility = View.VISIBLE
                                val isAppCheckErr = state.message.contains("App Check", ignoreCase = true) ||
                                    state.message.contains("token is invalid", ignoreCase = true)
                                btnAppCheckHelp.visibility = if (isAppCheckErr && BuildConfig.DEBUG) View.VISIBLE else View.GONE
                            }
                            is AiChatUiState.Idle -> {
                                btnAppCheckHelp.visibility = View.GONE
                                if (!quota.isExhausted) {
                                    tvStatusBanner.visibility = View.GONE
                                }
                            }
                            else -> Unit
                        }
                    }
                }
            }
        }
    }

    private fun showAppCheckHelpDialog() {
        val d = resources.displayMetrics.density
        val debugToken = getOrCreateLocalDebugToken(this)
        val hasSecretsToken = getSecretsPanelDebugToken() != null
        val currentMode = when {
            isManualDebugProviderActive(this) -> "বর্তমান মোড: Debug Token Provider (Local)"
            hasSecretsToken -> "বর্তমান মোড: Debug Token Provider (Secrets Panel)"
            else -> "বর্তমান মোড: Fraud Defense (reCAPTCHA Enterprise)"
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * d).toInt(), (12 * d).toInt(), (20 * d).toInt(), (4 * d).toInt())
        }

        val tvInfo = TextView(this).apply {
            text = "$currentMode\n\n" +
                "১) Firebase Console → App Check → Apps → com.my.apk (⋮) → Manage debug tokens থেকে পাওয়া আপনার নিজের Debug Token নিচের বক্সে পেস্ট করে \"🔑 Save ও চালু করুন\" চাপুন:\n\n" +
                "অথবা নিচের অটো জেনারেটেড টোকেন কপি করে Console-এ Add করতে পারেন:\n$debugToken"
            textSize = 12.5f
            setTextIsSelectable(true)
        }
        container.addView(tvInfo)

        val etCustomToken = EditText(this).apply {
            hint = "আপনার Debug Token পেস্ট করুন (যেমন: XXXXXXXX-...)"
            contentDescription = "Enter Firebase App Check debug token"
            setText(if (isManualDebugProviderActive(this@AiChatActivity)) debugToken else "")
            setSingleLine(true)
            textSize = 12.5f
            typeface = ResourcesCompat.getFont(this@AiChatActivity, R.font.jetbrains_mono)
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (10 * d).toInt()
            }
        }
        container.addView(etCustomToken)

        val btnCopyAuto = Button(this).apply {
            text = "📋 অটো Token কপি করুন"
            contentDescription = "Copy auto generated App Check debug token"
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (8 * d).toInt()
            }
            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("AppCheckDebugToken", debugToken))
                Toast.makeText(this@AiChatActivity, "টোকেন কপি হয়েছে!", Toast.LENGTH_SHORT).show()
            }
        }
        container.addView(btnCopyAuto)

        AlertDialog.Builder(this)
            .setTitle("Firebase App Check সেটআপ")
            .setView(container)
            .setPositiveButton("🔑 Save ও চালু করুন") { _, _ ->
                val pasted = etCustomToken.text.toString().trim()
                val activeToken = if (pasted.isNotEmpty()) {
                    activateCustomDebugToken(this, pasted) ?: activateLocalDebugProvider(this)
                } else {
                    activateLocalDebugProvider(this)
                }
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("AppCheckDebugToken", activeToken))
                viewModel.warmUpAppCheck(forceRefresh = true)
                viewModel.clearErrorBanner()
                Toast.makeText(
                    this,
                    if (pasted.isNotEmpty()) {
                        "আপনার Debug Token সেভ ও চালু হয়েছে! এখন মেসেজ পাঠিয়ে দেখুন।"
                    } else {
                        "অটো Debug Token কপি ও চালু হয়েছে! Firebase Console-এ Add করে মেসেজ পাঠান।"
                    },
                    Toast.LENGTH_LONG
                ).show()
            }
            .setNeutralButton("↻ Fraud Defense Retry") { _, _ ->
                switchToRecaptchaProvider(this)
                viewModel.warmUpAppCheck(forceRefresh = true)
                viewModel.clearErrorBanner()
                Toast.makeText(this, "Fraud Defense পুনরায় চালু হয়েছে, এখন মেসেজ পাঠিয়ে দেখুন।", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("বন্ধ করুন", null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        viewModel.ensureQuotaListenerForToday()
        AdminControlManager.refreshNow()
    }

    override fun onDestroy() {
        adminGuard?.detach()
        adminGuard = null
        super.onDestroy()
    }

    private fun submitPrompt() {
        val text = etPrompt.text.toString().trim()
        if (text.isEmpty()) return
        etPrompt.setText("")
        viewModel.sendMessage(text)
    }

    private fun updateComposerEnabled(state: AiChatUiState, quota: QuotaState) {
        val busy = state is AiChatUiState.Loading || state is AiChatUiState.Streaming
        val enabled = !busy && !quota.isExhausted
        btnSend.isEnabled = enabled
        btnSend.alpha = if (enabled) 1f else 0.55f
        btnSend.text = if (busy) "..." else "Send"
    }

    private fun renderMessages(
        messages: List<ChatMessage>,
        d: Float,
        sansFont: Typeface?,
        monoFont: Typeface?
    ) {
        messagesContainer.removeAllViews()
        if (messages.isEmpty()) {
            val isUnlimited = viewModel.quotaState.value.isUnlimited
            messagesContainer.addView(TextView(this).apply {
                text = if (isUnlimited) {
                    "Smart Earning Z AI প্রস্তুত।\n👑 অ্যাডমিন মোড: আপনার জন্য আনলিমিটেড চ্যাট চালু আছে।"
                } else {
                    "Smart Earning Z AI প্রস্তুত।\nযা জানতে চান সরাসরি লিখুন — প্রতিদিন ৩০টি মেসেজ ফ্রি (রাত ১২টার পর রিসেট হবে)।"
                }
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#94A3B8"))
                typeface = sansFont
                setBackgroundResource(R.drawable.bg_card)
                setPadding((18 * d).toInt(), (20 * d).toInt(), (18 * d).toInt(), (20 * d).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (24 * d).toInt() }
            })
            return
        }

        messages.forEach { msg ->
            val wrapper = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = if (msg.isUser) Gravity.END else Gravity.START
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (10 * d).toInt() }
            }

            val bubble = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(
                    when {
                        msg.isError -> R.drawable.bg_card_rose
                        msg.isUser -> R.drawable.bg_card_blue
                        else -> R.drawable.bg_card
                    }
                )
                setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (msg.isUser) marginStart = (44 * d).toInt() else marginEnd = (32 * d).toInt()
                }
            }

            bubble.addView(TextView(this).apply {
                text = if (msg.isUser) "YOU" else "GEMINI AI"
                textSize = 10f
                setTextColor(
                    Color.parseColor(
                        when {
                            msg.isError -> "#FDA4AF"
                            msg.isUser -> "#67E8F9"
                            else -> "#34D399"
                        }
                    )
                )
                setTypeface(monoFont, Typeface.BOLD)
                setPadding(0, 0, 0, (4 * d).toInt())
            })

            bubble.addView(TextView(this).apply {
                text = msg.text.ifEmpty { "Thinking..." }
                textSize = 14f
                setTextIsSelectable(true)
                setTextColor(Color.parseColor("#F1F5F9"))
                typeface = sansFont
            })

            wrapper.addView(bubble)
            messagesContainer.addView(wrapper)
        }

        chatScroll.post {
            chatScroll.fullScroll(View.FOCUS_DOWN)
        }
    }
}
