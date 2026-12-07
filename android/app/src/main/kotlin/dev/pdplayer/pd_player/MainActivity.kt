package dev.pdplayer.pd_player

import android.provider.Settings
import android.view.WindowManager
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

class MainActivity : FlutterActivity() {
    private val controlsChannel = "pd_player/device_controls"

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, controlsChannel)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "getBrightness" -> result.success(readBrightness())
                    "setBrightness" -> {
                        val value = call.argument<Double>("value")
                        if (value == null) {
                            result.error("invalid_brightness", "Brightness is required.", null)
                        } else {
                            setBrightness(value)
                            result.success(null)
                        }
                    }
                    "resetBrightness" -> {
                        resetBrightness()
                        result.success(null)
                    }
                    else -> result.notImplemented()
                }
            }
    }

    private fun readBrightness(): Double {
        val windowBrightness = window.attributes.screenBrightness
        if (windowBrightness >= 0f) return windowBrightness.toDouble()
        return try {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS)
                .toDouble() / 255.0
        } catch (_: Settings.SettingNotFoundException) {
            0.5
        }
    }

    private fun setBrightness(value: Double) {
        val attributes = window.attributes
        attributes.screenBrightness = value.coerceIn(0.05, 1.0).toFloat()
        window.attributes = attributes
    }

    private fun resetBrightness() {
        val attributes = window.attributes
        attributes.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = attributes
    }
}
