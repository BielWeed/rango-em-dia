package com.barberflow.app.messaging

import org.junit.Assert.*
import org.junit.Test

class MessagingTest {
    @Test fun `redacts phones and credentials`() {
        val value = SafeLog.redact("+55 11 99999-1234 token=secret")
        assertFalse(value.contains("99999")); assertFalse(value.contains("secret"))
    }
    @Test fun `fake adapter records deterministic reply`() = kotlinx.coroutines.test.runTest {
        val adapter = FakeMessagingAdapter()
        assertEquals(SendResult.Sent, adapter.send("chat-1", "Olá"))
        assertEquals(listOf("chat-1" to "Olá"), adapter.sent)
    }
}
