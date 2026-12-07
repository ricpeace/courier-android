package com.ricmakepeace.courier.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.text.format.DateFormat
import androidx.collection.intSetOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.state.GlanceStateDefinition
import com.ricmakepeace.courier.DemoDeliveries
import com.ricmakepeace.courier.data.DeliveryRepository
import com.ricmakepeace.courier.data.DigestCache
import com.ricmakepeace.courier.data.FileMemo
import com.ricmakepeace.courier.data.SavedDigest
import com.ricmakepeace.courier.data.ShortTexts
import com.ricmakepeace.courier.work.RefreshWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The "Deliveries" home-screen widget. It only reads what the app has saved: Parcel's list
 * (never fetched here, so it can't spend the hourly API budget), and, while the on-device AI is
 * switched on, the AI's short names and digest. It never calls the AI itself (AICore refuses
 * apps in the background); the app writes those while it's open.
 */
class CourierWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Responsive(WidgetSizes.ALL)

    override val previewSizeMode = SizeMode.Responsive(WidgetSizes.ALL)

    /** No per-widget state: every instance shows the same deliveries. */
    override val stateDefinition: GlanceStateDefinition<*>? = null

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        WidgetClock.scheduleNextMidnight(context)
        val startVersion = CourierWidgets.version.value
        val first = WidgetData.load(context)
        provideContent {
            // A running session only recomposes on update(), so reload when the app says the data changed.
            val version by CourierWidgets.version.collectAsState()
            var model by remember { mutableStateOf(first) }
            LaunchedEffect(version) {
                if (version != startVersion) model = WidgetData.load(context)
            }
            // Text is in sp: the layout fits as many rows as the user's font size allows.
            WidgetTheme { WidgetContent(model, context.resources.configuration.fontScale) }
        }
    }

    /** The widget picker's preview (Android 15+): made-up deliveries, never the user's own. */
    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val model = WidgetPreviewData.model()
        provideContent { WidgetTheme { WidgetContent(model, context.resources.configuration.fontScale) } }
    }
}

class CourierWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CourierWidget()

    /** The first widget was added: background checks may now be wanted just to keep it fresh. */
    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        syncChecks(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetClock.cancel(context) // the last widget was removed
        syncChecks(context)
    }

    /**
     * Starts or stops the background checks without the app being opened. It asks Android which
     * widgets exist now rather than trusting which broadcast this was: removing the last widget
     * and adding one straight after sends both, and they may be handled in either order.
     */
    private fun syncChecks(context: Context) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                RefreshWorker.sync(app)
            } catch (_: Exception) {
                // The app re-plans on its next start, and a check that's no longer wanted stops itself.
            } finally {
                pending.finish()
            }
        }
    }
}

/** What the rest of the app calls; keeps data/ and work/ free of Glance. */
object CourierWidgets {
    private val _version = MutableStateFlow(0)

    /** Bumped on every [updateAll], so widgets already on screen reload their data. */
    internal val version = _version.asStateFlow()

    /**
     * Whether a Courier widget is on any home screen now. Asks Android directly (no Glance session
     * needed), so it's safe from a receiver or the worker. False if Android can't say.
     */
    fun anyPlaced(context: Context): Boolean = try {
        val app = context.applicationContext
        AppWidgetManager.getInstance(app).getAppWidgetIds(ComponentName(app, CourierWidgetReceiver::class.java)).isNotEmpty()
    } catch (_: Exception) {
        false // e.g. a device without home-screen widgets
    }

    /**
     * Redraws every Courier widget from the saved data. Cheap when there are none. Never throws:
     * a widget that can't redraw keeps its last picture.
     */
    suspend fun updateAll(context: Context) {
        val app = context.applicationContext
        _version.update { it + 1 }
        try {
            // The midnight alarm first: a caller's time limit (the clock receiver's) mustn't skip it.
            if (GlanceAppWidgetManager(app).getGlanceIds(CourierWidget::class.java).isNotEmpty()) {
                WidgetClock.scheduleNextMidnight(app)
            }
            CourierWidget().updateAll(app)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Nothing to do: the next update tries again.
        }
    }

    /** App-wide, so a redraw asked for by a screen that then closes still happens. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val requests = Channel<Context>(Channel.CONFLATED)
    private const val REDRAW_GAP_MS = 500L

    init {
        scope.launch {
            while (true) {
                updateAll(requests.receive())
                delay(REDRAW_GAP_MS)
            }
        }
    }

    /**
     * Asks for [updateAll] soon, without waiting. Requests are conflated: a burst (several short
     * texts saved in a row) becomes one or two redraws, at most one every [REDRAW_GAP_MS].
     */
    fun requestUpdate(context: Context) {
        requests.trySend(context.applicationContext)
    }

    /** Bump when the picker preview changes, so it's published again (Android rate-limits it). */
    private const val PREVIEW_VERSION = 1
    private const val PREFS = "widget"
    private const val KEY_PREVIEW = "preview_version"

    /** Publishes the picker preview (Android 15+) once per [PREVIEW_VERSION]. Call while the app is open. */
    suspend fun publishPreviewIfNeeded(context: Context) {
        if (Build.VERSION.SDK_INT < 35) return
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getInt(KEY_PREVIEW, 0) == PREVIEW_VERSION) return
        try {
            val result = GlanceAppWidgetManager(app).setWidgetPreviews(
                CourierWidgetReceiver::class,
                intSetOf(AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN),
            )
            if (result == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS) {
                prefs.edit { putInt(KEY_PREVIEW, PREVIEW_VERSION) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The XML preview (previewLayout) still shows; try again next launch.
        }
    }
}

/** Reads the saved data for the widget. Never asks Parcel or the AI. */
internal object WidgetData {
    // The app writes these while it's open; a redraw reads them again only once they've changed.
    private var shortTextFile: FileMemo<Map<String, String>>? = null
    private var digestFile: FileMemo<SavedDigest?>? = null

    suspend fun load(context: Context): WidgetModel {
        val app = context.applicationContext
        val repo = DeliveryRepository.get(app)
        val ai = repo.onDeviceAiEnabled
        val connected = repo.apiKey != null
        // Debug builds also show the demo deliveries, as the app does (release: none).
        val deliveries = if (connected) DemoDeliveries.load(app) + repo.cachedDeliveries().orEmpty() else emptyList()
        val shortTexts = if (ai) shortTexts(app).get() else emptyMap()
        val digest = if (ai) digest(app).get() else null
        val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), if (DateFormat.is24HourFormat(app)) "Hm" else "hm")
        val timeFormat = DateTimeFormatter.ofPattern(pattern)
        return WidgetModels.build(
            WidgetInput(
                connected = connected,
                keyRejected = repo.keyRejected,
                deliveries = deliveries,
                shortTexts = shortTexts,
                digest = digest,
                lastUpdated = repo.lastUpdated,
                nowMillis = System.currentTimeMillis(),
                zone = ZoneId.systemDefault(),
                formatTime = { it.format(timeFormat) },
            ),
        )
    }

    @Synchronized
    private fun shortTexts(app: Context) = shortTextFile
        ?: FileMemo(File(app.filesDir, ShortTexts.FILE_NAME)) { ShortTexts.readOnly(it).known() }.also { shortTextFile = it }

    @Synchronized
    private fun digest(app: Context) = digestFile
        ?: FileMemo(File(app.filesDir, DigestCache.FILE_NAME)) { DigestCache(it).read() }.also { digestFile = it }
}
