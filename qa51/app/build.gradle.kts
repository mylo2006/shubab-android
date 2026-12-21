plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
val dotHomePreview = providers.gradleProperty("shubabHomePreview").orNull == "true"
val dotReview = providers.gradleProperty("shubabDotReview").orNull == "true"
// The Work review signing key is not part of the handoff. Use a separate app ID
// for the Dot review rather than making the existing installation's signature invalid.
val dotHandoff = providers.gradleProperty("shubabDotHandoff").orNull == "true"
val diagBothAbis = providers.gradleProperty("shubabDiagBothAbis").orNull == "true"
val dotEmulator = providers.gradleProperty("shubabDotEmulator").orNull == "true"
val dotIsolated = providers.gradleProperty("shubabDotIsolated").orNull == "true"
require(!dotIsolated || dotHandoff) { "Isolated install is limited to the handoff review build." }
val dotIntegratedQa = providers.gradleProperty("shubabDotIntegratedQa").orNull == "true"
require(!dotIntegratedQa || dotIsolated) { "Integrated QA requires an isolated review install." }
val voclibTrial = providers.gradleProperty("shubabVoclibTrial").orNull == "true"
require(!voclibTrial || dotIntegratedQa) { "Voclib experiment must remain a separate integrated QA install." }
val envelopeTrial = providers.gradleProperty("shubabEnvelopeTrial").orNull == "true"
val qa61Standalone = providers.gradleProperty("shubabQa61Standalone").orNull == "true"
require(!qa61Standalone || envelopeTrial) { "QA61 standalone requires the integrated envelope pilot." }
require(!envelopeTrial || voclibTrial) { "Envelope pilot requires the isolated voclib trial." }
val dotReviewSuffix = when { qa61Standalone -> ".ai31exportqa61test"; envelopeTrial -> ".ai31guideqa57"; voclibTrial -> ".work181voclibqa43"; dotIntegratedQa -> ".work181followqa42"; dotIsolated -> ".work181reverbqa"; else -> ".work181" }
val dotReviewLabel = when { qa61Standalone -> "SHUBAB QA61 별도 테스트"; envelopeTrial -> "SHUBAB AI 3.1 내보내기 QA61"; voclibTrial -> "SHUBAB 보코더 QA43"; dotIntegratedQa -> "SHUBAB 통합 테스트"; dotIsolated -> "SHUBAB 리버브 테스트"; else -> "SHUBAB Work 1.8.1" }
val dotReviewVersionSuffix = when { qa61Standalone -> "-AI3.1-export-qa61-standalone"; envelopeTrial -> "-AI3.1-export-qa61"; voclibTrial -> "-voclib-qa43"; dotIntegratedQa -> "-follow-qa42"; dotIsolated -> "-reverb-qa40"; else -> "-dot-review" }


android {
    namespace = "com.shubab.app"
    compileSdk = 35
    buildToolsVersion = "35.0.0"
    defaultConfig {
        applicationId = "com.shubab.app.v1"
        minSdk = 26
        targetSdk = 35
        testInstrumentationRunner = "com.shubab.app.StudioDeviceSmoke"
        versionCode = when { envelopeTrial -> 61; voclibTrial -> 43; dotIntegratedQa -> 42; dotIsolated -> 40; dotHandoff -> 36; else -> 25 }
        versionName = if (dotHandoff) "1.8.1" else "1.7.0"
        manifestPlaceholders["shubabLabel"] = "SHUBAB 1.7.0"
        buildConfigField("boolean", "VOCLIB_TRIAL", voclibTrial.toString())
        buildConfigField("boolean", "VOCLIB_ENVELOPE_TRIAL", envelopeTrial.toString())
    }
    signingConfigs.getByName("debug") {
        val configuredStore = providers.environmentVariable("SHUBAB_KEYSTORE").orNull
        if (configuredStore != null) {
            storeFile = file(configuredStore)
            storePassword = providers.environmentVariable("SHUBAB_STORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("SHUBAB_KEY_ALIAS").get()
            keyPassword = providers.environmentVariable("SHUBAB_KEY_PASSWORD").get()
        }
    }
    buildTypes {
        getByName("debug") {
            if (envelopeTrial && !dotEmulator) ndk { abiFilters += "arm64-v8a" }
            if (dotEmulator) ndk { abiFilters += "x86_64" }
            if (dotHandoff) {
                applicationIdSuffix = dotReviewSuffix
                versionNameSuffix = dotReviewVersionSuffix
                manifestPlaceholders["shubabLabel"] = dotReviewLabel
            } else if (dotHomePreview) {
                applicationIdSuffix = ".dotlook"
                versionNameSuffix = "-dot-home-review"
                manifestPlaceholders["shubabLabel"] = "SHUBAB DOT 새 홈"
            } else if (dotReview) {
                applicationIdSuffix = ".dotreview"
                versionNameSuffix = "-dot-review"
                manifestPlaceholders["shubabLabel"] = "SHUBAB DOT 검수"
            } else if (providers.gradleProperty("shubabReview").orNull == "true") {
                applicationIdSuffix = ".mix170"
                versionNameSuffix = "-review"
            }
        }
        getByName("release") {
            if (dotHandoff) {
                ndk { abiFilters += "arm64-v8a"; if(diagBothAbis)abiFilters += "x86_64" }
                isMinifyEnabled = true
                proguardFiles(getDefaultProguardFile("proguard-android.txt"), "dot-review-rules.pro")
                applicationIdSuffix = dotReviewSuffix
                versionNameSuffix = dotReviewVersionSuffix
                manifestPlaceholders["shubabLabel"] = dotReviewLabel
                // Standalone QA61 is a separate package; use the runner debug signing key for testing only.
                // An in-place update must still use the original review key.
                if (qa61Standalone || providers.environmentVariable("SHUBAB_KEYSTORE").isPresent) {
                    signingConfig = signingConfigs.getByName("debug")
                }
            } else if (providers.gradleProperty("shubabReview").orNull == "true") {
                applicationIdSuffix = ".mix170"
                versionNameSuffix = "-review"
                signingConfig = signingConfigs.getByName("debug")
            } else if (providers.environmentVariable("SHUBAB_KEYSTORE").isPresent) {
                signingConfig = signingConfigs.getByName("debug")
            }
        }
    }
    if (dotHandoff) packaging { jniLibs.useLegacyPackaging = true }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation("de.sciss:jump3r:1.0.5")
    implementation("com.tianscar.javasound:jaad:0.9.4")
    implementation("org.jflac:jflac-codec:1.5.2")
    implementation("com.github.wendykierp:JTransforms:3.1")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.22.0")
    testImplementation("junit:junit:4.13.2")
    testRuntimeOnly("com.microsoft.onnxruntime:onnxruntime:1.22.0")
    testImplementation("org.json:json:20240303")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
}

tasks.withType<Test>().configureEach {
    maxHeapSize = "64m"
}
