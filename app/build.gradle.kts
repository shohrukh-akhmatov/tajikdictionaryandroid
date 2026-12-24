import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.google.services)
}

/**
 * Ad config value: local.properties (gitignored, per machine) wins over Config/AdUnits.properties
 * (committed; ad-unit IDs are public, they ship inside the APK). Empty when neither has it.
 */
fun adSetting(name: String): String {
    for (file in listOf(rootProject.file("local.properties"), rootProject.file("Config/AdUnits.properties"))) {
        if (!file.exists()) continue
        val props = Properties().apply { file.inputStream().use { load(it) } }
        props.getProperty(name)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    }
    return ""
}

fun quoted(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

// Official test/demo units: safe to use in every debug build and every placement.
val googleTestAppId = "ca-app-pub-3940256099942544~3347511713"
val googleTestUnits = mapOf(
    "BANNER" to "ca-app-pub-3940256099942544/9214589741",
    "ENTRY_BANNER" to "ca-app-pub-3940256099942544/9214589741",
    "INTERSTITIAL" to "ca-app-pub-3940256099942544/1033173712",
)
val yandexDemoUnits = mapOf(
    "BANNER" to "demo-banner-yandex",
    "ENTRY_BANNER" to "demo-banner-yandex",
    "INTERSTITIAL" to "demo-interstitial-yandex",
)
val adUnitKinds = googleTestUnits.keys
val admobAppId = adSetting("ADMOB_APP_ID")
val admobUnits = adUnitKinds.associateWith { adSetting("ADMOB_${it}_ID") }
val yandexUnits = adUnitKinds.associateWith { adSetting("YANDEX_${it}_ID") }
val admobTestDeviceIds = adSetting("ADMOB_TEST_DEVICE_IDS")
// Optional release signing material (gitignored keystore.properties or env vars).
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use { load(it) }
}
fun signingValue(key: String, env: String): String? =
    keystoreProps.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }
        ?: System.getenv(env)?.trim()?.takeIf { it.isNotEmpty() }
val releaseStoreFile = signingValue("storeFile", "RELEASE_STORE_FILE")
val releaseStorePassword = signingValue("storePassword", "RELEASE_STORE_PASSWORD")
val releaseKeyAlias = signingValue("keyAlias", "RELEASE_KEY_ALIAS")
val releaseKeyPassword = signingValue("keyPassword", "RELEASE_KEY_PASSWORD")
val hasReleaseSigning = releaseStoreFile != null && releaseStorePassword != null &&
    releaseKeyAlias != null && releaseKeyPassword != null
// All placements are disabled until banner locations are chosen.
val hasAnyAdmobUnit = admobUnits.values.any(String::isNotBlank)
val hasGoogleProd = admobAppId.isNotBlank() && hasAnyAdmobUnit

android {
    namespace = "com.shohlabs.langlearn"
    compileSdk = 37

    defaultConfig {
        // No Google merchant account: Play subscriptions are disabled on Android.
        buildConfigField("boolean", "PLAY_BILLING_ENABLED", "false")
        applicationId = "com.shohlabs.langlearn"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            manifestPlaceholders["admobAppId"] = googleTestAppId
            buildConfigField("boolean", "ADS_ENABLED", "false")
            buildConfigField("String", "ADMOB_APP_ID", quoted(googleTestAppId))
            buildConfigField("String", "ADMOB_TEST_DEVICE_IDS", quoted(admobTestDeviceIds))
            for (kind in adUnitKinds) {
                buildConfigField("String", "ADMOB_${kind}_ID", quoted(googleTestUnits.getValue(kind)))
                buildConfigField("String", "YANDEX_${kind}_ID", quoted(yandexDemoUnits.getValue(kind)))
            }
        }
        release {
            if (hasAnyAdmobUnit && admobAppId.isBlank()) {
                throw GradleException("Release build has AdMob configured but ADMOB_APP_ID is blank. Please configure it in AdUnits.properties.")
            }
            manifestPlaceholders["admobAppId"] = admobAppId.ifBlank { googleTestAppId }
            buildConfigField("boolean", "ADS_ENABLED", "false")
            buildConfigField("String", "ADMOB_APP_ID", quoted(admobAppId))
            buildConfigField("String", "ADMOB_TEST_DEVICE_IDS", quoted(""))
            for (kind in adUnitKinds) {
                buildConfigField("String", "ADMOB_${kind}_ID", quoted(admobUnits.getValue(kind)))
                buildConfigField("String", "YANDEX_${kind}_ID", quoted(yandexUnits.getValue(kind)))
            }
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        // The bundled dictionary is copied to internal storage on first launch; keep it uncompressed.
        noCompress += "sqlite"
    }

    sourceSets["main"].assets.srcDir("$rootDir/shared/dist")

    testOptions {
        unitTests.all {
            val jniDir = file("src/test/jniLibs")
            if (jniDir.exists()) {
                it.systemProperty("java.library.path", jniDir.absolutePath)
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    // QR code of the app link on share cards.
    implementation(libs.zxing.core)
    // Ads: UMP consent, then a Yandex -> Google waterfall (see ads/WaterfallBanner.kt).
    implementation(libs.yandex.mobileads)
    implementation(libs.google.mobile.ads)
    implementation(libs.google.ump)
    implementation(libs.play.billing.ktx)
    // Firebase Cloud Messaging for duel challenges and server push notifications.
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)

    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
    // Runs the real search SQL against the bundled dictionary in plain JVM tests.
    testImplementation(libs.sqlite.jdbc)
    androidTestImplementation(libs.androidx.junit)
}
