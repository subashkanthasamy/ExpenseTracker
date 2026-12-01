plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
    alias(libs.plugins.google.services)
}

// Release signing comes from the environment only. There used to be fallback values here,
// which put a keystore password in a public repository and let a release build "succeed"
// with whatever key happened to be lying around.
val releaseSigningEnv = listOf("KEYSTORE_FILE", "KEYSTORE_PASSWORD", "KEY_ALIAS", "KEY_PASSWORD")
    .associateWith { name -> System.getenv(name)?.takeIf { it.isNotEmpty() } }
val missingReleaseSigning = releaseSigningEnv.filterValues { it == null }.keys

// Fail before any work starts, and only when a release artifact is actually being packaged —
// debug builds and IDE sync must not need the keystore.
gradle.taskGraph.whenReady {
    val packagesRelease = allTasks.any {
        it.project == project && Regex("^(package|sign).*Release(Bundle)?$").matches(it.name)
    }
    if (packagesRelease && missingReleaseSigning.isNotEmpty()) {
        throw GradleException(
            "Release signing is not configured. Set ${missingReleaseSigning.joinToString(", ")} " +
                "in the environment. See docs/PLAY_STORE.md, section 2."
        )
    }
}

android {
    namespace = "com.bose.expensetracker"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.bose.expensetracker"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (missingReleaseSigning.isEmpty()) {
            create("release") {
                // Relative paths resolve against app/, which is where CI decodes the keystore.
                storeFile = file(releaseSigningEnv.getValue("KEYSTORE_FILE")!!)
                storePassword = releaseSigningEnv.getValue("KEYSTORE_PASSWORD")
                keyAlias = releaseSigningEnv.getValue("KEY_ALIAS")
                keyPassword = releaseSigningEnv.getValue("KEY_PASSWORD")
            }
        }
    }

    // `play` is what goes to Google Play: no SMS permissions, because READ_SMS/RECEIVE_SMS are
    // restricted there and need a reviewed declaration. `full` is the sideload build with SMS
    // auto-import. The permissions and receiver live in src/full/AndroidManifest.xml.
    flavorDimensions += "distribution"
    productFlavors {
        create("play") {
            dimension = "distribution"
            buildConfigField("boolean", "SMS_IMPORT", "false")
        }
        create("full") {
            dimension = "distribution"
            buildConfigField("boolean", "SMS_IMPORT", "true")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    // Shared KMP module
    implementation(project(":shared"))

    // Core
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)

    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.foundation.layout)

    // Navigation
    implementation(libs.navigation.compose)
    implementation(libs.kotlinx.serialization.json)

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)

    // Room
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // Firebase
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.auth)

    // Google Auth
    implementation(libs.play.services.auth)
    implementation(libs.credentials)
    implementation(libs.credentials.play)
    implementation(libs.google.id)

    // ML Kit
    implementation(libs.mlkit.text.recognition)

    // CameraX
    implementation(libs.camerax.core)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)

    // Charts
    implementation(libs.vico.compose.m3)

    // Coil
    implementation(libs.coil.compose)

    // Coroutines
    implementation(libs.coroutines.play.services)

    // Biometric
    implementation(libs.androidx.biometric)

    // DataStore
    implementation(libs.androidx.datastore.preferences)

    // WorkManager
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    // Testing
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
