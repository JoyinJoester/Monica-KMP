import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.nio.file.Files
import java.util.Properties

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
}

val kmpVersionProperties = Properties().apply {
    rootProject.file("version.properties").inputStream().use(::load)
}
val kmpVersionName = kmpVersionProperties.getProperty("versionName").also {
    require(it.matches(Regex("[1-9][0-9]*\\.[0-9]+\\.[0-9]+")))
}
val kmpVersionCode = kmpVersionProperties.getProperty("versionCode").toInt().also { require(it > 0) }
val kmpReleaseRepository = kmpVersionProperties.getProperty("releaseRepository").also {
    require(it.matches(Regex("[A-Za-z0-9-]+/[A-Za-z0-9_.-]+")))
}
val kmpBuildInfoDirectory = layout.buildDirectory.dir("generated/kmpBuildInfo/commonMain")
val generateKmpBuildInfo by tasks.registering {
    inputs.properties(mapOf("versionName" to kmpVersionName, "releaseRepository" to kmpReleaseRepository))
    outputs.dir(kmpBuildInfoDirectory)
    val output = kmpBuildInfoDirectory.map { it.file("com/monicapass/kmp/KmpBuildInfo.kt") }
    doLast {
        output.get().asFile.apply {
            parentFile.mkdirs()
            writeText("""
                package com.monicapass.kmp
                object KmpBuildInfo {
                    const val VERSION_NAME = "${inputs.properties["versionName"]}"
                    const val RELEASE_REPOSITORY = "${inputs.properties["releaseRepository"]}"
                }
            """.trimIndent() + "\n")
        }
    }
}

val prepareAndroidMdbxSources by tasks.registering(Sync::class) {
    dependsOn(":mdbxNative:generateNative")
    from(rootProject.file("mdbxNative/src/main/kotlin")) {
        exclude("**/MdbxNativeRuntime.kt", "**/WindowsFileIdentity.kt", "**/NativeJournalDurability.kt")
    }
    from(rootProject.file("mdbxNative/build/generated/bindings"))
    into(layout.buildDirectory.dir("generated/androidMdbx/kotlin"))
}
val buildAndroidMdbx by tasks.registering(Exec::class) {
    dependsOn(":mdbxNative:generateNative")
    inputs.dir(rootProject.file("mdbxNative/native"))
    inputs.dir(rootProject.file("mdbxNative/native-overlay"))
    inputs.file(rootProject.file("mdbxNative/build-android.py"))
    val output = layout.buildDirectory.dir("generated/androidMdbx/runtime")
    outputs.dir(output)
    commandLine(if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3",
        rootProject.file("mdbxNative/build-android.py").absolutePath,
        "--target-dir", providers.gradleProperty("monicaMdbxTarget").orElse(rootProject.layout.buildDirectory.dir("mdbx-android-target").get().asFile.absolutePath).get(),
        "--output", output.get().asFile.absolutePath,
        "--ndk", providers.gradleProperty("monicaAndroidNdk").orElse("D:/AndroidSDK/ndk/28.2.13676358").get())
}

