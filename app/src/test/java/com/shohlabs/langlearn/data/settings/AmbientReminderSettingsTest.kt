package com.shohlabs.langlearn.data.settings

import com.shohlabs.langlearn.domain.model.NotificationCadence
import com.shohlabs.langlearn.domain.model.RoutineAnchor
import java.time.LocalDateTime
import java.io.IOException
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientReminderSettingsTest {
    private val zone = ZoneId.of("Asia/Dushanbe")
    private val now = LocalDateTime.of(2026, 12, 23, 7, 0).atZone(zone).toInstant().toEpochMilli()

    private suspend fun reconcile(
        settings: SettingsRepository, at: Long = now, timeZone: ZoneId = zone,
    ): AmbientReminderSchedule {
        var plan: AmbientReminderSchedule? = null
        assertTrue(settings.withAmbientReminderSchedule(at, timeZone, null) { plan = it })
        return requireNotNull(plan)
    }

    @Test
    fun exactOneShotAndDuplicateEarlyOrWrongZoneReceiptCannotDeliver() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        assertNull(reconcile(settings).next)
        settings.setNotificationsEnabled(true)
        val first = requireNotNull(reconcile(settings).next)
        assertEquals(first, reconcile(settings).next)
        assertEquals(settings.ambientReminderChoices.first()?.generation, first.generation)
        assertTrue(first.atMs > now)
        val ignored = settings.ignoredNotificationCount.first()
        val cadence = settings.notificationCadence.first()
        assertFalse(settings.withAmbientReminderSchedule(first.atMs - 1, zone, first) { error("early") })
        assertFalse(settings.withAmbientReminderSchedule(first.atMs, ZoneId.of("UTC"), first) { error("wrong zone") })
        assertFalse(settings.withAmbientReminderSchedule(first.atMs, zone, first.copy(occurrence = "old")) {
            error("wrong occurrence")
        })
        var delivered: AmbientReminderSchedule? = null
        assertTrue(settings.withAmbientReminderSchedule(first.atMs, zone, first) { delivered = it })
        val result = requireNotNull(delivered)
        assertTrue(result.deliver)
        assertEquals(first, result.previous)
        assertTrue(requireNotNull(result.next).atMs > first.atMs)
        assertNotEquals(first.occurrence, result.next?.occurrence)
        assertFalse(settings.withAmbientReminderSchedule(first.atMs, zone, first) { error("duplicate") })
        assertEquals(ignored, settings.ignoredNotificationCount.first())
        assertEquals(cadence, settings.notificationCadence.first())
    }

    @Test
    fun optedOutReceiptCannotRebindAcrossOnOffOnAndOnlyExactOldAlarmRetired() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.setNotificationsEnabled(true)
        val original = requireNotNull(reconcile(settings).next)
        settings.setNotificationsEnabled(false)
        assertFalse(settings.withAmbientReminderSchedule(original.atMs, zone, original) { error("off") })
        val disabled = reconcile(settings)
        assertNull(disabled.next)
        assertEquals(original, disabled.previous)
        assertTrue(disabled.retireDelivered)
        settings.setNotificationsEnabled(true)
        val replacement = requireNotNull(reconcile(settings).next)
        assertNotEquals(original.generation, replacement.generation)
        assertNotEquals(original.occurrence, replacement.occurrence)
        assertFalse(settings.withAmbientReminderSchedule(original.atMs, zone, original) { error("ABA") })
    }

    @Test
    fun zoneChangeReplacesExactAlarmWithoutChangingOptIn() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.setNotificationsEnabled(true)
        val original = requireNotNull(reconcile(settings).next)
        val changed = reconcile(settings, timeZone = ZoneId.of("UTC"))
        val next = requireNotNull(changed.next)
        assertEquals(original, changed.previous)
        assertEquals(original.generation, next.generation)
        assertNotEquals(original.occurrence, next.occurrence)
        assertEquals("UTC", next.zoneId)
        assertFalse(settings.withAmbientReminderSchedule(original.atMs, zone, original) { error("stale zone") })
        assertTrue(settings.notificationsEnabled.first())
    }

    @Test
    fun dailyAndWeeklyReminderUseLocalCalendarAcrossDst() {
        val ny = ZoneId.of("America/New_York")
        val spring = LocalDateTime.of(2026, 3, 7, 8, 30).atZone(ny)
        val daily = nextAmbientReminderAt(spring.toInstant().toEpochMilli(), ny,
            RoutineAnchor.MORNING_TEA, NotificationCadence.DAILY)
        assertEquals(spring.toLocalDateTime().plusDays(1), java.time.Instant.ofEpochMilli(daily).atZone(ny).toLocalDateTime())
        assertEquals(23L * 3600000, daily - spring.toInstant().toEpochMilli())
        val fall = LocalDateTime.of(2026, 10, 31, 8, 30).atZone(ny)
        val weekly = nextAmbientReminderAt(fall.toInstant().toEpochMilli(), ny,
            RoutineAnchor.MORNING_TEA, NotificationCadence.WEEKLY_SUMMARY)
        assertEquals(fall.toLocalDateTime().plusDays(7), java.time.Instant.ofEpochMilli(weekly).atZone(ny).toLocalDateTime())
        assertEquals(169L * 3600000, weekly - fall.toInstant().toEpochMilli())
    }

    @Test
    fun delayedWeeklyDeliverySkipsStalePromptButKeepsOriginalSundayCadence() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.setNotificationCadence(NotificationCadence.WEEKLY_SUMMARY.code, 7)
        settings.setNotificationsEnabled(true)
        fun ms(day: Int, hour: Int) = LocalDateTime.of(2026, 12, day, hour, 0).atZone(zone).toInstant().toEpochMilli()
        val original = requireNotNull(reconcile(settings, ms(20, 10)).next)
        assertEquals(ms(20, 20), original.atMs) // Sunday evening
        var plan: AmbientReminderSchedule? = null
        assertTrue(settings.withAmbientReminderSchedule(ms(21, 10), zone, original) { plan = it })
        val delayed = requireNotNull(plan)
        assertFalse(delayed.deliver)
        assertEquals(original, delayed.previous)
        val next = requireNotNull(delayed.next)
        assertEquals(ms(27, 20), next.atMs) // not Monday evening
        assertEquals(original.generation, next.generation)
        assertNotEquals(original.occurrence, next.occurrence)
        assertFalse(settings.withAmbientReminderSchedule(ms(21, 10), zone, original) { error("duplicate") })
        assertEquals(7, settings.ignoredNotificationCount.first())
        assertEquals(NotificationCadence.WEEKLY_SUMMARY.code, settings.notificationCadence.first())
    }

    @Test
    fun overdueReconciliationSkipsMissedWeeklySlotsWithoutDelivery() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.setNotificationCadence(NotificationCadence.WEEKLY_SUMMARY.code, 0)
        settings.setNotificationsEnabled(true)
        val first = LocalDateTime.of(2026, 11, 29, 12, 0).atZone(zone).toInstant().toEpochMilli()
        val original = requireNotNull(reconcile(settings, first).next)
        val delayed = LocalDateTime.of(2026, 12, 15, 10, 0).atZone(zone).toInstant().toEpochMilli()
        val plan = reconcile(settings, delayed)
        assertFalse(plan.deliver)
        assertEquals(original, plan.previous)
        val next = requireNotNull(plan.next)
        val expected = LocalDateTime.of(2026, 12, 20, 20, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expected, next.atMs)
        assertEquals(original.generation, next.generation)
        assertFalse(settings.withAmbientReminderSchedule(delayed, zone, original) { error("old slot") })
        assertEquals(next, reconcile(settings, delayed).next)
    }

    @Test
    fun delayedDailyAndThrottledSlotsKeepWallTimeAcrossDst() {
        val ny = ZoneId.of("America/New_York")
        fun ms(date: LocalDateTime) = date.atZone(ny).toInstant().toEpochMilli()
        val spring = LocalDateTime.of(2026, 3, 7, 8, 30)
        val daily = nextAmbientReminderAt(ms(spring.plusDays(1).minusHours(1)), ny,
            RoutineAnchor.MORNING_TEA, NotificationCadence.DAILY, ms(spring))
        assertEquals(ms(spring.plusDays(1)), daily)
        assertEquals(23L * 3600000, daily - ms(spring))
        val dailyLate = nextAmbientReminderAt(ms(spring.plusDays(1).plusHours(1)), ny,
            RoutineAnchor.MORNING_TEA, NotificationCadence.DAILY, ms(spring))
        assertEquals(ms(spring.plusDays(2)), dailyLate)
        val fall = LocalDateTime.of(2026, 10, 31, 8, 30)
        val throttled = nextAmbientReminderAt(ms(fall.plusDays(3).plusHours(1)), ny,
            RoutineAnchor.MORNING_TEA, NotificationCadence.EVERY_TWO_DAYS, ms(fall))
        assertEquals(ms(fall.plusDays(4)), throttled)
        assertEquals(97L * 3600000, throttled - ms(fall))
        val exactSlot = nextAmbientReminderAt(ms(fall.plusDays(4)), ny,
            RoutineAnchor.MORNING_TEA, NotificationCadence.EVERY_TWO_DAYS, ms(fall))
        assertEquals(ms(fall.plusDays(6)), exactSlot)
    }

    @Test
    fun sameCivilDayCannotPostAgainAfterPreferenceRotationOrClockRollback() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.setRoutineAnchor(RoutineAnchor.MORNING_TEA.code)
        settings.setNotificationsEnabled(true)
        val first = requireNotNull(reconcile(settings).next)
        var delivered: AmbientReminderSchedule? = null
        assertTrue(settings.withAmbientReminderSchedule(first.atMs, zone, first) { delivered = it })
        assertTrue(requireNotNull(delivered).deliver)
        settings.setRoutineAnchor(RoutineAnchor.EVENING.code)
        settings.setNotificationsEnabled(false)
        settings.setNotificationsEnabled(true)
        val next = requireNotNull(reconcile(settings, first.atMs + 1000).next)
        assertTrue(java.time.Instant.ofEpochMilli(next.atMs).atZone(zone).toLocalDate().isAfter(
            java.time.Instant.ofEpochMilli(first.atMs).atZone(zone).toLocalDate()))
        assertFalse(settings.withAmbientReminderSchedule(first.atMs + 1000, zone, first) { error("old receipt") })
        val day = java.time.Instant.ofEpochMilli(first.atMs).atZone(zone).toLocalDate().toEpochDay()
        assertFalse(permitsAmbientReminderDate(first.atMs, day, first.atMs - 1000, zone))
        assertFalse(permitsAmbientReminderDate(first.atMs, day, first.atMs + 1000, ZoneId.of("UTC")))
        assertTrue(permitsAmbientReminderDate(first.atMs, day, next.atMs, zone))
    }

    @Test
    fun rotationMatchesGregorianLocalDayAndQuietLateAlarmNeverPosts() = runBlocking {
        val epoch = java.time.LocalDate.of(2001, 1, 1).toEpochDay()
        assertEquals(0, ambientReminderSuggestionIndex(epoch))
        assertEquals(1, ambientReminderSuggestionIndex(epoch + 1))
        assertEquals(2, ambientReminderSuggestionIndex(epoch + 2))
        assertEquals(0, ambientReminderSuggestionIndex(epoch + 3))
        assertEquals(2, ambientReminderSuggestionIndex(epoch - 1))
        val settings = SettingsRepository(InMemoryPreferences())
        settings.setNotificationsEnabled(true)
        val first = requireNotNull(reconcile(settings).next)
        val quiet = LocalDateTime.of(2026, 12, 23, 22, 30).atZone(zone).toInstant().toEpochMilli()
        var plan: AmbientReminderSchedule? = null
        assertTrue(settings.withAmbientReminderSchedule(quiet, zone, first) { plan = it })
        assertFalse(requireNotNull(plan).deliver)
        assertTrue(requireNotNull(plan?.next).atMs > quiet)
    }

    @Test
    fun staleMountedPermissionChoiceCannotEnableOrChangeAfterNewerChoice() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val owner = requireNotNull(settings.generalLearningOwnership.first())
        val frame = settings.practicePresentation.value
        val choice = requireNotNull(settings.ambientReminderChoices.first())
        var called = false
        assertFalse(settings.admitAmbientReminderChoice(choice, owner, frame, { false }) { called = true })
        assertFalse(called)
        assertTrue(settings.admitAmbientReminderChoice(choice, owner, frame, { true }) { called = true })
        assertTrue(called)
        assertTrue(settings.applyAmbientReminderChoice(choice, owner, frame, { true }, enabled = true))
        val occurrence = requireNotNull(reconcile(settings).next)
        val enabled = requireNotNull(settings.ambientReminderChoices.first())
        var cancelled: AmbientReminderOccurrence? = null
        assertTrue(settings.applyAmbientReminderChoice(
            enabled, owner, frame, { true }, enabled = false,
            onCommittedDisabled = { cancelled = it },
        ))
        assertEquals(occurrence, cancelled)
        assertFalse(settings.applyAmbientReminderChoice(choice, owner, frame, { true }, enabled = true))
        assertFalse(settings.notificationsEnabled.first())
        val current = settings.ambientReminderChoices.first()
        assertNotNull(current)
        assertNotEquals(choice.generation, current?.generation)
    }

    private class LostAckStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val lock = Mutex()
        override val data = state
        var loseAck = false

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            lock.withLock {
                val committed = transform(state.value)
                state.value = committed
                if (loseAck) throw IOException("synthetic committed without acknowledgment")
                committed
            }
    }

    @Test
    fun lostOccurrenceCommitAcknowledgmentNeverPostsOrReplaysOldOccurrence() = runBlocking {
        val store = LostAckStore()
        val settings = SettingsRepository(store)
        settings.setNotificationsEnabled(true)
        val first = requireNotNull(reconcile(settings).next)
        store.loseAck = true
        assertFalse(settings.withAmbientReminderSchedule(first.atMs, zone, first) { error("unconfirmed") })
        store.loseAck = false
        assertFalse(settings.withAmbientReminderSchedule(first.atMs, zone, first) { error("duplicate") })
        val next = requireNotNull(reconcile(settings, first.atMs).next)
        assertNotEquals(first.occurrence, next.occurrence)
        assertTrue(next.atMs > first.atMs)
    }
}
