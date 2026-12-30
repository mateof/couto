package io.github.mateof.couto.trebello

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerAddressTest {
    private fun origin(typed: String) = (ServerAddress.parse(typed) as? AddressResult.Valid)?.address?.origin

    @Test
    fun `an address without scheme uses https and only its origin is kept`() {
        assertEquals("https://trebello.example.com", origin(" Trebello.Example.com/a/couto?x=1#y "))
        assertEquals("https://trebello.example.com:8443", origin("https://trebello.example.com:8443/"))
    }

    @Test
    fun `http is only accepted for addresses of a private network`() {
        listOf("10.0.2.2:3000", "172.16.0.1", "172.31.255.255", "192.168.1.10", "169.254.1.1", "127.0.0.1", "[fd12::1]:3000", "[fe80::1]")
            .forEach { assertEquals("http://$it", origin("http://$it")) }
    }

    @Test
    fun `http towards public addresses and names is rejected however it is written`() {
        listOf(
            "203.0.113.7", "172.32.0.1", "172.15.0.1", "192.169.0.1", "100.64.0.1", "0.0.0.0", "8.8.8.8",
            "trebello.example.com", "192.168.1.10.example.com", "10.example.com", "localhost.example.com",
            "010.0.0.1", "167772161", "[2001:db8::1]", "[::ffff:203.0.113.7]",
        ).forEach { assertEquals(it, AddressResult.NotEncrypted, ServerAddress.parse("http://$it")) }
    }

    @Test
    fun `what is not a web address is malformed`() {
        listOf("", "  ", "ftp://trebello.example.com", "https://", "https://user:key@trebello.example.com", "a b", "http://10.0.0.1:99999", "http://10.0.0.256", "http://10.1")
            .forEach { assertEquals(it, AddressResult.Malformed, ServerAddress.parse(it)) }
    }

    @Test
    fun `an address in the local network that is not encrypted is never used by itself`() {
        assertNull(lanAddress("http://192.168.1.10:3000"))
        assertNull(lanAddress(null))
        assertNull(lanAddress("nonsense nonsense"))
        assertEquals("https://192.168.1.10:3000", lanAddress("https://192.168.1.10:3000")?.origin)
    }

    @Test
    fun `only https is encrypted`() {
        assertTrue((ServerAddress.parse("trebello.example.com") as AddressResult.Valid).address.isEncrypted)
        assertFalse((ServerAddress.parse("http://10.0.2.2") as AddressResult.Valid).address.isEncrypted)
    }
}
