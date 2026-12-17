package com.shohlabs.langlearn.ui.today

import android.content.Context
import com.shohlabs.langlearn.data.grammar.GrammarRepository
import com.shohlabs.langlearn.data.reader.GradedReadersRepository
import com.shohlabs.langlearn.data.today.CandidateDelayedProbe
import com.shohlabs.langlearn.data.today.CandidateOpeningPrompts
import com.shohlabs.langlearn.data.today.CandidateSelfReview
import com.shohlabs.langlearn.data.today.CandidateSource
import com.shohlabs.langlearn.data.today.TodayCandidateDecoder
import com.shohlabs.langlearn.domain.model.DelayedTransfer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest

internal data class PrivateCandidateOpening(
    val lessonId: String,
    val title: String,
    val passage: String,
    val prompts: CandidateOpeningPrompts,
    val revision: String,
    val selfReview: CandidateSelfReview?,
    val delayedProbe: CandidateDelayedProbe? = null,
)

/** Source-reviewed Debug-only metadata, never decoded from the candidate itself. */
internal data class PrivateD7EditorialEvidence(
    val lessonId: String,
    val artifactSha256: String,
    val originalContextId: String,
    val unseenContextId: String,
    val exactProbe: CandidateDelayedProbe,
    val reviewEvidenceSha256: String,
    val sameSkillConfirmed: Boolean,
    val unseenConfirmed: Boolean,
)

// The private packet and wording permission are not independently reviewed D7 evidence.
// Only an explicit, source-reviewed record for the exact artifact may populate this catalogue.
private val trustedPrivateD7EditorialEvidence = emptyList<PrivateD7EditorialEvidence>()
private val privateReviewSha256 = Regex("[a-f0-9]{64}")

internal fun admitPrivateD7Probe(
    scope: DelayedTransfer.Scope,
    originalContextId: String,
    decoded: CandidateDelayedProbe?,
    trustedEvidence: List<PrivateD7EditorialEvidence> = trustedPrivateD7EditorialEvidence,
): DelayedTransfer.VettedProbe? {
    if (decoded == null || decoded.delayDays != 7L || !privateReviewSha256.matches(scope.revision)) return null
    val record = trustedEvidence.singleOrNull {
        it.lessonId == scope.requestId && it.artifactSha256 == scope.revision &&
            it.originalContextId == originalContextId && it.exactProbe == decoded
    } ?: return null
    val reviewed = record.sameSkillConfirmed && record.unseenConfirmed &&
        privateReviewSha256.matches(record.reviewEvidenceSha256)
    if (!reviewed || record.unseenContextId == originalContextId ||
        record.unseenContextId.isBlank() || record.unseenContextId.any(Char::isWhitespace)
    ) return null
    // The current stored record has no separate conditions field. Bind its exact conditions and
    // review identity into a versioned probe ID so pre-attestation records cannot match.
    val binding = MessageDigest.getInstance("SHA-256")
        .digest((record.reviewEvidenceSha256 + "\n" + decoded.conditions).toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    val boundId = "${record.unseenContextId}:editorial-v1:$binding"
    if (boundId == originalContextId) return null
    return DelayedTransfer.VettedProbe(
        scope = scope,
        unseenContextId = boundId,
        prompt = decoded.prompt,
        sameSkillAndUnseenReviewed = reviewed,
    )
}

private const val LESSON_ID = "zt07.en.a2.request.v1"
private const val STORY_ID = "a2_08"
private const val GRAMMAR_UNIT = "A1-U07"
private const val GRAMMAR_ITEM = "A1-U07-T03-P2-03"
// The two DEV-04 inputs approved together at private acceptance commit 226f660.
private const val CANDIDATE_SHA256 = "b51feffc2911eb4e9e7eb2d67995bc6f352e380f975687321c04a5f6dc18e476"
private const val READER_SHA256 = "f17f158939347b0eba7a1e9d1b72f2d79890a5e5d41a1cb2e53bfd505884364d"
private const val MAX_CANDIDATE_BYTES = 32_768
private const val MAX_READER_BYTES = 2_097_152

/** Only looks at the explicitly staged Debug asset; ships no private fixture or route. */
internal suspend fun loadPrivateCandidateOpening(context: Context): PrivateCandidateOpening? =
    withContext(Dispatchers.IO) {
        try {
            val candidateBytes = context.assets.open(TodayCandidateDecoder.ASSET_NAME).use {
                it.readPrivatePreviewVerified(MAX_CANDIDATE_BYTES, CANDIDATE_SHA256)
            } ?: return@withContext null
            val readerBytes = context.assets.open("graded_readers.json").use {
                it.readPrivatePreviewVerified(MAX_READER_BYTES, READER_SHA256)
            } ?: return@withContext null
            val json = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(candidateBytes)).toString()
            val readerJson = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(readerBytes)).toString()
            val story = GradedReadersRepository.parse(readerJson)
                .singleOrNull { it.id == STORY_ID }
                ?.takeIf { it.level == "A2" && it.title.isNotBlank() && it.text.isNotBlank() }
                ?: return@withContext null
            val unit = GrammarRepository.fromAssets(context).loadUnit(GRAMMAR_UNIT)
                ?: return@withContext null
            val grammar = unit.topics.flatMap { it.practice }.flatMap { it.items }
                .singleOrNull { it.id == GRAMMAR_ITEM } ?: return@withContext null
            val source = CandidateSource(
                LESSON_ID, story.id, grammar.id, story.questions.map { it.id },
            )
            val candidate = TodayCandidateDecoder.decode(json, source) ?: return@withContext null
            val delayedProbe = TodayCandidateDecoder.decodeDelayedProbe(json, source)
            PrivateCandidateOpening(
                candidate.lessonId,
                story.title,
                story.text,
                candidate.opening,
                CANDIDATE_SHA256,
                candidate.selfReview,
                delayedProbe,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
    }
