import java.io.File
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.testing.Test

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "io.github.kissoreo.paiseledger"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.kissoreo.paiseledger"
        minSdk = 26
        targetSdk = 35
        versionCode = 15
        versionName = "0.1.14-stage-5-pdf-phone-fixes"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters += "arm64-v8a"
        }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_shared")
            }
        }
    }

    ndkVersion = "27.2.12479018"

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )

            // CI supplies a PKCS12 file through -PsigningStore and passwords through
            // environment variables. No key material is stored in this repository.
            val storePath = providers.gradleProperty("signingStore").orNull
            val storePassword = providers.environmentVariable("KEYSTORE_PASSWORD").orNull
            val keyPassword = providers.environmentVariable("KEY_PASSWORD").orNull
            val keyAlias = providers.environmentVariable("KEY_ALIAS").orNull
            if (!storePath.isNullOrBlank() &&
                !storePassword.isNullOrBlank() &&
                !keyPassword.isNullOrBlank() &&
                !keyAlias.isNullOrBlank()
            ) {
                signingConfig = signingConfigs.create("release") {
                    storeFile = File(storePath)
                    this.storePassword = storePassword
                    this.keyPassword = keyPassword
                    this.keyAlias = keyAlias
                    storeType = "PKCS12"
                }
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

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    implementation("dev.ffmpegkit-maintained:llama-android:0.1.1")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}

// Robolectric otherwise downloads these large SDK jars inside each test JVM into
// ~/.m2, which is not cached by the Android CI setup. Resolve them through Gradle
// instead, using one configuration per version so Gradle cannot collapse them.
// Keep these coordinates in sync with Robolectric 4.14.1's DefaultSdkProvider.
val robolectricSdk34 = configurations.create("robolectricSdk34") {
    isCanBeResolved = true
    isCanBeConsumed = false
    isTransitive = false
}
val robolectricSdk35 = configurations.create("robolectricSdk35") {
    isCanBeResolved = true
    isCanBeConsumed = false
    isTransitive = false
}

dependencies {
    add("robolectricSdk34", "org.robolectric:android-all-instrumented:14-robolectric-10818077-i7")
    add("robolectricSdk35", "org.robolectric:android-all-instrumented:15-robolectric-12650502-i7")
}

val robolectricSdkDirectory = layout.buildDirectory.dir("robolectric-sdks")
val stageRobolectricSdks = tasks.register("stageRobolectricSdks", Sync::class.java) {
    from(robolectricSdk34)
    from(robolectricSdk35)
    into(robolectricSdkDirectory)
}

tasks.withType<Test>().configureEach {
    dependsOn(stageRobolectricSdks)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.usePreinstrumentedJars", "true")
    systemProperty(
        "robolectric.dependency.dir",
        robolectricSdkDirectory.get().asFile.absolutePath
    )
}
