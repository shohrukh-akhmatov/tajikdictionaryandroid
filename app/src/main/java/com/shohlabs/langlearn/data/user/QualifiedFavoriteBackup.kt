package com.shohlabs.langlearn.data.user

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction

/**
 * Proposed qualified-favorite operation envelope, not the active backup format.
 * The outer version deliberately exceeds the legacy Android full backup version.
 * Never feed this to an old import/export path or turn its plan into a mutation
 * without separately verified owner/store/row admission and durable acknowledgement.
 */
internal object QualifiedFavoriteBackup {
    const val FORMAT = "jahon-qualified-favorite-operations"
    const val VERSION = 3
    const val QUALIFIED_VERSION = 2
    const val MAX_BYTES = 5_000_000
    const val MAX_OPERATIONS = 4_096
    const val MAX_LEGACY = 1_024
    const val MAX_TEXT_BYTES = 65_536
    private const val SAFE_INTEGER = 9_007_199_254_740_991L
    private val uuid = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private val sha = Regex("[0-9a-f]{64}")
    private val decimal = Regex("0|[1-9][0-9]{0,15}")
    private val languages = setOf("tg", "ru", "en", "uz")

    data class Identity(val packageSha256: String, val entryId: Long, val rowFingerprint: String)
    data class Snapshot(
        val lang: String, val headword: String, val preview: String, val previewTarget: String,
        val addedAtMs: Long,
    )
    enum class Kind(val wire: String) { SAVE("save"), DELETE("delete") }
    data class Operation(
        val operationId: String, val parentOperationId: String?, val kind: Kind,
        val identity: Identity, val snapshot: Snapshot, val occurredAtMs: Long,
    )
    data class Envelope(
        val learnerIncarnation: String,
        val operations: List<Operation>,
        // Exact opaque legacy strings. Never interpret these as numeric deletion authority.
        val legacyUnresolved: List<String>,
    )

    // These are requirements on a future *actual* local-store reader, not proofs
    // supplied by the wire. An unqualified legacy row or marker is Unresolved.
    sealed interface LocalEvidence {
        data object ProvenEmpty : LocalEvidence
        data object Unresolved : LocalEvidence
        data class KnownTip(val operationId: String, val liveSnapshot: Snapshot?) : LocalEvidence
    }
    enum class Outcome { NO_CHANGE, PROPOSE_DESCENDANT, UNRESOLVED }
    enum class Conflict {
        INVALID, WRONG_LEARNER, LEGACY_UNRESOLVED, DIFFERENT_IDENTITY,
        COLLIDING_OPERATION, MISSING_PARENT, DIVERGENT, LOCAL_EVIDENCE,
    }
    data class Plan(
        val outcome: Outcome,
        val reason: Conflict? = null,
        // Only an exact target identity's full validated chain, root first.
        val proposedChain: List<Operation> = emptyList(),
    )

    private fun reject(): Nothing = throw IllegalArgumentException("Invalid qualified favorite envelope")
    private fun validUuid(value: String) = uuid.matches(value)
    private fun validIdentity(value: Identity) = sha.matches(value.packageSha256) &&
        value.entryId in 1L..SAFE_INTEGER && sha.matches(value.rowFingerprint)
    private fun strictBytes(value: String): ByteArray = try {
        val encoded = Charsets.UTF_8.newEncoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .encode(CharBuffer.wrap(value))
        ByteArray(encoded.remaining()).also { encoded.get(it) }
    } catch (_: java.nio.charset.CharacterCodingException) { reject() }
    // Shared explicit Unicode White_Space set, never locale/runtime normalization.
    // All 25 codepoints are BMP; strict UTF-8 encoding separately rejects malformed UTF-16.
    private fun isWhitespace(ch: Char): Boolean = when (ch.code) {
        in 0x0009..0x000D, 0x0020, 0x0085, 0x00A0, 0x1680, in 0x2000..0x200A,
        0x2028, 0x2029, 0x202F, 0x205F, 0x3000 -> true
        else -> false
    }
    private fun requiredText(value: String): Boolean =
        '\u0000' !in value && strictBytes(value).size <= MAX_TEXT_BYTES &&
            value.any { !isWhitespace(it) }
    private fun validSnapshot(value: Snapshot) = value.lang in languages && value.previewTarget in languages &&
        value.lang != value.previewTarget && requiredText(value.headword) && requiredText(value.preview) &&
        value.addedAtMs in 0L..SAFE_INTEGER
    private fun decimalLong(raw: String): Long =
        raw.takeIf(decimal::matches)?.toLongOrNull()?.takeIf { it in 0L..SAFE_INTEGER } ?: reject()