kotlin {
    androidTarget {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            freeCompilerArgs.add("-Xadd-modules=java.smartcardio")
        }
    }

    sourceSets {
        val commonMain by getting {
            kotlin.srcDir(files(kmpBuildInfoDirectory).builtBy(generateKmpBuildInfo))
            dependencies {
                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(compose.material3)
                implementation(compose.materialIconsExtended)
                implementation(compose.ui)
                implementation(compose.components.resources)
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.material.kolor)
                implementation(libs.reorderable)
            }
        }
        val commonTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
            }
        }
        val jvmMain by creating {
            dependsOn(commonMain)
            dependencies {
                implementation(libs.kotpass)
                implementation(libs.kotlin.xml.builder)
                implementation(libs.okhttp)
                implementation(libs.okio.jvm)
                implementation(libs.bouncycastle)
                implementation(libs.bouncycastle.pg)
                implementation(libs.zxcvbn)
            }
        }
        val androidMain by getting {
            dependsOn(jvmMain)
            kotlin.srcDir("src/nativeJvmMain/kotlin")
            kotlin.srcDir(files(layout.buildDirectory.dir("generated/androidMdbx/kotlin")).builtBy(prepareAndroidMdbxSources))
            dependencies {
                implementation("net.java.dev.jna:jna:5.17.0@aar")
                implementation(libs.androidx.activity.compose)
                implementation(libs.androidx.biometric)
                // Biometric 1.1 pulls Fragment 1.2, whose legacy request-code check
                // rejects ActivityResultRegistry document pickers on modern Activity.
                implementation(libs.androidx.fragment)
                implementation(libs.zxing.core)
                implementation(libs.zxing.android.embedded)
                implementation(libs.androidx.credentials)
                implementation(libs.androidx.work.runtime.ktx)
            }
        }
        val androidInstrumentedTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation("androidx.test:runner:1.7.0")
                implementation("androidx.test:core:1.7.0")
                implementation("androidx.test.ext:junit:1.3.0")
            }
        }
        val desktopMain by getting {
            dependsOn(jvmMain)
            kotlin.srcDir("src/nativeJvmMain/kotlin")
            dependencies {
                implementation(project(":mdbxNative"))
                implementation(compose.desktop.currentOs)
                implementation(libs.pdfbox)
                implementation(libs.jna.platform)
                implementation("org.json:json:20240303")
                implementation(libs.zxing.core)
            }
        }
        val desktopTest by getting {
            dependencies {
                implementation(compose.desktop.uiTestJUnit4)
                implementation("com.squareup.okhttp3:mockwebserver:4.12.0")
                implementation("org.bouncycastle:bcpkix-jdk18on:1.78.1")
                runtimeOnly(compose.desktop.currentOs)
            }
        }
    }
}

tasks.withType<org.gradle.api.tasks.testing.Test>().matching { it.name == "desktopTest" }.configureEach {
    maxHeapSize = "768m"
    maxParallelForks = 1
    jvmArgs("-XX:ActiveProcessorCount=2", "-XX:+UseSerialGC")
    systemProperty("user.language", "en")
    systemProperty("user.country", "US")
    systemProperty(
        "monica.kmp.uiEvidenceDir",
        rootProject.layout.projectDirectory.dir("docs/design/20261108-android-parity/screenshots").asFile.absolutePath,
    )
}

android {
    namespace = "com.monicapass.kmp"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.monicapass.kmp"
        minSdk = 26
        targetSdk = 35
        versionCode = kmpVersionCode
        versionName = kmpVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk.abiFilters += listOf("arm64-v8a", "x86_64")
    }
    // Local device checks must not replace another user's installed KMP code across Android users.
    if (providers.gradleProperty("monicaStoreRecoveryDeviceTests").orNull == "true") {
        buildTypes.getByName("debug").applicationIdSuffix = ".storecheck"
    } else if (providers.gradleProperty("monicaParityDeviceTests").orNull == "true") {
        buildTypes.getByName("debug").applicationIdSuffix = ".parityux"
    } else if (providers.gradleProperty("monicaIsolatedDeviceTests").orNull == "true") {
        buildTypes.getByName("debug").applicationIdSuffix = ".recoverytest"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        compose = true
    }

    packaging {
        jniLibs.useLegacyPackaging = true
        jniLibs.keepDebugSymbols += "**/libmdbx_ffi.so"
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // JVM-only OSGi metadata is duplicated by bcprov and jspecify on Android.
        resources.excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
    }
    sourceSets.getByName("main") {
        jniLibs.srcDir(layout.buildDirectory.dir("generated/androidMdbx/runtime/jniLibs"))
        assets.srcDir(layout.buildDirectory.dir("generated/androidMdbx/runtime/assets"))
    }
    sourceSets.getByName("androidTest").java.srcDir("src/androidInstrumentedTest/java")
}
tasks.named("preBuild").configure { dependsOn(buildAndroidMdbx) }

