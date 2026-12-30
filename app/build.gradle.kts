import java.io.File
import java.util.Properties

plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }

// 서명 키는 저장소 밖에 둔다: SIGNING_DIR=/경로 gradle :app:assembleRelease
val signingDir = File(System.getenv("SIGNING_DIR") ?: rootProject.file("signing").path)
val signing = Properties().apply {
    val f = File(signingDir, "signing.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "kr.sangil.hike"
    compileSdk = 35
    defaultConfig {
        applicationId = "kr.undongsucheop.app"
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        targetSdk = 35
        versionCode = (project.findProperty("testCode") as String?)?.toInt() ?: 2
        versionName = "1.1.0"
        buildConfigField("String", "UPDATE_URL", "\"${project.findProperty("updateUrl") ?: "https://raw.githubusercontent.com/policegogo13-maker/workout/download/"}\"")
    }
    buildFeatures { buildConfig = true }
    signingConfigs {
        if (signing.isNotEmpty()) create("release") {
            storeFile = File(signingDir, "release.jks")
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("storePassword")
        }
    }
    buildTypes { release { signingConfig = signingConfigs.findByName("release") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("net.sf.kxml:kxml2:2.3.0")
}