    /** Validate known graph edges even when a missing parent must remain unresolved. */
    private fun checkedOperations(operations: List<Operation>): Map<String, Operation> {
        if (operations.size > MAX_OPERATIONS) reject()
        val byId = LinkedHashMap<String, Operation>()
        for (op in operations) {
            if (!validUuid(op.operationId) || op.parentOperationId?.let(::validUuid) == false ||
                op.parentOperationId == op.operationId || !validIdentity(op.identity) ||
                !validSnapshot(op.snapshot) || op.occurredAtMs !in 0..SAFE_INTEGER ||
                byId.put(op.operationId, op) != null
            ) reject()
        }
        for (op in operations) {
            val parent = op.parentOperationId?.let(byId::get)
            if (op.parentOperationId == null && op.kind != Kind.SAVE) reject()
            if (parent != null && (parent.identity != op.identity || parent.kind == op.kind ||
                    (op.kind == Kind.DELETE && parent.snapshot != op.snapshot))) reject()
        }
        // Linear-time graph walk: avoid recursion and attacker-controlled depth.
        val complete = HashSet<String>()
        for (start in operations) {
            val path = HashSet<String>()
            var cursor: Operation? = start
            while (cursor != null && cursor.operationId !in complete) {
                if (!path.add(cursor.operationId)) reject()
                cursor = cursor.parentOperationId?.let(byId::get)
            }
            complete.addAll(path)
        }
        return byId
    }

    private fun validate(envelope: Envelope) {
        if (!validUuid(envelope.learnerIncarnation) || envelope.legacyUnresolved.size > MAX_LEGACY ||
            envelope.legacyUnresolved.any { '\u0000' in it || strictBytes(it).size > MAX_TEXT_BYTES || it.isEmpty() }
        ) reject()
        checkedOperations(envelope.operations)
    }

