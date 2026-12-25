import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
}

// Signing secrets stay out of the repository; without them the release build is simply unsigned.
val signing = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use(::load)
}

android {
    namespace = "app.plain"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = providers.gradleProperty("plain.applicationId").get()
        versionCode = providers.gradleProperty("plain.versionCode").get().toInt()
        versionName = providers.gradleProperty("plain.versionName").get()
        minSdk = 26
        // 37 needs more than a new number: Android then silences the sounds QuietService plays, as it has no
        // foreground service with while-in-use access. See "Background audio hardening" for Android 17.
        targetSdk = 36
    }

    androidResources {
        localeFilters += listOf("en", "es")
    }

    signingConfigs {
        if (signing.isNotEmpty()) create("release") {
            storeFile = file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }

    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true; buildConfig = true }

    testOptions.unitTests {
        isIncludeAndroidResources = true
        all {
            it.maxHeapSize = "1g"
            it.maxParallelForks = (Runtime.getRuntime().availableProcessors() / 3).coerceIn(1, 4)
            it.systemProperty("robolectric.graphicsMode", "NATIVE")
            it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
        }
    }

    lint {
        warningsAsErrors = false
        abortOnError = true
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.compose)
    implementation(libs.core.ktx)
    implementation(libs.profileinstaller)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)

    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.ui.test)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
}

// Plain promises that nothing can leave the phone. A library can quietly add permissions, so the
// finished manifest is compared with this list and anything new has to be added here on purpose.
val allowedPermissions = setOf(
    "android.permission.EXPAND_STATUS_BAR",
    "android.permission.REQUEST_DELETE_PACKAGES",
    "android.permission.VIBRATE",
    "android.permission.QUERY_ADVANCED_PROTECTION_MODE",
    "com.android.alarm.permission.SET_ALARM",
)

abstract class CheckPrivacy : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val manifest: RegularFileProperty

    @get:Input abstract val allowed: SetProperty<String>

    @TaskAction
    fun check() {
        val found = Regex("<uses-permission[^>]*android:name=\"([^\"]+)\"").findAll(manifest.get().asFile.readText())
            .map { it.groupValues[1] }.filterNot { it.endsWith(".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION") }.toSet()
        val extra = found - allowed.get()
        if (extra.isNotEmpty()) throw GradleException("Permissions nobody agreed to: $extra")
    }
}

androidComponents.onVariants { variant ->
    val name = variant.name.replaceFirstChar(Char::uppercase)
    val check = tasks.register<CheckPrivacy>("check${name}Privacy") {
        manifest.set(variant.artifacts.get(com.android.build.api.artifact.SingleArtifact.MERGED_MANIFEST))
        allowed.set(allowedPermissions)
    }
    tasks.matching { it.name == "assemble$name" || it.name == "bundle$name" }.configureEach { dependsOn(check) }
}
