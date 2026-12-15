package com.example.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.ui.autovision.AutoVisionDashboardScreen
import com.example.ui.capabilities.DeviceCapabilitiesScreen
import com.example.ui.day.DayDashboardScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.viewfinder.ViewfinderScreen
import com.example.ui.viewmodel.NightSightViewModel
import com.example.vision.shader.NightVisionShaderEngine
import kotlinx.serialization.Serializable

@Serializable
object ViewfinderRoute

@Serializable
object DayDashboardRoute

@Serializable
object AutoVisionDashboardRoute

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
                onOpenDayDashboard = { navController.navigate(DayDashboardRoute) },
                onOpenAutoVisionDashboard = { navController.navigate(AutoVisionDashboardRoute) },
                onOpenCapabilities = { navController.navigate(CapabilitiesRoute) },
                onOpenSettings = { navController.navigate(SettingsRoute) }
            )
        }
        composable<DayDashboardRoute> {
            DayDashboardScreen(
                viewModel = viewModel,
                onLaunchDayCamera = { navController.popBackStack() },
                onLaunchNightCamera = { navController.popBackStack() },
                onOpenCapabilities = { navController.navigate(CapabilitiesRoute) },
                onOpenSettings = { navController.navigate(SettingsRoute) },
                onBack = { navController.popBackStack() }
            )
        }
        composable<AutoVisionDashboardRoute> {
            AutoVisionDashboardScreen(
                viewModel = viewModel,
                onOpenViewfinder = { navController.popBackStack() },
                onOpenDayDashboard = { navController.navigate(DayDashboardRoute) },
                onOpenCapabilities = { navController.navigate(CapabilitiesRoute) },
                onOpenSettings = { navController.navigate(SettingsRoute) },
                onBack = { navController.popBackStack() }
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
