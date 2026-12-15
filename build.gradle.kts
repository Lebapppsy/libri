// The same tool versions as the old app's Android build (Gradle 9.6.1, Android Gradle Plugin 9.3.1,
// Kotlin 2.2.10), so nothing new has to be installed. These two plugins are build tools, not
// dependencies: nothing of theirs ships in the app.
plugins {
    id("com.android.application") version "9.3.1" apply false
    kotlin("jvm") version "2.2.10" apply false
}
