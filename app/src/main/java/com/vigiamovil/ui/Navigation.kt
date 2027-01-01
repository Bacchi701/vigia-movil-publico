package com.vigiamovil.ui

/** Las pantallas de Vigía. [route] es lo que se guarda en la pila para sobrevivir a que Android cierre la app. */
sealed class Screen(val route: String) {
    data object Summary : Screen("summary")
    data object Sensitive : Screen("sensitive")
    data object Apps : Screen("apps")
    data object Network : Screen("network")
    data object Device : Screen("device")
    data object Protection : Screen("protection")
    data object Alerts : Screen("alerts")
    data object Permissions : Screen("permissions")
    data object Backup : Screen("backup")
    data object Shizuku : Screen("shizuku")
    data class Detail(val packageName: String) : Screen(DETAIL + packageName)
}

private const val DETAIL = "app:"

fun screenFor(route: String): Screen = when {
    route.startsWith(DETAIL) -> Screen.Detail(route.removePrefix(DETAIL))
    route == Screen.Sensitive.route -> Screen.Sensitive
    route == Screen.Apps.route -> Screen.Apps
    route == Screen.Network.route -> Screen.Network
    route == Screen.Device.route -> Screen.Device
    route == Screen.Protection.route -> Screen.Protection
    route == Screen.Alerts.route -> Screen.Alerts
    route == Screen.Permissions.route -> Screen.Permissions
    route == Screen.Backup.route -> Screen.Backup
    route == Screen.Shizuku.route -> Screen.Shizuku
    else -> Screen.Summary
}

/** La pila va de Resumen a la pantalla visible. */
fun push(stack: List<String>, screen: Screen): List<String> =
    if (stack.last() == screen.route) stack else stack + screen.route

fun pop(stack: List<String>): List<String> = if (stack.size > 1) stack.dropLast(1) else stack

/** Cambiar de pestaña deja debajo solo Resumen: "atrás" vuelve allí y desde allí sale de la app. */
fun selectTab(tab: Screen): List<String> =
    if (tab == Screen.Summary) listOf(tab.route) else listOf(Screen.Summary.route, tab.route)
