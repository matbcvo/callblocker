buildscript {
    dependencies {
        // AGP's built-in Kotlin support bundles an older compiler; this raises it to the
        // current one.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0")
    }
}

plugins {
    // AGP 9 has built-in Kotlin support, so no separate Kotlin plugin is applied.
    id("com.android.application") version "9.5.3" apply false
}
