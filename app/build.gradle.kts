plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
}

android {
  namespace = "com.droidhost.babymonitor"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.teslawizards.babymonitor"
    minSdk = 26
    targetSdk = 35
    versionCode = 1
    versionName = "1.0.0"
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  buildFeatures {
    compose = true
    aidl = false
    buildConfig = false
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }

  lint {
    disable += "ExpiredTargetSdkVersion"
  }
}

kotlin {
  jvmToolchain(17)
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)

  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation("androidx.lifecycle:lifecycle-process:2.10.0")
  implementation("androidx.fragment:fragment-ktx:1.8.6")
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation("androidx.compose.material:material-icons-extended")

  // Native Android BiometricPrompt + Hardware Keystore protection
  implementation("androidx.biometric:biometric:1.1.0")

  // HTTPS / WSS + HTTP networking
  implementation("com.squareup.okhttp3:okhttp:4.12.0")

  // QR Pairing Scanner (CameraX + offline ZXing)
  implementation("androidx.camera:camera-camera2:1.4.2")
  implementation("androidx.camera:camera-lifecycle:1.4.2")
  implementation("androidx.camera:camera-view:1.4.2")
  implementation("com.google.zxing:core:3.5.3")

  testImplementation(libs.junit)
  testImplementation("org.json:json:20240303")
  debugImplementation(libs.androidx.compose.ui.tooling)
}
