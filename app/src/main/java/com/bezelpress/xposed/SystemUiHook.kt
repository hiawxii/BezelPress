package com.bezelpress.xposed

import android.annotation.SuppressLint
import android.app.Application
import android.app.Instrumentation
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import com.bezelpress.BezelConfig
import com.bezelpress.overlay.BezelBulgeOverlayView
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hooks `Instrumentation.callApplicationOnCreate` inside `com.android.systemui` to attach
 * a visual-WindowContext-backed [BezelBulgeOverlayView] that renders above the lockscreen,
 * status bar, and fullscreen apps/games on Android 14–17 / OriginOS 7.
 */
object SystemUiHook {

    private const val TAG = "[BezelPress/SystemUI]"

    // Hidden WindowManager.LayoutParams type constants
    private const val FALLBACK_TYPE_SECURE_SYSTEM_OVERLAY = 2015
    private const val FALLBACK_TYPE_STATUS_BAR_SUB_PANEL = 2017
    private const val FALLBACK_TYPE_NAVIGATION_BAR_PANEL = 2024
    private const val FALLBACK_TYPE_DISPLAY_OVERLAY = 2026

    // Hidden privateFlags constants
    private const val FALLBACK_PRIVATE_FLAG_TRUSTED_OVERLAY = 0x20000000
    private const val FALLBACK_SYSTEM_FLAG_SHOW_FOR_ALL_USERS = 0x00000010

    private const val INITIAL_ATTACH_DELAY_MS = 1000L
    private const val RETRY_ATTACH_DELAY_MS = 2000L
    private const val MAX_ATTACH_ATTEMPTS = 6

    private val installed = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var appRef: Application? = null

    @Volatile
    private var overlayView: BezelBulgeOverlayView? = null

    @Volatile
    private var latestConfig: BezelConfig = BezelConfig()

    fun install(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.processName != null && lpparam.processName != BezelConfig.SYSTEMUI_PACKAGE) {
            return
        }

