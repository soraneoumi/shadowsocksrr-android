# ShadowsocksRR Android

Kotlin编写的现代（误）SSRR安卓客户端


## 注意事项

本客户端仅包含UI部分代码，不包含协议运行时二进制。完整运行时由以下外部二进制提供：

- `libssrr-local.so`
- `libtun2socks-gvisor.so`

因不包含私有二进制，本项目不能直接开箱使用。

## 使用方法

Debug构建:

```bash
./gradlew :mobile:assembleDebug
```

测试:

```bash
./gradlew test
```

## Credits

This project uses the following open source libraries and references:

- [ShadowsocksRR](https://github.com/shadowsocksrr) protocol ecosystem as the SSRR compatibility target.
- [AndroidX](https://github.com/androidx/androidx) libraries for application UI, lifecycle, preferences, RecyclerView, Room, DataStore, and Android test infrastructure.
- [Kotlin](https://github.com/JetBrains/kotlin) and [Kotlinx Coroutines](https://github.com/Kotlin/kotlinx.coroutines) for Kotlin language tooling and asynchronous programming.
- [Material Components for Android](https://github.com/material-components/material-components-android) for Material Design UI components.
- [barcodescanner](https://github.com/dm77/barcodescanner), an Android wrapper around [ZXing](https://github.com/zxing/zxing), for QR code scanning.
- [Robolectric](https://github.com/robolectric/robolectric), [JUnit 4](https://github.com/junit-team/junit4), [AndroidX Test](https://github.com/android/android-test), and [Espresso](https://github.com/android/android-test) for local and instrumentation testing.
- [tun2socks-gvisor](https://github.com/xjasonlyu/tun2socks) and [gVisor](https://github.com/google/gvisor) as TUN forwarding/runtime references.

## License

This repository is distributed under GPL-3.0-or-later. See `LICENSE`.

The project-level GPL notice applies to the source code in this repository. Third-party libraries keep their own licenses.

### Project License

- This repository is published under GPL-3.0-or-later.

### Apache-2.0 Dependencies

- Android Gradle Plugin.
- Kotlin Gradle Plugin, `kotlin-test`, and Kotlinx Coroutines.
- AndroidX Activity, AppCompat, CardView, CoordinatorLayout, Core KTX, Fragment KTX, GridLayout, Lifecycle Runtime KTX, Lifecycle Service, Preference KTX, RecyclerView, DataStore Preferences, Room Runtime/KTX/Compiler, AndroidX Test, and Espresso.
- Material Components for Android.
- `me.dm7.barcodescanner:zxing`.

### MIT References And Test Dependencies

- Robolectric.
- tun2socks-gvisor is a local native runtime reference; its generated binary is not committed here.

### Apache-2.0 Runtime Reference

- gVisor is referenced through the local `tun2socks-gvisor` runtime integration; no gVisor artifact is declared as a Gradle dependency in this repository.

### EPL-1.0 Test Dependency

- JUnit 4, used for tests.

Declared dependency license information was checked against direct Gradle plugin/dependency declarations and Maven POM/project license metadata. Runtime references are listed separately from direct Gradle dependencies. Runtime binaries for `libssrr-local.so` and `libtun2socks-gvisor.so` are not committed here.

Third-party and upstream notices are listed in `THIRD_PARTY_NOTICES.md`.
