package com.shohlabs.langlearn.data.cloud

import com.shohlabs.langlearn.core.json.MiniJson
import java.io.StringReader
import java.math.BigInteger
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/** Inactive pilot interoperability primitives. Trust anchors and caller authority
 * must come from a separately verified provider; this codec never mounts an owner. */
internal object DuelPilotP256 {
    private val tupleKeys = listOf("cryptoVersion", "purpose", "enrollmentScope", "gameScope", "projectId",
        "uid", "appId", "installId", "platform", "authorityGeneration", "grantId", "challengeId", "mountKeyThumbprint")
    private val grantKeys = tupleKeys + listOf("pairingId", "pilotApprovalReceiptId", "participationConsentReceiptId",
        "participationConsentRevision", "issuedAtMs", "expiresAtMs")
    private val spkiPrefix = hex("3059301306072a8648ce3d020106082a8648ce3d03010703420004")
    private val order = BigInteger("ffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551", 16)
    private val uuid = Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")
    private val id = Regex("[A-Za-z0-9._:-]{1,128}")
    private val digest = Regex("[a-f0-9]{64}")
    private val b64 = Regex("[A-Za-z0-9_-]+")
    private const val MAX_SAFE_INTEGER = 9007199254740991L
    private const val TTL_MS = 300_000L
    private const val CHALLENGE_DOMAIN = "jahon/duel-pilot/mount-challenge/v2"
    private const val GRANT_DOMAIN = "jahon/duel-pilot/server-grant/v2"

    internal data class Binding(val uid: String, val appId: String, val installId: String, val generation: String) {
        fun valid() = DuelPilotP256.pathId(uid) && DuelPilotP256.pathId(appId) && DuelPilotP256.pathId(installId) && installId.length >= 8 && DuelPilotP256.uuid.matches(generation)
    }

    private fun pathId(v: Any?): Boolean = v is String && id.matches(v) && v != "." && v != ".." &&
        !(v.startsWith("__") && v.endsWith("__"))
    private fun uuid(v: Any?) = v is String && uuid.matches(v)
    private fun time(v: Any?): Boolean = v is Long && v in 1..MAX_SAFE_INTEGER
    private fun exact(row: Map<*, *>, keys: List<String>) = row.keys == keys.toSet()

    /** Bounded strict JSON: rejects duplicate keys, non-JSON syntax and trailing text. */
    internal fun parseObject(raw: String): Map<*, *>? {
        if (raw.length > 16_384 || raw.toByteArray(Charsets.UTF_8).size > 16_384 || raw.indexOf('\u0000') >= 0) return null
        var depth = 0
        var quoted = false
        var escape = false
        for (c in raw) {
            if (quoted) {
                if (escape) escape = false else if (c == '\\') escape = true else if (c == '"') quoted = false
            } else when (c) {
                '"' -> quoted = true
                '{', '[' -> if (++depth > 16) return null
                '}', ']' -> if (--depth < 0) return null
            }
        }
        if (quoted || depth != 0) return null
        return runCatching {
            val scanner = MiniJson.Scanner(StringReader(raw), strict = true)
            val row = scanner.parseValue() as? Map<*, *> ?: return@runCatching null
            scanner.skipWhitespace()
            if (scanner.peek() == -1) row else null
        }.getOrNull()
    }

    private fun validTuple(row: Map<*, *>) = row["cryptoVersion"] == 2L &&
        row["purpose"] == "duel-pilot-registration-bootstrap" &&
        row["enrollmentScope"] == "owner-approved-closed-test" &&
        row["gameScope"] == "casual-word-chain-duel" && row["projectId"] == "zabonomuz" &&
        pathId(row["uid"]) && pathId(row["appId"]) && pathId(row["installId"]) &&
        (row["installId"] as String).length >= 8 && row["platform"] in listOf("android", "ios") &&
        uuid(row["authorityGeneration"]) && uuid(row["grantId"]) && uuid(row["challengeId"]) &&
        row["grantId"] != row["challengeId"] &&
        (row["mountKeyThumbprint"] as? String)?.let(digest::matches) == true

    // All strings admitted by the exact tuple/grant schemas are restricted ASCII
    // without quote/backslash/control characters. Decimal Longs match JSON.stringify.
    private fun payload(domain: String, row: Map<*, *>, keys: List<String>): ByteArray =
        (listOf("\"$domain\"") + keys.map { key ->
            when (val value = row[key]) {
                is String -> "\"$value\""
                is Long -> value.toString()
                else -> error("invalid field")
            }
        }).joinToString(",", "[", "]").toByteArray(Charsets.UTF_8)

