package com.my.apk

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.text.Selection
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.lifecycleScope
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

class WorkSelectorActivity : AppCompatActivity() {

    companion object {
        private var hasShownStartupSplash = false
    }

    private var adminGuard: AdminControlManager.GuardHandle? = null

    private lateinit var rootFrame: FrameLayout
    private var bgVideoView: FullScreenVideoBackgroundView? = null
    private lateinit var tvHeaderTitle: TextView
    private var btnHeaderLang: Button? = null
    private lateinit var btnHeaderSignOut: Button
    private lateinit var tvHeaderSubtitle: TextView
    private lateinit var topActionsBar: LinearLayout
    private lateinit var btnHeaderChat: Button
    private var languageSelectOverlay: FrameLayout? = null

    private lateinit var authGateCard: LinearLayout
    private lateinit var tvAuthBadge: TextView
    private lateinit var btnTabSignIn: Button
    private lateinit var btnTabSignUp: Button
    private lateinit var tvAuthTitle: TextView
    private lateinit var tvAuthSubtitle: TextView
    private lateinit var nameFieldContainer: LinearLayout
    private lateinit var tvNameLabel: TextView
    private lateinit var etAuthName: EditText
    private lateinit var tvEmailLabel: TextView
    private lateinit var etAuthEmail: EditText
    private lateinit var tvPasswordLabel: TextView
    private lateinit var etAuthPassword: EditText
    private lateinit var btnToggleAuthPassword: Button
    private lateinit var tvAuthStatus: TextView
    private lateinit var btnEmailAuthSubmit: Button
    private lateinit var btnForgotPassword: Button

    private lateinit var verifyEmailGateCard: LinearLayout
    private lateinit var tvVerifyBadge: TextView
    private lateinit var tvVerifyTitle: TextView
    private lateinit var tvVerifyGateEmail: TextView
    private lateinit var btnVerifyGateCheck: Button
    private lateinit var btnVerifyGateResend: Button
    private lateinit var btnVerifyGateSignOut: Button

    private lateinit var deviceCheckCard: LinearLayout
    private lateinit var tvDeviceBadge: TextView
    private lateinit var tvDeviceCheckTitle: TextView
    private lateinit var tvDeviceCheckMsg: TextView
    private lateinit var btnDeviceCheckRetry: Button
    private lateinit var btnDeviceCheckSignOut: Button

    private lateinit var bannedGateCard: LinearLayout
    private lateinit var tvBannedBadge: TextView
    private lateinit var tvBannedTitle: TextView
    private lateinit var tvBannedGateMsg: TextView
    private lateinit var btnBannedGateRetry: Button
    private lateinit var btnBannedGateSignOut: Button

    private lateinit var workspaceContainer: LinearLayout
    private lateinit var tvFirebaseDiagBanner: TextView
    private lateinit var tvChooseWorkspaceTitle: TextView

    private lateinit var tvAllWorksBanner: TextView
    private lateinit var fbCard: LinearLayout
    private lateinit var tvFbBadge: TextView
    private lateinit var btnOpenFb: Button
    private lateinit var metaIgCard: LinearLayout
    private lateinit var tvMetaIgBadge: TextView
    private lateinit var tvMetaPaidSummary: TextView
    private lateinit var btnOpenMetaIg: Button
    private lateinit var horizonCard: LinearLayout
    private lateinit var tvHorizonTitle: TextView
    private lateinit var tvHorizonBadge: TextView
    private lateinit var tvHorizonDesc: TextView
    private lateinit var tvHorizonSummary: TextView
    private lateinit var btnOpenHorizon: Button
    private lateinit var tvBottomSwitchHint: TextView

    private var lastFirestoreErrorMsg: String? = null
    private var isSigningIn = false
    private var isRegisterMode = false
    private var isAuthPasswordVisible = false
    private var isLaunchingClonedTarget = false
    private val isClonedStandalone: Boolean by lazy { CloneModeHelper.isClonedMetaCreateApp(this) }
    private val isFbOnlyEdition: Boolean get() = BuildConfig.APP_EDITION == "FB"
    private val isMetaOnlyEdition: Boolean get() = BuildConfig.APP_EDITION == "META"
    private val isMetaIgOnlyEdition: Boolean get() = BuildConfig.APP_EDITION == "META_IG"

    private val adminStateListener: (AdminControlManager.ControlState) -> Unit = { state ->
        applyWorkStates(state)
    }

