import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Your own signing key, so every new APK installs over the last one and keeps your setup.
// It's never in the repo. GitHub Actions gets it from the MISCHIEF_KEYSTORE_* secrets; a
// build on your own computer reads signing.properties next to settings.gradle.kts
// (gitignored). With neither, builds use the machine's throwaway debug key: fine for
// trying things, but such an APK won't install over one signed with your key.
val signingProps = Properties().apply {
    rootProject.file("signing.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun signingValue(env: String, prop: String): String? =
    System.getenv(env)?.takeIf { it.isNotBlank() } ?: signingProps.getProperty(prop)?.takeIf { it.isNotBlank() }
val keystoreFile = signingValue("MISCHIEF_KEYSTORE_FILE", "storeFile")?.let { rootProject.file(it) }?.takeIf { it.exists() }

// Every commit bumps the version, so the in-app updater (and Android) can tell a newer
// build from an older one. The same commit gives the same number on any machine.
val commitCount: Int = runCatching {
    providers.exec { commandLine("git", "rev-list", "--count", "HEAD") }
        .standardOutput.asText.get().trim().toInt()
}.getOrDefault(1)

// Where the in-app updater looks for new versions: this repository's GitHub releases.
val updateRepo: String = System.getenv("GITHUB_REPOSITORY")?.takeIf { it.isNotBlank() } ?: "PR777x/Mischief-playground"

android {
    namespace = "com.mischief.launcher"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mischief.launcher"
        minSdk = 26
        targetSdk = 35
        versionCode = commitCount
        versionName = "0.3.$commitCount"
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")
    }

    signingConfigs {
        if (keystoreFile != null) {
            create("mischief") {
                storeFile = keystoreFile
                storePassword = signingValue("MISCHIEF_KEYSTORE_PASSWORD", "storePassword")
                keyAlias = signingValue("MISCHIEF_KEY_ALIAS", "keyAlias") ?: "mischief"
                keyPassword = signingValue("MISCHIEF_KEY_PASSWORD", "keyPassword") ?: storePassword
            }
        }
    }

    buildTypes {
        val signing = signingConfigs.findByName("mischief") ?: signingConfigs.getByName("debug")
        debug {
            signingConfig = signing
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signing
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
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
