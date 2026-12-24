import com.android.build.gradle.internal.api.BaseVariantOutputImpl
import org.gradle.api.GradleException
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val releaseSigningPropertiesFile = providers.gradleProperty("releaseSigningPropertiesFile")
    .map { rootProject.file(it) }
    .getOrElse(rootProject.file("release-signing.properties"))
val releaseSigningProperties = Properties().apply {
    if (releaseSigningPropertiesFile.isFile) {
        releaseSigningPropertiesFile.inputStream().use { load(it) }
    }
}
val appVersionName = "4.2.10"
val releaseAbiFilters = listOf("arm64-v8a")
val releaseApkBaseName = "shadowsocksrr-android"

fun releaseSigningProperty(name: String): String =
    releaseSigningProperties.getProperty(name)
        ?: throw GradleException("Missing '$name' in ${releaseSigningPropertiesFile.absolutePath}")

android {
    namespace = "com.github.shadowsocks"
    compileSdk = 36

    defaultConfig {
        applicationId = "in.zhaoj.shadowsocksrr"
        minSdk = 26
        targetSdk = 36
        // major * 1000 + minor * 100 + patch. Android installs an update only over a lower
        // code, so the code has to grow with every release: 4.3.0 is 4300, not 430.
        versionCode = 4210
        versionName = appVersionName
        ndk {
            abiFilters += releaseAbiFilters
        }
    }

    signingConfigs {
        create("release") {
            if (releaseSigningPropertiesFile.isFile) {
                storeFile = file(releaseSigningProperty("storeFile"))
                storeType = releaseSigningProperties.getProperty("storeType", "PKCS12")
                storePassword = releaseSigningProperty("storePassword")
                keyAlias = releaseSigningProperty("keyAlias")
                keyPassword = releaseSigningProperty("keyPassword")
            }
        }
    }

    buildTypes {
        getByName("release") {
            if (releaseSigningPropertiesFile.isFile) {
                signingConfig = signingConfigs.getByName("release")
            }
            isDebuggable = false
            isJniDebuggable = false
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }

    buildFeatures {
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        jniLibs {
            keepDebugSymbols += setOf(
                "**/libssrr-local.so",
            )
            useLegacyPackaging = true
        }
    }
}

android.applicationVariants.all {
    if (buildType.name == "release") {
        val abiSuffix = releaseAbiFilters.joinToString("-")
        outputs.all {
            (this as BaseVariantOutputImpl).outputFileName = "${releaseApkBaseName}_${appVersionName}_${abiSuffix}.apk"
        }
    }
}

dependencies {
    implementation(project(":core"))

    implementation("androidx.activity:activity-ktx:1.10.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.cardview:cardview:1.0.0")
    implementation("androidx.coordinatorlayout:coordinatorlayout:1.2.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.gridlayout:gridlayout:1.1.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("com.google.android.material:material:1.12.0")
    implementation("me.dm7.barcodescanner:zxing:1.9.8")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("androidx.test:core-ktx:1.6.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
}
