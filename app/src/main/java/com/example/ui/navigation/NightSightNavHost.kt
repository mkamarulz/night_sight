package com.example.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.ui.capabilities.DeviceCapabilitiesScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.viewfinder.ViewfinderScreen
import com.example.ui.viewmodel.NightSightViewModel
import com.example.vision.shader.NightVisionShaderEngine
import kotlinx.serialization.Serializable

@Serializable
object ViewfinderRoute

@Serializable
object CapabilitiesRoute

@Serializable
object SettingsRoute

@Composable
fun NightSightNavHost(
    viewModel: NightSightViewModel,
    shaderEngine: NightVisionShaderEngine
) {
    val navController = rememberNavController()
    NavHost(
        navController = navController,
        startDestination = ViewfinderRoute
    ) {
        composable<ViewfinderRoute> {
            ViewfinderScreen(
                viewModel = viewModel,
                shaderEngine = shaderEngine,
                onOpenCapabilities = { navController.navigate(CapabilitiesRoute) },
                onOpenSettings = { navController.navigate(SettingsRoute) }
            )
        }
        composable<CapabilitiesRoute> {
            DeviceCapabilitiesScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }
        composable<SettingsRoute> {
            SettingsScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }
    }
}
