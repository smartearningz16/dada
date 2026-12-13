package com.my.apk

import android.app.Activity
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.text.InputType
import android.text.Selection
import android.text.method.PasswordTransformationMethod
import android.text.method.TransformationMethod
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.webkit.WebView
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.ArrayDeque

/**
 * Zero-lag, zero-glow, zero-shadow Carbon Graphite color grading & GPU micro-motion engine.
 * Also enforces unrestricted screen sharing / screen recording across all windows & password views.
 */
object UiMotionHelper {

    private const val CONTENT_SENSITIVITY_NO = 2

    private val CARBON_CANVAS = Color.parseColor("#050709")
    private val CARBON_BAR = Color.parseColor("#070B0E")
    private val CARBON_INPUT = Color.parseColor("#080C10")
    private val CARBON_SURFACE = Color.parseColor("#0A0E12")

    private val LEGACY_CANVAS_COLORS = setOf(
        Color.parseColor("#070B14"),
        Color.parseColor("#060A12"),
        Color.parseColor("#080D18"),
        Color.parseColor("#090A0F"),
        Color.parseColor("#0A0E1A"),
        Color.parseColor("#0E1528"),
        Color.parseColor("#041114"),
        Color.parseColor("#0A0D0E")
    )
    private val LEGACY_BAR_COLORS = setOf(
        Color.parseColor("#0C1322"),
        Color.parseColor("#141E36"),
        Color.parseColor("#0B1120"),
        Color.parseColor("#0F172A"),
        Color.parseColor("#0D0F16"),
        Color.parseColor("#111A2E"),
        Color.parseColor("#131D33"),
        Color.parseColor("#101624"),
        Color.parseColor("#0B1324"),
        Color.parseColor("#071D22"),
        Color.parseColor("#0E1315"),
        Color.parseColor("#0D1113")
    )
    private val LEGACY_INPUT_COLORS = setOf(
        Color.parseColor("#0A101E"),
        Color.parseColor("#0B1222"),
        Color.parseColor("#0C0E15"),
        Color.parseColor("#11131B"),
        Color.parseColor("#0D1214")
    )

    private val DECEL = DecelerateInterpolator(1.6f)

