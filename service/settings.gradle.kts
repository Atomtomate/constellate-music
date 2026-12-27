// Music's service: for now the importers, a library. The framework is built along, from the
// submodule beside this directory.
rootProject.name = "constellate-music"

includeBuild("../framework")

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}