        runCatching {
            XposedHelpers.findAndHookMethod(
                Instrumentation::class.java,
                "callApplicationOnCreate",
                Application::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val app = param.args.firstOrNull() as? Application ?: return
                        if (app.packageName != BezelConfig.SYSTEMUI_PACKAGE) return
                        if (!installed.compareAndSet(false, true)) return

                        appRef = app
                        XposedBridge.log(
                            "$TAG Captured SystemUI Application (${app.javaClass.name})"
                        )

                        mainHandler.post {
                            latestConfig = BezelConfig.loadFromXSharedPreferences()
                            registerSystemUiReceiver(app)
                        }
                        mainHandler.postDelayed(
                            { attachOverlayWithRetry(app, attempt = 1) },
                            INITIAL_ATTACH_DELAY_MS
                        )
                    }
                }
            )
            XposedBridge.log("$TAG Hooked Instrumentation.callApplicationOnCreate for SystemUI")
        }.onFailure { err ->
            XposedBridge.log("$TAG Failed to hook Instrumentation.callApplicationOnCreate: $err")
        }
    }

    private fun attachOverlayWithRetry(app: Application, attempt: Int) {
        if (overlayView != null) return

        val attached = tryAttachOverlay(app)
        if (!attached && attempt < MAX_ATTACH_ATTEMPTS) {
            XposedBridge.log(
                "$TAG Overlay attach attempt $attempt/$MAX_ATTACH_ATTEMPTS failed; retrying in ${RETRY_ATTACH_DELAY_MS}ms"
            )
            mainHandler.postDelayed(
                { attachOverlayWithRetry(app, attempt + 1) },
                RETRY_ATTACH_DELAY_MS
            )
        }
    }

    private fun tryAttachOverlay(app: Application): Boolean {
        val displayManager = app.getSystemService(DisplayManager::class.java)
        val defaultDisplay = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)

        val candidateTypes = intArrayOf(
            resolveLayoutParamInt("TYPE_SECURE_SYSTEM_OVERLAY", FALLBACK_TYPE_SECURE_SYSTEM_OVERLAY),
            resolveLayoutParamInt("TYPE_DISPLAY_OVERLAY", FALLBACK_TYPE_DISPLAY_OVERLAY),
            resolveLayoutParamInt("TYPE_NAVIGATION_BAR_PANEL", FALLBACK_TYPE_NAVIGATION_BAR_PANEL),
            resolveLayoutParamInt("TYPE_STATUS_BAR_SUB_PANEL", FALLBACK_TYPE_STATUS_BAR_SUB_PANEL),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        )

        for (windowType in candidateTypes) {
            val result = runCatching {
                // Visual WindowContext bound to the exact display & windowType (required on Android 14–17)
                val windowContext = createVisualWindowContext(app, defaultDisplay, windowType)
                val windowManager = windowContext.getSystemService(WindowManager::class.java)
                    ?: error("WindowManager unavailable from WindowContext for type=$windowType")

                val view = BezelBulgeOverlayView(windowContext, isPreviewMode = false).apply {
                    // Use the hardware-accelerated window directly instead of an extra full-screen FBO
                    setLayerType(View.LAYER_TYPE_NONE, null)
                    updateConfig(latestConfig)
                }

                val params = buildOverlayLayoutParams(windowType)
                windowManager.addView(view, params)
                view
            }

            if (result.isSuccess) {
                overlayView = result.getOrNull()
                XposedBridge.log(
                    "$TAG Attached BezelBulgeOverlayView using WindowContext (type=$windowType, display=${defaultDisplay?.displayId})"
                )
                return true
            } else {
                XposedBridge.log(
                    "$TAG Failed to attach overlay with type=$windowType: ${result.exceptionOrNull()}"
                )
            }
        }

        XposedBridge.log("$TAG Unable to attach overlay view with any candidate window type")
        return false
    }

    private fun createVisualWindowContext(
        app: Application,
        display: Display?,
        windowType: Int
    ): Context {
        return if (display != null) {
            app.createWindowContext(display, windowType, null)
        } else {
            app.createWindowContext(windowType, null)
        }
    }

    private fun buildOverlayLayoutParams(windowType: Int): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "BezelPressOverlay"
            fitInsetsTypes = 0
            fitInsetsSides = 0

            // Mark overlay as trusted and visible across users/lockscreen when supported
            runCatching {
                val trustedFlag = resolveLayoutParamInt(
                    "PRIVATE_FLAG_TRUSTED_OVERLAY",
                    FALLBACK_PRIVATE_FLAG_TRUSTED_OVERLAY
                )
                val allUsersFlag = resolveLayoutParamInt(
                    "SYSTEM_FLAG_SHOW_FOR_ALL_USERS",
                    FALLBACK_SYSTEM_FLAG_SHOW_FOR_ALL_USERS
                )
                val currentPrivateFlags = XposedHelpers.getIntField(this, "privateFlags")
                XposedHelpers.setIntField(
                    this,
                    "privateFlags",
                    currentPrivateFlags or trustedFlag or allUsersFlag
                )
            }
        }
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private fun registerSystemUiReceiver(app: Application) {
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
                                val view = overlayView ?: run {
                                    appRef?.let { tryAttachOverlay(it) }
                                    overlayView
                                }
                                if (view != null) {
                                    view.onHardwareKeyEvent(keyCode, keyAction)
                                } else {
                                    XposedBridge.log("$TAG Received HW key=$keyCode action=$keyAction but overlayView is null")
                                }
                            }
                        }
                    }

                    BezelConfig.ACTION_RELOAD_CONFIG -> {
                        val fromPrefs = BezelConfig.loadFromXSharedPreferences()
                        val merged = BezelConfig.loadFromReloadIntent(intent, fromPrefs)
                        latestConfig = merged
                        mainHandler.post {
                            val view = overlayView ?: run {
                                appRef?.let { tryAttachOverlay(it) }
                                overlayView
                            }
                            view?.updateConfig(merged)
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

    private fun resolveLayoutParamInt(fieldName: String, fallback: Int): Int {
        return runCatching {
            XposedHelpers.getStaticIntField(WindowManager.LayoutParams::class.java, fieldName)
        }.getOrDefault(fallback)
    }
}
