package com.shohlabs.langlearn.ui.settings

import org.junit.Assert.*
import org.junit.Test

class SettingsBackupPickerLeaseTest {
    @Test fun oldSameKindRegistryResultCannotAuthorizeNewGenerationAfterRecreation() {
        val old = SettingsBackupPickerLease(SettingsBackupPickerKind.EXPORT, "old-registration")
        val next = SettingsBackupPickerLease(SettingsBackupPickerKind.EXPORT, "new-registration")
        assertTrue(old.launched())
        // Old registration is retired on disposal; the old callback still
        // carries old's object/key. Even if delivered it cannot adopt new.
        old.revoke()
        assertTrue(next.launched())
        assertFalse(old.receive(next, SettingsBackupPickerKind.EXPORT, old.resultKey))
        assertFalse(next.receive(old, SettingsBackupPickerKind.EXPORT, old.resultKey))
        assertFalse(next.receive(next, SettingsBackupPickerKind.EXPORT, old.resultKey))
        assertFalse(old.receive(null, SettingsBackupPickerKind.EXPORT, old.resultKey))
        assertFalse(next.canProcess)
        assertTrue(next.receive(next, SettingsBackupPickerKind.EXPORT, next.resultKey))
        assertTrue(next.canProcess)
        assertFalse(old.canProcess)
        old.finish()
        assertTrue(next.canProcess)
    }

    @Test fun onlyOneMatchingCallbackCanStartProcessing() {
        val export = SettingsBackupPickerLease(SettingsBackupPickerKind.EXPORT)
        assertTrue(export.current)
        assertFalse(export.canProcess)
        assertFalse(export.receive(export, SettingsBackupPickerKind.EXPORT, export.resultKey))
        assertTrue(export.launched())
        assertFalse(export.launched())
        assertFalse(export.receive(export, SettingsBackupPickerKind.INSPECT, export.resultKey))
        assertFalse(export.canProcess)
        assertTrue(export.receive(export, SettingsBackupPickerKind.EXPORT, export.resultKey))
        assertTrue(export.canProcess)
        assertFalse(export.receive(export, SettingsBackupPickerKind.EXPORT, export.resultKey))
        export.finish()
        assertFalse(export.current)
        assertFalse(export.canProcess)
        assertFalse(export.launched())
        assertFalse(export.receive(export, SettingsBackupPickerKind.EXPORT, export.resultKey))
    }

    @Test fun revokedPickerDrainsExactCallbackWithoutAuthorizingWork() {
        val old = SettingsBackupPickerLease(SettingsBackupPickerKind.INSPECT)
        assertTrue(old.launched())
        old.revoke()
        assertFalse(old.current)
        assertFalse(old.canProcess)
        assertFalse(old.receive(old, SettingsBackupPickerKind.EXPORT, old.resultKey))
        assertTrue(old.receive(old, SettingsBackupPickerKind.INSPECT, old.resultKey))
        assertFalse(old.canProcess)
        assertFalse(old.receive(old, SettingsBackupPickerKind.INSPECT, old.resultKey))
        old.finish()
        val next = SettingsBackupPickerLease(SettingsBackupPickerKind.INSPECT)
        assertTrue(next.launched())
        assertFalse(old.receive(old, SettingsBackupPickerKind.INSPECT, old.resultKey))
        assertTrue(next.receive(next, SettingsBackupPickerKind.INSPECT, next.resultKey))
        assertTrue(next.canProcess)
    }

    @Test fun revocationBeforeLaunchOrDuringProcessingCannotReenableLease() {
        val pending = SettingsBackupPickerLease(SettingsBackupPickerKind.EXPORT)
        pending.revoke()
        assertFalse(pending.launched())
        assertFalse(pending.canProcess)
        val processing = SettingsBackupPickerLease(SettingsBackupPickerKind.EXPORT)
        assertTrue(processing.launched())
        assertTrue(processing.receive(processing, SettingsBackupPickerKind.EXPORT, processing.resultKey))
        assertTrue(processing.canProcess)
        processing.revoke()
        assertFalse(processing.canProcess)
        assertFalse(processing.launched())
        assertFalse(processing.receive(processing, SettingsBackupPickerKind.EXPORT, processing.resultKey))
        processing.finish()
        assertFalse(processing.current)
    }
}
