package com.barberflow.app.update

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdateApkValidatorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val certA = "1".repeat(64)
    private val certB = "2".repeat(64)

    private val installed = InstalledAppInfo(
        packageName = "com.barberflow.app",
        versionCode = 5L,
        signingCertDigests = setOf(certA),
    )

    private fun validArchive() = ApkPackageInfo(
        packageName = "com.barberflow.app",
        versionCode = 6L,
        signingCertDigests = setOf(certA),
    )

    private fun inspectorReturning(
        archive: ApkPackageInfo?,
        installedInfo: InstalledAppInfo? = installed,
    ): ApkInspector = object : ApkInspector {
        override fun readInstalledApp(): InstalledAppInfo? = installedInfo
        override fun readArchive(apkFile: File): ApkPackageInfo? = archive
    }

    private fun createDummyApk(name: String = "6.apk"): File =
        tempFolder.newFile(name).apply { writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04)) }

    @Test(timeout = 30_000)
    fun `matching package newer expected version and identical certificate is accepted and file is kept`() {
        val apk = createDummyApk()
        val result = UpdateApkValidator.validateAndDeleteOnFailure(
            apkFile = apk,
            expectedVersionCode = 6,
            inspector = inspectorReturning(validArchive()),
        )
        assertEquals(ApkValidationResult.Valid, result)
        assertTrue("APK válido deve continuar salvo para instalação", apk.exists())
    }

    @Test(timeout = 30_000)
    fun `different package name is rejected and apk file is deleted`() {
        val apk = createDummyApk()
        val result = UpdateApkValidator.validateAndDeleteOnFailure(
            apkFile = apk,
            expectedVersionCode = 6,
            inspector = inspectorReturning(validArchive().copy(packageName = "com.other.app")),
        )
        assertEquals(ApkValidationResult.Invalid(ApkValidationError.PACKAGE_MISMATCH), result)
        assertFalse("APK recusado deve ser apagado", apk.exists())
    }

    @Test(timeout = 30_000)
    fun `lower or equal version code is rejected and apk file is deleted`() {
        for (badVersion in listOf(4L, 5L)) {
            val apk = createDummyApk("v$badVersion.apk")
            val result = UpdateApkValidator.validateAndDeleteOnFailure(
                apkFile = apk,
                expectedVersionCode = badVersion.toInt(),
                inspector = inspectorReturning(validArchive().copy(versionCode = badVersion)),
            )
            assertEquals(ApkValidationResult.Invalid(ApkValidationError.VERSION_NOT_NEWER), result)
            assertFalse("APK de versão $badVersion deve ser apagado", apk.exists())
        }
    }

    @Test(timeout = 30_000)
    fun `version code different from signed manifest is rejected and apk file is deleted`() {
        val apk = createDummyApk()
        val result = UpdateApkValidator.validateAndDeleteOnFailure(
            apkFile = apk,
            expectedVersionCode = 6,
            inspector = inspectorReturning(validArchive().copy(versionCode = 7L)),
        )
        assertEquals(ApkValidationResult.Invalid(ApkValidationError.VERSION_MANIFEST_MISMATCH), result)
        assertFalse("APK com versão diferente do manifesto deve ser apagado", apk.exists())
    }

    @Test(timeout = 30_000)
    fun `different signing certificate is rejected and apk file is deleted`() {
        val apk = createDummyApk()
        val result = UpdateApkValidator.validateAndDeleteOnFailure(
            apkFile = apk,
            expectedVersionCode = 6,
            inspector = inspectorReturning(validArchive().copy(signingCertDigests = setOf(certB))),
        )
        assertEquals(ApkValidationResult.Invalid(ApkValidationError.SIGNING_CERTIFICATE_MISMATCH), result)
        assertFalse("APK com certificado diferente deve ser apagado", apk.exists())
    }

    @Test(timeout = 30_000)
    fun `extra certificate missing signature or unreadable archive are rejected and deleted`() {
        val extraCertApk = createDummyApk("extra.apk")
        assertEquals(
            ApkValidationResult.Invalid(ApkValidationError.SIGNING_CERTIFICATE_MISMATCH),
            UpdateApkValidator.validateAndDeleteOnFailure(
                apkFile = extraCertApk,
                expectedVersionCode = 6,
                inspector = inspectorReturning(validArchive().copy(signingCertDigests = setOf(certA, certB))),
            ),
        )
        assertFalse(extraCertApk.exists())

        val missingSigApk = createDummyApk("nosig.apk")
        assertEquals(
            ApkValidationResult.Invalid(ApkValidationError.MISSING_SIGNATURE),
            UpdateApkValidator.validateAndDeleteOnFailure(
                apkFile = missingSigApk,
                expectedVersionCode = 6,
                inspector = inspectorReturning(validArchive().copy(signingCertDigests = emptySet())),
            ),
        )
        assertFalse(missingSigApk.exists())

        val unreadableApk = createDummyApk("broken.apk")
        assertEquals(
            ApkValidationResult.Invalid(ApkValidationError.UNREADABLE_APK),
            UpdateApkValidator.validateAndDeleteOnFailure(
                apkFile = unreadableApk,
                expectedVersionCode = 6,
                inspector = inspectorReturning(null),
            ),
        )
        assertFalse(unreadableApk.exists())
    }
}
