pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "FolioScan"

include(":app")
include(":core:ui")
include(":core:navigation")
include(":core:domain")
include(":core:coroutines")
include(":core:di")
include(":core:util")
include(":core:analytics")
include(":core:database")

include(":feature:home")
include(":feature:settings_core")
include(":feature:main")
include(":feature:scanner_home")
include(":feature:pdf_detail")
