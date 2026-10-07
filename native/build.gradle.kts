import org.gradle.api.tasks.Copy
import org.gradle.api.tasks.Exec

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// The client crate lives in the shadowsocksrr-rust workspace; cargo runs from the
// workspace root and writes the binary under its shared target directory.
val ssrrLocalProjectDir = rootProject.projectDir.parentFile.resolve("shadowsocksrr-rust")
val ssrrLocalPackage = "shadowsocksrr-local-rust"
val ssrrLocalDebugJniLibsDir = layout.buildDirectory.dir("generated/ssrrLocal/debug/jniLibs")
val ssrrLocalReleaseJniLibsDir = layout.buildDirectory.dir("generated/ssrrLocal/release/jniLibs")
val androidSdkDir = providers.environmentVariable("ANDROID_HOME")
    .orElse(providers.environmentVariable("ANDROID_SDK_ROOT"))
    .orElse("${System.getProperty("user.home")}/Android/Sdk")
val cargoExecutable = providers.environmentVariable("CARGO")
    .orElse("${System.getProperty("user.home")}/.cargo/bin/cargo")
val ndkHostTag = "linux-x86_64"
val androidNdkVersion = "26.3.11579264"
val ssrrLocalArm64Target = "aarch64-linux-android"
val ssrrLocalArm64Linker = androidSdkDir.map { sdk ->
    "$sdk/ndk/$androidNdkVersion/toolchains/llvm/prebuilt/$ndkHostTag/bin/aarch64-linux-android26-clang"
}
// Crates with C or assembly sources (sha2's aarch64 asm among them) compile
// them through cc-rs, which needs the target's C compiler and archiver named
// explicitly; the linker setting alone does not cover them.
val ssrrLocalArm64Archiver = androidSdkDir.map { sdk ->
    "$sdk/ndk/$androidNdkVersion/toolchains/llvm/prebuilt/$ndkHostTag/bin/llvm-ar"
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
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    sourceSets {
        getByName("debug") {
            jniLibs.srcDir(ssrrLocalDebugJniLibsDir)
        }
        getByName("release") {
            jniLibs.srcDir(ssrrLocalReleaseJniLibsDir)
        }
    }

    packaging {
        jniLibs {
            keepDebugSymbols += setOf(
                "**/libssrr-local.so",
            )
        }
    }
}

val buildSsrrLocalDebugArm64 = tasks.register<Exec>("buildSsrrLocalDebugArm64") {
    workingDir = ssrrLocalProjectDir
    environment("CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER", ssrrLocalArm64Linker.get())
    environment("CC_aarch64_linux_android", ssrrLocalArm64Linker.get())
    environment("AR_aarch64_linux_android", ssrrLocalArm64Archiver.get())
    commandLine(
        cargoExecutable.get(),
        "build",
        "-p",
        ssrrLocalPackage,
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
    environment("CC_aarch64_linux_android", ssrrLocalArm64Linker.get())
    environment("AR_aarch64_linux_android", ssrrLocalArm64Archiver.get())
    commandLine(
        cargoExecutable.get(),
        "build",
        "-p",
        ssrrLocalPackage,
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

tasks.matching { it.name == "preDebugBuild" }.configureEach {
    dependsOn(copySsrrLocalDebugArm64)
}

tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    dependsOn(copySsrrLocalReleaseArm64)
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
