package com.shohlabs.langlearn.data.cloud

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/** Explicit provisional signer, intentionally not called from startup, login or gameplay.
 * An authorized current-mount admission must be supplied by a future caller.
 * No key deletion, export, credential storage, networking or owner mounting. */
internal object DuelPilotAndroidKeyStore {
    private const val STORE = "AndroidKeyStore"
    internal data class PublicMount(val spki: String, val thumbprint: String)

    internal fun alias(binding: DuelPilotP256.Binding): String? =
        binding.takeIf { it.valid() }?.let {
            "jahon-duel-pilot-v2-" + DuelPilotP256.sha256(
                listOf("zabonomuz", "android", it.uid, it.appId, it.installId, it.generation)
                    .joinToString("\u0000").toByteArray(Charsets.UTF_8)
            )
        }

    private class Admission(private val current: () -> Boolean) {
        private var retired = false
        fun admitted(): Boolean {
            if (retired) return false
            if (!runCatching(current).getOrDefault(false)) retired = true
            return !retired
        }
    }

    private fun store() = KeyStore.getInstance(STORE).apply { load(null) }

    private fun publicMount(store: KeyStore, alias: String): PublicMount? {
        if (!store.isKeyEntry(alias)) return null
        val encoded = store.getCertificate(alias)?.publicKey?.encoded ?: return null
        val spki = DuelPilotP256.encode(encoded)
        val thumbprint = DuelPilotP256.thumbprint(spki) ?: return null
        return PublicMount(spki, thumbprint)
    }

    /** Called explicitly after user/owner-approved provisional enrollment; no automatic fallback. */
    @Synchronized
    internal fun createOrReadProvisional(binding: DuelPilotP256.Binding, current: () -> Boolean): PublicMount? {
        val alias = alias(binding) ?: return null
        val gate = Admission(current)
        if (!gate.admitted()) return null
        return runCatching {
            val keyStore = store()
            if (!gate.admitted()) return@runCatching null
            if (!keyStore.containsAlias(alias)) {
                if (!gate.admitted()) return@runCatching null
                KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, STORE).apply {
                    initialize(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                        .setDigests(KeyProperties.DIGEST_SHA256)
                        .build())
                }.generateKeyPair()
            }
            // A successful creation that outlives its original admission is retained
            // but never returned or mounted by this operation.
            if (!gate.admitted()) return@runCatching null
            publicMount(store(), alias)?.takeIf { gate.admitted() }
        }.getOrNull()
    }

    /** Only signs an exact v2 challenge for the original Android binding/key. */
    @Synchronized
    internal fun signChallenge(binding: DuelPilotP256.Binding, rawTuple: String, current: () -> Boolean): String? {
        val alias = alias(binding) ?: return null
        val gate = Admission(current)
        val tuple = DuelPilotP256.parseObject(rawTuple) ?: return null
        if (!gate.admitted() || !DuelPilotP256.androidBindingMatches(tuple, binding)) return null
        val message = DuelPilotP256.challenge(tuple) ?: return null
        return runCatching {
            val store = store()
            val mount = publicMount(store, alias) ?: return@runCatching null
            if (mount.thumbprint != tuple["mountKeyThumbprint"] || !gate.admitted()) return@runCatching null
            val key = store.getKey(alias, null) as? PrivateKey ?: return@runCatching null
            if (key.algorithm != KeyProperties.KEY_ALGORITHM_EC || !gate.admitted()) return@runCatching null
            val signature = Signature.getInstance("SHA256withECDSA").run {
                initSign(key); update(message)
                if (!gate.admitted()) return@runCatching null
                DuelPilotP256.encode(sign())
            }
            signature.takeIf { gate.admitted() && DuelPilotP256.verifyMount(tuple, mount.spki, it) && gate.admitted() }
        }.getOrNull()
    }
}
