package com.ricmakepeace.courier

import android.content.Context
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.ricmakepeace.courier.data.BarcodeKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Google's code scanner: Play services draws the camera screen itself, so Courier needs no camera
 * permission. The scanner is a Play services module that may not be on the phone yet; [scan]
 * downloads it first (reporting progress) rather than letting the first scan fail.
 *
 * Works on the application context: the scanner starts its own activity, and the result comes
 * back to this process whatever happens to MainActivity meanwhile (rotation, say).
 */
class BarcodeScanner(context: Context) {

    sealed interface Result {
        /** [text] is what the barcode holds. */
        data class Scanned(val text: String, val kind: BarcodeKind) : Result
        data object Cancelled : Result

        /**
         * The module finished downloading while Courier wasn't in front. Android doesn't let an app
         * in the background open a screen, so the scanner wasn't opened: the user taps scan again.
         */
        data object Ready : Result

        /** The scanner's screen never reported back (e.g. it couldn't be opened). */
        data object TimedOut : Result
        data class Failed(val message: String) : Result
    }

    private val appContext = context.applicationContext

    // The barcode types parcel labels use, not every type (fewer false reads from nearby codes).
    private val options = GmsBarcodeScannerOptions.Builder()
        .setBarcodeFormats(
            Barcode.FORMAT_CODE_128,
            Barcode.FORMAT_CODE_39,
            Barcode.FORMAT_ITF,
            Barcode.FORMAT_EAN_13,
            Barcode.FORMAT_EAN_8,
            Barcode.FORMAT_UPC_A,
            Barcode.FORMAT_UPC_E,
            Barcode.FORMAT_DATA_MATRIX,
            Barcode.FORMAT_QR_CODE,
            Barcode.FORMAT_PDF417,
        )
        .enableAutoZoom()
        .build()

    private val scanner by lazy { GmsBarcodeScanning.getClient(appContext, options) }
    private val installer by lazy { ModuleInstall.getClient(appContext) }

    /**
     * Asks Play services to fetch the scanner module when convenient (idle, unmetered), so the first
     * scan is usually instant. Does nothing if it's already there; failures are ignored.
     */
    fun installLater() {
        runCatching { installer.deferredInstall(scanner) }
    }

    /**
     * Opens the scanner, first downloading it if needed. [onDownload] gets the fraction done (null
     * while the size isn't known) for as long as a download runs; [onLaunch] is called as the
     * scanner's screen is asked for.
     */
    suspend fun scan(onDownload: (Float?) -> Unit, onLaunch: () -> Unit): Result = try {
        val available = installer.areModulesAvailable(scanner).awaitOrNull()?.areModulesAvailable() == true
        if (!available) {
            onDownload(null)
            val installed = withTimeoutOrNull(DOWNLOAD_TIMEOUT_MS) { install(onDownload) }
            if (installed != true) {
                return Result.Failed("Couldn't download the barcode scanner. Check your connection and try again.")
            }
        }
        // The scanner opens its screen from the application context, which Android blocks while the
        // app is in the background, and then the scan never finishes. Allow a moment for a cold start.
        if (!inForeground()) return if (available) Result.Cancelled else Result.Ready
        onLaunch()
        // Outer null: timed out. Inner null: the user cancelled.
        val reply = withTimeoutOrNull(SCAN_TIMEOUT_MS) { Reply(scanner.startScan().awaitOrNull()) }
        val barcode = reply?.barcode
        when {
            reply == null -> Result.TimedOut
            barcode == null -> Result.Cancelled
            else -> {
                val text = barcode.rawValue
                    ?: barcode.rawBytes?.toString(Charsets.ISO_8859_1)
                    ?: barcode.displayValue
                if (text.isNullOrBlank()) Result.Failed(NOTHING_READ) else Result.Scanned(text, kindOf(barcode.format))
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: MlKitException) {
        when (e.errorCode) {
            MlKitException.CODE_SCANNER_CANCELLED, MlKitException.CODE_SCANNER_TASK_IN_PROGRESS -> Result.Cancelled
            MlKitException.CODE_SCANNER_UNAVAILABLE ->
                Result.Failed("The barcode scanner is still downloading. Try again in a minute.")
            MlKitException.CODE_SCANNER_GOOGLE_PLAY_SERVICES_VERSION_TOO_OLD ->
                Result.Failed("Update Google Play services to scan barcodes.")
            MlKitException.CODE_SCANNER_CAMERA_PERMISSION_NOT_GRANTED ->
                Result.Failed("Google Play services needs the camera to scan. Allow it in the phone's Settings.")
            else -> Result.Failed(NOTHING_READ)
        }
    } catch (e: ApiException) {
        // No (or a disabled) Google Play services: the scanner can't run on this phone.
        Result.Failed("Scanning needs Google Play services. Type the number in instead.")
    } catch (e: Exception) {
        Result.Failed(NOTHING_READ)
    }

    /** True once the app is in front (STARTED), waiting up to a second for an activity that's starting. */
    private suspend fun inForeground(): Boolean {
        val lifecycle = ProcessLifecycleOwner.get().lifecycle
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return true
        return withTimeoutOrNull(FOREGROUND_WAIT_MS) {
            lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.STARTED) }
        } != null
    }

