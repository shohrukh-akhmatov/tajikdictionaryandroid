package com.shohlabs.langlearn.ui.grammar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.dictionary.QualifiedDictionaryEntryProof
import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.SearchResult
import com.shohlabs.langlearn.ui.components.AppCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

internal sealed interface MdBlock {
    data class Heading(val text: String) : MdBlock
    data class Quote(val lines: List<String>) : MdBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>) : MdBlock
    data class Bullet(val raw: String, val isCcq: Boolean = false) : MdBlock
    data class NoticingQuestion(val number: Int, val question: String, val answer: String) : MdBlock
    data class NumberedItem(val number: Int, val raw: String) : MdBlock
    data class Paragraph(val text: String) : MdBlock
    data object Divider : MdBlock
}

private val NUMBERED_ITEM_RE = Regex("^(\\d+)\\.\\s+(.+)$")
private val HORIZONTAL_RULE_RE = Regex("^([-*_])\\1{2,}$")
private val INLINE_MD_MARKERS_RE = Regex("(\\*\\*|\\*|`)")

internal data class GrammarTableLayout(
    val columnWidthsDp: List<Float>,
    val totalWidthDp: Float,
    val scrollable: Boolean,
)

/**
 * Pure JVM-testable column sizing for [GrammarTableCard].
 * Narrow tables (2–3 cols) stretch proportionally to fill 100% of the card
 * width with zero trailing blank gap; wider tables scroll smoothly with
 * content-proportional widths.
 */
internal fun computeGrammarTableLayout(
    headers: List<String>,
    rows: List<List<String>>,
    availableWidthDp: Float,
): GrammarTableLayout {
    if (headers.isEmpty()) return GrammarTableLayout(emptyList(), 0f, false)
    val innerWidth = (availableWidthDp - 2f).coerceAtLeast(120f)
    val naturalWidths = headers.indices.map { col ->
        val headerChars = headers[col].replace(INLINE_MD_MARKERS_RE, "").trim().length
        val cellLengths = rows.map { row ->
            row.getOrElse(col) { "" }.replace(INLINE_MD_MARKERS_RE, "").trim().length
        }.sorted()
        val cellChars = if (cellLengths.isEmpty()) 0 else {
            cellLengths[((cellLengths.size - 1) * 9) / 10]
        }
        val chars = maxOf(headerChars, cellChars).coerceAtLeast(4)
        (chars * 7.2f + 22f).coerceIn(72f, 190f)
    }
    val naturalSum = naturalWidths.sum()
    return if (naturalSum <= innerWidth) {
        val scale = innerWidth / naturalSum.coerceAtLeast(1f)
        val scaled = naturalWidths.map { it * scale }
        GrammarTableLayout(
            columnWidthsDp = scaled,
            totalWidthDp = innerWidth,
            scrollable = false,
        )
    } else {
        GrammarTableLayout(
            columnWidthsDp = naturalWidths,
            totalWidthDp = naturalSum,
            scrollable = true,
        )
    }
}

internal fun isMistakeCalloutBullet(raw: String, prioritizeL1Notes: Boolean): Boolean =
    !prioritizeL1Notes && raw.contains("✗") && raw.contains("→")

private fun splitArrowPair(text: String): Pair<String, String>? {
    val arrow = when {
        text.contains("→") -> "→"
        text.contains("->") -> "->"
        else -> return null
    }
    val parts = text.split(arrow, limit = 2)
    val left = parts.getOrNull(0)?.trim().orEmpty()
    val right = parts.getOrNull(1)?.trim().orEmpty()
    return if (right.isNotEmpty()) left to right else null
}

private fun stripLeadingArrow(line: String): String? = when {
    line.startsWith("→") -> line.removePrefix("→").trim()
    line.startsWith("->") -> line.removePrefix("->").trim()
    else -> null
}

