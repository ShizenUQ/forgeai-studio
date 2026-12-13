package com.forgeai.studio.compiler

import android.content.Context
import com.android.apksig.ApkSigner
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Date
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class ApkPackagerAndSigner(private val context: Context) {

    fun packageAndSignApk(
        resourcesApFile: File,
        classesDexFile: File,
        assetsDir: File?,
        outputApkFile: File,
        isRelease: Boolean
    ): Pair<Boolean, String> {
        outputApkFile.parentFile?.mkdirs()
        val unsignedApk = File(outputApkFile.parentFile, "${outputApkFile.nameWithoutExtension}-unsigned.apk")
        unsignedApk.delete()
        outputApkFile.delete()

        packageAlignedApk(resourcesApFile, classesDexFile, assetsDir, unsignedApk)
        val signerConfig = loadOrCreateDebugSignerConfig()

        return runCatching {
            val signer = ApkSigner.Builder(listOf(signerConfig))
                .setInputApk(unsignedApk)
                .setOutputApk(outputApkFile)
                .setV1SigningEnabled(true)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(true)
                .setMinSdkVersion(26)
                .build()
            signer.sign()
            unsignedApk.delete()
            val modeLabel = if (isRelease) "Release" else "Debug"
            true to "Signed $modeLabel APK (v1+v2+v3) at ${outputApkFile.name} (${outputApkFile.length() / 1024} KB)"
        }.getOrElse { err ->
            unsignedApk.delete()
            false to "ApkSigner failed: ${err.message}"
        }
    }

    /**
     * Packages resources.ap_, classes.dex, and assets/ into an unsigned APK while keeping
     * resources.arsc UNCOMPRESSED and 4-byte aligned (required on Android 11+ / API 30+).
     */
    private fun packageAlignedApk(
        resourcesApFile: File,
        classesDexFile: File,
        assetsDir: File?,
        outUnsignedApk: File
    ) {
        var currentOffset = 0L
        ZipOutputStream(FileOutputStream(outUnsignedApk)).use { zos ->
            val seenNames = HashSet<String>()

            ZipFile(resourcesApFile).use { apZip ->
                val entries = apZip.entries()
                while (entries.hasMoreElements()) {
                    val srcEntry = entries.nextElement()
                    if (srcEntry.isDirectory || !seenNames.add(srcEntry.name)) continue
                    val data = apZip.getInputStream(srcEntry).use { it.readBytes() }
                    val storeUncompressed = srcEntry.name == "resources.arsc" ||
                        srcEntry.method == ZipEntry.STORED ||
                        srcEntry.name.endsWith(".png") ||
                        srcEntry.name.endsWith(".webp") ||
                        srcEntry.name.endsWith(".ogg")

                    currentOffset = writeEntry(zos, srcEntry.name, data, storeUncompressed, currentOffset)
                }
            }

            if (classesDexFile.exists() && seenNames.add("classes.dex")) {
                currentOffset = writeEntry(zos, "classes.dex", classesDexFile.readBytes(), false, currentOffset)
            }

            if (assetsDir != null && assetsDir.exists()) {
                assetsDir.walkTopDown().filter { it.isFile }.forEach { assetFile ->
                    val rel = "assets/" + assetFile.relativeTo(assetsDir).path.replace('\\', '/')
                    if (seenNames.add(rel)) {
                        writeEntry(zos, rel, assetFile.readBytes(), false, currentOffset)
                    }
                }
            }
        }
    }

    private fun writeEntry(
        zos: ZipOutputStream,
        name: String,
        data: ByteArray,
        storedUncompressed: Boolean,
        offsetBeforeHeader: Long
    ): Long {
        val entry = ZipEntry(name)
        val nameBytesLen = name.toByteArray(Charsets.UTF_8).size
        if (storedUncompressed) {
            entry.method = ZipEntry.STORED
            entry.size = data.size.toLong()
            entry.compressedSize = data.size.toLong()
            val crc = CRC32().apply { update(data) }.value
            entry.crc = crc
            // Local file header size = 30 + nameBytesLen + extraLen. Align data start to 4 bytes.
            val headerWithoutExtra = offsetBeforeHeader + 30L + nameBytesLen
            val mod = (headerWithoutExtra % 4L).toInt()
            if (mod != 0) {
                val pad = 4 - mod
                entry.extra = ByteArray(pad)
            }
        } else {
            entry.method = ZipEntry.DEFLATED
        }
        zos.putNextEntry(entry)
        zos.write(data)
        zos.closeEntry()
        val extraLen = entry.extra?.size ?: 0
        val payloadLen = if (storedUncompressed) data.size.toLong() else entry.compressedSize.coerceAtLeast(0L)
        return offsetBeforeHeader + 30L + nameBytesLen + extraLen + payloadLen
    }

    private fun loadOrCreateDebugSignerConfig(): ApkSigner.SignerConfig {
        val ksFile = File(context.filesDir, "sdk/forge_debug.p12").apply { parentFile?.mkdirs() }
        val password = "forgeai_debug_pass".toCharArray()
        val alias = "forgeai_debug"
        val ks = KeyStore.getInstance("PKCS12")

        if (ksFile.exists()) {
            ksFile.inputStream().use { ks.load(it, password) }
            val key = ks.getKey(alias, password) as PrivateKey
            val cert = ks.getCertificate(alias) as X509Certificate
            return ApkSigner.SignerConfig.Builder(alias, key, listOf(cert)).build()
        }

        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048, SecureRandom())
        val keyPair = kpg.generateKeyPair()
        val cert = generateSelfSignedX509(keyPair.public.encoded, keyPair.private)

        ks.load(null, password)
        ks.setKeyEntry(alias, keyPair.private, password, arrayOf(cert))
        ksFile.outputStream().use { ks.store(it, password) }

        return ApkSigner.SignerConfig.Builder(alias, keyPair.private, listOf(cert)).build()
    }

    /**
     * Pure-Kotlin ASN.1 DER X.509 v3 self-signed certificate builder compatible with all Android APIs.
     */
    private fun generateSelfSignedX509(subjectPublicKeyInfoDer: ByteArray, privateKey: PrivateKey): X509Certificate {
        val now = System.currentTimeMillis()
        val notBefore = Date(now - 86_400_000L)
        val notAfter = Date(now + 365L * 25L * 86_400_000L)

        val version = derContextTag(0, derInteger(BigInteger.valueOf(2)))
        val serial = derInteger(BigInteger(64, SecureRandom()).abs().add(BigInteger.ONE))
        val sha256WithRsaAlgId = derSequence(
            derOid(intArrayOf(1, 2, 840, 113549, 1, 1, 11)), // sha256WithRSAEncryption
            derNull()
        )
        val cnAttr = derSet(
            derSequence(
                derOid(intArrayOf(2, 5, 4, 3)), // CN
                derUtf8String("ForgeAI Studio Debug")
            )
        )
        val dn = derSequence(cnAttr)
        val validity = derSequence(derUtcTime(notBefore), derUtcTime(notAfter))

        val tbsCertificate = derSequence(
            version,
            serial,
            sha256WithRsaAlgId,
            dn,
            validity,
            dn,
            subjectPublicKeyInfoDer
        )

        val sig = Signature.getInstance("SHA256withRSA").apply {
            initSign(privateKey)
            update(tbsCertificate)
        }.sign()

        val fullCertDer = derSequence(
            tbsCertificate,
            sha256WithRsaAlgId,
            derBitString(sig)
        )

        val cf = CertificateFactory.getInstance("X.509")
        return cf.generateCertificate(fullCertDer.inputStream()) as X509Certificate
    }

    private fun derLength(len: Int): ByteArray = when {
        len < 128 -> byteArrayOf(len.toByte())
        len < 256 -> byteArrayOf(0x81.toByte(), len.toByte())
        else -> byteArrayOf(0x82.toByte(), (len shr 8).toByte(), (len and 0xFF).toByte())
    }

    private fun derWrap(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        out.write(derLength(content.size))
        out.write(content)
        return out.toByteArray()
    }

    private fun derSequence(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        parts.forEach { out.write(it) }
        return derWrap(0x30, out.toByteArray())
    }

    private fun derSet(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        parts.forEach { out.write(it) }
        return derWrap(0x31, out.toByteArray())
    }

    private fun derContextTag(tagNum: Int, content: ByteArray): ByteArray =
        derWrap(0xA0 or tagNum, content)

    private fun derInteger(value: BigInteger): ByteArray =
        derWrap(0x02, value.toByteArray())

    private fun derNull(): ByteArray = byteArrayOf(0x05, 0x00)

    private fun derUtf8String(text: String): ByteArray =
        derWrap(0x0C, text.toByteArray(Charsets.UTF_8))

    private fun derBitString(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0x00) // unused bits = 0
        out.write(bytes)
        return derWrap(0x03, out.toByteArray())
    }

    private fun derOid(parts: IntArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(parts[0] * 40 + parts[1])
        for (i in 2 until parts.size) {
            var v = parts[i]
            val stack = ArrayDeque<Int>()
            stack.addFirst(v and 0x7F)
            v = v ushr 7
            while (v > 0) {
                stack.addFirst((v and 0x7F) or 0x80)
                v = v ushr 7
            }
            stack.forEach { out.write(it) }
        }
        return derWrap(0x06, out.toByteArray())
    }

    private fun derUtcTime(date: Date): ByteArray {
        val sdf = java.text.SimpleDateFormat("yyMMddHHmmss'Z'", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        return derWrap(0x17, sdf.format(date).toByteArray(Charsets.US_ASCII))
    }
}
