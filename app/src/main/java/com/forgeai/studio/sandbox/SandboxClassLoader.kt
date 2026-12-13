package com.forgeai.studio.sandbox

import android.annotation.SuppressLint
import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Resources
import android.view.LayoutInflater
import dalvik.system.DexClassLoader
import java.io.File

class SandboxClassLoader(
    private val hostContext: Context,
    private val dexFile: File,
    private val resourcesApFile: File
) {
    val dexClassLoader: DexClassLoader
    val sandboxResources: Resources
    val sandboxAssets: AssetManager
    val themedContext: Context

    init {
        val optimizedDir = File(hostContext.codeCacheDir, "sandbox_opt").apply { mkdirs() }
        // Android 14+ requires dynamically loaded DEX files to be read-only if possible
        runCatching { dexFile.setReadOnly() }
        dexClassLoader = DexClassLoader(
            dexFile.absolutePath,
            optimizedDir.absolutePath,
            null,
            hostContext.classLoader
        )

        val assets = createAssetManager(resourcesApFile.absolutePath)
        sandboxAssets = assets
        @Suppress("DEPRECATION")
        sandboxResources = Resources(
            assets,
            hostContext.resources.displayMetrics,
            hostContext.resources.configuration
        )

        themedContext = SandboxThemedContext(hostContext, sandboxResources, sandboxAssets, dexClassLoader)
    }

    @SuppressLint("DiscouragedPrivateApi")
    private fun createAssetManager(apPath: String): AssetManager {
        val assetManager = AssetManager::class.java.getDeclaredConstructor().newInstance()
        val addAssetPath = AssetManager::class.java.getDeclaredMethod("addAssetPath", String::class.java)
        addAssetPath.isAccessible = true
        addAssetPath.invoke(assetManager, apPath)
        return assetManager
    }

    fun resolveLayoutId(packageId: String, layoutName: String): Int {
        return sandboxResources.getIdentifier(layoutName, "layout", packageId)
    }

    fun inflateLayout(packageId: String, layoutName: String): android.view.View? {
        val id = resolveLayoutId(packageId, layoutName)
        if (id == 0) return null
        return LayoutInflater.from(themedContext).inflate(id, null, false)
    }

    fun loadClass(className: String): Class<*> = dexClassLoader.loadClass(className)

    private class SandboxThemedContext(
        base: Context,
        private val customResources: Resources,
        private val customAssets: AssetManager,
        private val customClassLoader: ClassLoader
    ) : ContextWrapper(base) {
        private var inflater: LayoutInflater? = null

        override fun getResources(): Resources = customResources
        override fun getAssets(): AssetManager = customAssets
        override fun getClassLoader(): ClassLoader = customClassLoader

        override fun getSystemService(name: String): Any? {
            if (LAYOUT_INFLATER_SERVICE == name) {
                if (inflater == null) {
                    inflater = LayoutInflater.from(baseContext).cloneInContext(this)
                }
                return inflater
            }
            return super.getSystemService(name)
        }
    }
}