    /** No downgrade: strict UTF-8, complete input, exact fields, duplicate-key rejection. */
    fun decode(bytes: ByteArray): Envelope {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) reject()
        val raw = try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: java.nio.charset.CharacterCodingException) { reject() }
        val root = Reader(raw).document().obj("format", "version", "qualifiedFavoriteVersion",
            "learnerIncarnation", "operations", "legacyUnresolved")
        if (root.string("format") != FORMAT || root["version"] != NumberToken(VERSION.toString()) ||
            root["qualifiedFavoriteVersion"] != NumberToken(QUALIFIED_VERSION.toString())) reject()
        val ops = root.list("operations")
        val legacy = root.list("legacyUnresolved")
        if (ops.size > MAX_OPERATIONS || legacy.size > MAX_LEGACY) reject()
        val envelope = Envelope(root.string("learnerIncarnation"), ops.map { rawOp ->
            val op = rawOp.obj("operationId", "parentOperationId", "kind", "identity", "snapshot", "occurredAtMs")
            val ident = op["identity"].obj("packageSha256", "entryId", "rowFingerprint")
            val snap = op["snapshot"].obj("lang", "headword", "preview", "previewTarget", "addedAtMs")
            Operation(op.string("operationId"), op["parentOperationId"]?.let { it as? String ?: reject() },
                Kind.entries.firstOrNull { it.wire == op.string("kind") } ?: reject(),
                Identity(ident.string("packageSha256"), decimalLong(ident.string("entryId")), ident.string("rowFingerprint")),
                Snapshot(snap.string("lang"), snap.string("headword"), snap.string("preview"),
                    snap.string("previewTarget"), decimalLong(snap.string("addedAtMs"))),
                decimalLong(op.string("occurredAtMs")))
        }, legacy.map { it as? String ?: reject() })
        validate(envelope)
        return envelope
    }

    /** Preserve operation order and exact legacy strings; the parent graph, not time, decides lineage. */
    fun encode(envelope: Envelope): ByteArray {
        validate(envelope)
        val out = buildString {
            append("{\"format\":").quoted(FORMAT)
            append(",\"version\":").append(VERSION).append(",\"qualifiedFavoriteVersion\":").append(QUALIFIED_VERSION)
            append(",\"learnerIncarnation\":").quoted(envelope.learnerIncarnation)
            append(",\"operations\":[")
            envelope.operations.forEachIndexed { idx, op ->
                if (idx > 0) append(',')
                append("{\"operationId\":").quoted(op.operationId).append(",\"parentOperationId\":")
                if (op.parentOperationId == null) append("null") else quoted(op.parentOperationId)
                append(",\"kind\":").quoted(op.kind.wire)
                append(",\"identity\":{\"packageSha256\":").quoted(op.identity.packageSha256)
                append(",\"entryId\":").quoted(op.identity.entryId.toString())
                append(",\"rowFingerprint\":").quoted(op.identity.rowFingerprint).append('}')
                append(",\"snapshot\":{\"lang\":").quoted(op.snapshot.lang)
                append(",\"headword\":").quoted(op.snapshot.headword)
                append(",\"preview\":").quoted(op.snapshot.preview)
                append(",\"previewTarget\":").quoted(op.snapshot.previewTarget)
                append(",\"addedAtMs\":").quoted(op.snapshot.addedAtMs.toString()).append('}')
                append(",\"occurredAtMs\":").quoted(op.occurredAtMs.toString()).append('}')
                if (length > MAX_BYTES) reject()
            }
            append("],\"legacyUnresolved\":[")
            envelope.legacyUnresolved.forEachIndexed { idx, value ->
                if (idx > 0) append(',')
                quoted(value)
                if (length > MAX_BYTES) reject()
            }
            append("]}")
        }
        return strictBytes(out).also { if (it.size > MAX_BYTES) reject() }
    }

    /**
     * Pure one-identity proposal. The caller retains BOTH original envelopes in
     * all cases; no history, unknown marker or competing branch may be discarded.
     * currentIdentity must come from a fresh authentic same-package proof, and
     * localEvidence from the actual original registered learner store.
     */
    fun planFor(
        local: Envelope, incoming: Envelope, expectedLearner: String, currentIdentity: Identity,
        localEvidence: LocalEvidence,
    ): Plan {
        fun hold(reason: Conflict) = Plan(Outcome.UNRESOLVED, reason)
        // Enforce total encoded byte bounds even on typed in-memory envelopes,
        // before reporting legacy/owner/conflict state. Do not drop retained history.
        try { encode(local); encode(incoming) } catch (_: Exception) { return hold(Conflict.INVALID) }
        if (!validIdentity(currentIdentity) || !validUuid(expectedLearner)) return hold(Conflict.INVALID)
        if (local.learnerIncarnation != expectedLearner || incoming.learnerIncarnation != expectedLearner)
            return hold(Conflict.WRONG_LEARNER)
        if (local.legacyUnresolved.isNotEmpty() || incoming.legacyUnresolved.isNotEmpty())
            return hold(Conflict.LEGACY_UNRESOLVED)
        // An equal numeric ID is not identity across package or relation revision.
        if ((local.operations + incoming.operations).any {
                it.identity.entryId == currentIdentity.entryId && it.identity != currentIdentity
            }) return hold(Conflict.DIFFERENT_IDENTITY)
        val union = LinkedHashMap<String, Operation>()
        for (op in local.operations + incoming.operations) {
            val earlier = union[op.operationId]
            if (earlier != null && earlier != op) return hold(Conflict.COLLIDING_OPERATION)
            union[op.operationId] = op
        }
        // Never drop history to satisfy the bound.
        try { encode(local.copy(operations = union.values.toList())) }
        catch (_: IllegalArgumentException) { return hold(Conflict.INVALID) }
        val localOps = local.operations.filter { it.identity == currentIdentity }
        val target = union.values.filter { it.identity == currentIdentity }
        if (localEvidence == LocalEvidence.Unresolved) return hold(Conflict.LOCAL_EVIDENCE)
        if (target.isEmpty()) return if (localEvidence == LocalEvidence.ProvenEmpty) Plan(Outcome.NO_CHANGE)
            else hold(Conflict.LOCAL_EVIDENCE)

        fun chain(ops: List<Operation>): Pair<Conflict?, List<Operation>> {
            val byId = ops.associateBy { it.operationId }
            if (ops.any { it.parentOperationId != null && it.parentOperationId !in byId })
                return Conflict.MISSING_PARENT to emptyList()
            val parents = ops.mapNotNull { it.parentOperationId }.toSet()
            val tips = ops.filter { it.operationId !in parents }
            if (tips.size != 1) return Conflict.DIVERGENT to emptyList()
            val reversed = mutableListOf<Operation>()
            var current: Operation? = tips.single()
            while (current != null) {
                reversed += current
                current = current.parentOperationId?.let(byId::get)
            }
            if (reversed.size != ops.size) return Conflict.DIVERGENT to emptyList()
            return null to reversed.asReversed().toList()
        }
        val localChain = if (localOps.isEmpty()) emptyList() else {
            val (error, steps) = chain(localOps)
            if (error != null) return hold(error)
            steps
        }
        val localTip = localChain.lastOrNull()
        when (localEvidence) {
            LocalEvidence.Unresolved -> return hold(Conflict.LOCAL_EVIDENCE)
            LocalEvidence.ProvenEmpty -> if (localTip != null) return hold(Conflict.LOCAL_EVIDENCE)
            is LocalEvidence.KnownTip -> if (localTip == null || localTip.operationId != localEvidence.operationId ||
                localEvidence.liveSnapshot != (if (localTip.kind == Kind.SAVE) localTip.snapshot else null))
                return hold(Conflict.LOCAL_EVIDENCE)
        }
        val (error, steps) = chain(target)
        if (error != null) return hold(error)
        if (steps.take(localChain.size) != localChain) return hold(Conflict.DIVERGENT)
        // Exact replay or an incoming known ancestor: no row operation.
        if (steps.size == localChain.size) return Plan(Outcome.NO_CHANGE)
        return Plan(Outcome.PROPOSE_DESCENDANT, proposedChain = steps)
    }

    private fun StringBuilder.quoted(value: String): StringBuilder {
        append('"')
        for (ch in value) when (ch) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            in '\u0000'..'\u001f' -> append("\\u").append(ch.code.toString(16).padStart(4, '0'))
            else -> append(ch)
        }
        return append('"')
    }

    private data class NumberToken(val raw: String)
    @Suppress("UNCHECKED_CAST")
    private fun Any?.obj(vararg keys: String): Map<String, Any?> =
        (this as? Map<String, Any?>)?.takeIf { it.keys == keys.toSet() } ?: reject()
    private fun Map<String, Any?>.string(key: String): String = this[key] as? String ?: reject()
    private fun Map<String, Any?>.list(key: String): List<*> = this[key] as? List<*> ?: reject()

    // Dedicated closed JSON subset: no permissive legacy parser, duplicate keys,
    // unescaped controls, invalid Unicode, trailing values, or float coercions.
    private class Reader(private val raw: String) {
        private var i = 0
        fun document(): Any? {
            val value = value(0)
            ws()
            if (i != raw.length) reject()
            return value
        }
        private fun ws() { while (i < raw.length && raw[i] in " \t\r\n") i++ }
        private fun take(c: Char): Boolean { ws(); return if (i < raw.length && raw[i] == c) { i++; true } else false }
        private fun need(c: Char) { if (!take(c)) reject() }
        private fun value(depth: Int): Any? {
            if (depth > 8) reject()
            ws()
            if (i >= raw.length) reject()
            return when (raw[i]) {
                '"' -> string()
                '{' -> {
                    i++
                    val map = LinkedHashMap<String, Any?>()
                    if (!take('}')) {
                        do {
                            val key = string()
                            if (key in map || map.size >= 16) reject()
                            need(':'); map[key] = value(depth + 1)
                        } while (take(','))
                        need('}')
                    }
                    map
                }
                '[' -> {
                    i++
                    val list = mutableListOf<Any?>()
                    if (!take(']')) {
                        do {
                            if (list.size >= MAX_OPERATIONS) reject()
                            list.add(value(depth + 1))
                        } while (take(','))
                        need(']')
                    }
                    list
                }
                'n' -> { if (!raw.startsWith("null", i)) reject(); i += 4; null }
                '2', '3' -> NumberToken(raw[i++].toString())
                else -> reject()
            }
        }
        private fun string(): String {
            need('"')
            val out = StringBuilder()
            while (i < raw.length) {
                val c = raw[i++]
                when {
                    c == '"' -> {
                        val result = out.toString()
                        if (strictBytes(result).size > MAX_TEXT_BYTES) reject()
                        return result
                    }
                    c == '\\' -> {
                        if (i >= raw.length) reject()
                        when (val e = raw[i++]) {
                            '"', '\\', '/' -> out.append(e)
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000c')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (i + 4 > raw.length) reject()
                                val hex = raw.substring(i, i + 4)
                                if (hex.any { it !in "0123456789abcdefABCDEF" }) reject()
                                out.append(hex.toInt(16).toChar()); i += 4
                            }
                            else -> reject()
                        }
                    }
                    c < ' ' -> reject()
                    else -> out.append(c)
                }
                if (out.length > MAX_TEXT_BYTES) reject()
            }
            reject()
        }
    }
}
