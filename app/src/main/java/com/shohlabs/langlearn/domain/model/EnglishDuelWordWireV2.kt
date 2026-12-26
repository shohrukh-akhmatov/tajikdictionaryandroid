package com.shohlabs.langlearn.domain.model

/** Local-only result; numeric identity never enters the word-v2 payload. */
internal data class VerifiedEnglishDuelWord(
    val word: String,
    val lemmaEntryId: Long,
    val formId: String,
    val nextLetter: String,
)

/**
 * Held adapter for negotiated word-v2 rooms. A trusted room/event gate must
 * establish immutable protocol, exact match, generation, participant, turn,
 * current lexicon and revocation lease before calling. Never select V2 from an
 * event alone or retry a V2 operation with a V1/text RPC.
 *
 * No network access here. Existing V1 transport, offline practice, clock and
 * receipt handling are intentionally unchanged until the authoritative provider
 * and event projection are mounted and independently verified.
 */
internal object EnglishDuelWordWireV2 {
    const val PROTOCOL = "en-word-v2"
    const val MAX_WORD_LENGTH = 64
    const val MAX_TURN_SEQ = 65_536

    /** Legacy parsers must reject negotiation markers even if their values are null. */
    internal fun hasWordV2WireMarker(containsField: (String) -> Boolean): Boolean =
        containsField("wp") || containsField("wordProtocol") || containsField("word")
    private val generationSyntax =
        Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")
    private val matchSyntax = Regex("[A-Za-z0-9_:-]{1,128}")
    private val metadataSyntax = Regex("[A-Za-z0-9._:-]{1,128}")
    private val eventKeys = setOf("g", "r", "n", "p", "s", "op", "ts", "wordProtocol", "word")
    private const val MAX_SAFE = 9_007_199_254_740_991L

    private fun exactUInt(value: Any?, max: Long = MAX_SAFE): Long? {
        val number = value as? Number ?: return null
        val d = number.toDouble()
        return d.takeIf { it.isFinite() && it >= 0 && it <= max.toDouble() && it == it.toLong().toDouble() }?.toLong()
    }

    internal fun isCanonicalWord(word: String): Boolean =
        word.length in 2..MAX_WORD_LENGTH && word.all { it in 'a'..'z' }

    private fun qualified(
        protocol: String?,
        engine: DuelWordEngine,
        lexiconVersion: String,
        revokedFormIds: Set<String>?,
    ): Boolean = protocol == PROTOCOL && revokedFormIds != null &&
        lexiconVersion.isNotBlank() && lexiconVersion == engine.lexiconVersion &&
        metadataSyntax.matches(lexiconVersion) && engine.supportsLanguage("en")

    /** One complete submit body; no IDs, raw draft, display label or score. */
    internal fun prepareMove(
        negotiatedProtocol: String?,
        engine: DuelWordEngine,
        matchId: String,
        generation: String,
        lexiconVersion: String,
        expectedTurnSeq: Int,
        opId: String,
        rawCommittedInput: String,
        requiredLetter: String,
        usedLemmaIds: Set<Long>,
        minLength: Int,
        topicFilter: String,
        freshRevokedFormIds: Set<String>?,
    ): Map<String, Any>? {
        if (!qualified(negotiatedProtocol, engine, lexiconVersion, freshRevokedFormIds) ||
            !matchSyntax.matches(matchId) || !generationSyntax.matches(generation) ||
            !metadataSyntax.matches(opId) || expectedTurnSeq !in 0..MAX_TURN_SEQ ||
            rawCommittedInput.length !in 2..MAX_WORD_LENGTH ||
            rawCommittedInput.any { it !in 'A'..'Z' && it !in 'a'..'z' }) return null
        val canonical = rawCommittedInput.lowercase(java.util.Locale.ROOT)
        val validated = engine.validateCanonicalEnglishWireWord(
            canonical, requiredLetter, usedLemmaIds, minLength, topicFilter,
            freshRevokedFormIds ?: return null,
        ) ?: return null
        return mapOf(
            "matchId" to matchId,
            "generation" to generation,
            "lexiconVersion" to lexiconVersion,
            "expectedTurnSeq" to expectedTurnSeq,
            "opId" to opId,
            "wordProtocol" to PROTOCOL,
            "word" to validated.word,
        )
    }

    /**
     * Verify the word portion of an already admitted authoritative event.
     * The caller must independently enforce exact envelope identity, revision,
     * participant, sequence and receipt/clock invariants, and only display this
     * locally reconstructed result after the entire event has been accepted.
     */
    internal fun verifyEventWord(
        negotiatedProtocol: String?,
        event: Map<String, Any?>,
        expectedGeneration: String,
        expectedEventRevision: Long,
        expectedEventSeq: Int,
        expectedMoverSlot: Int,
        engine: DuelWordEngine,
        lexiconVersion: String,
        requiredLetter: String,
        claimedNextLetter: String,
        usedLemmaIds: Set<Long>,
        minLength: Int,
        topicFilter: String,
        freshRevokedFormIds: Set<String>?,
    ): VerifiedEnglishDuelWord? {
        if (!qualified(negotiatedProtocol, engine, lexiconVersion, freshRevokedFormIds) ||
            event.keys != eventKeys || event["wordProtocol"] != PROTOCOL ||
            !generationSyntax.matches(expectedGeneration) || event["g"] != expectedGeneration ||
            expectedEventRevision !in 1..MAX_SAFE || expectedEventRevision <= expectedEventSeq.toLong() ||
            exactUInt(event["r"]) != expectedEventRevision ||
            expectedEventSeq !in 1..MAX_TURN_SEQ || exactUInt(event["s"], MAX_TURN_SEQ.toLong()) != expectedEventSeq.toLong() ||
            expectedMoverSlot !in 1..2 || exactUInt(event["p"], 2L) != expectedMoverSlot.toLong() ||
            (event["op"] as? String)?.let(metadataSyntax::matches) != true ||
            exactUInt(event["ts"]) == null || event["n"] != claimedNextLetter)
            return null
        val word = event["word"] as? String ?: return null
        val decoded = engine.validateCanonicalEnglishWireWord(
            word, requiredLetter, usedLemmaIds, minLength, topicFilter,
            freshRevokedFormIds ?: return null,
        ) ?: return null
        return decoded.takeIf { it.nextLetter == claimedNextLetter }
    }
}
