import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties
import java.util.regex.Pattern

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    id("com.google.gms.google-services")
    id("com.google.firebase.crashlytics")

    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt.android)
    alias(libs.plugins.aboutlibraries.android)
}

// 릴리스 서명 값: local.properties를 먼저 보고, 없으면 같은 이름의 환경변수를 본다 (#621)
// 값이 하나도 없으면(CI·팀원 PC) 서명을 생략해 디버그 빌드에는 영향이 없다
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun signingValue(key: String): String? =
    (localProperties.getProperty(key) ?: System.getenv(key))?.takeIf { it.isNotBlank() }

val releaseSigningKeys = listOf(
    "RELEASE_STORE_FILE",
    "RELEASE_STORE_PASSWORD",
    "RELEASE_KEY_ALIAS",
    "RELEASE_KEY_PASSWORD"
)
val releaseSigningValues = releaseSigningKeys.associateWith { signingValue(it) }
// 상대 경로는 프로젝트 루트 기준
val releaseStoreFile = releaseSigningValues["RELEASE_STORE_FILE"]?.let { rootProject.file(it) }
val hasReleaseSigning = releaseSigningValues.values.all { it != null } && releaseStoreFile?.exists() == true

if (!hasReleaseSigning && releaseSigningValues.values.any { it != null }) {
    // 값은 출력하지 않고 빠진 키 이름만 알린다
    val missing = releaseSigningValues.filterValues { it == null }.keys.toMutableList()
    if (releaseStoreFile != null && !releaseStoreFile.exists()) missing += "RELEASE_STORE_FILE(파일 없음)"
    logger.warn("릴리스 서명 설정이 불완전해 release 서명을 생략합니다. 확인할 항목: ${missing.joinToString()}")
}

android {
    namespace = "com.a32b.plant"
    compileSdk {
        version = release(36)
    }

    defaultConfig {
        applicationId = "com.a32b.plant"
        minSdk = 26
        targetSdk = 36
        versionCode = 5
        versionName = "2.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Crashlytics 수집 기본값은 끔. release에서만 켠다 (#622). 값은 AndroidManifest의 meta-data로 들어간다
        // 빌드 타입마다 값이 있어야 매니페스트 병합이 되므로, 새 빌드 타입이 생겨도 깨지지 않게 기본값을 여기에 둔다
        manifestPlaceholders["crashlyticsCollectionEnabled"] = false

        // Play 스토어 상세 화면 주소에 쓰는 패키지명 (#846). debug는 applicationId에 ".dev"가 붙어
        // 스토어에 없는 패키지가 되므로, 실행 중인 앱의 packageName 대신 이 값(접미사 없는 운영 패키지)을 쓴다
        buildConfigField("String", "PLAY_STORE_APPLICATION_ID", "\"$applicationId\"")
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseSigningValues["RELEASE_STORE_PASSWORD"]
                keyAlias = releaseSigningValues["RELEASE_KEY_ALIAS"]
                keyPassword = releaseSigningValues["RELEASE_KEY_PASSWORD"]
            }
        }
    }

    buildTypes {
        // debug는 개발 Firebase 프로젝트(plant-dev-9df02), release는 운영 프로젝트(plant-82b09)를 쓴다 (#846)
        // 패키지명을 달리해 한 기기에 운영 앱과 같이 설치되게 한다 (개발 프로젝트에는 com.a32b.plant.dev로 등록)
        // google-services.json은 app/src/debug/(개발)·app/src/release/(운영)에 두며, 플러그인이 빌드 타입 폴더의 파일을 먼저 쓴다
        // 앱 이름 "Plant Dev"는 app/src/debug/res/values/strings.xml
        debug {
            applicationIdSuffix = ".dev"
        }
        release {
            manifestPlaceholders["crashlyticsCollectionEnabled"] = true
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
            // R8: 쓰지 않는 코드·리소스를 빼고 이름을 줄인다 (#631). 이름으로 찾는 코드(Firestore DTO 등)는 proguard-rules.pro에서 지킨다
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        // 스플래시의 최소 지원 버전 확인에서 BuildConfig.VERSION_CODE를 읽는다 (#662)
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_11
        // 생성자 프로퍼티의 어노테이션(@ApplicationContext 등)을 파라미터와 프로퍼티(없으면 필드)에 함께 붙인다 (#654)
        // 앞으로 Kotlin 기본값이 될 동작을 미리 켜서, 대상이 바뀐다는 컴파일 경고를 없앤다
        freeCompilerArgs.add("-Xannotation-default-target=param-property")
    }
}

// 오픈소스 라이선스 목록: 빌드할 때 의존성에서 res/raw/aboutlibraries.json을 자동 생성 (#637)
aboutLibraries {
    collect {
        // 의존성으로 잡히지 않는 항목(폰트, Material Icons, IconaMoon, Public Suffix List)은 이 폴더의 libraries/ JSON으로 직접 추가한다
        // licenses/ JSON에는 그 라이선스와, 자동으로 받은 전문이 없거나 저작권자가 빈칸인 라이선스(BSD·MIT 등)를 둔다. hash가 같으면 전문을 덮어쓴다 (#1047)
        // BSD-3-Clause·MIT·MIT-0 라이브러리를 새로 추가하면 해당 JSON의 저작권자와 전문도 고친다. 그대로 두면 지금 적힌 저작권자로 나온다
        configPath = file("aboutlibraries")
        // BOM은 버전만 정하는 파일이라 앱에 들어가는 코드가 없어 뺀다 (#1047)
        includePlatform = false
    }
    library {
        // 컴파일할 때만 쓰이고 출시용 의존성(releaseRuntimeClasspath)에는 없어 뺀다 (#1047)
        exclusionPatterns.add(Pattern.compile("com\\.google\\.j2objc:j2objc-annotations"))
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.foundation)
    testImplementation(libs.junit)
    testImplementation(libs.coroutine.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    //파이어베이스 버전 관리자 bom
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)
    //크래시 수집 (#622)
    implementation(libs.firebase.crashlytics)

    //파이어베이스 인증(이메일/구글)
    implementation(libs.firebase.auth)

    //구글 로그인 최신 버전 후순위 개발로 미뤄둘 것 -> '주석 해제'
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)
    ///파이어스토어
    implementation(libs.firebase.firestore)
    //function
    implementation(libs.firebase.functions)
    //App Check (#608): release는 Play Integrity, debug는 디버그 제공자
    //제공자 선택 코드는 src/release·src/debug의 AppCheckProvider.kt
    implementation(libs.firebase.appcheck.playintegrity)
    debugImplementation(libs.firebase.appcheck.debug)

    implementation(libs.compose.nav)
    implementation(libs.coroutine.core)
    implementation(libs.coroutine.android)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.serialization)

    implementation(libs.splashscreen)

    implementation(libs.datastore.preference)

    implementation(libs.hilt.android)
    ksp(libs.hilt.android.compiler)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.konfetti.compose)
    implementation(libs.aboutlibraries.compose.m3)
}