    /** Downloads the scanner module now. True once it's installed; false if Play services gave up. */
    private suspend fun install(onDownload: (Float?) -> Unit): Boolean = suspendCancellableCoroutine { cont ->
        val listener = object : InstallStatusListener {
            override fun onInstallStatusUpdated(update: ModuleInstallStatusUpdate) {
                if (!cont.isActive) return // finished or given up: a late update changes nothing
                when (update.installState) {
                    InstallState.STATE_COMPLETED -> finish(true)
                    InstallState.STATE_FAILED, InstallState.STATE_CANCELED -> finish(false)
                    else -> update.progressInfo?.let { p ->
                        if (p.totalBytesToDownload > 0) {
                            onDownload((p.bytesDownloaded.toFloat() / p.totalBytesToDownload).coerceIn(0f, 1f))
                        }
                    }
                }
            }

            fun finish(installed: Boolean) {
                installer.unregisterListener(this)
                if (cont.isActive) cont.resume(installed)
            }
        }
        cont.invokeOnCancellation { installer.unregisterListener(listener) }
        val request = ModuleInstallRequest.newBuilder().addApi(scanner).setListener(listener).build()
        installer.installModules(request)
            .addOnSuccessListener { if (it.areModulesAlreadyInstalled()) listener.finish(true) }
            .addOnFailureListener { e ->
                installer.unregisterListener(listener)
                if (cont.isActive) cont.resumeWithException(e)
            }
    }

    private companion object {
        const val NOTHING_READ = "Couldn't read that barcode. Try again, or type the number in."

        /** Long enough for a slow connection; leaving the Add screen stops waiting sooner. */
        const val DOWNLOAD_TIMEOUT_MS = 120_000L

        /** Generous: the scanner's screen stays open while the user lines up the label. */
        const val SCAN_TIMEOUT_MS = 5 * 60_000L

        const val FOREGROUND_WAIT_MS = 1_000L

        fun kindOf(format: Int): BarcodeKind = when (format) {
            Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E -> BarcodeKind.PRODUCT
            Barcode.FORMAT_ITF -> BarcodeKind.ITF
            else -> BarcodeKind.OTHER
        }
    }
}

/** The scanner's answer: the barcode, or null if the user cancelled. */
private class Reply(val barcode: Barcode?)

/** Waits for a Play services task: its result, null if it was cancelled, or its exception. */
private suspend fun <T> Task<T>.awaitOrNull(): T? = suspendCancellableCoroutine { cont ->
    addOnCompleteListener { task ->
        when {
            task.isCanceled -> cont.resume(null)
            task.isSuccessful -> cont.resume(task.result)
            else -> cont.resumeWithException(task.exception ?: IllegalStateException("Task failed"))
        }
    }
}
