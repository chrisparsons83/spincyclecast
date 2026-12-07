plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "com.spincyclecast.hub"
    compileSdk {
        version = release(libs.versions.android.compileSdk.get().toInt()) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.spincyclecast.hub"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 1
        versionName = "0.1.0"
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        // Robolectric runs the Room tests (DAO, migrations, simulated rides) on the JVM.
        unitTests.isIncludeAndroidResources = true
    }

    sourceSets {
        // MigrationTestHelper reads the schema history from assets, and under
        // Robolectric unit tests only the app variant's assets are visible (AGP
        // merges no unit-test assets), so the debug APK carries the schema JSON.
        getByName("debug").assets.directories.add("$projectDir/schemas")
    }

    lint {
        warningsAsErrors = false
        abortOnError = true
    }
}

roborazzi {
    // The README's screenshots: `./check recordRoborazziDebug` records them; nothing compares them.
    outputDir.set(rootProject.layout.projectDirectory.dir("docs/screenshots/hub"))
}

room {
    // Exported schemas are the history the migration tests check against.
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(project(":shared"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.androidx.activity.compose)
    debugImplementation(libs.compose.ui.tooling)
    // The empty activity Compose UI tests host screens in, under Robolectric.
    debugImplementation(libs.compose.ui.test.manifest)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.room.runtime)
    // Google AuthorizationClient: the rider signs in once for the `youtube` scope.
    implementation(libs.play.services.auth)
    ksp(libs.room.compiler)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.room.testing)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.roborazzi)
}
