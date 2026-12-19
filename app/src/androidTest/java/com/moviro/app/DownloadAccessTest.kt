package com.moviro.app

import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.moviro.app.data.download.DownloadPermissions
import com.moviro.app.ui.screens.rememberDownloadAccess
import com.moviro.app.ui.theme.MoviRoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DownloadAccessTest {
    @get:Rule val compose = createComposeRule()

    @Test @SdkSuppress(maxSdkVersion = 28)
    fun deniedGrantDoesNotEnqueueAndLaterGrantConsumesTheSelectedEpisodeOnce() {
        val registry = PermissionRegistry()
        val submitted = mutableListOf<String>()
        show(registry, submitted)
        compose.onNodeWithText("First fixture").performClick()
        compose.runOnIdle { registry.result(false) }
        compose.runOnIdle { assertEquals(emptyList<String>(), submitted) }
        compose.onNodeWithText("Second fixture").performClick()
        compose.runOnIdle { assertEquals(1, registry.launches) }
        compose.runOnIdle { registry.granted = true }
        compose.onNodeWithText("Second fixture").performClick()
        compose.runOnIdle { assertEquals(listOf("second"), submitted) }
        compose.runOnIdle { registry.granted = false }
        compose.onNodeWithText("First fixture").performClick()
        compose.runOnIdle { assertEquals(listOf("second"), submitted) }
    }

    @Test @SdkSuppress(maxSdkVersion = 28)
    fun grantingTheRuntimePromptDispatchesExactlyOnePendingAction() {
        val registry = PermissionRegistry()
        val submitted = mutableListOf<String>()
        show(registry, submitted)
        compose.onNodeWithText("Second fixture").performClick()
        compose.onNodeWithText("First fixture").performClick()
        compose.runOnIdle {
            assertEquals(1, registry.launches)
            registry.granted = true
            registry.result(true)
            registry.result(true)
            assertEquals(listOf("second"), submitted)
        }
    }

    @Test @SdkSuppress(minSdkVersion = 29)
    fun appOwnedMediaStoreNeedsNoRuntimeStorageGrant() {
        val registry = PermissionRegistry()
        val submitted = mutableListOf<String>()
        show(registry, submitted)
        compose.onNodeWithText("Second fixture").performClick()
        compose.runOnIdle {
            assertEquals(0, registry.launches)
            assertEquals(listOf("second"), submitted)
        }
    }

    private fun show(registry: PermissionRegistry, submitted: MutableList<String>) {
        compose.setContent {
            val context = LocalContext.current
            val wrapper = remember(context) { object : ContextWrapper(context) {
                override fun checkPermission(permission: String, pid: Int, uid: Int): Int = when (permission) {
                    DownloadPermissions.STORAGE -> if (registry.granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
                    else -> super.checkPermission(permission, pid, uid)
                }
            } }
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registry, LocalContext provides wrapper) {
                MoviRoTheme {
                    val access = rememberDownloadAccess { submitted += it }
                    Column {
                        Button(onClick = { access.request("first") }) { Text("First fixture") }
                        Button(onClick = { access.request("second") }) { Text("Second fixture") }
                    }
                }
            }
        }
    }

    private class PermissionRegistry : ActivityResultRegistry(), ActivityResultRegistryOwner {
        override val activityResultRegistry get() = this
        var granted = false
        var launches = 0
            private set
        private var code = 0

        override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
            assertEquals(DownloadPermissions.STORAGE, input)
            code = requestCode
            launches++
        }

        fun result(granted: Boolean) { dispatchResult(code, granted) }
    }
}
