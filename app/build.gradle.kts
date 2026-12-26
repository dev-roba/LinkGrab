import java.util.Properties
import org.gradle.api.Task
import org.gradle.api.execution.TaskExecutionGraph
import org.gradle.api.GradleException
import org.gradle.api.Action

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Release APKs ship one per ABI (smaller downloads) plus a universal one. tools/publish-release.sh passes -Plinkgrab.abis.
val releaseAbis = (project.findProperty("linkgrab.abis") as String?)
    ?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
    ?: listOf("arm64-v8a", "armeabi-v7a")

android {
    namespace = "dev.personal.linkgrab"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.personal.linkgrab"
        minSdk = 26
        targetSdk = 36
        versionCode = 3
        versionName = "0.3.0"
        val updateOwner = (project.findProperty("linkgrab.updateRepoOwner") as String?) ?: "dev-roba"
        val updateName = (project.findProperty("linkgrab.updateRepoName") as String?) ?: "LinkGrab"
        buildConfigField("String", "UPDATE_REPO", "\"$updateOwner/$updateName\"")
    }

    signingConfigs {
        create("release") {
            val propsFile = rootProject.file("keystore.properties")
            if (propsFile.exists()) {
                val props = Properties().apply {
                    propsFile.inputStream().use { load(it) }
                }
                storeFile = file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            ndk {
                abiFilters += listOf("arm64-v8a", "x86_64")
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
            ndk {
                abiFilters += releaseAbis
            }
        }
        create("releaseTest") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (rootProject.file("keystore.properties").exists()) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
            ndk {
                abiFilters += releaseAbis
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        jniLibs {
            // youtubedl-android ships uncompressed native libs; keep legacy packaging
            useLegacyPackaging = true
        }
    }
}

// Guard: fail release-variant tasks (but NOT releaseTest) if keystore.properties is missing
gradle.taskGraph.whenReady(object : Action<TaskExecutionGraph> {
    override fun execute(taskGraph: TaskExecutionGraph) {
        val releaseTasks = taskGraph.allTasks.filter { task: Task -> task.name.contains("Release") && !task.name.contains("ReleaseTest") }
        if (releaseTasks.any()) {
            val propsFile = rootProject.file("keystore.properties")
            if (!propsFile.exists()) {
                throw GradleException("keystore.properties not found. Run ./tools/gen-keys.sh to generate a release keystore, or use the debug-signed releaseTest build for testing.")
            }
        }
    }
})

dependencies {
    testImplementation("org.jetbrains.kotlin:kotlin-test:2.2.21")
    // Real org.json for JVM unit tests (the android.jar one is a stub that throws).
    testImplementation("org.json:json:20250517")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.material.icons.core)
    implementation(libs.material.icons.extended)
    implementation(libs.navigation.compose)
    implementation(libs.datastore.preferences)
    implementation(libs.androidx.work.runtime)
    implementation(libs.youtubedl.library)
    implementation(libs.youtubedl.ffmpeg)
    implementation("androidx.media3:media3-exoplayer:1.10.0")
    implementation("androidx.media3:media3-session:1.10.0")
    debugImplementation(libs.androidx.ui.tooling)
}
