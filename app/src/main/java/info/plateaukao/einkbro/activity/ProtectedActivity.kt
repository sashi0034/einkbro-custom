package info.plateaukao.einkbro.activity

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager.LayoutParams
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import info.plateaukao.einkbro.security.AppLock
import info.plateaukao.einkbro.security.PinSettingsScreen
import info.plateaukao.einkbro.security.PinUnlockScreen

/**
 * Locked activities host just the PIN form. Never restore fragments, register browser
 * launchers or dispatch the incoming URI until an authenticated recreation.
 */
abstract class ProtectedActivity : FragmentActivity() {
    class PendingLaunch : ViewModel() {
        var intent: Intent? = null
    }

    private val pending by viewModels<PendingLaunch>()
    private var replacing = false
    protected var contentCreated = false
        private set
    protected val contentAllowed get() = contentCreated && !replacing && !AppLock.locked

    final override fun onCreate(savedInstanceState: Bundle?) {
        AppLock.attach(this)
        updateWindowSecurity()
        contentCreated = !AppLock.locked
        super.onCreate(if (contentCreated && this !is BrowserActivity) savedInstanceState else null)
        if (!contentCreated || this is PinSettingsActivity) {
            if (Build.VERSION.SDK_INT >= 26) {
                window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            }
            if (Build.VERSION.SDK_INT >= 29) {
                window.decorView.importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
            }
            if (Build.VERSION.SDK_INT >= 31) window.setHideOverlayWindows(true)
        }
        if (!contentCreated) {
            if (pending.intent == null) pending.intent = intent
            window.setSoftInputMode(
                LayoutParams.SOFT_INPUT_STATE_HIDDEN or LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            )
            setContent { PinUnlockScreen(this) }
            return
        }
        pending.intent?.let { intent = it }
        pending.intent = null
        onUnlockedCreate(savedInstanceState)
    }

    protected abstract fun onUnlockedCreate(savedInstanceState: Bundle?)

    final override fun onNewIntent(intent: Intent) {
        if (AppLock.checkLock() || !contentAllowed) {
            pending.intent = intent
            return
        }
        super.onNewIntent(intent)
        onUnlockedIntent(intent)
    }

    protected open fun onUnlockedIntent(intent: Intent) = Unit

    override fun onStart() {
        AppLock.start(this)
        super.onStart()
        if (!AppLock.locked) onSessionUnlocked()
    }

    override fun onResume() {
        AppLock.checkLock()
        super.onResume()
    }

    override fun onStop() {
        AppLock.stop(this)
        super.onStop()
    }

    override fun onDestroy() {
        AppLock.detach(this)
        super.onDestroy()
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        if (contentAllowed) super.onRestoreInstanceState(savedInstanceState)
    }

    @Deprecated("Activity result dispatch")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (!AppLock.checkLock() && contentAllowed) super.onActivityResult(requestCode, resultCode, data)
    }

    internal fun updateWindowSecurity() {
        if (AppLock.enabled || this is PinSettingsActivity) window.addFlags(LayoutParams.FLAG_SECURE)
        else window.clearFlags(LayoutParams.FLAG_SECURE)
    }

    internal fun onSessionLocked() {
        if (replacing || isFinishing || isDestroyed) return
        if (contentCreated && pending.intent == null) pending.intent = intent
        // Also discard any partly entered PIN. Recreating disposes existing dialogs,
        // WebViews and their input handlers, including in other tasks.
        window.addFlags(LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_NOT_FOCUSABLE)
        window.decorView.visibility = View.INVISIBLE
        replacing = true
        recreate()
    }

    internal fun onSessionUnlocked() {
        if (contentCreated || replacing || isFinishing || isDestroyed) return
        replacing = true
        recreate()
    }
}

class PinSettingsActivity : LocaleAwareComponentActivity() {
    override fun onUnlockedCreate(savedInstanceState: Bundle?) {
        window.setSoftInputMode(
            LayoutParams.SOFT_INPUT_STATE_HIDDEN or LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )
        setContent { PinSettingsScreen(this) }
    }
}
