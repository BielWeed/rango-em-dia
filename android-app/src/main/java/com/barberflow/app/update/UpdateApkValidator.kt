package com.barberflow.app.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import java.io.File
import java.security.MessageDigest

/** Metadados extraídos do APK baixado para conferência antes de instalar. */
data class ApkPackageInfo(
    val packageName: String,
    val versionCode: Long,
    val signingCertDigests: Set<String>,
)

/** Metadados do aplicativo atualmente instalado. */
data class InstalledAppInfo(
    val packageName: String,
    val versionCode: Long,
    val signingCertDigests: Set<String>,
)

enum class ApkValidationError {
    UNREADABLE_APK,
    PACKAGE_MISMATCH,
    VERSION_NOT_NEWER,
    VERSION_MANIFEST_MISMATCH,
    MISSING_SIGNATURE,
    SIGNING_CERTIFICATE_MISMATCH,
}

sealed interface ApkValidationResult {
    data object Valid : ApkValidationResult
    data class Invalid(val reason: ApkValidationError) : ApkValidationResult
}

/** Adaptador de leitura de pacotes para permitir testes sem depender do PackageManager real. */
interface ApkInspector {
    fun readInstalledApp(): InstalledAppInfo?
    fun readArchive(apkFile: File): ApkPackageInfo?
}

/**
 * Regra pura de conferência do APK antes da instalação:
 * mesmo `packageName`, `versionCode` maior que o instalado e igual ao do manifesto,
 * e exatamente os mesmos certificados de assinatura do app instalado.
 */
fun validateApkInfo(
    apk: ApkPackageInfo?,
    installed: InstalledAppInfo,
    expectedVersionCode: Int,
): ApkValidationResult {
    if (apk == null) {
        return ApkValidationResult.Invalid(ApkValidationError.UNREADABLE_APK)
    }
    if (installed.packageName.isBlank() || apk.packageName.isBlank() || apk.packageName != installed.packageName) {
        return ApkValidationResult.Invalid(ApkValidationError.PACKAGE_MISMATCH)
    }
    if (apk.versionCode <= installed.versionCode) {
        return ApkValidationResult.Invalid(ApkValidationError.VERSION_NOT_NEWER)
    }
    if (expectedVersionCode <= 0 || apk.versionCode != expectedVersionCode.toLong()) {
        return ApkValidationResult.Invalid(ApkValidationError.VERSION_MANIFEST_MISMATCH)
    }
    if (installed.signingCertDigests.isEmpty() || apk.signingCertDigests.isEmpty()) {
        return ApkValidationResult.Invalid(ApkValidationError.MISSING_SIGNATURE)
    }
    if (apk.signingCertDigests != installed.signingCertDigests) {
        return ApkValidationResult.Invalid(ApkValidationError.SIGNING_CERTIFICATE_MISMATCH)
    }
    return ApkValidationResult.Valid
}

object UpdateApkValidator {
    /**
     * Confere o arquivo APK contra o app instalado e o manifesto assinado.
     * Em qualquer divergência ou falha de leitura, apaga o arquivo baixado.
     */
    fun validateAndDeleteOnFailure(
        apkFile: File,
        expectedVersionCode: Int,
        inspector: ApkInspector,
    ): ApkValidationResult {
        val installed = inspector.readInstalledApp() ?: run {
            apkFile.delete()
            return ApkValidationResult.Invalid(ApkValidationError.UNREADABLE_APK)
        }
        val archive = if (apkFile.isFile) inspector.readArchive(apkFile) else null
        val result = validateApkInfo(
            apk = archive,
            installed = installed,
            expectedVersionCode = expectedVersionCode,
        )
        if (result !is ApkValidationResult.Valid) {
            apkFile.delete()
        }
        return result
    }

    internal fun extractLongVersionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }

    internal fun extractSigningCertDigests(info: PackageInfo): Set<String> {
        val signatures: Array<out Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo
            val modern = when {
                signingInfo == null -> null
                signingInfo.hasMultipleSigners() -> signingInfo.apkContentsSigners
                else -> signingInfo.apkContentsSigners?.takeIf { it.isNotEmpty() }
                    ?: signingInfo.signingCertificateHistory?.lastOrNull()?.let { arrayOf(it) }
            }
            if (!modern.isNullOrEmpty()) {
                modern
            } else {
                @Suppress("DEPRECATION")
                info.signatures
            }
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        }
        if (signatures.isNullOrEmpty()) return emptySet()
        val digest = MessageDigest.getInstance("SHA-256")
        return signatures.map { signature ->
            digest.reset()
            digest.digest(signature.toByteArray()).toLowerHex()
        }.toSet()
    }

    internal fun extractArchiveInfo(info: PackageInfo): ApkPackageInfo? {
        val pkg = info.packageName?.takeIf { it.isNotBlank() } ?: return null
        return ApkPackageInfo(
            packageName = pkg,
            versionCode = extractLongVersionCode(info),
            signingCertDigests = extractSigningCertDigests(info),
        )
    }

    internal fun extractInstalledInfo(info: PackageInfo): InstalledAppInfo? {
        val pkg = info.packageName?.takeIf { it.isNotBlank() } ?: return null
        return InstalledAppInfo(
            packageName = pkg,
            versionCode = extractLongVersionCode(info),
            signingCertDigests = extractSigningCertDigests(info),
        )
    }
}

/**
 * Adaptador Android real usando PackageManager:
 * API 28+: `GET_SIGNING_CERTIFICATES` (com fallback para `GET_SIGNATURES` se `signingInfo` vier nulo em API 28);
 * API 26–27: `GET_SIGNATURES`.
 */
class AndroidApkInspector internal constructor(
    private val context: Context,
    private val archiveQuery: (PackageManager, String, Int) -> PackageInfo?,
) : ApkInspector {
    constructor(context: Context) : this(context, ::queryArchivePackageInfo)

    override fun readInstalledApp(): InstalledAppInfo? = try {
        val pm = context.packageManager
        val info = readInstalledPackageInfo(pm, context.packageName) ?: return null
        UpdateApkValidator.extractInstalledInfo(info)
    } catch (_: Exception) {
        null
    }

    override fun readArchive(apkFile: File): ApkPackageInfo? = try {
        val pm = context.packageManager
        val info = readArchivePackageInfo(pm, apkFile.absolutePath) ?: return null
        UpdateApkValidator.extractArchiveInfo(info)
    } catch (_: Exception) {
        null
    }

    private fun readInstalledPackageInfo(pm: PackageManager, packageName: String): PackageInfo? = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
            pm.getPackageInfo(
                packageName,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
            )
        }
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        }
        else -> {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
        }
    }

    private fun readArchivePackageInfo(pm: PackageManager, apkPath: String): PackageInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            return archiveQuery(pm, apkPath, PackageManager.GET_SIGNATURES)
        }
        val info = archiveQuery(pm, apkPath, PackageManager.GET_SIGNING_CERTIFICATES)
        if (info != null && info.signingInfo == null) {
            @Suppress("DEPRECATION")
            return archiveQuery(pm, apkPath, PackageManager.GET_SIGNATURES) ?: info
        }
        return info
    }
}

private fun queryArchivePackageInfo(pm: PackageManager, apkPath: String, flag: Int): PackageInfo? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.getPackageArchiveInfo(
            apkPath,
            PackageManager.PackageInfoFlags.of(flag.toLong()),
        )
    } else {
        @Suppress("DEPRECATION")
        pm.getPackageArchiveInfo(apkPath, flag)
    }
