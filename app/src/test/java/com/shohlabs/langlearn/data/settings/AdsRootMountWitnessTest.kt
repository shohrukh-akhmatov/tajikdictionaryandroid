package com.shohlabs.langlearn.data.settings

import com.shohlabs.langlearn.data.user.LearnStoreActivations
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AdsRootMountWitnessTest {
    @Test fun actualMountedIdentityChangesBeforeSameIdClearAndAwayBack() = runBlocking {
        val a = Any()
        val b = Any()
        val registry = mapOf("a" to a, "b" to b)
        val stores = LearnStoreActivations<Any>()
        assertNull(stores.witnesses.first())
        stores.didSwitch("a", a)
        val first = requireNotNull(stores.current("a", a, true, registry))
        assertSame(first.witness, stores.witnesses.first())
        stores.revokeForClear(a)
        val replaced = requireNotNull(stores.current("a", a, true, registry))
        assertNotSame(first, replaced)
        assertNotSame(first.witness, stores.witnesses.first())
        assertSame(replaced.witness, stores.witnesses.first())
        stores.willSwitch("b")
        assertNull(stores.witnesses.first())
        assertNull(stores.current("a", a, true, registry))
        stores.didSwitch("b", b)
        assertNotSame(replaced.witness, stores.witnesses.first())
        stores.willSwitch("a")
        stores.didSwitch("a", a)
        val returned = requireNotNull(stores.current("a", a, true, registry))
        assertNotSame(first, returned)
        assertNotSame(replaced, returned)
        assertSame(returned.witness, stores.witnesses.first())
        assertNull(stores.current("a", a, false, registry))
        assertNull(stores.current("a", a, true, mapOf("a" to a, "alias" to a)))
    }
}
