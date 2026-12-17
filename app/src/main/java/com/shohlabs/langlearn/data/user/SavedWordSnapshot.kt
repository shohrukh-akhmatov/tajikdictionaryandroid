package com.shohlabs.langlearn.data.user

/** Profile/activation captured before querying its isolated Room file. */
internal data class SavedRowsOrigin(val profileId: String, val epoch: String)

internal data class SavedRowsBatch(
    val origin: SavedRowsOrigin,
    val favorites: List<FavoriteEntity>,
    val flashcards: List<FlashcardEntity>,
)

/** An unresolved save has no portable dictionary ID. Expose only the text owned by this row. */
internal data class SavedWordSnapshot(val languageCode: String, val headword: String, val preview: String)

internal data class ScopedSavedWord(val origin: SavedRowsOrigin, val snapshot: SavedWordSnapshot) {
    fun forOrigin(current: SavedRowsOrigin?): SavedWordSnapshot? = snapshot.takeIf { current == origin }
}

internal fun FavoriteEntity.toSavedWordSnapshot() = SavedWordSnapshot(lang, headword, preview)
internal fun FlashcardEntity.toSavedWordSnapshot() = SavedWordSnapshot(lang, headword, preview)
