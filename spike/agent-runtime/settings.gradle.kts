// ============================================================
// QJ-HEALTH-AGENT-V6.0 · 阶段 B 隔离验证工程
// ------------------------------------------------------------
// 独立于主工程（未 include 到根 settings.gradle.kts），
// 目的：用真实依赖 + 真实编译验证 Koog / Google ADK 能否进 Android。
// 主工程代码零改动。
// ============================================================
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "AgentRuntimeSpike"
include(":app")
