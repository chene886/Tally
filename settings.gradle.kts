pluginManagement {
    repositories {
        // 1. 阿里云公共仓库 (包含 Maven Central 和 JCenter)
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        // 2. 阿里云 Google 镜像
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        // 3. 阿里云 Gradle 插件镜像
        maven { url = uri("https://maven.aliyun.com/repository/gradle-plugin") }

        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    // 强制使用这里的仓库配置，忽略项目级 build.gradle 的配置
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        // 1. 阿里云公共仓库
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        // 2. 阿里云 Google 镜像
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        // 3. JitPack (图表库需要)
        maven { url = uri("https://jitpack.io") }

        google()
        mavenCentral()
    }
}

rootProject.name = "柏芸记账"
include(":app")

// 临时诊断：把构建失败原因打成 GitHub 注解便于远程查看（修复后移除）
gradle.buildFinished {
    val failure = this.failure
    if (failure != null) {
        var cause: Throwable? = failure
        var depth = 0
        while (cause != null && depth < 6) {
            val msg = (cause.message ?: cause.toString())
                .replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
            println("::error title=BUILDFAIL$depth::$msg")
            cause = cause.cause
            depth++
        }
    }
}
