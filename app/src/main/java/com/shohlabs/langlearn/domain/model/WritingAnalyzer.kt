package com.shohlabs.langlearn.domain.model

import kotlinx.coroutines.withContext

enum class WritingTrack(val label: String) {
    DUE_WORDS("Stored words"),
    DAILY_NOTES("Daily Notes"),
    WORK_EMAILS("Work Emails"),
    IELTS_WRITING("IELTS"),
}

data class WritingPrompt(
    val id: String,
    val track: WritingTrack,
    val level: String,
    val title: String,
    val prompt: String,
    val minWords: Int,
    val maxWords: Int,
    val suggestedConnectors: List<String>,
)

data class WritingIssue(
    val original: String,
    val suggestion: String,
    val reason: String,
    val grammarTopicId: String,
    val id: String = "",
    val harperKind: String? = null,
)

data class WritingAnalysisResult(
    val wordCount: Int,
    val sentenceCount: Int,
    val usedTargetWords: List<String>,
    val missingTargetWords: List<String>,
    val cohesionMarkersFound: List<String>,
    val issues: List<WritingIssue>,
    val scorePct: Int,
    val summary: String,
)

object WritingAnalyzer {
    /** Honest local prompt when no two distinct eligible stored English words exist. */
    val GENERAL_WRITING_PROMPT = WritingPrompt(
        id = "general_local_writing",
        track = WritingTrack.DUE_WORDS,
        level = "All",
        title = "Everyday writing",
        prompt = "Write 2–4 connected sentences about one thing you did today and one plan for tomorrow.",
        minWords = 15,
        maxWords = 80,
        suggestedConnectors = listOf("first", "then", "because", "tomorrow"),
    )

    val PROMPTS: List<WritingPrompt> = listOf(
        WritingPrompt(
            id = "due_synthesis",
            track = WritingTrack.DUE_WORDS,
            level = "All",
            title = "Writing with stored words",
            prompt = "Write 1–2 natural sentences using the displayed words together. Reread your draft to check that each word fits your meaning.",
            minWords = 6,
            maxWords = 50,
            suggestedConnectors = listOf("because", "although", "however", "for example"),
        ),
        WritingPrompt(
            id = "daily_routine_a2",
            track = WritingTrack.DAILY_NOTES,
            level = "A2",
            title = "Evening Recap Note",
            prompt = "Write a short message to a friend describing what you did today and one plan for tomorrow.",
            minWords = 25,
            maxWords = 70,
            suggestedConnectors = listOf("first", "then", "because", "tomorrow"),
        ),
        WritingPrompt(
            id = "daily_opinion_b1",
            track = WritingTrack.DAILY_NOTES,
            level = "B1",
            title = "Learning Habit Reflection",
            prompt = "Explain one habit that helped you learn faster this month and why it worked better than cramming.",
            minWords = 35,
            maxWords = 90,
            suggestedConnectors = listOf("for example", "however", "although", "therefore"),
        ),
        WritingPrompt(
            id = "work_email_schedule",
            track = WritingTrack.WORK_EMAILS,
            level = "B1",
            title = "Rescheduling a Meeting",
            prompt = "Write a polite email to a colleague asking to move tomorrow's 10:00 AM meeting to Thursday afternoon.",
            minWords = 35,
            maxWords = 95,
            suggestedConnectors = listOf("unfortunately", "however", "would you be available", "please let me know"),
        ),
        WritingPrompt(
            id = "work_email_report",
            track = WritingTrack.WORK_EMAILS,
            level = "B2",
            title = "Project Status Update",
            prompt = "Summarize one completed milestone, one current blocker, and your proposed next step for your manager.",
            minWords = 45,
            maxWords = 120,
            suggestedConnectors = listOf("so far", "nevertheless", "as a result", "going forward"),
        ),
        WritingPrompt(
            id = "ielts_task2_cities",
            track = WritingTrack.IELTS_WRITING,
            level = "B2–C1",
            title = "IELTS Task 2: Public Transport",
            prompt = "Some people believe cities should invest more in railways and buses than in building wider roads. Do you agree or disagree?",
            minWords = 60,
            maxWords = 180,
            suggestedConnectors = listOf("although", "moreover", "for instance", "consequently", "in conclusion"),
        ),
        WritingPrompt(
            id = "ielts_task1_trend",
            track = WritingTrack.IELTS_WRITING,
            level = "B2",
            title = "IELTS Task 1: Describing Change",
            prompt = "Compare two changes in how young adults read news online versus print newspapers over ten years.",
            minWords = 50,
            maxWords = 140,
            suggestedConnectors = listOf("whereas", "in contrast", "steadily", "significantly"),
        ),
    )

