package com.vigiamovil.ui.common

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.vigiamovil.R
import com.vigiamovil.core.model.LiveUse
import com.vigiamovil.core.model.ProcessState
import com.vigiamovil.core.model.SensitiveResource
import com.vigiamovil.core.model.SensorKind
import com.vigiamovil.core.model.UnavailableReason

val SensitiveResource.labelRes: Int
    @StringRes get() = when (this) {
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

val SensitiveResource.iconRes: Int
    @DrawableRes get() = when (this) {
        SensitiveResource.CAMERA -> R.drawable.ic_camera
        SensitiveResource.MICROPHONE -> R.drawable.ic_mic
        SensitiveResource.LOCATION -> R.drawable.ic_location
        SensitiveResource.PHOTOS_VIDEOS -> R.drawable.ic_photos
        SensitiveResource.FILES -> R.drawable.ic_files
        SensitiveResource.CONTACTS -> R.drawable.ic_contacts
        SensitiveResource.CALL_LOG -> R.drawable.ic_call
        SensitiveResource.SMS -> R.drawable.ic_message
        SensitiveResource.CALENDAR -> R.drawable.ic_calendar
        SensitiveResource.CLIPBOARD -> R.drawable.ic_clipboard
        SensitiveResource.BODY_SENSORS -> R.drawable.ic_activity
    }

/** Qué está haciendo una app con ello ahora. */
val LiveUse.labelRes: Int
    @StringRes get() = when (this) {
        LiveUse.CAMERA -> R.string.now_camera
        LiveUse.MICROPHONE -> R.string.now_microphone
        LiveUse.LOCATION -> R.string.now_location
        LiveUse.SENSOR -> R.string.now_sensors
    }

val LiveUse.iconRes: Int
    @DrawableRes get() = when (this) {
        LiveUse.CAMERA -> R.drawable.ic_camera
        LiveUse.MICROPHONE -> R.drawable.ic_mic
        LiveUse.LOCATION -> R.drawable.ic_location
        LiveUse.SENSOR -> R.drawable.ic_activity
    }

val SensorKind.labelRes: Int
    @StringRes get() = when (this) {
        SensorKind.MOTION -> R.string.sensor_kind_motion
        SensorKind.ORIENTATION -> R.string.sensor_kind_orientation
        SensorKind.COMPASS -> R.string.sensor_kind_compass
        SensorKind.PROXIMITY -> R.string.sensor_kind_proximity
        SensorKind.LIGHT -> R.string.sensor_kind_light
        SensorKind.STEPS -> R.string.sensor_kind_steps
        SensorKind.HEART -> R.string.sensor_kind_heart
        SensorKind.OTHER -> R.string.sensor_kind_other
    }

/** La importancia que Android le da a una app en marcha, en palabras. */
val ProcessState.labelRes: Int
    @StringRes get() = when (this) {
        ProcessState.PERSISTENT -> R.string.state_persistent
        ProcessState.FOREGROUND -> R.string.state_foreground
        ProcessState.FOREGROUND_SERVICE -> R.string.state_foreground_service
        ProcessState.BOUND -> R.string.state_bound
        ProcessState.VISIBLE -> R.string.state_visible
        ProcessState.BACKGROUND -> R.string.background
        ProcessState.CACHED -> R.string.state_cached
    }

/** Por qué no está un dato. */
val UnavailableReason.textRes: Int
    @StringRes get() = when (this) {
        UnavailableReason.MISSING_PERMISSION -> R.string.reason_permission
        UnavailableReason.UNKNOWN_FORMAT -> R.string.reason_format
        UnavailableReason.FAILED -> R.string.reason_failed
    }
