package com.shohlabs.langlearn.ui.today

import android.content.Context
import com.shohlabs.langlearn.data.grammar.GrammarRepository
import com.shohlabs.langlearn.data.reader.GradedReadersRepository
import com.shohlabs.langlearn.data.today.CandidateOpeningPrompts
import com.shohlabs.langlearn.data.today.CandidateSource
import com.shohlabs.langlearn.data.today.TodayCandidateDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.MessageDigest
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

internal data class PrivateCandidateOpening(
    val title: String,
    val passage: String,
    val prompts: CandidateOpeningPrompts,
    val revision: String,
)

private const val LESSON_ID = "zt07.en.a2.request.v1"
private const val STORY_ID = "a2_08"
private const val GRAMMAR_UNIT = "A1-U07"
private const val GRAMMAR_ITEM = "A1-U07-T03-P2-03"
private const val MAX_BYTES = 32_768

/** Only looks at the explicitly staged Debug asset; ships no private fixture or route. */
internal suspend fun loadPrivateCandidateOpening(context: Context): PrivateCandidateOpening? =
    withContext(Dispatchers.IO) {
        try {
            val json = context.assets.open(TodayCandidateDecoder.ASSET_NAME).use { stream ->
                val result = ByteArrayOutputStream()
                val buffer = ByteArray(1024)
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    if (result.size() + count > MAX_BYTES) return@withContext null
                    result.write(buffer, 0, count)
                }
                Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(result.toByteArray())).toString()
            }
            val story = GradedReadersRepository.fromAssets(context).loadStories()
                .singleOrNull { it.id == STORY_ID }
                ?.takeIf { it.level == "A2" && it.title.isNotBlank() && it.text.isNotBlank() }
                ?: return@withContext null
            val unit = GrammarRepository.fromAssets(context).loadUnit(GRAMMAR_UNIT)
                ?: return@withContext null
            val grammar = unit.topics.flatMap { it.practice }.flatMap { it.items }
                .singleOrNull { it.id == GRAMMAR_ITEM } ?: return@withContext null
            val candidate = TodayCandidateDecoder.decode(json, CandidateSource(
                LESSON_ID, story.id, grammar.id, story.questions.map { it.id },
            )) ?: return@withContext null
            val revision = MessageDigest.getInstance("SHA-256").digest(json.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            PrivateCandidateOpening(story.title, story.text, candidate.opening, revision)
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