    private val COHESION_MARKERS = listOf(
        "however", "therefore", "although", "even though", "despite", "because",
        "moreover", "furthermore", "consequently", "for example", "for instance",
        "firstly", "secondly", "finally", "in conclusion", "whereas", "while",
        "as a result", "instead", "so",
    )

    private data class GrammarRule(
        val id: String,
        val regex: Regex,
        val suggestion: String,
        val reason: String,
        val topicId: String,
    )

    private val GRAMMAR_RULES = listOf(
        GrammarRule(
            id = "i_am_agree",
            regex = Regex("\\bi\\s+(?:am|was)\\s+agree\\b", RegexOption.IGNORE_CASE),
            suggestion = "I agree / I agreed",
            reason = "'Agree' is an action verb in English, not an adjective (avoid 'be + agree').",
            topicId = "A1-U01-T01",
        ),
        GrammarRule(
            id = "uncountable_plural",
            regex = Regex("\\b(informations|advices|furnitures|equipments|homeworks)\\b", RegexOption.IGNORE_CASE),
            suggestion = "information / advice / furniture / equipment / homework",
            reason = "These English nouns are uncountable — never add plural '-s'.",
            topicId = "A1-U03-T02",
        ),
        GrammarRule(
            id = "depend_from",
            regex = Regex("\\bdepend(?:s|ed|ing)?\\s+from\\b", RegexOption.IGNORE_CASE),
            suggestion = "depend on",
            reason = "English uses 'depend on' (Tajik/Russian learners often transfer 'from'/'от').",
            topicId = "B1-U09-T01",
        ),
        GrammarRule(
            id = "double_comparative",
            regex = Regex("\\bmore\\s+(better|worse|easier|faster|bigger|smaller|harder)\\b", RegexOption.IGNORE_CASE),
            suggestion = "use either 'better/easier' without 'more'",
            reason = "Short adjectives ending in '-er' (and 'better/worse') do not take 'more'.",
            topicId = "A1-U08-T02",
        ),
        GrammarRule(
            id = "sv_3sg_base",
            regex = Regex("(?<!does )(?<!did )(?<!can )(?<!will )(?<!should )(?<!would )(?<!could )(?<!yesterday )(?<!yesterday, )\\b(he|she|it)\\s+(go|have|do|make|need|want|like|work|live)\\b", RegexOption.IGNORE_CASE),
            suggestion = "add '-s/-es' (goes, has, does, works...)",
            reason = "Third-person singular Present Simple takes '-s'/'-es'.",
            topicId = "A1-U01-T02",
        ),
        GrammarRule(
            id = "double_past_did",
            regex = Regex("\\bdid(?:n['’]t|\\s+not)?\\s+(?:(?:I|you|he|she|we|they)\\s+)?(went|bought|came|saw|ate|had|made|took|gave|spoke|wrote)\\b", RegexOption.IGNORE_CASE),
            suggestion = "use base verb after 'didn't' (didn't go, didn't buy...)",
            reason = "After auxiliary 'did/didn't', always return the main verb to its base form.",
            topicId = "A1-U06-T03",
        ),
        GrammarRule(
            id = "article_a_an",
            regex = Regex("\\ba\\s+(apple|hour|umbrella|university-free|orange|elephant|honest|idea|example|airport|office)\\b", RegexOption.IGNORE_CASE),
            suggestion = "use 'an' before vowel sounds",
            reason = "Use 'an' instead of 'a' before a vowel sound.",
            topicId = "A1-U03-T01",
        ),
        GrammarRule(
            id = "lowercase_i",
            regex = Regex("\\bi\\b"),
            suggestion = "capitalize 'I'",
            reason = "The pronoun 'I' is always capitalized in English.",
            topicId = "A0-U01-T01",
        ),
        GrammarRule(
            id = "yesterday_go",
            regex = Regex("\\byesterday,?\\s+(I|you|he|she|we|they)\\s+go(es)?\\b|\\b(I|you|he|she|we|they)\\s+go(es)?\\s+(to\\s+[\\p{L} ]+?)?yesterday\\b", RegexOption.IGNORE_CASE),
            suggestion = "Use “went” for a completed trip yesterday.",
            reason = "The past tense of “go” is “went”.",
            topicId = "A1-U06-T01",
        ),
        GrammarRule(
            id = "be_agreement",
            regex = Regex("\\b(you|we|they)\\s+(is|am)\\b|\\b(he|she|it)\\s+(am|are)\\b|\\bI\\s+are\\b", RegexOption.IGNORE_CASE),
            suggestion = "Use “I am”, “he/she/it is” or “you/we/they are”.",
            reason = "The present form of “be” agrees with the subject.",
            topicId = "A1-U01-T01",
        ),
        GrammarRule(
            id = "modal_base",
            regex = Regex("\\b(can|could|should|must|will|would)\\s+(to\\s+|goes\\b|went\\b|has\\b|does\\b|works\\b|plays\\b)", RegexOption.IGNORE_CASE),
            suggestion = "Use the base verb after a modal, for example “she can go”.",
            reason = "Modal verbs take the infinitive without “to”.",
            topicId = "A1-U02-T01",
        ),
    )

