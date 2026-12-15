// The desktop tool: render a page to a PNG, time the engine on a book. Never part of the app.
plugins { kotlin("jvm"); application }
// Built with the JDK at hand (Android Studio brings a newer one), for Java 17 like the app.
// -Xjdk-release: compiled against Java 17's own classes, so a newer JDK cannot let in a call Android lacks.
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17); freeCompilerArgs.add("-Xjdk-release=17") } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
application { mainClass.set("libri.desk.DeskKt") }
// The engine for books, and core for what the desk shares with the app (Heights, for the paper's true height).
dependencies { implementation(project(":engine")); implementation(project(":core")) }
