import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val signingPropertiesFile = rootProject.file("signing.properties")
val signingProperties = Properties().apply {
    if (signingPropertiesFile.exists()) {
        signingPropertiesFile.inputStream().use { load(it) }
    }
}

val appVersionCode = (project.findProperty("APP_VERSION_CODE") as? String)?.toIntOrNull() ?: 1
val appVersionName = (project.findProperty("APP_VERSION_NAME") as? String)?.takeIf { it.isNotBlank() } ?: "1.0.0"

android {
    namespace = "com.frito.music"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.fritomusic.app"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    base {
        archivesName.set("FritoMusic-v$appVersionName")
    }

    signingConfigs {
        val storeFilePath = signingProperties.getProperty("storeFile")?.takeIf { it.isNotBlank() }
        val resolvedStoreFile = storeFilePath?.let { rootProject.file(it) }?.takeIf { it.exists() }
        val storePasswordVal = signingProperties.getProperty("storePassword")?.takeIf { it.isNotBlank() }
        val keyAliasVal = signingProperties.getProperty("keyAlias")?.takeIf { it.isNotBlank() }
        val keyPasswordVal = signingProperties.getProperty("keyPassword")?.takeIf { it.isNotBlank() }
        if (resolvedStoreFile != null && storePasswordVal != null && keyAliasVal != null && keyPasswordVal != null) {
            create("release") {
                storeFile = resolvedStoreFile
                storePassword = storePasswordVal
                keyAlias = keyAliasVal
                keyPassword = keyPasswordVal
            }
        }
    }

    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugaring)
    implementation(project(":innertube"))
    implementation(libs.ktor.client.core)
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.lifecycle:lifecycle-process:2.7.0")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.7.0")
    implementation("androidx.palette:palette-ktx:1.0.0")
    implementation(platform("androidx.compose:compose-bom:2024.02.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Media3 (ExoPlayer)
    implementation("androidx.media3:media3-exoplayer:1.2.1")
    implementation("androidx.media3:media3-session:1.2.1")
    implementation("androidx.media3:media3-ui:1.2.1")
    // OkHttp para el reproductor: aplica el perfil de cliente (UA/Origin/Referer)
    // a cada petición de stream vía interceptor (DefaultHttpDataSource de
    // media3 1.2.1 ignora los headers del DataSpec)
    implementation("androidx.media3:media3-datasource-okhttp:1.2.1")

    // Coil para imágenes
    implementation("io.coil-kt:coil-compose:2.5.0")

    // kotlinx.serialization for JSON parsing
    implementation(libs.kotlinx.serialization.json)

    // WorkManager para descargas en background
    implementation("androidx.work:work-runtime-ktx:2.9.0")

    // Room Database (playlists locales, caché online, deduplicación de descargas, fotos de artistas, letras)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // In-app updates de Google Play (consulta de version publicada en la tienda)
    implementation("com.google.android.play:app-update:2.1.0")

    // Descifrado de firma / n-param del player de YouTube (reemplaza al parser de NewPipe)
    // Se usa el artefacto JVM (Kotlin puro, sin Android) para no exigir compileSdk 37.
    implementation("com.github.MetrolistGroup.quackjs:quackjs-jvm:0.1.4")

    // Testing
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.5.1")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.02.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

gradle.taskGraph.whenReady {
    val bundlingRelease = allTasks.any { it.path.endsWith(":bundleRelease") || it.name == "bundleRelease" }
    if (bundlingRelease && android.signingConfigs.findByName("release") == null) {
        throw org.gradle.api.GradleException(
            "Falta configuracion de firma release (signing.properties y keystore). No se puede generar un .aab para Play Store firmado en modo debug."
        )
    }
}
