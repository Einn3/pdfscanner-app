plugins {
    id("feature-module")
}

dependencies {
    implementation(projects.core.database)
    implementation(libs.mlkit.document.scanner)
    implementation(libs.coroutines.android)
}
