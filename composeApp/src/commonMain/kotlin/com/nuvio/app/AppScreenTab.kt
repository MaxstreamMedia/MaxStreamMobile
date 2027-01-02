package com.nuvio.app

import com.nuvio.app.core.ui.NativeNavigationTab

enum class AppScreenTab {
    Home,
    Search,
    Omni,
    Library,
    Settings,
    ;

    companion object {
        fun fromName(name: String): AppScreenTab =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: Home
    }
}

internal fun resolveLandingTab(requestedTab: AppScreenTab, omniAvailable: Boolean): AppScreenTab = when {
    requestedTab == AppScreenTab.Home && omniAvailable -> AppScreenTab.Omni
    requestedTab == AppScreenTab.Omni && !omniAvailable -> AppScreenTab.Home
    else -> requestedTab
}

internal fun orderedPrimaryTabs(omniAvailable: Boolean): List<AppScreenTab> = if (omniAvailable) {
    listOf(
        AppScreenTab.Omni,
        AppScreenTab.Search,
        AppScreenTab.Home,
        AppScreenTab.Library,
        AppScreenTab.Settings,
    )
} else {
    listOf(
        AppScreenTab.Home,
        AppScreenTab.Search,
        AppScreenTab.Library,
        AppScreenTab.Settings,
    )
}

internal fun AppScreenTab.toNativeNavigationTab(): NativeNavigationTab = when (this) {
    AppScreenTab.Home -> NativeNavigationTab.Home
    AppScreenTab.Search -> NativeNavigationTab.Search
    AppScreenTab.Omni -> NativeNavigationTab.Home
    AppScreenTab.Library -> NativeNavigationTab.Library
    AppScreenTab.Settings -> NativeNavigationTab.Settings
}

internal fun NativeNavigationTab.toAppScreenTab(): AppScreenTab = when (this) {
    NativeNavigationTab.Home -> AppScreenTab.Home
    NativeNavigationTab.Search -> AppScreenTab.Search
    NativeNavigationTab.Library -> AppScreenTab.Library
    NativeNavigationTab.Settings -> AppScreenTab.Settings
}
