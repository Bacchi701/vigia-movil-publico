package com.vigiamovil

import android.content.Context
import com.vigiamovil.collect.Collector
import com.vigiamovil.collect.Notifier
import com.vigiamovil.data.DeviceControl
import com.vigiamovil.data.LocalVigiaRepository
import com.vigiamovil.data.ShizukuControl
import com.vigiamovil.data.VigiaRepository
import com.vigiamovil.data.db.VigiaDatabase
import com.vigiamovil.data.source.AppsSource
import com.vigiamovil.data.source.ConnectionSource
import com.vigiamovil.data.source.DeviceSource
import com.vigiamovil.data.source.ProcessSource
import com.vigiamovil.data.source.ProtectionSource
import com.vigiamovil.data.source.StorageSource
import com.vigiamovil.data.system.GrantsReader
import com.vigiamovil.data.system.SystemDump

/** Los objetos de la app, creados a mano y solo cuando se piden. [context] es el de la aplicación. */
class AppContainer(private val context: Context) {
    private val grants by lazy { GrantsReader(context) }
    private val dump by lazy { SystemDump() }
    private val apps by lazy { AppsSource(context) }
    private val protection by lazy { ProtectionSource(context, apps) }
    private val database by lazy { VigiaDatabase(context) }
    private val device by lazy { DeviceSource(context, StorageSource(context)) }
    // Compartido: así la recolección y las pantallas no piden dos veces el mismo informe.
    private val processes by lazy { ProcessSource(context, dump) }
    private val connection by lazy { ConnectionSource(context) }
    private val collector by lazy {
        Collector(grants, dump, apps, protection, database, Notifier(context), device, processes, connection)
    }

    val control: DeviceControl by lazy { ShizukuControl(context) }

    val repository: VigiaRepository by lazy {
        LocalVigiaRepository(
            context, grants, dump, apps, protection, database, collector, device, processes, connection,
        )
    }
}
