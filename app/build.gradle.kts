import java.security.KeyStore
import java.security.MessageDigest

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
}

android {
  namespace = "com.xrotune.app"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.xrotune.app"
    minSdk = 24
    targetSdk = 36
    versionCode = 18
    versionName = "1.0.17"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Release signing. The key is never rotated: an APK signed with a different key cannot
  // install over an existing copy, so every build must use this one keystore.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      signingConfig = signingConfigs.getByName("debugConfig")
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
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
}

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation("androidx.documentfile:documentfile:1.0.1")
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  implementation("androidx.media3:media3-exoplayer:1.5.1")
  implementation("androidx.media3:media3-session:1.5.1")
  implementation("androidx.media3:media3-ui:1.5.1")
  implementation("androidx.work:work-runtime-ktx:2.10.0")
  implementation(libs.converter.moshi)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.logging.interceptor)
  implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  implementation(libs.retrofit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  "ksp"(libs.moshi.kotlin.codegen)
}

/**
 * Pinned upload certificate (CN=XroTune Build). The release build fails when the keystore
 * in use does not match, because shipping a differently signed APK silently breaks
 * in-place updates for every installed user.
 */
val uploadCertSha256 = "0EE1BBB6FBE5965A2F4181D9AAA9A633ECAA2758DA2C6DAAC7767DCD93CBAD4E"

// Runs while the build is configured, and only when a release build is requested, so
// debug builds on machines without the upload key still work. Shipping an APK signed
// with a different key would silently break in-place updates for every installed user.
if (gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) }) {
  val config = android.signingConfigs.getByName("release")
  val store = config.storeFile ?: error("No release keystore configured (KEYSTORE_PATH)")
  check(store.exists()) { "Release keystore not found: ${store.absolutePath}" }

  val keyStore = KeyStore.getInstance(store, (config.storePassword ?: "").toCharArray())
  val cert = keyStore.getCertificate(config.keyAlias)
    ?: error("Alias '${config.keyAlias}' missing from ${store.name}")

  val actual = MessageDigest.getInstance("SHA-256")
    .digest(cert.encoded)
    .joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0').uppercase() }

  check(actual == uploadCertSha256) {
    "Release keystore is not the XroTune upload key.\n" +
      "  expected: $uploadCertSha256\n" +
      "  actual:   $actual\n" +
      "Shipping this APK would break in-place updates."
  }
  logger.lifecycle("Release keystore verified: $actual")
}
