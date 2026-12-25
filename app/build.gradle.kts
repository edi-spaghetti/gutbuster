import java.util.Properties
plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
// Where the app looks for updates: kept in local.properties (not in git) as updates.url. Empty = no update checks.
val localProps = Properties().apply { rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
val updateUrl = localProps.getProperty("updates.url", "")
// The home server's text reader (Read with AI), also only in local.properties: parse.url. Empty = no AI button.
val parseUrl = localProps.getProperty("parse.url", "")
android {
    namespace = "app.gutbuster"
    compileSdk = 34
    defaultConfig { applicationId = "app.gutbuster"; minSdk = 26; targetSdk = 34; versionCode = 19; versionName = "0.19"; buildConfigField("String", "UPDATE_URL", "\"$updateUrl\""); buildConfigField("String", "PARSE_URL", "\"$parseUrl\"") }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
    testOptions { unitTests.isIncludeAndroidResources = true; unitTests.all { it.maxHeapSize = "2g" } }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation(project(":updater"))
    // Google code scanner: Play services shows the camera, so the app needs no camera permission.
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.12.2")
    testImplementation(platform("androidx.compose:compose-bom:2024.06.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
