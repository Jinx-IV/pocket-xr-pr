package com.hayeco.flipspaces.core.spatial

/**
 * Which apps' windows show [Ai3d]: the phone's switch says it for every window, and a window's own AI button or the Menu
 * for its app, remembered. One "package on" or "package off" a line.
 */
class Ai3dApps(text: String? = null) {
    private val apps = LinkedHashMap<String, Boolean>()

    init {
        text?.lineSequence()?.map { it.trim().split(' ') }?.forEach { if (it.size == 2) apps[it[0]] = it[1] == ON }
    }

    fun isOn(packageName: String, everyWindow: Boolean): Boolean = apps[packageName] ?: everyWindow

    fun set(packageName: String, on: Boolean) {
        apps[packageName] = on
    }

    fun encode(): String = apps.entries.joinToString("") { (pkg, on) -> "$pkg ${if (on) ON else "off"}\n" }

    private companion object {
        const val ON = "on"
    }
}
