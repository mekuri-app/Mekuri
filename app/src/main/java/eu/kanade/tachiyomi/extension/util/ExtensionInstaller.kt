package eu.kanade.tachiyomi.extension.util

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import eu.kanade.domain.base.BasePreferences
import eu.kanade.tachiyomi.extension.installer.Installer
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.InstallStep
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.util.storage.getUriCompat
import eu.kanade.tachiyomi.util.system.isPackageInstalled
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import logcat.LogPriority
import okhttp3.OkHttpClient
import okhttp3.Request
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.kmk.KMR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * The installer which installs, updates and uninstalls the extensions.
 *
 * @param context The application context.
 */
internal class ExtensionInstaller(
    private val context: Context,
) {

    // KMK -->
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloadSemaphore = Semaphore(MAX_CONCURRENT_DOWNLOADS)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val activeSteps = ConcurrentHashMap<Long, MutableStateFlow<InstallStep>>()
    // KMK <--
    private val extensionInstaller = Injekt.get<BasePreferences>().extensionInstaller

    private val httpClient: OkHttpClient = Injekt.get<NetworkHelper>().client

    /**
     * Adds the given extension to the downloads queue and returns an observable containing its
     * step in the installation process.
     *
     * @param url The url of the apk.
     * @param extension The extension to install.
     */
    @OptIn(InternalCoroutinesApi::class)
    fun downloadAndInstall(url: String, extension: Extension): Flow<InstallStep> {
        val pkgName = extension.pkgName +
            // KMK -->
            "_${extension.signatureHash}"
        val downloadId = pkgName.toDownloadId()
        // KMK <--
        val (step, job) = synchronized(activeJobs) {
            // Keep replacing a package's job and state atomic: simultaneous install taps must not
            // leave two downloads running for the same package/signature.
            cancelInstall(pkgName)

            val newStep = MutableStateFlow(InstallStep.Pending)
            activeSteps[downloadId] = newStep

            val newJob = scope.launch(start = CoroutineStart.LAZY) {
                val tmpFile = File(context.cacheDir, "extension_${downloadId}_${UUID.randomUUID()}.apk")
                var handedOffToInstaller = false
                try {
                    downloadSemaphore.withPermit {
                        currentCoroutineContext().ensureActive()
                        newStep.value = InstallStep.Downloading
                        val request = Request.Builder().url(url).build()
                        val call = httpClient.newCall(request)
                        val callCancellation = currentCoroutineContext()[Job]
                            ?.invokeOnCompletion(onCancelling = true) { cause ->
                                if (cause != null) call.cancel()
                            }
                        try {
                            call.awaitSuccess().use { response ->
                                val body = response.body
                                    ?: throw IllegalStateException("Extension download returned an empty response")
                                tmpFile.outputStream().buffered().use { output ->
                                    body.byteStream().buffered().use { input ->
                                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                                        while (true) {
                                            currentCoroutineContext().ensureActive()
                                            val count = input.read(buffer)
                                            if (count < 0) break
                                            output.write(buffer, 0, count)
                                        }
                                    }
                                }
                            }
                        } finally {
                            callCancellation?.dispose()
                        }
                        currentCoroutineContext().ensureActive()

                        // KMK -->
                        if (!ExtensionLoader.isSignedLikeInstalled(context, tmpFile)) {
                            logcat(LogPriority.ERROR) {
                                "Downloaded ${extension.pkgName} is signed by another key than the installed extension"
                            }
                            withUIContext {
                                context.toast(
                                    context.stringResource(KMR.strings.ext_update_signature_mismatch, extension.name),
                                    Toast.LENGTH_LONG,
                                )
                            }
                            newStep.value = InstallStep.Error
                        } else {
                            // KMK <--
                            val currentJob = currentCoroutineContext()[Job]
                                ?: throw CancellationException("Extension install job is no longer active")
                            synchronized(activeJobs) {
                                if (!currentJob.isActive || activeJobs[pkgName] !== currentJob) {
                                    throw CancellationException("Extension install was superseded or cancelled")
                                }
                                newStep.value = InstallStep.Installing
                                installApk(downloadId, tmpFile)
                                handedOffToInstaller = true
                            }
                            // KMK -->
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    logcat(LogPriority.ERROR, e)
                    newStep.value = InstallStep.Error
                } finally {
                    if (!handedOffToInstaller) tmpFile.delete()
                }
            }

            activeJobs[pkgName] = newJob
            newJob.start()
            newStep to newJob
        }

        return step.asStateFlow()
            .onCompletion {
                activeJobs.remove(pkgName, job)
                activeSteps.remove(downloadId, step)
                job.cancel()
            }
    }

    /**
     * Starts an intent to install the extension at the given uri.
     *
     * @param tempFile The file of the extension to install. Delete after use.
     */
    private fun installApk(downloadId: Long, tempFile: File) {
        when (val installer = extensionInstaller.get()) {
            BasePreferences.ExtensionInstaller.LEGACY -> {
                val intent = Intent(context, ExtensionInstallActivity::class.java)
                    .setDataAndType(tempFile.getUriCompat(context), APK_MIME)
                    .putExtra(EXTRA_DOWNLOAD_ID, downloadId)
                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)

                context.startActivity(intent)
            }
            BasePreferences.ExtensionInstaller.PRIVATE -> {
                try {
                    if (ExtensionLoader.installPrivateExtensionFile(context, tempFile)) {
                        updateInstallStep(downloadId, InstallStep.Installed)
                    } else {
                        updateInstallStep(downloadId, InstallStep.Error)
                    }
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Failed to read downloaded extension file." }
                    updateInstallStep(downloadId, InstallStep.Error)
                }

                tempFile.delete()
            }
            else -> {
                val intent = ExtensionInstallService.getIntent(
                    context,
                    downloadId,
                    tempFile.getUriCompat(context),
                    installer,
                )
                ContextCompat.startForegroundService(context, intent)
            }
        }
    }

    /**
     * Cancels extension install and remove from download manager and installer.
     */
    fun cancelInstall(pkgName: String) {
        synchronized(activeJobs) {
            val downloadId = pkgName.toDownloadId()
            activeJobs.remove(pkgName)?.cancel()
            activeSteps[downloadId]?.value = InstallStep.Idle
            Installer.cancelInstallQueue(context, /* KMK --> */ downloadId /* KMK <-- */)
        }
    }

    /**
     * Starts an intent to uninstall the extension by the given package name.
     *
     * @param pkgName The package name of the extension to uninstall
     */
    fun uninstallApk(pkgName: String) {
        if (context.isPackageInstalled(pkgName)) {
            @Suppress("DEPRECATION")
            val intent = Intent(Intent.ACTION_UNINSTALL_PACKAGE, "package:$pkgName".toUri())
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } else {
            ExtensionLoader.uninstallPrivateExtension(context, pkgName)
            ExtensionInstallReceiver.notifyRemoved(context, pkgName)
        }
    }

    /**
     * Sets the step of the installation of an extension.
     *
     * @param downloadId The id of the download.
     * @param step New install step.
     */
    fun updateInstallStep(downloadId: Long, step: InstallStep) {
        activeSteps[downloadId]?.let { it.value = step }
    }

    companion object {
        private const val MAX_CONCURRENT_DOWNLOADS = 2
        const val APK_MIME = "application/vnd.android.package-archive"
        const val EXTRA_DOWNLOAD_ID = "ExtensionInstaller.extra.DOWNLOAD_ID"

        // KMK -->
        /** Convert packageName to download ID avoiding negative number */
        private fun String.toDownloadId(): Long = hashCode().toLong() and 0xFFFFFFFFL
        // KMK <--
    }
}
