buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        // Raises the Kotlin of the Android plugin's built-in support to what the libraries need.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.10")
    }
}

plugins {
    id("com.android.application") version "9.3.1" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.10" apply false
}
