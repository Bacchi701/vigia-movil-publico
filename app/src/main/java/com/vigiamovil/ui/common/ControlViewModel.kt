package com.vigiamovil.ui.common

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.vigiamovil.VigiaApplication
import com.vigiamovil.data.DeviceControl

/** Como [repositoryViewModel], con lo que presta Shizuku. */
@Composable
inline fun <reified V : ViewModel> controlViewModel(
    key: String? = null,
    crossinline create: CreationExtras.(DeviceControl) -> V,
): V = viewModel(
    key = key,
    factory = viewModelFactory {
        initializer { create((this[APPLICATION_KEY] as VigiaApplication).container.control) }
    },
)
