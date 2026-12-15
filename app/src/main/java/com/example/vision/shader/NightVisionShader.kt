package com.example.vision.shader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import com.example.domain.model.DisplayMode
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NightVisionShaderEngine @Inject constructor() {

    private var cachedAgslShader: Any? = null

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun createComposeRenderEffect(
        mode: DisplayMode,
        widthPx: Float,
        heightPx: Float,
        gain: Float,
        noiseGrain: Float
    ): RenderEffect {
        val shader = (cachedAgslShader as? RuntimeShader)
            ?: RuntimeShader(NIGHT_VISION_AGSL).also { cachedAgslShader = it }
        shader.setFloatUniform("uResolution", widthPx.coerceAtLeast(1f), heightPx.coerceAtLeast(1f))
        shader.setIntUniform("uMode", mode.ordinal)
        shader.setFloatUniform("uGain", gain.coerceIn(0.8f, 3.0f))
        shader.setFloatUniform("uGrain", noiseGrain.coerceIn(0f, 0.15f))
        return RenderEffect.createRuntimeShaderEffect(shader, "uImage")
    }

    fun applyDisplayModeCpuFallback(source: Bitmap, mode: DisplayMode): Bitmap {
        if (mode == DisplayMode.TRUE_COLOR_ENHANCED || mode == DisplayMode.DAY_VISION) return source
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val matrix = when (mode) {
            DisplayMode.GREEN_PHOSPHOR -> ColorMatrix(
                floatArrayOf(
                    0.08f, 0.20f, 0.04f, 0f, 0f,
                    0.35f, 0.95f, 0.18f, 0f, 6f,
                    0.10f, 0.28f, 0.08f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            DisplayMode.WHITE_HOT -> ColorMatrix().apply { setSaturation(0f) }
            DisplayMode.BLACK_HOT -> ColorMatrix(
                floatArrayOf(
                    -0.30f, -0.59f, -0.11f, 0f, 255f,
                    -0.30f, -0.59f, -0.11f, 0f, 255f,
                    -0.30f, -0.59f, -0.11f, 0f, 255f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            DisplayMode.RED_NIGHT_ADAPTATION -> ColorMatrix(
                floatArrayOf(
                    0.36f, 0.72f, 0.12f, 0f, 4f,
                    0.02f, 0.05f, 0.01f, 0f, 0f,
                    0.01f, 0.02f, 0.01f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            DisplayMode.TRUE_COLOR_ENHANCED, DisplayMode.DAY_VISION -> ColorMatrix()
        }
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) }
        canvas.drawBitmap(source, 0f, 0f, paint)
        return out
    }

    companion object {
        private const val NIGHT_VISION_AGSL = """
            uniform shader uImage;
            uniform float2 uResolution;
            uniform int uMode;
            uniform float uGain;
            uniform float uGrain;

            float hash12(float2 p) {
                float3 p3 = fract(float3(p.xyx) * 0.1031);
                p3 += dot(p3, p3.yzx + 33.33);
                return fract((p3.x + p3.y) * p3.z);
            }

            half4 main(float2 fragCoord) {
                half4 src = uImage.eval(fragCoord);
                if (uMode == 5) {
                    // Normal Day Vision natural optical passthrough
                    return half4(src.rgb, 1.0);
                }
                float3 rgb = clamp(float3(src.rgb) * uGain, 0.0, 1.0);
                float luma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
                // S-curve contrast boost
                float contrastLuma = smoothstep(0.02, 0.96, pow(luma, 0.85));

                float2 uv = fragCoord / uResolution;
                float dist = distance(uv, float2(0.5, 0.5));
                float vignette = clamp(1.0 - dist * dist * 0.55, 0.45, 1.0);
                float microGrain = (hash12(fragCoord) - 0.5) * uGrain;

                float3 outColor = rgb;
                if (uMode == 0) {
                    // P43 Classic Green Phosphor
                    float g = clamp(contrastLuma + microGrain, 0.0, 1.0);
                    outColor = float3(g * 0.16, g * 1.0, g * 0.34) * vignette;
                } else if (uMode == 1) {
                    // White-Hot
                    float w = clamp(contrastLuma + microGrain * 0.5, 0.0, 1.0);
                    outColor = float3(w, w, w);
                } else if (uMode == 2) {
                    // Black-Hot
                    float b = 1.0 - clamp(contrastLuma, 0.0, 1.0);
                    outColor = float3(b, b, b);
                } else if (uMode == 3) {
                    // True-Color Enhanced with highlight roll-off
                    float3 boosted = rgb / (rgb + 0.32) * 1.32;
                    outColor = clamp(boosted, 0.0, 1.0);
                } else {
                    // 660nm Red Night Adaptation
                    float r = clamp(contrastLuma * 0.92 + microGrain * 0.4, 0.0, 1.0);
                    outColor = float3(r, r * 0.04, r * 0.02) * vignette;
                }
                return half4(half3(outColor), 1.0);
            }
        """
    }
}