val browserLauncherDirectory = layout.buildDirectory.dir("browser-native-launcher")
val windowsDesktopHost = System.getProperty("os.name").startsWith("Windows")
val unixBrowserLauncherProperties = browserLauncherDirectory.map { it.file("MonicaBrowserNative.properties") }
val prepareUnixBrowserNativeLauncher by tasks.registering {
    onlyIf { !windowsDesktopHost }
    outputs.file(unixBrowserLauncherProperties)
    doLast {
        unixBrowserLauncherProperties.get().asFile.apply {
            parentFile.mkdirs()
            writeText("main-class=com.monicapass.kmp.browser.BrowserNativeHostMainKt\n" +
                "arguments=\njava-options=-Xms16m -Xmx256m -XX:ActiveProcessorCount=2 -XX:+UseSerialGC -Djava.awt.headless=true\n" +
                "linux-shortcut=false\n")
        }
    }
}
val compileBrowserNativeLauncher by tasks.registering(Exec::class) {
    onlyIf { windowsDesktopHost }
    val source = rootProject.file("browserNative/BrowserNativeLauncher.cs")
    val output = browserLauncherDirectory.map { it.file("MonicaBrowserNative.exe") }
    inputs.file(source)
    outputs.file(output)
    doFirst { output.get().asFile.parentFile.mkdirs() }
    commandLine("C:/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe", "/nologo", "/target:exe", "/platform:x64", "/optimize+",
        "/out:${output.get().asFile.absolutePath}", source.absolutePath)
}
val browserApplicationResources = layout.buildDirectory.dir("browser-application-resources")
val gatewayResources = layout.buildDirectory.dir("client-access")
val buildDesktopGateway by tasks.registering(Exec::class) {
    val script = rootProject.file("desktopGateway/build.py")
    inputs.files(script, rootProject.fileTree("desktopGateway") { include("src/**/*.rs", "Cargo.*", "LICENSE", "*.md", "scripts/install-browser.ps1") })
    inputs.dir(rootProject.file("mdbxNative/native/crates"))
    inputs.file(rootProject.file("mdbxNative/native/Cargo.toml"))
    inputs.property("host", System.getProperty("os.name") + "/" + System.getProperty("os.arch"))
    val toolchain = providers.gradleProperty("monicaGatewayToolchain").orElse("1.97.0")
    inputs.property("toolchain", toolchain)
    val target = providers.gradleProperty("monicaGatewayTarget").orElse(providers.environmentVariable("CARGO_TARGET_DIR")).orElse(
        layout.buildDirectory.dir("credential-gateway-target").get().asFile.absolutePath)
    outputs.dir(gatewayResources)
    commandLine(if (windowsDesktopHost) "python" else "python3", script.absolutePath,
        "--target", target.get(), "--output", gatewayResources.get().asFile.absolutePath,
        "--toolchain", toolchain.get())
}
// The browser stdio host needs java; Compose's default jlink image strips native commands.
val browserRuntime = layout.buildDirectory.dir("browser-runtime-smartcardio")
val packagingJdk = providers.environmentVariable("JAVA_HOME").orElse(System.getProperty("java.home"))
val createBrowserRuntime by tasks.registering(Exec::class) {
    inputs.file(packagingJdk.map { "$it/release" })
    inputs.property("runtimeModules", "java.base,java.desktop,java.logging,jdk.crypto.ec,jdk.httpserver,java.smartcardio")
    outputs.dir(browserRuntime)
    val runtimeOutput = browserRuntime.get().asFile
    val intendedBuild = layout.buildDirectory.get().asFile
    doFirst {
        val output = runtimeOutput.canonicalFile
        check(!Files.isSymbolicLink(runtimeOutput.toPath()))
        check(output.name == "browser-runtime-smartcardio" && output.parentFile == intendedBuild.canonicalFile)
        if (output.exists()) check(output.deleteRecursively())
    }
    commandLine(packagingJdk.map { "$it/bin/jlink${if (windowsDesktopHost) ".exe" else ""}" }.get(), "--module-path", packagingJdk.map { "$it/jmods" }.get(),
        "--add-modules", "java.base,java.desktop,java.logging,jdk.crypto.ec,jdk.httpserver,java.smartcardio", "--strip-debug", "--no-header-files", "--no-man-pages",
        "--output", browserRuntime.get().asFile.absolutePath)
}
val prepareBrowserApplicationResources by tasks.registering(Sync::class) {
    dependsOn(buildDesktopGateway)
    from(gatewayResources) {
        into("common/client-access")
        filesMatching(listOf("monica-desktop-access", "monica-pass", "monica", "monicapass", "monica-browser-host")) { permissions { unix("rwxr-xr-x") } }
    }
    dependsOn(compileBrowserNativeLauncher)
    val resourceOutput = browserApplicationResources.get().asFile
    val intendedBuild = layout.buildDirectory.get().asFile
    doFirst {
        val output = resourceOutput.canonicalFile
        val build = intendedBuild.canonicalFile
        check(!Files.isSymbolicLink(resourceOutput.toPath()))
        check(output.name == "browser-application-resources" && output.parentFile == build)
    }
    from("src/desktopMain/appResources") {
        exclude("common/native-messaging/*.json.template")
    }
    if (windowsDesktopHost) from(browserLauncherDirectory) { into("windows/native-messaging") }
    else from(rootProject.file("browserNative")) {
        include("install-unix.py")
        into("common/native-messaging")
    }
    into(browserApplicationResources)
}
// Android's packageDebugResources must not compile or download a desktop console.
// All native installer tasks are covered separately by AbstractJPackageTask below.
tasks.matching { it.name == "createDistributable" || it.name == "prepareAppResources" }.configureEach {
    dependsOn(prepareBrowserApplicationResources)
}

