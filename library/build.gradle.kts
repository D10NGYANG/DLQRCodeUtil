import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    `maven-publish`
}

kotlin {
    android {
        namespace = "com.d10ng.qrcode"
        compileSdk = 37
        minSdk = 26
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
        androidResources { enable = true }
        withHostTestBuilder {}.configure {}
        withDeviceTestBuilder { sourceSetTreeName = "test" }.configure {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
    }
    val framework = XCFramework("DLQRCodeUtil")
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "DLQRCodeUtil"
            isStatic = true
            binaryOption("bundleId", "com.d10ng.qrcode")
            freeCompilerArgs += "-Xoverride-konan-properties=osVersionMin.ios_arm64=15.4;osVersionMin.ios_simulator_arm64=15.4"
            framework.add(this)
        }
    }
    sourceSets {
        commonTest.dependencies { implementation(kotlin("test")) }
        androidMain.dependencies {
            implementation(libs.androidx.core)
            api(libs.androidx.activity)
            api(libs.androidx.lifecycle)
            api(libs.camera.core)
            api(libs.camera.view)
            implementation(libs.camera.camera2)
            implementation(libs.camera.lifecycle)
            implementation(libs.zxing)
        }
        getByName("androidHostTest").dependencies {
            implementation(libs.junit)
            implementation(libs.zxing)
        }
        getByName("androidDeviceTest").dependencies {
            implementation(libs.androidx.test.runner)
            implementation(libs.androidx.test.junit)
            implementation(libs.zxing)
        }
    }
}
publishing {
    publications.withType<MavenPublication>().configureEach {
        artifactId = if (name == "kotlinMultiplatform") "DLQRCodeUtil" else "DLQRCodeUtil-${name.lowercase()}"
        pom {
            name.set("DLQRCodeUtil")
            description.set("Offline Android and iOS barcode scanning with native cameras")
            url.set("https://github.com/D10NGYANG/DLQRCodeUtil")
            licenses { license { name.set("MIT License"); url.set("https://opensource.org/licenses/MIT") } }
            scm { url.set("https://github.com/D10NGYANG/DLQRCodeUtil") }
        }
    }
    repositories {
        providers.gradleProperty("mavenRepositoryPath").orNull?.let { repositoryPath ->
            maven {
                name = "publicLocal"
                url = uri(repositoryPath)
            }
        }
        maven {
            name = "build"
            url = uri(rootProject.layout.buildDirectory.dir("maven"))
        }
        maven {
            name = "bds100"
            url = uri("https://nexus.bds100.com/repository/maven-releases/")
            credentials {
                username = providers.gradleProperty("bds100MavenUsername").orNull
                password = providers.gradleProperty("bds100MavenPassword").orNull
            }
        }
    }
}
