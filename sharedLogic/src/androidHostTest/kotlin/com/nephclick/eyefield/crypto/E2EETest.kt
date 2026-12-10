package com.nephclick.eyefield.crypto

import kotlinx.coroutines.runBlocking
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Shared across tests, like a phone's key store persists across app launches
private val storage = mutableMapOf<String, ByteArray>()

class E2EETest {
    @BeforeTest
    fun useInMemoryKeys() {
        E2EE.keyStorage = object : E2EE.KeyStorage {
            override fun save(alias: String, value: ByteArray) { storage[alias] = value }
            override fun load(alias: String): ByteArray? = storage[alias]
        }
    }

    private val room = "room-1"

    @Test
    fun recipientAndSenderCanReadButNothingElse() = runBlocking {
        val (bobKey, _) = E2EE.myPublicKey("bob")
        val (aliceKey, aliceNew) = E2EE.myPublicKey("alice")
        assertTrue(aliceNew)

        val payload = E2EE.encrypt("hello Bob", senderId = "alice", roomId = room, recipientPublicKeyB64 = bobKey)
        assertTrue(E2EE.isEncrypted(payload))
        assertFalse(payload.contains("hello"))

        // Sender reads own message, recipient reads it
        assertEquals("hello Bob", E2EE.decrypt(payload, room, "alice", "alice"))
        assertEquals("hello Bob", E2EE.decrypt(payload, room, "alice", "bob"))

        // A third person can't
        E2EE.myPublicKey("eve")
        assertNull(E2EE.decrypt(payload, room, "alice", "eve"))

        // Moved to another room or re-attributed to another sender: rejected
        assertNull(E2EE.decrypt(payload, "room-2", "alice", "bob"))
        assertNull(E2EE.decrypt(payload, room, "eve", "bob"))

        // Tampered ciphertext: rejected
        val tampered = payload.dropLast(4) + (if (payload.takeLast(4) == "AAAA") "BBBB" else "AAAA")
        assertNull(E2EE.decrypt(tampered, room, "alice", "bob"))

        // Bob replies; keys persisted across "app restarts" (reloaded from storage)
        val reply = E2EE.encrypt("hi Alice", senderId = "bob", roomId = room, recipientPublicKeyB64 = aliceKey)
        assertEquals("hi Alice", E2EE.decrypt(reply, room, "bob", "alice"))
        assertEquals(bobKey, E2EE.myPublicKey("bob").first)

        // Plain (old) messages pass through unchanged
        assertEquals("plain", E2EE.decrypt("plain", room, "alice", "bob"))
    }

    @Test
    fun previewUsesItsOwnBinding() = runBlocking {
        val (bobKey, _) = E2EE.myPublicKey("bob")
        val preview = E2EE.encrypt("last msg", "alice", room, bobKey, aadSender = "room-preview")
        assertEquals("last msg", E2EE.decrypt(preview, room, "room-preview", "bob"))
        assertEquals("last msg", E2EE.decrypt(preview, room, "room-preview", "alice"))
        assertNull(E2EE.decrypt(preview, room, "alice", "bob"))
    }
}
