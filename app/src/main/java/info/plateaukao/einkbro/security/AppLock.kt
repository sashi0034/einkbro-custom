package info.plateaukao.einkbro.security

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.inspector.WindowInspector
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import info.plateaukao.einkbro.activity.PinSettingsActivity
import info.plateaukao.einkbro.activity.ProtectedActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class PinResult { SUCCESS, WRONG, WAIT, ERROR }

/** Main-thread session shared by all tasks. No unlocked state is persisted. */
internal object AppLock {
    private lateinit var store: PinStore
    private lateinit var power: PowerManager
    private val activities = mutableSetOf<ProtectedActivity>()
    private val started = mutableSetOf<ProtectedActivity>()
    private val handler = Handler(Looper.getMainLooper())
    private val session = LockSession()
    private val verification = Mutex()
    private var record: PinRecord? = null
    private var broken = false
    private var boot = 0
    private var generation = 0
    private var settingsAuthActivity: PinSettingsActivity? = null
    private var settingsAuthGeneration = -1
    private val timeout = Runnable { checkLock() }

    val enabled get() = broken || record != null
    val options get() = record?.options ?: LockOptions()
    val locked get() = enabled && !session.unlocked
    val isNumericPin get() = record?.numericOnly == true

    fun isSettingsAuthorized(activity: ProtectedActivity): Boolean =
        !broken && enabled && !locked &&
            activity is PinSettingsActivity &&
            settingsAuthActivity === activity &&
            settingsAuthGeneration == generation

