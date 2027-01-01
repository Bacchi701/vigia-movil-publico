import com.android.build.api.artifact.SingleArtifact

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.vigiamovil"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.vigiamovil"
        minSdk = 34
        targetSdk = 36
        versionCode = 6
        versionName = "0.3.1"
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // Uso personal: se firma con la clave de depuración del PC que compila (no depurable).
            signingConfig = signingConfigs.getByName("debug")
            // Solo arm64: sin librerías nativas de otros procesadores.
            ndk { abiFilters += "arm64-v8a" }
        }
        // Como la de uso, pero se instala al lado y sin historial: para probar sin la clave de firma de la de uso.
        create("prueba") {
            initWith(getByName("release"))
            applicationIdSuffix = ".prueba"
            versionNameSuffix = "-prueba"
            matchingFallbacks += "release"
        }
    }

    // La app está solo en español: fuera los textos de las librerías en otros idiomas.
    androidResources { localeFilters += "es" }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        aidl = true
        compose = true
    }

    packaging {
        resources.excludes += listOf(
            "/META-INF/{AL2.0,LGPL2.1}",
            "/META-INF/**/LICENSE.txt",
            "/META-INF/*.version",
            "/kotlin/**",
            "/DebugProbesKt.bin",
        )
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

/**
 * Garantía de privacidad: la compilación falla si algún manifiesto añade el permiso de internet. El
 * manifiesto final pasa por esta tarea, así que no hay forma de empaquetar o instalar sin revisarlo.
 */
abstract class CheckNoInternet : DefaultTask() {
    @get:InputFile
    abstract val mergedManifest: RegularFileProperty

    @get:OutputFile
    abstract val checkedManifest: RegularFileProperty

    @TaskAction
    fun run() {
        val manifest = mergedManifest.get().asFile
        check(!manifest.readText().contains("android.permission.INTERNET")) {
            "El manifiesto final pide INTERNET y Vigía no debe tenerlo."
        }
        manifest.copyTo(checkedManifest.get().asFile, overwrite = true)
    }
}

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar { it.uppercase() }
        val check = tasks.register<CheckNoInternet>("check${name}NoInternet")
        variant.artifacts.use(check)
            .wiredWithFiles(CheckNoInternet::mergedManifest, CheckNoInternet::checkedManifest)
            .toTransform(SingleArtifact.MERGED_MANIFEST)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
