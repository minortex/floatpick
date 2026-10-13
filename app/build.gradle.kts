import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// ---------------------------------------------------------------------------
// Release 签名
//
// 把仓库根目录的 keystore.properties.template 复制成 keystore.properties，
// 填好下面 4 个字段即可。keystore.properties 已在 .gitignore 里，不会被提交。
// 没填 / 文件不存在时，release 仍然能构建（只是不签名）。
// ---------------------------------------------------------------------------
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

fun keystoreProp(key: String): String? =
    keystoreProperties.getProperty(key)?.takeIf { it.isNotBlank() && it != "CHANGE_ME" }

val releaseStoreFile: File? = keystoreProp("storeFile")?.let { raw ->
    val expanded = raw.replaceFirst("~", System.getProperty("user.home"))
    rootProject.file(expanded)
}

val hasReleaseSigning = releaseStoreFile?.exists() == true &&
    keystoreProp("storePassword") != null &&
    keystoreProp("keyAlias") != null &&
    keystoreProp("keyPassword") != null

fun runGit(vararg args: String): String? = try {
    val process = ProcessBuilder(listOf("git") + args)
        .directory(rootProject.projectDir)
        .redirectErrorStream(true)
        .start()
    val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
    if (process.waitFor() == 0) output.takeIf { it.isNotEmpty() } else null
} catch (_: Exception) {
    null
}

val gitCommitCount = runGit("rev-list", "--count", "HEAD")?.toIntOrNull()
val gitShortSha = runGit("rev-parse", "--short=7", "HEAD")
val gitVersionName = runGit("describe", "--long", "--tags", "--abbrev=7")
    ?.removePrefix("v")
    ?.replace(Regex("([^-]*-g)")) { match -> "r${match.value}" }
    ?.replace("-", ".")
val appVersionName = providers.gradleProperty("versionName").orNull?.takeIf { it.isNotBlank() }
    ?: gitVersionName
    ?: gitCommitCount?.let { "r$it.g${gitShortSha ?: "unknown"}" }
    ?: "0.2"
val appVersionCode = providers.gradleProperty("versionCode").orNull?.toIntOrNull()
    ?: gitCommitCount
    ?: 2

// Hexagon HTP architectures we ship as separate APK flavors.
// Each flavor bundles exactly one libQnnHtpVxx{Stub,Skel}.so plus a context
// binary compiled for that arch, so the runtime never has to pick between them.
val htpArchs = listOf("v68", "v69", "v73", "v75", "v79", "v81")

android {
    namespace = "io.github.minortex.floatpick"
    compileSdk = 36
    ndkVersion = "27.0.12077973"

    defaultConfig {
        applicationId = "io.github.minortex.floatpick"
        minSdk = 24
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName

        ndk {
            abiFilters += "arm64-v8a"
        }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        externalNativeBuild {
            cmake {
                cppFlags += "-std=c++17"
            }
        }
    }

    // One APK per Hexagon arch. Same applicationId so any flavor can update any
    // other; the file name + BuildConfig.HTP_ARCH tell the user which to install.
    flavorDimensions += "htp"
    productFlavors {
        for (arch in htpArchs) {
            create(arch) {
                dimension = "htp"
                buildConfigField("String", "HTP_ARCH", "\"$arch\"")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    androidResources {
        noCompress += "bin"
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols.add("**/*.so")
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = keystoreProp("storePassword")
                keyAlias = keystoreProp("keyAlias")
                keyPassword = keystoreProp("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

androidComponents {
    onVariants { variant ->
        val arch = variant.flavorName ?: return@onVariants
        if (arch.isNotEmpty()) {
            val excludes = mutableListOf(
                // Not needed at inference time, and libQnnHtpPrepare.so alone is ~86MB.
                "**/libQnnHtpPrepare.so",
                "**/libQnnDsp*.so",
                "**/libQnnGpu.so",
            )
            for (other in htpArchs) {
                if (other == arch) continue
                val suffix = other.removePrefix("v")
                excludes += "**/libQnnHtpV${suffix}Stub.so"
                excludes += "**/libQnnHtpV${suffix}Skel.so"
            }
            variant.packaging.jniLibs.excludes.addAll(excludes)
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.06.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.core:core-ktx:1.16.0")

    // Official QNN runtime AAR: libQnnHtp/libQnnSystem + V68..V81 Stub/Skel.
    implementation("com.qualcomm.qti:qnn-runtime:2.47.0")

    debugImplementation("androidx.compose.ui:ui-tooling")

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
}