    private val paidApprovalListener: (AdminControlManager.MetaPaidApprovalRecord?) -> Unit = { _ ->
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                updateMetaPaidSummaryBadge()
                applyWorkStates(AdminControlManager.currentState)
            }
        }
    }

    private val horizonApprovalListener: (AdminControlManager.MetaPaidApprovalRecord?) -> Unit = { _ ->
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                updateHorizonSummaryBadge()
                applyWorkStates(AdminControlManager.currentState)
            }
        }
    }

    private val deviceLockListener: (AdminControlManager.DeviceLockState) -> Unit = { _ ->
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                updateAuthUi(if (isMetaIgOnlyEdition) true else Firebase.auth.currentUser != null)
            }
        }
    }

    private val firestoreErrorListener: (String?) -> Unit = { err ->
        lastFirestoreErrorMsg = err
        runOnUiThread {
            if (!isFinishing && !isDestroyed && ::tvFirebaseDiagBanner.isInitialized) {
                if (err.isNullOrBlank()) {
                    tvFirebaseDiagBanner.visibility = View.GONE
                } else {
                    val retryTap = AppLanguageManager.trSys(
                        "(Tap to reconnect)",
                        "(ট্যাপ করে পুনরায় কানেক্ট করুন)"
                    )
                    tvFirebaseDiagBanner.text = "⚠️ $err\n\n$retryTap"
                    tvFirebaseDiagBanner.visibility = View.VISIBLE
                }
            }
        }
    }

    private val authStateListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                updateAuthUi(firebaseAuth.currentUser != null)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (BuildConfig.APP_EDITION == "DARK_WEB") {
            startActivity(Intent(this, DarkWebBrowserActivity::class.java))
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
            finish()
            return
        }
        configureAppCheck(this, intent)
        AdminControlManager.init(this)

        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)

        rootFrame = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#05080B"))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val videoBg = FullScreenVideoBackgroundView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        bgVideoView = videoBg
        rootFrame.addView(videoBg)

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#88070B0E"))
            elevation = 0f
            outlineProvider = null
            setPadding((16 * d).toInt(), 0, (16 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (64 * d).toInt()
            )
        }
        header.addView(View(this).apply {
            setBackgroundResource(R.drawable.bg_dot_blue)
            layoutParams = LinearLayout.LayoutParams((4 * d).toInt(), (26 * d).toInt()).apply {
                marginEnd = (10 * d).toInt()
            }
        })
        val headerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        tvHeaderTitle = TextView(this).apply {
            text = when {
                isClonedStandalone -> "7. META CREATE"
                isFbOnlyEdition -> "FACEBOOK PRO"
                isMetaIgOnlyEdition -> "META & IG PRO"
                isMetaOnlyEdition -> AppLanguageManager.trMeta("META AI ULTRA PRO MAX", "মেটা এআই আল্ট্রা প্রো ম্যাক্স")
                else -> "SMART EARNING Z"
            }
            textSize = 17f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
        }
        headerCol.addView(tvHeaderTitle)
        tvHeaderSubtitle = TextView(this).apply {
            text = AppLanguageManager.trMeta("Select Work Mode", "কাজের মোড নির্বাচন করুন")
            textSize = 11f
            setTextColor(Color.parseColor("#34F575"))
            setTypeface(sansFont, Typeface.BOLD)
        }
        headerCol.addView(tvHeaderSubtitle)
        header.addView(headerCol)

        if (isMetaOnlyEdition) {
            btnHeaderLang = Button(this).apply {
                text = AppLanguageManager.displayChipLabel()
                contentDescription = AppLanguageManager.trMeta("Change language", "ভাষা পরিবর্তন করুন")
                textSize = 11f
                setTextColor(Color.parseColor("#67E8F9"))
                setBackgroundResource(R.drawable.bg_btn_blue_soft)
                setTypeface(monoFont, Typeface.BOLD)
                stateListAnimator = null
                elevation = 0f
                outlineProvider = null
                isAllCaps = false
                minimumHeight = (48 * d).toInt()
                minWidth = (48 * d).toInt()
                setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    (48 * d).toInt()
                ).apply { marginEnd = (8 * d).toInt() }
                setOnClickListener { showLanguagePickerDialog() }
            }
            header.addView(btnHeaderLang)
        }

        btnHeaderSignOut = Button(this).apply {
            text = AppLanguageManager.trMeta("Sign Out", "লগআউট")
            contentDescription = AppLanguageManager.trMeta("Sign out of account", "অ্যাকাউন্ট থেকে লগআউট করুন")
            textSize = 11f
            setTextColor(Color.parseColor("#FDA4AF"))
            setBackgroundResource(R.drawable.bg_badge_rose)
            setTypeface(monoFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            outlineProvider = null
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            minWidth = (48 * d).toInt()
            setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (48 * d).toInt()
            )
            setOnClickListener { handleSignOutClick() }
        }
        header.addView(btnHeaderSignOut)
        outer.addView(header)

        // 4-color accent strip (crisp 2dp hairline)
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (2 * d).toInt()
            )
        }
        listOf("#22FF66", "#06B6D4", "#A855F7", "#EAB308").forEach { hex ->
            strip.addView(View(this).apply {
                setBackgroundColor(Color.parseColor(hex))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            })
        }
        outer.addView(strip)

        // Top quick-action bar: AI Chat
        topActionsBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#880D1214"))
            elevation = 0f
            outlineProvider = null
            setPadding((14 * d).toInt(), (8 * d).toInt(), (14 * d).toInt(), (8 * d).toInt())
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        btnHeaderChat = Button(this).apply {
            text = "💬 AI Chat"
            contentDescription = "Open Gemini AI Chat"
            textSize = 12f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_blue)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            outlineProvider = null
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f)
            setOnClickListener { openAiChat() }
        }
        topActionsBar.addView(btnHeaderChat)
        outer.addView(topActionsBar)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.TRANSPARENT)
            setPadding((18 * d).toInt(), (24 * d).toInt(), (18 * d).toInt(), (24 * d).toInt())
        }

        // Email & Password Auth Gate Card (shown only when unauthenticated)
        authGateCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundResource(R.drawable.bg_card_blue)
            background = background?.mutate()?.apply { alpha = 185 }
            elevation = 0f
            outlineProvider = null
            setPadding((20 * d).toInt(), (24 * d).toInt(), (20 * d).toInt(), (24 * d).toInt())
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        tvAuthBadge = TextView(this).apply {
            text = AppLanguageManager.trMeta("EMAIL & PASSWORD ACCESS", "ইমেইল ও পাসওয়ার্ড লগইন")
            textSize = 11f
            setTextColor(Color.parseColor("#67E8F9"))
            setBackgroundResource(R.drawable.bg_btn_blue_soft)
            setTypeface(monoFont, Typeface.BOLD)
            setPadding((14 * d).toInt(), (6 * d).toInt(), (14 * d).toInt(), (6 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (14 * d).toInt() }
        }
        authGateCard.addView(tvAuthBadge)
        tvAuthTitle = TextView(this).apply {
            text = AppLanguageManager.trSys("Sign in to use the app", "অ্যাপ ব্যবহার করতে লগইন করুন")
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        authGateCard.addView(tvAuthTitle)

        tvAuthSubtitle = TextView(this).apply {
            text = AppLanguageManager.trSys(
                "Sign in with your Email and Password or create a new @gmail.com account.",
                "আপনার Email ও Password দিয়ে লগইন করুন অথবা @gmail.com দিয়ে নতুন অ্যাকাউন্ট তৈরি করুন।"
            )
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#CBD5E1"))
            typeface = sansFont
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (16 * d).toInt() }
        }
        authGateCard.addView(tvAuthSubtitle)

        val modeTabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (14 * d).toInt() }
        }
        btnTabSignIn = Button(this).apply {
            text = AppLanguageManager.trMeta("Sign In", "সাইন ইন")
            contentDescription = AppLanguageManager.trMeta("Switch to Sign In", "সাইন ইন মোডে যান")
            textSize = 13f
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            outlineProvider = null
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { setAuthMode(register = false) }
        }
        btnTabSignUp = Button(this).apply {
            text = AppLanguageManager.trMeta("Create Account", "অ্যাকাউন্ট খুলুন")
            contentDescription = AppLanguageManager.trMeta("Switch to Create Account", "নতুন অ্যাকাউন্ট তৈরির মোডে যান")
            textSize = 13f
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            outlineProvider = null
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f).apply {
                marginStart = (6 * d).toInt()
            }
            setOnClickListener { setAuthMode(register = true) }
        }
        modeTabRow.addView(btnTabSignIn)
        modeTabRow.addView(btnTabSignUp)
        authGateCard.addView(modeTabRow)

        nameFieldContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        tvNameLabel = TextView(this).apply {
            text = AppLanguageManager.trMeta("FULL NAME", "পূর্ণ নাম")
            textSize = 10.5f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(monoFont, Typeface.BOLD)
            setPadding(0, 0, 0, (4 * d).toInt())
        }
        nameFieldContainer.addView(tvNameLabel)
        etAuthName = EditText(this).apply {
            hint = AppLanguageManager.trSys("Enter your full name", "আপনার নাম লিখুন")
            contentDescription = AppLanguageManager.trMeta("Full Name", "পূর্ণ নাম")
            setBackgroundResource(R.drawable.bg_input_surface)
            setTextColor(Color.parseColor("#FFFFFF"))
            setHintTextColor(Color.parseColor("#64748B"))
            textSize = 14f
            typeface = sansFont
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME
            filters = arrayOf(InputFilter.LengthFilter(80))
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (50 * d).toInt()
            )
        }
        nameFieldContainer.addView(etAuthName)
        authGateCard.addView(nameFieldContainer)

        tvEmailLabel = TextView(this).apply {
            text = AppLanguageManager.trMeta("EMAIL ADDRESS", "ইমেইল অ্যাড্রেস")
            textSize = 10.5f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(monoFont, Typeface.BOLD)
            setPadding(0, 0, 0, (4 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        authGateCard.addView(tvEmailLabel)
        etAuthEmail = EditText(this).apply {
            hint = "example@gmail.com"
            contentDescription = AppLanguageManager.trMeta("Email Address", "ইমেইল অ্যাড্রেস")
            setBackgroundResource(R.drawable.bg_input_surface)
            setTextColor(Color.parseColor("#FFFFFF"))
            setHintTextColor(Color.parseColor("#64748B"))
            textSize = 14f
            typeface = sansFont
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            imeOptions = EditorInfo.IME_ACTION_NEXT
            filters = arrayOf(InputFilter.LengthFilter(254))
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (50 * d).toInt()
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        authGateCard.addView(etAuthEmail)

        tvPasswordLabel = TextView(this).apply {
            text = AppLanguageManager.trMeta("PASSWORD", "পাসওয়ার্ড")
            textSize = 10.5f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(monoFont, Typeface.BOLD)
            setPadding(0, 0, 0, (4 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        authGateCard.addView(tvPasswordLabel)
        val passwordRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (14 * d).toInt() }
        }
        etAuthPassword = EditText(this).apply {
            hint = "••••••••"
            contentDescription = "Password"
            setBackgroundResource(R.drawable.bg_input_surface)
            setTextColor(Color.parseColor("#FFFFFF"))
            setHintTextColor(Color.parseColor("#64748B"))
            textSize = 14f
            typeface = sansFont
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            transformationMethod = UiMotionHelper.DotMaskTransformationMethod
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            }
            imeOptions = EditorInfo.IME_ACTION_DONE
            filters = arrayOf(InputFilter.LengthFilter(128))
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(0, (50 * d).toInt(), 1f).apply {
                marginEnd = (8 * d).toInt()
            }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    handleEmailAuthSubmit()
                    true
                } else {
                    false
                }
            }
        }
        passwordRow.addView(etAuthPassword)

        btnToggleAuthPassword = Button(this).apply {
            text = "SHOW"
            contentDescription = "Toggle password visibility"
            textSize = 11f
            setTextColor(Color.parseColor("#CBD5E1"))
            setBackgroundResource(R.drawable.bg_btn_unselected)
            setTypeface(monoFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            outlineProvider = null
            isAllCaps = false
            minimumHeight = (50 * d).toInt()
            minWidth = (68 * d).toInt()
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (50 * d).toInt()
            )
            setOnClickListener { toggleAuthPasswordVisibility() }
        }
        passwordRow.addView(btnToggleAuthPassword)
        authGateCard.addView(passwordRow)

        tvAuthStatus = TextView(this).apply {
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FDA4AF"))
            typeface = sansFont
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (14 * d).toInt() }
        }
        authGateCard.addView(tvAuthStatus)

        btnEmailAuthSubmit = Button(this).apply {
            text = "Sign In"
            contentDescription = "Sign In with Email and Password"
            textSize = 14f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_blue)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            outlineProvider = null
            isAllCaps = false
            minimumHeight = (52 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (52 * d).toInt()
            )
            setOnClickListener { handleEmailAuthSubmit() }
        }
        authGateCard.addView(btnEmailAuthSubmit)

        btnForgotPassword = Button(this).apply {
            text = "Forgot Password?"
            contentDescription = "Send password reset email"
            textSize = 12f
            setTextColor(Color.parseColor("#67E8F9"))
            setBackgroundResource(R.drawable.bg_btn_unselected)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            outlineProvider = null
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            ).apply { topMargin = (10 * d).toInt() }
            setOnClickListener { handleForgotPassword() }
        }
        authGateCard.addView(btnForgotPassword)
        content.addView(authGateCard)
        setAuthMode(register = false)

        // Email Verification Gate Card (shown when signed up / logged in with unverified email)
        verifyEmailGateCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundResource(R.drawable.bg_card_amber)
            background = background?.mutate()?.apply { alpha = 185 }
            elevation = 0f
            outlineProvider = null
            setPadding((20 * d).toInt(), (24 * d).toInt(), (20 * d).toInt(), (24 * d).toInt())
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        tvVerifyBadge = TextView(this).apply {
            text = AppLanguageManager.trMeta("EMAIL VERIFICATION REQUIRED", "ইমেইল ভেরিফিকেশন প্রয়োজন")
            textSize = 11f
            setTextColor(Color.parseColor("#FCD34D"))
            setBackgroundResource(R.drawable.bg_badge_amber)
            setTypeface(monoFont, Typeface.BOLD)
            setPadding((14 * d).toInt(), (6 * d).toInt(), (14 * d).toInt(), (6 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (14 * d).toInt() }
        }
        verifyEmailGateCard.addView(tvVerifyBadge)
        tvVerifyTitle = TextView(this).apply {
            text = AppLanguageManager.trSys("Verify your Gmail", "আপনার Gmail ভেরিফাই করুন")
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        verifyEmailGateCard.addView(tvVerifyTitle)
        tvVerifyGateEmail = TextView(this).apply {
            text = AppLanguageManager.trSys(
                "A verification link was sent to your Gmail inbox/spam folder during Sign Up. Click the link, then tap the button below.",
                "Sign Up করার সময় আপনার Gmail ইনবক্স/স্প্যাম ফোল্ডারে একটি ভেরিফিকেশন লিংক পাঠানো হয়েছে। লিংকে ক্লিক করে নিচের বাটনে চাপ দিন।"
            )
            textSize = 12.5f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FDE68A"))
            typeface = sansFont
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (16 * d).toInt() }
        }
        verifyEmailGateCard.addView(tvVerifyGateEmail)

        btnVerifyGateCheck = Button(this).apply {
            text = AppLanguageManager.trSys("✓ Check Verification (Continue)", "✓ ভেরিফাই চেক করুন (Continue)")
            contentDescription = AppLanguageManager.trMeta("Check email verification status", "ইমেইল ভেরিফিকেশন স্ট্যাটাস চেক করুন")
            textSize = 13.5f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            outlineProvider = null
            isAllCaps = false
            minimumHeight = (50 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (50 * d).toInt()
            ).apply { bottomMargin = (10 * d).toInt() }
            setOnClickListener { handleRefreshVerification() }
        }
        verifyEmailGateCard.addView(btnVerifyGateCheck)

        btnVerifyGateResend = Button(this).apply {
            text = AppLanguageManager.trSys("↻ Resend Verification Link", "↻ ভেরিফিকেশন লিংক পুনরায় পাঠান")
            contentDescription = AppLanguageManager.trMeta("Resend email verification link", "ভেরিফিকেশন লিংক পুনরায় পাঠান")
            textSize = 12.5f
            setTextColor(Color.parseColor("#1C1300"))
            setBackgroundResource(R.drawable.bg_btn_solid_amber)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            outlineProvider = null
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            ).apply { bottomMargin = (10 * d).toInt() }
            setOnClickListener { handleResendVerification() }
        }
        verifyEmailGateCard.addView(btnVerifyGateResend)

        btnVerifyGateSignOut = Button(this).apply {
            text = AppLanguageManager.trSys("Sign Out / Switch Account", "Sign Out / অন্য অ্যাকাউন্ট")
            contentDescription = AppLanguageManager.trMeta("Sign out to switch account", "অ্যাকাউন্ট পরিবর্তন করতে সাইন আউট করুন")
            textSize = 12f
            setTextColor(Color.parseColor("#FDA4AF"))
            setBackgroundResource(R.drawable.bg_badge_rose)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            outlineProvider = null
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            )
            setOnClickListener { handleSignOutClick() }
        }
        verifyEmailGateCard.addView(btnVerifyGateSignOut)
        content.addView(verifyEmailGateCard)

        // Device Check Gate Card (shown while verifying 1-device lock or offline retry)
        deviceCheckCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundResource(R.drawable.bg_card_blue)
            background = background?.mutate()?.apply { alpha = 185 }
            elevation = 0f
            outlineProvider = null
            setPadding((20 * d).toInt(), (24 * d).toInt(), (20 * d).toInt(), (24 * d).toInt())
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        tvDeviceBadge = TextView(this).apply {
            text = AppLanguageManager.trMeta("SINGLE DEVICE SECURITY", "একক ডিভাইস সুরক্ষা")
            textSize = 11f
            setTextColor(Color.parseColor("#67E8F9"))
            setBackgroundResource(R.drawable.bg_btn_blue_soft)
            setTypeface(monoFont, Typeface.BOLD)
            setPadding((14 * d).toInt(), (6 * d).toInt(), (14 * d).toInt(), (6 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (14 * d).toInt() }
        }
        deviceCheckCard.addView(tvDeviceBadge)
        tvDeviceCheckTitle = TextView(this).apply {
            text = AppLanguageManager.trSys("Verifying device...", "ডিভাইস যাচাই করা হচ্ছে...")
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        deviceCheckCard.addView(tvDeviceCheckTitle)
        tvDeviceCheckMsg = TextView(this).apply {
            text = AppLanguageManager.trSys(
                "One Gmail works on one device only. Checking device status from server...",
                "একটি Gmail শুধুমাত্র একটি মোবাইলে চলবে। সার্ভার থেকে ডিভাইস স্ট্যাটাস চেক করা হচ্ছে..."
            )
            textSize = 12.5f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#CBD5E1"))
            typeface = sansFont
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (16 * d).toInt() }
        }
        deviceCheckCard.addView(tvDeviceCheckMsg)
        btnDeviceCheckRetry = Button(this).apply {
            text = AppLanguageManager.trSys("↻ Verify Again", "↻ আবার যাচাই করুন")
            contentDescription = AppLanguageManager.trMeta("Retry device verification", "পুনরায় ডিভাইস যাচাই করুন")
            textSize = 13f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (50 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (50 * d).toInt()
            ).apply { bottomMargin = (10 * d).toInt() }
            setOnClickListener {
                AdminControlManager.syncCurrentUserNow(this@WorkSelectorActivity)
                AdminControlManager.refreshNow()
                Toast.makeText(
                    this@WorkSelectorActivity,
                    AppLanguageManager.trSys("Verifying device...", "ডিভাইস যাচাই করা হচ্ছে..."),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        deviceCheckCard.addView(btnDeviceCheckRetry)
        btnDeviceCheckSignOut = Button(this).apply {
            text = AppLanguageManager.trSys("Sign Out / Switch Account", "Sign Out / অন্য অ্যাকাউন্ট")
            contentDescription = AppLanguageManager.trMeta("Sign out to switch account", "অ্যাকাউন্ট পরিবর্তন করতে সাইন আউট করুন")
            textSize = 12f
            setTextColor(Color.parseColor("#FDA4AF"))
            setBackgroundResource(R.drawable.bg_badge_rose)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            )
            setOnClickListener { handleSignOutClick() }
        }
        deviceCheckCard.addView(btnDeviceCheckSignOut)
        content.addView(deviceCheckCard)

        // Banned Account Gate Card
        bannedGateCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundResource(R.drawable.bg_card_rose)
            background = background?.mutate()?.apply { alpha = 185 }
            elevation = 0f
            outlineProvider = null
            setPadding((20 * d).toInt(), (24 * d).toInt(), (20 * d).toInt(), (24 * d).toInt())
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        tvBannedBadge = TextView(this).apply {
            text = AppLanguageManager.trMeta("🚫 ACCOUNT BANNED", "🚫 অ্যাকাউন্ট ব্যান্ড")
            textSize = 11f
            setTextColor(Color.parseColor("#FDA4AF"))
            setBackgroundResource(R.drawable.bg_badge_rose)
            setTypeface(monoFont, Typeface.BOLD)
            setPadding((14 * d).toInt(), (6 * d).toInt(), (14 * d).toInt(), (6 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (14 * d).toInt() }
        }
        bannedGateCard.addView(tvBannedBadge)
        tvBannedTitle = TextView(this).apply {
            text = AppLanguageManager.trSys("🚫 This account is banned!", "🚫 এই অ্যাকাউন্টটি ব্যান্ড করা হয়েছে!")
            textSize = 18.5f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        bannedGateCard.addView(tvBannedTitle)
        tvBannedGateMsg = TextView(this).apply {
            text = AppLanguageManager.trSys(
                "This account was banned across all devices for attempting to log in on multiple devices with one Gmail.",
                "একটি Gmail দিয়ে একাধিক মোবাইলে লগইন চেষ্টা করার কারণে এই অ্যাকাউন্টটি সব ডিভাইস থেকেই ব্যান্ড করা হয়েছে।"
            )
            textSize = 12.5f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FECDD3"))
            typeface = sansFont
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (18 * d).toInt() }
        }
        bannedGateCard.addView(tvBannedGateMsg)
        btnBannedGateRetry = Button(this).apply {
            text = AppLanguageManager.trMeta("↻ CHECK STATUS NOW", "↻ এখনই স্ট্যাটাস চেক করুন")
            contentDescription = AppLanguageManager.trMeta("Recheck account ban status", "অ্যাকাউন্ট স্ট্যাটাস পুনরায় চেক করুন")
            textSize = 12.5f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            ).apply { bottomMargin = (10 * d).toInt() }
            setOnClickListener { AdminControlManager.refreshNow() }
        }
        bannedGateCard.addView(btnBannedGateRetry)
        btnBannedGateSignOut = Button(this).apply {
            text = AppLanguageManager.trSys("🚪 SIGN OUT / SWITCH ACCOUNT", "🚪 SIGN OUT / অন্য অ্যাকাউন্ট")
            contentDescription = AppLanguageManager.trMeta("Sign out of banned account", "ব্যান্ড অ্যাকাউন্ট থেকে সাইন আউট করুন")
            textSize = 13f
            setTextColor(Color.parseColor("#FDA4AF"))
            setBackgroundResource(R.drawable.bg_btn_rose_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (50 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (50 * d).toInt()
            )
            setOnClickListener { handleSignOutClick() }
        }
        bannedGateCard.addView(btnBannedGateSignOut)
        content.addView(bannedGateCard)

        // Authenticated + Verified Workspace Container
        workspaceContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        tvFirebaseDiagBanner = TextView(this).apply {
            textSize = 11.5f
            setTextColor(Color.parseColor("#FDA4AF"))
            setBackgroundResource(R.drawable.bg_card_rose)
            setTypeface(sansFont, Typeface.BOLD)
            setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (14 * d).toInt() }
            setOnClickListener {
                AdminControlManager.restartFirestoreListeners(this@WorkSelectorActivity)
                Toast.makeText(
                    this@WorkSelectorActivity,
                    AppLanguageManager.trSys("Reconnecting to Firestore...", "Firestore পুনরায় কানেক্ট করা হচ্ছে..."),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        workspaceContainer.addView(tvFirebaseDiagBanner)

        tvAllWorksBanner = TextView(this).apply {
            text = AppLanguageManager.trSys(
                "All works are currently paused by Admin.",
                "সব কাজ বর্তমানে অ্যাডমিন বন্ধ রেখেছেন।"
            )
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FDA4AF"))
            setBackgroundResource(R.drawable.bg_card_rose)
            setTypeface(sansFont, Typeface.BOLD)
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (14 * d).toInt() }
        }
        workspaceContainer.addView(tvAllWorksBanner)

        tvChooseWorkspaceTitle = TextView(this).apply {
            text = AppLanguageManager.trMeta("CHOOSE WORKSPACE", "ওয়ার্কস্পেস নির্বাচন করুন")
            textSize = 12f
            letterSpacing = 0.08f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(monoFont, Typeface.BOLD)
            setPadding(0, 0, 0, (14 * d).toInt())
        }
        workspaceContainer.addView(tvChooseWorkspaceTitle)

        // Option 1: Work Facebook
        fbCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_blue)
            background = background?.mutate()?.apply { alpha = 185 }
            elevation = 0f
            outlineProvider = null
            setPadding((18 * d).toInt(), (18 * d).toInt(), (18 * d).toInt(), (18 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (16 * d).toInt() }
        }
        val fbTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fbTop.addView(TextView(this).apply {
            text = "1. Facebook Ultra Pro Max (Only Facebook)"
            textSize = 16f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        tvFbBadge = TextView(this).apply {
            text = "FB ULTRA MAX"
            textSize = 10f
            setTextColor(Color.parseColor("#67E8F9"))
            setBackgroundResource(R.drawable.bg_btn_blue_soft)
            setTypeface(monoFont, Typeface.BOLD)
            setPadding((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
        }
        fbTop.addView(tvFbBadge)
        fbCard.addView(fbTop)

        fbCard.addView(TextView(this).apply {
            text = "Exclusively Facebook Old & New Suite • Live Range • OTP Watcher (No Meta/IG)"
            textSize = 12f
            setTextColor(Color.parseColor("#CBD5E1"))
            typeface = sansFont
            setPadding(0, (8 * d).toInt(), 0, (14 * d).toInt())
        })

        btnOpenFb = Button(this).apply {
            text = "OPEN FACEBOOK ULTRA PRO MAX"
            contentDescription = "Open Facebook Ultra Pro Max workspace"
            textSize = 13f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_blue)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            outlineProvider = null
            isAllCaps = false
            minimumHeight = (50 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (50 * d).toInt()
            )
            setOnClickListener { openWorkFacebook() }
        }
        fbCard.addView(btnOpenFb)
        fbCard.setOnClickListener { openWorkFacebook() }
        workspaceContainer.addView(fbCard)

        // Option 2: META & IG ULTRA PRO MAX
        metaIgCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_emerald)
            background = background?.mutate()?.apply { alpha = 185 }
            elevation = 0f
            outlineProvider = null
            setPadding((18 * d).toInt(), (18 * d).toInt(), (18 * d).toInt(), (18 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (18 * d).toInt() }
        }
        val metaIgTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        metaIgTop.addView(TextView(this).apply {
            text = if (isMetaIgOnlyEdition) {
                "1. Meta & Instagram Ultra Pro Max (All 9 Tools)"
            } else {
                "2. Meta & Instagram Ultra Pro Max (Only Meta & IG)"
            }
            textSize = 15f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        tvMetaIgBadge = TextView(this).apply {
            text = "META/IG ULTRA"
            textSize = 10f
            setTextColor(Color.parseColor("#34D399"))
            setBackgroundResource(R.drawable.bg_badge_green)
            setTypeface(monoFont, Typeface.BOLD)
            setPadding((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
        }
        metaIgTop.addView(tvMetaIgBadge)
        metaIgCard.addView(metaIgTop)

        metaIgCard.addView(TextView(this).apply {
            text = "Exclusively Meta Create 7 (View All OTP) • Meta To IG • Meta AI (No Facebook)"
            textSize = 12f
            setTextColor(Color.parseColor("#CBD5E1"))
            typeface = sansFont
            setPadding(0, (8 * d).toInt(), 0, (8 * d).toInt())
        })

        tvMetaPaidSummary = TextView(this).apply {
            text = "⏳ META & IG Approval: Checking..."
            textSize = 11f
            setTextColor(Color.parseColor("#94A3B8"))
            typeface = monoFont
            setPadding(0, 0, 0, (12 * d).toInt())
        }
        metaIgCard.addView(tvMetaPaidSummary)

        btnOpenMetaIg = Button(this).apply {
            text = "OPEN META & IG ULTRA PRO MAX"
            contentDescription = "Open Meta and IG Ultra Pro Max workspace"
            textSize = 13f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            outlineProvider = null
            isAllCaps = false
            minimumHeight = (50 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (50 * d).toInt()
            )
            setOnClickListener { openMetaIgHub() }
        }
        metaIgCard.addView(btnOpenMetaIg)
        metaIgCard.setOnClickListener { openMetaIgHub() }
        workspaceContainer.addView(metaIgCard)

        // Option 3: HORIZON PRO SUITE
        horizonCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_violet)
            background = background?.mutate()?.apply { alpha = 185 }
            elevation = 0f
            outlineProvider = null
            setPadding((18 * d).toInt(), (18 * d).toInt(), (18 * d).toInt(), (18 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (18 * d).toInt() }
        }
        val horizonTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tvHorizonTitle = TextView(this).apply {
            text = if (isMetaOnlyEdition) {
                AppLanguageManager.trMeta("META AI ULTRA PRO MAX", "মেটা এআই আল্ট্রা প্রো ম্যাক্স")
            } else {
                "3. META AI ULTRA PRO MAX"
            }
            textSize = 18f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        horizonTop.addView(tvHorizonTitle)
        tvHorizonBadge = TextView(this).apply {
            text = AppLanguageManager.trMeta("ULTRA PRO MAX", "আল্ট্রা প্রো ম্যাক্স")
            textSize = 10f
            setTextColor(Color.parseColor("#C4B5FD"))
            setBackgroundResource(R.drawable.bg_btn_violet_soft)
            setTypeface(monoFont, Typeface.BOLD)
            setPadding((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
        }
        horizonTop.addView(tvHorizonBadge)
        horizonCard.addView(horizonTop)

        tvHorizonDesc = TextView(this).apply {
            text = AppLanguageManager.trMeta(
                "Multi-Worker Auto Create → Muse Login → FK 2FA → Del Mail",
                "মাল্টি-ওয়ার্কার অটো ক্রিয়েট → মিউজ লগইন → FK 2FA → মেইল ডিলিট"
            )
            textSize = 12f
            setTextColor(Color.parseColor("#CBD5E1"))
            typeface = sansFont
            setPadding(0, (8 * d).toInt(), 0, (8 * d).toInt())
        }
        horizonCard.addView(tvHorizonDesc)

        tvHorizonSummary = TextView(this).apply {
            text = AppLanguageManager.trMeta(
                "⏳ META AI ULTRA PRO MAX Approval: Checking...",
                "⏳ অ্যাডমিন অ্যাপ্রুভাল: যাচাই করা হচ্ছে..."
            )
            textSize = 11f
            setTextColor(Color.parseColor("#94A3B8"))
            typeface = monoFont
            setPadding(0, 0, 0, (12 * d).toInt())
        }
        horizonCard.addView(tvHorizonSummary)

        btnOpenHorizon = Button(this).apply {
            text = AppLanguageManager.trMeta("OPEN META AI ULTRA PRO MAX", "মেটা এআই আল্ট্রা প্রো ম্যাক্স খুলুন")
            contentDescription = AppLanguageManager.trMeta("Open Meta AI Ultra Pro Max", "মেটা এআই আল্ট্রা প্রো ম্যাক্স খুলুন")
            textSize = 13f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_indigo)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            outlineProvider = null
            isAllCaps = false
            minimumHeight = (50 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (50 * d).toInt()
            )
            setOnClickListener { openHorizonSuite() }
        }
        horizonCard.addView(btnOpenHorizon)
        horizonCard.setOnClickListener { openHorizonSuite() }
        workspaceContainer.addView(horizonCard)

        tvBottomSwitchHint = TextView(this).apply {
            text = AppLanguageManager.trSys(
                "Tap the '⇄ Work' button inside anytime to return or switch workspace.",
                "ভেতরে থাকা '⇄ Work' বাটনে ট্যাপ করে যেকোনো সময় কাজ পরিবর্তন করতে পারবেন।"
            )
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#94A3B8"))
            typeface = sansFont
            setBackgroundResource(R.drawable.bg_card)
            background = background?.mutate()?.apply { alpha = 185 }
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
        }
        workspaceContainer.addView(tvBottomSwitchHint)

        content.addView(workspaceContainer)

        scroll.addView(content)
        outer.addView(scroll)
        rootFrame.addView(outer)
        val showedLangOverlay = isMetaOnlyEdition && !AppLanguageManager.hasSelectedLanguage(this)
        if (showedLangOverlay) {
            buildAndShowStartupLanguageOverlay(d, sansFont, monoFont)
        }
        setContentView(rootFrame)

        if (!isClonedStandalone && !hasShownStartupSplash) {
            hasShownStartupSplash = true
            playStartupSplashOverlay(d, sansFont, monoFont)
        }
        if (!showedLangOverlay) {
            val delayMs = if (!isClonedStandalone) 1450L else 250L
            rootFrame.postDelayed({
                if (!isFinishing && !isDestroyed) {
                    maybeShowFirstOpenChannelOverlay(d, sansFont, monoFont)
                }
            }, delayMs)
        }

        if (!isMetaIgOnlyEdition) {
            adminGuard = AdminControlManager.attachActivityGuard(
                activity = this,
                workKey = null,
                allowSwitchWork = false
            )
            AdminControlManager.addListener(adminStateListener)
            AdminControlManager.addMetaPaidApprovalListener(paidApprovalListener)
            AdminControlManager.addHorizonApprovalListener(horizonApprovalListener)
            AdminControlManager.addDeviceLockListener(deviceLockListener)
            AdminControlManager.addFirestoreErrorListener(firestoreErrorListener)
            Firebase.auth.addAuthStateListener(authStateListener)
            updateAuthUi(Firebase.auth.currentUser != null)
        } else {
            updateAuthUi(true)
        }
        applyLanguageUi()
        requestNotificationPermissionIfNeeded()
    }

    private fun buildAndShowStartupLanguageOverlay(d: Float, sansFont: Typeface?, monoFont: Typeface?) {
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#8805080B"))
            isClickable = true
            isFocusable = true
            elevation = 0f
            outlineProvider = null
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundResource(R.drawable.bg_card_blue)
            setPadding((22 * d).toInt(), (26 * d).toInt(), (22 * d).toInt(), (26 * d).toInt())
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ).apply {
                marginStart = (20 * d).toInt()
                marginEnd = (20 * d).toInt()
            }
        }

        card.addView(TextView(this).apply {
            text = "🌐 LANGUAGE / ভাষা নির্বাচন"
            textSize = 11f
            setTextColor(Color.parseColor("#67E8F9"))
            setBackgroundResource(R.drawable.bg_btn_blue_soft)
            setTypeface(monoFont, Typeface.BOLD)
            setPadding((14 * d).toInt(), (6 * d).toInt(), (14 * d).toInt(), (6 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (14 * d).toInt() }
        })

        card.addView(TextView(this).apply {
            text = "আপনার পছন্দের ভাষা নির্বাচন করুন\nChoose Your Language"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        })

        card.addView(TextView(this).apply {
            text = "বাংলা সিলেক্ট করলে সম্পূর্ণ অ্যাপ বাংলায় চলবে। English সিলেক্ট করলে পুরো অ্যাপ ইংরেজিতে চলবে।\n\nYou can switch anytime from the top 🌐 button."
            textSize = 12.5f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#CBD5E1"))
            typeface = sansFont
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (20 * d).toInt() }
        })

        val pickLang: (String) -> Unit = { code ->
            AppLanguageManager.setLanguage(this, code)
            overlay.animate()
                .alpha(0f)
                .setDuration(180L)
                .withEndAction {
                    try {
                        rootFrame.removeView(overlay)
                    } catch (_: Exception) {
                    }
                    languageSelectOverlay = null
                    maybeShowFirstOpenChannelOverlay(d, sansFont, monoFont)
                }
                .start()
            applyLanguageUi()
            AdminControlManager.notifyUiLanguageChanged()
            Toast.makeText(
                this,
                if (code == AppLanguageManager.LANG_BN) "✅ ভাষা বাংলা সেট করা হয়েছে" else "✅ Language set to English",
                Toast.LENGTH_SHORT
            ).show()
        }

        val btnBangla = Button(this).apply {
            text = "🇧🇩  বাংলা (Bangla)"
            contentDescription = "Select Bangla language"
            textSize = 15f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (56 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (56 * d).toInt()
            ).apply { bottomMargin = (12 * d).toInt() }
            setOnClickListener { pickLang(AppLanguageManager.LANG_BN) }
        }
        card.addView(btnBangla)

        val btnEnglish = Button(this).apply {
            text = "🇺🇸  English"
            contentDescription = "Select English language"
            textSize = 15f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_blue)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (56 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (56 * d).toInt()
            )
            setOnClickListener { pickLang(AppLanguageManager.LANG_EN) }
        }
        card.addView(btnEnglish)

        overlay.addView(card)
        languageSelectOverlay = overlay
        rootFrame.addView(overlay)
    }

    private fun maybeShowFirstOpenChannelOverlay(d: Float, sansFont: Typeface?, monoFont: Typeface?) {
        if (isFinishing || isDestroyed || !::rootFrame.isInitialized) return
        val prefs = getSharedPreferences("app_ui_state_v1", MODE_PRIVATE)
        if (prefs.getBoolean("ch_prompt_done_v1", false)) return
        // Mark shown immediately so it NEVER appears on 2nd or future app opens
        prefs.edit().putBoolean("ch_prompt_done_v1", true).commit()

        val overlay = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#9905080B"))
            isClickable = true
            isFocusable = true
            elevation = 0f
            outlineProvider = null
            alpha = 0f
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundResource(R.drawable.bg_card_emerald)
            setPadding((22 * d).toInt(), (24 * d).toInt(), (22 * d).toInt(), (22 * d).toInt())
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ).apply {
                marginStart = (22 * d).toInt()
                marginEnd = (22 * d).toInt()
            }
        }

        card.addView(TextView(this).apply {
            text = AppLanguageManager.trMeta("📢 OFFICIAL CHANNEL", "📢 অফিসিয়াল চ্যানেল")
            textSize = 11f
            setTextColor(Color.parseColor("#34D399"))
            setBackgroundResource(R.drawable.bg_badge_green)
            setTypeface(monoFont, Typeface.BOLD)
            setPadding((14 * d).toInt(), (6 * d).toInt(), (14 * d).toInt(), (6 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (14 * d).toInt() }
        })

        card.addView(TextView(this).apply {
            text = AppLanguageManager.trMeta(
                "Join Our Channel",
                "আমাদের চ্যানেলে জয়েন করুন"
            )
            textSize = 19f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        })

        card.addView(TextView(this).apply {
            text = AppLanguageManager.trMeta(
                "Stay connected for latest updates, working configs & important notices.",
                "নতুন আপডেট, কনফিগ ও জরুরি নোটিশ পেতে আমাদের অফিসিয়াল চ্যানেলে জয়েন করুন।"
            )
            textSize = 12.5f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#CBD5E1"))
            typeface = sansFont
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (18 * d).toInt() }
        })

        val dismissOverlay: () -> Unit = {
            overlay.animate()
                .alpha(0f)
                .setDuration(180L)
                .withEndAction {
                    try {
                        rootFrame.removeView(overlay)
                    } catch (_: Exception) {
                    }
                }
                .start()
        }

        val btnJoin = Button(this).apply {
            text = AppLanguageManager.trMeta("🚀 JOIN CHANNEL", "🚀 চ্যানেলে জয়েন করুন")
            contentDescription = AppLanguageManager.trMeta("Join official channel", "অফিসিয়াল চ্যানেলে জয়েন করুন")
            textSize = 14.5f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (52 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (52 * d).toInt()
            ).apply { bottomMargin = (10 * d).toInt() }
            setOnClickListener {
                val target = SecureVault.resolveSyncNode7()
                if (target.isNotEmpty()) {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                    } catch (_: Exception) {
                    }
                }
                dismissOverlay()
            }
        }
        card.addView(btnJoin)

        val btnLater = Button(this).apply {
            text = AppLanguageManager.trMeta("Continue to App", "পরে জয়েন করবো")
            contentDescription = AppLanguageManager.trMeta("Dismiss channel prompt", "চ্যানেল পপআপ বন্ধ করুন")
            textSize = 12.5f
            setTextColor(Color.parseColor("#94A3B8"))
            setBackgroundResource(R.drawable.bg_btn_unselected)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            )
            setOnClickListener { dismissOverlay() }
        }
        card.addView(btnLater)

        overlay.addView(card)
        rootFrame.addView(overlay)
        overlay.animate().alpha(1f).setDuration(220L).start()
    }

    private fun showLanguagePickerDialog() {
        val options = arrayOf("🇧🇩 বাংলা (Bangla)", "🇺🇸 English")
        val checkedIdx = if (AppLanguageManager.isBangla(this)) 0 else 1
        android.app.AlertDialog.Builder(this)
            .setTitle(AppLanguageManager.trMeta("Select Language", "ভাষা নির্বাচন করুন"))
            .setSingleChoiceItems(options, checkedIdx) { dialog, which ->
                val chosen = if (which == 0) AppLanguageManager.LANG_BN else AppLanguageManager.LANG_EN
                AppLanguageManager.setLanguage(this, chosen)
                applyLanguageUi()
                AdminControlManager.notifyUiLanguageChanged()
                dialog.dismiss()
                Toast.makeText(
                    this,
                    if (chosen == AppLanguageManager.LANG_BN) "✅ ভাষা বাংলা সেট করা হয়েছে" else "✅ Language set to English",
                    Toast.LENGTH_SHORT
                ).show()
            }
            .setNegativeButton(AppLanguageManager.trMeta("Cancel", "বাতিল"), null)
            .show()
    }

    private fun applyLanguageUi() {
        if (!isMetaOnlyEdition) return
        btnHeaderLang?.let {
            it.text = AppLanguageManager.displayChipLabel()
            it.contentDescription = AppLanguageManager.trMeta("Change language", "ভাষা পরিবর্তন করুন")
        }
        if (::tvHeaderTitle.isInitialized) {
            tvHeaderTitle.text = AppLanguageManager.trMeta("META AI ULTRA PRO MAX", "মেটা এআই আল্ট্রা প্রো ম্যাক্স")
        }
        if (::btnHeaderSignOut.isInitialized) {
            btnHeaderSignOut.text = AppLanguageManager.trMeta("Sign Out", "লগআউট")
            btnHeaderSignOut.contentDescription = AppLanguageManager.trMeta("Sign out of account", "অ্যাকাউন্ট থেকে লগআউট করুন")
        }
        if (::tvAuthBadge.isInitialized) {
            tvAuthBadge.text = AppLanguageManager.trMeta("EMAIL & PASSWORD ACCESS", "ইমেইল ও পাসওয়ার্ড লগইন")
            btnTabSignIn.text = AppLanguageManager.trMeta("Sign In", "সাইন ইন")
            btnTabSignUp.text = AppLanguageManager.trMeta("Create Account", "অ্যাকাউন্ট খুলুন")
            tvNameLabel.text = AppLanguageManager.trMeta("FULL NAME", "পূর্ণ নাম")
            etAuthName.hint = AppLanguageManager.trSys("Enter your full name", "আপনার নাম লিখুন")
            tvEmailLabel.text = AppLanguageManager.trMeta("EMAIL ADDRESS", "ইমেইল অ্যাড্রেস")
            tvPasswordLabel.text = AppLanguageManager.trMeta("PASSWORD", "পাসওয়ার্ড")
            btnToggleAuthPassword.text = if (isAuthPasswordVisible) {
                AppLanguageManager.trMeta("HIDE", "লুকান")
            } else {
                AppLanguageManager.trMeta("SHOW", "দেখুন")
            }
            btnForgotPassword.text = AppLanguageManager.trMeta("Forgot Password?", "পাসওয়ার্ড ভুলে গেছেন?")
            setAuthMode(isRegisterMode)
        }
        if (::tvVerifyBadge.isInitialized) {
            tvVerifyBadge.text = AppLanguageManager.trMeta("EMAIL VERIFICATION REQUIRED", "ইমেইল ভেরিফিকেশন প্রয়োজন")
            tvVerifyTitle.text = AppLanguageManager.trSys("Verify your Gmail", "আপনার Gmail ভেরিফাই করুন")
            btnVerifyGateCheck.text = AppLanguageManager.trSys("✓ Check Verification (Continue)", "✓ ভেরিফাই চেক করুন (Continue)")
            btnVerifyGateResend.text = AppLanguageManager.trSys("↻ Resend Verification Link", "↻ ভেরিফিকেশন লিংক পুনরায় পাঠান")
            btnVerifyGateSignOut.text = AppLanguageManager.trSys("Sign Out / Switch Account", "Sign Out / অন্য অ্যাকাউন্ট")
        }
        if (::tvDeviceBadge.isInitialized) {
            tvDeviceBadge.text = AppLanguageManager.trMeta("SINGLE DEVICE SECURITY", "একক ডিভাইস সুরক্ষা")
            btnDeviceCheckRetry.text = AppLanguageManager.trSys("↻ Verify Again", "↻ আবার যাচাই করুন")
            btnDeviceCheckSignOut.text = AppLanguageManager.trSys("Sign Out / Switch Account", "Sign Out / অন্য অ্যাকাউন্ট")
        }
        if (::tvBannedBadge.isInitialized) {
            tvBannedBadge.text = AppLanguageManager.trMeta("🚫 ACCOUNT BANNED", "🚫 অ্যাকাউন্ট ব্যান্ড")
            tvBannedTitle.text = AppLanguageManager.trSys("🚫 This account is banned!", "🚫 এই অ্যাকাউন্টটি ব্যান্ড করা হয়েছে!")
            btnBannedGateRetry.text = AppLanguageManager.trMeta("↻ CHECK STATUS NOW", "↻ এখনই স্ট্যাটাস চেক করুন")
            btnBannedGateSignOut.text = AppLanguageManager.trSys("🚪 SIGN OUT / SWITCH ACCOUNT", "🚪 SIGN OUT / অন্য অ্যাকাউন্ট")
        }
        if (::tvChooseWorkspaceTitle.isInitialized) {
            tvChooseWorkspaceTitle.text = AppLanguageManager.trMeta("CHOOSE WORKSPACE", "ওয়ার্কস্পেস নির্বাচন করুন")
            tvHorizonTitle.text = AppLanguageManager.trMeta("META AI ULTRA PRO MAX", "মেটা এআই আল্ট্রা প্রো ম্যাক্স")
            tvHorizonDesc.text = AppLanguageManager.trMeta(
                "Multi-Worker Auto Create → Muse Login → FK 2FA → Del Mail",
                "মাল্টি-ওয়ার্কার অটো ক্রিয়েট → মিউজ লগইন → FK 2FA → মেইল ডিলিট"
            )
            tvBottomSwitchHint.text = AppLanguageManager.trSys(
                "Tap the '⇄ Work' button inside anytime to return or switch workspace.",
                "ভেতরে থাকা '⇄ Work' বাটনে ট্যাপ করে যেকোনো সময় কাজ পরিবর্তন করতে পারবেন।"
            )
        }
        lastFirestoreErrorMsg?.let { err ->
            if (err.isNotBlank() && ::tvFirebaseDiagBanner.isInitialized) {
                val retryTap = AppLanguageManager.trSys("(Tap to reconnect)", "(ট্যাপ করে পুনরায় কানেক্ট করুন)")
                tvFirebaseDiagBanner.text = "⚠️ $err\n\n$retryTap"
            }
        }
        updateAuthUi(Firebase.auth.currentUser != null)
        updateHorizonSummaryBadge()
        applyWorkStates(AdminControlManager.currentState)
    }

    private fun playStartupSplashOverlay(d: Float, sansFont: Typeface?, monoFont: Typeface?) {
        val splashOverlay = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#7805080B"))
            isClickable = true
            isFocusable = true
            elevation = 0f
            outlineProvider = null
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val centerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }

        val zBadge = TextView(this).apply {
            text = "Z"
            textSize = 34f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
            elevation = 0f
            outlineProvider = null
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#0891B2"), Color.parseColor("#10B981"))
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 18f * d
            }
            alpha = 0f
            scaleX = 0.72f
            scaleY = 0.72f
            layoutParams = LinearLayout.LayoutParams((74 * d).toInt(), (74 * d).toInt()).apply {
                bottomMargin = (18 * d).toInt()
            }
        }
        centerCol.addView(zBadge)

        val titleView = TextView(this).apply {
            text = when {
                isFbOnlyEdition -> "FACEBOOK PRO"
                isMetaIgOnlyEdition -> "META & IG PRO"
                isMetaOnlyEdition -> "META AI ULTRA PRO MAX"
                else -> "SMART EARNING Z"
            }
            textSize = 24f
            letterSpacing = 0.12f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#F8FAFC"))
            setTypeface(sansFont, Typeface.BOLD)
            alpha = 0f
            translationY = 18f * d
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (6 * d).toInt() }
        }
        centerCol.addView(titleView)

        val subView = TextView(this).apply {
            text = when {
                isFbOnlyEdition -> "ONLY FACEBOOK SUITE"
                isMetaIgOnlyEdition -> "ALL 9 TOOLS • FREE LIFETIME"
                isMetaOnlyEdition -> "PRO AUTOMATION SUITE"
                else -> "PRO AUTOMATION SUITE"
            }
            textSize = 11f
            letterSpacing = 0.18f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#34D399"))
            setTypeface(monoFont, Typeface.BOLD)
            alpha = 0f
            translationY = 12f * d
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (18 * d).toInt() }
        }
        centerCol.addView(subView)

        val accentBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            scaleX = 0f
            alpha = 0f
            layoutParams = LinearLayout.LayoutParams((168 * d).toInt(), (3 * d).toInt())
        }
        listOf("#06B6D4", "#10B981", "#8B5CF6", "#F59E0B").forEach { hex ->
            accentBar.addView(View(this).apply {
                setBackgroundColor(Color.parseColor(hex))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            })
        }
        centerCol.addView(accentBar)

        splashOverlay.addView(centerCol)
        rootFrame.addView(splashOverlay)

        val interp = DecelerateInterpolator(1.6f)
        zBadge.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(420L)
            .setInterpolator(interp)
            .start()

        titleView.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(140L)
            .setDuration(420L)
            .setInterpolator(interp)
            .start()

        subView.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(240L)
            .setDuration(380L)
            .setInterpolator(interp)
            .start()

        accentBar.animate()
            .alpha(1f)
            .scaleX(1f)
            .setStartDelay(300L)
            .setDuration(420L)
            .setInterpolator(interp)
            .start()

        splashOverlay.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            splashOverlay.animate()
                .alpha(0f)
                .setDuration(260L)
                .withEndAction {
                    try {
                        rootFrame.removeView(splashOverlay)
                    } catch (_: Exception) {
                    }
                }
                .start()
        }, 1150L)
    }

    override fun onResume() {
        super.onResume()
        if (BuildConfig.APP_EDITION == "DARK_WEB") return
        bgVideoView?.resumePlayback()
        if (isMetaOnlyEdition) {
            applyLanguageUi()
        }
        if (!isMetaIgOnlyEdition && Firebase.auth.currentUser != null) {
            AdminControlManager.refreshNow()
        }
    }

    override fun onPause() {
        if (BuildConfig.APP_EDITION != "DARK_WEB") {
            bgVideoView?.pausePlayback()
        }
        super.onPause()
    }

    override fun onDestroy() {
        if (BuildConfig.APP_EDITION == "DARK_WEB") {
            super.onDestroy()
            return
        }
        bgVideoView?.releasePlayback()
        bgVideoView = null
        if (!isMetaIgOnlyEdition) {
            Firebase.auth.removeAuthStateListener(authStateListener)
        }
        AdminControlManager.removeListener(adminStateListener)
        AdminControlManager.removeMetaPaidApprovalListener(paidApprovalListener)
        AdminControlManager.removeHorizonApprovalListener(horizonApprovalListener)
        AdminControlManager.removeDeviceLockListener(deviceLockListener)
        AdminControlManager.removeFirestoreErrorListener(firestoreErrorListener)
        adminGuard?.detach()
        adminGuard = null
        super.onDestroy()
    }

    private fun setAuthMode(register: Boolean) {
        val changed = isRegisterMode != register
        isRegisterMode = register
        tvAuthStatus.visibility = View.GONE
        nameFieldContainer.visibility = if (register) View.VISIBLE else View.GONE
        btnForgotPassword.visibility = if (register) View.GONE else View.VISIBLE

        if (register) {
            btnTabSignUp.setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            btnTabSignUp.setTextColor(Color.parseColor("#041E15"))
            btnTabSignIn.setBackgroundResource(R.drawable.bg_btn_unselected)
            btnTabSignIn.setTextColor(Color.parseColor("#CBD5E1"))
            etAuthEmail.hint = AppLanguageManager.trMeta(
                "example@gmail.com (Only @gmail.com)",
                "example@gmail.com (শুধু @gmail.com)"
            )
            tvAuthTitle.text = AppLanguageManager.trSys("Create a new account", "নতুন অ্যাকাউন্ট তৈরি করুন")
            tvAuthSubtitle.text = AppLanguageManager.trSys(
                "Only @gmail.com is allowed for Sign Up. A verification link will be sent to your email.",
                "শুধুমাত্র @gmail.com দিয়ে Sign Up করা যাবে। সাইন আপের পর ইমেইলে ভেরিফিকেশন লিংক যাবে।"
            )
            if (!isSigningIn) {
                btnEmailAuthSubmit.text = AppLanguageManager.trMeta("Create Account", "অ্যাকাউন্ট খুলুন")
            }
            if (changed) UiMotionHelper.animateReveal(nameFieldContainer, slideDp = 8f, durationMs = 150L)
        } else {
            btnTabSignIn.setBackgroundResource(R.drawable.bg_btn_solid_blue)
            btnTabSignIn.setTextColor(Color.parseColor("#FFFFFF"))
            btnTabSignUp.setBackgroundResource(R.drawable.bg_btn_unselected)
            btnTabSignUp.setTextColor(Color.parseColor("#CBD5E1"))
            etAuthEmail.hint = "example@gmail.com"
            tvAuthTitle.text = AppLanguageManager.trSys("Sign in to use the app", "অ্যাপ ব্যবহার করতে লগইন করুন")
            tvAuthSubtitle.text = AppLanguageManager.trSys(
                "Sign in directly using your Email and Password.",
                "আপনার Email ও Password দিয়ে সরাসরি লগইন করুন।"
            )
            if (!isSigningIn) {
                btnEmailAuthSubmit.text = AppLanguageManager.trMeta("Sign In", "সাইন ইন")
            }
            if (changed) UiMotionHelper.animateReveal(btnForgotPassword, slideDp = 6f, durationMs = 140L)
        }
        if (changed) {
            UiMotionHelper.animateReveal(tvAuthTitle, slideDp = 5f, durationMs = 140L)
        }
    }

    private fun toggleAuthPasswordVisibility() {
        isAuthPasswordVisible = !isAuthPasswordVisible
        val pos = etAuthPassword.selectionStart.coerceAtLeast(0)
        etAuthPassword.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        etAuthPassword.transformationMethod = if (isAuthPasswordVisible) {
            null
        } else {
            UiMotionHelper.DotMaskTransformationMethod
        }
        Selection.setSelection(etAuthPassword.text, pos.coerceAtMost(etAuthPassword.text.length))
        btnToggleAuthPassword.text = if (isAuthPasswordVisible) {
            AppLanguageManager.trMeta("HIDE", "লুকান")
        } else {
            AppLanguageManager.trMeta("SHOW", "দেখুন")
        }
    }

    private fun updateAuthUi(isAuthenticated: Boolean) {
        if (AuthIntegrityGuard.isManifestTampered()) {
            workspaceContainer.visibility = View.GONE
            deviceCheckCard.visibility = View.GONE
            bannedGateCard.visibility = View.GONE
            topActionsBar.visibility = View.GONE
            return
        }
        if (isFbOnlyEdition || isMetaIgOnlyEdition) {
            authGateCard.visibility = View.GONE
            verifyEmailGateCard.visibility = View.GONE
            deviceCheckCard.visibility = View.GONE
            bannedGateCard.visibility = View.GONE
            btnHeaderSignOut.visibility = View.GONE
            topActionsBar.visibility = View.GONE
            val wasHidden = workspaceContainer.visibility != View.VISIBLE
            workspaceContainer.visibility = View.VISIBLE
            tvHeaderSubtitle.text = if (isFbOnlyEdition) {
                "Only Facebook Suite"
            } else {
                "All 9 Tools • Free Lifetime"
            }
            applyWorkStates(AdminControlManager.currentState)
            updateMetaPaidSummaryBadge()
            if (wasHidden) UiMotionHelper.animateReveal(workspaceContainer)
            return
        }
        val user = Firebase.auth.currentUser
        if (isAuthenticated && user != null) {
            authGateCard.visibility = View.GONE
            btnHeaderSignOut.visibility = View.VISIBLE
            tvAuthStatus.visibility = View.GONE
            btnEmailAuthSubmit.isEnabled = true
            btnEmailAuthSubmit.text = if (isRegisterMode) {
                AppLanguageManager.trMeta("Create Account", "অ্যাকাউন্ট খুলুন")
            } else {
                AppLanguageManager.trMeta("Sign In", "সাইন ইন")
            }

            val lockState = AdminControlManager.currentDeviceLockState

            if (!user.isEmailVerified) {
                val wasHidden = verifyEmailGateCard.visibility != View.VISIBLE
                verifyEmailGateCard.visibility = View.VISIBLE
                deviceCheckCard.visibility = View.GONE
                bannedGateCard.visibility = View.GONE
                workspaceContainer.visibility = View.GONE
                topActionsBar.visibility = View.GONE
                val userEmail = user.email?.takeIf { it.isNotBlank() }
                    ?: AppLanguageManager.trSys("your Email", "আপনার Email")
                tvHeaderSubtitle.text = AppLanguageManager.trMeta(
                    "Email Verification Pending",
                    "ইমেইল ভেরিফিকেশন বাকি"
                )
                tvVerifyGateEmail.text = AppLanguageManager.trSys(
                    "A verification link was sent to $userEmail during Sign Up. Check Gmail, click the link, then tap '✓ Check Verification'.",
                    "$userEmail-এ Sign Up করার সময় একটি ভেরিফিকেশন লিংক পাঠানো হয়েছে। Gmail চেক করে লিংকে ক্লিক করুন, তারপর '✓ ভেরিফাই চেক করুন' বাটনে চাপ দিন।"
                )
                if (wasHidden) UiMotionHelper.animateReveal(verifyEmailGateCard)
            } else if (lockState.isBanned) {
                verifyEmailGateCard.visibility = View.GONE
                deviceCheckCard.visibility = View.GONE
                workspaceContainer.visibility = View.GONE
                topActionsBar.visibility = View.GONE
                val wasHidden = bannedGateCard.visibility != View.VISIBLE
                bannedGateCard.visibility = View.VISIBLE
                val em = AdminControlManager.normalizeEmailKey(user.email).ifBlank {
                    AppLanguageManager.trMeta("No Email", "ইমেইল নেই")
                }
                val reason = lockState.banReason.ifBlank {
                    AppLanguageManager.trSys(
                        "This account was banned for attempting to log in on multiple devices with one Gmail.",
                        "একটি Gmail দিয়ে একাধিক মোবাইলে লগইন চেষ্টা করার কারণে এই অ্যাকাউন্টটি ব্যান্ড করা হয়েছে।"
                    )
                }
                val emailLbl = AppLanguageManager.trMeta("Email", "ইমেইল")
                val firstDevLbl = AppLanguageManager.trMeta("First Device", "প্রথম ডিভাইস")
                val thisDevLbl = AppLanguageManager.trMeta("This Device", "বর্তমান ডিভাইস")
                tvBannedGateMsg.text =
                    "$reason\n\n📧 $emailLbl: $em\n🔒 $firstDevLbl: ${lockState.boundDeviceId.ifBlank { "Unknown" }}\n📱 $thisDevLbl: ${lockState.currentDeviceId.ifBlank { "Unknown" }}"
                tvHeaderSubtitle.text = AppLanguageManager.trMeta("🚫 ACCOUNT BANNED", "🚫 অ্যাকাউন্ট ব্যান্ড")
                if (wasHidden) UiMotionHelper.animateReveal(bannedGateCard)
            } else if (!lockState.isLoaded || !lockState.isAuthorized) {
                verifyEmailGateCard.visibility = View.GONE
                bannedGateCard.visibility = View.GONE
                workspaceContainer.visibility = View.GONE
                topActionsBar.visibility = View.GONE
                val wasHidden = deviceCheckCard.visibility != View.VISIBLE
                deviceCheckCard.visibility = View.VISIBLE
                if (!lockState.isLoaded) {
                    tvDeviceCheckTitle.text = AppLanguageManager.trSys("Verifying device...", "ডিভাইস যাচাই করা হচ্ছে...")
                    tvDeviceCheckMsg.text = AppLanguageManager.trSys(
                        "One Gmail works on one device only. Checking device status from server...",
                        "একটি Gmail শুধুমাত্র একটি মোবাইলে চলবে। সার্ভার থেকে ডিভাইস স্ট্যাটাস চেক করা হচ্ছে..."
                    )
                    tvHeaderSubtitle.text = AppLanguageManager.trMeta("Verifying Device...", "ডিভাইস যাচাই হচ্ছে...")
                } else {
                    tvDeviceCheckTitle.text = AppLanguageManager.trSys("Device verification incomplete", "ডিভাইস যাচাই সম্পন্ন হয়নি")
                    tvDeviceCheckMsg.text =
                        lockState.errorMessage ?: AppLanguageManager.trSys(
                            "Check your internet connection and tap 'Verify Again'.",
                            "ইন্টারনেট সংযোগ চেক করে 'আবার যাচাই করুন' বাটনে চাপ দিন।"
                        )
                    tvHeaderSubtitle.text = AppLanguageManager.trMeta("Verification Required", "ভেরিফিকেশন প্রয়োজন")
                }
                if (wasHidden) UiMotionHelper.animateReveal(deviceCheckCard)
            } else if (isClonedStandalone) {
                verifyEmailGateCard.visibility = View.GONE
                deviceCheckCard.visibility = View.GONE
                bannedGateCard.visibility = View.GONE
                workspaceContainer.visibility = View.GONE
                topActionsBar.visibility = View.GONE
                tvHeaderSubtitle.text = "Opening 7. META CREATE..."
                if (!isLaunchingClonedTarget) {
                    isLaunchingClonedTarget = true
                    startActivity(
                        Intent(this, MetaCreate7Activity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    )
                    finish()
                }
            } else {
                val wasHidden = workspaceContainer.visibility != View.VISIBLE
                verifyEmailGateCard.visibility = View.GONE
                deviceCheckCard.visibility = View.GONE
                bannedGateCard.visibility = View.GONE
                workspaceContainer.visibility = View.VISIBLE
                topActionsBar.visibility = if (isFbOnlyEdition || isMetaOnlyEdition || isMetaIgOnlyEdition) View.GONE else View.VISIBLE
                tvHeaderSubtitle.text = user.email?.takeIf { it.isNotBlank() }
                    ?: AppLanguageManager.trMeta("Select Work Mode", "কাজের মোড নির্বাচন করুন")
                applyWorkStates(AdminControlManager.currentState)
                updateMetaPaidSummaryBadge()
                updateHorizonSummaryBadge()
                if (wasHidden) UiMotionHelper.animateReveal(workspaceContainer)
            }
        } else {
            val wasHidden = authGateCard.visibility != View.VISIBLE
            workspaceContainer.visibility = View.GONE
            verifyEmailGateCard.visibility = View.GONE
            deviceCheckCard.visibility = View.GONE
            bannedGateCard.visibility = View.GONE
            authGateCard.visibility = View.VISIBLE
            btnTabSignUp.visibility = View.VISIBLE
            btnTabSignIn.visibility = View.VISIBLE
            btnHeaderSignOut.visibility = View.GONE
            topActionsBar.visibility = View.GONE
            tvHeaderSubtitle.text = AppLanguageManager.trMeta("Sign-In Required", "সাইন-ইন প্রয়োজন")
            if (!isSigningIn) {
                btnEmailAuthSubmit.isEnabled = true
                btnEmailAuthSubmit.text = if (isRegisterMode) {
                    AppLanguageManager.trMeta("Create Account", "অ্যাকাউন্ট খুলুন")
                } else {
                    AppLanguageManager.trMeta("Sign In", "সাইন ইন")
                }
            }
            if (wasHidden) UiMotionHelper.animateReveal(authGateCard)
        }
    }

    private fun updateMetaPaidSummaryBadge() {
        if (!::tvMetaPaidSummary.isInitialized) return
        when {
            isMetaIgOnlyEdition -> {
                tvMetaPaidSummary.text = "✅ FREE • ♾️ Lifetime Unlimited (All 9 Tools)"
                tvMetaPaidSummary.setTextColor(Color.parseColor("#34D399"))
            }
            AdminControlManager.hasMetaIgEmailApproval() -> {
                tvMetaPaidSummary.text = "✅ APPROVED • ♾️ Lifetime Unlimited Access"
                tvMetaPaidSummary.setTextColor(Color.parseColor("#34D399"))
            }
            !AdminControlManager.isMetaIgApprovalLoaded -> {
                tvMetaPaidSummary.text = "⏳ Checking Email Approval..."
                tvMetaPaidSummary.setTextColor(Color.parseColor("#94A3B8"))
            }
            else -> {
                tvMetaPaidSummary.text = "🔒 LOCKED • Admin Email Approval Required"
                tvMetaPaidSummary.setTextColor(Color.parseColor("#FDA4AF"))
            }
        }
    }

    private fun updateHorizonSummaryBadge() {
        if (isMetaIgOnlyEdition || !::tvHorizonSummary.isInitialized) return
        val rec = AdminControlManager.currentHorizonApproval
        val userEmail = AdminControlManager.normalizeEmailKey(Firebase.auth.currentUser?.email)
        when {
            AdminControlManager.hasHorizonSuiteEmailApproval() && rec != null -> {
                val approvedPrefix = AppLanguageManager.trMeta("✅ APPROVED", "✅ অনুমোদিত")
                tvHorizonSummary.text = "$approvedPrefix • ${rec.horizonSummaryLine()}"
                tvHorizonSummary.setTextColor(Color.parseColor("#34D399"))
            }
            !AdminControlManager.isHorizonApprovalLoaded -> {
                tvHorizonSummary.text = AppLanguageManager.trMeta(
                    "⏳ Checking Email Approval...",
                    "⏳ ইমেইল অ্যাপ্রুভাল যাচাই হচ্ছে..."
                )
                tvHorizonSummary.setTextColor(Color.parseColor("#94A3B8"))
            }
            rec != null && rec.email == userEmail -> {
                val reason = rec.horizonLockReasonBangla().ifBlank {
                    AppLanguageManager.trSys("Approval required", "Approval প্রয়োজন")
                }
                tvHorizonSummary.text = "🔒 $reason\n📊 ${rec.horizonSummaryLine()}"
                val isDailyWait = rec.dailyLimit > 0 &&
                    rec.effectiveDailyUsed() >= rec.dailyLimit &&
                    rec.isTimeValid() &&
                    rec.remainingTotalAccounts() > 0
                tvHorizonSummary.setTextColor(Color.parseColor(if (isDailyWait) "#FCD34D" else "#FDA4AF"))
            }
            else -> {
                tvHorizonSummary.text = AppLanguageManager.trMeta(
                    "🔒 LOCKED • Admin Email Approval Required",
                    "🔒 লক করা • অ্যাডমিন ইমেইল অ্যাপ্রুভাল প্রয়োজন"
                )
                tvHorizonSummary.setTextColor(Color.parseColor("#FDA4AF"))
            }
        }
    }

    private fun handleEmailAuthSubmit() {
        if (isSigningIn) return
        val email = etAuthEmail.text.toString()
        val password = etAuthPassword.text.toString()

        isSigningIn = true
        tvAuthStatus.visibility = View.GONE
        btnEmailAuthSubmit.isEnabled = false

        if (isRegisterMode) {
            btnEmailAuthSubmit.text = AppLanguageManager.trMeta("Creating Account...", "অ্যাকাউন্ট তৈরি হচ্ছে...")
            EmailAuthHelper.signUpWithEmail(
                rawName = etAuthName.text.toString(),
                rawEmail = email,
                password = password,
                scope = lifecycleScope,
                onAuthSuccess = { verificationSent ->
                    isSigningIn = false
                    updateAuthUi(true)
                    AdminControlManager.syncCurrentUserNow(this)
                    AdminControlManager.refreshNow()
                    if (verificationSent) {
                        Toast.makeText(
                            this,
                            AppLanguageManager.trSys(
                                "Account created! A verification link has been sent to your Gmail inbox.",
                                "অ্যাকাউন্ট তৈরি হয়েছে! আপনার Gmail ইনবক্সে ভেরিফিকেশন লিংক পাঠানো হয়েছে।"
                            ),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                },
                onAuthError = { errorMsg ->
                    isSigningIn = false
                    btnEmailAuthSubmit.isEnabled = true
                    btnEmailAuthSubmit.text = AppLanguageManager.trMeta("Create Account", "অ্যাকাউন্ট খুলুন")
                    tvAuthStatus.setTextColor(Color.parseColor("#FDA4AF"))
                    tvAuthStatus.text = errorMsg
                    tvAuthStatus.visibility = View.VISIBLE
                }
            )
        } else {
            btnEmailAuthSubmit.text = AppLanguageManager.trMeta("Signing in...", "লগইন হচ্ছে...")
            EmailAuthHelper.signInWithEmail(
                rawEmail = email,
                password = password,
                scope = lifecycleScope,
                onAuthSuccess = {
                    isSigningIn = false
                    updateAuthUi(true)
                    AdminControlManager.syncCurrentUserNow(this)
                    AdminControlManager.refreshNow()
                },
                onAuthError = { errorMsg ->
                    isSigningIn = false
                    btnEmailAuthSubmit.isEnabled = true
                    btnEmailAuthSubmit.text = AppLanguageManager.trMeta("Sign In", "সাইন ইন")
                    tvAuthStatus.setTextColor(Color.parseColor("#FDA4AF"))
                    tvAuthStatus.text = errorMsg
                    tvAuthStatus.visibility = View.VISIBLE
                }
            )
        }
    }

    private fun handleForgotPassword() {
        if (isSigningIn) return
        tvAuthStatus.visibility = View.GONE
        btnForgotPassword.isEnabled = false
        EmailAuthHelper.sendPasswordReset(
            rawEmail = etAuthEmail.text.toString(),
            scope = lifecycleScope,
            onSent = {
                btnForgotPassword.isEnabled = true
                tvAuthStatus.setTextColor(Color.parseColor("#34D399"))
                tvAuthStatus.text = AppLanguageManager.trSys(
                    "Password reset link sent to your Email.",
                    "Password রিসেট লিংক আপনার Email-এ পাঠানো হয়েছে।"
                )
                tvAuthStatus.visibility = View.VISIBLE
            },
            onError = { errorMsg ->
                btnForgotPassword.isEnabled = true
                tvAuthStatus.setTextColor(Color.parseColor("#FDA4AF"))
                tvAuthStatus.text = errorMsg
                tvAuthStatus.visibility = View.VISIBLE
            }
        )
    }

    private fun handleResendVerification() {
        btnVerifyGateResend.isEnabled = false
        EmailAuthHelper.resendVerificationEmail(
            scope = lifecycleScope,
            onSent = {
                btnVerifyGateResend.isEnabled = true
                Toast.makeText(
                    this,
                    AppLanguageManager.trSys(
                        "Verification link sent! Check your Gmail inbox/spam and tap Refresh.",
                        "ভেরিফিকেশন লিংক পাঠানো হয়েছে। Gmail ইনবক্স/স্প্যাম চেক করে Refresh চাপুন।"
                    ),
                    Toast.LENGTH_LONG
                ).show()
            },
            onError = { err ->
                btnVerifyGateResend.isEnabled = true
                Toast.makeText(this, err, Toast.LENGTH_LONG).show()
            }
        )
    }

    private fun handleRefreshVerification() {
        btnVerifyGateCheck.isEnabled = false
        EmailAuthHelper.reloadCurrentUser(
            scope = lifecycleScope,
            onReloaded = { verified ->
                btnVerifyGateCheck.isEnabled = true
                updateAuthUi(Firebase.auth.currentUser != null)
                if (verified) {
                    Toast.makeText(
                        this,
                        AppLanguageManager.trSys(
                            "✅ Gmail verified! App unlocked.",
                            "✅ Gmail ভেরিফাই সম্পন্ন! অ্যাপ আনলক হয়েছে।"
                        ),
                        Toast.LENGTH_SHORT
                    ).show()
                    AdminControlManager.restartFirestoreListeners(this)
                    AdminControlManager.syncCurrentUserNow(this)
                } else {
                    Toast.makeText(
                        this,
                        AppLanguageManager.trSys(
                            "Not verified yet. Click the link in your Gmail and try again.",
                            "এখনো ভেরিফাই হয়নি। Gmail-এর লিংকে ক্লিক করে আবার চেষ্টা করুন।"
                        ),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onError = { err ->
                btnVerifyGateCheck.isEnabled = true
                Toast.makeText(this, err, Toast.LENGTH_LONG).show()
            }
        )
    }

    private fun handleSignOutClick() {
        btnHeaderSignOut.isEnabled = false
        EmailAuthHelper.signOut(
            scope = lifecycleScope,
            onSignOutComplete = {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        btnHeaderSignOut.isEnabled = true
                        etAuthPassword.setText("")
                        updateAuthUi(false)
                    }
                }
            }
        )
    }

    private fun openAiChat() {
        if (isFbOnlyEdition || isMetaOnlyEdition || isMetaIgOnlyEdition) return
        val user = Firebase.auth.currentUser
        if (user == null || !user.isEmailVerified) return
        if (!AdminControlManager.isCurrentDeviceAuthorized()) return
        val state = AdminControlManager.currentState
        if (!state.isWorkAllowed(AdminControlManager.WORK_AI_CHAT)) {
            Toast.makeText(
                this,
                state.workOffMessage.ifBlank { "AI Chat বর্তমানে বন্ধ আছে।" },
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        startActivity(
            Intent(this, AiChatActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        )
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    9101
                )
            }
        }
    }

    private fun applyWorkStates(state: AdminControlManager.ControlState) {
        if (::fbCard.isInitialized) {
            fbCard.visibility = if (isMetaOnlyEdition || isMetaIgOnlyEdition) View.GONE else View.VISIBLE
        }
        if (::metaIgCard.isInitialized) {
            metaIgCard.visibility = if (isFbOnlyEdition || isMetaOnlyEdition) View.GONE else View.VISIBLE
        }
        if (::horizonCard.isInitialized) {
            horizonCard.visibility = if (isFbOnlyEdition || isMetaIgOnlyEdition) View.GONE else View.VISIBLE
        }
        if (::topActionsBar.isInitialized && (isFbOnlyEdition || isMetaOnlyEdition || isMetaIgOnlyEdition)) {
            topActionsBar.visibility = View.GONE
        }

        val fbAllowed = state.isWorkAllowed(AdminControlManager.WORK_FACEBOOK)
        val metaIgAllowed = state.isWorkAllowed(AdminControlManager.WORK_META_IG_ANY)
        val horizonAllowed = state.isWorkAllowed(AdminControlManager.WORK_HORIZON_META_10)
        val aiChatAllowed = state.isWorkAllowed(AdminControlManager.WORK_AI_CHAT)

        if (::btnHeaderChat.isInitialized) {
            if (aiChatAllowed) {
                btnHeaderChat.alpha = 1f
                btnHeaderChat.text = "💬 AI Chat"
                btnHeaderChat.setTextColor(Color.parseColor("#FFFFFF"))
                btnHeaderChat.setBackgroundResource(R.drawable.bg_btn_solid_blue)
            } else {
                btnHeaderChat.alpha = 0.65f
                btnHeaderChat.text = "💬 AI Chat OFF"
                btnHeaderChat.setTextColor(Color.parseColor("#CBD5E1"))
                btnHeaderChat.setBackgroundResource(R.drawable.bg_btn_unselected)
            }
        }

        if (!state.allWorksEnabled) {
            val rawWorkOff = state.workOffMessage.trim()
            val defaultBn = "এই কাজটি বর্তমানে অ্যাডমিন বন্ধ রেখেছেন।"
            tvAllWorksBanner.text = if (rawWorkOff.isBlank() || rawWorkOff == defaultBn) {
                AppLanguageManager.trSys(
                    "All works are currently paused by Admin.",
                    "সব কাজ বর্তমানে অ্যাডমিন বন্ধ রেখেছেন।"
                )
            } else {
                rawWorkOff
            }
            tvAllWorksBanner.visibility = View.VISIBLE
        } else {
            tvAllWorksBanner.visibility = View.GONE
        }

        if (fbAllowed) {
            fbCard.alpha = 1f
            tvFbBadge.text = "FB SUITE"
            tvFbBadge.setTextColor(Color.parseColor("#67E8F9"))
            tvFbBadge.setBackgroundResource(R.drawable.bg_btn_blue_soft)
            btnOpenFb.text = "OPEN WORK FACEBOOK"
            btnOpenFb.setTextColor(Color.parseColor("#FFFFFF"))
            btnOpenFb.setBackgroundResource(R.drawable.bg_btn_solid_blue)
        } else {
            fbCard.alpha = 0.65f
            tvFbBadge.text = "OFF"
            tvFbBadge.setTextColor(Color.parseColor("#FDA4AF"))
            tvFbBadge.setBackgroundResource(R.drawable.bg_badge_rose)
            btnOpenFb.text = "WORK FACEBOOK OFF"
            btnOpenFb.setTextColor(Color.parseColor("#CBD5E1"))
            btnOpenFb.setBackgroundResource(R.drawable.bg_btn_unselected)
        }

        val metaIgApproved = AdminControlManager.hasMetaIgEmailApproval()
        if (!metaIgAllowed) {
            metaIgCard.alpha = 0.65f
            tvMetaIgBadge.text = "OFF"
            tvMetaIgBadge.setTextColor(Color.parseColor("#FDA4AF"))
            tvMetaIgBadge.setBackgroundResource(R.drawable.bg_badge_rose)
            btnOpenMetaIg.text = "META & IG OFF"
            btnOpenMetaIg.setTextColor(Color.parseColor("#CBD5E1"))
            btnOpenMetaIg.setBackgroundResource(R.drawable.bg_btn_unselected)
        } else if (metaIgApproved) {
            metaIgCard.alpha = 1f
            tvMetaIgBadge.text = if (isMetaIgOnlyEdition) "FREE • ♾️" else "APPROVED • ♾️"
            tvMetaIgBadge.setTextColor(Color.parseColor("#34D399"))
            tvMetaIgBadge.setBackgroundResource(R.drawable.bg_badge_green)
            btnOpenMetaIg.text = "OPEN META & IG"
            btnOpenMetaIg.setTextColor(Color.parseColor("#041E15"))
            btnOpenMetaIg.setBackgroundResource(R.drawable.bg_btn_selected_emerald)
        } else {
            metaIgCard.alpha = 0.90f
            tvMetaIgBadge.text = "🔒 LOCKED"
            tvMetaIgBadge.setTextColor(Color.parseColor("#FDA4AF"))
            tvMetaIgBadge.setBackgroundResource(R.drawable.bg_badge_rose)
            btnOpenMetaIg.text = "🔒 APPROVAL REQUIRED"
            btnOpenMetaIg.setTextColor(Color.parseColor("#FDA4AF"))
            btnOpenMetaIg.setBackgroundResource(R.drawable.bg_btn_rose_soft)
        }

        val horizonApproved = if (isMetaIgOnlyEdition) false else AdminControlManager.hasHorizonSuiteEmailApproval()
        val horizonRec = if (isMetaIgOnlyEdition) null else AdminControlManager.currentHorizonApproval
        val userEmail = if (isMetaIgOnlyEdition) "" else AdminControlManager.normalizeEmailKey(Firebase.auth.currentUser?.email)
        if (!horizonAllowed) {
            horizonCard.alpha = 0.65f
            tvHorizonBadge.text = AppLanguageManager.trMeta("OFF", "বন্ধ")
            tvHorizonBadge.setTextColor(Color.parseColor("#FDA4AF"))
            tvHorizonBadge.setBackgroundResource(R.drawable.bg_badge_rose)
            btnOpenHorizon.text = AppLanguageManager.trMeta(
                "META AI ULTRA PRO MAX OFF",
                "মেটা এআই আল্ট্রা প্রো ম্যাক্স বন্ধ"
            )
            btnOpenHorizon.setTextColor(Color.parseColor("#CBD5E1"))
            btnOpenHorizon.setBackgroundResource(R.drawable.bg_btn_unselected)
        } else if (horizonApproved && horizonRec != null) {
            horizonCard.alpha = 1f
            tvHorizonBadge.text = horizonRec.remainingTimeLabel()
            tvHorizonBadge.setTextColor(Color.parseColor("#34D399"))
            tvHorizonBadge.setBackgroundResource(R.drawable.bg_badge_green)
            btnOpenHorizon.text = AppLanguageManager.trMeta(
                "OPEN META AI ULTRA PRO MAX",
                "মেটা এআই আল্ট্রা প্রো ম্যাক্স খুলুন"
            )
            btnOpenHorizon.setTextColor(Color.parseColor("#FFFFFF"))
            btnOpenHorizon.setBackgroundResource(R.drawable.bg_btn_solid_indigo)
        } else {
            horizonCard.alpha = 0.92f
            val hasMatchedRec = horizonRec != null && horizonRec.email == userEmail
            val badgeText = when {
                !hasMatchedRec -> AppLanguageManager.trMeta("🔒 LOCKED", "🔒 লক করা")
                !horizonRec!!.active -> AppLanguageManager.trMeta("⏸️ PAUSED", "⏸️ পজড")
                !horizonRec.isLifetime && horizonRec.expiresAtMs <= AdminControlManager.currentTrustedTimeMs() ->
                    AppLanguageManager.trMeta("⌛ EXPIRED", "⌛ মেয়াদ শেষ")
                horizonRec.accountLimit > 0 && horizonRec.accountsUsed >= horizonRec.accountLimit ->
                    AppLanguageManager.trMeta("🔒 LIMIT FULL", "🔒 লিমিট শেষ")
                horizonRec.dailyLimit > 0 && horizonRec.effectiveDailyUsed() >= horizonRec.dailyLimit ->
                    AppLanguageManager.trMeta("🌙 DAILY FULL", "🌙 ডেইলি লিমিট শেষ")
                else -> AppLanguageManager.trMeta("🔒 LOCKED", "🔒 লক করা")
            }
            val btnText = when {
                !hasMatchedRec -> AppLanguageManager.trMeta("🔒 APPROVAL REQUIRED", "🔒 অ্যাপ্রুভাল প্রয়োজন")
                !horizonRec!!.active -> AppLanguageManager.trMeta("⏸️ PAUSED BY ADMIN", "⏸️ অ্যাডমিন পজ করেছেন")
                !horizonRec.isLifetime && horizonRec.expiresAtMs <= AdminControlManager.currentTrustedTimeMs() ->
                    AppLanguageManager.trMeta("⌛ EXPIRED • RENEW REQUIRED", "⌛ মেয়াদ শেষ • রিনিউ প্রয়োজন")
                horizonRec.accountLimit > 0 && horizonRec.accountsUsed >= horizonRec.accountLimit ->
                    AppLanguageManager.trMeta("🔒 ACCOUNT LIMIT REACHED", "🔒 একাউন্ট লিমিট শেষ")
                horizonRec.dailyLimit > 0 && horizonRec.effectiveDailyUsed() >= horizonRec.dailyLimit ->
                    AppLanguageManager.trMeta("🌙 DAILY LIMIT FULL (12 AM UNLOCK)", "🌙 ডেইলি লিমিট শেষ (রাত ১২টায় খুলবে)")
                else -> AppLanguageManager.trMeta("🔒 APPROVAL REQUIRED", "🔒 অ্যাপ্রুভাল প্রয়োজন")
            }
            tvHorizonBadge.text = badgeText
            tvHorizonBadge.setTextColor(Color.parseColor("#FDA4AF"))
            tvHorizonBadge.setBackgroundResource(R.drawable.bg_badge_rose)
            btnOpenHorizon.text = btnText
            btnOpenHorizon.setTextColor(Color.parseColor("#FDA4AF"))
            btnOpenHorizon.setBackgroundResource(R.drawable.bg_btn_rose_soft)
        }
    }

    private fun openWorkFacebook() {
        if (isMetaOnlyEdition || isMetaIgOnlyEdition) return
        if (!isFbOnlyEdition) {
            val user = Firebase.auth.currentUser
            if (user == null || !user.isEmailVerified) return
            if (!AdminControlManager.isCurrentDeviceAuthorized()) return
        }
        val state = AdminControlManager.currentState
        if (!state.isWorkAllowed(AdminControlManager.WORK_FACEBOOK)) {
            Toast.makeText(
                this,
                state.workOffMessage.ifBlank { "Work Facebook বর্তমানে বন্ধ আছে।" },
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        startActivity(
            Intent(this, FacebookHubActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        )
    }

    private fun openMetaIgHub() {
        if (isFbOnlyEdition || isMetaOnlyEdition) return
        if (!isMetaIgOnlyEdition) {
            val user = Firebase.auth.currentUser
            if (user == null || !user.isEmailVerified) return
            if (!AdminControlManager.isCurrentDeviceAuthorized()) return
        }
        val state = AdminControlManager.currentState
        if (!state.isWorkAllowed(AdminControlManager.WORK_META_IG_ANY)) {
            Toast.makeText(
                this,
                state.workOffMessage.ifBlank { "META & IG বর্তমানে বন্ধ আছে।" },
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        if (!isMetaIgOnlyEdition && !AdminControlManager.hasMetaIgEmailApproval()) {
            AdminControlManager.refreshNow()
            showMetaIgApprovalRequiredDialog(Firebase.auth.currentUser?.email)
            return
        }
        startActivity(
            Intent(this, MetaIgHubActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        )
    }

    private fun openHorizonSuite() {
        if (isFbOnlyEdition || isMetaIgOnlyEdition) return
        val user = Firebase.auth.currentUser
        if (user == null || !user.isEmailVerified) return
        if (!AdminControlManager.isCurrentDeviceAuthorized()) return
        val state = AdminControlManager.currentState
        if (!state.isWorkAllowed(AdminControlManager.WORK_HORIZON_META_10)) {
            val rawWorkOff = state.workOffMessage.trim()
            val defaultBn = "এই কাজটি বর্তমানে অ্যাডমিন বন্ধ রেখেছেন।"
            val msg = if (rawWorkOff.isBlank() || rawWorkOff == defaultBn) {
                AppLanguageManager.trSys(
                    "META AI ULTRA PRO MAX is currently turned off.",
                    "3. META AI ULTRA PRO MAX বর্তমানে বন্ধ আছে।"
                )
            } else {
                rawWorkOff
            }
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            return
        }
        if (!AdminControlManager.hasHorizonSuiteEmailApproval()) {
            AdminControlManager.refreshNow()
            showHorizonApprovalRequiredDialog(user.email)
            return
        }
        startActivity(
            Intent(this, HorizonMeta10Activity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        )
    }

    private fun showMetaIgApprovalRequiredDialog(rawEmail: String?) {
        val email = AdminControlManager.normalizeEmailKey(rawEmail).ifBlank { "No Email" }
        android.app.AlertDialog.Builder(this)
            .setTitle("🔒 META & IG Approval Required")
            .setMessage(
                "2. META & IG শুধুমাত্র Admin Approved Email দিয়েই চালানো যাবে।\n\n" +
                    "আপনার Email:\n$email\n\n" +
                    "এই Email-টি Admin-কে দিয়ে Approve করিয়ে নিন। Approve হলে কোনো Limit বা Expire ছাড়াই Lifetime চালাতে পারবেন (শুধুমাত্র ১টি মোবাইলে)।"
            )
            .setPositiveButton("📋 Copy Email") { _, _ ->
                try {
                    val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("Approval Email", email))
                    Toast.makeText(this, "✅ Email কপি হয়েছে: $email", Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                }
            }
            .setNeutralButton("↻ Refresh") { _, _ ->
                AdminControlManager.refreshNow()
                Toast.makeText(this, "Approval স্ট্যাটাস চেক করা হচ্ছে...", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showHorizonApprovalRequiredDialog(rawEmail: String?) {
        val email = AdminControlManager.normalizeEmailKey(rawEmail).ifBlank {
            AppLanguageManager.trMeta("No Email", "ইমেইল নেই")
        }
        val rec = AdminControlManager.currentHorizonApproval
        val msg = if (rec != null && rec.email == email) {
            val reason = rec.horizonLockReasonBangla().ifBlank {
                AppLanguageManager.trSys(
                    "Admin Email Approval is required to use META AI ULTRA PRO MAX.",
                    "3. META AI ULTRA PRO MAX ব্যবহার করতে Admin Email Approval লাগবে।"
                )
            }
            val statusLbl = AppLanguageManager.trMeta("Status", "স্ট্যাটাস")
            "$reason\n\n📧 Email: $email\n📊 $statusLbl: ${rec.horizonSummaryLine()}"
        } else {
            AppLanguageManager.trSys(
                "META AI ULTRA PRO MAX can only be used with an Admin Approved Email.\n\n" +
                    "Your Email:\n$email\n\n" +
                    "Ask Admin to approve this Email from the META AI ULTRA PRO MAX panel (single device only).",
                "3. META AI ULTRA PRO MAX শুধুমাত্র Admin Approved Email দিয়েই চালানো যাবে।\n\n" +
                    "আপনার Email:\n$email\n\n" +
                    "এই Email-টি Admin-কে দিয়ে META AI ULTRA PRO MAX সেকশন থেকে Approve করিয়ে নিন (শুধুমাত্র ১টি মোবাইলে চলবে)।"
            )
        }
        android.app.AlertDialog.Builder(this)
            .setTitle(AppLanguageManager.trMeta("🔒 META AI ULTRA PRO MAX", "🔒 মেটা এআই আল্ট্রা প্রো ম্যাক্স"))
            .setMessage(msg)
            .setPositiveButton(AppLanguageManager.trMeta("📋 Copy Email", "📋 Email কপি করুন")) { _, _ ->
                try {
                    val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("Horizon Approval Email", email))
                    Toast.makeText(
                        this,
                        AppLanguageManager.trSys("✅ Email copied: $email", "✅ Email কপি হয়েছে: $email"),
                        Toast.LENGTH_SHORT
                    ).show()
                } catch (_: Exception) {
                }
            }
            .setNeutralButton(AppLanguageManager.trMeta("↻ Refresh", "↻ রিফ্রেশ")) { _, _ ->
                AdminControlManager.refreshNow()
                Toast.makeText(
                    this,
                    AppLanguageManager.trSys("Checking Approval status...", "Approval স্ট্যাটাস চেক করা হচ্ছে..."),
                    Toast.LENGTH_SHORT
                ).show()
            }
            .setNegativeButton(AppLanguageManager.trMeta("Close", "বন্ধ করুন"), null)
            .show()
    }
}
