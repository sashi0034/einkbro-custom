package info.plateaukao.einkbro.security

import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

internal data class LockOptions(val screenOff: Boolean = true, val minutes: Int = 0)

internal class LockSession {
    private var backgroundSince: Long? = null
    var unlocked = false
        private set

    fun unlock() {
        unlocked = true
        backgroundSince = null
    }

    fun lock() {
        unlocked = false
        backgroundSince = null
    }

    fun background(now: Long) {
        if (unlocked && backgroundSince == null) backgroundSince = now
    }

    fun foreground() {
        backgroundSince = null
    }

    fun expired(options: LockOptions, now: Long, interactive: Boolean): Boolean {
        if (options.screenOff && !interactive) return true
        val start = backgroundSince ?: return false
        return options.minutes > 0 && now - start >= options.minutes * 60_000L
    }
}

internal data class Attempts(val failures: Int = 0, val boot: Int = 0, val since: Long = 0) {
    fun failed(currentBoot: Int, now: Long) = Attempts((failures + 1).coerceAtMost(12), currentBoot, now)

    fun remaining(currentBoot: Int, now: Long): Long {
        if (failures < 5) return 0
        val penalty = (15_000L shl (failures - 5)).coerceAtMost(900_000L)
        // A reboot resets elapsedRealtime, but must not reset the penalty.
        val elapsed = if (currentBoot == boot) now - since else now
        return (penalty - elapsed).coerceIn(0, penalty)
    }
}

internal object PinPolicy {
    private const val ITERATIONS = 600_000
    const val MIN_LENGTH = 4
    const val MAX_LENGTH = 64

    private val format = Regex("[A-Za-z0-9]{$MIN_LENGTH,$MAX_LENGTH}")
    private val numericFormat = Regex("[0-9]+")

    fun valid(pin: String) = format.matches(pin)

    fun isNumeric(pin: String) = pin.isNotEmpty() && numericFormat.matches(pin)

    // API 24/25 lack PBKDF2WithHmacSHA256. Record the choice across OS upgrades.
    fun derive(pin: String, salt: ByteArray, legacy: Boolean): ByteArray {
        // Only the existing ASCII PIN format has an unambiguous byte encoding.
        if (!legacy && valid(pin) && salt.size == 16) {
            NativePin.tryDerive(pin, salt, ITERATIONS)?.let { return it }
        }
        val chars = pin.toCharArray()
        val spec = PBEKeySpec(chars, salt, if (legacy) 1_300_000 else ITERATIONS, 256)
        chars.fill('\u0000')
        return try {
            val algorithm = if (legacy) "PBKDF2WithHmacSHA1" else "PBKDF2WithHmacSHA256"
            SecretKeyFactory.getInstance(algorithm).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}

// The platform implementation remains available for old records, JVM tests and
// devices where the ABI-specific library cannot be loaded.
@androidx.annotation.Keep
internal object NativePin {
    private val available by lazy {
        try {
            System.loadLibrary("einkbro_pin")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    private external fun derive(pin: ByteArray, salt: ByteArray, iterations: Int): ByteArray?

    fun tryDerive(pin: String, salt: ByteArray, iterations: Int): ByteArray? {
        if (!available) return null
        val bytes = pin.toByteArray(Charsets.US_ASCII)
        return try {
            derive(bytes, salt, iterations)
        } catch (_: UnsatisfiedLinkError) {
            null
        } finally {
            bytes.fill(0)
        }
    }
}
