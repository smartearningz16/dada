package com.my.apk

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

class FacebookHubActivity : AppCompatActivity() {

    private var adminGuard: AdminControlManager.GuardHandle? = null

    private lateinit var tvAllWorksBanner: TextView
    private lateinit var oldFbCard: LinearLayout
    private lateinit var tvOldFbBadge: TextView
    private lateinit var btnOpenOldFb: Button

    private lateinit var newFbCard: LinearLayout
    private lateinit var tvNewFbBadge: TextView
    private lateinit var btnOpenNewFb: Button

    private val adminStateListener: (AdminControlManager.ControlState) -> Unit = { state ->
        applyWorkStates(state)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        AdminControlManager.init(this)

        if (BuildConfig.APP_EDITION != "FB") {
            val user = Firebase.auth.currentUser
            if (user == null || !user.isEmailVerified) {
                startActivity(
                    Intent(this, WorkSelectorActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
                finish()
                return
            }
        }

        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0D0E"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0E1315"))
            elevation = 0f
            outlineProvider = null
            setPadding((14 * d).toInt(), 0, (14 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (62 * d).toInt()
            )
        }

        val btnBack = Button(this).apply {
            text = "←"
            contentDescription = "Back to home workspace"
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

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(this).apply {
            text = "WORK FACEBOOK"
            textSize = 16f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
        })
        titleCol.addView(TextView(this).apply {
            text = "OLD FACEBOOK & NEW FACEBOOK বাছাই করুন"
            textSize = 11f
            setTextColor(Color.parseColor("#22D3EE"))
            setTypeface(sansFont, Typeface.BOLD)
        })
        header.addView(titleCol)

        val btnSwitchHome = Button(this).apply {
            text = "⇄ Work"
            contentDescription = "Switch back to main workspace"
            textSize = 11f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_blue)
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
            setOnClickListener {
                startActivity(
                    Intent(this@FacebookHubActivity, WorkSelectorActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                )
                finish()
            }
        }
        header.addView(btnSwitchHome)
        outer.addView(header)

        // Accent strip
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (3 * d).toInt()
            )
        }
        listOf("#06B6D4", "#10B981", "#8B5CF6", "#F59E0B").forEach { hex ->
            strip.addView(View(this).apply {
                setBackgroundColor(Color.parseColor(hex))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            })
        }
        outer.addView(strip)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((18 * d).toInt(), (24 * d).toInt(), (18 * d).toInt(), (24 * d).toInt())
        }

        tvAllWorksBanner = TextView(this).apply {
            text = "সব কাজ বর্তমানে অ্যাডমিন বন্ধ রেখেছেন।"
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
            ).apply { bottomMargin = (16 * d).toInt() }
        }
        content.addView(tvAllWorksBanner)

        content.addView(TextView(this).apply {
            text = "FREE ACCESS • NO APPROVAL REQUIRED"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#34D399"))
            setBackgroundResource(R.drawable.bg_badge_green)
            setTypeface(monoFont, Typeface.BOLD)
            setPadding((12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (16 * d).toInt() }
        })

        content.addView(TextView(this).apply {
            text = "SELECT FACEBOOK WORK"
            textSize = 12f
            letterSpacing = 0.08f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(monoFont, Typeface.BOLD)
            setPadding(0, 0, 0, (14 * d).toInt())
        })

        // Card 1: OLD FACEBOOK (Existing MainActivity untouched)
        oldFbCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_blue)
            setPadding((18 * d).toInt(), (18 * d).toInt(), (18 * d).toInt(), (18 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (18 * d).toInt() }
        }
        val oldTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        oldTop.addView(TextView(this).apply {
            text = "1. OLD FACEBOOK"
            textSize = 18f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        tvOldFbBadge = TextView(this).apply {
            text = "FB SUITE"
            textSize = 10f
            setTextColor(Color.parseColor("#67E8F9"))
            setBackgroundResource(R.drawable.bg_btn_blue_soft)
            setTypeface(monoFont, Typeface.BOLD)
            setPadding((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
        }
        oldTop.addView(tvOldFbBadge)
        oldFbCard.addView(oldTop)

        oldFbCard.addView(TextView(this).apply {
            text = "V1 Limited • V2 Stander • V3 Graphql • Live Range • OTP Watcher & Console"
            textSize = 12f
            setTextColor(Color.parseColor("#CBD5E1"))
            typeface = sansFont
            setPadding(0, (8 * d).toInt(), 0, (14 * d).toInt())
        })

        btnOpenOldFb = Button(this).apply {
            text = "OPEN OLD FACEBOOK"
            contentDescription = "Open Old Facebook Suite"
            textSize = 13f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_blue)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (50 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (50 * d).toInt()
            )
            setOnClickListener { openOldFacebook() }
        }
        oldFbCard.addView(btnOpenOldFb)
        oldFbCard.setOnClickListener { openOldFacebook() }
        content.addView(oldFbCard)

        // Card 2: NEW FACEBOOK
        newFbCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_emerald)
            setPadding((18 * d).toInt(), (18 * d).toInt(), (18 * d).toInt(), (18 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (18 * d).toInt() }
        }
        val newTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        newTop.addView(TextView(this).apply {
            text = "2. NEW FACEBOOK"
            textSize = 18f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        tvNewFbBadge = TextView(this).apply {
            text = "NEW • FREE"
            textSize = 10f
            setTextColor(Color.parseColor("#34D399"))
            setBackgroundResource(R.drawable.bg_badge_green)
            setTypeface(monoFont, Typeface.BOLD)
            setPadding((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
        }
        newTop.addView(tvNewFbBadge)
        newFbCard.addView(newTop)

        newFbCard.addView(TextView(this).apply {
            text = "Mandatory Proxy • No-Country-Code Request • Dual Overlay (CREATE & GET NUM) • Num&OTP"
            textSize = 12f
            setTextColor(Color.parseColor("#CBD5E1"))
            typeface = sansFont
            setPadding(0, (8 * d).toInt(), 0, (14 * d).toInt())
        })

        btnOpenNewFb = Button(this).apply {
            text = "OPEN NEW FACEBOOK"
            contentDescription = "Open New Facebook Suite"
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
            )
            setOnClickListener { openNewFacebook() }
        }
        newFbCard.addView(btnOpenNewFb)
        newFbCard.setOnClickListener { openNewFacebook() }
        content.addView(newFbCard)

        content.addView(TextView(this).apply {
            text = "যেকোনো সময় Back বাটন বা '⇄ Work' দিয়ে মূল স্ক্রিনে ফিরে যেতে পারবেন।"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#94A3B8"))
            typeface = sansFont
            setBackgroundResource(R.drawable.bg_card)
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
        })

        scroll.addView(content)
        outer.addView(scroll)
        setContentView(outer)

        adminGuard = AdminControlManager.attachActivityGuard(
            activity = this,
            workKey = AdminControlManager.WORK_FACEBOOK,
            allowSwitchWork = true
        )
        AdminControlManager.addListener(adminStateListener)
    }

    override fun onResume() {
        super.onResume()
        if (Firebase.auth.currentUser != null) {
            AdminControlManager.refreshNow()
        }
    }

    override fun onDestroy() {
        AdminControlManager.removeListener(adminStateListener)
        adminGuard?.detach()
        adminGuard = null
        super.onDestroy()
    }

    private fun applyWorkStates(state: AdminControlManager.ControlState) {
        val oldAllowed = state.isWorkAllowed(AdminControlManager.WORK_FB_OLD)
        val newAllowed = state.isWorkAllowed(AdminControlManager.WORK_FB_NEW)
        if (!state.allWorksEnabled) {
            tvAllWorksBanner.text = state.workOffMessage.ifBlank {
                "সব কাজ বর্তমানে অ্যাডমিন বন্ধ রেখেছেন।"
            }
            tvAllWorksBanner.visibility = View.VISIBLE
        } else {
            tvAllWorksBanner.visibility = View.GONE
        }

        if (oldAllowed) {
            oldFbCard.alpha = 1f
            tvOldFbBadge.text = "FB SUITE"
            tvOldFbBadge.setTextColor(Color.parseColor("#67E8F9"))
            tvOldFbBadge.setBackgroundResource(R.drawable.bg_btn_blue_soft)
            btnOpenOldFb.text = "OPEN OLD FACEBOOK"
            btnOpenOldFb.setTextColor(Color.parseColor("#FFFFFF"))
            btnOpenOldFb.setBackgroundResource(R.drawable.bg_btn_solid_blue)
        } else {
            oldFbCard.alpha = 0.65f
            tvOldFbBadge.text = "OFF"
            tvOldFbBadge.setTextColor(Color.parseColor("#FDA4AF"))
            tvOldFbBadge.setBackgroundResource(R.drawable.bg_badge_rose)
            btnOpenOldFb.text = "OLD FACEBOOK OFF"
            btnOpenOldFb.setTextColor(Color.parseColor("#CBD5E1"))
            btnOpenOldFb.setBackgroundResource(R.drawable.bg_btn_unselected)
        }

        if (newAllowed) {
            newFbCard.alpha = 1f
            tvNewFbBadge.text = "NEW • FREE"
            tvNewFbBadge.setTextColor(Color.parseColor("#34D399"))
            tvNewFbBadge.setBackgroundResource(R.drawable.bg_badge_green)
            btnOpenNewFb.text = "OPEN NEW FACEBOOK"
            btnOpenNewFb.setTextColor(Color.parseColor("#041E15"))
            btnOpenNewFb.setBackgroundResource(R.drawable.bg_btn_selected_emerald)
        } else {
            newFbCard.alpha = 0.65f
            tvNewFbBadge.text = "OFF"
            tvNewFbBadge.setTextColor(Color.parseColor("#FDA4AF"))
            tvNewFbBadge.setBackgroundResource(R.drawable.bg_badge_rose)
            btnOpenNewFb.text = "NEW FACEBOOK OFF"
            btnOpenNewFb.setTextColor(Color.parseColor("#CBD5E1"))
            btnOpenNewFb.setBackgroundResource(R.drawable.bg_btn_unselected)
        }
    }

    private fun openOldFacebook() {
        if (BuildConfig.APP_EDITION != "FB") {
            val user = Firebase.auth.currentUser
            if (user == null || !user.isEmailVerified) return
        }
        val state = AdminControlManager.currentState
        if (!state.isWorkAllowed(AdminControlManager.WORK_FB_OLD)) {
            Toast.makeText(
                this,
                state.workOffMessage.ifBlank { "Old Facebook বর্তমানে বন্ধ আছে।" },
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        )
    }

    private fun openNewFacebook() {
        if (BuildConfig.APP_EDITION != "FB") {
            val user = Firebase.auth.currentUser
            if (user == null || !user.isEmailVerified) return
        }
        val state = AdminControlManager.currentState
        if (!state.isWorkAllowed(AdminControlManager.WORK_FB_NEW)) {
            Toast.makeText(
                this,
                state.workOffMessage.ifBlank { "New Facebook বর্তমানে বন্ধ আছে।" },
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        startActivity(
            Intent(this, NewFacebookActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        )
    }
}
