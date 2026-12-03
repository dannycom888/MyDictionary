import java.util.Properties

/**
 * Release signing: same shared keystore as MyLRC Auto / MySing / My Notepad /
 * My Reading, via the gitignored `keystore.properties` at the project root
 * (storeFile / storePassword / keyAlias / keyPassword), or the
 * BL_KEYSTORE_* environment variables. Without either, release
 * builds stay unsigned.
 */
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun signingValue(propertyKey: String, environmentKey: String): String? =
    keystoreProperties.getProperty(propertyKey)?.takeIf { it.isNotBlank() }
        ?: System.getenv(environmentKey)?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingValue("storeFile", "BL_KEYSTORE_FILE")
val releaseStorePassword = signingValue("storePassword", "BL_KEYSTORE_PASSWORD")
val releaseKeyAlias = signingValue("keyAlias", "BL_KEY_ALIAS")
val releaseKeyPassword = signingValue("keyPassword", "BL_KEY_PASSWORD")
val canSignRelease = listOf(
    releaseStoreFile, releaseStorePassword, releaseKeyAlias, releaseKeyPassword,
).all { it != null } && file(releaseStoreFile!!).exists()

plugins {
    // AGP 9 has built-in Kotlin support; no separate kotlin-android plugin.
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.dannycom888.mydictionary"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.dannycom888.mydictionary"
        minSdk = 26
        targetSdk = 36
        versionCode = 8
        versionName = "1.0.7"
    }

    if (canSignRelease) {
        signingConfigs {
            create("release") {
                storeFile = file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        release {
            if (canSignRelease) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        jvmToolchain(17)
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(libs.documentfile)
    testImplementation(libs.junit)
}

// Unit tests run against the user's REAL Longman sample when present
// (system property mdx.sample.path); otherwise those tests self-skip
// via JUnit Assume. Nothing in the APK depends on the sample.
tasks.withType<Test>().configureEach {
    systemProperty(
        "mdx.sample.path",
        System.getenv("MDX_SAMPLE_PATH")
            ?: "/home/hatch/workspace/user/files/Longman_Language_Activator_82_hfoi.MDX",
    )
    systemProperty(
        "oxford.sample.dir",
        System.getenv("OXFORD_SAMPLE_DIR")
            ?: "/home/hatch/workspace/my-dictionary/downloads/oxford-all-in-one-ogg",
    )
}