compose.desktop {
    application {
        mainClass = "com.monicapass.kmp.MainKt"
        // Leave memory and CPU headroom for other desktop applications. This bounds
        // the Java heap and JVM pool sizing, not native allocations or total CPU use.
        // 2 GiB still accommodates the supported 512 MiB Bitwarden Argon2 setting.
        jvmArgs += listOf("-Xms64m", "-Xmx2g", "-XX:ActiveProcessorCount=4")

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Dmg, TargetFormat.Deb)
            packageName = "Monica KMP"
            packageVersion = kmpVersionName
            description = "Monica Password Manager"
            vendor = "Monica Pass"
            modules("jdk.httpserver", "java.smartcardio")
            appResourcesRootDir.set(browserApplicationResources)
            windows { iconFile.set(project.file("src/desktopMain/resources/icons/monica.ico")) }
            linux { iconFile.set(project.file("src/desktopMain/resources/icons/monica.png")) }
            macOS { bundleID = "com.monicapass.kmp" }
        }
    }
}

// Apply after Compose has assigned its default runtime provider.
afterEvaluate {
    tasks.withType<org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask>().configureEach {
        dependsOn(createBrowserRuntime)
        dependsOn(prepareBrowserApplicationResources)
        // Compose does not otherwise invalidate an existing app image when
        // a separately generated browser launcher changes.
        inputs.dir(browserApplicationResources).withPropertyName("kmpBrowserApplicationResources")
        if (!windowsDesktopHost) {
            dependsOn(prepareUnixBrowserNativeLauncher)
            inputs.file(unixBrowserLauncherProperties)
            freeArgs.addAll("--add-launcher", "MonicaBrowserNative=${unixBrowserLauncherProperties.get().asFile.absolutePath}")
        }
        runtimeImage.set(browserRuntime)
    }
}

tasks.named<org.gradle.api.tasks.testing.Test>("desktopTest") {
    dependsOn(buildDesktopGateway)
    val executable = gatewayResources.map { it.file("monica-desktop-access" + if (windowsDesktopHost) ".exe" else "").asFile }
    inputs.file(executable)
    environment("MONICA_DESKTOP_TEST_ACCESS", executable.get().absolutePath)
}
