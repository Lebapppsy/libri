// Libri, native. Four modules; the arrows only ever point down this list:
//   :app    Android: the screens, the page view, the phone behind its interfaces
//   :desk   a desktop tool for working on the engine without a phone
//   :core   what the app knows (library, stats, settings…), pure Kotlin
//   :engine book in, pages out, pure Kotlin
pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "libri"
include(":engine", ":core", ":desk", ":app")