    private val setContentSensitivityMethod: Method? by lazy {
        if (Build.VERSION.SDK_INT >= 35) {
            try {
                View::class.java.getMethod("setContentSensitivity", Int::class.javaPrimitiveType)
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }
    }

    private val getContentSensitivityMethod: Method? by lazy {
        if (Build.VERSION.SDK_INT >= 35) {
            try {
                View::class.java.getMethod("getContentSensitivity")
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }
    }

    /**
     * Visually masks text with bullet dots ('•') without extending PasswordTransformationMethod,
     * preventing Android 15 Sensitive Content Protection and OEM screen-share blackouts.
     */
    object DotMaskTransformationMethod : TransformationMethod {
        override fun getTransformation(source: CharSequence, view: View): CharSequence {
            return DotCharSequence(source)
        }

        override fun onFocusChanged(
            view: View?,
            sourceText: CharSequence?,
            focused: Boolean,
            direction: Int,
            previouslyFocusedRect: Rect?
        ) {
        }

        private class DotCharSequence(private val source: CharSequence) : CharSequence {
            override val length: Int get() = source.length
            override fun get(index: Int): Char = '\u2022'
            override fun subSequence(startIndex: Int, endIndex: Int): CharSequence {
                val count = (endIndex - startIndex).coerceAtLeast(0)
                if (count == 0) return ""
                return buildString(count) {
                    repeat(count) { append('\u2022') }
                }
            }
        }
    }

    fun applyToActivity(activity: Activity) {
        applySystemBars(activity)
        allowScreenCaptureForWindow(activity.window)
        val decor = activity.window?.decorView ?: return
        decor.post {
            if (activity.isFinishing || activity.isDestroyed) return@post
            allowScreenCaptureForWindow(activity.window)
            val contentRoot = activity.findViewById<ViewGroup>(android.R.id.content) ?: return@post
            if (contentRoot.getTag(R.id.tag_ui_motion_applied) == true) return@post
            contentRoot.setTag(R.id.tag_ui_motion_applied, true)
            applyColorGradingAndFlatStyle(contentRoot)
            animateVisibleCardsStaggered(contentRoot, activity.resources.displayMetrics.density)
        }
    }

    fun applySystemBars(activity: Activity) {
        val window = activity.window ?: return
        try {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            @Suppress("DEPRECATION")
            window.statusBarColor = CARBON_BAR
            @Suppress("DEPRECATION")
            window.navigationBarColor = CARBON_BAR
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.insetsController?.setSystemBarsAppearance(
                    0,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                )
            }
        } catch (_: Throwable) {
        }
    }

    fun allowScreenCaptureForWindow(window: Window?) {
        if (window == null) return
        try {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } catch (_: Throwable) {
        }
        val decor = try {
            window.decorView
        } catch (_: Throwable) {
            null
        } ?: return

        val trackedWebViews = mutableListOf<WeakReference<WebView>>()
        allowScreenCaptureForTree(decor, trackedWebViews)

        if (decor.getTag(R.id.tag_screen_share_hooked) != true) {
            decor.setTag(R.id.tag_screen_share_hooked, true)
            try {
                decor.viewTreeObserver.addOnGlobalFocusChangeListener { _, newFocus ->
                    if (newFocus != null) {
                        allowScreenCaptureForView(newFocus)
                    }
                }
            } catch (_: Throwable) {
            }
            if (Build.VERSION.SDK_INT >= 35) {
                try {
                    decor.viewTreeObserver.addOnPreDrawListener(ViewTreeObserver.OnPreDrawListener {
                        ensureContentSensitivityNo(decor)
                        val it = trackedWebViews.iterator()
                        while (it.hasNext()) {
                            val wv = it.next().get()
                            if (wv == null) {
                                it.remove()
                            } else if (wv.isAttachedToWindow) {
                                ensureContentSensitivityNo(wv)
                            }
                        }
                        true
                    })
                } catch (_: Throwable) {
                }
            }
        }
    }

    fun allowScreenCaptureForView(view: View?) {
        if (view == null) return
        ensureContentSensitivityNo(view)
        if (view is EditText) {
            sanitizePasswordEditText(view)
        } else if (view is WebView) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && view.importantForAutofill != View.IMPORTANT_FOR_AUTOFILL_NO) {
                view.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            }
            if (Build.VERSION.SDK_INT >= 35 && view.getTag(R.id.tag_screen_share_hooked) != true) {
                view.setTag(R.id.tag_screen_share_hooked, true)
                view.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                    ensureContentSensitivityNo(v)
                }
            }
        }
    }

    private fun allowScreenCaptureForTree(
        root: View,
        trackedWebViews: MutableList<WeakReference<WebView>>? = null
    ) {
        val stack = ArrayDeque<View>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val view = stack.removeLast()
            allowScreenCaptureForView(view)
            if (view is WebView && trackedWebViews != null) {
                if (trackedWebViews.none { it.get() === view }) {
                    trackedWebViews.add(WeakReference(view))
                }
            }
            if (view is ViewGroup) {
                if (view.getTag(R.id.tag_screen_share_hooked) != true) {
                    view.setTag(R.id.tag_screen_share_hooked, true)
                    view.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
                        override fun onChildViewAdded(parent: View?, child: View?) {
                            if (child != null) {
                                allowScreenCaptureForTree(child, trackedWebViews)
                            }
                        }

                        override fun onChildViewRemoved(parent: View?, child: View?) {}
                    })
                }
                for (i in 0 until view.childCount) {
                    stack.addLast(view.getChildAt(i))
                }
            }
        }
    }

    private fun ensureContentSensitivityNo(view: View) {
        if (Build.VERSION.SDK_INT < 35) return
        try {
            val current = getContentSensitivityMethod?.invoke(view) as? Int
            if (current != CONTENT_SENSITIVITY_NO) {
                setContentSensitivityMethod?.invoke(view, CONTENT_SENSITIVITY_NO)
            }
        } catch (_: Throwable) {
        }
    }

    private fun sanitizePasswordEditText(et: EditText) {
        try {
            val curType = et.inputType
            val textClass = curType and InputType.TYPE_MASK_CLASS
            val variation = curType and InputType.TYPE_MASK_VARIATION
            val isMaskedPass = (textClass == InputType.TYPE_CLASS_TEXT && (
                variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                )) || (textClass == InputType.TYPE_CLASS_NUMBER &&
                variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
            val isVisiblePass = textClass == InputType.TYPE_CLASS_TEXT &&
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            val hasSysPassTransform = et.transformationMethod is PasswordTransformationMethod

            if (isMaskedPass || isVisiblePass || hasSysPassTransform) {
                val selStart = et.selectionStart
                val selEnd = et.selectionEnd
                if (isMaskedPass || isVisiblePass) {
                    val baseClass = if (textClass == InputType.TYPE_CLASS_NUMBER) {
                        InputType.TYPE_CLASS_NUMBER
                    } else {
                        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    }
                    val flags = curType and InputType.TYPE_MASK_FLAGS
                    et.inputType = baseClass or flags
                }
                if (isMaskedPass || hasSysPassTransform) {
                    et.transformationMethod = DotMaskTransformationMethod
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                    et.importantForAutofill != View.IMPORTANT_FOR_AUTOFILL_NO
                ) {
                    et.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                }
                val len = et.text?.length ?: 0
                if (selStart >= 0 && selEnd >= selStart && selEnd <= len) {
                    Selection.setSelection(et.text, selStart, selEnd)
                }
            }
        } catch (_: Throwable) {
        }
    }

    fun animateReveal(view: View, slideDp: Float = 10f, durationMs: Long = 180L) {
        val d = view.resources.displayMetrics.density
        view.animate().cancel()
        view.alpha = 0f
        view.translationY = slideDp * d
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(durationMs)
            .setInterpolator(DECEL)
            .start()
    }

    private fun applyColorGradingAndFlatStyle(root: ViewGroup) {
        val stack = ArrayDeque<View>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val view = stack.removeLast()

            // 1) Color-grade legacy navy solid backgrounds to Carbon Graphite
            val bg = view.background
            if (bg is ColorDrawable) {
                when (bg.color) {
                    in LEGACY_CANVAS_COLORS -> view.setBackgroundColor(CARBON_CANVAS)
                    in LEGACY_BAR_COLORS -> view.setBackgroundColor(CARBON_BAR)
                    in LEGACY_INPUT_COLORS -> view.setBackgroundColor(CARBON_INPUT)
                }
            }

            // 2) Strictly zero shadow & zero glow for zero-lag rendering
            if (view.elevation != 0f) {
                view.elevation = 0f
            }
            if (view is Button) {
                view.stateListAnimator = null
                view.outlineProvider = null
                attachTactilePress(view)
            }

            if (view is ViewGroup) {
                val count = view.childCount
                for (i in 0 until count) {
                    stack.addLast(view.getChildAt(i))
                }
            }
        }
    }

    private fun attachTactilePress(view: View) {
        if (view.getTag(R.id.tag_ui_motion_applied) == true) return
        view.setTag(R.id.tag_ui_motion_applied, true)
        view.setOnTouchListener { v, event ->
            if (!v.isEnabled) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate()
                        .scaleX(0.975f)
                        .scaleY(0.975f)
                        .setDuration(70L)
                        .setInterpolator(DECEL)
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(110L)
                        .setInterpolator(DECEL)
                        .start()
                }
            }
            false
        }
    }

    private fun animateVisibleCardsStaggered(root: ViewGroup, density: Float) {
        val targets = mutableListOf<View>()
        val stack = ArrayDeque<View>()
        stack.addLast(root)
        while (stack.isNotEmpty() && targets.size < 8) {
            val v = stack.removeFirst()
            if (v is ScrollView && v.childCount > 0) {
                val inner = v.getChildAt(0) as? ViewGroup
                if (inner != null) {
                    for (i in 0 until inner.childCount) {
                        val child = inner.getChildAt(i)
                        if (child.visibility == View.VISIBLE) {
                            if (child is LinearLayout && child.background == null && child.childCount in 2..12) {
                                for (j in 0 until child.childCount) {
                                    val sub = child.getChildAt(j)
                                    if (sub.visibility == View.VISIBLE && targets.size < 8) {
                                        targets.add(sub)
                                    }
                                }
                            } else if (targets.size < 8) {
                                targets.add(child)
                            }
                        }
                    }
                    break
                }
            }
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) {
                    stack.addLast(v.getChildAt(i))
                }
            }
        }

        val offsetPx = 12f * density
        targets.forEachIndexed { idx, card ->
            card.alpha = 0f
            card.translationY = offsetPx
            card.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(idx * 26L)
                .setDuration(190L)
                .setInterpolator(DECEL)
                .start()
        }
    }
}
