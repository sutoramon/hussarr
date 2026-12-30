import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// Release signing reads keystore.properties, which is never committed (see README).
val keystore = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}

android {
    namespace = "app.hussarr"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.hussarr"
        minSdk = 26
        targetSdk = 36
        versionCode = 16
        versionName = "0.13.2"
    }

    signingConfigs {
        if (!keystore.isEmpty) {
            create("release") {
                storeFile = rootProject.file(keystore.getProperty("storeFile"))
                storePassword = keystore.getProperty("storePassword")
                keyAlias = keystore.getProperty("keyAlias")
                keyPassword = keystore.getProperty("keyPassword")
            }
        }
    }

    // Links on the support page, set in gradle.properties. Without one, its entry is left out.
    fun link(name: String) = providers.gradleProperty("hussarr.$name").getOrElse("")
    fun com.android.build.api.dsl.VariantDimension.links(source: String, donation: String, email: String) {
        buildConfigField("String", "SOURCE_URL", "\"$source\"")
        buildConfigField("String", "DONATION_URL", "\"$donation\"")
        buildConfigField("String", "CONTACT_EMAIL", "\"$email\"")
    }

    buildTypes {
        debug {
            // Examples, so the whole page can be seen while the real addresses are missing.
            links(
                link("sourceUrl").ifEmpty { "https://example.com/hussarr" },
                link("donationUrl").ifEmpty { "https://example.com/donate" },
                link("contactEmail").ifEmpty { "hussarr@example.com" },
            )
        }
        release {
            // The link for donations is only in builds that ask for it; see docs/play-store.md.
            val donations = providers.gradleProperty("donations").isPresent
            links(link("sourceUrl"), if (donations) link("donationUrl") else "", link("contactEmail"))
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // The app can be set to another language than the phone, so both have to be installed.
    bundle { language { enableSplit = false } }

    // Calls that older phones do not know crash there and nowhere else, so they stop a release build.
    lint { fatal += "NewApi" }

    // Keeps Google's encrypted dependency list out of the APK; F-Droid rejects it.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

androidComponents {
    // A separate id lets a debug build sit next to a release. It keeps the app's former name so
    // that existing test installs update in place with their servers.
    onVariants(selector().withBuildType("debug")) { it.applicationId.set("app.arr360.debug") }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.media3:media3-exoplayer:1.10.2")
    implementation("androidx.media3:media3-datasource-okhttp:1.10.2")
    implementation("androidx.media3:media3-ui:1.10.2")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("com.squareup.okhttp3:okhttp-tls:4.12.0")
    // The org.json classes in android.jar are stubs that throw in local tests.
    testImplementation("org.json:json:20240303")
}
