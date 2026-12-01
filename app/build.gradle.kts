import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import java.io.FileNotFoundException
import java.util.Properties

plugins {
    id("com.android.application")
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "com.mobiledevpro.apptemplate.compose"
    compileSdk {
        version = release(libs.versions.sdk.compile.asProvider().get().toInt()) {
            minorApiLevel = libs.versions.sdk.compile.minor.get().toInt()
        }
    }

    defaultConfig {
        applicationId = "com.mobiledevpro"
        minSdk = libs.versions.sdk.min.get().toInt()
        targetSdk = libs.versions.sdk.target.get().toInt()
        versionCode = libs.versions.app.version.code.get().toInt()
        versionName = libs.versions.app.version.name.get()

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        val keystoreProperties = Properties()
        try {
            keystoreProperties.load(File(rootDir, "keystore.properties").inputStream())

            create("release") {
                storeFile = file("release.jks")
                storePassword = keystoreProperties["KSTOREPWD"] as String
                keyAlias = keystoreProperties["KEYSTORE_ALIAS"] as String
                keyPassword = keystoreProperties["KEYPWD"] as String
            }
        } catch (_: FileNotFoundException) {
            println("Warning: keystore.properties file not found.")
        }

        val ciStoreFile = System.getenv("ANDROID_KEYSTORE_PATH")
        val ciStorePassword = System.getenv("ANDROID_STORE_PASSWORD")
        val ciKeyAlias = System.getenv("ANDROID_KEY_ALIAS")
        val ciKeyPassword = System.getenv("ANDROID_KEY_PASSWORD")
        if (!ciStoreFile.isNullOrBlank() && !ciStorePassword.isNullOrBlank() && !ciKeyAlias.isNullOrBlank() && !ciKeyPassword.isNullOrBlank()) {
            create("ciRelease") {
                storeFile = file(ciStoreFile)
                storePassword = ciStorePassword
                keyAlias = ciKeyAlias
                keyPassword = ciKeyPassword
            }
        }
    }

    buildTypes {
        getByName("debug") {
            isDebuggable = true
        }

        getByName("release") {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = try {
                if (!System.getenv("ANDROID_KEYSTORE_PATH").isNullOrBlank()) {
                    signingConfigs.getByName("ciRelease")
                } else {
                    signingConfigs.getByName("release")
                }
            } catch (_: UnknownDomainObjectException) {
                null
            }
        }
    }

    flavorDimensions += listOf("default")

    productFlavors {
        create("production") {
            dimension = "default"
            applicationIdSuffix = ".folioscan.app"
        }

        create("dev") {
            dimension = "default"
            applicationIdSuffix = ".folioscan.dev"
            isDefault = true
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes.add("/META-INF/{AL2.0,LGPL2.1}")
    }
}

kotlin {
    jvmToolchain(libs.versions.jdkVersion.get().toInt())
}

dependencies {
    implementation(libs.androidx.core.ktx)
    coreLibraryDesugaring(libs.desugaring)
    implementation(libs.bundles.lifecycle)

    implementation(projects.core.navigation)
    implementation(projects.core.analytics)
    implementation(projects.core.database)
    implementation(projects.feature.main)

    testImplementation(libs.bundles.test.common)
}

abstract class RenameBundleTask : DefaultTask() {
    @get:Input
    abstract val variantsData: ListProperty<Map<String, String>>

    @get:Internal
    abstract val buildDirectory: DirectoryProperty

    @TaskAction
    fun taskAction() {
        val bDir = buildDirectory.get().asFile
        val dataList = variantsData.get()

        dataList.forEach { info ->
            val variantName = info["variantName"] ?: return@forEach
            val bundleDir = File(bDir, "outputs/bundle/$variantName")

            if (bundleDir.exists()) {
                val aabFile = bundleDir.listFiles { _, name -> name.endsWith(".aab") }
                    ?.find { it.name.startsWith("app-") }

                if (aabFile != null) {
                    val flavorName = info["flavorName"] ?: ""
                    val buildType = info["buildType"] ?: ""
                    val versionName = info["versionName"] ?: ""
                    val versionCode = info["versionCode"] ?: ""
                    val applicationId = info["applicationId"] ?: ""

                    val newFileName =
                        "$applicationId-v$versionName-build$versionCode${if (flavorName.isNotEmpty()) "-$flavorName" else ""}-$buildType.aab"
                            .replace("--", "-")

                    val targetFile = File(bundleDir, newFileName)
                    if (targetFile.exists()) targetFile.delete()
                    if (aabFile.renameTo(targetFile)) {
                        logger.lifecycle("Successfully renamed ${aabFile.name} to $newFileName")
                    }
                }
            }
        }
    }
}

val renameBundle = tasks.register<RenameBundleTask>("renameBundle") {
    buildDirectory.set(layout.buildDirectory)
}

val androidComponents = extensions.findByType<ApplicationAndroidComponentsExtension>()

androidComponents?.onVariants { variant ->
    val appId = variant.applicationId.get()
    val variantName = variant.name
    val buildType = variant.buildType
    val flavorName = variant.flavorName ?: ""

    variant.outputs.forEach { output ->
        renameBundle.configure {
            variantsData.add(
                mapOf(
                    "variantName" to variantName,
                    "applicationId" to appId,
                    "versionName" to output.versionName.get(),
                    "versionCode" to output.versionCode.get().toString(),
                    "buildType" to (buildType ?: ""),
                    "flavorName" to flavorName
                )
            )
        }
    }
}

tasks.matching { task ->
    task.name.startsWith("bundle") && task.name.contains("Release", ignoreCase = true)
}.configureEach {
    finalizedBy(renameBundle)
}
