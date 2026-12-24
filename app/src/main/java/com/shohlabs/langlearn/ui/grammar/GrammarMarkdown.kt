package com.shohlabs.langlearn.ui.grammar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.LaunchedEffect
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
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.SearchResult
import com.shohlabs.langlearn.ui.components.AppCard
import kotlinx.coroutines.launch

internal sealed interface MdBlock {
    data class Heading(val text: String) : MdBlock
    data class Quote(val lines: List<String>) : MdBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>) : MdBlock
    data class Bullet(val raw: String, val isCcq: Boolean = false) : MdBlock
    data class NoticingQuestion(val number: Int, val question: String, val answer: String) : MdBlock
    data class NumberedItem(val number: Int, val raw: String) : MdBlock
    data class Paragraph(val text: String) : MdBlock
}

private val NUMBERED_ITEM_RE = Regex("^(\\d+)\\.\\s+(.+)$")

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
            if (next.isEmpty() || next.startsWith("#") || next.startsWith(">") ||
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

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (block in blocks) {
            when (block) {
                is MdBlock.Heading -> Text(
                    text = styledInlineMarkdown(block.text),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )

                is MdBlock.Quote -> Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        block.lines.forEach { qLine ->
                            TappableProseText(markdownText = qLine, onWordTap = onWordTap)
                        }
                    }
                }

                is MdBlock.Table -> GrammarTableCard(block.headers, block.rows)

                is MdBlock.Bullet -> {
                    if (block.isCcq) {
                        CcqCard(raw = block.raw)
                    } else if (block.raw.contains("✗") && block.raw.contains("→")) {
                        CommonMistakeRow(raw = block.raw)
                    } else {
                        val isPreferredL1 = prioritizeL1Notes && when (appLanguage.lowercase()) {
                            "tg" -> block.raw.contains("Tajik", ignoreCase = true)
                            "ru" -> block.raw.contains("Russian", ignoreCase = true)
                            "uz" -> block.raw.contains("Uzbek", ignoreCase = true)
                            else -> false
                        }
                        Surface(
                            color = if (isPreferredL1) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text("•", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                TappableProseText(markdownText = block.raw, onWordTap = onWordTap)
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

                is MdBlock.NumberedItem -> Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("${block.number}.", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        TappableProseText(markdownText = block.raw, onWordTap = onWordTap)
                    }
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

    AppCard(
        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
        onClick = { revealed = !revealed },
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

    AppCard(
        containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f),
        onClick = { revealed = !revealed },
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
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.22f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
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
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.horizontalScroll(rememberScrollState())) {
            Row(
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                headers.forEach { header ->
                    Text(
                        text = styledInlineMarkdown(header),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.width(120.dp).padding(end = 8.dp),
                    )
                }
            }
            rows.forEachIndexed { idx, row ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Row(
                    modifier = Modifier
                        .background(
                            if (idx % 2 == 1) MaterialTheme.colorScheme.surfaceContainerLowest
                            else MaterialTheme.colorScheme.surface,
                        )
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                ) {
                    headers.indices.forEach { colIdx ->
                        Text(
                            text = styledInlineMarkdown(row.getOrElse(colIdx) { "" }),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.width(120.dp).padding(end = 8.dp),
                        )
                    }
                }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InlineWordLookupSheet(
    word: String,
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    studyMode: DictionaryMode,
    onDismiss: () -> Unit,
) {
    var results by remember(word) { mutableStateOf<List<SearchResult>>(emptyList()) }
    var loading by remember(word) { mutableStateOf(true) }
    var savedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(word, studyMode) {
        loading = true
        val outcome = dictionary.search(word, studyMode, limit = 5)
        results = outcome.results
        loading = false
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.loc_learning_quick_lookup_fmt, word),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            if (loading) {
                Text(stringResource(R.string.loc_learning_searching_dict), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (results.isEmpty()) {
                Text(stringResource(R.string.loc_learning_lookup_not_found, word), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                results.take(4).forEach { hit ->
                    val isSaved = hit.id in savedIds
                    AppCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(hit.headword, fontWeight = FontWeight.Bold)
                                Text(
                                    hit.preview,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            if (isSaved) {
                                OutlinedButton(onClick = {}, enabled = false) { Text(stringResource(R.string.entry_word_saved_status)) }
                            } else {
                                Button(onClick = {
                                    scope.launch {
                                        userData.setFavorite(hit.id, hit.language, hit.headword, hit.preview, true)
                                        savedIds = savedIds + hit.id
                                    }
                                }) {
                                    Text(stringResource(R.string.save))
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
