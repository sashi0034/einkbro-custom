package info.plateaukao.einkbro.activity

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager.LayoutParams
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.ui.platform.ComposeView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import info.plateaukao.einkbro.security.AppLock
import info.plateaukao.einkbro.security.PinSettingsScreen
import info.plateaukao.einkbro.security.PinUnlockScreen

/**
 * Cold starts create only the PIN form. A running browser can detach its content
 * while locked. Incoming intents wait for authentication in both cases.
 */
abstract class ProtectedActivity : FragmentActivity() {
    class PendingLaunch : ViewModel() {
        var intent: Intent? = null
    }

    private val pending by viewModels<PendingLaunch>()
    private var replacing = false
    protected var contentCreated = false
        private set
    private class DetachedContent(val root: View, window: android.view.Window) {
        val inputMode = window.attributes.softInputMode
        val keepAwake = window.attributes.flags and LayoutParams.FLAG_KEEP_SCREEN_ON
        val autofill = if (Build.VERSION.SDK_INT >= 26) window.decorView.importantForAutofill else 0
        val capture = if (Build.VERSION.SDK_INT >= 29) window.decorView.importantForContentCapture else 0
    }

    private var detached: DetachedContent? = null
    protected val contentAllowed get() = contentCreated && detached == null && !replacing && !AppLock.locked

    final override fun onCreate(savedInstanceState: Bundle?) {
        AppLock.attach(this)
        contentCreated = !AppLock.locked
        super.onCreate(if (contentCreated && this !is BrowserActivity) savedInstanceState else null)
        if (!contentCreated || this is PinSettingsActivity) protectPinInput()
        if (!contentCreated) {
            if (pending.intent == null) pending.intent = intent
            showPin()
            return
        }
        pending.intent?.let { intent = it }
        pending.intent = null
        onUnlockedCreate(savedInstanceState)
    }

    protected abstract fun onUnlockedCreate(savedInstanceState: Bundle?)

    private fun protectPinInput() {
        if (Build.VERSION.SDK_INT >= 26) {
            window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        if (Build.VERSION.SDK_INT >= 29) {
            window.decorView.importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        }
        if (Build.VERSION.SDK_INT >= 31) window.setHideOverlayWindows(true)
    }

    private fun showPin() {
        window.clearFlags(LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setSoftInputMode(LayoutParams.SOFT_INPUT_STATE_HIDDEN or LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        // A fresh composition also clears partial input on a second screen-off.
        setContentView(ComposeView(this).apply { setContent { PinUnlockScreen(this@ProtectedActivity) } })
    }

    protected open fun pauseContentForLock(): View? = null
    protected open fun resumeAfterLock() = Unit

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

    internal fun onSessionLocked() {
        if (replacing || isFinishing || isDestroyed) return
        if (contentCreated && detached == null) {
            pauseContentForLock()?.let { detached = DetachedContent(it, window) }
        }
        if (detached != null || !contentCreated) {
            currentFocus?.clearFocus()
            protectPinInput()
            showPin()
            return
        }
        if (contentCreated && pending.intent == null) pending.intent = intent
        // Dispose separate windows, settings forms and their input handlers.
        window.addFlags(LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_NOT_FOCUSABLE)
        window.decorView.visibility = View.INVISIBLE
        replacing = true
        recreate()
    }

    internal fun onSessionUnlocked() {
        if (replacing || isFinishing || isDestroyed || AppLock.locked) return
        detached?.let { saved ->
            window.setSoftInputMode(saved.inputMode)
            window.addFlags(saved.keepAwake)
            if (Build.VERSION.SDK_INT >= 26) window.decorView.importantForAutofill = saved.autofill
            if (Build.VERSION.SDK_INT >= 29) window.decorView.importantForContentCapture = saved.capture
            if (Build.VERSION.SDK_INT >= 31) window.setHideOverlayWindows(false)
            setContentView(saved.root)
            detached = null
            resumeAfterLock()
            pending.intent?.let {
                pending.intent = null
                onUnlockedIntent(it)
            }
            return
        }
        if (contentCreated) return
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
