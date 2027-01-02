// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

// 临时诊断：把构建失败原因打成 GitHub annotation（定位后移除）
gradle.buildFinished {
    val failure = this.failure
    if (failure != null) {
        var cause: Throwable? = failure
        var depth = 0
        while (cause != null && depth < 8) {
            println("::error title=build-diagnostic::" +
                (cause.message ?: cause.toString()).replace("\n", " | ").take(900))
            cause = cause.cause
            depth++
        }
    }
}

gradle.addListener(object : org.gradle.api.logging.StandardOutputListener {
    override fun onOutput(output: CharSequence?) {
        val line = output?.toString()?.trim() ?: return
        if (line.startsWith("e: ") || line.contains(": error:")) {
            println("::error title=kotlin-error::" + line.take(900))
        }
    }
})