    internal fun challenge(tuple: Map<*, *>): ByteArray? =
        tuple.takeIf { exact(it, tupleKeys) && validTuple(it) }?.let { payload(CHALLENGE_DOMAIN, it, tupleKeys) }

    internal fun androidBindingMatches(tuple: Map<*, *>, binding: Binding): Boolean =
        binding.valid() && exact(tuple, tupleKeys) && validTuple(tuple) && tuple["platform"] == "android" &&
            tuple["uid"] == binding.uid && tuple["appId"] == binding.appId && tuple["installId"] == binding.installId &&
            tuple["authorityGeneration"] == binding.generation

    internal fun sha256(raw: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(raw).joinToString("") {
        "%02x".format(it.toInt() and 255)
    }
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    internal fun encode(raw: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
    private fun decode(encoded: String, min: Int, max: Int): ByteArray? {
        if (encoded.length > ((max * 4 + 2) / 3) || !b64.matches(encoded)) return null
        return runCatching { Base64.getUrlDecoder().decode(encoded) }.getOrNull()?.takeIf {
            it.size in min..max && encode(it) == encoded
        }
    }

    internal fun publicKey(encoded: String): PublicKey? {
        val raw = decode(encoded, 91, 91) ?: return null
        if (!raw.copyOfRange(0, spkiPrefix.size).contentEquals(spkiPrefix)) return null
        return runCatching { KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(raw)) }.getOrNull()
            ?.takeIf { it.algorithm == "EC" && it.encoded.contentEquals(raw) }
    }
    internal fun thumbprint(encoded: String): String? = publicKey(encoded)?.let { sha256(it.encoded) }

    internal fun signatureBytes(encoded: String): ByteArray? {
        val raw = decode(encoded, 8, 72) ?: return null
        fun u(index: Int) = raw[index].toInt() and 255
        if (u(0) != 0x30 || u(1) != raw.size - 2) return null
        var i = 2
        repeat(2) {
            if (i + 2 > raw.size || u(i++) != 2) return null
            val length = u(i++)
            if (length !in 1..33 || i + length > raw.size || u(i) >= 128 ||
                (length > 1 && u(i) == 0 && u(i + 1) < 128)) return null
            val n = BigInteger(1, raw.copyOfRange(i, i + length))
            if (n.signum() <= 0 || n >= order) return null
            i += length
        }
        return raw.takeIf { i == raw.size }
    }

    internal fun verify(payload: ByteArray, publicSpki: String, signature: String): Boolean {
        val pk = publicKey(publicSpki) ?: return false
        val sig = signatureBytes(signature) ?: return false
        return runCatching { Signature.getInstance("SHA256withECDSA").run {
            initVerify(pk); update(payload); verify(sig)
        } }.getOrDefault(false)
    }

    internal fun verifyMount(tuple: Map<*, *>, mountSpki: String, signature: String): Boolean {
        val message = challenge(tuple) ?: return false
        return thumbprint(mountSpki) == tuple["mountKeyThumbprint"] && verify(message, mountSpki, signature)
    }

    /** Independent trust input required: never take serverSpki from untrusted signed JSON. */
    internal fun verifyGrant(signed: Map<*, *>, expectedTuple: Map<*, *>, expectedConsentRevision: String,
        nowMs: Long, trustedServerSpki: String, mountSpki: String, mountSignature: String): Boolean {
        if (!exact(signed, listOf("grant", "signature")) || challenge(expectedTuple) == null || !pathId(expectedConsentRevision)) return false
        val row = signed["grant"] as? Map<*, *> ?: return false
        val signature = signed["signature"] as? String ?: return false
        if (!exact(row, grantKeys) || !validTuple(row) || tupleKeys.any { row[it] != expectedTuple[it] } ||
            !uuid(row["pairingId"]) || setOf(row["pairingId"], row["grantId"], row["challengeId"]).size != 3 ||
            !uuid(row["pilotApprovalReceiptId"]) || !uuid(row["participationConsentReceiptId"]) ||
            row["participationConsentRevision"] != expectedConsentRevision ||
            !time(row["issuedAtMs"]) || !time(row["expiresAtMs"]) || !time(nowMs)) return false
        val issued = row["issuedAtMs"] as Long
        val expires = row["expiresAtMs"] as Long
        if (expires <= issued || expires - issued > TTL_MS || nowMs < issued || nowMs >= expires) return false
        return verifyMount(expectedTuple, mountSpki, mountSignature) &&
            verify(payload(GRANT_DOMAIN, row, grantKeys), trustedServerSpki, signature)
    }
}
