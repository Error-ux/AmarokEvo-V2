import java.util.Base64
import java.util.zip.ZipFile

plugins {
  alias(libs.plugins.android.application)
}

// Automatically restore any unmodified base Amarok FOSS resources, drawables, or sources
// from the bundled archive if not yet unpacked on disk (e.g. fresh CI checkout or container reset),
// and ensure debug.keystore is decoded from debug.keystore.base64 if needed.
run {
  val fallbackDebugKeystoreB64 =
    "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"
  val debugKeystore = rootProject.file("debug.keystore")
  val debugKeystoreB64 = rootProject.file("debug.keystore.base64")
  if (!debugKeystore.exists()) {
    runCatching {
      val b64Source = if (debugKeystoreB64.exists()) debugKeystoreB64.readText() else fallbackDebugKeystoreB64
      val cleanB64 = b64Source.replace("\\s+".toRegex(), "")
      debugKeystore.writeBytes(Base64.getDecoder().decode(cleanB64))
    }
  }
  val removedRelPaths = setOf(
    "app/src/main/java/deltazero/amarok/receivers/DialerReceiver.java",
    "app/src/main/java/deltazero/amarok/utils/AppCenterUtil.java",
    "app/src/main/java/deltazero/amarok/utils/UpdateUtil.java",
    "app/src/main/java/deltazero/amarok/ui/CountdownConfirmDialog.java",
    "app/src/main/java/deltazero/amarok/ui/SetHideAppActivity.java",
    "app/src/main/java/deltazero/amarok/ui/SetHideFilesActivity.java",
    "app/src/main/java/deltazero/amarok/ui/StealthRulesActivity.java",
    "app/src/main/java/deltazero/amarok/ui/settings/SettingsActivity.java",
    "app/src/main/java/deltazero/amarok/ui/settings/AboutCategory.java",
    "app/src/main/java/deltazero/amarok/ui/settings/AppearanceCategory.java",
    "app/src/main/java/deltazero/amarok/ui/settings/BaseCategory.java",
    "app/src/main/java/deltazero/amarok/ui/settings/PrivacyCategory.java",
    "app/src/main/java/deltazero/amarok/ui/settings/QuickHideCategory.java",
    "app/src/main/java/deltazero/amarok/ui/settings/SchedulingCategory.java",
    "app/src/main/java/deltazero/amarok/ui/settings/UpdateCategory.java",
    "app/src/main/java/deltazero/amarok/ui/settings/WorkmodeCategory.java",
    "app/src/main/java/deltazero/amarok/ui/settings/XHideCategory.java",
    "app/src/main/res/layout/activity_hideapp.xml",
    "app/src/main/res/layout/activity_hidefiles.xml",
    "app/src/main/res/layout/activity_settings.xml",
    "app/src/main/res/layout/activity_stealth_rules.xml",
    "app/src/main/res/layout/dialog_stealth_rule_edit.xml",
    "app/src/main/res/mipmap-mdpi/ic_launcher_background.png",
    "app/src/main/res/mipmap-mdpi/ic_launcher_foreground.png",
    "app/src/main/res/mipmap-mdpi/ic_launcher_monochrome.png",
    "app/src/main/res/mipmap-hdpi/ic_launcher_background.png",
    "app/src/main/res/mipmap-hdpi/ic_launcher_foreground.png",
    "app/src/main/res/mipmap-hdpi/ic_launcher_monochrome.png",
    "app/src/main/res/mipmap-xhdpi/ic_launcher_background.png",
    "app/src/main/res/mipmap-xhdpi/ic_launcher_foreground.png",
    "app/src/main/res/mipmap-xhdpi/ic_launcher_monochrome.png",
    "app/src/main/res/mipmap-xxhdpi/ic_launcher_background.png",
    "app/src/main/res/mipmap-xxhdpi/ic_launcher_foreground.png",
    "app/src/main/res/mipmap-xxhdpi/ic_launcher_monochrome.png",
    "app/src/main/res/mipmap-xxxhdpi/ic_launcher_background.png",
    "app/src/main/res/mipmap-xxxhdpi/ic_launcher_foreground.png",
    "app/src/main/res/mipmap-xxxhdpi/ic_launcher_monochrome.png",
  )
  val archiveFile = rootProject.file("public/assets/aistudio/Amarok.zip_90e22967.txt")
  if (archiveFile.exists()) {
    ZipFile(archiveFile).use { zip ->
      val entries = zip.entries()
      while (entries.hasMoreElements()) {
        val entry = entries.nextElement()
        if (entry.isDirectory) continue
        val name = entry.name
        val relPath = when {
          name.startsWith("app/src/foss/java/") ->
            "app/src/main/java/" + name.removePrefix("app/src/foss/java/")
          name.startsWith("app/src/main/") -> name
          else -> null
        } ?: continue
        if (relPath in removedRelPaths) continue
        val destFile = rootProject.file(relPath)
        if (!destFile.exists()) {
          destFile.parentFile?.mkdirs()
          zip.getInputStream(entry).use { input ->
            destFile.outputStream().use { output -> input.copyTo(output) }
          }
        }
      }
    }
  }
}

