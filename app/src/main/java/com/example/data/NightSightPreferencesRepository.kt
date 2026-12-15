package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AutoCameraProfile
import com.example.domain.model.DetectionOverlayConfig
import com.example.domain.model.DetectorModelChoice
import com.example.domain.model.DisplayMode
import com.example.domain.model.EnhancementStrategy
import com.example.domain.model.ModelChoice
import com.example.domain.model.QualityTier
import com.example.domain.model.UserPreferences
import com.example.domain.model.VideoCodecChoice
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.nightSightDataStore: DataStore<Preferences> by preferencesDataStore(name = "nightsight_prefs")

@Singleton
class NightSightPreferencesRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val DISPLAY_MODE = stringPreferencesKey("display_mode")
        val STRATEGY = stringPreferencesKey("strategy")
        val MODEL_CHOICE = stringPreferencesKey("model_choice")
        val QUALITY_TIER = stringPreferencesKey("quality_tier")
        val DETECT_ENABLED = booleanPreferencesKey("detect_enabled")
        val DETECT_PEOPLE = booleanPreferencesKey("detect_people")
        val DETECT_ANIMALS = booleanPreferencesKey("detect_animals")
        val DETECT_VEHICLES = booleanPreferencesKey("detect_vehicles")
        val DETECT_ROAD_OBJECTS = booleanPreferencesKey("detect_road_objects")
        val SHOW_HUD = booleanPreferencesKey("show_hud")
        val RED_UI_LOCK = booleanPreferencesKey("red_ui_lock")
        val DAYLIGHT_UI_THEME = booleanPreferencesKey("daylight_ui_theme")
        val BURN_IN_HUD = booleanPreferencesKey("burn_in_hud")
        val SAVE_SIDECAR = booleanPreferencesKey("save_sidecar")
        val SAVE_DNG = booleanPreferencesKey("save_dng")
        val VIDEO_CODEC = stringPreferencesKey("video_codec")
        val AUDIO_MONITOR = booleanPreferencesKey("audio_monitor")
        val SOUND_TRIGGER = booleanPreferencesKey("sound_trigger")
        val SOUND_THRESHOLD_DB = floatPreferencesKey("sound_threshold_db")
        val PREFER_GPU = booleanPreferencesKey("prefer_gpu")
        val SUPER_RES_ZOOM = booleanPreferencesKey("super_res_zoom")
        val AUTO_CAM_CONTROL = booleanPreferencesKey("auto_cam_control")
        val AUTO_CAM_PROFILE = stringPreferencesKey("auto_cam_profile")
        val DETECTOR_CHOICE = stringPreferencesKey("detector_choice")
        val AUTO_DAY_NIGHT_SWITCH = booleanPreferencesKey("auto_day_night_switch")
        val DAY_LUX_THRESHOLD = floatPreferencesKey("day_lux_threshold")
        val NIGHT_LUX_THRESHOLD = floatPreferencesKey("night_lux_threshold")
        val AUTO_NIGHT_DISPLAY_MODE = stringPreferencesKey("auto_night_display_mode")
    }

    val preferencesFlow: Flow<UserPreferences> = context.nightSightDataStore.data.map { p ->
        UserPreferences(
            displayMode = enumOrDefault(p[Keys.DISPLAY_MODE], DisplayMode.GREEN_PHOSPHOR),
            preferredStrategy = enumOrDefault(p[Keys.STRATEGY], EnhancementStrategy.AUTO),
            modelChoice = enumOrDefault(p[Keys.MODEL_CHOICE], ModelChoice.AUTO),
            qualityTier = enumOrDefault(p[Keys.QUALITY_TIER], QualityTier.BALANCED),
            detectionConfig = DetectionOverlayConfig(
                enabled = p[Keys.DETECT_ENABLED] ?: true,
                showPeople = p[Keys.DETECT_PEOPLE] ?: true,
                showAnimals = p[Keys.DETECT_ANIMALS] ?: true,
                showVehicles = p[Keys.DETECT_VEHICLES] ?: true,
                showRoadObjects = p[Keys.DETECT_ROAD_OBJECTS] ?: true
            ),
            showPerformanceHud = p[Keys.SHOW_HUD] ?: true,
            redUiLock = p[Keys.RED_UI_LOCK] ?: false,
            daylightUiTheme = p[Keys.DAYLIGHT_UI_THEME] ?: false,
            burnInSensorOverlay = p[Keys.BURN_IN_HUD] ?: true,
            saveSidecarMetadata = p[Keys.SAVE_SIDECAR] ?: true,
            saveDngWithNightShot = p[Keys.SAVE_DNG] ?: true,
            videoCodec = enumOrDefault(p[Keys.VIDEO_CODEC], VideoCodecChoice.H264),
            audioMonitorEnabled = p[Keys.AUDIO_MONITOR] ?: false,
            soundTriggerEnabled = p[Keys.SOUND_TRIGGER] ?: false,
            soundTriggerDbThreshold = p[Keys.SOUND_THRESHOLD_DB] ?: 68f,
            preferGpuDelegate = p[Keys.PREFER_GPU] ?: true,
            superResOnZoom = p[Keys.SUPER_RES_ZOOM] ?: true,
            autoCameraControlEnabled = p[Keys.AUTO_CAM_CONTROL] ?: true,
            autoCameraProfile = enumOrDefault(p[Keys.AUTO_CAM_PROFILE], AutoCameraProfile.AUTO_DEVICE),
            detectorChoice = enumOrDefault(p[Keys.DETECTOR_CHOICE], DetectorModelChoice.AUTO_BEST),
            autoDayNightSwitchEnabled = p[Keys.AUTO_DAY_NIGHT_SWITCH] ?: true,
            daySwitchLuxThreshold = p[Keys.DAY_LUX_THRESHOLD] ?: 50f,
            nightSwitchLuxThreshold = p[Keys.NIGHT_LUX_THRESHOLD] ?: 12f,
            autoNightDisplayMode = enumOrDefault(p[Keys.AUTO_NIGHT_DISPLAY_MODE], DisplayMode.GREEN_PHOSPHOR)
        )
    }

    suspend fun update(transform: (UserPreferences) -> UserPreferences) {
        context.nightSightDataStore.edit { p ->
            val current = UserPreferences(
                displayMode = enumOrDefault(p[Keys.DISPLAY_MODE], DisplayMode.GREEN_PHOSPHOR),
                preferredStrategy = enumOrDefault(p[Keys.STRATEGY], EnhancementStrategy.AUTO),
                modelChoice = enumOrDefault(p[Keys.MODEL_CHOICE], ModelChoice.AUTO),
                qualityTier = enumOrDefault(p[Keys.QUALITY_TIER], QualityTier.BALANCED),
                detectionConfig = DetectionOverlayConfig(
                    enabled = p[Keys.DETECT_ENABLED] ?: true,
                    showPeople = p[Keys.DETECT_PEOPLE] ?: true,
                    showAnimals = p[Keys.DETECT_ANIMALS] ?: true,
                    showVehicles = p[Keys.DETECT_VEHICLES] ?: true,
                    showRoadObjects = p[Keys.DETECT_ROAD_OBJECTS] ?: true
                ),
                showPerformanceHud = p[Keys.SHOW_HUD] ?: true,
                redUiLock = p[Keys.RED_UI_LOCK] ?: false,
                daylightUiTheme = p[Keys.DAYLIGHT_UI_THEME] ?: false,
                burnInSensorOverlay = p[Keys.BURN_IN_HUD] ?: true,
                saveSidecarMetadata = p[Keys.SAVE_SIDECAR] ?: true,
                saveDngWithNightShot = p[Keys.SAVE_DNG] ?: true,
                videoCodec = enumOrDefault(p[Keys.VIDEO_CODEC], VideoCodecChoice.H264),
                audioMonitorEnabled = p[Keys.AUDIO_MONITOR] ?: false,
                soundTriggerEnabled = p[Keys.SOUND_TRIGGER] ?: false,
                soundTriggerDbThreshold = p[Keys.SOUND_THRESHOLD_DB] ?: 68f,
                preferGpuDelegate = p[Keys.PREFER_GPU] ?: true,
                superResOnZoom = p[Keys.SUPER_RES_ZOOM] ?: true,
                autoCameraControlEnabled = p[Keys.AUTO_CAM_CONTROL] ?: true,
                autoCameraProfile = enumOrDefault(p[Keys.AUTO_CAM_PROFILE], AutoCameraProfile.AUTO_DEVICE),
                detectorChoice = enumOrDefault(p[Keys.DETECTOR_CHOICE], DetectorModelChoice.AUTO_BEST),
                autoDayNightSwitchEnabled = p[Keys.AUTO_DAY_NIGHT_SWITCH] ?: true,
                daySwitchLuxThreshold = p[Keys.DAY_LUX_THRESHOLD] ?: 50f,
                nightSwitchLuxThreshold = p[Keys.NIGHT_LUX_THRESHOLD] ?: 12f,
                autoNightDisplayMode = enumOrDefault(p[Keys.AUTO_NIGHT_DISPLAY_MODE], DisplayMode.GREEN_PHOSPHOR)
            )
            val next = transform(current)
            p[Keys.DISPLAY_MODE] = next.displayMode.name
            p[Keys.STRATEGY] = next.preferredStrategy.name
            p[Keys.MODEL_CHOICE] = next.modelChoice.name
            p[Keys.QUALITY_TIER] = next.qualityTier.name
            p[Keys.DETECT_ENABLED] = next.detectionConfig.enabled
            p[Keys.DETECT_PEOPLE] = next.detectionConfig.showPeople
            p[Keys.DETECT_ANIMALS] = next.detectionConfig.showAnimals
            p[Keys.DETECT_VEHICLES] = next.detectionConfig.showVehicles
            p[Keys.DETECT_ROAD_OBJECTS] = next.detectionConfig.showRoadObjects
            p[Keys.SHOW_HUD] = next.showPerformanceHud
            p[Keys.RED_UI_LOCK] = next.redUiLock
            p[Keys.DAYLIGHT_UI_THEME] = next.daylightUiTheme
            p[Keys.BURN_IN_HUD] = next.burnInSensorOverlay
            p[Keys.SAVE_SIDECAR] = next.saveSidecarMetadata
            p[Keys.SAVE_DNG] = next.saveDngWithNightShot
            p[Keys.VIDEO_CODEC] = next.videoCodec.name
            p[Keys.AUDIO_MONITOR] = next.audioMonitorEnabled
            p[Keys.SOUND_TRIGGER] = next.soundTriggerEnabled
            p[Keys.SOUND_THRESHOLD_DB] = next.soundTriggerDbThreshold
            p[Keys.PREFER_GPU] = next.preferGpuDelegate
            p[Keys.SUPER_RES_ZOOM] = next.superResOnZoom
            p[Keys.AUTO_CAM_CONTROL] = next.autoCameraControlEnabled
            p[Keys.AUTO_CAM_PROFILE] = next.autoCameraProfile.name
            p[Keys.DETECTOR_CHOICE] = next.detectorChoice.name
            p[Keys.AUTO_DAY_NIGHT_SWITCH] = next.autoDayNightSwitchEnabled
            p[Keys.DAY_LUX_THRESHOLD] = next.daySwitchLuxThreshold
            p[Keys.NIGHT_LUX_THRESHOLD] = next.nightSwitchLuxThreshold
            p[Keys.AUTO_NIGHT_DISPLAY_MODE] = next.autoNightDisplayMode.name
        }
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, fallback: T): T =
        raw?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: fallback
}
