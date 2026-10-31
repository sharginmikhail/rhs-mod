import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Personal release key; keystore.properties and rhsmy.jks live next to settings.gradle.kts.
val keystore =
    Properties().apply {
      rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
    }

// The Gemini API key (gemini_api_key) sits in local.properties, outside the sources.
val local =
    Properties().apply {
      rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
    }

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.jetbrains.kotlin.android)
  alias(libs.plugins.compose.compiler)
}

android {
  namespace = "com.mshar.rhstv"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.mshar.rhstv"
    minSdk = 26
    targetSdk = 36
    versionCode = 10000
    versionName = "1.0.0"
    // Empty turns the phrase interpreter off; the app then searches as before.
    buildConfigField("String", "GEMINI_KEY", "\"${local.getProperty("gemini_api_key", "")}\"")
  }

  signingConfigs {
    if (keystore.isNotEmpty()) {
      create("release") {
        storeFile = rootProject.file(keystore.getProperty("storeFile"))
        storePassword = keystore.getProperty("storePassword")
        keyAlias = keystore.getProperty("keyAlias")
        keyPassword = keystore.getProperty("keyPassword")
      }
    }
  }

  buildFeatures {
    compose = true
    buildConfig = true
  }

  buildTypes {
    // Debug builds carry the same key, so they install over the release build and keep the login.
    debug { signingConfigs.findByName("release")?.let { signingConfig = it } }
    release {
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
      signingConfigs.findByName("release")?.let { signingConfig = it }
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }

dependencies {
  implementation(libs.okhttp)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.zxing.core)
  implementation(libs.coil.compose)
  implementation(libs.coil.network.okhttp)

  implementation(libs.media3.exoplayer)
  implementation(libs.media3.exoplayer.dash)
  implementation(libs.media3.exoplayer.hls)
  implementation(libs.media3.ui)

  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.material3)
  implementation(libs.androidx.ui)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.tvprovider)

  testImplementation(libs.junit)
  testImplementation(libs.json)
}
