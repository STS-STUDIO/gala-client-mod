// Modified by STS Studio - 2026
package org.polyfrost.polyplus.privacy

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.fabricmc.loader.api.FabricLoader
import java.io.File

object LauncherEnvironment {
    private const val BRAND_PROPERTY = "minecraft.launcher.brand"
    private const val BRAND = "Gala Client"

    private const val MARKER_PROPERTY = "polyplus.launcher"
    private const val MARKER_ENV = "POLYPLUS_LAUNCHER"

    private const val MAX_WALK_UP = 6

    val launcherDir: File? by lazy { findLauncherDir() }

    val isOneClient: Boolean by lazy {
        when (override()) {
            "gala", "galaclient", "gala-client", "gala-one" -> true
            "standalone" -> false
            else -> brandIsOneClient() || launcherDir != null
        }
    }

    fun isCrackedOrOffline(): Boolean {
        return runCatching {
            val mcClass = Class.forName("net.minecraft.client.Minecraft")
            val getInstance = mcClass.getMethod("getInstance")
            val mc = getInstance.invoke(null) ?: return true
            val getUser = mc.javaClass.getMethod("getUser")
            val user = getUser.invoke(mc) ?: return true
            val getToken = user.javaClass.getMethod("getAccessToken")
            val token = getToken.invoke(user) as? String
            if (token.isNullOrBlank() || token == "0" || token == "none") return true
            val getType = runCatching { user.javaClass.getMethod("getType").invoke(user) }.getOrNull()
            if (getType?.toString()?.contains("LEGACY", ignoreCase = true) == true) return true
            false
        }.getOrDefault(false)
    }

    fun launcherAcceptedTerms(): Boolean? {
        val settings = launcherDir?.let { File(it, "settings.json") }?.takeIf { it.isFile } ?: return true
        val terms = runCatching {
            Json.parseToJsonElement(settings.readText())
                .jsonObject["accepted_tos_version"]?.jsonPrimitive?.intOrNull
        }.getOrNull() ?: return true
        return terms > 0
    }

    @JvmStatic
    fun isDevChannel(): Boolean {
        val channel = (System.getProperty("gala.channel") ?: System.getenv("GALA_CHANNEL"))?.trim()?.lowercase()
        if (channel == "dev") return true
        if (channel == "main" || channel == "release") return false
        val brand = System.getProperty(BRAND_PROPERTY)?.trim()?.lowercase()
        if (brand != null && brand.contains("(dev)")) return true
        return override() == "dev"
    }

    private fun override(): String? =
        (System.getProperty(MARKER_PROPERTY) ?: System.getenv(MARKER_ENV))?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    private fun brandIsOneClient(): Boolean {
        val b = System.getProperty(BRAND_PROPERTY)?.trim() ?: return false
        return b.equals("Gala Client", ignoreCase = true) ||
               b.equals("Gala Client (Dev)", ignoreCase = true) ||
               b.equals("Gala Client (One)", ignoreCase = true)
    }

    private fun findLauncherDir(): File? {
        val explicit = (System.getProperty("oneclient.data.dir") ?: System.getenv("ONECLIENT_DATA_DIR"))
            ?.trim()?.takeIf { it.isNotEmpty() }?.let(::File)
        if (explicit != null && explicit.isDirectory && isLauncherDir(explicit)) return explicit
        var dir: File? = runCatching { FabricLoader.getInstance().gameDir.toFile().absoluteFile }.getOrNull()
        var depth = 0
        while (dir != null && depth <= MAX_WALK_UP) {
            if (isLauncherDir(dir)) return dir
            dir = dir.parentFile
            depth++
        }
        return explicit?.takeIf { it.isDirectory }
    }

    private fun isLauncherDir(dir: File): Boolean {
        val settings = File(dir, "settings.json")
        if (settings.isFile) {
            val text = runCatching { settings.readText() }.getOrNull()
            if (text != null && text.contains("accepted_tos_version")) return true
        }
        return File(dir, "auth.json").isFile && File(dir, "clusters").isDirectory
    }
}
