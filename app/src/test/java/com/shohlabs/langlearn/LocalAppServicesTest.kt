package com.shohlabs.langlearn

import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class LocalAppServicesTest {
    private class Interactive(val settings: Any)

    @Test fun neutralSettingsAccessNeverCreatesTheInteractiveContainer() {
        var settingsCreated = 0
        var interactiveCreated = 0
        val services = LocalAppServices(
            settingsFactory = { settingsCreated++; Any() },
            interactiveFactory = { settings -> interactiveCreated++; Interactive(settings) },
        )

        assertEquals(0, settingsCreated)
        assertEquals(0, interactiveCreated)
        val reminderSettings = services.settings
        assertSame(reminderSettings, services.settings)
        assertEquals(1, settingsCreated)
        assertEquals(0, interactiveCreated)

        val container = services.interactive
        assertSame(container, services.interactive)
        assertSame(reminderSettings, container.settings)
        assertSame(container.settings, services.settings)
        assertEquals(1, settingsCreated)
        assertEquals(1, interactiveCreated)
    }

    @Test fun publicWidgetResourcesDoNotCreateInteractiveAndAreSharedOnRace() {
        val dictionaries = AtomicInteger()
        val catalogs = AtomicInteger()
        val interactiveCreated = AtomicInteger()
        val publicResources = LocalPublicDictionaryServices(
            dictionaryFactory = { dictionaries.incrementAndGet(); Any() },
            imageFactory = { catalogs.incrementAndGet(); Any() },
        )
        val services = LocalAppServices(
            settingsFactory = { Any() },
            interactiveFactory = { _: Any ->
                interactiveCreated.incrementAndGet()
                publicResources.dictionary to publicResources.images
            },
        )
        services.settings
        val widgetDictionary = publicResources.dictionary
        assertEquals(0, interactiveCreated.get())
        assertEquals(0, catalogs.get())
        val executor = Executors.newFixedThreadPool(2)
        val start = CountDownLatch(1)
        try {
            val widget = executor.submit(Callable { start.await(); publicResources.dictionary to publicResources.images })
            val interactive = executor.submit(Callable { start.await(); services.interactive })
            start.countDown()
            val widgetPair = widget.get(5, TimeUnit.SECONDS)
            val appPair = interactive.get(5, TimeUnit.SECONDS)
            assertSame(widgetDictionary, widgetPair.first)
            assertSame(widgetPair.first, appPair.first)
            assertSame(widgetPair.second, appPair.second)
            assertEquals(1, dictionaries.get())
            assertEquals(1, catalogs.get())
            assertEquals(1, interactiveCreated.get())
        } finally {
            start.countDown()
            executor.shutdownNow()
        }
    }

    @Test fun racingInteractiveAndReminderStartsShareOneSettingsInstance() {
        val settingsCreated = AtomicInteger()
        val interactiveCreated = AtomicInteger()
        val services = LocalAppServices(
            settingsFactory = { settingsCreated.incrementAndGet(); Any() },
            interactiveFactory = { settings -> interactiveCreated.incrementAndGet(); Interactive(settings) },
        )
        val executor = Executors.newFixedThreadPool(3)
        val start = CountDownLatch(1)
        try {
            val reminder = executor.submit(Callable { start.await(); services.settings })
            val interactiveA = executor.submit(Callable { start.await(); services.interactive })
            val interactiveB = executor.submit(Callable { start.await(); services.interactive })
            start.countDown()
            val first = interactiveA.get(5, TimeUnit.SECONDS)
            val second = interactiveB.get(5, TimeUnit.SECONDS)
            assertSame(first, second)
            assertSame(reminder.get(5, TimeUnit.SECONDS), first.settings)
            assertSame(services.settings, first.settings)
            assertEquals(1, settingsCreated.get())
            assertEquals(1, interactiveCreated.get())
        } finally {
            start.countDown()
            executor.shutdownNow()
        }
    }
}