internal fun parseMarkdownBlocks(markdown: String): List<MdBlock> {
    val lines = markdown.replace("\r\n", "\n").lines()
    val blocks = ArrayList<MdBlock>()
    var i = 0
    while (i < lines.size) {
        val line = lines[i].trim()
        if (line.isEmpty()) {
            i++
            continue
        }
        if (HORIZONTAL_RULE_RE.matches(line)) {
            blocks.add(MdBlock.Divider)
            i++
            continue
        }
        if (line.startsWith("#")) {
            blocks.add(MdBlock.Heading(line.trimStart('#', ' ')))
            i++
            continue
        }
        if (line.startsWith(">")) {
            val quoteLines = ArrayList<String>()
            while (i < lines.size && lines[i].trim().startsWith(">")) {
                quoteLines.add(lines[i].trim().removePrefix(">").trim())
                i++
            }
            blocks.add(MdBlock.Quote(quoteLines))
            continue
        }
        if (line.startsWith("|") && i + 1 < lines.size && lines[i + 1].trim().startsWith("|") && lines[i + 1].contains("---")) {
            val headers = splitTableRow(line)
            i += 2
            val rows = ArrayList<List<String>>()
            while (i < lines.size && lines[i].trim().startsWith("|")) {
                rows.add(splitTableRow(lines[i].trim()))
                i++
            }
            blocks.add(MdBlock.Table(headers, rows))
            continue
        }
        if (line.startsWith("- ") || line.startsWith("* ")) {
            val raw = line.drop(2).trim()
            blocks.add(MdBlock.Bullet(raw, isCcq = raw.startsWith("CCQ:", ignoreCase = true)))
            i++
            continue
        }
        val numberedMatch = NUMBERED_ITEM_RE.matchEntire(line)
        if (numberedMatch != null) {
            val num = numberedMatch.groupValues[1].toIntOrNull() ?: 1
            val body = numberedMatch.groupValues[2].trim()
            val inlinePair = splitArrowPair(body)
            if (inlinePair != null) {
                blocks.add(MdBlock.NoticingQuestion(num, inlinePair.first, inlinePair.second))
                i++
                continue
            }
            var j = i + 1
            while (j < lines.size && lines[j].trim().isEmpty()) {
                j++
            }
            val nextArrow = if (j < lines.size) stripLeadingArrow(lines[j].trim()) else null
            if (!nextArrow.isNullOrEmpty()) {
                blocks.add(MdBlock.NoticingQuestion(num, body, nextArrow))
                i = j + 1
                continue
            }
            blocks.add(MdBlock.NumberedItem(num, body))
            i++
            continue
        }
        val para = StringBuilder(line)
        i++
        while (i < lines.size) {
            val next = lines[i].trim()
            if (next.isEmpty() || HORIZONTAL_RULE_RE.matches(next) || next.startsWith("#") || next.startsWith(">") ||
                next.startsWith("|") || next.startsWith("- ") || next.startsWith("* ") ||
                NUMBERED_ITEM_RE.matches(next) || stripLeadingArrow(next) != null
            ) {
                break
            }
            para.append(' ').append(next)
            i++
        }
        blocks.add(MdBlock.Paragraph(para.toString()))
    }
    return blocks
}

private fun splitTableRow(line: String): List<String> =
    line.trim().trim('|').split('|').map { it.trim() }

@Composable
internal fun styledInlineMarkdown(raw: String): AnnotatedString {
    val clean = raw.replace("`", "")
    return buildAnnotatedString {
        var idx = 0
        while (idx < clean.length) {
            if (clean.startsWith("**", idx)) {
                val end = clean.indexOf("**", idx + 2)
                if (end > idx + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(clean.substring(idx + 2, end))
                    }
                    idx = end + 2
                    continue
                }
            }
            if (clean[idx] == '*') {
                val end = clean.indexOf('*', idx + 1)
                if (end > idx + 1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(clean.substring(idx + 1, end))
                    }
                    idx = end + 1
                    continue
                }
            }
            append(clean[idx])
            idx++
        }
    }
}

@Suppress("DEPRECATION")
@Composable
internal fun TappableProseText(
    markdownText: String,
    onWordTap: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val styled = styledInlineMarkdown(markdownText)
    if (onWordTap == null) {
        Text(text = styled, style = MaterialTheme.typography.bodyMedium, modifier = modifier)
        return
    }
    val annotated = remember(styled) {
        val rawText = styled.text
        buildAnnotatedString {
            append(styled)
            val wordRe = Regex("[\\p{L}’']{2,}")
            for (m in wordRe.findAll(rawText)) {
                addStringAnnotation(tag = "WORD", annotation = m.value, start = m.range.first, end = m.range.last + 1)
            }
        }
    }
    ClickableText(
        text = annotated,
        style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
        modifier = modifier,
        onClick = { offset ->
            annotated.getStringAnnotations(tag = "WORD", start = offset, end = offset)
                .firstOrNull()
                ?.let { onWordTap(it.item) }
        },
    )
}

