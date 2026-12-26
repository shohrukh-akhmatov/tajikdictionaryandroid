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

// Official demo IDs in debug only. Production IDs never enter a debug request.
val centralAdUnits = Properties().apply {
    rootProject.file("Config/AdUnits.properties").inputStream().use { load(it) }
}
fun debugAdSetting(name: String) = requireNotNull(centralAdUnits.getProperty(name)?.trim())
val googleTestAppId = debugAdSetting("DEBUG_ADMOB_APP_ID")
val googleTestInlineId = debugAdSetting("DEBUG_ADMOB_INLINE_ID")
val yandexTestInlineId = debugAdSetting("DEBUG_YANDEX_INLINE_ID")
// Fail closed if the tracked debug file is accidentally changed to any real ad unit.
require(googleTestAppId == "ca-app-pub-3940256099942544~3347511713" &&
    googleTestInlineId == "ca-app-pub-3940256099942544/9214589741" &&
    yandexTestInlineId == "demo-banner-yandex") { "Debug must use official sample ads only." }
val adUnitKinds = listOf(
    "DICTIONARY_HOME_WORD",
    "DICTIONARY_HOME_WEEKLY_GOAL",
    "WORD_DETAIL_CARD",
    "WORD_DETAIL_EXAMPLES",
    "GRAMMAR_LIBRARY",
    "GRAMMAR_LESSON_END",
    "READ_LIBRARY",
    "LEARN_PROGRESS",
    "SEARCH_RESULTS",
    "DUELS_LOBBY",
    "HISTORY_LIST",
    "SAVED_LIST",
)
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
// All placements remain disabled until explicit release approval and configured units.
val hasAnyAdmobUnit = admobUnits.values.any(String::isNotBlank)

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
            buildConfigField("boolean", "ADS_ENABLED", "true")
            buildConfigField("String", "ADMOB_APP_ID", quoted(googleTestAppId))
            buildConfigField("String", "ADMOB_TEST_DEVICE_IDS", quoted(admobTestDeviceIds))
            for (kind in adUnitKinds) {
                buildConfigField("String", "ADMOB_${kind}_ID", quoted(googleTestInlineId))
                buildConfigField("String", "YANDEX_${kind}_ID", quoted(yandexTestInlineId))
            }
        }
        release {
            if (hasAnyAdmobUnit && admobAppId.isBlank()) {
                throw GradleException("Release build has AdMob configured but ADMOB_APP_ID is blank. Please configure it in AdUnits.properties.")
            }
            require(!admobAppId.startsWith("ca-app-pub-3940256099942544") &&
                admobUnits.values.none { it.startsWith("ca-app-pub-3940256099942544") } &&
                yandexUnits.values.none { it.startsWith("demo-", ignoreCase = true) }) {
                "Release config must not contain provider sample IDs."
            }
            // Ads disabled. The SDK manifest receives an inert, correctly shaped placeholder,
            // not a live/test app ID. No explicit SDK initialization occurs for this build.
            manifestPlaceholders["admobAppId"] = admobAppId.ifBlank { "ca-app-pub-0000000000000000~0000000000" }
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
        localeFilters += listOf("en", "ru", "tg", "uz")
        // duel_lexicon_v1.json (4.1 MB) in shared/dist is superseded by duel_lexicon_v2.json on Android.
        ignoreAssetsPattern = "!.svn:!.git:!.ds_store:!*.scc:.*:<dir>_*:!CVS:!thumbs.db:!picasa.ini:!*~:!*duel_lexicon_v1.json"
    }

    bundle {
        language {
            enableSplit = false
        }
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
    // Firebase Cloud Messaging + App Check for online duels.
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.appcheck.playintegrity)
    debugImplementation(libs.firebase.appcheck.debug)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    // Runs the real search SQL against the bundled dictionary in plain JVM tests.
    testImplementation(libs.sqlite.jdbc)
    androidTestImplementation(libs.androidx.junit)
}
