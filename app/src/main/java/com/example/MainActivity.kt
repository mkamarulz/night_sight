package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.DisplayMode
import com.example.ui.navigation.NightSightNavHost
import com.example.ui.theme.NightSightTheme
import com.example.ui.viewmodel.NightSightViewModel
import com.example.vision.shader.NightVisionShaderEngine
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var shaderEngine: NightVisionShaderEngine

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: NightSightViewModel = hiltViewModel()
            val prefs by viewModel.preferences.collectAsStateWithLifecycle()
            val useRedUi = prefs.redUiLock || prefs.displayMode == DisplayMode.RED_NIGHT_ADAPTATION
            val useDayUi = !useRedUi && (prefs.daylightUiTheme || prefs.displayMode == DisplayMode.DAY_VISION)
            NightSightTheme(
                redAdaptationMode = useRedUi,
                daylightMode = useDayUi
            ) {
                NightSightNavHost(
                    viewModel = viewModel,
                    shaderEngine = shaderEngine
                )
            }
        }
    }
}
