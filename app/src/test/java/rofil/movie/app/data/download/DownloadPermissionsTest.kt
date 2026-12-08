package rofil.movie.app.data.download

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
}
