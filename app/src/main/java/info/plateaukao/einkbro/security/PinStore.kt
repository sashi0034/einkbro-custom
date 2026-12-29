package info.plateaukao.einkbro.security

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

internal data class PinRecord(
    val options: LockOptions,
    val legacy: Boolean,
    val salt: ByteArray,
    val tag: ByteArray,
    val attempts: Attempts = Attempts(),
    val numericOnly: Boolean = false,
)

internal object PinRecordCodec {
    const val VERSION_V1 = 1
    const val VERSION = 2
    const val DISABLED = 0x44495341

    fun read(stream: InputStream): PinRecord? = DataInputStream(stream).use { input ->
        val version = input.readInt()
        when (version) {
            DISABLED -> {
                check(input.read() == -1)
                return null
            }
            VERSION_V1, VERSION -> Unit
            else -> error("Unknown PIN format")
        }
        val options = LockOptions(input.readBoolean(), input.readInt())
        check(options.minutes in 0..60)
        val legacy = input.readBoolean()
        val salt = ByteArray(16).also(input::readFully)
        val tag = ByteArray(32).also(input::readFully)
        val attempts = Attempts(input.readInt(), input.readInt(), input.readLong())
        val numericOnly = if (version >= VERSION) input.readBoolean() else false
        check(attempts.failures in 0..12 && input.read() == -1)
        PinRecord(options, legacy, salt, tag, attempts, numericOnly)
    }

    fun writeDisabled(stream: OutputStream) {
        with(DataOutputStream(stream)) {
            writeInt(DISABLED)
            flush()
        }
    }

    fun writeRecord(stream: OutputStream, record: PinRecord) {
        with(DataOutputStream(stream)) {
            writeInt(VERSION)
            writeBoolean(record.options.screenOff)
            writeInt(record.options.minutes)
            writeBoolean(record.legacy)
            write(record.salt)
            write(record.tag)
            writeInt(record.attempts.failures)
            writeInt(record.attempts.boot)
            writeLong(record.attempts.since)
            writeBoolean(record.numericOnly)
            flush()
        }
    }
}

internal class PinStore(context: Context) {
    // Separate from importable preferences and the browser's backup archive.
    private val file = AtomicFile(File(context.noBackupFilesDir, "app-lock"))
    private val keys by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    fun read(): PinRecord? {
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) {
            check(!keys.containsAlias(ALIAS))
            return null
        }
        return PinRecordCodec.read(file.openRead())
    }

    fun write(record: PinRecord?) {
        if (record == null) {
            // Commit the disabled state before retiring the key. An interrupted
            // change must never leave a live verifier without its key.
            commit { PinRecordCodec.writeDisabled(this) }
            check(read() == null)
            keys.deleteEntry(ALIAS)
            return
        }
        commit { PinRecordCodec.writeRecord(this, record) }
        // AtomicFile can report a failed rename only via logcat.
        check(read()?.let {
            it.options == record.options &&
                it.attempts == record.attempts &&
                it.numericOnly == record.numericOnly &&
                it.tag.contentEquals(record.tag) &&
                it.salt.contentEquals(record.salt)
        } == true)
    }

    private fun commit(encode: OutputStream.() -> Unit) {
        val stream = file.startWrite()
        try {
            stream.encode()
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }

    fun create(pin: String, options: LockOptions, first: Boolean): PinRecord {
        require(PinPolicy.valid(pin))
        val legacy = Build.VERSION.SDK_INT < 26
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val key = if (first) {
            // A crash during initial enrollment must leave the previous state usable.
            commit { PinRecordCodec.writeDisabled(this) }
            check(read() == null)
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setDigests(KeyProperties.DIGEST_SHA256).build())
            }.generateKey()
        } else existingKey()
        return PinRecord(
            options = options,
            legacy = legacy,
            salt = salt,
            tag = tag(key, pin, salt, legacy),
            numericOnly = PinPolicy.isNumeric(pin),
        )
    }

    fun matches(record: PinRecord, pin: String): Boolean =
        MessageDigest.isEqual(record.tag, tag(existingKey(), pin, record.salt, record.legacy))

    private fun existingKey() = keys.getKey(ALIAS, null) as SecretKey

    // A copy of the record alone does not provide an offline PIN verifier.
    private fun tag(key: SecretKey, pin: String, salt: ByteArray, legacy: Boolean): ByteArray {
        val derived = PinPolicy.derive(pin, salt, legacy)
        return try {
            Mac.getInstance("HmacSHA256").run {
                init(key)
                doFinal(derived)
            }
        } finally {
            derived.fill(0)
        }
    }

    private companion object {
        const val ALIAS = "einkbro.app-lock.v1"
    }
}
