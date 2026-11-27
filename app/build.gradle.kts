plugins {
    id("com.android.application")
}

// 배포용 서명 키는 환경 변수로만 받습니다 (KEYSTORE_PATH, KEY_ALIAS, KEY_PASSWORD).
// 없으면 디버그 키로 서명해서 assembleRelease 결과물도 바로 설치해 볼 수 있습니다.
val releaseKeystore: String? = System.getenv("KEYSTORE_PATH")

// 카카오 네이티브 앱 키와 카카오 로그인 서버 주소는 gradle.properties에서 받습니다. 비어 있으면 카카오 버튼은 준비 중으로 보입니다.
val kakaoNativeAppKey: String = (findProperty("kakaoNativeAppKey") as String?)?.trim() ?: ""
val authServerUrl: String = (findProperty("authServerUrl") as String?)?.trim() ?: ""

android {
    namespace = "kr.hs.changui.lostfound"

    // 이용약관·개인정보 처리방침은 웹과 같은 파일을 씁니다.
    sourceSets {
        getByName("main") {
            assets.srcDir("../web/legal")
        }
    }
    compileSdk { version = release(36) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "kr.hs.changui.lostfound"
        minSdk = 23
        targetSdk = 36
        versionCode = 13
        versionName = "2.0.11"
        manifestPlaceholders["kakaoScheme"] = if (kakaoNativeAppKey.isEmpty()) "kakaonotset" else "kakao$kakaoNativeAppKey"
        resValue("string", "kakao_native_app_key", kakaoNativeAppKey)
        resValue("string", "auth_server_url", authServerUrl)
    }

    buildFeatures {
        resValues = true
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("KEY_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS") ?: "lostfound"
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig =
                if (releaseKeystore != null) signingConfigs.getByName("release")
                else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(platform("com.google.firebase:firebase-bom:34.15.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    // 새 메시지·비슷한 물건·문의 답변 알림
    implementation("com.google.firebase:firebase-messaging")
    // 선택형 Google 로그인 (Credential Manager)
    implementation("androidx.credentials:credentials:1.5.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.5.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    // 카카오 로그인
    implementation("com.kakao.sdk:v2-user:2.25.1")
}
