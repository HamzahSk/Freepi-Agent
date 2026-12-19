package com.moviro.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.moviro.app.ui.screens.ExtensionsScreen
import com.moviro.app.ui.screens.RepositorySourcesScreen
import com.moviro.app.ui.viewmodel.ExtensionsViewModel

internal fun NavGraphBuilder.extensionSettingsRoutes(navController: NavHostController, viewModel: ExtensionsViewModel) {
    composable(Routes.EXTENSIONS) {
        val state by viewModel.state.collectAsStateWithLifecycle()
        ExtensionsScreen(
            state = state,
            onBack = { navController.popBackStack() },
            onSync = { viewModel.sync() },
            validateUrl = viewModel::validateUrl,
            onAdd = viewModel::addRepository,
            onClearAddError = viewModel::clearAddError,
            onRemove = viewModel::removeRepository,
            onOpenRepository = { repoId -> navController.navigate(Routes.repoSources(repoId)) { launchSingleTop = true } },
            onSyncRepository = { viewModel.sync(repoId = it) },
            onNoticeShown = viewModel::noticeShown,
            onAllowAdultExtensions = viewModel::setAllowAdultExtensions,
            onClearExtensionCache = viewModel::clearCache,
        )
    }
    composable(Routes.REPO_SOURCES, arguments = listOf(navArgument("repoId") { type = NavType.StringType })) { entry ->
        val repoId = entry.arguments?.getString("repoId").orEmpty()
        val state by viewModel.state.collectAsStateWithLifecycle()
        var filters by remember(repoId) { mutableStateOf(viewModel.filtersFor(repoId)) }
        RepositorySourcesScreen(
            repoId = repoId,
            state = state,
            filters = filters,
            onFilter = { filters = it; viewModel.saveFilters(repoId, it) },
            onBack = { navController.popBackStack() },
            onSync = { viewModel.sync(repoId = repoId) },
            onInstall = viewModel::install,
            onRemove = viewModel::removeBundle,
            onToggle = viewModel::setEnabled,
            onSelect = viewModel::selectRepositorySource,
            onNoticeShown = viewModel::noticeShown,
        )
    }
}
