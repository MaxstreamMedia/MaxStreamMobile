package com.nuvio.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.nuvio.app.features.omni.OmniBridge
import com.nuvio.app.features.omni.OmniSourceOverridesRepository
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.LocalNuvioBottomNavigationOverlayPadding
import com.nuvio.app.core.ui.LocalNuvioNavBarScrollState
import com.nuvio.app.core.ui.NuvioNavBarScrollState
import com.nuvio.app.core.ui.NuvioClassicNavigationBar
import com.nuvio.app.core.ui.FloatingNavigationBar
import com.nuvio.app.core.ui.FloatingNavigationItem
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.rememberNuvioNavBarScrollState
import com.nuvio.app.features.profiles.NuvioProfile
import com.nuvio.app.features.profiles.ProfileSwitcherTab
import com.nuvio.app.features.settings.NavBarStyle
import com.nuvio.app.features.settings.ThemeSettingsRepository
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_nav_home
import nuvio.composeapp.generated.resources.compose_nav_library
import nuvio.composeapp.generated.resources.compose_nav_profile
import nuvio.composeapp.generated.resources.compose_nav_search
import nuvio.composeapp.generated.resources.sidebar_library
import nuvio.composeapp.generated.resources.sidebar_search
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MainTabsDestination(
    selectedTab: AppScreenTab,
    initialHomeReady: Boolean,
    rootRouteActive: Boolean,
    useTabletFloatingTabBar: Boolean,
    useNativeNavigation: Boolean,
    useNativeTabBar: Boolean,
    liquidGlassNativeTabBarSupported: Boolean,
    liquidGlassNativeTabBarEnabled: Boolean,
    requests: AppTabRequests,
    state: AppTabState,
    actions: (isTabletLayout: Boolean) -> AppTabActions,
    onBack: () -> Unit,
    onTabSelected: (AppScreenTab) -> Unit,
    onProfileSelected: (NuvioProfile) -> Unit,
    onAddProfileRequested: () -> Unit,
) {
    PlatformBackHandler(enabled = rootRouteActive, onBack = onBack)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isTabletLayout = useTabletFloatingTabBar || maxWidth >= 768.dp
        val tabActions = remember(actions, isTabletLayout) { actions(isTabletLayout) }
        val useNativeBottomTabs = if (useNativeNavigation) {
            useNativeTabBar
        } else {
            liquidGlassNativeTabBarSupported && liquidGlassNativeTabBarEnabled && initialHomeReady
        }
        val tabsRouteActive = rootRouteActive
        val navBarScrollState = rememberNuvioNavBarScrollState()
        val navBarHazeState = rememberHazeState()
        val navBarStyleSetting by remember { ThemeSettingsRepository.navBarStyle }.collectAsStateWithLifecycle()
        val navBarGlowEnabled by ThemeSettingsRepository.navBarGlowEnabled.collectAsStateWithLifecycle()
        var omniAvailable by remember { mutableStateOf(false) }
        var hasAutoSwitchedToOmni by remember { mutableStateOf(false) }
        LaunchedEffect(selectedTab) {
            OmniSourceOverridesRepository.refresh()
            val allowed = OmniSourceOverridesRepository.filterProviders(OmniBridge.listProviders())
            val available = OmniBridge.isSupported && allowed.isNotEmpty()
            omniAvailable = available
            if (available && !hasAutoSwitchedToOmni && selectedTab == AppScreenTab.Home) {
                hasAutoSwitchedToOmni = true
                onTabSelected(AppScreenTab.Omni)
            } else if (!available && selectedTab == AppScreenTab.Omni) {
                onTabSelected(AppScreenTab.Home)
            }
        }
        val floatingNavigationItems = buildList {
            if (omniAvailable) {
                add(
                    FloatingNavigationItem(
                        selected = selectedTab == AppScreenTab.Omni,
                        onClick = { onTabSelected(AppScreenTab.Omni) },
                        icon = Icons.Filled.Home,
                        label = "Omni Hub",
                    )
                )
                add(
                    FloatingNavigationItem(
                        selected = selectedTab == AppScreenTab.Search,
                        onClick = { onTabSelected(AppScreenTab.Search) },
                        drawable = Res.drawable.sidebar_search,
                        label = stringResource(Res.string.compose_nav_search),
                    )
                )
                add(
                    FloatingNavigationItem(
                        selected = selectedTab == AppScreenTab.Home,
                        onClick = { onTabSelected(AppScreenTab.Home) },
                        icon = Icons.Rounded.Explore,
                        label = stringResource(Res.string.compose_nav_home),
                    )
                )
            } else {
                add(
                    FloatingNavigationItem(
                        selected = selectedTab == AppScreenTab.Home,
                        onClick = { onTabSelected(AppScreenTab.Home) },
                        icon = Icons.Filled.Home,
                        label = stringResource(Res.string.compose_nav_home),
                    )
                )
                add(
                    FloatingNavigationItem(
                        selected = selectedTab == AppScreenTab.Search,
                        onClick = { onTabSelected(AppScreenTab.Search) },
                        drawable = Res.drawable.sidebar_search,
                        label = stringResource(Res.string.compose_nav_search),
                    )
                )
            }
            add(
                FloatingNavigationItem(
                    selected = selectedTab == AppScreenTab.Library,
                    onClick = { onTabSelected(AppScreenTab.Library) },
                    drawable = Res.drawable.sidebar_library,
                    label = stringResource(Res.string.compose_nav_library),
                )
            )
            add(
                FloatingNavigationItem(
                    selected = selectedTab == AppScreenTab.Settings,
                    onClick = { onTabSelected(AppScreenTab.Settings) },
                    label = stringResource(Res.string.compose_nav_profile),
                    content = { onClick ->
                        ProfileSwitcherTab(
                            selected = selectedTab == AppScreenTab.Settings,
                            onClick = onClick,
                            onProfileSelected = onProfileSelected,
                            onAddProfileRequested = onAddProfileRequested,
                            hazeState = navBarHazeState,
                            popupBelowAnchor = isTabletLayout,
                        )
                    },
                )
            )
        }

        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .alpha(if (initialHomeReady) 1f else 0f),
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0),
            bottomBar = {
                if (!isTabletLayout && !useNativeBottomTabs && navBarStyleSetting == NavBarStyle.CLASSIC) {
                    NuvioClassicNavigationBar {
                        if (omniAvailable) {
                            NavItem(
                                selected = selectedTab == AppScreenTab.Omni,
                                onClick = { onTabSelected(AppScreenTab.Omni) },
                                icon = Icons.Filled.Home,
                                contentDescription = "Omni Hub",
                            )
                            NavItem(
                                selected = selectedTab == AppScreenTab.Search,
                                onClick = { onTabSelected(AppScreenTab.Search) },
                                icon = Res.drawable.sidebar_search,
                                contentDescription = stringResource(Res.string.compose_nav_search),
                            )
                            NavItem(
                                selected = selectedTab == AppScreenTab.Home,
                                onClick = { onTabSelected(AppScreenTab.Home) },
                                icon = Icons.Rounded.Explore,
                                contentDescription = stringResource(Res.string.compose_nav_home),
                            )
                        } else {
                            NavItem(
                                selected = selectedTab == AppScreenTab.Home,
                                onClick = { onTabSelected(AppScreenTab.Home) },
                                icon = Icons.Filled.Home,
                                contentDescription = stringResource(Res.string.compose_nav_home),
                            )
                            NavItem(
                                selected = selectedTab == AppScreenTab.Search,
                                onClick = { onTabSelected(AppScreenTab.Search) },
                                icon = Res.drawable.sidebar_search,
                                contentDescription = stringResource(Res.string.compose_nav_search),
                            )
                        }
                        NavItem(
                            selected = selectedTab == AppScreenTab.Library,
                            onClick = { onTabSelected(AppScreenTab.Library) },
                            icon = Res.drawable.sidebar_library,
                            contentDescription = stringResource(Res.string.compose_nav_library),
                        )
                        NavItem(
                            selected = selectedTab == AppScreenTab.Settings,
                            onClick = { onTabSelected(AppScreenTab.Settings) },
                        ) {
                            ProfileSwitcherTab(
                                selected = selectedTab == AppScreenTab.Settings,
                                onClick = { onTabSelected(AppScreenTab.Settings) },
                                onProfileSelected = onProfileSelected,
                                onAddProfileRequested = onAddProfileRequested,
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize()) {
                CompositionLocalProvider(
                    LocalNuvioBottomNavigationOverlayPadding provides if (useNativeBottomTabs) 49.dp else if (!isTabletLayout && navBarStyleSetting != NavBarStyle.CLASSIC) 72.dp else 0.dp,
                    LocalNuvioNavBarScrollState provides navBarScrollState,
                ) {
                    AppTabHost(
                        selectedTab = selectedTab,
                        requests = requests,
                        state = state,
                        actions = tabActions,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (isTabletLayout || navBarStyleSetting != NavBarStyle.CLASSIC) Modifier.hazeSource(state = navBarHazeState) else Modifier)
                            .then(if (navBarStyleSetting == NavBarStyle.ADAPTIVE) Modifier.nestedScroll(navBarScrollState.nestedScrollConnection) else Modifier)
                            .padding(innerPadding),
                    )
                }

                if (isTabletLayout && !useNativeBottomTabs) {
                    val tabletNavBarScrollState = remember { NuvioNavBarScrollState().apply { collapse() } }
                    FloatingNavigationBar(
                        modifier = Modifier.align(Alignment.TopCenter).widthIn(max = 416.dp),
                        scrollState = tabletNavBarScrollState,
                        hazeState = navBarHazeState,
                        contentPadding = PaddingValues(
                            top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 10.dp,
                            bottom = 8.dp,
                        ),
                        compactSize = true,
                        items = floatingNavigationItems,
                        glowEnabled = navBarGlowEnabled,
                    )
                }

                if (!isTabletLayout && !useNativeBottomTabs && navBarStyleSetting != NavBarStyle.CLASSIC) {
                    when (navBarStyleSetting) {
                        NavBarStyle.EXPANDED -> navBarScrollState.expand()
                        NavBarStyle.COMPACT -> navBarScrollState.collapse()
                        else -> {}
                    }
                    FloatingNavigationBar(
                        modifier = Modifier.align(Alignment.BottomCenter),
                        scrollState = navBarScrollState,
                        hazeState = navBarHazeState,
                        items = floatingNavigationItems,
                        glowEnabled = navBarGlowEnabled,
                    )
                }
            }
        }
    }
}
