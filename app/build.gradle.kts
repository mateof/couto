plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

fun buildValue(propertyKey: String, envKey: String): String? =
    providers.gradleProperty(propertyKey).orElse(providers.environmentVariable(envKey)).orNull

val appVersionName = buildValue("versionName", "VERSION_NAME") ?: "0.0.0-dev"
val appVersionCode = buildValue("versionCode", "VERSION_CODE")?.toInt() ?: 1

val keystorePath = System.getenv("KEYSTORE_FILE")

android {
    namespace = "io.github.mateof.couto"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.mateof.couto"
        minSdk = 30
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
    }

    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            if (keystorePath != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

tasks.withType<Test>().configureEach {
    val temporaryFiles = layout.buildDirectory.dir("test-temp/$name").get().asFile
    systemProperty("java.io.tmpdir", temporaryFiles.path)
    doFirst {
        temporaryFiles.deleteRecursively()
        temporaryFiles.mkdirs()
    }
    doLast { temporaryFiles.deleteRecursively() }
}

dependencies {
    implementation(project(":engine"))

    implementation(libs.core.ktx)
    implementation(libs.activity.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)

    implementation(libs.camera.camera2)
    implementation(libs.camera.view)
    implementation(libs.zxing.core)

    testImplementation(libs.junit)
    testImplementation(libs.json)
}
