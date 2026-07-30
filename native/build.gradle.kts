import org.gradle.api.tasks.Copy
import org.gradle.api.tasks.Exec

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

val ssrrLocalProjectDir = rootProject.projectDir.parentFile.resolve("shadowsocksrr-local-rust")
val ssrrLocalDebugJniLibsDir = layout.buildDirectory.dir("generated/ssrrLocal/debug/jniLibs")
val ssrrLocalReleaseJniLibsDir = layout.buildDirectory.dir("generated/ssrrLocal/release/jniLibs")
val hevSocks5TunnelRef = providers.gradleProperty("hevSocks5TunnelRef").orElse("2.15.0")
val hevSocks5TunnelSourceRoot = layout.buildDirectory.dir("generated/hevSocks5Tunnel/source")
val hevSocks5TunnelJniDir = hevSocks5TunnelSourceRoot.map { it.dir("jni") }
val hevSocks5TunnelJniLibsDir = layout.buildDirectory.dir("generated/hevSocks5Tunnel/jniLibs")
val androidSdkDir = providers.environmentVariable("ANDROID_HOME")
    .orElse(providers.environmentVariable("ANDROID_SDK_ROOT"))
    .orElse("${System.getProperty("user.home")}/Android/Sdk")
val cargoExecutable = providers.environmentVariable("CARGO")
    .orElse("${System.getProperty("user.home")}/.cargo/bin/cargo")
val ndkHostTag = "linux-x86_64"
val androidNdkVersion = "26.3.11579264"
val ndkBuildExecutable = androidSdkDir.map { sdk -> "$sdk/ndk/$androidNdkVersion/ndk-build" }
val ssrrLocalArm64Target = "aarch64-linux-android"
val ssrrLocalArm64Linker = androidSdkDir.map { sdk ->
    "$sdk/ndk/$androidNdkVersion/toolchains/llvm/prebuilt/$ndkHostTag/bin/aarch64-linux-android26-clang"
}

android {
    namespace = "com.github.shadowsocks.nativebridge"
    compileSdk = 36
    ndkVersion = androidNdkVersion

    defaultConfig {
        minSdk = 26
        ndk {
            abiFilters += "arm64-v8a"
        }
        externalNativeBuild {
            cmake {
                abiFilters += "arm64-v8a"
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    sourceSets {
        getByName("main") {
            jniLibs.srcDir(hevSocks5TunnelJniLibsDir)
        }
        getByName("debug") {
            jniLibs.srcDir(ssrrLocalDebugJniLibsDir)
        }
        getByName("release") {
            jniLibs.srcDir(ssrrLocalReleaseJniLibsDir)
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    packaging {
        jniLibs {
            keepDebugSymbols += setOf(
                "**/libssrr-local.so",
                "**/libhev-socks5-tunnel.so",
                "**/libhev-jni.so",
            )
        }
    }
}

val buildSsrrLocalDebugArm64 = tasks.register<Exec>("buildSsrrLocalDebugArm64") {
    workingDir = ssrrLocalProjectDir
    environment("CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER", ssrrLocalArm64Linker.get())
    commandLine(
        cargoExecutable.get(),
        "build",
        "--profile",
        "profiling",
        "--target",
        ssrrLocalArm64Target,
    )
}

val copySsrrLocalDebugArm64 = tasks.register<Copy>("copySsrrLocalDebugArm64") {
    dependsOn(buildSsrrLocalDebugArm64)
    from(ssrrLocalProjectDir.resolve("target/$ssrrLocalArm64Target/profiling/shadowsocksrr-local-rust"))
    into(ssrrLocalDebugJniLibsDir.map { it.dir("arm64-v8a") })
    rename { "libssrr-local.so" }
}

val hardenedRustConfig = "target.$ssrrLocalArm64Target.rustflags=[" +
    listOf(
        "--remap-path-prefix=${ssrrLocalProjectDir.absolutePath}=/src",
        "--remap-path-prefix=${System.getProperty("user.home")}=/_home",
    ).joinToString(",") { "\"$it\"" } +
    "]"

val buildSsrrLocalReleaseArm64 = tasks.register<Exec>("buildSsrrLocalReleaseArm64") {
    workingDir = ssrrLocalProjectDir
    environment("CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER", ssrrLocalArm64Linker.get())
    commandLine(
        cargoExecutable.get(),
        "build",
        "--profile",
        "hardened",
        "--features",
        "hardened",
        "--config",
        hardenedRustConfig,
        "--target",
        ssrrLocalArm64Target,
    )
}

val copySsrrLocalReleaseArm64 = tasks.register<Copy>("copySsrrLocalReleaseArm64") {
    dependsOn(buildSsrrLocalReleaseArm64)
    from(ssrrLocalProjectDir.resolve("target/$ssrrLocalArm64Target/hardened/shadowsocksrr-local-rust"))
    into(ssrrLocalReleaseJniLibsDir.map { it.dir("arm64-v8a") })
    rename { "libssrr-local.so" }
}

val fetchHevSocks5Tunnel = tasks.register<Exec>("fetchHevSocks5Tunnel") {
    val sourceRoot = hevSocks5TunnelSourceRoot.get().asFile
    val jniDir = hevSocks5TunnelJniDir.get().asFile
    onlyIf { !jniDir.resolve(".git").isDirectory }
    doFirst {
        delete(jniDir)
        sourceRoot.mkdirs()
    }
    commandLine(
        "git",
        "clone",
        "--recursive",
        "--depth",
        "1",
        "--branch",
        hevSocks5TunnelRef.get(),
        "https://github.com/heiher/hev-socks5-tunnel",
        jniDir.absolutePath,
    )
}

val buildHevSocks5TunnelArm64 = tasks.register<Exec>("buildHevSocks5TunnelArm64") {
    dependsOn(fetchHevSocks5Tunnel)
    workingDir = hevSocks5TunnelSourceRoot.get().asFile
    commandLine(
        ndkBuildExecutable.get(),
        "APP_ABI=arm64-v8a",
        "APP_PLATFORM=android-29",
        "APP_OPTIM=release",
        "NDK_DEBUG=0",
    )
}

val copyHevSocks5TunnelArm64 = tasks.register<Copy>("copyHevSocks5TunnelArm64") {
    dependsOn(buildHevSocks5TunnelArm64)
    from(hevSocks5TunnelSourceRoot.map { it.file("libs/arm64-v8a/libhev-socks5-tunnel.so") })
    into(hevSocks5TunnelJniLibsDir.map { it.dir("arm64-v8a") })
}

tasks.matching { it.name == "preDebugBuild" }.configureEach {
    dependsOn(copySsrrLocalDebugArm64)
    dependsOn(copyHevSocks5TunnelArm64)
}

tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    dependsOn(copySsrrLocalReleaseArm64)
    dependsOn(copyHevSocks5TunnelArm64)
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
