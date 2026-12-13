package com.forgeai.studio.analyzer

import android.content.Context
import com.forgeai.studio.data.ToolchainCheckItem
import com.forgeai.studio.data.ToolchainStatus
import java.io.File
import java.util.zip.ZipFile

class ToolchainVerifier(private val context: Context) {

    fun verify(): ToolchainStatus {
        val checks = mutableListOf<ToolchainCheckItem>()

        // 1. libaapt2.so inside nativeLibraryDir (Android 10+ W^X requires nativeLibraryDir)
        val nativeDir = context.applicationInfo.nativeLibraryDir
        val aapt2File = File(nativeDir, "libaapt2.so")
        val aapt2Ready = aapt2File.exists() && aapt2File.length() > 1024 && aapt2File.canExecute()
        checks.add(
            ToolchainCheckItem(
                id = "aapt2",
                title = "AAPT2 Native Binary (libaapt2.so)",
                ok = aapt2Ready,
                detail = if (aapt2Ready) {
                    "Executable at ${aapt2File.absolutePath} (${aapt2File.length() / 1024} KB)"
                } else {
                    "Missing or non-executable in $nativeDir. Build via GitHub Actions to bundle ReVanced ARM aapt2."
                },
                remediation = if (!aapt2Ready) "Run .github/workflows/build-apk.yml to fetch ARM64/ARMv7 libaapt2.so." else null
            )
        )

        // 2. android.jar (extracted in filesDir/sdk/ or bundled in assets/sdk/)
        val extractedJar = File(context.filesDir, "sdk/android.jar")
        val assetExists = runCatching {
            context.assets.open("sdk/android.jar").use { it.available() >= 0 }
        }.getOrDefault(false)

        val jarValid = if (extractedJar.exists() && extractedJar.length() > 1024) {
            runCatching { ZipFile(extractedJar).use { it.getEntry("android/app/Activity.class") != null } }.getOrDefault(false)
        } else {
            assetExists
        }
        checks.add(
            ToolchainCheckItem(
                id = "android_jar",
                title = "Android Platform SDK (android.jar API 34)",
                ok = jarValid,
                detail = when {
                    extractedJar.exists() && jarValid -> "Ready at ${extractedJar.absolutePath} (${extractedJar.length() / (1024 * 1024)} MB)"
                    assetExists -> "Bundled in APK assets/sdk/android.jar (will extract on first build)"
                    else -> "Missing assets/sdk/android.jar. GitHub Actions copies it from Android SDK 34."
                },
                remediation = if (!jarValid) "Run .github/workflows/build-apk.yml to stage android-34/android.jar." else null
            )
        )

        // 3. ECJ (Eclipse Java Compiler)
        val ecjReady = runCatching {
            Class.forName("org.eclipse.jdt.internal.compiler.batch.Main")
            true
        }.getOrDefault(false)
        checks.add(
            ToolchainCheckItem(
                id = "ecj",
                title = "Eclipse Java Compiler (ECJ)",
                ok = ecjReady,
                detail = if (ecjReady) "org.eclipse.jdt.internal.compiler.batch.Main loaded" else "ECJ class missing"
            )
        )

        // 4. D8 DEX Compiler (R8)
        val d8Ready = runCatching {
            Class.forName("com.android.tools.r8.D8")
            true
        }.getOrDefault(false)
        checks.add(
            ToolchainCheckItem(
                id = "d8",
                title = "D8 / R8 DEX Compiler",
                ok = d8Ready,
                detail = if (d8Ready) "com.android.tools.r8.D8 loaded" else "D8 class missing"
            )
        )

        // 5. apksig ApkSigner v1/v2/v3
        val apksigReady = runCatching {
            Class.forName("com.android.apksig.ApkSigner")
            true
        }.getOrDefault(false)
        checks.add(
            ToolchainCheckItem(
                id = "apksig",
                title = "APK Signer (v1 / v2 / v3)",
                ok = apksigReady,
                detail = if (apksigReady) "com.android.apksig.ApkSigner loaded" else "ApkSigner class missing"
            )
        )

        return ToolchainStatus(
            aapt2Ready = aapt2Ready,
            androidJarReady = jarValid,
            ecjReady = ecjReady,
            d8Ready = d8Ready,
            apksigReady = apksigReady,
            checks = checks
        )
    }
}
