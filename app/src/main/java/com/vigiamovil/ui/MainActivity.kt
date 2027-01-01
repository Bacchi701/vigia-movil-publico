package com.vigiamovil.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.vigiamovil.VigiaApplication
import com.vigiamovil.ui.common.VigiaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        // Cualquier app puede abrir esta actividad con datos extra, y Android los daría como estado inicial a los
        // ViewModel (así otra app elegiría el archivo de la copia). Vigía no recibe nada de fuera.
        intent.replaceExtras(null as Bundle?)
        super.onCreate(savedInstanceState)
        setContent { VigiaTheme { VigiaApp() } }
    }

    private val control get() = (application as VigiaApplication).container.control

    override fun onStart() {
        super.onStart()
        control.setVisible(true)
    }

    /** Al salir de Vigía se cierra el proceso con permisos de consola. Al girar la pantalla, no. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) control.setVisible(false)
    }
}
