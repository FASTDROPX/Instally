plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
// Bundletool ships Android DEX samples inside its desktop JAR. R8 needs a
// class-only input so it can shrink the dependency to the APKS matcher.
val bundletoolDistribution by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}
val bundletoolClasses by tasks.registering(Jar::class) {
    archiveBaseName.set("bundletool-classes")
    inputs.files(bundletoolDistribution)
    from({ zipTree(bundletoolDistribution.singleFile) }) {
        include("**/*.class", "META-INF/LICENSE*", "META-INF/NOTICE*")
    }
}

android {
    namespace = "com.paketinstaller.app"
    buildToolsVersion = "37.0.0"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        applicationId = "com.paketinstaller.app"
        minSdk = 28
        targetSdk = 36
        versionCode = 13
        versionName = "0.6.2"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    buildFeatures {
        compose = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        resources.excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE.md", "META-INF/NOTICE.md")
        resources.pickFirsts += "google/protobuf/*.proto"
    }
}
dependencies {
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.compose.ui:ui:1.13.0")
    implementation("androidx.compose.foundation:foundation:1.13.0")
    implementation("androidx.compose.material3:material3:1.5.0")
    implementation("androidx.graphics:graphics-shapes:1.1.0")
    bundletoolDistribution("com.android.tools.build:bundletool:1.18.3")
    implementation(files(bundletoolClasses))
    compileOnly("com.google.auto.value:auto-value-annotations:1.6.2")
    compileOnly("com.google.code.findbugs:jsr305:3.0.2")
    implementation("com.google.guava:guava:33.4.8-jre") {
        // Bundletool calls the JRE Guava Predicate through java.util.function.Predicate.
        attributes {
            attribute(
                TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE,
                objects.named(TargetJvmEnvironment.STANDARD_JVM),
            )
        }
    }
    implementation("com.google.protobuf:protobuf-java:3.25.8")
    testImplementation("junit:junit:4.13.2")
}
