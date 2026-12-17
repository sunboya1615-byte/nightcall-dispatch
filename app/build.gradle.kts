plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// CI(GitHub Actions)에서 태그 기반으로 버전을 넣어줌. 로컬 빌드는 기본값 사용.
val ciVersionName: String = System.getenv("VERSION_NAME") ?: "1.0.0"
val ciVersionCode: Int = (System.getenv("VERSION_CODE") ?: "1").toInt()
val updateRepo: String = (project.findProperty("updateRepo") as String?) ?: ""

android {
    namespace = "com.nightcall.dispatch"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.nightcall.dispatch"
        minSdk = 26
        targetSdk = 35
        versionCode = ciVersionCode
        versionName = ciVersionName
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")
    }

    signingConfigs {
        create("release") {
            // 업데이트(덮어쓰기 설치)가 되려면 항상 같은 키로 서명해야 함
            storeFile = rootProject.file("keystore/release.jks")
            storePassword = System.getenv("KEYSTORE_PASSWORD") ?: "nightcall123"
            keyAlias = "nightcall"
            keyPassword = System.getenv("KEY_PASSWORD") ?: "nightcall123"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            signingConfig = signingConfigs.getByName("release")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.11.1")
    testImplementation("androidx.test:core:1.6.1")
}
