package com.shohlabs.langlearn.ui.today

import android.content.Context
import com.shohlabs.langlearn.data.grammar.GrammarRepository
import com.shohlabs.langlearn.data.reader.GradedReadersRepository
import com.shohlabs.langlearn.data.today.CandidateDelayedProbe
import com.shohlabs.langlearn.data.today.CandidateOpeningPrompts
import com.shohlabs.langlearn.data.today.CandidateSelfReview
import com.shohlabs.langlearn.data.today.CandidateSource
import com.shohlabs.langlearn.data.today.TodayCandidateDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.ByteBuffer

internal data class PrivateCandidateOpening(
    val lessonId: String,
    val title: String,
    val passage: String,
    val prompts: CandidateOpeningPrompts,
    val revision: String,
    val selfReview: CandidateSelfReview?,
    val delayedProbe: CandidateDelayedProbe? = null,
)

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
