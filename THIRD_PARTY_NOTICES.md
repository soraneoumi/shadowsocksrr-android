# Third-Party Notices

This repository uses and references open source Android, Kotlin, and network runtime components. Private native binaries and signing files are not committed.

## Upstream And Native Components

| Component | License | Notes |
| --- | --- | --- |
| sing-tun | GPL-3.0-or-later | Referenced local native TUN stack component. |
| sing | GPL-3.0-or-later | Used by the local sing-tun2socks wrapper. |
| sing-tun2socks wrapper | GPL-3.0-or-later | Local native build component. |
| ssrr-local private runtime | Not published here | `libssrr-local.so` and related private runtime artifacts are intentionally excluded from this public repository. |

## Direct Gradle Plugins And Dependencies

The Gradle build declares these direct plugins and dependencies. Transitive dependencies are not exhaustively listed here; use Gradle dependency reports or Google Play OSS Licenses for a release-grade notice bundle.

| Component | License |
| --- | --- |
| Android Gradle Plugin | Apache-2.0 |
| Kotlin Gradle Plugin / kotlin-test | Apache-2.0 |
| Kotlinx Coroutines | Apache-2.0 |
| AndroidX Activity, AppCompat, CardView, CoordinatorLayout, Core KTX, Fragment, GridLayout, Lifecycle, Preference, RecyclerView, DataStore, Room | Apache-2.0 |
| Google Material Components for Android | Apache-2.0 |
| ZXing barcode scanner wrapper (`me.dm7.barcodescanner:zxing`) | Apache-2.0 |
| JUnit | EPL-1.0 |
| Robolectric | MIT |
| AndroidX Test / Espresso | Apache-2.0 |

## Vendored UI Compatibility Stubs

The `mobile/src/main/java/com/github/clans/fab` and `mobile/src/main/java/com/github/jorgecastilloprz` packages contain small source-level compatibility wrappers used by existing UI layouts.
