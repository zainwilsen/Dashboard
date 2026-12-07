# Dashboard

Offline Android hardware monitor and foreground usage dashboard. Kotlin and Jetpack Compose, Android 8.0+, package `com.system.dashboard`.

Hardware samples while the Hardware tab is visible and running. CPU percentages require two readable kernel counter samples. Memory uses Android's available-memory estimate. Storage measures the app's internal data filesystem and counts reserved space as unavailable. Network rates are device byte-counter differences, including other apps. All history stays in memory. An em dash means the reading is unavailable or awaiting samples.

The optional Shizuku user service reads fixed kernel files under the permissions granted to its process. Tap **Basic +** to request access when a compatible Shizuku binder is present. Android and vendor policies may still restrict individual files.

Screen time sums intervals with a recorded resumed activity, excluding recorded screen-off intervals. Concurrent apps each receive their foreground time, while the daily total counts the interval once. Sessions count observed entries into a package with no other tracked resumed activity. A one-day lookback handles recorded activity crossing midnight. Android may truncate history, omit transitions, or hide app labels and icons. Android 8 lacks interactive-screen usage events. Historical foreground time is based on the available events and can differ from Digital Wellbeing.

## Build and release

Use JDK 17, Gradle 8.9, SDK platform 35 and build tools 35.0.0. Run `gradle :app:testDebugUnitTest :app:lintRelease :app:assembleRelease`. CI signs the APK, audits its permissions and exercises it on an Android emulator before publishing Dashboard.apk and its SHA-256 checksum.

Configure DASHBOARD_KEYSTORE_BASE64, DASHBOARD_KEY_ALIAS, DASHBOARD_STORE_PASSWORD and DASHBOARD_KEY_PASSWORD as GitHub Actions secrets for persistent signing. With no credentials CI uses a fresh debug key and discloses this in the release. An APK signed by a different key requires a fresh installation.
