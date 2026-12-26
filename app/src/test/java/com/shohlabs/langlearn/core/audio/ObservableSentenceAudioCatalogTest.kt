package com.shohlabs.langlearn.core.audio

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import com.shohlabs.langlearn.data.dictionary.PrebundledAudioCatalog
import com.shohlabs.langlearn.domain.model.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ObservableSentenceAudioCatalogTest {
    @Test fun delayedCatalogPublicationInvalidatesAnEarlierUnavailableCapabilityRead() {
        val holder = ObservableSentenceAudioCatalog()
        val loaded = PrebundledAudioCatalog.fromJson("""{"tg":{"калима":"fixture.mp3"},"entries":{"7":"fixture.mp3"}}""")
        val scope = Any()
        var invalidations = 0
        val observer = SnapshotStateObserver { action -> action() }
        observer.start()
        try {
            observer.observeReads(scope, { _: Any -> invalidations += 1 }) {
                assertFalse(holder.current()?.hasAudioFor(Language.TAJIK, "калима") == true)
            }
            holder.publish(loaded)
            Snapshot.sendApplyNotifications()
            assertTrue(invalidations > 0)
            assertSame(loaded, holder.current())
            assertTrue(holder.current()?.hasAudioFor(Language.TAJIK, "калима") == true)
            assertEquals("fixture.mp3", holder.current()?.audioAssetForEntry(7L))
            assertFalse(holder.current()?.hasAudioFor(Language.UZBEK, "word") == true)
        } finally {
            observer.stop()
            observer.clear()
        }
    }
}