    fun containsLemmaOrInflection(textLower: String, target: String): Boolean {
        val clean = target.trim().lowercase()
        if (clean.length < 2) return false
        if (' ' in clean) {
            return clean in textLower
        }
        val escaped = Regex.escape(clean)
        val stem = if (clean.length >= 4 && clean.endsWith("e")) clean.dropLast(1) else clean
        val stemEsc = Regex.escape(stem)
        val pattern = Regex("\\b(?:$escaped(?:s|es|ed|ing|er|est)?|$stemEsc(?:ing|ed))\\b")
        return pattern.containsMatchIn(textLower)
    }

    // Advisory presence is exact whole-token matching, not a morphology or
    // correctness claim. Digits/letters/marks/apostrophes stay in one token.
    private val targetToken = Regex("[\\p{L}\\p{M}\\p{N}_'’-]+")
    private val simpleEnglishToken = Regex("[A-Za-z]{2,40}")

    fun containsExactTargetToken(text: String, target: String): Boolean {
        if (!simpleEnglishToken.matches(target)) return false
        val expected = target.lowercase(java.util.Locale.ROOT)
        return targetToken.findAll(text).any { match ->
            simpleEnglishToken.matches(match.value) && match.value.lowercase(java.util.Locale.ROOT) == expected
        }
    }

    suspend fun analyzeAsync(
        text: String,
        targetWords: List<String> = emptyList(),
        minWords: Int = 15,
        maxWords: Int = 120,
        exactTargetTokens: Boolean = false,
    ): WritingAnalysisResult = withContext(HarperGrammarBridge.grammarDispatcher) {
        analyze(text = text, targetWords = targetWords, minWords = minWords, maxWords = maxWords, exactTargetTokens = exactTargetTokens)
    }

    // A terminal-punctuation hint covers a text suffix, not a spelling/grammar
    // error in that suffix. Unknown Harper kinds stay visible rather than assuming
    // they are punctuation. Other established L1 deduplication remains unchanged.
    internal fun mergeHarperIssues(issues: MutableList<WritingIssue>, harperIssues: List<WritingIssue>) {
        for (h in harperIssues) {
            val cand = h.original.lowercase()
            val overlapsExisting = cand.isNotEmpty() && issues.any { existing ->
                val ex = existing.original.lowercase()
                (existing.id != "final_punctuation" || h.harperKind.equals("Punctuation", ignoreCase = true)) &&
                    ex.isNotEmpty() && (ex.contains(cand) || cand.contains(ex))
            }
            if (!overlapsExisting) issues += h
        }
    }

