package com.shohlabs.langlearn.data.user

import com.shohlabs.langlearn.domain.model.LearnerProfile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileExportValidationTest {
    private fun encoded(): String {
        val profile = LearnerProfile.defaultProfile(name = "Learner", createdAtMs = 1L)
        return FavoritesBackup.encodeProfiles(
            listOf(FavoritesBackup.ProfileEntryBackup(
                profile = profile,
                settings = FavoritesBackup.ProfileSettingsBackup(),
                favorites = emptyList(),
                flashcards = emptyList(),
                dailyLogs = emptyList(),
            )),
            activeProfileId = profile.id,
            exportedAtMs = 2L,
        )
    }

    @Test fun emittedLegacyProfileBackupPassesTheSamePickerCheckerWithoutChangingBytes() {
        val json = encoded()
        val accepted = requireNotNull(FavoritesBackup.validatedProfileExportBytes(json))
        assertArrayEquals(json.toByteArray(Charsets.UTF_8), accepted)
        assertTrue(FavoritesBackup.inspectStream(accepted.inputStream()))
    }

    @Test fun byteLimitRejectsEvenWhenCharacterCountFits() {
        val json = encoded().trimEnd().dropLast(1) +
            ",\"future\":\"" + "é".repeat(QualifiedFavoriteBackup.MAX_BYTES / 2) + "\"}"
        assertTrue(json.length < QualifiedFavoriteBackup.MAX_BYTES)
        assertTrue(json.toByteArray(Charsets.UTF_8).size > QualifiedFavoriteBackup.MAX_BYTES)
        assertNull(FavoritesBackup.validatedProfileExportBytes(json))
    }

    @Test fun parserValueLimitRejectsOtherwiseByteBoundedProfileEnvelope() {
        val json = encoded().trimEnd().dropLast(1) +
            ",\"future\":[" + "0,".repeat(500_000) + "0]}"
        assertTrue(json.toByteArray(Charsets.UTF_8).size < QualifiedFavoriteBackup.MAX_BYTES)
        assertNull(FavoritesBackup.validatedProfileExportBytes(json))
    }

    @Test fun malformedUnicodeOrWrongShapeCannotBeReportedAsAnExport() {
        assertNull(FavoritesBackup.validatedProfileExportBytes("[]"))
        assertNull(FavoritesBackup.validatedProfileExportBytes(encoded().replace("Learner", "\uD800")))
    }
}
