import java.util.Properties
plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
// Where the app looks for updates: kept in local.properties (not in git) as updates.url. Empty = no update checks.
val updateUrl = Properties().apply { rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
    .getProperty("updates.url", "")
android {
    namespace = "app.gutbuster"
    compileSdk = 34
    defaultConfig { applicationId = "app.gutbuster"; minSdk = 26; targetSdk = 34; versionCode = 10; versionName = "0.10"; buildConfigField("String", "UPDATE_URL", "\"$updateUrl\"") }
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
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.12.2")
    testImplementation(platform("androidx.compose:compose-bom:2024.06.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
