package com.bezelpress.xposed

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.UserHandle
import android.view.KeyEvent
import com.bezelpress.BezelConfig
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage

/**
 * Hooks `PhoneWindowManager.interceptKeyBeforeQueueing` inside `system_server` (`android`)
 * to observe physical Volume Up, Volume Down, and Power presses without altering system
 * key handling or blocking the InputDispatcher thread.
 */
object PhoneWindowManagerHook {

    private const val TAG = "[BezelPress/PWM]"
    private const val PWM_CLASS_NAME = "com.android.server.policy.PhoneWindowManager"
    private const val METHOD_INTERCEPT_KEY = "interceptKeyBeforeQueueing"

    private val dispatchHandler: Handler by lazy {
        val thread = HandlerThread("BezelPressKeyDispatch").apply { start() }
        Handler(thread.looper)
    }

    private val userHandleAll: UserHandle? by lazy {
        runCatching {
            XposedHelpers.getStaticObjectField(UserHandle::class.java, "ALL") as? UserHandle
        }.getOrNull()
    }

    fun install(lpparam: XC_LoadPackage.LoadPackageParam) {
        runCatching {
            val pwmClass = XposedHelpers.findClass(PWM_CLASS_NAME, lpparam.classLoader)
            val hooks = XposedBridge.hookAllMethods(
                pwmClass,
                METHOD_INTERCEPT_KEY,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        runCatching {
                            handleKeyEvent(param)
                        }.onFailure { err ->
                            XposedBridge.log("$TAG Error in interceptKeyBeforeQueueing hook: $err")
                        }
                    }
                }
            )
            XposedBridge.log("$TAG Hooked ${hooks.size} overload(s) of $PWM_CLASS_NAME.$METHOD_INTERCEPT_KEY")
        }.onFailure { err ->
            XposedBridge.log("$TAG Failed to hook $PWM_CLASS_NAME: $err")
        }
    }

    private fun handleKeyEvent(param: XC_MethodHook.MethodHookParam) {
        val event = param.args?.firstOrNull { it is KeyEvent } as? KeyEvent ?: return

        val keyCode = event.keyCode
        if (keyCode != KeyEvent.KEYCODE_VOLUME_UP &&
            keyCode != KeyEvent.KEYCODE_VOLUME_DOWN &&
            keyCode != KeyEvent.KEYCODE_POWER
        ) {
            return
        }

        // Ignore hardware auto-repeat events while held down to keep the bulge smoothly indented
        if (event.repeatCount > 0) return

        val action = event.action
        if (action != KeyEvent.ACTION_DOWN &&
            action != KeyEvent.ACTION_UP &&
            action != KeyEvent.ACTION_CANCEL
        ) {
            return
        }

        val context = resolveContext(param.thisObject) ?: return

        // Dispatch asynchronously on dedicated HandlerThread to never delay input queueing
        dispatchHandler.post {
            runCatching {
                val intent = Intent(BezelConfig.ACTION_HW_KEY).apply {
                    setPackage(BezelConfig.SYSTEMUI_PACKAGE)
                    addFlags(
                        Intent.FLAG_RECEIVER_FOREGROUND or
                            Intent.FLAG_RECEIVER_REGISTERED_ONLY
                    )
                    putExtra(BezelConfig.EXTRA_KEY_CODE, keyCode)
                    putExtra(BezelConfig.EXTRA_KEY_ACTION, action)
                }

                val allUsers = userHandleAll
                if (allUsers != null) {
                    XposedHelpers.callMethod(context, "sendBroadcastAsUser", intent, allUsers)
                } else {
                    context.sendBroadcast(intent)
                }
            }.onFailure { err ->
                XposedBridge.log("$TAG Failed to broadcast key event: $err")
            }
        }
    }

    private fun resolveContext(instance: Any?): Context? {
        if (instance == null) return null
        return runCatching {
            XposedHelpers.getObjectField(instance, "mContext") as? Context
        }.getOrNull() ?: findContextFieldReflectively(instance)
    }

    private fun findContextFieldReflectively(instance: Any): Context? {
        var clazz: Class<*>? = instance.javaClass
        while (clazz != null && clazz != Any::class.java) {
            for (field in clazz.declaredFields) {
                if (Context::class.java.isAssignableFrom(field.type)) {
                    val value = runCatching {
                        field.isAccessible = true
                        field.get(instance) as? Context
                    }.getOrNull()
                    if (value != null) return value
                }
            }
            clazz = clazz.superclass
        }
        return null
    }
}
