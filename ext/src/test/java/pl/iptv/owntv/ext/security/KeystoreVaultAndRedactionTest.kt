package pl.iptv.owntv.ext.security

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeystoreVaultAndRedactionTest {
    @Test
    fun redactsXtreamAndHlsGdCredentials() {
        val raw = "GET https://demo.example.invalid/u/secretuser/live/playlist.m3u8?password=mysecret&token=abc http://hls.gd/pl/41/demohlskey999/playlist.m3u8"
        val clean = KeystoreCredentialVault.redactSecrets(raw)
        assertFalse(clean.contains("secretuser"))
        assertFalse(clean.contains("mysecret"))
        assertFalse(clean.contains("demohlskey999"))
        assertTrue(clean.contains("***"))
    }
}
