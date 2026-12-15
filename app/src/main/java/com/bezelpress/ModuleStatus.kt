package com.bezelpress

/**
 * Self-hooked by [com.bezelpress.xposed.XposedEntry] when the LSPosed module is active
 * in the companion app's own process.
 */
object ModuleStatus {
    fun isActivated(): Boolean = false

    fun getHookedXposedVersion(): Int = -1
}