android {
  namespace = "deltazero.amarok"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.amarok.vxkmpq"
    minSdk = 26
    targetSdk = 36
    versionCode = 200 + (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0)
    versionName = "0.10.2-foss"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    buildConfigField("String", "FLAVOR", "\"foss\"")

    ndk {
      abiFilters += listOf("arm64-v8a")
    }
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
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
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = false
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
  packaging {
    jniLibs {
      useLegacyPackaging = true
    }
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
      excludes += "META-INF/DEPENDENCIES"
      excludes += "META-INF/INDEX.LIST"
    }
  }
}

configurations.configureEach {
  exclude(group = "androidx.appcompat", module = "appcompat")
}

dependencies {
  // Core AndroidX & Material 3 (Java/XML)
  implementation("androidx.activity:activity:1.10.1")
  implementation("androidx.core:core:1.15.0")
  implementation("com.google.android.material:material:1.12.0")
  implementation("androidx.constraintlayout:constraintlayout:2.2.1")
  implementation("androidx.coordinatorlayout:coordinatorlayout:1.3.0")
  implementation("androidx.recyclerview:recyclerview:1.4.0")
  implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
  implementation("androidx.viewpager2:viewpager2:1.1.0")
  implementation("androidx.exifinterface:exifinterface:1.3.7")
  implementation("androidx.preference:preference:1.2.1")
  implementation("androidx.biometric:biometric:1.1.0")
  implementation("androidx.lifecycle:lifecycle-viewmodel:2.8.7")
  implementation("androidx.lifecycle:lifecycle-livedata:2.8.7")
  implementation("androidx.lifecycle:lifecycle-runtime:2.8.7")
  implementation("androidx.lifecycle:lifecycle-extensions:2.2.0")
  implementation("androidx.work:work-runtime:2.10.0")
  implementation("androidx.media:media:1.7.0")

  // Embedded mpvEx (marlboro-advance/mpvEx native libmpv engine) & network streaming
  implementation("io.github.marlboro-advance:mpv-android:1.0.0")
  implementation(libs.okhttp)
  implementation("commons-net:commons-net:3.11.1")
  implementation("com.hierynomus:smbj:0.13.0")

  // Amarok FOSS ecosystem dependencies (Shizuku, Dhizuku, LibSU, RikkaX, Xposed, Konfetti)
  implementation("com.github.topjohnwu.libsu:core:6.0.0")
  implementation("dev.rikka.shizuku:api:13.1.5")
  implementation("dev.rikka.shizuku:provider:13.1.5")
  implementation("io.github.iamr0s:Dhizuku-API:2.4")
  implementation("com.github.heruoxin.Delegated-Scopes-Manager:client:master-SNAPSHOT")
  implementation("com.github.kyuubiran:EzXHelper:2.2.1")
  implementation("com.github.takusemba:spotlight:2.0.5")
  implementation("com.github.skydoves:colorpickerview:2.3.0")
  implementation("com.jonathanfinerty.once:once:1.3.1")
  implementation("com.kizitonwose.calendar:view:2.9.0")
  implementation("dev.rikka.rikkax.material:material-preference:2.0.0")
  implementation("dev.rikka.rikkax.appcompat:appcompat:1.6.1")
  implementation("com.github.getActivity:XXPermissions:20.0")
  implementation("com.github.getActivity:EasyWindow:10.62")
  implementation("nl.dionsegijn:konfetti-xml:2.0.4")
  implementation("com.google.code.gson:gson:2.11.0")
  implementation("org.apache.maven:maven-artifact:3.9.9")
  compileOnly("com.github.deltazefiro:XposedBridge:main-SNAPSHOT")

  // Unit & Robolectric testing
  testImplementation(libs.junit)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.robolectric)
}

tasks.matching { it.name.startsWith("process") && it.name.contains("Manifest") }.configureEach {
  doLast {
    outputs.files.forEach { out ->
      out.walkTopDown()
        .filter { it.isFile && it.name == "AndroidManifest.xml" }
        .forEach { manifestFile ->
          val original = manifestFile.readText()
          val cleaned = original.replace(Regex("""\s+package="is\.xyz\.mpv""""), "")
          if (cleaned != original) {
            manifestFile.writeText(cleaned)
          }
        }
    }
  }
}

tasks.register<Copy>("assembleFossDebug") {
  dependsOn("assembleDebug")
  from(layout.buildDirectory.dir("outputs/apk/debug"))
  include("*.apk")
  into(layout.buildDirectory.dir("outputs/apk/foss/debug"))
}

tasks.register<Copy>("assembleFossRelease") {
  dependsOn("assembleRelease")
  from(layout.buildDirectory.dir("outputs/apk/release"))
  include("*.apk")
  into(layout.buildDirectory.dir("outputs/apk/foss/release"))
}
