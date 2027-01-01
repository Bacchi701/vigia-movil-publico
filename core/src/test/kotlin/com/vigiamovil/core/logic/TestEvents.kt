package com.vigiamovil.core.logic

import com.vigiamovil.core.model.AccessEvent
import com.vigiamovil.core.model.SensitiveResource
import com.vigiamovil.core.model.Visibility
import java.time.Instant

fun millis(iso: String): Long = Instant.parse(iso).toEpochMilli()

fun event(
    time: String = "2026-12-20T10:15:00Z",
    packageName: String = "com.ejemplo.navegador",
    op: String = "CAMERA",
    visibility: Visibility = Visibility.IN_USE,
    rejected: Boolean = false,
    proxyPackage: String? = null,
    fromTimeline: Boolean = false,
) = AccessEvent(
    uid = 10190,
    packageName = packageName,
    op = op,
    resource = checkNotNull(SensitiveResource.fromOp(op)),
    timeMillis = millis(time),
    durationMillis = null,
    visibility = visibility,
    rejected = rejected,
    proxyPackage = proxyPackage,
    fromTimeline = fromTimeline,
)
