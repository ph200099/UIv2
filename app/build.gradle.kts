plugins { id("com.android.application") }

android {
    namespace = "vn.custom.sysui"
    compileSdk = 34
    defaultConfig {
        applicationId = "vn.custom.sysui"
        minSdk = 34
        targetSdk = 34
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 1
        versionName = "v1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
