/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.feature.library.LibraryRoute
import com.nextcloud.photos.feature.library.search.SearchRoute
import com.nextcloud.photos.feature.settings.LicensesScreen
import com.nextcloud.photos.home.CollectionsScreen
import com.nextcloud.photos.home.HomeScreen
import com.nextcloud.photos.home.MainTab
import com.nextcloud.photos.home.MainTabs
import com.nextcloud.photos.images.rememberTileImageLoader
import com.nextcloud.photos.images.rememberViewerImage
import com.nextcloud.photos.navigation.AboutRoute
import com.nextcloud.photos.navigation.AccountsRoute
import com.nextcloud.photos.navigation.CollectionRoute
import com.nextcloud.photos.navigation.HomeRoute
import com.nextcloud.photos.navigation.LicensesRoute
import com.nextcloud.photos.navigation.LoginRoute
import com.nextcloud.photos.navigation.ServerInfoRoute
import com.nextcloud.photos.navigation.SettingsRoute
import com.nextcloud.photos.navigation.TimelineFoldersRoute
import com.nextcloud.photos.navigation.ViewerRoute
import com.nextcloud.photos.feature.login.LoginRoute as LoginScreen
import com.nextcloud.photos.feature.settings.AboutRoute as AboutScreenRoute
import com.nextcloud.photos.feature.settings.AccountsRoute as AccountsScreenRoute
import com.nextcloud.photos.feature.settings.ServerInfoRoute as ServerInfoScreenRoute
import com.nextcloud.photos.feature.settings.SettingsRoute as SettingsScreenRoute
import com.nextcloud.photos.feature.settings.TimelineFoldersRoute as TimelineFoldersScreenRoute
import com.nextcloud.photos.feature.viewer.ViewerRoute as ViewerScreenRoute

/**
 * Root of the UI: sign-in while there is no account, otherwise the navigation graph (SPEC §4.1, §6.1).
 *
 * @param loginLink an nc://login link the app was opened with; [onLoginLinkConsumed] is called once it is shown
 */
@Composable
fun PhotosApp(
    loginLink: String?,
    onLoginLinkConsumed: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AppViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val wipedAccount by viewModel.wipedAccount.collectAsStateWithLifecycle()
    wipedAccount?.let { label ->
        AlertDialog(
            onDismissRequest = viewModel::dismissWipeNotice,
            title = { Text(stringResource(R.string.remote_wipe_title)) },
            text = { Text(stringResource(R.string.remote_wipe_message, label)) },
            confirmButton = {
                TextButton(onClick = viewModel::dismissWipeNotice) { Text(stringResource(R.string.ok)) }
            },
        )
    }
    val certificate by viewModel.untrustedCertificate.collectAsStateWithLifecycle()
    certificate?.let { details ->
        CertificateDialog(details, onAnswer = viewModel::answerCertificate)
    }
    Surface(modifier = modifier.fillMaxSize()) {
        when (val current = state) {
            AppUiState.Loading -> Unit

            AppUiState.SignedOut -> {
                LaunchedEffect(loginLink) { if (loginLink != null) onLoginLinkConsumed() }
                LoginScreen(onSignedIn = {}, loginLink = loginLink)
            }

            is AppUiState.SignedIn -> SignedInApp(
                state = current,
                loginLink = loginLink,
                onLoginLinkConsumed = onLoginLinkConsumed,
                onSwitchAccount = viewModel::switchTo,
                onRemoveAccount = viewModel::remove,
            )
        }
    }
}

@Composable
private fun SignedInApp(
    state: AppUiState.SignedIn,
    loginLink: String?,
    onLoginLinkConsumed: () -> Unit,
    onSwitchAccount: (AccountId) -> Unit,
    onRemoveAccount: (AccountId) -> Unit,
) {
    val backStack = rememberNavBackStack(HomeRoute)
    val imageLoader = SingletonImageLoader.get(LocalPlatformContext.current)
    val tileImages = rememberTileImageLoader(state.current, imageLoader)
    val viewerImage = rememberViewerImage(state.current, imageLoader)
    LaunchedEffect(loginLink) {
        if (loginLink != null) {
            backStack.add(LoginRoute(loginLink))
            onLoginLinkConsumed()
        }
    }
    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entry<HomeRoute> {
                HomeScreen(
                    current = state.current,
                    accounts = state.accounts,
                    needsLogin = state.needsLogin,
                    onSwitchAccount = onSwitchAccount,
                    onAddAccount = { backStack.add(LoginRoute()) },
                    onRemoveAccount = onRemoveAccount,
                    onOpenSettings = { backStack.add(SettingsRoute) },
                    onManageAccounts = { backStack.add(AccountsRoute) },
                ) { actions ->
                    MainTabs { tab ->
                        when (tab) {
                            MainTab.LIBRARY -> LibraryRoute(
                                images = tileImages,
                                onOpenPhoto = { backStack.add(ViewerRoute(it)) },
                                actions = actions,
                                onLogIn = { backStack.add(LoginRoute()) },
                            )

                            MainTab.COLLECTIONS -> CollectionsScreen(
                                onOpen = { backStack.add(CollectionRoute(it)) },
                                online = state.online,
                                actions = actions,
                            )

                            MainTab.SEARCH -> SearchRoute(images = tileImages, onOpenPhoto = {
                                backStack.add(ViewerRoute(it))
                            })
                        }
                    }
                }
            }
            entry<CollectionRoute> { route ->
                LibraryRoute(
                    images = tileImages,
                    onOpenPhoto = { backStack.add(ViewerRoute(it)) },
                    fixedFilter = route.filter,
                    onBack = { backStack.removeLastOrNull() },
                    onLogIn = { backStack.add(LoginRoute()) },
                )
            }
            entry<ViewerRoute> { route ->
                ViewerScreenRoute(fileId = route.fileId, image = viewerImage, onClose = {
                    backStack.removeLastOrNull()
                })
            }
            entry<SettingsRoute> {
                SettingsScreenRoute(
                    onBack = { backStack.removeLastOrNull() },
                    onOpenAccounts = { backStack.add(AccountsRoute) },
                    onOpenServerInfo = { backStack.add(ServerInfoRoute) },
                    onOpenAbout = { backStack.add(AboutRoute) },
                    onOpenTimelineFolders = { backStack.add(TimelineFoldersRoute) },
                )
            }
            entry<TimelineFoldersRoute> { TimelineFoldersScreenRoute(onBack = { backStack.removeLastOrNull() }) }
            entry<AccountsRoute> {
                AccountsScreenRoute(onBack = {
                    backStack.removeLastOrNull()
                }, onAddAccount = { backStack.add(LoginRoute()) })
            }
            entry<ServerInfoRoute> { ServerInfoScreenRoute(onBack = { backStack.removeLastOrNull() }) }
            entry<AboutRoute> {
                AboutScreenRoute(onBack = {
                    backStack.removeLastOrNull()
                }, onOpenLicenses = { backStack.add(LicensesRoute) })
            }
            entry<LicensesRoute> {
                LicensesScreen(librariesResource = R.raw.aboutlibraries, onBack = { backStack.removeLastOrNull() })
            }
            entry<LoginRoute> { route ->
                LoginScreen(
                    onSignedIn = { backStack.removeLastOrNull() },
                    loginLink = route.loginLink,
                )
            }
        },
    )
}
