# Dashboard

Offline Android hardware monitor and foreground usage dashboard. Kotlin and Jetpack Compose, Android 8.0+, package `com.system.dashboard`.

Hardware samples while the Hardware tab is visible and running. CPU percentages require two readable kernel counter samples. Memory uses Android's available-memory estimate. Storage measures the app's internal data filesystem and counts reserved space as unavailable. Network rates are device byte-counter differences, including other apps. All history stays in memory. An em dash means the reading is unavailable or awaiting samples.

The optional Shizuku user service reads fixed kernel files under the permissions granted to its process. Tap **Basic +** to request access when a compatible Shizuku binder is present. Android and vendor policies may still restrict individual files.

Screen time uses one usage-event stream for two views. Normal includes launchable apps, excluding detected home launchers and known System UI packages; it approximates Digital Wellbeing rather than reproducing vendor-specific calculations. Advanced includes all reported resumed app activity. Stop/destroy events close activities, and screen-off/keyguard boundaries clear stale resumed state. Missing resume events can undercount; missing transitions can still overcount. Daily totals count overlapping activity once. Sessions are observed entries and flagged when incomplete transitions are detected. A one-day lookback handles genuine sessions crossing midnight. Android may truncate history, omit transitions or hide app labels and icons.

Advanced screen time includes All, Foreground and Background views. Recorded foreground service intervals are separate from screen time; they do not cover all background work. With Shizuku, the read-only live process list shows PID, UID, process state, Android scheduling group, RSS and cumulative CPU time. The Background filter selects processes reported in the bg scheduling group, not all cached or non-visible processes. All shows every process returned by the device. A running or sleeping process is not proof of CPU work. Device permissions and OS versions can limit visibility. The process snapshot runs only while the relevant Advanced view is resumed, every 15 seconds; there is no persistent background monitor.

## Build and release

Use JDK 17, Gradle 8.9, SDK platform 35 and build tools 35.0.0. Run `gradle :app:testDebugUnitTest :app:lintRelease :app:assembleRelease`. CI signs the APK, audits its permissions and exercises it on an Android emulator before publishing Dashboard.apk and its SHA-256 checksum.

Configure DASHBOARD_KEYSTORE_BASE64, DASHBOARD_KEY_ALIAS, DASHBOARD_STORE_PASSWORD and DASHBOARD_KEY_PASSWORD as GitHub Actions secrets for persistent signing. With no credentials CI uses a fresh debug key and discloses this in the release. An APK signed by a different key requires a fresh installation.

## RAM Analyzer

Open Analyze RAM on the Hardware tab. With Shizuku, /proc/meminfo and zram mm_stat are sampled approximately every three seconds, and a bounded dumpsys meminfo PSS snapshot approximately every thirty seconds plus collection time. Collection stops on pause, navigation or backgrounding. PSS rows are ranked by process, not summed RSS. Kernel counters overlap and are not a complete additive breakdown. Unsupported or denied counters are unavailable, not zero. No additional permissions or persistent collection are introduced.

## Network (v0.4.0)
Manual native HTTPS speed test and public IP lookup use the project's Cloudflare Worker at https://dashboard-network.zainwilsen.workers.dev. The Worker source is in network-worker/worker.mjs. No API key or paid speed-test service is needed. Test payload is capped at 26 MiB plus overhead; samples are single-connection, end-to-end throughput estimates, not line-rate guarantees. Ping is HTTPS application RTT; jitter is mean successive RTT difference. Only the last speed result is stored locally, never the public IP. No periodic network requests. Leaving the Network screen cancels the test (in-flight blocking I/O may take until it returns or times out). The Worker is publicly reachable, with bounded request sizes and no database or application logging.