    fun analyze(
        text: String,
        targetWords: List<String> = emptyList(),
        minWords: Int = 15,
        maxWords: Int = 120,
        exactTargetTokens: Boolean = false,
    ): WritingAnalysisResult {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            return WritingAnalysisResult(
                wordCount = 0,
                sentenceCount = 0,
                usedTargetWords = emptyList(),
                missingTargetWords = targetWords,
                cohesionMarkersFound = emptyList(),
                issues = emptyList(),
                scorePct = 0,
                summary = "Write a few sentences first to run feedback.",
            )
        }

        val words = trimmed.split(Regex("\\s+")).filter { it.isNotBlank() }
        val wordCount = words.size
        val sentenceCount = trimmed.split(Regex("[.!?]+")).count { it.trim().isNotEmpty() }.coerceAtLeast(1)
        val lower = trimmed.lowercase()

        val usedTargets = ArrayList<String>()
        val missingTargets = ArrayList<String>()
        for (target in targetWords) {
            val present = if (exactTargetTokens) containsExactTargetToken(trimmed, target) else containsLemmaOrInflection(lower, target)
            if (present) {
                usedTargets += target
            } else {
                missingTargets += target
            }
        }

        val cohesionFound = COHESION_MARKERS.filter { marker ->
            Regex("\\b${Regex.escape(marker)}\\b").containsMatchIn(lower)
        }

        val issues = ArrayList<WritingIssue>()
        for (rule in GRAMMAR_RULES) {
            val match = rule.regex.find(trimmed)
            if (match != null) {
                issues += WritingIssue(
                    original = match.value,
                    suggestion = rule.suggestion,
                    reason = rule.reason,
                    grammarTopicId = rule.topicId,
                    id = rule.id,
                )
            }
        }
        if (trimmed.lastOrNull() !in setOf('.', '!', '?')) {
            issues += WritingIssue(
                original = trimmed.takeLast(minOf(16, trimmed.length)),
                suggestion = "End the final sentence with '.', '!', or '?'",
                reason = "Complete punctuation clarifies sentence boundaries.",
                grammarTopicId = "A0-U01-T01",
                id = "final_punctuation",
            )
        }

        // Merge customized offline Harper (harper-core) grammar & spellcheck lints.
        mergeHarperIssues(issues, HarperGrammarBridge.check(trimmed))

        var score = 100
        if (wordCount < minWords) score -= ((minWords - wordCount) * 2).coerceAtMost(30)
        if (targetWords.isNotEmpty() && missingTargets.isNotEmpty()) {
            score -= (missingTargets.size * 15).coerceAtMost(35)
        }
        score -= (issues.size * 10).coerceAtMost(35)
        if (cohesionFound.isEmpty() && wordCount >= 20) score -= 5
        val finalScore = score.coerceIn(15, 100)

        val summary = buildString {
            append("$wordCount words · $sentenceCount sentence(s). ")
            if (targetWords.isNotEmpty()) {
                append(if (exactTargetTokens) "${usedTargets.size}/${targetWords.size} exact word matches. "
                    else "${usedTargets.size}/${targetWords.size} target words used. ")
            }
            if (issues.isEmpty()) {
                append("Clean grammar checks!")
            } else {
                append("${issues.size} improvement tip(s) highlighted below.")
            }
        }.trim()

        return WritingAnalysisResult(
            wordCount = wordCount,
            sentenceCount = sentenceCount,
            usedTargetWords = usedTargets,
            missingTargetWords = missingTargets,
            cohesionMarkersFound = cohesionFound,
            issues = issues,
            scorePct = finalScore,
            summary = summary,
        )
    }
}
