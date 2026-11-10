# Courier — Code Review Dossier

Prepared for an independent technical review. Snapshot of commit `f807a7f` on `main`, generated 2026-11-10.

Courier is an unofficial Android client for [Parcel](https://parcelapp.net) (by Ivan Pavlov), built on Parcel's
public Premium API. One developer, personal sideloaded use, ~4,700 lines of Kotlin across 32 files (incl. tests).

Everything below was checked against the code at this commit. Where code is quoted, it is verbatim. Where the
document gives an opinion, it says so.

---

## 1. Project & build topology

### 1.1 Directory tree

Excludes `.git`, `.gradle`, `.kotlin`, `.idea` and every `build/` directory. `local.properties` and `HANDOVER.md`
exist locally but are gitignored (not in the repo).

```
courier-android/
├── app/
│   ├── src/
│   │   ├── debug/
│   │   │   ├── java/
│   │   │   │   └── com/
│   │   │   │       └── ricmakepeace/
│   │   │   │           └── courier/
│   │   │   │               ├── DebugNotifyReceiver.kt
│   │   │   │               └── DemoDeliveries.kt
│   │   │   └── AndroidManifest.xml
│   │   ├── main/
│   │   │   ├── java/
│   │   │   │   └── com/
│   │   │   │       └── ricmakepeace/
│   │   │   │           └── courier/
│   │   │   │               ├── data/
│   │   │   │               │   ├── CarrierDetector.kt
│   │   │   │               │   ├── DateParse.kt
│   │   │   │               │   ├── DeliveryRepository.kt
│   │   │   │               │   ├── MapRoute.kt
│   │   │   │               │   ├── Models.kt
│   │   │   │               │   ├── NotificationRules.kt
│   │   │   │               │   ├── ParcelApi.kt
│   │   │   │               │   ├── PlaceLookup.kt
│   │   │   │               │   └── RefreshSchedule.kt
│   │   │   │               ├── ui/
│   │   │   │               │   ├── AddDeliveryScreen.kt
│   │   │   │               │   ├── Components.kt
│   │   │   │               │   ├── CourierApp.kt
│   │   │   │               │   ├── Dates.kt
│   │   │   │               │   ├── DeliveryDetailScreen.kt
│   │   │   │               │   ├── DeliveryListScreen.kt
│   │   │   │               │   ├── DeliveryMap.kt
│   │   │   │               │   ├── SettingsScreen.kt
│   │   │   │               │   └── Theme.kt
│   │   │   │               ├── work/
│   │   │   │               │   ├── NotificationActionReceiver.kt
│   │   │   │               │   ├── Notifier.kt
│   │   │   │               │   ├── RefreshWorker.kt
│   │   │   │               │   └── StatusIcons.kt
│   │   │   │               ├── MainActivity.kt
│   │   │   │               └── MainViewModel.kt
│   │   │   ├── res/
│   │   │   │   ├── drawable/
│   │   │   │   │   ├── ic_launcher_foreground.xml
│   │   │   │   │   └── ic_notification.xml
│   │   │   │   ├── mipmap-anydpi-v26/
│   │   │   │   │   └── ic_launcher.xml
│   │   │   │   ├── values/
│   │   │   │   │   ├── colors.xml
│   │   │   │   │   ├── strings.xml
│   │   │   │   │   └── themes.xml
│   │   │   │   └── values-night/
│   │   │   │       └── themes.xml
│   │   │   └── AndroidManifest.xml
│   │   ├── release/
│   │   │   └── java/
│   │   │       └── com/
│   │   │           └── ricmakepeace/
│   │   │               └── courier/
│   │   │                   └── DemoDeliveries.kt
│   │   └── test/
│   │       ├── java/
│   │       │   └── com/
│   │       │       └── ricmakepeace/
│   │       │           └── courier/
│   │       │               └── data/
│   │       │                   ├── CarrierDetectorTest.kt
│   │       │                   ├── MapRouteTest.kt
│   │       │                   ├── NotificationRulesTest.kt
│   │       │                   ├── ParsingTest.kt
│   │       │                   └── RefreshPlannerTest.kt
│   │       └── resources/
│   │           └── sample_deliveries.json
│   ├── build.gradle.kts
│   └── proguard-rules.pro
├── demo/
│   └── demo.json
├── gradle/
│   └── wrapper/
│       ├── gradle-wrapper.jar
│       └── gradle-wrapper.properties
├── .gitignore
├── build.gradle.kts
├── CODE_REVIEW_DOSSIER.md
├── gradle.properties
├── gradlew
├── gradlew.bat
├── LICENSE
├── README.md
└── settings.gradle.kts
```

### 1.2 Version catalog

**Not used.** There is no `gradle/libs.versions.toml`. All versions are inline strings in the two build files
below. Gradle wrapper: `gradle-9.8.2-bin.zip`.

### 1.3 `settings.gradle.kts`

```kotlin
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "Courier"
include(":app")
```

### 1.4 Root `build.gradle.kts`

```kotlin
plugins {
    id("com.android.application") version "9.5.1" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}
```

### 1.5 `gradle.properties`

```properties
org.gradle.jvmargs=-Xmx3g -Dfile.encoding=UTF-8
android.useAndroidX=true
kotlin.code.style=official
```

### 1.6 `app/build.gradle.kts`

```kotlin
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.ricmakepeace.courier"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.ricmakepeace.courier"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        // The map library ships native code for every CPU (13 MB each). Release is for the phone (arm64);
        // debug also keeps x86_64 for the emulator.
        debug {
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
        release {
            ndk { abiFilters += listOf("arm64-v8a") }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Personal sideloaded app: sign release builds with the local debug key.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("org.maplibre.gl:android-sdk:13.7.1")
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}
```

Notes:
- AGP 9.5.1 with **built-in Kotlin** (no `org.jetbrains.kotlin.android` plugin); only the Compose compiler plugin is applied.
- `compileSdk` 37.2, `targetSdk` 36, `minSdk` 26. Lint flags the target as not the latest (see §6).
- **Release is signed with the debug keystore** (deliberate: personal sideload, keeps data across debug/release installs). Not shippable to Play as-is.
- `versionCode = 1` / `versionName = "1.0"` have never been bumped.
- `material-icons-extended` is pinned outside the Compose BOM (1.7.8) and is a very large artifact; R8 strips it in release, debug builds carry it all.
- No `testInstrumentationRunner`, no `androidTest` dependencies, no lint configuration block, no static-analysis plugins (detekt/ktlint).

### 1.7 `app/proguard-rules.pro`

```
# Rules are supplied by the AndroidX libraries; org.json is part of Android.
```

### 1.8 `app/src/main/AndroidManifest.xml`

```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
    <!-- Live Updates (Android 16+): the status-bar chip while a parcel is out for delivery. -->
    <uses-permission android:name="android.permission.POST_PROMOTED_NOTIFICATIONS" />

    <application
        android:allowBackup="false"
        android:icon="@mipmap/ic_launcher"
        android:label="@string/app_name"
        android:supportsRtl="true"
        android:theme="@style/Theme.Courier">

        <activity
            android:name=".MainActivity"
            android:exported="true"
            android:launchMode="singleTop"
            android:windowSoftInputMode="adjustResize">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>

        <receiver
            android:name=".work.NotificationActionReceiver"
            android:exported="false" />
    </application>
</manifest>
```

### 1.9 `app/src/debug/AndroidManifest.xml` (merged into debug builds only)

```xml
<?xml version="1.0" encoding="utf-8"?>
<!-- Debug builds only: lets the emulator replay a "before/after" pair of delivery lists. -->
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application>
        <receiver
            android:name=".DebugNotifyReceiver"
            android:exported="true" />
    </application>
</manifest>
```

---

## 2. Architecture & dependency injection

### 2.1 What the pattern actually is

**Single-activity Jetpack Compose app with one `AndroidViewModel` exposing one immutable `UiState` through a
`StateFlow`.** The closest label is *MVVM with a single-state-object (MVI-flavoured) UI state*, but there is no
intent/action type and no reducer: the ViewModel exposes ordinary methods (`refresh()`, `addDelivery()`, …) that
call `_state.update { … }`.

Layers as they exist on disk:

| Package | Contents | Role |
|---|---|---|
| `ui/` | 9 files, all `@Composable` + one plain state-holder class (`RouteMapController`) | Screens, hand-rolled navigation, theme |
| root | `MainActivity`, `MainViewModel` (+ `UiState`) | Single activity; the only ViewModel |
| `data/` | `DeliveryRepository` (class, singleton), `PlaceLookup` (class, singleton), `ParcelApi` (object), pure-logic `object`s: `NotificationRules`, `RefreshPlanner`, `MapRoute`, `CarrierDetector`, `DateParse`; models + JSON parsing in `Models.kt` | Data access, persistence, business rules |
| `work/` | `RefreshWorker` (WorkManager), `Notifier` (object), `NotificationActionReceiver`, `StatusIcons` | Background checks and notifications |
| `src/debug`, `src/release` | `DemoDeliveries` (debug reads `files/demo.json`; release is an empty stub), `DebugNotifyReceiver` (debug only) | Test hooks |

What it is **not**: there are no Clean Architecture layers (no use cases, no repository interfaces, no separate
domain model — the API-parsed `Delivery` data class flows straight into the UI), no DI framework, and no
Navigation library.

The design choice that holds up best: business rules (notification filtering, quiet hours, refresh planning,
route building, carrier detection, date parsing) are pure functions in `object`s with no Android
dependencies, and those are exactly the parts that have unit tests.

### 2.2 Where the pattern is inconsistent

1. **UI reaches into the data layer directly.** `ui/DeliveryMap.kt` `rememberRouteStops()` calls
   `PlaceLookup.get(context).lookUp(...)` from inside `produceState`, bypassing the ViewModel. Geocoding results
   are therefore not part of `UiState`, are not testable through the VM, and are re-requested (from cache) per
   composition key.
2. **`work/` depends on `ui/`.** `work/Notifier.kt` imports `com.ricmakepeace.courier.ui.Dates` and
   `com.ricmakepeace.courier.ui.color` (status colours are defined in the Compose theme and reused for
   notification accent colours). The dependency arrow points the wrong way.
3. **Two sources of truth for settings.** Settings live in `SharedPreferences` inside `DeliveryRepository`, and a
   copy lives in `UiState`. They are synced by hand. Example: `MainViewModel.refresh()` re-reads
   `repo.mutedDeliveries` on every call because `NotificationActionReceiver` can change it while the app is in
   the background. Nothing is reactive (no `Flow` from preferences / no DataStore).
4. **Non-reactive values read during composition.** `MainViewModel.readsUsedThisHour` and `addsLeftToday` are
   plain getters that read preferences; `CourierApp` passes them into screens at composition time. They are not
   in `UiState` and do not trigger recomposition when they change.
5. **Split navigation ownership.** The current route is a `rememberSaveable` `String` in `CourierApp`, but
   deep-link requests from notifications go through `MainViewModel.openRequest` (a `StateFlow<String?>` that the
   UI consumes and clears). Back handling is a single `BackHandler` that always returns to the list (no back
   stack).
6. **Some screens own business-relevant state locally.** `AddDeliveryScreen` holds all form state in
   `rememberSaveable` and calls `CarrierDetector.guess(...)` directly from composition; `RouteMapController`
   (selection, camera) lives in composition. Defensible for UI-only state, but inconsistent with "everything in
   the VM".
7. **The ViewModel performs platform side effects directly.** It extends `AndroidViewModel` to get an
   `Application` and calls `Notifier.syncLiveUpdates`, `Notifier.cancelFor/All`, `RefreshWorker.schedule/cancel`.
8. **One ViewModel for every screen** (list, detail, add, settings). 244 lines today; it is the obvious place
   where growth will hurt.
9. **Debug concerns in production state.** `UiState.demoDeliveries` / `visibleDeliveries` exist in release
   builds (always empty there).

### 2.3 Application class

**There is none.** The manifest's `<application>` has no `android:name`, so the platform default
`android.app.Application` is used. Nothing is initialised at process start; singletons are created lazily on
first access, and MapLibre is initialised lazily the first time a map is shown.

### 2.4 Dependency injection setup

**No DI framework (no Hilt, Koin, Dagger, or manual container).** Dependencies are obtained through a
service-locator pattern:

- Two lazily-created, process-wide singletons with a double-checked-locking `get(context)`:
  `DeliveryRepository.get(context)` and `PlaceLookup.get(context)`.
- Everything else is a Kotlin `object` called statically: `ParcelApi`, `Notifier`, `NotificationRules`,
  `RefreshPlanner`, `MapRoute`, `CarrierDetector`, `DateParse`, `StatusIcons`, `Dates`, `DemoDeliveries`.
- `MainViewModel` is created by the default `AndroidViewModelFactory` (`by viewModels()`), and pulls the
  repository itself in a property initialiser.

Call sites of `DeliveryRepository.get(...)`: `MainViewModel.kt:51`, `RefreshWorker.kt:30, 68, 72`,
`Notifier.kt:88, 116`, `NotificationActionReceiver.kt:13`. Call site of `PlaceLookup.get(...)`:
`ui/DeliveryMap.kt:140`.

Consequence (opinion): `ParcelApi`, the clock (`System.currentTimeMillis()` / `LocalDateTime.now()`), the
dispatchers and the repository cannot be substituted, which is why there are no ViewModel, repository, worker
or network tests (§6).

The complete "DI setup" therefore consists of these verbatim excerpts:

`data/DeliveryRepository.kt` (companion object, lines 251–257):

```kotlin
        @Volatile private var instance: DeliveryRepository? = null

        fun get(context: Context): DeliveryRepository =
            instance ?: synchronized(this) {
                instance ?: DeliveryRepository(context.applicationContext).also { instance = it }
            }
    }
```

`data/PlaceLookup.kt` (companion object, lines 132–139):

```kotlin
    companion object {
        private const val MAX_RESULTS = 5
        private const val MISS_RETRY_MS = 3 * 24 * 60 * 60 * 1000L

        @Volatile private var instance: PlaceLookup? = null
        fun get(context: Context): PlaceLookup =
            instance ?: synchronized(this) { instance ?: PlaceLookup(context).also { instance = it } }
    }
```

`MainViewModel.kt` (construction, lines 49–51):

```kotlin
class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = DeliveryRepository.get(app)
```

`MainActivity.kt` (the single activity; full file):

```kotlin
package com.ricmakepeace.courier

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.ricmakepeace.courier.ui.CourierApp
import com.ricmakepeace.courier.ui.CourierTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            CourierTheme {
                CourierApp(viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent?.getStringExtra(EXTRA_DELIVERY_ID)?.let {
            viewModel.openDelivery(it)
            intent.removeExtra(EXTRA_DELIVERY_ID)
        }
    }

    companion object {
        const val EXTRA_DELIVERY_ID = "delivery_id"
    }
}
```

---

## 3. Data, persistence & network layer

### 3.1 Local persistence: what exists

**No Room, no DataStore, no SQLite.** Persistence is:

| Store | Location | Contents | Written by |
|---|---|---|---|
| `SharedPreferences` `"courier"` | app private | API key (plaintext), settings, muted/dismissed id sets, rate-limit ledgers as comma-separated epoch-ms strings, `last_updated`, `last_attempt`, `next_check_at` | `DeliveryRepository` |
| `files/deliveries.json` | app private | The **raw** JSON body of Parcel's last `deliveries` response | `DeliveryRepository.refresh()` via `writeFileAtomically` |
| `files/carriers.json` | app private | Raw carriers JSON, refreshed when older than 24 h | `DeliveryRepository.carriers()` |
| `files/places.json` | app private | Geocoding cache: name → `{"p": [[lat, lon], …]}` or `{"miss": epochMs}` | `PlaceLookup` |
| `files/demo.json`, `before.json`, `after.json` | app private, debug only | Test fixtures pushed over `adb run-as` | developer |

**Schemas/migrations:** there is no schema versioning. The "migrations" that exist are ad hoc:
- `PlaceLookup.load()` still reads the previous single-point format (`{"lat","lon"}`) and an old `null` miss.
- `RefreshWorker` cancels the old periodic work name `"parcel-refresh"`; `Notifier.ensureChannels` deletes the
  old `"delivery_updates"` channel.
- Preference enums are stored by `name` and fall back to defaults when unknown.

Writes to JSON files go through `writeFileAtomically` (temp file + rename, with a non-atomic fallback if rename
fails). `places.json` is **never pruned**, so it grows with every distinct location name ever seen.

### 3.2 Models and JSON parsing (`data/Models.kt`, verbatim)

There is no serialization library: parsing is hand-written against `org.json` (bundled with Android; added as a
`testImplementation` dependency for JVM tests).

```kotlin
package com.ricmakepeace.courier.data

import org.json.JSONObject

/** Parcel's status codes, as documented at parcelapp.net/help/api-view-deliveries.html */
enum class DeliveryStatus(val code: Int, val label: String) {
    DELIVERED(0, "Delivered"),
    FROZEN(1, "No recent updates"),
    IN_TRANSIT(2, "In transit"),
    READY_FOR_PICKUP(3, "Ready for pickup"),
    OUT_FOR_DELIVERY(4, "Out for delivery"),
    NOT_FOUND(5, "Not found"),
    FAILED_ATTEMPT(6, "Delivery attempt failed"),
    EXCEPTION(7, "Needs attention"),
    INFO_RECEIVED(8, "Label created");

    companion object {
        fun fromCode(code: Int) = entries.firstOrNull { it.code == code } ?: NOT_FOUND
    }
}

data class DeliveryEvent(
    val text: String,
    val date: String,
    val location: String?,
    val additional: String?,
)

data class Delivery(
    val carrierCode: String,
    val description: String,
    val status: DeliveryStatus,
    val trackingNumber: String,
    /** Newest first. */
    val events: List<DeliveryEvent>,
    val extraInformation: String?,
    val dateExpected: String?,
    val dateExpectedEnd: String?,
    val timestampExpected: Long?,
    val timestampExpectedEnd: Long?,
) {
    val id: String get() = "$carrierCode|$trackingNumber"
    val latestEvent: DeliveryEvent? get() = events.firstOrNull()

    /** When Parcel expects it: the exact timestamp when there is one, otherwise the date text. */
    val expectedStart: DateParse.Parsed?
        get() = timestampExpected?.let(DateParse::fromEpoch) ?: DateParse.parse(dateExpected)

    val expectedEnd: DateParse.Parsed?
        get() = timestampExpectedEnd?.let(DateParse::fromEpoch) ?: DateParse.parse(dateExpectedEnd)
}

data class Carrier(
    val code: String,
    val name: String,
    val otherNames: List<String>,
    /** 0 = nothing extra, 1 = postcode, 2 = email, other values = carrier-specific. */
    val extraRequired: Int,
) {
    val showsPostcode get() = extraRequired != 0 && extraRequired != 2
    val showsEmail get() = extraRequired != 0 && extraRequired != 1
    val requiresPostcode get() = extraRequired == 1
    val requiresEmail get() = extraRequired == 2
}

data class NewDelivery(
    val trackingNumber: String,
    val carrierCode: String,
    val description: String,
    val postcode: String?,
    val email: String?,
    val sendPushConfirmation: Boolean,
)

internal fun JSONObject.stringOrNull(key: String): String? =
    if (has(key) && !isNull(key)) optString(key).trim().takeIf { it.isNotEmpty() } else null

internal fun JSONObject.longOrNull(key: String): Long? =
    if (has(key) && !isNull(key)) optLong(key, Long.MIN_VALUE).takeIf { it != Long.MIN_VALUE } else null

fun parseDeliveries(json: String): List<Delivery> {
    val arr = JSONObject(json).optJSONArray("deliveries") ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(::parseDelivery) }
}

private fun parseDelivery(o: JSONObject): Delivery {
    val arr = o.optJSONArray("events")
    val events = if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { i ->
        arr.optJSONObject(i)?.let { e ->
            DeliveryEvent(
                text = e.optString("event"),
                date = e.optString("date"),
                location = e.stringOrNull("location"),
                additional = e.stringOrNull("additional"),
            )
        }
    }
    // Make sure the newest event is first, whatever order the carrier supplied.
    val parsedDates = events.map { DateParse.parse(it.date)?.dateTime }
    val ordered = when {
        events.size < 2 -> events
        parsedDates.all { it != null } -> events.zip(parsedDates).sortedByDescending { it.second }.map { it.first }
        else -> {
            // Some dates are in an unknown format: keep the carrier's order, but flip it
            // if the dates we can read show it runs oldest-first.
            val known = parsedDates.filterNotNull()
            if (known.size >= 2 && known.first() < known.last()) events.reversed() else events
        }
    }

    val tracking = o.optString("tracking_number")
    return Delivery(
        carrierCode = o.optString("carrier_code"),
        description = o.optString("description").ifBlank { tracking },
        status = DeliveryStatus.fromCode(o.optInt("status_code", DeliveryStatus.NOT_FOUND.code)),
        trackingNumber = tracking,
        events = ordered,
        extraInformation = o.stringOrNull("extra_information"),
        dateExpected = o.stringOrNull("date_expected"),
        dateExpectedEnd = o.stringOrNull("date_expected_end"),
        timestampExpected = o.longOrNull("timestamp_expected"),
        timestampExpectedEnd = o.longOrNull("timestamp_expected_end"),
    )
}

fun parseCarriers(json: String): List<Carrier> {
    val root = JSONObject(json)
    return root.keys().asSequence().mapNotNull { code ->
        val c = root.optJSONObject(code) ?: return@mapNotNull null
        val variations = c.optJSONObject("name_variations")?.let { v ->
            v.keys().asSequence().map { v.optString(it) }.filter { it.isNotBlank() }.toList()
        } ?: emptyList()
        Carrier(code, c.optString("name", code), variations, c.optInt("extra_required", 0))
    }.sortedBy { it.name.lowercase() }.toList()
}
```

### 3.3 Network definition (`data/ParcelApi.kt`, verbatim)

**No Retrofit, Ktor or OkHttp.** A ~90-line `object` over `HttpURLConnection`. No interceptors, no HTTP cache,
no retries, no certificate pinning. Three endpoints: `GET deliveries/?filter_mode=recent`, `POST add-delivery/`,
`GET supported_carriers.json` (unauthenticated). Every failure is mapped to a single `ApiException` carrying a
**user-facing English message** (so the network layer decides UI copy).

```kotlin
package com.ricmakepeace.courier.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class ApiException(message: String, val rateLimited: Boolean = false) : Exception(message)

/** Thin client for Parcel's official API (premium accounts). */
object ParcelApi {
    private const val BASE = "https://api.parcel.app/external"

    /** Returns the raw JSON so it can be cached as-is. */
    suspend fun fetchDeliveriesJson(apiKey: String): String = withContext(Dispatchers.IO) {
        val body = request("$BASE/deliveries/?filter_mode=recent", apiKey, postBody = null)
        checkSuccess(body)
        body
    }

    suspend fun addDelivery(apiKey: String, d: NewDelivery) = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("tracking_number", d.trackingNumber)
            put("carrier_code", d.carrierCode)
            put("description", d.description)
            put("send_push_confirmation", d.sendPushConfirmation)
            d.postcode?.let { put("postcode", it) }
            d.email?.let { put("email", it) }
        }
        checkSuccess(request("$BASE/add-delivery/", apiKey, payload.toString()))
    }

    suspend fun fetchCarriersJson(): String = withContext(Dispatchers.IO) {
        request("$BASE/supported_carriers.json", apiKey = null, postBody = null)
    }

    private fun checkSuccess(body: String) {
        val json = try {
            JSONObject(body)
        } catch (e: JSONException) {
            throw ApiException("Parcel sent an unexpected reply.")
        }
        if (!json.optBoolean("success")) {
            throw ApiException(json.stringOrNull("error_message") ?: "Parcel reported an error.")
        }
    }

    private fun errorMessageFrom(body: String): String? =
        runCatching { JSONObject(body).stringOrNull("error_message") }.getOrNull()

    private fun request(url: String, apiKey: String?, postBody: String?): String {
        val conn = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (e: IOException) {
            throw ApiException("Couldn't reach Parcel. Check your connection.")
        }
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "Courier-Android/1.0")
            apiKey?.let { conn.setRequestProperty("api-key", it) }
            if (postBody != null) {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(postBody.toByteArray()) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            when {
                code == 429 -> throw ApiException(
                    errorMessageFrom(text) ?: "Parcel's request limit has been reached. Try again later.",
                    rateLimited = true,
                )
                code == 401 || code == 403 -> throw ApiException(
                    errorMessageFrom(text) ?: "Parcel didn't accept the API key. Check it in Settings.",
                )
                code !in 200..299 -> throw ApiException(errorMessageFrom(text) ?: "Parcel server error ($code).")
            }
            return text
        } catch (e: IOException) {
            throw ApiException("Couldn't reach Parcel. Check your connection.")
        } finally {
            conn.disconnect()
        }
    }
}
```

### 3.4 Repository: `data/DeliveryRepository.kt` (verbatim)

How errors, retries and offline are handled, as implemented:
- **Errors:** `ApiException` propagates to the caller. The ViewModel shows it as a snackbar for user-initiated
  refreshes, and swallows it for automatic ones unless it is *not* a rate-limit error. The worker swallows
  everything except cancellation.
- **Retries:** none, by design. Parcel counts failed calls against the 20/hour quota, so a failed check waits
  for the next planned slot (`RefreshPlanner.nextCheckAt` uses the last *attempt*, not the last success).
- **Rate limiting:** client-side sliding-window ledgers in preferences (`read_times`, `add_times`). A read is
  recorded **before** the HTTP call. The ledger only knows about this device; other clients using the same key
  (Parcel says Home Assistant is a typical one) are invisible to it, and a server 429 is the backstop.
- **Offline:** the last good response is on disk and shown on launch (`cachedDeliveries()`); a failed refresh
  leaves it in place. No connectivity check before user-initiated calls; the worker requires `CONNECTED`.
- **Concurrency:** a `Mutex` serialises `refresh`, `replaceApiKey` and `signOut`. `addDelivery` is **not** under
  the mutex, and its quota check and `record(KEY_ADDS)` are not atomic with each other (the UI's `adding` flag is
  the only guard against a double submit).
- **Main-thread I/O:** `record()` uses `prefs.edit(commit = true)` (synchronous disk write). `addDelivery()` is
  called from `viewModelScope` (Main) and calls `record()` before switching dispatchers, so that commit happens on
  the main thread.

```kotlin
package com.ricmakepeace.courier.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** A saved copy of Parcel's list; null when the file is missing or unreadable. Call off the main thread. */
internal fun readDeliveriesFile(file: File): List<Delivery>? =
    if (!file.exists()) null else runCatching { parseDeliveries(file.readText()) }.getOrNull()

/** Writes via a temporary file so a crash mid-write never leaves a half-written file. Call off the main thread. */
internal fun writeFileAtomically(target: File, text: String) {
    val tmp = File(target.parentFile, target.name + ".tmp")
    tmp.writeText(text)
    if (!tmp.renameTo(target)) {
        target.writeText(text)
        tmp.delete()
    }
}

data class RefreshResult(val previous: List<Delivery>?, val current: List<Delivery>)

/**
 * Single source of truth for the API key, the cached deliveries and Parcel's rate limits
 * (20 reads an hour, 20 additions a day; failed calls count too). Shared by the UI and the
 * background worker so they never spend the same budget twice.
 */
class DeliveryRepository private constructor(context: Context) {

    private val prefs = context.getSharedPreferences("courier", Context.MODE_PRIVATE)
    private val deliveriesFile = File(context.filesDir, "deliveries.json")
    private val carriersFile = File(context.filesDir, "carriers.json")
    private val mutex = Mutex()

    var apiKey: String?
        get() = prefs.getString(KEY_API, null)?.takeIf { it.isNotBlank() }
        set(value) = prefs.edit {
            if (value.isNullOrBlank()) remove(KEY_API) else putString(KEY_API, value.trim())
        }

    var notificationsEnabled: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY, true)
        set(value) = prefs.edit { putBoolean(KEY_NOTIFY, value) }

    val lastUpdated: Long get() = prefs.getLong(KEY_LAST_UPDATED, 0)

    /** Last call to Parcel's list, successful or not (0 = never). */
    val lastAttempt: Long get() = prefs.getLong(KEY_LAST_ATTEMPT, 0)

    var refreshSettings: RefreshSettings
        get() = RefreshSettings(
            interval = RefreshInterval.entries.firstOrNull { it.name == prefs.getString(KEY_INTERVAL, null) }
                ?: RefreshInterval.MINUTES_15,
            dailyMinuteOfDay = prefs.getInt(KEY_DAILY_TIME, 8 * 60),
            smart = prefs.getBoolean(KEY_SMART, false),
        )
        set(value) = prefs.edit {
            putString(KEY_INTERVAL, value.interval.name)
            putInt(KEY_DAILY_TIME, value.dailyMinuteOfDay)
            putBoolean(KEY_SMART, value.smart)
        }

    var notificationSettings: NotificationSettings
        get() = NotificationSettings(
            level = NotifyLevel.entries.firstOrNull { it.name == prefs.getString(KEY_NOTIFY_LEVEL, null) }
                ?: NotifyLevel.STATUS,
            liveUpdates = prefs.getBoolean(KEY_LIVE, true),
            quietHours = prefs.getBoolean(KEY_QUIET, false),
            quietStart = prefs.getInt(KEY_QUIET_START, 22 * 60),
            quietEnd = prefs.getInt(KEY_QUIET_END, 7 * 60),
        )
        set(value) = prefs.edit {
            putString(KEY_NOTIFY_LEVEL, value.level.name)
            putBoolean(KEY_LIVE, value.liveUpdates)
            putBoolean(KEY_QUIET, value.quietHours)
            putInt(KEY_QUIET_START, value.quietStart)
            putInt(KEY_QUIET_END, value.quietEnd)
        }

    /** Deliveries the user muted from a notification or the detail screen. */
    val mutedDeliveries: Set<String> get() = idSet(KEY_MUTED)

    fun setMuted(id: String, muted: Boolean) = updateIdSet(KEY_MUTED) { if (muted) it + id else it - id }

    /** Deliveries whose live card the user swiped away or stopped; Google asks apps not to re-post them. */
    val liveDismissed: Set<String> get() = idSet(KEY_LIVE_DISMISSED)

    fun dismissLive(id: String) = updateIdSet(KEY_LIVE_DISMISSED) { it + id }

    /** Forget mutes and dismissals for deliveries that have left Parcel's list. */
    fun pruneNotificationState(currentIds: Set<String>) {
        updateIdSet(KEY_MUTED) { it intersect currentIds }
        updateIdSet(KEY_LIVE_DISMISSED) { it intersect currentIds }
    }

    @Synchronized
    private fun idSet(key: String): Set<String> = prefs.getStringSet(key, null)?.toSet().orEmpty()

    @Synchronized
    private fun updateIdSet(key: String, change: (Set<String>) -> Set<String>) {
        val before = idSet(key)
        val after = change(before)
        if (after != before) prefs.edit { putStringSet(key, after.toSet()) }
    }

    /** Carrier names from the saved list only (never fetches), for notifications. */
    fun cachedCarrierNames(): Map<String, String> =
        if (!carriersFile.exists()) emptyMap()
        else runCatching { parseCarriers(carriersFile.readText()).associate { it.code to it.name } }.getOrDefault(emptyMap())

    /** When the background check is planned for (0 = none), shown in Settings. */
    var nextCheckAt: Long
        get() = prefs.getLong(KEY_NEXT_CHECK, 0)
        set(value) = prefs.edit { putLong(KEY_NEXT_CHECK, value) }

    fun readsUsedThisHour(): Int = recent(KEY_READS, HOUR).size

    fun addsLeftToday(): Int = (ADD_LIMIT - recent(KEY_ADDS, DAY).size).coerceAtLeast(0)

    private fun minutesUntilReadAvailable(): Long {
        val oldest = recent(KEY_READS, HOUR).minOrNull() ?: return 0
        return ((oldest + HOUR - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1)
    }

    suspend fun cachedDeliveries(): List<Delivery>? = withContext(Dispatchers.IO) { readDeliveriesFile(deliveriesFile) }

    /**
     * @param force ignore [minAgeMs] (pull to refresh).
     * @param reserve reads to leave untouched for the user; when set, a full budget skips quietly.
     * @return null when skipped.
     */
    suspend fun refresh(force: Boolean, reserve: Int = 0, minAgeMs: Long = 5 * MINUTE): RefreshResult? =
        // Off the main thread: saving, parsing and writing all touch the disk.
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val key = apiKey ?: throw ApiException("Add your Parcel API key in Settings.")
                if (!force && System.currentTimeMillis() - lastUpdated < minAgeMs) return@withContext null
                if (readsUsedThisHour() >= READ_LIMIT - reserve) {
                    if (reserve > 0) return@withContext null
                    throw ApiException(
                        "Parcel allows 20 refreshes an hour. Try again in ${minutesUntilReadAvailable()} min.",
                        rateLimited = true,
                    )
                }
                record(KEY_READS)
                prefs.edit { putLong(KEY_LAST_ATTEMPT, System.currentTimeMillis()) }
                val previous = cachedDeliveries()
                val json = ParcelApi.fetchDeliveriesJson(key)
                val current = parseDeliveries(json)
                writeFileAtomically(deliveriesFile, json)
                prefs.edit { putLong(KEY_LAST_UPDATED, System.currentTimeMillis()) }
                RefreshResult(previous, current)
            }
        }

    /**
     * Saves a new key. A key for a different account starts from an empty list, so the old
     * account's deliveries never show (or get compared for notifications) under the new one.
     * Waits for any refresh in progress, so it can't write old data afterwards.
     * @return true when the key changed.
     */
    suspend fun replaceApiKey(newKey: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val changed = newKey.trim() != apiKey
            apiKey = newKey
            if (changed) clearDeliveries()
            changed
        }
    }

    private fun clearDeliveries() {
        deliveriesFile.delete()
        prefs.edit { remove(KEY_LAST_UPDATED); remove(KEY_LAST_ATTEMPT) }
    }

    suspend fun addDelivery(delivery: NewDelivery) {
        val key = apiKey ?: throw ApiException("Add your Parcel API key in Settings.")
        if (addsLeftToday() <= 0) {
            throw ApiException("Parcel allows 20 new deliveries a day. Add this one on your Mac, or try tomorrow.")
        }
        record(KEY_ADDS)
        ParcelApi.addDelivery(key, delivery)
    }

    /** Carrier list is public and changes daily at most, so cache it for a day. */
    suspend fun carriers(forceReload: Boolean = false): List<Carrier> = withContext(Dispatchers.IO) {
        val stale = !carriersFile.exists() ||
            System.currentTimeMillis() - carriersFile.lastModified() > DAY
        if (stale || forceReload) {
            runCatching {
                val json = ParcelApi.fetchCarriersJson()
                parseCarriers(json) // validate before saving
                writeFileAtomically(carriersFile, json)
            }
        }
        if (carriersFile.exists()) runCatching { parseCarriers(carriersFile.readText()) }.getOrDefault(emptyList())
        else emptyList()
    }

    suspend fun signOut() = withContext(Dispatchers.IO) {
        mutex.withLock {
            apiKey = null
            clearDeliveries()
        }
    }

    @Synchronized
    private fun recent(key: String, window: Long): List<Long> {
        val cutoff = System.currentTimeMillis() - window
        return prefs.getString(key, "").orEmpty().split(',')
            .mapNotNull { it.toLongOrNull() }
            .filter { it > cutoff }
    }

    @Synchronized
    private fun record(key: String) {
        val window = if (key == KEY_ADDS) DAY else HOUR
        val times = recent(key, window) + System.currentTimeMillis()
        prefs.edit(commit = true) { putString(key, times.joinToString(",")) }
    }

    companion object {
        const val READ_LIMIT = 20
        const val ADD_LIMIT = 20
        private const val MINUTE = 60_000L
        private const val HOUR = 60 * MINUTE
        private const val DAY = 24 * HOUR

        private const val KEY_API = "api_key"
        private const val KEY_NOTIFY = "notifications"
        private const val KEY_LAST_UPDATED = "last_updated"
        private const val KEY_LAST_ATTEMPT = "last_attempt"
        private const val KEY_READS = "read_times"
        private const val KEY_ADDS = "add_times"
        private const val KEY_INTERVAL = "refresh_interval"
        private const val KEY_DAILY_TIME = "refresh_daily_time"
        private const val KEY_SMART = "refresh_smart"
        private const val KEY_NEXT_CHECK = "next_check_at"
        private const val KEY_NOTIFY_LEVEL = "notify_level"
        private const val KEY_LIVE = "live_updates"
        private const val KEY_QUIET = "quiet_hours"
        private const val KEY_QUIET_START = "quiet_start"
        private const val KEY_QUIET_END = "quiet_end"
        private const val KEY_MUTED = "muted_deliveries"
        private const val KEY_LIVE_DISMISSED = "live_dismissed"

        @Volatile private var instance: DeliveryRepository? = null

        fun get(context: Context): DeliveryRepository =
            instance ?: synchronized(this) {
                instance ?: DeliveryRepository(context.applicationContext).also { instance = it }
            }
    }
}
```

### 3.5 Repository: `data/PlaceLookup.kt` (verbatim)

Android `Geocoder` (no key; on most devices backed by Google services, so location strings leave the device),
up to 4 lookups in parallel, results cached forever, misses retried after 3 days, failed calls not cached.

```kotlin
package com.ricmakepeace.courier.data

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.resume

/**
 * Turns carrier location names ("Bristol Delivery Office") into coordinates with Android's
 * built-in geocoder (free, no key). Each name is looked up once and kept in a file with up to
 * [MAX_RESULTS] matches, so [MapRoute] can pick the one that fits the route. Names that found
 * nothing are tried again after [MISS_RETRY_MS], in case the answer was down to a bad connection.
 */
class PlaceLookup private constructor(context: Context) {

    private sealed interface Entry
    private data class Found(val points: List<GeoPoint>) : Entry
    private data class Missed(val at: Long) : Entry

    private val appContext = context.applicationContext
    private val file = File(appContext.filesDir, "places.json")
    /** Guards [cache] and the file; never held while the geocoder is working. */
    private val mutex = Mutex()
    private var cache: MutableMap<String, Entry>? = null
    private val parallel = Semaphore(4)

    /** Possible coordinates for each name, best first; empty where nothing is known (yet). */
    suspend fun lookUp(names: List<String>): Map<String, List<GeoPoint>> {
        val now = System.currentTimeMillis()
        val todo = mutex.withLock {
            val known = loadedCache()
            names.filter { name ->
                when (val e = known[name]) {
                    null -> true
                    is Missed -> now - e.at > MISS_RETRY_MS
                    is Found -> false
                }
            }
        }

        if (todo.isNotEmpty() && Geocoder.isPresent()) {
            val geocoder = Geocoder(appContext)
            val results = coroutineScope {
                todo.map { name ->
                    async {
                        // A failed call (e.g. offline) isn't an answer: leave it for next time.
                        parallel.withPermit { runCatching { name to geocode(geocoder, name) }.getOrNull() }
                    }
                }.awaitAll().filterNotNull()
            }
            if (results.isNotEmpty()) mutex.withLock {
                val known = loadedCache()
                for ((name, points) in results) known[name] = if (points.isEmpty()) Missed(now) else Found(points)
                withContext(Dispatchers.IO) { writeFileAtomically(file, toJson(known).toString()) }
            }
        }

        return mutex.withLock {
            val known = loadedCache()
            names.associateWith { (known[it] as? Found)?.points.orEmpty() }
        }
    }

    private suspend fun loadedCache(): MutableMap<String, Entry> =
        cache ?: withContext(Dispatchers.IO) { load() }.also { cache = it }

    private suspend fun geocode(geocoder: Geocoder, name: String): List<GeoPoint> {
        val addresses: List<Address> = if (Build.VERSION.SDK_INT >= 33) {
            suspendCancellableCoroutine { cont ->
                geocoder.getFromLocationName(name, MAX_RESULTS, object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) {
                        if (cont.isActive) cont.resume(addresses)
                    }

                    override fun onError(errorMessage: String?) {
                        if (cont.isActive) cont.resumeWith(Result.failure(java.io.IOException(errorMessage)))
                    }
                })
            }
        } else {
            @Suppress("DEPRECATION")
            runInterruptible(Dispatchers.IO) { geocoder.getFromLocationName(name, MAX_RESULTS) }.orEmpty()
        }
        return addresses.filter { it.hasLatitude() && it.hasLongitude() }.map { GeoPoint(it.latitude, it.longitude) }.distinct()
    }

    /**
     * Format: name → {"p": [[lat, lon], …]} or {"miss": epochMs}. Older files stored a single
     * {"lat", "lon"}, or null for a miss; the miss is tried again straight away.
     */
    private fun load(): MutableMap<String, Entry> = runCatching {
        val o = JSONObject(file.readText())
        val out = HashMap<String, Entry>()
        for (key in o.keys()) {
            val v = o.optJSONObject(key)
            out[key] = when {
                v == null -> Missed(0)
                v.has("p") -> v.getJSONArray("p").let { arr ->
                    Found((0 until arr.length()).map { i -> arr.getJSONArray(i).let { GeoPoint(it.getDouble(0), it.getDouble(1)) } })
                }
                v.has("lat") -> Found(listOf(GeoPoint(v.getDouble("lat"), v.getDouble("lon"))))
                else -> Missed(v.optLong("miss"))
            }
        }
        out
    }.getOrElse { HashMap() }

    private fun toJson(map: Map<String, Entry>) = JSONObject().apply {
        for ((name, entry) in map) {
            put(name, when (entry) {
                is Found -> JSONObject().put("p", JSONArray(entry.points.map { JSONArray().put(it.lat).put(it.lon) }))
                is Missed -> JSONObject().put("miss", entry.at)
            })
        }
    }

    companion object {
        private const val MAX_RESULTS = 5
        private const val MISS_RETRY_MS = 3 * 24 * 60 * 60 * 1000L

        @Volatile private var instance: PlaceLookup? = null
        fun get(context: Context): PlaceLookup =
            instance ?: synchronized(this) { instance ?: PlaceLookup(context).also { instance = it } }
    }
}
```

---

## 4. State management & UI layer

### 4.1 Navigation / routing (`ui/CourierApp.kt`, verbatim)

No Navigation-Compose. Four destinations encoded as strings (`"list"`, `"add"`, `"settings"`,
`"detail:<id>"`) in a `rememberSaveable` variable, rendered through `AnimatedContent`. Deep links from
notifications arrive as an `Intent` extra → `MainViewModel.openDelivery()` → `openRequest` → consumed here.
There is no back stack: every non-list route goes back to the list.

```kotlin
package com.ricmakepeace.courier.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ricmakepeace.courier.MainViewModel
import com.ricmakepeace.courier.data.RefreshPlanner
import java.time.LocalDateTime

private const val LIST = "list"
private const val ADD = "add"
private const val SETTINGS = "settings"
private const val DETAIL = "detail:"

@Composable
fun CourierApp(vm: MainViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val openRequest by vm.openRequest.collectAsStateWithLifecycle()
    var route by rememberSaveable { mutableStateOf(LIST) }
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val carrierNames = remember(state.carriers) { state.carriers.associate { it.code to it.name } }

    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            // No point checking in the background for notifications Android won't show.
            vm.setNotifications(false)
            vm.showMessage("Delivery updates are off because notifications aren't allowed. Turn them on in Settings.")
        }
    }
    fun askForNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh(userInitiated = false) }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(state.hasKey) {
        if (state.hasKey && state.notificationsEnabled) askForNotificationsIfNeeded()
    }
    LaunchedEffect(openRequest) {
        openRequest?.let { route = DETAIL + it; vm.consumeOpenRequest() }
    }
    BackHandler(enabled = route != LIST) { route = LIST }

    // Surface sets the default text colour for the theme (white in dark mode).
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = route,
            transitionSpec = {
                when {
                    targetState == ADD -> slideInVertically { it } togetherWith fadeOut()
                    initialState == ADD -> fadeIn() togetherWith slideOutVertically { it }
                    targetState == LIST -> slideInHorizontally { -it / 3 } togetherWith slideOutHorizontally { it }
                    else -> slideInHorizontally { it } togetherWith slideOutHorizontally { -it / 3 }
                }
            },
            label = "navigation",
        ) { current ->
            when {
                current == ADD -> AddDeliveryScreen(
                    carriers = state.carriers,
                    carriersLoaded = state.carriersLoaded,
                    adding = state.adding,
                    addsLeft = vm.addsLeftToday,
                    onCancel = { route = LIST },
                    onRetryCarriers = { vm.loadCarriers(force = true) },
                    onSubmit = { vm.addDelivery(it) { route = LIST } },
                )
                current == SETTINGS -> SettingsScreen(
                    hasKey = state.hasKey,
                    notificationsEnabled = state.notificationsEnabled,
                    refreshSettings = state.refreshSettings,
                    notificationSettings = state.notificationSettings,
                    onNotificationSettingsChange = vm::setNotificationSettings,
                    nextCheckAt = state.nextCheckAt,
                    closeWatchCount = state.deliveries.count { RefreshPlanner.needsCloseWatch(it, LocalDateTime.now()) },
                    readsUsed = vm.readsUsedThisHour,
                    addsLeft = vm.addsLeftToday,
                    onBack = { route = LIST },
                    onSaveKey = { vm.saveApiKey(it); route = LIST },
                    onSignOut = { vm.signOut() },
                    onToggleNotifications = { on ->
                        vm.setNotifications(on)
                        if (on) askForNotificationsIfNeeded()
                    },
                    onRefreshSettingsChange = vm::setRefreshSettings,
                )
                current.startsWith(DETAIL) -> {
                    val id = current.removePrefix(DETAIL)
                    val delivery = state.visibleDeliveries.firstOrNull { it.id == id }
                    // Opened from a notification before the saved list has loaded: wait a moment.
                    if (delivery == null && !state.cacheLoaded) return@AnimatedContent
                    DeliveryDetailScreen(
                        delivery = delivery,
                        carrierName = delivery?.let { carrierNames[it.carrierCode] },
                        // Demo deliveries are never notified, so they get no mute switch either.
                        notificationsOn = if (state.notificationsEnabled && state.demoDeliveries.none { it.id == id }) {
                            id !in state.mutedDeliveries
                        } else null,
                        onNotificationsChange = { on -> vm.setMuted(id, muted = !on) },
                        onBack = { route = LIST },
                        onMessage = vm::showMessage,
                    )
                }
                else -> DeliveryListScreen(
                    state = state,
                    carrierNames = carrierNames,
                    onOpen = { route = DETAIL + it.id },
                    onAdd = { route = ADD },
                    onSettings = { route = SETTINGS },
                    onRefresh = { vm.refresh(userInitiated = true) },
                )
            }
        }
        SnackbarHost(
            snackbar,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding(),
        )
    }
    }
}
```

### 4.2 State holder #1: `MainViewModel` (the only ViewModel) — verbatim

- **State:** `StateFlow<UiState>` (single immutable data class) + `StateFlow<String?>` for deep-link requests.
- **One-shot events:** `Channel<String>(BUFFERED)` exposed as `receiveAsFlow()` → snackbar, collected in a
  `LaunchedEffect(Unit)` in `CourierApp`.
- **Concurrency:** refresh de-duplication via a retained `Job` plus a generation counter so only the newest
  request clears the spinner; key changes `cancelAndJoin()` the in-flight refresh.
- **Not handled:** no `SavedStateHandle`; state is rebuilt from disk after process death.

```kotlin
package com.ricmakepeace.courier

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ricmakepeace.courier.data.ApiException
import com.ricmakepeace.courier.data.Carrier
import com.ricmakepeace.courier.data.Delivery
import com.ricmakepeace.courier.data.DeliveryRepository
import com.ricmakepeace.courier.data.NewDelivery
import com.ricmakepeace.courier.data.NotificationSettings
import com.ricmakepeace.courier.data.RefreshResult
import com.ricmakepeace.courier.data.RefreshSettings
import com.ricmakepeace.courier.work.Notifier
import com.ricmakepeace.courier.work.RefreshWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UiState(
    val hasKey: Boolean = false,
    val deliveries: List<Delivery> = emptyList(),
    /** False until the saved copy has been read, so the empty state doesn't flash on launch. */
    val cacheLoaded: Boolean = false,
    val carriers: List<Carrier> = emptyList(),
    val carriersLoaded: Boolean = false,
    val refreshing: Boolean = false,
    val adding: Boolean = false,
    val lastUpdated: Long = 0,
    val notificationsEnabled: Boolean = true,
    val refreshSettings: RefreshSettings = RefreshSettings(),
    val notificationSettings: NotificationSettings = NotificationSettings(),
    val mutedDeliveries: Set<String> = emptySet(),
    /** When the next background check is planned (0 = none). */
    val nextCheckAt: Long = 0,
    /** Debug builds only: made-up deliveries from files/demo.json, shown but never saved or notified. */
    val demoDeliveries: List<Delivery> = emptyList(),
) {
    /** What the screens show: any demo deliveries, then Parcel's. Worked out once per state. */
    val visibleDeliveries: List<Delivery> = if (demoDeliveries.isEmpty()) deliveries else demoDeliveries + deliveries
}

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = DeliveryRepository.get(app)

    private val _state = MutableStateFlow(
        UiState(
            hasKey = repo.apiKey != null,
            lastUpdated = repo.lastUpdated,
            notificationsEnabled = repo.notificationsEnabled,
            refreshSettings = repo.refreshSettings,
            notificationSettings = repo.notificationSettings,
            mutedDeliveries = repo.mutedDeliveries,
        ),
    )
    val state = _state.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private val _openRequest = MutableStateFlow<String?>(null)
    val openRequest = _openRequest.asStateFlow()

    init {
        viewModelScope.launch {
            val cached = repo.cachedDeliveries()
            _state.update {
                // A refresh may already have landed; never replace fresh data with the saved copy.
                if (it.cacheLoaded) it else it.copy(deliveries = cached.orEmpty(), cacheLoaded = true)
            }
        }
        loadDemoDeliveries()
        loadCarriers(force = false)
        syncBackgroundWork()
    }

    val readsUsedThisHour: Int get() = repo.readsUsedThisHour()
    val addsLeftToday: Int get() = repo.addsLeftToday()

    private var refreshJob: Job? = null
    private var refreshGeneration = 0

    /** [userInitiated] = pull to refresh: shows the spinner, skips the 5-minute minimum and reports errors. */
    fun refresh(userInitiated: Boolean) {
        // A delivery may have been muted from a notification while the app was closed.
        _state.update { it.copy(mutedDeliveries = repo.mutedDeliveries) }
        if (!_state.value.hasKey) return
        val running = refreshJob?.takeIf { it.isActive }
        if (running != null && !userInitiated) return
        if (userInitiated) _state.update { it.copy(refreshing = true) }
        val generation = ++refreshGeneration
        val updatedBefore = repo.lastUpdated
        refreshJob = viewModelScope.launch {
            try {
                // A pull during an automatic refresh waits for it rather than spending a second read.
                running?.join()
                if (running == null || repo.lastUpdated == updatedBefore) {
                    repo.refresh(force = userInitiated)?.let(::showResult)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (userInitiated || !e.rateLimited) _messages.send(e.message ?: "Couldn't refresh.")
            } catch (e: Exception) {
                if (userInitiated) _messages.send("Couldn't refresh. Try again in a moment.")
            } finally {
                // Only the latest request turns the spinner off.
                if (generation == refreshGeneration) _state.update { it.copy(refreshing = false) }
            }
        }
    }

    private fun showResult(result: RefreshResult) {
        _state.update { it.copy(deliveries = result.current, cacheLoaded = true, lastUpdated = repo.lastUpdated) }
        syncBackgroundWork() // fresh data can change the smart-mode plan
        syncLiveUpdates() // e.g. remove the live card once you've seen it's delivered
    }

    private fun syncLiveUpdates() {
        val ctx = getApplication<Application>()
        viewModelScope.launch { Notifier.syncLiveUpdates(ctx, _state.value.deliveries) }
    }

    fun setNotificationSettings(settings: NotificationSettings) {
        repo.notificationSettings = settings
        _state.update { it.copy(notificationSettings = settings) }
        syncBackgroundWork() // quiet hours move the next check
        syncLiveUpdates()
    }

    fun setMuted(id: String, muted: Boolean) {
        repo.setMuted(id, muted)
        _state.update { it.copy(mutedDeliveries = repo.mutedDeliveries) }
        if (muted) Notifier.cancelFor(getApplication(), id)
        syncLiveUpdates()
    }

    fun loadCarriers(force: Boolean) {
        viewModelScope.launch {
            val carriers = repo.carriers(forceReload = force)
            _state.update { it.copy(carriers = carriers, carriersLoaded = true) }
        }
    }

    fun saveApiKey(key: String) {
        viewModelScope.launch {
            refreshJob?.cancelAndJoin() // a refresh with the old key must not land afterwards
            val changed = repo.replaceApiKey(key)
            _state.update {
                if (changed) it.copy(hasKey = repo.apiKey != null, deliveries = emptyList(), cacheLoaded = true, lastUpdated = 0)
                else it.copy(hasKey = repo.apiKey != null)
            }
            syncBackgroundWork()
            refresh(userInitiated = true)
        }
    }

    fun signOut() {
        viewModelScope.launch {
            refreshJob?.cancelAndJoin()
            repo.signOut()
            Notifier.cancelAll(getApplication())
            _state.update { it.copy(hasKey = false, deliveries = emptyList(), lastUpdated = 0) }
            syncBackgroundWork()
        }
    }

    fun setNotifications(enabled: Boolean) {
        repo.notificationsEnabled = enabled
        _state.update { it.copy(notificationsEnabled = enabled) }
        syncBackgroundWork()
        syncLiveUpdates()
    }

    fun setRefreshSettings(settings: RefreshSettings) {
        repo.refreshSettings = settings
        _state.update { it.copy(refreshSettings = settings) }
        syncBackgroundWork()
    }

    fun addDelivery(delivery: NewDelivery, onSuccess: () -> Unit) {
        if (_state.value.adding) return
        viewModelScope.launch {
            _state.update { it.copy(adding = true) }
            try {
                repo.addDelivery(delivery)
                onSuccess()
                _messages.send("Added. Tracking details appear once Parcel checks the carrier.")
                // Pick up the new entry if the hourly budget allows; stay quiet if not.
                try {
                    repo.refresh(force = true)?.let(::showResult)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The delivery is added; the list catches up at the next refresh.
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                _messages.send(e.message ?: "Couldn't add the delivery.")
            } catch (e: Exception) {
                _messages.send("Couldn't add the delivery. Try again in a moment.")
            } finally {
                _state.update { it.copy(adding = false) }
            }
        }
    }

    fun showMessage(text: String) {
        viewModelScope.launch { _messages.send(text) }
    }

    fun openDelivery(id: String) {
        _openRequest.value = id
    }

    fun consumeOpenRequest() {
        _openRequest.value = null
    }

    /** Debug builds only (see src/debug DemoDeliveries): made-up deliveries for trying the screens. */
    private fun loadDemoDeliveries() {
        viewModelScope.launch {
            val demo = DemoDeliveries.load(getApplication())
            if (demo.isNotEmpty()) _state.update { it.copy(demoDeliveries = demo) }
        }
    }

    private fun syncBackgroundWork() {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            if (repo.apiKey != null && repo.notificationsEnabled) RefreshWorker.schedule(ctx)
            else RefreshWorker.cancel(ctx)
            _state.update { it.copy(nextCheckAt = repo.nextCheckAt) }
        }
    }
}
```

### 4.3 Screen for state holder #1: `ui/DeliveryListScreen.kt` (verbatim)

The only screen that receives the whole `UiState`; the others receive individual fields and callbacks from
`CourierApp`.

```kotlin
package com.ricmakepeace.courier.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ricmakepeace.courier.UiState
import com.ricmakepeace.courier.data.Delivery
import com.ricmakepeace.courier.data.DeliveryStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeliveryListScreen(
    state: UiState,
    carrierNames: Map<String, String>,
    onOpen: (Delivery) -> Unit,
    onAdd: () -> Unit,
    onSettings: () -> Unit,
    onRefresh: () -> Unit,
) {
    val (active, delivered) = remember(state.visibleDeliveries) {
        val (done, open) = state.visibleDeliveries.partition { it.status == DeliveryStatus.DELIVERED }
        // Soonest first; deliveries without a date keep Parcel's order at the end.
        open.sortedBy { Dates.daysUntil(it) ?: Long.MAX_VALUE } to done
    }

    PullToRefreshBox(
        isRefreshing = state.refreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 48.dp),
        ) {
            item(key = "header") {
                LargeHeader(
                    subtitle = if (state.hasKey) Dates.updatedAgo(state.lastUpdated) else null,
                    showAdd = state.hasKey,
                    onAdd = onAdd,
                    onSettings = onSettings,
                )
            }
            when {
                !state.hasKey -> item(key = "connect") { ConnectCard(onSettings) }
                !state.cacheLoaded -> Unit
                state.visibleDeliveries.isEmpty() -> item(key = "empty") { EmptyState(state.lastUpdated == 0L) }
                else -> {
                    deliverySection("Active", active, carrierNames, onOpen)
                    deliverySection("Delivered", delivered, carrierNames, onOpen)
                }
            }
        }
    }
}

@Composable
private fun LargeHeader(subtitle: String?, showAdd: Boolean, onAdd: () -> Unit, onSettings: () -> Unit) {
    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 4.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            IconButton(onClick = onSettings) {
                Icon(Icons.Rounded.Settings, "Settings", tint = MaterialTheme.colorScheme.primary)
            }
            if (showAdd) {
                IconButton(onClick = onAdd) {
                    Icon(Icons.Rounded.Add, "Add delivery", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                }
            }
        }
        Text(
            "Deliveries",
            style = MaterialTheme.typography.displaySmall,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
            )
        }
    }
}

private fun LazyListScope.deliverySection(
    title: String,
    items: List<Delivery>,
    carrierNames: Map<String, String>,
    onOpen: (Delivery) -> Unit,
) {
    if (items.isEmpty()) return
    item(key = "section-$title") { SectionHeader(title) }
    itemsIndexed(items, key = { i, d -> "$title-$i-${d.id}" }) { i, d ->
        GroupedItem(index = i, count = items.size, dividerInset = 68.dp) {
            DeliveryRow(d, carrierNames[d.carrierCode], onClick = { onOpen(d) })
        }
    }
}

@Composable
private fun DeliveryRow(d: Delivery, carrierName: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusIcon(d.status)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                d.description,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                d.latestEvent?.text?.takeIf { it.isNotBlank() } ?: d.status.label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(carrierName, d.latestEvent?.date?.takeIf { it.isNotBlank() }?.let(Dates::eventDate))
            if (meta.isNotEmpty()) {
                Text(
                    meta.joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        DaysBadge(d)
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
        )
    }
}

/** The big "days to go" number on the right of each active delivery. */
@Composable
private fun DaysBadge(d: Delivery) {
    val days = Dates.daysUntil(d) ?: return
    if (days < 0) return
    Column(
        Modifier.padding(start = 8.dp).width(52.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (days == 0L) {
            Text("Today", color = d.status.color, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        } else {
            Text("$days", color = d.status.color, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 28.sp)
            Text(
                if (days == 1L) "day" else "days",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun ConnectCard(onSettings: () -> Unit) {
    Column(Modifier.padding(top = 24.dp)) {
        InsetCard(Modifier.padding(20.dp)) {
            Text("Connect your Parcel account", style = MaterialTheme.typography.titleMedium)
            Text(
                "This app shows the same deliveries as Parcel on your Mac and iPhone. " +
                    "It needs your Parcel API key (Premium):\n\n" +
                    "1. Open web.parcelapp.net and sign in\n" +
                    "2. Click \"API\", then \"Create a Key\"\n" +
                    "3. Copy the key and paste it in Settings",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
            )
            Button(onClick = onSettings, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Text("Add API key")
            }
        }
    }
}

@Composable
private fun EmptyState(neverLoaded: Boolean) {
    Column(
        Modifier.fillMaxWidth().padding(top = 96.dp, start = 40.dp, end = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Rounded.Inventory2, contentDescription = null,
            tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(56.dp),
        )
        Text(
            if (neverLoaded) "Pull down to load your deliveries" else "No deliveries",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 12.dp),
        )
        Text(
            "Deliveries you add here, on your Mac or iPhone appear in this list.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
```

### 4.4 State holder #2: `RouteMapController` + its screen, `ui/DeliveryMap.kt` (verbatim)

The second most complex state holder is not a ViewModel: `RouteMapController` is a `@Stable` plain class
`remember`ed in composition. It holds the selected stop as `mutableIntStateOf`, holds a reference to the
imperative `MapLibreMap` between `attach()` / `detach()`, and drives camera animations. The MapLibre `MapView`
is wrapped in `AndroidView` with a hand-written lifecycle bridge (`MapLifecycle`). Stops are produced by
`rememberRouteStops()` (`produceState` → `PlaceLookup` → `MapRoute`). The file contains the preview card, the
full-screen dialog, the stop card and the style/layer setup.

Known issues in this file (also in §7): the preview `MapView` keeps rendering underneath the full-screen
dialog; routes that cross the antimeridian are drawn the long way round; the style URLs are hard-coded to one
free tile provider with no fallback.

```kotlin
package com.ricmakepeace.courier.ui

import android.graphics.RectF
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ricmakepeace.courier.data.Delivery
import com.ricmakepeace.courier.data.DeliveryEvent
import com.ricmakepeace.courier.data.GeoPoint
import com.ricmakepeace.courier.data.MapRoute
import com.ricmakepeace.courier.data.PlaceLookup
import com.ricmakepeace.courier.data.RouteStop
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.accumulated
import org.maplibre.android.style.expressions.Expression.all
import org.maplibre.android.style.expressions.Expression.color
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.gt
import org.maplibre.android.style.expressions.Expression.has
import org.maplibre.android.style.expressions.Expression.literal
import org.maplibre.android.style.expressions.Expression.max
import org.maplibre.android.style.expressions.Expression.not
import org.maplibre.android.style.expressions.Expression.switchCase
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleOpacity
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineDasharray
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.textAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.textColor
import org.maplibre.android.style.layers.PropertyFactory.textField
import org.maplibre.android.style.layers.PropertyFactory.textFont
import org.maplibre.android.style.layers.PropertyFactory.textIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.textSize
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

// Free OpenStreetMap-based tiles from OpenFreeMap: no account or key.
private const val STYLE_LIGHT = "https://tiles.openfreemap.org/styles/liberty"
private const val STYLE_DARK = "https://tiles.openfreemap.org/styles/dark"

private const val SRC_LINE = "courier-route-line"
private const val SRC_STOPS = "courier-route-stops"
private const val SRC_SELECTED = "courier-route-selected"
private const val LAYER_STOPS = "courier-stops"
private const val LAYER_LATEST = "courier-latest"
private const val LAYER_CLUSTERS = "courier-clusters"
private const val PROP_INDEX = "i"
private const val PROP_LATEST = "latest"

/** Pins closer than this (in dp-ish map pixels) share one bubble. */
private const val CLUSTER_RADIUS = 24
private const val MAX_FIT_ZOOM = 12.0
/** Zoom for a single stop, and the least zoom when stepping to one. */
private const val STOP_ZOOM = 10.0
private const val WORLD_ZOOM = 2.0
private const val CLUSTER_MAX_ZOOM = 14

/**
 * The map's stops for these events (empty until the places are looked up, or if none are known).
 * Call it at screen level, not inside a lazy list item, so scrolling the card away and back
 * doesn't look everything up again and make the card collapse and reappear.
 */
@Composable
fun rememberRouteStops(events: List<DeliveryEvent>): List<RouteStop> {
    val context = LocalContext.current
    val stops by produceState(emptyList<RouteStop>(), events) {
        val names = MapRoute.locationsToLookUp(events)
        if (names.isEmpty()) return@produceState
        value = MapRoute.stops(events, PlaceLookup.get(context).lookUp(names))
    }
    return stops
}

/**
 * Where the parcel has been, from the carrier's scan locations. Shows nothing until at least
 * one location has coordinates, so deliveries without locations (often Amazon) get no card.
 */
@Composable
fun DeliveryMapCard(delivery: Delivery, stops: List<RouteStop>) {
    if (stops.isEmpty()) return

    var fullScreen by remember { mutableStateOf(false) }
    val accent = delivery.status.color

    Box(Modifier.padding(top = 16.dp)) {
        GroupedItem(index = 0, count = 1) {
            Box(Modifier.fillMaxWidth().height(200.dp)) {
                RouteMap(stops, accent, modifier = Modifier.fillMaxSize())
                // The small map is a preview: any tap opens the full-screen one.
                Box(
                    Modifier
                        .fillMaxSize()
                        .clickable(onClickLabel = "Open map full screen") { fullScreen = true },
                )
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.OpenInFull, contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
    SectionFooter("Approximate, based on the carrier's scan locations.")

    if (fullScreen) {
        FullScreenMap(delivery, stops, accent, onClose = { fullScreen = false })
    }
}

@Composable
private fun FullScreenMap(delivery: Delivery, stops: List<RouteStop>, accent: Color, onClose: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val controller = remember(stops) { RouteMapController(stops) }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            RouteMap(stops, accent, controller = controller, modifier = Modifier.fillMaxSize())
            MapButton(
                Icons.Rounded.Close, "Close map", onClose,
                Modifier.align(Alignment.TopStart).statusBarsPadding().padding(12.dp),
            )
            if (stops.size > 1) {
                MapButton(
                    Icons.Rounded.ZoomOutMap, "Show the whole route", controller::showWholeRoute,
                    Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp),
                )
            }
            StopCard(
                controller, stops, accent, delivery.status.label,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp),
            )
        }
    }
}

/** The selected stop, with ‹ › to step through the route when there's more than one. */
@Composable
private fun StopCard(
    controller: RouteMapController,
    stops: List<RouteStop>,
    accent: Color,
    statusLabel: String,
    modifier: Modifier = Modifier,
) {
    val selected = controller.selected
    val stop = stops[selected]
    val multiStop = stops.size > 1
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (multiStop) StepButton(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous stop", selected > 0) {
            controller.select(selected - 1, move = true)
        }
        Column(Modifier.weight(1f).padding(horizontal = if (multiStop) 4.dp else 12.dp, vertical = 4.dp)) {
            Text(
                stop.location,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (selected == stops.lastIndex) accent else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                listOfNotNull(
                    stop.event.text.takeIf { it.isNotBlank() },
                    stop.event.date.takeIf { it.isNotBlank() }?.let(Dates::eventDate),
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (multiStop) {
                Text(
                    "Stop ${selected + 1} of ${stops.size} · $statusLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        if (multiStop) StepButton(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next stop", selected < stops.lastIndex) {
            controller.select(selected + 1, move = true)
        }
    }
}

@Composable
private fun StepButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) { Icon(icon, label) }
}

@Composable
private fun MapButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(
        onClick = onClick,
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)),
    ) {
        Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.primary)
    }
}

/**
 * The full-screen map's selected stop, and the camera moves its buttons ask for. The map
 * attaches itself once its style has loaded.
 */
@Stable
private class RouteMapController(private val stops: List<RouteStop>) {
    var selected by mutableIntStateOf(stops.lastIndex)
        private set
    private var map: MapLibreMap? = null
    private var fitPadding = IntArray(4)

    /** The map was closed (e.g. rebuilt for a new status colour): stop using it until the next attach. */
    fun detach() {
        map = null
    }

    fun attach(map: MapLibreMap, fitPadding: IntArray) {
        this.map = map
        this.fitPadding = fitPadding
        highlight()
    }

    fun select(index: Int, move: Boolean) {
        selected = index.coerceIn(stops.indices)
        highlight()
        val map = map ?: return
        if (move) {
            // Close enough that neighbouring stops come apart, without zooming out if already closer.
            val zoom = maxOf(map.cameraPosition.zoom, STOP_ZOOM)
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(stops[selected].point.toLatLng(), zoom), 900)
        }
    }

    fun showWholeRoute() {
        map?.let { it.animateCamera(CameraUpdateFactory.newCameraPosition(routeCamera(it, stops, fitPadding)), 900) }
    }

    private fun highlight() {
        map?.style?.getSourceAs<GeoJsonSource>(SRC_SELECTED)?.setGeoJson(stops[selected].point.toPoint())
    }
}

/**
 * A MapLibre map with the route drawn on it, zoomed to fit. Stops too close to tell apart at the
 * current zoom are drawn as one bubble with a count. Rebuilt if the route changes (e.g. a new scan).
 */
@Composable
private fun RouteMap(
    stops: List<RouteStop>,
    accent: Color,
    modifier: Modifier = Modifier,
    /** Given for the full-screen map: gestures, tapping and stepping through stops. Null for the preview. */
    controller: RouteMapController? = null,
) = key(stops, accent) {
    val interactive = controller != null
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val density = LocalDensity.current
    val colors = MaterialTheme.colorScheme
    val palette = RoutePalette(
        accent = accent.toArgb(),
        stopFill = colors.surface.toArgb(),
        stopStroke = colors.onSurfaceVariant.toArgb(),
        text = colors.onSurface.toArgb(),
        selected = colors.primary.toArgb(),
    )
    val fitPadding = with(density) {
        val side = (if (interactive) 72.dp else 36.dp).roundToPx()
        // Leave room for the stop card at the bottom of the full-screen map.
        val bottom = side + (if (interactive) 140.dp else 0.dp).roundToPx()
        intArrayOf(side, side, side, bottom)
    }
    val tapRadius = with(density) { 20.dp.toPx() }

    val mapView = remember {
        MapLibre.getInstance(context)
        // Texture mode so the map clips to the rounded card and slides with screen transitions.
        MapView(context, MapLibreMapOptions.createFromAttributes(context).textureMode(true)).apply { onCreate(null) }
    }
    MapLifecycle(mapView)
    if (controller != null) DisposableEffect(mapView) { onDispose { controller.detach() } }

    AndroidView(
        factory = {
            mapView.getMapAsync { map ->
                map.uiSettings.apply {
                    setAllGesturesEnabled(interactive)
                    isRotateGesturesEnabled = false
                    isTiltGesturesEnabled = false
                    isCompassEnabled = false
                    isLogoEnabled = false
                    // OpenStreetMap's licence needs the attribution; keep the (i) button.
                    isAttributionEnabled = true
                }
                map.setStyle(Style.Builder().fromUri(if (dark) STYLE_DARK else STYLE_LIGHT)) { style ->
                    addRoute(style, stops, palette)
                    map.moveCamera(CameraUpdateFactory.newCameraPosition(routeCamera(map, stops, fitPadding)))
                    controller?.attach(map, fitPadding)
                }
                if (controller != null) {
                    map.addOnMapClickListener { latLng ->
                        val p = map.projection.toScreenLocation(latLng)
                        val box = RectF(p.x - tapRadius, p.y - tapRadius, p.x + tapRadius, p.y + tapRadius)
                        val cluster = map.queryRenderedFeatures(box, LAYER_CLUSTERS).firstOrNull()
                        val source = map.style?.getSourceAs<GeoJsonSource>(SRC_STOPS)
                        if (cluster != null && source != null) {
                            val expansion = source.getClusterExpansionZoom(cluster)
                            if (expansion > CLUSTER_MAX_ZOOM) {
                                // Stops at the same spot (a return to a hub, or two vague "London"s)
                                // never come apart: each tap selects the next of them instead.
                                val inBubble = source.getClusterLeaves(cluster, 100, 0).features().orEmpty()
                                    .mapNotNull { it.getNumberProperty(PROP_INDEX)?.toInt() }
                                    .sortedDescending()
                                if (inBubble.isNotEmpty()) {
                                    val next = inBubble.indexOf(controller.selected) + 1
                                    controller.select(inBubble[next % inBubble.size], move = false)
                                }
                            } else {
                                // Zoom in until the bubble's stops come apart.
                                val centre = (cluster.geometry() as? Point)?.toLatLng()
                                if (centre != null) {
                                    map.animateCamera(CameraUpdateFactory.newLatLngZoom(centre, expansion + 0.5), 700)
                                }
                            }
                            return@addOnMapClickListener true
                        }
                        val hit = map.queryRenderedFeatures(box, LAYER_LATEST, LAYER_STOPS)
                            .firstOrNull()?.getNumberProperty(PROP_INDEX)?.toInt()
                        if (hit != null) controller.select(hit, move = false)
                        hit != null
                    }
                }
            }
            mapView
        },
        modifier = modifier,
    )
}

private class RoutePalette(val accent: Int, val stopFill: Int, val stopStroke: Int, val text: Int, val selected: Int)

private fun addRoute(style: Style, stops: List<RouteStop>, c: RoutePalette) {
    val points = stops.map { it.point.toPoint() }
    val features = points.mapIndexed { i, point ->
        Feature.fromGeometry(point).apply {
            addNumberProperty(PROP_INDEX, i)
            addNumberProperty(PROP_LATEST, if (i == stops.lastIndex) 1 else 0)
        }
    }

    style.addSource(GeoJsonSource(SRC_LINE, FeatureCollection.fromFeatures(
        if (points.size > 1) listOf(Feature.fromGeometry(LineString.fromLngLats(points))) else emptyList(),
    )))
    style.addSource(GeoJsonSource(
        SRC_STOPS, FeatureCollection.fromFeatures(features),
        GeoJsonOptions()
            .withCluster(true)
            .withClusterRadius(CLUSTER_RADIUS)
            .withClusterMaxZoom(CLUSTER_MAX_ZOOM)
            // A bubble holding the latest stop is drawn in the status colour.
            .withClusterProperty(PROP_LATEST, max(accumulated(), get(PROP_LATEST)), get(PROP_LATEST)),
    ))

    val isCluster = has("point_count")
    val holdsLatest = gt(get(PROP_LATEST), literal(0))
    val white = android.graphics.Color.WHITE
    fun latestOr(latest: Int, other: Int) = switchCase(holdsLatest, color(latest), color(other))

    style.addLayer(LineLayer("courier-line", SRC_LINE).withProperties(
        lineColor(c.accent), lineWidth(3f), lineOpacity(0.8f), lineDasharray(arrayOf(2f, 1.5f)),
        lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
    ))
    style.addLayer(CircleLayer(LAYER_STOPS, SRC_STOPS).withFilter(all(not(isCluster), not(holdsLatest))).withProperties(
        circleRadius(5f), circleColor(c.stopFill), circleStrokeColor(c.stopStroke), circleStrokeWidth(2f),
    ))
    style.addLayer(CircleLayer("courier-latest-halo", SRC_STOPS).withFilter(holdsLatest).withProperties(
        circleRadius(switchCase(isCluster, literal(18f), literal(14f))), circleColor(c.accent), circleOpacity(0.25f),
    ))
    style.addLayer(CircleLayer(LAYER_LATEST, SRC_STOPS).withFilter(all(not(isCluster), holdsLatest)).withProperties(
        circleRadius(7.5f), circleColor(c.accent), circleStrokeColor(white), circleStrokeWidth(2.5f),
    ))
    style.addLayer(CircleLayer(LAYER_CLUSTERS, SRC_STOPS).withFilter(isCluster).withProperties(
        circleRadius(11f),
        circleColor(latestOr(c.accent, c.stopFill)),
        circleStrokeColor(latestOr(white, c.stopStroke)),
        circleStrokeWidth(2f),
    ))
    style.addLayer(SymbolLayer("courier-cluster-count", SRC_STOPS).withFilter(isCluster).withProperties(
        textField(get("point_count_abbreviated")),
        textFont(arrayOf("Noto Sans Bold")),
        textSize(12f),
        textColor(latestOr(white, c.text)),
        textAllowOverlap(true),
        textIgnorePlacement(true),
    ))
    // A ring around the stop shown in the full-screen card; empty until the controller picks one.
    style.addSource(GeoJsonSource(SRC_SELECTED, FeatureCollection.fromFeatures(emptyList())))
    style.addLayer(CircleLayer("courier-selected", SRC_SELECTED).withProperties(
        circleRadius(15f), circleOpacity(0f), circleStrokeColor(c.selected), circleStrokeWidth(2.5f),
    ))
}

/** The camera that fits the whole route, without zooming in to street level for nearby scans. */
private fun routeCamera(map: MapLibreMap, stops: List<RouteStop>, padding: IntArray): CameraPosition {
    val latLngs = stops.map { it.point.toLatLng() }
    if (latLngs.size == 1) return CameraPosition.Builder().target(latLngs[0]).zoom(STOP_ZOOM).build()
    val bounds = LatLngBounds.Builder().includes(latLngs).build()
    val fitted = map.getCameraForLatLngBounds(bounds, padding)
        ?: return CameraPosition.Builder().target(bounds.center).zoom(WORLD_ZOOM).build()
    return if (fitted.zoom > MAX_FIT_ZOOM) CameraPosition.Builder(fitted).zoom(MAX_FIT_ZOOM).build() else fitted
}

private fun GeoPoint.toLatLng() = LatLng(lat, lon)
private fun GeoPoint.toPoint(): Point = Point.fromLngLat(lon, lat)
private fun Point.toLatLng() = LatLng(latitude(), longitude())

/** Passes the screen's lifecycle on to the MapView, and tears it down when it leaves the screen. */
@Composable
private fun MapLifecycle(mapView: MapView) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
            mapView.onDestroy()
        }
    }
}
```

### 4.5 Remaining screens and state holders

| File | Responsibility (2 sentences) | State exposure | Side effects |
|---|---|---|---|
| `ui/DeliveryDetailScreen.kt` | Shows one delivery: header, map card, tracking-number copy, mute switch and the event timeline. It receives a nullable `Delivery` and callbacks from `CourierApp` and renders "not found" when the id is gone. | Parameters only; stops via `rememberRouteStops` (`produceState`). | Clipboard write in a click handler; messages up via `onMessage` callback. |
| `ui/AddDeliveryScreen.kt` | Form to add a tracking number with carrier auto-detection (`CarrierDetector`) and a searchable carrier picker dialog. Form validation (`canSubmit`) and the carrier guess are computed in composition. | All form fields are local `rememberSaveable` `MutableState`; the picker's open flag is plain `remember` (lost on rotation). | None of its own; submit goes up through `onSubmit`, which the VM completes with an `onSuccess` lambda that changes the route. |
| `ui/SettingsScreen.kt` (437 lines) | API key entry, notification level, live updates, quiet hours with time pickers, check interval / smart mode, quota display and About. Largest composable file; sub-sections are private composables in the same file. | Parameters from `UiState` plus local `rememberSaveable` for key input and dialogs. | Opens system settings / URLs via `startActivity` / `LocalUriHandler` in click handlers. |
| `ui/Components.kt` | Shared building blocks: `NavBar` (custom `Layout` measuring back/title/action), grouped list rows, cards, section headers, `StatusIcon`. | Stateless. | None. |
| `ui/Theme.kt`, `ui/Dates.kt` | Colour scheme (24 hard-coded colours) and status colours; human-readable date strings. `Dates` is also used by `Notifier`. | Stateless. | None. |
| `work/Notifier.kt` | Posts alerts, live updates and the summary notification; owns channel setup. Called from the worker, the VM and the debug receiver. | `object`; reads repository state each call. | `NotificationManager` calls; runs on `Dispatchers.Default`. |
| `work/RefreshWorker.kt` | Background check; each run schedules the next (self-chaining one-off work). | n/a | WorkManager enqueue; writes `nextCheckAt`. |

---

## 5. Security, concurrency & lifecycle audit

### 5.a API keys, secrets and tokens

- **Only one secret exists: the user's Parcel API key.** None is compiled into the app; the repo contains no key
  (verified by search for key/secret/password patterns; test and demo data use sample tracking numbers).
- **Storage:** `SharedPreferences("courier", MODE_PRIVATE)`, key `"api_key"`, **plaintext** — not
  `EncryptedSharedPreferences`, not Android Keystore-wrapped. Accessor: `DeliveryRepository.apiKey`
  (`data/DeliveryRepository.kt:39–43`).
- **Backup/transfer:** `android:allowBackup="false"` disables cloud backup, but there is no
  `android:dataExtractionRules`. On Android 12+ `allowBackup="false"` does **not** stop device-to-device
  transfer, so the plaintext key may be copied to a new phone during setup. Lint flags this
  (`DataExtractionRules`).
- **Read sites:** `DeliveryRepository.kt:140` (refresh), `:168–169` (replace), `:181` (add), `:206` (sign out);
  `MainViewModel.kt:55, 157, 158, 239` and `RefreshWorker.kt:31` only null-check it.
- **Transmission:** HTTPS only (`https://api.parcel.app/external`), header `api-key`. Cleartext traffic is
  blocked by default at this target SDK; there is no network security config and no pinning.
- **UI:** entered in `SettingsScreen` with `PasswordVisualTransformation` and autocorrect off. The typed value is
  held in `rememberSaveable`, so it can be in the saved-instance `Bundle` until the screen is left. The key is
  never logged (there is no `Log.*` call anywhere in the codebase).
- **Other exposure:** `DebugNotifyReceiver` is `exported="true"` with no permission (debug builds only): any app
  on the device can trigger it to post notifications from local fixture files. It is absent from release builds.
- **Third parties:** event location strings are sent to the platform `Geocoder` (typically Google); map tiles are
  fetched from `tiles.openfreemap.org`.

### 5.b `GlobalScope`, hard-coded dispatchers, `runBlocking`, unstructured concurrency

- `GlobalScope`: **none.** `runBlocking`: **none.**
- **Unstructured scope (1):** `src/debug/.../DebugNotifyReceiver.kt:22` —
  `CoroutineScope(Dispatchers.Default).launch { … }` inside `goAsync()`, finished in `finally`. Debug only.
- **Hard-coded dispatchers (no injected dispatchers anywhere):**

  | Location | Dispatcher |
  |---|---|
  | `data/ParcelApi.kt:18, 24, 36` | `Dispatchers.IO` |
  | `data/DeliveryRepository.kt:129, 138, 166, 190, 204` | `Dispatchers.IO` |
  | `data/PlaceLookup.kt:69, 80` | `Dispatchers.IO` |
  | `data/PlaceLookup.kt:97` | `runInterruptible(Dispatchers.IO)` (API < 33 geocoder path) |
  | `work/Notifier.kt:87, 107` | `Dispatchers.Default` |
  | `src/debug/.../DemoDeliveries.kt:15` | `Dispatchers.IO` |
  | `src/debug/.../DebugNotifyReceiver.kt:22` | `Dispatchers.Default` |

- **Other concurrency notes:**
  - `DeliveryRepository` mixes a coroutine `Mutex` (refresh/key/sign-out) with JVM `@Synchronized` (preference
    id-sets and ledgers). They protect different things, but the reasoning is subtle.
  - `addDelivery` quota check + record is not atomic (see §3.4), and `record()` does a synchronous
    `commit()` on the main thread on that path.
  - `PlaceLookup` releases its mutex while geocoding, so two concurrent callers can geocode the same name twice
    (harmless duplicate work).
  - `syncLiveUpdates` / `syncBackgroundWork` in the VM launch fire-and-forget jobs in `viewModelScope` with no
    error handling. A `SecurityException` from `notify()` (see §6 lint) would crash the app on that path; on the
    worker path it is caught.

### 5.c Non-null assertions (`!!`) and `@Suppress`

`!!` in production code (1):
- `data/NotificationRules.kt:131` — `clock(d.expectedStart!!.dateTime, is24Hour)`. Safe in practice:
  `timeWindowToday()` returned non-null on the line above, which requires `expectedStart` to be non-null. But
  `expectedStart` is a computed getter that re-parses each call, so the safety relies on that parse being
  deterministic.

`!!` in tests (11): `ParsingTest.kt:12, 56–60, 77–81`; `RefreshPlannerTest.kt:119`. Acceptable in tests.

`@Suppress` (2):
- `data/PlaceLookup.kt:96` — `@Suppress("DEPRECATION")` on the synchronous `Geocoder.getFromLocationName` used
  below API 33 (the API 33+ path uses the listener API).
- `src/release/.../DemoDeliveries.kt:8` — `@Suppress("UNUSED_PARAMETER", "RedundantSuspendModifier")` on the
  empty release stub.

`@OptIn(ExperimentalMaterial3Api::class)` is used for pull-to-refresh and the time picker.

### 5.d Background work and process death

- **`RefreshWorker` (WorkManager `CoroutineWorker`).** Unique one-off work `"parcel-check"`, network-constrained,
  re-enqueued by each run with `APPEND_OR_REPLACE` (and with `REPLACE` whenever the app re-plans). WorkManager
  persists the request, so it survives process death and reboot without a boot receiver. If a run is killed, the
  run is retried by WorkManager. The read was already recorded in the ledger, which errs on the side of using
  less quota. Quiet hours: a run that starts inside them re-enqueues for their end without calling the API.
  Gaps: **a force-stop removes the chain until the app is next opened** (opening the app re-plans it). The chain
  also depends on every run reaching `enqueueNext`; all exceptions except cancellation are caught, and a stopped
  run is retried by WorkManager, but there is no watchdog periodic job as a backstop.
- **`NotificationActionReceiver`** (not exported). Synchronous, writes preferences with `apply()`, cancels
  notifications. No `goAsync()` needed; nothing to lose on process death.
- **`DebugNotifyReceiver`** (debug only, exported). `goAsync()` + its own scope, as above.
- **No `Service`s** (no foreground service; live updates are ordinary promoted notifications updated by the
  worker).
- **UI process death:** the route string survives (`rememberSaveable`); `UiState` does not (no
  `SavedStateHandle`) and is rebuilt from preferences and `deliveries.json`. `CourierApp` waits for
  `cacheLoaded` before rendering a restored detail route. The notification deep link is handled only when
  `savedInstanceState == null` (or in `onNewIntent`), and the extra is removed after use so a rotation does not
  re-open it.

---

## 6. Automated testing & quality gates

### 6.1 Test inventory

Unit tests (JVM, `app/src/test`), **47 tests, all passing** (`./gradlew testDebugUnitTest`, run for this
dossier: 0 failures):

| File | Tests | Covers |
|---|---|---|
| `data/ParsingTest.kt` | 8 | `parseDeliveries`, event ordering, unknown status, date shapes, epoch s/ms, `parseCarriers` (fixture `sample_deliveries.json`) |
| `data/NotificationRulesTest.kt` | 13 | Alert filtering by level, mutes, quiet hours across midnight, short time strings, live-card eligibility, `outsideQuietHours` |
| `data/RefreshPlannerTest.kt` | 12 | Smart-mode watch windows, interval/daily scheduling, failed-check back-off |
| `data/MapRouteTest.kt` | 9 | Stop ordering, merging, ambiguous-name resolution, spike dropping |
| `data/CarrierDetectorTest.kt` | 5 | Tracking-number format detection (mostly synthetic sample numbers) |

Instrumentation tests: **none.** There is no `app/src/androidTest` and no test runner configured.

### 6.2 What is completely untested

- `MainViewModel` (refresh de-duplication, key replacement, error-to-message mapping, add flow).
- `DeliveryRepository` (rate-limit ledgers, mutex behaviour, key change clearing data, carriers cache expiry).
- `ParcelApi` (HTTP status → `ApiException` mapping, 429 handling, malformed bodies).
- `PlaceLookup` (cache format, legacy-format migration, miss expiry, parallelism).
- `RefreshWorker` (scheduling, quiet-hours skip, chain continuity) — no `work-testing`.
- `Notifier` (channels, alert/live/summary posting, permission edge cases).
- All Compose UI, including `DeliveryMap`/`RouteMapController` and the custom `NavBar` layout. No screenshot tests.
- `DateParse` is only covered indirectly via `ParsingTest`.

Testing so far has relied on manual checks on one device (Pixel, Android 17) using injected fixture files.

### 6.3 `./gradlew lintDebug` — **fails** (3 errors, 9 warnings)

Lint uses default settings (`abortOnError = true`, no baseline), so this gate is currently **red**.

Errors:

| Location | Issue | Assessment |
|---|---|---|
| `work/Notifier.kt:167` (`notify` alert) | `MissingPermission` (POST_NOTIFICATIONS) | `canNotify()` is checked earlier in the call chain but not at the call site, and `SecurityException` is not caught. Real if permission is revoked mid-run. |
| `work/Notifier.kt:208` (`notify` live) | `MissingPermission` | Same. |
| `work/Notifier.kt:240` (`notify` summary) | `MissingPermission` | Same. |

Warnings:

| Location | Issue | Assessment |
|---|---|---|
| `ui/SettingsScreen.kt:368` | `InlinedApi`: `ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS` needs API 36 | The row is only built when `SDK_INT >= 36` (line 348), and the constant is an inlined string. False positive in practice, but the guard is not visible to lint. |
| `app/build.gradle.kts:15` | `OldTargetApi` (targetSdk 36) | Real. |
| `gradle-wrapper.properties:3` | Gradle 9.9.1 available (on 9.8.2) | Housekeeping. |
| `app/build.gradle.kts:62` | Newer `org.json:json` (test-only dependency) | Housekeeping. |
| `app/build.gradle.kts:27` | `ChromeOsAbiSupport`: release has arm64 only | Deliberate (APK size), but rules out x86_64 ChromeOS/emulators for release. |
| `src/debug/AndroidManifest.xml:5` | `ExportedReceiver` without permission | Debug only; see §5.a. |
| `src/main/AndroidManifest.xml:10` | `DataExtractionRules` missing | Real; see §5.a. |
| `res/mipmap-anydpi-v26` | `ObsoleteSdkInt` (minSdk is 26) | Housekeeping. |
| `work/StatusIcons.kt:46` | `UseKtx` (`Canvas.withTranslation`) | Style. |

### 6.4 Compiler warnings

`./gradlew :app:compileDebugKotlin --rerun`: **build succeeds with 2 deprecation warnings**, both
`androidx.core.os.bundleOf` (deprecated for lack of type safety) at `work/Notifier.kt:163` and `:206`.

### 6.5 Missing quality gates

No CI pipeline, no static analysis (detekt/ktlint), no formatter config, no coverage reporting, no lint
baseline, no dependency-update automation, no release checklist.

---

## 7. Known shortcuts & tech debt

**Architecture**
- No DI; singletons via `get(context)` and `object`s; no injectable clock or dispatchers (§2.4).
- One ViewModel for all screens; settings duplicated between preferences and `UiState`; hand-rolled navigation
  with no back stack (§2.2).
- `work/` → `ui/` dependency (`Notifier` uses `ui.Dates` and the theme's status colours).
- API JSON model used directly as the UI model; parsing hand-written over `org.json`.

**Strings, dimensions, locale**
- **All user-facing text is hard-coded English in Kotlin**; `strings.xml` contains only `app_name`. No
  localisation, no plurals resources (plurals are `if (n == 1)` in code).
- Network-layer error messages are user-facing copy (`ParcelApi`, `DeliveryRepository`).
- Time/date formatting hard-codes `Locale.UK` (`NotificationRules.kt:96, 118`) and parsing uses `Locale.US`
  (`DateParse.kt:24, 27`); 12-hour output is lower-cased and hand-trimmed (`"2–4pm"`).
- Dimensions are inline `dp`/`sp` literals throughout (no spacing tokens). 24 colour literals in `Theme.kt`, 7 in
  `Components.kt`, and the notification brand colour `0xFF2F6BFF` in `Notifier.kt`.
- `User-Agent` is hard-coded `"Courier-Android/1.0"` rather than derived from the build's version.

**Build & release**
- Release signed with the debug key; `versionCode` 1; no release pipeline.
- No version catalog; `material-icons-extended` pinned separately from the BOM.
- `targetSdk` 36 while compiling against 37.2.
- Release ships arm64 only.

**Data & network**
- No retries or back-off (deliberate, quota-driven), no HTTP client library, no cache headers.
- Client-side quota ledger stored as CSV strings in preferences; blind to other clients using the same key;
  affected by device clock changes.
- `places.json` is never pruned; unbounded growth.
- Notification ids and `PendingIntent` request codes use `String.hashCode()` of `carrier|tracking`, so a
  collision between two deliveries would make one overwrite the other (low probability, not handled).

**Security**
- API key in plaintext preferences; no `dataExtractionRules` (§5.a).
- Exported, unprotected debug receiver (debug builds only).

**Workarounds and test hooks still in place**
- `DemoDeliveries` (debug reads `files/demo.json`; release stub) and `UiState.demoDeliveries` /
  `visibleDeliveries` exist only to try the screens with fake data.
- `DebugNotifyReceiver` replays `before.json` → `after.json` through the notifier for manual notification tests.
- Ad hoc migrations kept for earlier versions (old work name, old channel id, old places format) with no plan for
  removal.

**Feature gaps and heuristics**
- Map: routes crossing the antimeridian draw the long way; the preview map keeps rendering under the full-screen
  dialog; one free tile provider with no fallback or offline mode; `textureMode(true)` on `MapView` (chosen for
  Compose compatibility, with a performance cost); vague place names geocode to a town or country centre; many
  carriers (e.g. Amazon, DPD UK in practice) send no locations, and the map card simply does not appear.
- Carrier detection is a hand-written, UK-leaning regex table, verified only against the sample numbers in
  `CarrierDetectorTest`; ambiguous formats rely on the user to correct the pick.
- The "spike" filter in `MapRoute` uses fixed thresholds (2,000 km / 500 km) chosen by judgement, not data.
- `MissingPermission` lint errors are unresolved (§6.3), and lint is not run as a gate.
