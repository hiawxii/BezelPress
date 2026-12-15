package com.bezelpress.xposed

import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Handler
import android.os.HandlerThread
import android.os.UserHandle
import android.view.KeyEvent
import com.bezelpress.BezelConfig
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import kotlin.math.abs

/**
 * Hooks hardware key interception across AOSP and OriginOS/vivo framework classes inside
 * `system_server` (`android`), deduplicates events across chained callbacks, and broadcasts
 * press/release events to `com.android.systemui` without blocking InputDispatcher.
 */
object PhoneWindowManagerHook {

    private const val TAG = "[BezelPress/PWM]"
    private const val METHOD_INTERCEPT_KEY = "interceptKeyBeforeQueueing"
    private const val DEDUP_WINDOW_MS = 15L

    // Ordered from earliest native-to-Java entry point to OEM policy subclasses
    private val CANDIDATE_CLASSES = listOf(
        "com.android.server.input.InputManagerService",
        "com.android.server.wm.InputManagerCallback",
        "com.android.server.policy.PhoneWindowManager",
        "com.android.server.policy.VivoPhoneWindowManager",
        "com.vivo.services.policy.VivoPolicyImpl",
        "com.android.server.policy.VivoInterceptKeyRegister"
    )

    private val dispatchHandler: Handler by lazy {
        val thread = HandlerThread("BezelPressKeyDispatch").apply { start() }
        Handler(thread.looper)
    }

    private val userHandleAll: UserHandle? by lazy {
        runCatching {
            XposedHelpers.getStaticObjectField(UserHandle::class.java, "ALL") as? UserHandle
        }.getOrNull()
    }

    private val dedupLock = Any()
    private val lastEventTimeByKeyAction = HashMap<Long, Long>(8)

    @Volatile
    private var cachedSystemContext: Context? = null

    fun install(lpparam: XC_LoadPackage.LoadPackageParam) {
        var totalHookedClasses = 0

        for (className in CANDIDATE_CLASSES) {
            val clazz = XposedHelpers.findClassIfExists(className, lpparam.classLoader) ?: continue
            val shortName = className.substringAfterLast('.')

            runCatching {
                val hooks = XposedBridge.hookAllMethods(
                    clazz,
                    METHOD_INTERCEPT_KEY,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            runCatching {
                                handleKeyEvent(param, shortName)
                            }.onFailure { err ->
                                XposedBridge.log("$TAG Error in $shortName.$METHOD_INTERCEPT_KEY: $err")
                            }
                        }
                    }
                )
                if (hooks.isNotEmpty()) {
                    totalHookedClasses++
                    XposedBridge.log("$TAG Hooked ${hooks.size} overload(s) on $className.$METHOD_INTERCEPT_KEY")
                }
            }.onFailure { err ->
                XposedBridge.log("$TAG Failed to hook $className: $err")
            }
        }

        if (totalHookedClasses == 0) {
            XposedBridge.log("$TAG WARNING: No $METHOD_INTERCEPT_KEY targets found in system_server")
        }
    }

    private fun handleKeyEvent(param: XC_MethodHook.MethodHookParam, source: String) {
        val event = param.args?.firstOrNull { it is KeyEvent } as? KeyEvent ?: return

        val keyCode = event.keyCode
        if (keyCode != KeyEvent.KEYCODE_VOLUME_UP &&
            keyCode != KeyEvent.KEYCODE_VOLUME_DOWN &&
            keyCode != KeyEvent.KEYCODE_POWER
        ) {
            return
        }

        // Ignore hardware auto-repeat events while held down
        if (event.repeatCount > 0) return

        val action = event.action
        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) {
            return
        }

        // Deduplicate when IMS -> InputManagerCallback -> PhoneWindowManager chain fires for the same press
        if (isDuplicateEvent(keyCode, action, event.eventTime)) return

        val context = resolveContext(param.thisObject)
        if (context == null) {
            XposedBridge.log("$TAG [$source] Could not resolve Context for keyCode=$keyCode")
            return
        }

        dispatchHandler.post {
            val token = Binder.clearCallingIdentity()
            try {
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
            } catch (err: Throwable) {
                XposedBridge.log("$TAG [$source] Failed to broadcast keyCode=$keyCode action=$action: $err")
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }
    }

    private fun isDuplicateEvent(keyCode: Int, action: Int, eventTime: Long): Boolean {
        val compositeKey = (keyCode.toLong() shl 32) or (action.toLong() and 0xFFFFFFFFL)
        synchronized(dedupLock) {
            val lastTime = lastEventTimeByKeyAction[compositeKey]
            if (lastTime != null && abs(eventTime - lastTime) <= DEDUP_WINDOW_MS) {
                return true
            }
            lastEventTimeByKeyAction[compositeKey] = eventTime
            return false
        }
    }

    private fun resolveContext(instance: Any?): Context? {
        cachedSystemContext?.let { return it }

        val resolved =
            extractContextFromObject(instance)
                ?: extractContextFromNestedService(instance)
                ?: getActivityThreadSystemContext()

        if (resolved != null) {
            cachedSystemContext = resolved
        }
        return resolved
    }

    private fun extractContextFromObject(instance: Any?): Context? {
        if (instance == null) return null

        val direct = runCatching {
            XposedHelpers.getObjectField(instance, "mContext") as? Context
        }.getOrNull()
        if (direct != null) return direct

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

    private fun extractContextFromNestedService(instance: Any?): Context? {
        if (instance == null) return null
        val service = runCatching {
            XposedHelpers.getObjectField(instance, "mService")
        }.getOrNull() ?: return null
        return extractContextFromObject(service)
    }

    private fun getActivityThreadSystemContext(): Context? {
        return runCatching {
            val activityThreadClass = Class.forName("android.app.ActivityThread")
            val currentThread = XposedHelpers.callStaticMethod(
                activityThreadClass,
                "currentActivityThread"
            )
            XposedHelpers.callMethod(currentThread, "getSystemContext") as? Context
        }.getOrNull()
    }
}
