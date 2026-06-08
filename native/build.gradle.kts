import org.gradle.api.tasks.Copy
import org.gradle.api.tasks.Exec

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

val ssrrLocalProjectDir = rootProject.projectDir.parentFile.resolve("shadowsocksrr-local-rust")
val ssrrLocalJniLibsDir = layout.buildDirectory.dir("generated/ssrrLocal/jniLibs")
val gvisorTun2SocksProjectDir = rootProject.projectDir.parentFile.resolve("tun2socks-gvisor")
val gvisorTun2SocksJniLibsDir = layout.buildDirectory.dir("generated/gvisorTun2Socks/jniLibs")
val androidSdkDir = providers.environmentVariable("ANDROID_HOME")
    .orElse(providers.environmentVariable("ANDROID_SDK_ROOT"))
    .orElse("${System.getProperty("user.home")}/Android/Sdk")
val cargoExecutable = providers.environmentVariable("CARGO")
    .orElse("${System.getProperty("user.home")}/.cargo/bin/cargo")
val goExecutable = providers.environmentVariable("GO")
    .orElse("go")
val useGvisorTun2Socks = providers.gradleProperty("useGvisorTun2Socks")
    .map { it.toBoolean() }
    .orElse(gvisorTun2SocksProjectDir.isDirectory)
val ndkHostTag = "linux-x86_64"
val androidNdkVersion = "26.3.11579264"
val ssrrLocalArm64Target = "aarch64-linux-android"
val ssrrLocalArm64Linker = androidSdkDir.map { sdk ->
    "$sdk/ndk/$androidNdkVersion/toolchains/llvm/prebuilt/$ndkHostTag/bin/aarch64-linux-android26-clang"
}
val ssrrLocalArm64RustFlags = listOf(
    "--cfg aes_armv8",
    "--cfg polyval_armv8",
    "-C target-feature=+aes",
)
    .joinToString(" ")

android {
    namespace = "com.github.shadowsocks.nativebridge"
    compileSdk = 36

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
        getByName("main") {
            jniLibs.srcDir(ssrrLocalJniLibsDir)
            if (useGvisorTun2Socks.get()) {
                jniLibs.srcDir(gvisorTun2SocksJniLibsDir)
            }
        }
    }

    packaging {
        jniLibs {
            keepDebugSymbols += setOf(
                "**/libssrr-local.so",
                "**/libtun2socks-gvisor.so",
            )
        }
    }
}

val buildSsrrLocalArm64 = tasks.register<Exec>("buildSsrrLocalArm64") {
    workingDir = ssrrLocalProjectDir
    environment("CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER", ssrrLocalArm64Linker.get())
    environment("RUSTFLAGS", ssrrLocalArm64RustFlags)
    commandLine(cargoExecutable.get(), "build", "--release", "--target", ssrrLocalArm64Target)
}

val copySsrrLocalArm64 = tasks.register<Copy>("copySsrrLocalArm64") {
    dependsOn(buildSsrrLocalArm64)
    from(ssrrLocalProjectDir.resolve("target/$ssrrLocalArm64Target/release/shadowsocksrr-local-rust"))
    into(ssrrLocalJniLibsDir.map { it.dir("arm64-v8a") })
    rename { "libssrr-local.so" }
}

val buildGvisorTun2SocksArm64 = if (useGvisorTun2Socks.get()) {
    val outputFile = gvisorTun2SocksJniLibsDir.map {
        it.file("arm64-v8a/libtun2socks-gvisor.so")
    }
    tasks.register<Exec>("buildGvisorTun2SocksArm64") {
        workingDir = gvisorTun2SocksProjectDir
        environment("CGO_ENABLED", "0")
        environment("GOOS", "android")
        environment("GOARCH", "arm64")
        doFirst {
            outputFile.get().asFile.parentFile.mkdirs()
        }
        commandLine(
            goExecutable.get(),
            "build",
            "-trimpath",
            "-ldflags",
            "-s -w -buildid=",
            "-o",
            outputFile.get().asFile.absolutePath,
            ".",
        )
    }
} else {
    null
}

tasks.named("preBuild") {
    dependsOn(copySsrrLocalArm64)
    buildGvisorTun2SocksArm64?.let { dependsOn(it) }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
