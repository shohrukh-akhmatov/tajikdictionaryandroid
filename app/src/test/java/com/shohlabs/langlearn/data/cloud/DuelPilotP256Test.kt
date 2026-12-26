package com.shohlabs.langlearn.data.cloud

import org.junit.Assert.*
import org.junit.Test

class DuelPilotP256Test {
    private fun fixture(): Map<*, *> = DuelPilotP256.parseObject(
        requireNotNull(javaClass.getResourceAsStream("/duelPilotP256Golden.v2.json"))
            .bufferedReader().use { it.readText() }
    )!!
    private fun rows(): List<Map<*, *>> = (fixture()["fixtures"] as List<*>).map { it as Map<*, *> }

    @Test fun verifiesBothSyntheticPlatformFixtures() {
        assertEquals(2, rows().size)
        for (f in rows()) {
            val tuple = f["tuple"] as Map<*, *>
            val challenge = DuelPilotP256.challenge(tuple)!!
            assertEquals(f["challengeUtf8"], challenge.toString(Charsets.UTF_8))
            assertEquals(f["challengeSha256"], DuelPilotP256.sha256(challenge))
            val mount = f["mountPublicSpkiBase64url"] as String
            val server = f["serverPublicSpkiBase64url"] as String
            val sig = f["mountSignatureBase64url"] as String
            val grant = f["signedGrant"] as Map<*, *>
            assertEquals(f["mountKeyThumbprint"], DuelPilotP256.thumbprint(mount))
            assertTrue(DuelPilotP256.verifyMount(tuple, mount, sig))
            assertTrue(DuelPilotP256.verifyGrant(grant, tuple, "fixture-v1", 1800000000000L, server, mount, sig))
            assertFalse(DuelPilotP256.verifyGrant(grant, tuple, "wrong", 1800000000000L, server, mount, sig))
            assertFalse(DuelPilotP256.verifyGrant(grant, tuple, "fixture-v1", 1800000300000L, server, mount, sig))
            assertFalse(DuelPilotP256.verifyGrant(grant, tuple, "fixture-v1", 1799999999999L, server, mount, sig))
            assertFalse(DuelPilotP256.verifyGrant(grant, tuple, "fixture-v1", 1800000000000L, mount, mount, sig))
            assertFalse(DuelPilotP256.verifyMount(tuple, mount, sig + "="))
            assertFalse(DuelPilotP256.verifyMount(tuple + ("uid" to "other"), mount, sig))
            assertNull(DuelPilotP256.challenge(tuple + ("extra" to true)))
            assertNull(DuelPilotP256.challenge(tuple + ("cryptoVersion" to "2")))
            assertNull(DuelPilotP256.publicKey(mount + "="))
            val changed = (grant["grant"] as Map<*, *>) + ("expiresAtMs" to 1800000300001L)
            assertFalse(DuelPilotP256.verifyGrant(grant + ("grant" to changed), tuple, "fixture-v1", 1800000000000L, server, mount, sig))
        }
    }

    @Test fun rejectsMalformedAndNoncanonicalInputs() {
        assertNull(DuelPilotP256.parseObject("""{"x":1,"x":2}"""))
        assertNull(DuelPilotP256.parseObject("""{"x":1} trailing"""))
        assertNull(DuelPilotP256.signatureBytes(DuelPilotP256.encode(byteArrayOf(0x30,6,2,1,0,2,1,1))))
        assertNull(DuelPilotP256.signatureBytes(DuelPilotP256.encode(byteArrayOf(0x30,7,2,2,0,1,2,1,1))))
        assertNull(DuelPilotP256.signatureBytes(DuelPilotP256.encode(byteArrayOf(0x30,6,2,1,0x80.toByte(),2,1,1))))
        val f = rows().first()
        val tuple = f["tuple"] as Map<*, *>
        val binding = DuelPilotP256.Binding(tuple["uid"] as String, tuple["appId"] as String,
            tuple["installId"] as String, tuple["authorityGeneration"] as String)
        assertTrue(DuelPilotP256.androidBindingMatches(tuple, binding))
        assertFalse(DuelPilotP256.androidBindingMatches(tuple, binding.copy(uid = "other")))
        assertFalse(DuelPilotP256.androidBindingMatches(rows()[1]["tuple"] as Map<*, *>, binding))
        assertNotEquals(DuelPilotAndroidKeyStore.alias(binding), DuelPilotAndroidKeyStore.alias(binding.copy(uid = "other")))
        assertNull(DuelPilotAndroidKeyStore.alias(binding.copy(installId = "")))
    }
}
