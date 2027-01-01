package info.plateaukao.einkbro.security

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinPolicyTest {
    @Test fun onlyAsciiLettersAndDigitsInRange() {
        assertTrue(PinPolicy.valid("1234"))
        assertTrue(PinPolicy.valid("aB12"))
        assertTrue(PinPolicy.valid("aBcd1234"))
        assertTrue(PinPolicy.valid("7".repeat(64)))
        listOf("", "123", "a".repeat(65), "abcd ", "abcd\n", "１２３４", "abcd１２３４")
            .forEach { assertFalse(PinPolicy.valid(it)) }
    }

    @Test fun numericDetection() {
        assertTrue(PinPolicy.isNumeric("0123"))
        assertTrue(PinPolicy.isNumeric("9".repeat(64)))
        listOf("", "123a", "A123", "abcd", "1234 ", "１２３４")
            .forEach { assertFalse(PinPolicy.isNumeric(it)) }
    }

    @Test fun derivationIsSaltedAndCaseSensitive() {
        val salt = ByteArray(16)
        val key = PinPolicy.derive("Pin12345", salt, false)
        assertEquals(32, key.size)
        // Existing records use PBKDF2-HMAC-SHA256 with 600,000 iterations.
        assertEquals(
            "2f16760faf9b798cb1e2bce2c9163d9abb08a8ea682b97902dde3d08343dc819",
            key.joinToString("") { "%02x".format(it) },
        )
        assertArrayEquals(key, PinPolicy.derive("Pin12345", salt, false))
        assertFalse(key.contentEquals(PinPolicy.derive("pin12345", salt, false)))
        assertFalse(key.contentEquals(PinPolicy.derive("Pin12345", ByteArray(16) { 1 }, false)))
        assertFalse(key.contentEquals(PinPolicy.derive("Pin12345", salt, true)))
    }

    @Test fun coldStartAndScreenOff() {
        val session = LockSession()
        assertFalse(session.unlocked)
        session.unlock()
        assertTrue(session.expired(LockOptions(), 10, interactive = false))
        assertFalse(session.expired(LockOptions(screenOff = false), 10, interactive = false))
        session.lock()
        session.foreground()
        assertFalse(session.unlocked)
    }

    @Test fun timeoutUsesFirstBackgroundTimeAndResetsOnReturn() {
        val session = LockSession()
        session.unlock()
        session.background(10)
        session.background(999)
        val options = LockOptions(minutes = 1)
        assertFalse(session.expired(options, 60_009, true))
        assertTrue(session.expired(options, 60_010, true))
        assertFalse(session.expired(LockOptions(), Long.MAX_VALUE, true))
        session.foreground()
        assertFalse(session.expired(options, 70_000, true))
        session.background(72_000)
        assertTrue(session.expired(options, 132_000, true))
    }

    @Test fun waitsIncreaseAndAreBoundedAcrossReboots() {
        var attempts = Attempts()
        repeat(4) {
            attempts = attempts.failed(1, 100)
            assertEquals(0L, attempts.remaining(1, 100))
        }
        attempts = attempts.failed(1, 100)
        assertEquals(15_000L, attempts.remaining(1, 100))
        assertEquals(1L, attempts.remaining(1, 15_099))
        assertEquals(0L, attempts.remaining(1, 15_100))
        assertEquals(14_000L, attempts.remaining(2, 1_000))
        attempts = attempts.failed(2, 20_000)
        assertEquals(30_000L, attempts.remaining(2, 20_000))
        repeat(50) { attempts = attempts.failed(2, 50_000) }
        assertEquals(900_000L, attempts.remaining(2, 50_000))
        assertEquals(0L, attempts.remaining(2, 950_000))
    }

    @Test fun recordCodecSupportsV2V1AndDisabled() {
        val salt = ByteArray(16) { it.toByte() }
        val tag = ByteArray(32) { (it + 16).toByte() }

        for (numericOnly in listOf(true, false)) {
            val record = PinRecord(
                options = LockOptions(screenOff = false, minutes = 15),
                legacy = false,
                salt = salt,
                tag = tag,
                attempts = Attempts(failures = 2, boot = 3, since = 4567L),
                numericOnly = numericOnly,
            )
            val bytes = ByteArrayOutputStream().also { PinRecordCodec.writeRecord(it, record) }.toByteArray()
            val decoded = PinRecordCodec.read(ByteArrayInputStream(bytes))!!
            assertEquals(record.options, decoded.options)
            assertEquals(record.legacy, decoded.legacy)
            assertArrayEquals(record.salt, decoded.salt)
            assertArrayEquals(record.tag, decoded.tag)
            assertEquals(record.attempts, decoded.attempts)
            assertEquals(numericOnly, decoded.numericOnly)
        }

        // Legacy v1 records without numericOnly default to false.
        val v1Bytes = ByteArrayOutputStream().apply {
            DataOutputStream(this).apply {
                writeInt(PinRecordCodec.VERSION_V1)
                writeBoolean(true)
                writeInt(5)
                writeBoolean(true)
                write(salt)
                write(tag)
                writeInt(1)
                writeInt(2)
                writeLong(345L)
                flush()
            }
        }.toByteArray()
        val v1Decoded = PinRecordCodec.read(ByteArrayInputStream(v1Bytes))!!
        assertEquals(LockOptions(screenOff = true, minutes = 5), v1Decoded.options)
        assertTrue(v1Decoded.legacy)
        assertFalse(v1Decoded.numericOnly)

        val disabledBytes = ByteArrayOutputStream().also { PinRecordCodec.writeDisabled(it) }.toByteArray()
        assertNull(PinRecordCodec.read(ByteArrayInputStream(disabledBytes)))
    }
}
