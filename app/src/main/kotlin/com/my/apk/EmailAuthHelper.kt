package com.my.apk

import android.util.Log
import android.util.Patterns
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.Locale

object EmailAuthHelper {

    private const val TAG = "EmailAuth"
    private const val GMAIL_SUFFIX = "@gmail.com"

    fun isAllowedGmailAddress(rawEmail: String): Boolean {
        val email = rawEmail.trim()
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) return false
        val lower = email.lowercase(Locale.US)
        if (!lower.endsWith(GMAIL_SUFFIX)) return false
        val localPart = lower.removeSuffix(GMAIL_SUFFIX)
        return localPart.isNotEmpty() && !localPart.contains('@')
    }

    fun signInWithEmail(
        rawEmail: String,
        password: String,
        scope: CoroutineScope,
        onAuthSuccess: () -> Unit,
        onAuthError: (String) -> Unit
    ) {
        val email = rawEmail.trim()
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            onAuthError(AppLanguageManager.trSys("Please enter a valid email address.", "সঠিক Email ঠিকানা লিখুন।"))
            return
        }
        if (password.isEmpty()) {
            onAuthError(AppLanguageManager.trSys("Please enter your password.", "Password লিখুন।"))
            return
        }

        // Note: NEVER send verification OTP/link during Login — only on Sign Up.
        scope.launch {
            try {
                val result = Firebase.auth.signInWithEmailAndPassword(email, password).await()
                try {
                    result.user?.reload()?.await()
                    result.user?.getIdToken(true)?.await()
                } catch (e: Exception) {
                    Log.w(TAG, "Token refresh on sign-in skipped: ${e.message}")
                }
                onAuthSuccess()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Email sign-in failed", e)
                onAuthError(mapAuthError(e))
            }
        }
    }

    fun signUpWithEmail(
        rawName: String,
        rawEmail: String,
        password: String,
        scope: CoroutineScope,
        onAuthSuccess: (verificationSent: Boolean) -> Unit,
        onAuthError: (String) -> Unit
    ) {
        val name = rawName.trim()
        val email = rawEmail.trim()
        if (name.isEmpty()) {
            onAuthError(AppLanguageManager.trSys("Please enter your full name.", "আপনার নাম লিখুন।"))
            return
        }
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            onAuthError(AppLanguageManager.trSys("Please enter a valid email address.", "সঠিক Email ঠিকানা লিখুন।"))
            return
        }
        if (!isAllowedGmailAddress(email)) {
            onAuthError(
                AppLanguageManager.trSys(
                    "Only @gmail.com addresses can sign up. Temp Mail is not allowed.",
                    "শুধুমাত্র @gmail.com ডোমেইন দিয়ে Sign Up করা যাবে! Temp Mail অনুমোদিত নয়।"
                )
            )
            return
        }
        if (password.length < 6) {
            onAuthError(
                AppLanguageManager.trSys(
                    "Password must be at least 6 characters.",
                    "Password কমপক্ষে ৬ অক্ষরের হতে হবে।"
                )
            )
            return
        }

        scope.launch {
            try {
                val result = Firebase.auth.createUserWithEmailAndPassword(email, password).await()
                val user = result.user
                if (user != null) {
                    try {
                        val profile = UserProfileChangeRequest.Builder()
                            .setDisplayName(name.take(100))
                            .build()
                        user.updateProfile(profile).await()
                    } catch (e: Exception) {
                        Log.w(TAG, "Profile name update skipped: ${e.message}")
                    }
                    // Send verification link ONLY during Sign Up
                    val sent = try {
                        user.sendEmailVerification().await()
                        true
                    } catch (e: Exception) {
                        Log.w(TAG, "Verification email skipped: ${e.message}")
                        false
                    }
                    onAuthSuccess(sent)
                } else {
                    onAuthSuccess(false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Email sign-up failed", e)
                onAuthError(mapAuthError(e))
            }
        }
    }

    fun sendPasswordReset(
        rawEmail: String,
        scope: CoroutineScope,
        onSent: () -> Unit,
        onError: (String) -> Unit
    ) {
        val email = rawEmail.trim()
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            onError(
                AppLanguageManager.trSys(
                    "Enter a valid email address first to reset your password.",
                    "Password রিসেট করতে আগে সঠিক Email লিখুন।"
                )
            )
            return
        }
        scope.launch {
            try {
                Firebase.auth.sendPasswordResetEmail(email).await()
                onSent()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Password reset failed", e)
                onError(mapAuthError(e))
            }
        }
    }

    fun resendVerificationEmail(
        scope: CoroutineScope,
        onSent: () -> Unit,
        onError: (String) -> Unit
    ) {
        val user = Firebase.auth.currentUser
        if (user == null) {
            onError(AppLanguageManager.trSys("Please sign in first.", "আগে লগইন করুন।"))
            return
        }
        scope.launch {
            try {
                user.sendEmailVerification().await()
                onSent()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Resend verification failed", e)
                onError(mapAuthError(e))
            }
        }
    }

    fun reloadCurrentUser(
        scope: CoroutineScope,
        onReloaded: (verified: Boolean) -> Unit,
        onError: (String) -> Unit
    ) {
        val user = Firebase.auth.currentUser
        if (user == null) {
            onError(AppLanguageManager.trSys("Please sign in first.", "আগে লগইন করুন।"))
            return
        }
        scope.launch {
            try {
                user.reload().await()
                val refreshedUser = Firebase.auth.currentUser
                refreshedUser?.getIdToken(true)?.await()
                onReloaded(refreshedUser?.isEmailVerified == true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "User reload failed", e)
                onError(mapAuthError(e))
            }
        }
    }

    fun signOut(
        scope: CoroutineScope,
        onSignOutComplete: () -> Unit = {}
    ) {
        scope.launch {
            withContext(NonCancellable) {
                AdminControlManager.stopFirestoreListeners()
                try {
                    Firebase.auth.signOut()
                } finally {
                    onSignOutComplete()
                }
            }
        }
    }

    private fun mapAuthError(e: Exception): String {
        val code = (e as? FirebaseAuthException)?.errorCode.orEmpty()
        return when (code) {
            "ERROR_INVALID_EMAIL" -> AppLanguageManager.trSys(
                "Invalid email format.",
                "Email ফরম্যাট সঠিক নয়।"
            )
            "ERROR_WRONG_PASSWORD", "ERROR_INVALID_CREDENTIAL" -> AppLanguageManager.trSys(
                "Incorrect email or password. Please check and try again.",
                "Email বা Password ভুল হয়েছে। আবার চেক করুন।"
            )
            "ERROR_USER_NOT_FOUND" -> AppLanguageManager.trSys(
                "No account found with this email. Switch to Create Account to sign up.",
                "এই Email দিয়ে কোনো অ্যাকাউন্ট পাওয়া যায়নি। Create Account ট্যাবে গিয়ে সাইন আপ করুন।"
            )
            "ERROR_EMAIL_ALREADY_IN_USE" -> AppLanguageManager.trSys(
                "An account already exists with this email. Please Sign In.",
                "এই Email দিয়ে আগেই অ্যাকাউন্ট খোলা আছে। Sign In করুন।"
            )
            "ERROR_WEAK_PASSWORD" -> AppLanguageManager.trSys(
                "Password is too weak — use at least 6 characters.",
                "Password দুর্বল হয়েছে — কমপক্ষে ৬ অক্ষরের দিন।"
            )
            "ERROR_USER_DISABLED" -> AppLanguageManager.trSys(
                "This account has been disabled.",
                "এই অ্যাকাউন্টটি বন্ধ (Disabled) করা হয়েছে।"
            )
            "ERROR_TOO_MANY_REQUESTS" -> AppLanguageManager.trSys(
                "Too many failed attempts. Please try again shortly.",
                "অনেকবার ভুল চেষ্টা করা হয়েছে। কিছুক্ষণ পর আবার চেষ্টা করুন।"
            )
            "ERROR_OPERATION_NOT_ALLOWED" -> AppLanguageManager.trSys(
                "Email/Password Sign-In is not enabled in Firebase Console.",
                "Firebase Console-এ Email/Password Sign-In চালু (Enable) করা নেই।"
            )
            "ERROR_NETWORK_REQUEST_FAILED" -> AppLanguageManager.trSys(
                "Please check your internet connection.",
                "ইন্টারনেট সংযোগ চেক করুন।"
            )
            else -> e.localizedMessage ?: AppLanguageManager.trSys(
                "Sign-in failed. Please try again.",
                "লগইন সম্পন্ন হয়নি। আবার চেষ্টা করুন।"
            )
        }
    }
}
