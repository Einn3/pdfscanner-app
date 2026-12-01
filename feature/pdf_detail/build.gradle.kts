plugins {
    id("feature-module")
}

dependencies {
    implementation(projects.core.database)
    implementation(libs.coroutines.android)
}
