package com.bezelpress.xposed

import com.bezelpress.BezelConfig
import com.bezelpress.ModuleStatus
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodReplacement
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage

class XposedEntry : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        when (lpparam.packageName) {
            BezelConfig.MODULE_PACKAGE -> hookSelfModuleStatus(lpparam)
            "android" -> PhoneWindowManagerHook.install(lpparam)
            BezelConfig.SYSTEMUI_PACKAGE -> SystemUiHook.install(lpparam)
        }
    }

    private fun hookSelfModuleStatus(lpparam: XC_LoadPackage.LoadPackageParam) {
        runCatching {
            val statusClass = XposedHelpers.findClass(
                ModuleStatus::class.java.name,
                lpparam.classLoader
            )
            XposedHelpers.findAndHookMethod(
                statusClass,
                "isActivated",
                XC_MethodReplacement.returnConstant(true)
            )
            XposedHelpers.findAndHookMethod(
                statusClass,
                "getHookedXposedVersion",
                XC_MethodReplacement.returnConstant(XposedBridge.getXposedVersion())
            )
        }.onFailure { err ->
            XposedBridge.log("[BezelPress] Failed to self-hook ModuleStatus: $err")
        }
    }
}
