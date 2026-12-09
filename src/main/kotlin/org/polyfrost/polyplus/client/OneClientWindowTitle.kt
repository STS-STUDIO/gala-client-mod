package org.polyfrost.polyplus.client

import net.fabricmc.loader.api.FabricLoader
//? if > 1.8.9 {
import net.minecraft.client.Minecraft
//?} else {
/*import org.lwjgl.opengl.Display
*///?}

object OneClientWindowTitle {
    private const val BRAND = "Gala Client"
    private const val BRAND_PROPERTY = "minecraft.launcher.brand"
    private const val VERSION_PROPERTY = "minecraft.launcher.version"

    private val title: String? by lazy {
        runCatching { build() }.getOrNull()
    }

    @Volatile
    private var enabled = true
    private var vanillaTitle: String? = null

    @JvmStatic
    fun apply(vanilla: String): String {
        vanillaTitle = vanilla
        return if (enabled) title ?: vanilla else vanilla
    }

    fun refresh() {
        enabled = PolyPlusConfig.oneClientWindowTitle
        runCatching {
            //? if > 1.8.9 {
            Minecraft.getInstance()?.takeIf { it.window != null }?.updateTitle()
            //?} else {
            /*val vanilla = vanillaTitle
            if (vanilla != null && Display.isCreated()) Display.setTitle(apply(vanilla))
            *///?}
        }
    }

    private fun build(): String {
        val client = launcherVersion()?.let { "$BRAND $it" } ?: BRAND
        val minecraft = FabricLoader.getInstance().getModContainer("minecraft")
            .map { it.metadata.version.friendlyString }
            .orElse("")
        return if (minecraft.isBlank()) client else "$client - Minecraft $minecraft"
    }

    private fun launcherVersion(): String? {
        val brand = System.getProperty(BRAND_PROPERTY)?.trim() ?: return null
        if (!brand.equals("Gala Client", ignoreCase = true) &&
            !brand.equals("Gala Client (Dev)", ignoreCase = true) &&
            !brand.equals("Gala Client (One)", ignoreCase = true)) return null
        return System.getProperty(VERSION_PROPERTY)?.trim()?.takeIf { it.isNotEmpty() && !it.startsWith("$") }
    }
}