    fun initialize(app: Application) {
        power = app.getSystemService(PowerManager::class.java)
        store = PinStore(app)
        boot = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, 0)
        try {
            record = store.read()
        } catch (_: Exception) {
            broken = true // An unreadable verifier must never disable the lock.
        }
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (options.screenOff) {
                    if (enabled) lock() else generation++
                }
            }
        }, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun attach(activity: ProtectedActivity) {
        checkLock()
        activities.add(activity)
    }

    // Dialogs have their own window tokens and can stay interactive after an
    // Activity swaps its content. Recreate if any non-Activity window is attached.
    fun canDetachBrowser(): Boolean = Build.VERSION.SDK_INT >= 29 &&
        WindowInspector.getGlobalWindowViews().all { root ->
            activities.any { it.window.peekDecorView() === root }
        }

    fun detach(activity: ProtectedActivity) {
        if (settingsAuthActivity === activity) clearSettingsAuth()
        activities.remove(activity)
        stop(activity)
    }

    fun start(activity: ProtectedActivity) {
        checkLock()
        started.add(activity)
        handler.removeCallbacks(timeout)
        session.foreground()
    }

    fun stop(activity: ProtectedActivity) {
        if (started.remove(activity) && started.isEmpty() && enabled) {
            session.background(SystemClock.elapsedRealtime())
            if (options.minutes > 0) handler.postDelayed(timeout, options.minutes * 60_000L)
        }
    }

    // A sleeping or cached process can receive the Handler callback late.
    // Recheck elapsed time before creating content or delivering new Intents.
    fun checkLock(): Boolean {
        if (enabled && session.unlocked &&
            session.expired(options, SystemClock.elapsedRealtime(), power.isInteractive)
        ) lock()
        return locked
    }

    private fun clearSettingsAuth() {
        settingsAuthActivity = null
        settingsAuthGeneration = -1
    }

    private fun grantSettingsAuth(activity: PinSettingsActivity) {
        settingsAuthActivity = activity
        settingsAuthGeneration = generation
    }

    private fun lock() {
        generation++
        clearSettingsAuth()
        session.lock()
        handler.removeCallbacks(timeout)
        activities.toList().forEach { it.onSessionLocked() }
    }

    fun remainingSeconds(): Long =
        ((record?.attempts?.remaining(boot, SystemClock.elapsedRealtime()) ?: 0) + 999) / 1000

    private fun isActivityActive(activity: ProtectedActivity, request: Int): Boolean =
        request == generation &&
            activity in started &&
            activity.lifecycle.currentState == Lifecycle.State.RESUMED &&
            !activity.isFinishing &&
            power.isInteractive

    suspend fun unlock(activity: ProtectedActivity, pin: String): PinResult {
        val request = generation
        return verification.withLock {
            if (broken || !isActivityActive(activity, request) || !locked) return@withLock PinResult.ERROR
            if (remainingSeconds() > 0) return@withLock PinResult.WAIT
            val old = record ?: return@withLock PinResult.ERROR
            // Finish accounting for failed attempts even when the caller rotates or leaves.
            withContext(NonCancellable) {
                try {
                    if (!withContext(Dispatchers.IO) { store.matches(old, pin) }) {
                        val attempts = old.attempts.failed(boot, SystemClock.elapsedRealtime())
                        record = old.copy(attempts = attempts)
                        withContext(Dispatchers.IO) { store.write(record) }
                        return@withContext PinResult.WRONG
                    }
                    if (!isActivityActive(activity, request)) return@withContext PinResult.ERROR
                    val numeric = PinPolicy.isNumeric(pin)
                    val next = old.copy(attempts = Attempts(), numericOnly = numeric)
                    if (old.attempts.failures != 0 || old.numericOnly != numeric) {
                        withContext(Dispatchers.IO) { store.write(next) }
                    }
                    record = next
                    if (isActivityActive(activity, request)) {
                        generation++
                        session.unlock()
                        started.toList().forEach { it.onSessionUnlocked() }
                    } else if (enabled) {
                        lock()
                    }
                    PinResult.SUCCESS
                } catch (_: Exception) {
                    PinResult.ERROR
                }
            }
        }
    }

    suspend fun verifyForSettings(activity: PinSettingsActivity, pin: String): PinResult {
        val request = generation
        return verification.withLock {
            if (broken || !isActivityActive(activity, request) || locked || !enabled) {
                return@withLock PinResult.ERROR
            }
            if (remainingSeconds() > 0) return@withLock PinResult.WAIT
            val old = record ?: return@withLock PinResult.ERROR
            withContext(NonCancellable) {
                try {
                    if (!withContext(Dispatchers.IO) { store.matches(old, pin) }) {
                        val attempts = old.attempts.failed(boot, SystemClock.elapsedRealtime())
                        record = old.copy(attempts = attempts)
                        withContext(Dispatchers.IO) { store.write(record) }
                        return@withContext PinResult.WRONG
                    }
                    if (!isActivityActive(activity, request)) return@withContext PinResult.ERROR
                    val numeric = PinPolicy.isNumeric(pin)
                    val next = old.copy(attempts = Attempts(), numericOnly = numeric)
                    if (old.attempts.failures != 0 || old.numericOnly != numeric) {
                        withContext(Dispatchers.IO) { store.write(next) }
                    }
                    record = next
                    grantSettingsAuth(activity)
                    PinResult.SUCCESS
                } catch (_: Exception) {
                    PinResult.ERROR
                }
            }
        }
    }

    suspend fun enablePin(
        activity: PinSettingsActivity,
        newPin: String,
        options: LockOptions = LockOptions(),
    ): PinResult {
        val request = generation
        return verification.withLock {
            if (broken || !isActivityActive(activity, request) || enabled || !PinPolicy.valid(newPin)) {
                return@withLock PinResult.ERROR
            }
            withContext(NonCancellable) {
                try {
                    val next = withContext(Dispatchers.IO) {
                        store.create(newPin, options, first = true)
                    }
                    withContext(Dispatchers.IO) { store.write(next) }
                    record = next
                    if (isActivityActive(activity, request)) {
                        generation++
                        session.unlock()
                        grantSettingsAuth(activity)
                    } else {
                        lock()
                    }
                    PinResult.SUCCESS
                } catch (_: Exception) {
                    PinResult.ERROR
                }
            }
        }
    }

    suspend fun updateOptions(activity: PinSettingsActivity, newOptions: LockOptions): PinResult {
        val request = generation
        return verification.withLock {
            if (!isActivityActive(activity, request) || !isSettingsAuthorized(activity)) {
                return@withLock PinResult.ERROR
            }
            val old = record ?: return@withLock PinResult.ERROR
            withContext(NonCancellable) {
                try {
                    val next = old.copy(options = newOptions)
                    withContext(Dispatchers.IO) { store.write(next) }
                    record = next
                    PinResult.SUCCESS
                } catch (_: Exception) {
                    PinResult.ERROR
                }
            }
        }
    }

    suspend fun changePin(activity: PinSettingsActivity, newPin: String): PinResult {
        val request = generation
        return verification.withLock {
            if (!isActivityActive(activity, request) || !isSettingsAuthorized(activity) ||
                !PinPolicy.valid(newPin)
            ) {
                return@withLock PinResult.ERROR
            }
            val old = record ?: return@withLock PinResult.ERROR
            withContext(NonCancellable) {
                try {
                    val next = withContext(Dispatchers.IO) {
                        store.create(newPin, old.options, first = false)
                    }
                    withContext(Dispatchers.IO) { store.write(next) }
                    record = next
                    PinResult.SUCCESS
                } catch (_: Exception) {
                    PinResult.ERROR
                }
            }
        }
    }

    suspend fun disablePin(activity: PinSettingsActivity): PinResult {
        val request = generation
        return verification.withLock {
            if (!isActivityActive(activity, request) || !isSettingsAuthorized(activity)) {
                return@withLock PinResult.ERROR
            }
            withContext(NonCancellable) {
                try {
                    withContext(Dispatchers.IO) { store.write(null) }
                    record = null
                    clearSettingsAuth()
                    PinResult.SUCCESS
                } catch (_: Exception) {
                    PinResult.ERROR
                }
            }
        }
    }
}
