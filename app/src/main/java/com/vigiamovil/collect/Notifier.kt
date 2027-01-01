package com.vigiamovil.collect

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import com.vigiamovil.R
import com.vigiamovil.core.model.Alert
import com.vigiamovil.core.model.AlertKind
import com.vigiamovil.core.model.SensitiveResource

private const val CHANNEL = "alerts"
private const val MAX_LINES = 6

/** Un aviso por recolección con las alertas nuevas. Si no hay permiso para notificar, no hace nada. */
class Notifier(private val context: Context) {
    fun notify(alerts: List<Alert>, labels: Map<String, String>) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.alerts_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )

        val lines = alerts.sortedByDescending { it.timeMillis }.map { text(it, labels) }
        // Texto que baja de línea: el nombre del paquete, que va al final, no se puede quedar cortado.
        val style = Notification.BigTextStyle().bigText(lines.take(MAX_LINES).joinToString("\n"))
        // La pantalla de inicio de la app, sin que la recolección conozca las pantallas.
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)

        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.resources.getQuantityString(R.plurals.new_alerts, alerts.size, alerts.size))
            .setContentText(lines.first())
            .setStyle(style)
            .setContentIntent(open?.let { PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE) })
            .setAutoCancel(true)
            .build()
        // Cada tanda tiene su número: una nueva no borra la que no se ha leído.
        manager.notify(alerts.first().key.hashCode(), notification)
    }

    /** El nombre lo elige la propia app y puede imitar a otra: detrás va su paquete. */
    private fun text(alert: Alert, labels: Map<String, String>): String {
        val packageName = alert.packageName.orEmpty()
        val label = labels[packageName]
        val app = label ?: packageName
        val text = when (alert.kind) {
            AlertKind.BACKGROUND_ACCESS ->
                context.getString(R.string.alert_background, app, resourceNames(alert.detail))
            AlertKind.NEW_APP_SENSITIVE ->
                context.getString(R.string.alert_new_app, app, resourceNames(alert.detail))
            AlertKind.NEW_ACCESSIBILITY -> context.getString(R.string.alert_accessibility, app)
            AlertKind.NEW_DEVICE_ADMIN -> context.getString(R.string.alert_device_admin, app)
            AlertKind.PERMISSION_GAINED ->
                context.getString(R.string.alert_permission_gained, app, resourceNames(alert.detail))
        }
        return if (label == null) text else context.getString(R.string.joined, text, packageName)
    }

    /** `detail` trae nombres de [SensitiveResource] separados por comas. */
    private fun resourceNames(detail: String?): String = detail.orEmpty().split(',').mapNotNull { name ->
        SensitiveResource.entries.find { it.name == name }?.let { context.getString(label(it)) }
    }.joinToString(", ")

    private fun label(resource: SensitiveResource): Int = when (resource) {
        SensitiveResource.CAMERA -> R.string.resource_camera
        SensitiveResource.MICROPHONE -> R.string.resource_microphone
        SensitiveResource.LOCATION -> R.string.resource_location
        SensitiveResource.PHOTOS_VIDEOS -> R.string.resource_photos_videos
        SensitiveResource.FILES -> R.string.resource_files
        SensitiveResource.CONTACTS -> R.string.resource_contacts
        SensitiveResource.CALL_LOG -> R.string.resource_call_log
        SensitiveResource.SMS -> R.string.resource_sms
        SensitiveResource.CALENDAR -> R.string.resource_calendar
        SensitiveResource.CLIPBOARD -> R.string.resource_clipboard
        SensitiveResource.BODY_SENSORS -> R.string.resource_body_sensors
    }
}
