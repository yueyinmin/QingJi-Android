// ============================================================
// 阶段 B 验证壳工程：只为「能否编译 + 包体积增量」服务。
// 用法：./gradlew -p spike/agent-runtime :app:assembleDebug -Pprobe=koog
// probe 取值：none | koog | adk | adk_openai | litertlm | mlkit | langchain4j
// ============================================================
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val probe: String = (project.findProperty("probe") as String?) ?: "none"

android {
    namespace = "com.qingji.spike"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.qingji.spike"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    // ADK 会带进 google-auth-library / api-common，三个 jar 都有 META-INF/INDEX.LIST，
    // Android 打包必须显式排除，否则 mergeDebugJavaResource 直接失败。
    packaging {
        resources.excludes += setOf(
            "META-INF/INDEX.LIST",
            "META-INF/DEPENDENCIES",
            "META-INF/LICENSE",
            "META-INF/LICENSE.txt",
            "META-INF/NOTICE",
            "META-INF/NOTICE.txt"
        )
    }
}

// Kotlin 2.3 起 kotlinOptions.jvmTarget(String) 直接报错，必须用 compilerOptions。
// 该 DSL 自 Kotlin 2.0 起稳定，两代编译器都可用。
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    when (probe) {
        "koog" -> {
            implementation("ai.koog:koog-agents:1.4.0")
        }
        "adk" -> {
            implementation("com.google.adk:google-adk-kotlin-core:2.0.0")
        }
        "adk_openai" -> {
            implementation("com.google.adk:google-adk-kotlin-core:2.0.0")
            implementation("com.google.adk:google-adk-kotlin-integrations-openai:2.0.0")
        }
        "litertlm" -> {
            implementation("com.google.adk:google-adk-kotlin-litertlm:2.0.0")
        }
        "mlkit" -> {
            implementation("com.google.adk:google-adk-kotlin-mlkit-android:2.0.0-beta")
        }
        "langchain4j" -> {
            implementation("dev.langchain4j:langchain4j:1.0.0")
        }
    }
}
