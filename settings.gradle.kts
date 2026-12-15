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
includeBuild("amphora-sdk") {
    dependencySubstitution {
        substitute(module("build.amphora:amphora-sdk")).using(project(":sdk"))
    }
}
rootProject.name = "LauncherZ"
include(":app")
