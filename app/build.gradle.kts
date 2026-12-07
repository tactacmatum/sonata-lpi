plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.tactacmatum.sonatalpi"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.tactacmatum.sonatalpi"
        minSdk = 26
        targetSdk = 34
        versionCode = 11
        versionName = "1.0.0-alpha11"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    testImplementation("junit:junit:4.13.2")
}
