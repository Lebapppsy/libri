// Pure Kotlin. No dependencies: only Kotlin's own standard library and java.* classes that exist
// on Android too. JUnit is for tests alone and never ships.
plugins { kotlin("jvm") }
// Built with the JDK at hand (Android Studio brings a newer one), for Java 17 like the app.
// -Xjdk-release: compiled against Java 17's own classes, so a newer JDK cannot let in a call Android lacks.
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17); freeCompilerArgs.add("-Xjdk-release=17") } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
dependencies { testImplementation("junit:junit:4.13.2") }
