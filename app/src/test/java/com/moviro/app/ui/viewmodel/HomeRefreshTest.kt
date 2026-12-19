package com.moviro.app.ui.viewmodel

import androidx.lifecycle.viewModelScope
import com.moviro.app.R
import com.moviro.app.data.ExtensionCatalogState
import com.moviro.app.data.cloudstream.CsRepositorySnapshot
import com.moviro.app.data.cloudstream.ExtensionRepository
import com.moviro.app.data.model.FilterCatalog
import com.moviro.app.data.model.HomeData
import com.moviro.app.data.remote.NetworkUnavailableException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeRefreshTest {
    @Test fun switchingSourceDuringRegistryAndCatalogRequestsDoesNotPublishObsoleteResults() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val selection = MutableStateFlow(ExtensionCatalogState(selectedSource = "first", initialized = true))
        val registryReady = CompletableDeferred<Unit>()
        val catalogReady = CompletableDeferred<Unit>()
        val requests = mutableListOf<Pair<String, Boolean>>()
        var syncCount = 0
        var cancelCount = 0
        val vm = HomeViewModel(selection, syncRegistry = {
            syncCount++
            registryReady.await()
            selection.value
        }, loadCatalog = { source, force ->
            requests += source to force
            when (source) {
                "first", "second" -> try { awaitCancellation() } finally { cancelCount++ }
                else -> { catalogReady.await(); data(3) }
            }
        }, progress = flowOf(emptyList()))
        try {
            runCurrent()
            vm.refresh()
            vm.refresh()
            runCurrent()
            assertEquals(1, syncCount)
            assertTrue(vm.state.value.refreshing)
            selection.value = selection.value.copy(selectedSource = "second")
            runCurrent()
            assertEquals(listOf("first" to false), requests)
            assertNull(vm.state.value.data)

            registryReady.complete(Unit)
            runCurrent()
            assertEquals("second" to true, requests.last())
            assertTrue(vm.state.value.refreshing)
            selection.value = selection.value.copy(selectedSource = "third")
            runCurrent()
            assertEquals("third" to true, requests.last())
            assertEquals(2, cancelCount)
            assertTrue(vm.state.value.refreshing)

            catalogReady.complete(Unit)
            runCurrent()
            assertEquals(data(3), vm.state.value.data)
            assertFalse(vm.state.value.refreshing)
        } finally {
            vm.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test fun partialSyncKeepsAndReloadsTheUsableSourceWithAnExplicitNotice() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val selection = MutableStateFlow(ExtensionCatalogState(selectedSource = "cached", initialized = true))
        val vm = HomeViewModel(selection, syncRegistry = {
            selection.value = selection.value.copy(repositories = listOf(
                CsRepositorySnapshot(ExtensionRepository.fromUrl("https://offline.test/repo.json"), emptyList(),
                    NetworkUnavailableException(), fromCache = true),
                CsRepositorySnapshot(ExtensionRepository.fromUrl("https://online.test/repo.json"), emptyList()),
            ))
            selection.value
        }, loadCatalog = { source, force ->
            assertEquals("cached", source)
            data(if (force) 2 else 1)
        }, progress = flowOf(emptyList()))
        try {
            runCurrent()
            vm.refresh()
            runCurrent()
            assertEquals(data(2), vm.state.value.data)
            assertEquals(R.string.registry_partial, vm.state.value.syncNotice)
            assertFalse(vm.state.value.refreshing)
        } finally {
            vm.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    private fun data(stamp: Long) = HomeData(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
        FilterCatalog(emptyList(), emptyList(), emptyList(), emptyList()), stamp)
}
