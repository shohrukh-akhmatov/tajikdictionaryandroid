package com.shohlabs.langlearn.domain.model

enum class GrammarItemType(val wire: String) {
    MCQ("mcq"),
    TRUE_FALSE("true_false"),
    MATCH("match"),
    GAP_FILL("gap_fill"),
    TRANSFORM("transform"),
    ORDER_WORDS("order_words"),
    ERROR_CORRECTION("error_correction"),
    FREE_WRITE("free_write"),
    ;

    val isReceptive: Boolean
        get() = this == MCQ || this == TRUE_FALSE || this == MATCH

    val isAutoGraded: Boolean
        get() = this != FREE_WRITE

    companion object {
        fun fromWire(value: String?): GrammarItemType =
            entries.firstOrNull { it.wire == value } ?: MCQ
    }
}

data class GrammarLevelSummary(
    val id: String,
    val cefr: String,
    val name: String,
    val gseRange: Pair<Int, Int>,
    val description: String,
    val exitCanDo: List<String>,
)

data class GrammarTopicIndex(
    val id: String,
    val unitId: String,
    val level: String,
    val title: String,
    val canDo: String,
    val objectives: List<String>,
    val prerequisites: List<String>,
    val recycles: List<String>,
    val estimatedMinutes: Int,
    val tags: List<String>,
)

data class GrammarUnitIndex(
    val id: String,
    val level: String,
    val title: String,
    val theme: String,
    val prerequisites: List<String>,
    val estimatedMinutes: Int,
    val topics: List<GrammarTopicIndex>,
)

data class GrammarCourseIndex(
    val schemaVersion: Int,
    val title: String,
    val levels: List<GrammarLevelSummary>,
    val units: List<GrammarUnitIndex>,
    val totalTopics: Int,
    val totalItems: Int,
) {
    val unitById: Map<String, GrammarUnitIndex> by lazy { units.associateBy { it.id } }
    val topicById: Map<String, GrammarTopicIndex> by lazy {
        units.flatMap { it.topics }.associateBy { it.id }
    }
}

data class GrammarItem(
    val id: String,
    val type: GrammarItemType,
    val prompt: String,
    val targets: String? = null,
    val feedback: String? = null,
    val options: List<String> = emptyList(),
    val answer: String? = null,
    val distractorFeedback: Map<String, String> = emptyMap(),
    val boolAnswer: Boolean? = null,
    val pairs: List<Pair<String, String>> = emptyList(),
    val blanks: List<List<String>> = emptyList(),
    val answers: List<String> = emptyList(),
    val cue: String? = null,
    val tokens: List<String> = emptyList(),
    val error: String? = null,
    val minWords: Int = 0,
    val modelAnswers: List<String> = emptyList(),
    val rubric: List<String> = emptyList(),
    val focus: List<String> = emptyList(),
)

data class GrammarExerciseSet(
    val id: String,
    val topicId: String,
    val stage: String,
    val type: String,
    val instruction: String,
    val items: List<GrammarItem>,
)

data class GrammarTest(
    val id: String,
    val scope: String,
    val targetId: String,
    val passMark: Double,
    val instruction: String,
    val items: List<GrammarItem>,
    val proseMd: String = "",
)

data class GrammarTopicDetail(
    val index: GrammarTopicIndex,
    val sections: Map<String, String>,
    val practice: List<GrammarExerciseSet>,
    val test: GrammarTest?,
)

data class GrammarUnitDetail(
    val index: GrammarUnitIndex,
    val overviewMd: String,
    val reviewMd: String,
    val checklistMd: String,
    val topics: List<GrammarTopicDetail>,
    val review: GrammarExerciseSet?,
    val unitTest: GrammarTest?,
) {
    fun topic(topicId: String): GrammarTopicDetail? = topics.firstOrNull { it.index.id == topicId }
}

data class GrammarTopicProgressSnapshot(
    val topicId: String,
    val unitId: String,
    val levelId: String,
    val lessonStageMask: Int = 0,
    val bestScorePct: Int = 0,
    val passed: Boolean = false,
    val testedOut: Boolean = false,
    val receptiveMastery: Double = 0.0,
    val productiveMastery: Double = 0.0,
    val stabilityDays: Double = 0.0,
    val difficulty: Double = 5.0,
    val repetitions: Int = 0,
    val lapses: Int = 0,
    val lastReviewedAtMs: Long? = null,
    val nextReviewAtMs: Long = 0L,
    val weakTargets: List<String> = emptyList(),
) {
    val isDue: Boolean
        get() = passed && nextReviewAtMs > 0L
}
