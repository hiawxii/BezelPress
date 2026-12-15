package com.bezelpress.xposed

import android.annotation.SuppressLint
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import com.bezelpress.BezelConfig
import com.bezelpress.overlay.BezelBulgeOverlayView
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hooks `Application.onCreate` inside `com.android.systemui` to attach a system-wide,
 * hardware-accelerated [BezelBulgeOverlayView] that renders above the lockscreen,
 * status bar, and fullscreen apps/games without requiring user overlay permissions.
 */
object SystemUiHook {

    private const val TAG = "[BezelPress/SystemUI]"

    // Hidden system WindowManager.LayoutParams type constants resolved safely at compile time
    private const val FALLBACK_TYPE_SECURE_SYSTEM_OVERLAY = 2015
    private const val FALLBACK_TYPE_NAVIGATION_BAR_PANEL = 2024

    private val installed = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var overlayView: BezelBulgeOverlayView? = null

    fun install(lpparam: XC_LoadPackage.LoadPackageParam) {
        // Only attach inside the primary SystemUI process
        if (lpparam.processName != BezelConfig.SYSTEMUI_PACKAGE) return

        runCatching {
            XposedHelpers.findAndHookMethod(
                Application::class.java,
                "onCreate",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val app = param.thisObject as? Application ?: return
                        if (app.packageName != BezelConfig.SYSTEMUI_PACKAGE) return
                        if (!installed.compareAndSet(false, true)) return

                        mainHandler.post {
                            attachOverlayAndReceivers(app)
                        }
                    }
                }
            )
            XposedBridge.log("$TAG Hooked Application.onCreate in SystemUI")
        }.onFailure { err ->
            XposedBridge.log("$TAG Failed to hook SystemUI Application.onCreate: $err")
        }
    }

    private fun attachOverlayAndReceivers(app: Application) {
        val windowManager = app.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        if (windowManager == null) {
            XposedBridge.log("$TAG WindowManager unavailable in SystemUI")
            return
        }

        val initialConfig = BezelConfig.loadFromXSharedPreferences()
        val view = BezelBulgeOverlayView(app, isPreviewMode = false).apply {
            updateConfig(initialConfig)
        }

        val secureOverlayType = resolveLayoutParamType(
            "TYPE_SECURE_SYSTEM_OVERLAY",
            FALLBACK_TYPE_SECURE_SYSTEM_OVERLAY
        )
        val navBarPanelType = resolveLayoutParamType(
            "TYPE_NAVIGATION_BAR_PANEL",
            FALLBACK_TYPE_NAVIGATION_BAR_PANEL
        )

        val candidateTypes = intArrayOf(
            secureOverlayType,
            navBarPanelType,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        )

        var attached = false
        for (windowType in candidateTypes) {
            val params = buildOverlayLayoutParams(windowType)
            val result = runCatching {
                windowManager.addView(view, params)
            }
            if (result.isSuccess) {
                attached = true
                overlayView = view
                XposedBridge.log("$TAG Attached BezelBulgeOverlayView with window type=$windowType")
                break
            } else {
                XposedBridge.log(
                    "$TAG Failed to attach overlay with type=$windowType: ${result.exceptionOrNull()}"
                )
            }
        }

        if (!attached) {
            XposedBridge.log("$TAG Unable to attach overlay view with any window type")
            return
        }

        registerSystemUiReceiver(app, view)
    }

    private fun buildOverlayLayoutParams(windowType: Int): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            title = "BezelPressOverlay"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = 0
            }
        }
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private fun registerSystemUiReceiver(app: Application, view: BezelBulgeOverlayView) {
        val filter = IntentFilter().apply {
            addAction(BezelConfig.ACTION_HW_KEY)
            addAction(BezelConfig.ACTION_RELOAD_CONFIG)
        }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent == null) return
                when (intent.action) {
                    BezelConfig.ACTION_HW_KEY -> {
                        val keyCode = intent.getIntExtra(
                            BezelConfig.EXTRA_KEY_CODE,
                            KeyEvent.KEYCODE_UNKNOWN
                        )
                        val keyAction = intent.getIntExtra(BezelConfig.EXTRA_KEY_ACTION, -1)
                        if (keyCode != KeyEvent.KEYCODE_UNKNOWN && keyAction != -1) {
                            mainHandler.post {
                                view.onHardwareKeyEvent(keyCode, keyAction)
                            }
                        }
                    }

                    BezelConfig.ACTION_RELOAD_CONFIG -> {
                        val fromPrefs = BezelConfig.loadFromXSharedPreferences()
                        val merged = BezelConfig.loadFromReloadIntent(intent, fromPrefs)
                        mainHandler.post {
                            view.updateConfig(merged)
                        }
                        XposedBridge.log("$TAG Reloaded config: $merged")
                    }
                }
            }
        }

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                app.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                app.registerReceiver(receiver, filter)
            }
            XposedBridge.log("$TAG Registered BroadcastReceiver for HW key & config reload")
        }.onFailure { err ->
            XposedBridge.log("$TAG Failed to register BroadcastReceiver: $err")
        }
    }

    private fun resolveLayoutParamType(fieldName: String, fallback: Int): Int {
        return runCatching {
            XposedHelpers.getStaticIntField(WindowManager.LayoutParams::class.java, fieldName)
        }.getOrDefault(fallback)
    }
}
