package com.moviro.app.data.download

import org.junit.Assert.*
import org.junit.Test

class DownloadPermissionsTest {
    @Test fun legacyPublicExportRequiresStorageGrant() {
        for (sdk in 24..28) {
            assertEquals(listOf(DownloadPermissions.STORAGE), DownloadPermissions.requests(sdk))
            assertFalse(DownloadPermissions.canExport(sdk, false))
            assertTrue(DownloadPermissions.canExport(sdk, true))
        }
    }
    @Test fun scopedStorageDoesNotRequireReadOrWritePermission() {
        for (sdk in 29..32) {
            assertTrue(DownloadPermissions.requests(sdk).isEmpty())
            assertTrue(DownloadPermissions.canExport(sdk, false))
        }
    }
    @Test fun notificationDenialDoesNotBlockModernExport() {
        for (sdk in 33..36) {
            assertEquals(listOf(DownloadPermissions.NOTIFICATIONS), DownloadPermissions.requests(sdk))
            assertTrue(DownloadPermissions.canExport(sdk, false))
        }
    }

    @Test fun deniedLegacyWriteCanBeRequestedAgainOrRequiresSettingsAfterPermanentDenial() {
        assertEquals(StorageAccess.REQUEST, DownloadPermissions.storageAccess(28, false, asked = false, rationale = false))
        assertEquals(StorageAccess.REQUEST, DownloadPermissions.storageAccess(28, false, asked = true, rationale = true))
        assertEquals(StorageAccess.SETTINGS, DownloadPermissions.storageAccess(28, false, asked = true, rationale = false))
        assertEquals(StorageAccess.GRANTED, DownloadPermissions.storageAccess(28, true, asked = true, rationale = false))
        assertEquals(StorageAccess.SETTINGS, DownloadPermissions.storageAccess(28, false, asked = true, rationale = false))
        for (sdk in listOf(29, 33, 36)) {
            assertEquals(StorageAccess.GRANTED, DownloadPermissions.storageAccess(sdk, false, asked = true, rationale = false))
        }
    }
}
