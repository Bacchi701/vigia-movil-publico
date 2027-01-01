package com.vigiamovil.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import com.vigiamovil.R
import com.vigiamovil.ui.common.controlViewModel
import com.vigiamovil.ui.common.repositoryViewModel
import com.vigiamovil.ui.screens.AlertsScreen
import com.vigiamovil.ui.screens.AppDetailScreen
import com.vigiamovil.ui.screens.AppDetailViewModel
import com.vigiamovil.ui.screens.AppsScreen
import com.vigiamovil.ui.screens.BackupScreen
import com.vigiamovil.ui.screens.BackupViewModel
import com.vigiamovil.ui.screens.DeviceScreen
import com.vigiamovil.ui.screens.DeviceViewModel
import com.vigiamovil.ui.screens.NetworkScreen
import com.vigiamovil.ui.screens.NetworkViewModel
import com.vigiamovil.ui.screens.Period
import com.vigiamovil.ui.screens.PermissionsScreen
import com.vigiamovil.ui.screens.ProtectionScreen
import com.vigiamovil.ui.screens.SensitiveScreen
import com.vigiamovil.ui.screens.SensitiveViewModel
import com.vigiamovil.ui.screens.ShizukuScreen
import com.vigiamovil.ui.screens.ShizukuViewModel
import com.vigiamovil.ui.screens.SummaryScreen
import com.vigiamovil.ui.screens.TimelineFilter

private class Tab(val screen: Screen, @StringRes val label: Int, @DrawableRes val icon: Int)

private val TABS = listOf(
    Tab(Screen.Summary, R.string.tab_summary, R.drawable.ic_home),
    Tab(Screen.Sensitive, R.string.tab_sensitive, R.drawable.ic_eye),
    Tab(Screen.Apps, R.string.tab_apps, R.drawable.ic_apps),
    Tab(Screen.Network, R.string.tab_network, R.drawable.ic_network),
    Tab(Screen.Device, R.string.tab_device, R.drawable.ic_phone),
)

/** La barra inferior, la pila de pantallas y la lectura al abrir. */
@Composable
fun VigiaApp() {
    val main = repositoryViewModel { MainViewModel(it) }
    val mainState by main.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { main.onResume() }

    var stack by rememberSaveable { mutableStateOf(listOf(Screen.Summary.route)) }
    val saved = rememberSaveableStateHolder()
    val screen = screenFor(stack.last())

    fun go(next: List<String>) {
        // Lo que se cierra olvida su posición: al volver a abrirlo empieza arriba.
        stack.filter { it !in next && TABS.none { tab -> tab.screen.route == it } }.forEach(saved::removeState)
        stack = next
    }
    val open = { target: Screen -> go(push(stack, target)) }
    val openApp = { packageName: String -> open(Screen.Detail(packageName)) }
    val openPermissions = { open(Screen.Permissions) }
    val openShizuku = { open(Screen.Shizuku) }
    val back = { go(pop(stack)) }
    // En Resumen queda desactivado, así el gesto de "atrás" sale de la app con su animación.
    BackHandler(enabled = stack.size > 1, onBack = back)

    val sensitive = repositoryViewModel { SensitiveViewModel(it) }

    Scaffold(
        bottomBar = {
            // La pestaña marcada es la que está debajo de la pantalla abierta.
            val current = stack.getOrNull(1)?.let { route -> TABS.find { it.screen.route == route } } ?: TABS.first()
            NavigationBar {
                TABS.forEach { tab ->
                    NavigationBarItem(
                        selected = tab == current,
                        onClick = { go(selectTab(tab.screen)) },
                        icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                        label = { Text(stringResource(tab.label), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
        },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        Box(
            Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        ) {
            saved.SaveableStateProvider(screen.route) {
                when (screen) {
                    Screen.Summary -> SummaryScreen(
                        main = mainState,
                        onRefresh = main::collect,
                        onResource = { today ->
                            sensitive.setFilter(TimelineFilter(today.resource, Period.TODAY))
                            // Empieza arriba, con el filtro a la vista.
                            saved.removeState(Screen.Sensitive.route)
                            go(selectTab(Screen.Sensitive))
                        },
                        onApp = openApp,
                        onAlerts = { open(Screen.Alerts) },
                        onProtection = { open(Screen.Protection) },
                        onPermissions = openPermissions,
                        onBackup = { open(Screen.Backup) },
                    )

                    Screen.Sensitive ->
                        SensitiveScreen(sensitive, mainState, main::collect, openApp, openPermissions)

                    Screen.Apps -> AppsScreen(mainState, openApp, openPermissions)

                    Screen.Network -> NetworkScreen(
                        repositoryViewModel { NetworkViewModel(it) },
                        mainState,
                        openApp,
                        openPermissions,
                        openShizuku,
                    )

                    Screen.Device -> DeviceScreen(
                        repositoryViewModel { DeviceViewModel(it) },
                        mainState,
                        openApp,
                        openPermissions,
                        openShizuku,
                    )

                    Screen.Protection -> ProtectionScreen(back)
                    Screen.Alerts -> AlertsScreen(mainState, back, main::collect, openApp, openPermissions)
                    Screen.Permissions -> PermissionsScreen(
                        mainState.grants,
                        back,
                        main::onResume,
                        main::batteryUnrestricted,
                        openShizuku,
                    )
                    Screen.Shizuku -> ShizukuScreen(
                        controlViewModel { ShizukuViewModel(it) },
                        mainState.grants,
                        back,
                        main::onResume,
                    )
                    Screen.Backup -> BackupScreen(
                        repositoryViewModel { BackupViewModel(it, createSavedStateHandle()) },
                        back,
                    )
                    is Screen.Detail -> AppDetailScreen(
                        repositoryViewModel { AppDetailViewModel(it) },
                        screen.packageName,
                        mainState,
                        back,
                        openPermissions,
                        openShizuku,
                    )
                }
            }
        }
    }
}