@Composable
fun GrammarMarkdownSection(
    markdown: String,
    appLanguage: String = "en",
    prioritizeL1Notes: Boolean = false,
    onWordTap: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val rawBlocks = remember(markdown) { parseMarkdownBlocks(markdown) }
    val blocks = remember(rawBlocks, appLanguage, prioritizeL1Notes) {
        if (!prioritizeL1Notes) {
            rawBlocks
        } else {
            val priorityPrefix = when (appLanguage.lowercase()) {
                "tg" -> "Tajik"
                "ru" -> "Russian"
                "uz" -> "Uzbek"
                else -> ""
            }
            if (priorityPrefix.isEmpty()) {
                rawBlocks
            } else {
                val (preferred, others) = rawBlocks.partition {
                    it is MdBlock.Bullet && it.raw.contains(priorityPrefix, ignoreCase = true)
                }
                preferred + others
            }
        }
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (block in blocks) {
            when (block) {
                is MdBlock.Heading -> Text(
                    text = styledInlineMarkdown(block.text),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )

                is MdBlock.Divider -> HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    modifier = Modifier.padding(vertical = 4.dp),
                )

                is MdBlock.Quote -> Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.18f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.75f)),
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            block.lines.forEach { qLine ->
                                TappableProseText(markdownText = qLine, onWordTap = onWordTap)
                            }
                        }
                    }
                }

                is MdBlock.Table -> GrammarTableCard(block.headers, block.rows)

                is MdBlock.Bullet -> {
                    if (block.isCcq) {
                        CcqCard(raw = block.raw)
                    } else if (isMistakeCalloutBullet(block.raw, prioritizeL1Notes)) {
                        CommonMistakeRow(raw = block.raw)
                    } else {
                        val isPreferredL1 = prioritizeL1Notes && when (appLanguage.lowercase()) {
                            "tg" -> block.raw.contains("Tajik", ignoreCase = true)
                            "ru" -> block.raw.contains("Russian", ignoreCase = true)
                            "uz" -> block.raw.contains("Uzbek", ignoreCase = true)
                            else -> false
                        }
                        if (isPreferredL1) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text("•", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                    TappableProseText(
                                        markdownText = block.raw,
                                        onWordTap = onWordTap,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 2.dp, vertical = 1.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text("•", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                TappableProseText(
                                    markdownText = block.raw,
                                    onWordTap = onWordTap,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                is MdBlock.NoticingQuestion -> NoticingQuestionCard(
                    number = block.number,
                    question = block.question,
                    answer = block.answer,
                    onWordTap = onWordTap,
                )

                is MdBlock.NumberedItem -> Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp, vertical = 1.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "${block.number}.",
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    TappableProseText(
                        markdownText = block.raw,
                        onWordTap = onWordTap,
                        modifier = Modifier.weight(1f),
                    )
                }

                is MdBlock.Paragraph -> TappableProseText(markdownText = block.text, onWordTap = onWordTap)
            }
        }
    }
}

@Composable
private fun NoticingQuestionCard(
    number: Int,
    question: String,
    answer: String,
    onWordTap: ((String) -> Unit)? = null,
) {
    var revealed by remember(number, question, answer) { mutableStateOf(false) }

    Surface(
        onClick = { revealed = !revealed },
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = stringResource(R.string.grammar_noticing_title, number),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            TappableProseText(markdownText = question, onWordTap = onWordTap)
            Text(
                text = stringResource(
                    if (revealed) R.string.grammar_noticing_tap_to_hide else R.string.grammar_noticing_tap_to_check,
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (revealed && answer.isNotEmpty()) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                Text(
                    text = styledInlineMarkdown(answer),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun CcqCard(raw: String) {
    val parts = raw.removePrefix("CCQ:").trim().split("→", "->", limit = 2)
    val question = parts.getOrNull(0)?.trim().orEmpty()
    val answer = parts.getOrNull(1)?.trim().orEmpty()
    var revealed by remember(raw) { mutableStateOf(false) }

    Surface(
        onClick = { revealed = !revealed },
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(
                    if (revealed) R.string.grammar_ccq_tap_to_hide else R.string.grammar_ccq_tap_to_check,
                ),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.tertiary,
            )
            Text(text = styledInlineMarkdown(question), style = MaterialTheme.typography.bodyMedium)
            if (revealed && answer.isNotEmpty()) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    text = styledInlineMarkdown(answer),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun CommonMistakeRow(raw: String) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = styledInlineMarkdown(raw),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun GrammarTableCard(headers: List<String>, rows: List<List<String>>) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.fillMaxWidth(),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val layout = remember(headers, rows, maxWidth) {
                computeGrammarTableLayout(headers, rows, maxWidth.value)
            }
            val tableContent: @Composable () -> Unit = {
                Column(modifier = Modifier.width(layout.totalWidthDp.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        headers.forEachIndexed { colIdx, header ->
                            Text(
                                text = styledInlineMarkdown(header),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .width(layout.columnWidthsDp.getOrElse(colIdx) { 100f }.dp)
                                    .padding(horizontal = 10.dp),
                            )
                        }
                    }
                    rows.forEachIndexed { idx, row ->
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (idx % 2 == 1) MaterialTheme.colorScheme.surfaceContainerLow
                                    else MaterialTheme.colorScheme.surfaceContainerLowest,
                                )
                                .padding(vertical = 7.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            headers.indices.forEach { colIdx ->
                                Text(
                                    text = styledInlineMarkdown(row.getOrElse(colIdx) { "" }),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier
                                        .width(layout.columnWidthsDp.getOrElse(colIdx) { 100f }.dp)
                                        .padding(horizontal = 10.dp),
                                )
                            }
                        }
                    }
                }
            }
            if (layout.scrollable) {
                Box(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    tableContent()
                }
            } else {
                tableContent()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IpaChipRow(markdown: String, modifier: Modifier = Modifier) {
    val ipaTokens = remember(markdown) {
        Regex("/[^/\\s]{1,24}/").findAll(markdown).map { it.value }.distinct().toList()
    }
    if (ipaTokens.isEmpty()) return
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ipaTokens.forEach { ipa ->
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Text(
                    text = ipa,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

/** An exact user-opened modal, not a word string that can recur after dismissal. */
internal class GrammarLookupModal(
    val word: String,
    private val parentCurrentAtOpen: () -> Boolean = { false },
) {
    private val current = AtomicBoolean(true)
    fun isCurrent(): Boolean = current.get()
    /** The route/admission at the actual tap, not the later composable callback. */
    fun permitsParentWrite(): Boolean {
        if (!isCurrent()) return false
        if (!parentCurrentAtOpen()) revoke()
        return isCurrent()
    }
    fun revoke() { current.set(false) }
}

/** One write at a time. Closing/retiring the sheet cannot admit another write. */
internal class GrammarLookupSaveGate {
    private var active = true
    private var pending: Any? = null
    @Synchronized fun isActive(): Boolean = active
    @Synchronized fun begin(): Any? {
        if (!active || pending != null) return null
        return Any().also { pending = it }
    }
    @Synchronized fun permits(token: Any): Boolean = active && pending === token
    @Synchronized fun finish(token: Any) { if (pending === token) pending = null }
    @Synchronized fun revoke() { active = false; pending = null }
}

/** Capture the first observed durable dictionary origin exactly once. Loss or
 * replacement (including mode-away-and-back with a new epoch) retires this
 * modal's write authority rather than reminting from a later observation. */
internal class GrammarLookupOriginFence<T : Any> {
    private var captured: T? = null
    private var retired = false
    @Synchronized fun observe(current: T?): T? {
        if (retired) return null
        if (captured == null) captured = current
        else if (captured != current) retired = true
        return if (retired) null else captured
    }
    @Synchronized fun permits(current: T): Boolean = !retired && captured != null && captured == current
    @Synchronized fun isRetired(): Boolean = retired
    @Synchronized fun revoke() { retired = true }
}

/** Never map phrasal/suggested/stale hits through a reused numeric entry ID. */
internal fun grammarLookupProofMatches(
    hit: SearchResult,
    mode: DictionaryMode,
    entryId: Long,
    lang: String,
    headword: String,
    pos: String?,
    preview: String,
    previewTarget: Language,
    relationCount: Int,
): Boolean = hit.id > 0L && hit.id == entryId && hit.language in mode.languages &&
    hit.language.code == lang && hit.headword == headword && hit.pos?.code == pos && hit.preview == preview &&
    preview.isNotBlank() && previewTarget == mode.translationTarget(hit.language) && relationCount > 0

private data class GrammarLookupHit(val hit: SearchResult, val proof: QualifiedDictionaryEntryProof?)
private sealed interface GrammarLookupRead {
    data object Loading : GrammarLookupRead
    data object Failed : GrammarLookupRead
    data class Ready(val rows: List<GrammarLookupHit>, val sourceOrigin: DictionaryStudyOrigin?) : GrammarLookupRead
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InlineWordLookupSheet(
    modal: GrammarLookupModal,
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    studyMode: DictionaryMode,
    parentReceipt: LearnOwnerReceipt?,
    parentCurrent: () -> Boolean,
    onDismiss: () -> Unit,
) {
    val word = modal.word
    var retry by remember(modal, dictionary, studyMode) { mutableStateOf(Any()) }
    val origin by settings.dictionaryStudyOrigin.collectAsStateWithLifecycle(initialValue = null)
    val frame by settings.practicePresentation.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    // Freeze the exact parent receipt, mode, repository, presentation and
    // lifecycle at modal mount. Neither retry nor a new origin/owner can grant
    // write authority to this same visible (possibly old) lookup.
    val frozenReceipt = remember(modal) { parentReceipt }
    val frozenParentCurrent = remember(modal) { parentCurrent }
    val frozenMode = remember(modal) { studyMode }
    val frozenDictionary = remember(modal) { dictionary }
    val frozenFrame = remember(modal) { frame }
    val frozenLifecycle = remember(modal) { lifecycle }
    val saveGate = remember(modal) { GrammarLookupSaveGate() }
    val originFence = remember(modal) { GrammarLookupOriginFence<DictionaryStudyOrigin>() }
    var frozenOrigin by remember(modal) { mutableStateOf<DictionaryStudyOrigin?>(null) }
    val readOrigin = frozenOrigin
    var read by remember(modal, dictionary, studyMode, retry, readOrigin) {
        mutableStateOf<GrammarLookupRead>(GrammarLookupRead.Loading)
    }
    var saving by remember(saveGate) { mutableStateOf(false) }
    var saved by remember(saveGate) { mutableStateOf<Set<GrammarLookupHit>>(emptySet()) }
    var saveMessage by remember(saveGate) { mutableStateOf<Int?>(null) }
    var writeHeld by remember(modal) { mutableStateOf(false) }
    fun unchangedParent(): Boolean = modal.permitsParentWrite() && frozenReceipt != null &&
        parentReceipt === frozenReceipt && dictionary === frozenDictionary && studyMode == frozenMode &&
        lifecycle === frozenLifecycle && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
        frame === frozenFrame && settings.practicePresentation.value === frozenFrame &&
        frozenParentCurrent() && parentCurrent()
    fun retireWrites() {
        originFence.revoke()
        saveGate.revoke()
        writeHeld = true
    }
    SideEffect {
        if (saveGate.isActive()) {
            if (!unchangedParent()) {
                retireWrites()
            } else {
                val captured = originFence.observe(origin)
                if (originFence.isRetired() ||
                    (captured != null && (captured.owner != frozenReceipt?.settingsOwner ||
                        captured.dictionaryMode != frozenMode))) {
                    retireWrites()
                } else if (captured != null) {
                    frozenOrigin = captured
                }
            }
        }
    }
    DisposableEffect(saveGate, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP ||
                event == Lifecycle.Event.ON_DESTROY) {
                originFence.revoke()
                saveGate.revoke()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { originFence.revoke(); saveGate.revoke(); lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(modal, dictionary, studyMode, retry, readOrigin) {
        try {
            val hits = dictionary.search(word, studyMode, limit = 5).results.take(4)
            // Qualify exactly the displayed rows, while the package is current.
            // A later tap must use this retained proof, not re-resolve the ID.
            val rows = hits.map { hit ->
                val proof = if (hit.language in studyMode.languages) {
                    dictionary.qualifyCurrentEntry(hit.id, studyMode.translationTarget(hit.language))?.takeIf {
                        grammarLookupProofMatches(hit, studyMode, it.entry.id, it.entry.lang,
                            it.entry.headword, it.entry.pos, it.preview, it.previewTarget, it.partnerRelationCount)
                    }
                } else null
                GrammarLookupHit(hit, proof)
            }
            currentCoroutineContext().ensureActive()
            read = GrammarLookupRead.Ready(rows, readOrigin)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { read = GrammarLookupRead.Failed }
    }

    fun currentMount(): Boolean {
        val receipt = frozenReceipt ?: return false
        val expected = frozenOrigin ?: return false
        return unchangedParent() && origin == expected && originFence.permits(expected) &&
            expected.owner == receipt.settingsOwner && expected.dictionaryMode == frozenMode &&
            receipt.studyMode == frozenMode && frozenFrame.allows(receipt.settingsOwner) &&
            userData.isCurrentReaderLibraryMount(receipt, frozenFrame, receipt.mountedStore.witness)
    }

    fun saveRow(row: GrammarLookupHit, renderedRead: GrammarLookupRead.Ready) {
        val receipt = frozenReceipt ?: return
        val expected = frozenOrigin ?: return
        val proof = row.proof ?: return
        val renderedRetry = retry
        if (saving || writeHeld || !currentMount() || renderedRead.sourceOrigin != expected ||
            read !== renderedRead || row !in renderedRead.rows) return
        val token = saveGate.begin() ?: return
        saving = true
        saveMessage = null
        fun admit(): Boolean = saveGate.permits(token) && currentMount() &&
            retry === renderedRetry && read === renderedRead && row in renderedRead.rows
        scope.launch {
            try {
                if (!admit()) return@launch
                val hit = row.hit
                val outcome = userData.setFavoriteOwned(
                    receipt = receipt, origin = expected, entryId = hit.id, language = hit.language,
                    headword = hit.headword, preview = hit.preview, favorite = true,
                    proof = proof, admit = ::admit,
                )
                var published = false
                if (outcome == UserDataRepository.EntryDetailMutationOutcome.Committed) {
                    userData.withCurrentLearnOwnerReceipt(receipt, expected) {
                        if (admit()) {
                            saved = saved + row
                            published = true
                        }
                    }
                }
                if (!published && admit()) {
                    writeHeld = true
                    saveMessage = if (outcome == UserDataRepository.EntryDetailMutationOutcome.Denied)
                        R.string.grammar_lookup_save_unavailable else R.string.entry_save_unconfirmed
                    saveGate.revoke()
                }
            } catch (cancelled: CancellationException) {
                saveGate.revoke()
                throw cancelled
            } catch (_: Exception) {
                if (admit()) {
                    writeHeld = true
                    saveMessage = R.string.entry_save_unconfirmed
                }
                saveGate.revoke()
            } finally {
                saveGate.finish(token)
                saving = false
            }
        }
    }

    ModalBottomSheet(onDismissRequest = {
        originFence.revoke()
        saveGate.revoke()
        modal.revoke()
        onDismiss()
    }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.loc_learning_quick_lookup_fmt, word),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            when (val renderedRead = read) {
                GrammarLookupRead.Loading ->
                    Text(stringResource(R.string.loc_learning_searching_dict), color = MaterialTheme.colorScheme.onSurfaceVariant)
                GrammarLookupRead.Failed -> {
                    Text(stringResource(R.string.grammar_lookup_failed), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = { retry = Any() }) { Text(stringResource(R.string.grammar_topic_retry)) }
                }
                is GrammarLookupRead.Ready -> if (renderedRead.rows.isEmpty()) {
                    Text(stringResource(R.string.loc_learning_lookup_not_found, word), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    val canSave = currentMount() && frozenOrigin == renderedRead.sourceOrigin && saveGate.isActive() && !writeHeld
                    // Hide success and feedback on a replaced owner/physical store.
                    if (currentMount()) {
                        saveMessage?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    if (!canSave || renderedRead.rows.any { it.proof == null }) {
                        Text(stringResource(R.string.grammar_lookup_save_unavailable),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    renderedRead.rows.forEach { row ->
                        val hit = row.hit
                        val isSaved = currentMount() && row in saved
                        AppCard {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(hit.headword, fontWeight = FontWeight.Bold)
                                    Text(hit.preview, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Spacer(Modifier.width(8.dp))
                                if (isSaved) {
                                    OutlinedButton(onClick = {}, enabled = false) { Text(stringResource(R.string.entry_word_saved_status)) }
                                } else if (canSave && row.proof != null) {
                                    Button(enabled = !saving, onClick = { saveRow(row, renderedRead) }) {
                                        Text(stringResource(R.string.save))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
