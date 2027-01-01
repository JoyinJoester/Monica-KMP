import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.nio.file.Files
import java.util.Properties

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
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
val generateKmpBuildInfo = tasks.register("generateKmpBuildInfo") {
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

val prepareAndroidMdbxSources = tasks.register<Sync>("prepareAndroidMdbxSources") {
    dependsOn(":mdbxNative:generateNative")
    from(rootProject.file("mdbxNative/src/main/kotlin")) {
        exclude("**/MdbxNativeRuntime.kt", "**/WindowsFileIdentity.kt", "**/NativeJournalDurability.kt")
    }
    from(rootProject.file("mdbxNative/build/generated/bindings"))
    into(layout.buildDirectory.dir("generated/androidMdbx/kotlin"))
}
val buildAndroidMdbx = tasks.register<Exec>("buildAndroidMdbx") {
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
val buildAndroidNearby = tasks.register<Exec>("buildAndroidNearby") {
    inputs.file(rootProject.file("nearby/build-android.py"))
    inputs.file(rootProject.file("nearby/Cargo.toml"))
    inputs.file(rootProject.file("nearby/Cargo.lock"))
    inputs.dir(rootProject.file("nearby/src"))
    val output = layout.buildDirectory.dir("generated/androidNearby/runtime")
    outputs.dir(output)
    commandLine(if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3",
        rootProject.file("nearby/build-android.py").absolutePath,
        "--target-dir", providers.gradleProperty("monicaNearbyTarget").orElse(rootProject.layout.buildDirectory.dir("nearby-android-target").get().asFile.absolutePath).get(),
        "--output", output.get().asFile.absolutePath,
        "--ndk", providers.gradleProperty("monicaAndroidNdk").orElse("D:/AndroidSDK/ndk/28.2.13676358").get())
}

kotlin {
    jvmToolchain(25)
    android {
        namespace = "com.monicapass.kmp"
        // AGP's KMP test APK derives its package/target identity from testNamespace.
        testNamespace = "com.monicapass.kmp" + when {
            providers.gradleProperty("monicaStoreRecoveryDeviceTests").orNull == "true" -> ".storecheck"
            providers.gradleProperty("monicaParityDeviceTests").orNull == "true" -> ".parityux"
            providers.gradleProperty("monicaIsolatedDeviceTests").orNull == "true" -> ".recoverytest"
            else -> ".devicetest"
        }
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        minSdk = 26
        androidResources.enable = true
        packaging {
            jniLibs.useLegacyPackaging = true
            jniLibs.keepDebugSymbols += "**/libmdbx_ffi.so"
            resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
            resources.excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
            resources.merges += "META-INF/LICENSE.md"
        }
        withJava()
        withHostTest {}
        withDeviceTest {
            applicationId = testNamespace
            targetSdk { version = release(37) }
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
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
        val commonMain = getByName("commonMain") {
            kotlin.srcDir(files(kmpBuildInfoDirectory).builtBy(generateKmpBuildInfo))
            dependencies {
                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(libs.compose.material3)
                implementation(libs.compose.material.icons)
                implementation(compose.ui)
                implementation(compose.components.resources)
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.material.kolor)
                implementation(libs.reorderable)
            }
        }
        val commonTest = getByName("commonTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
            }
        }
        val jvmMain = create("jvmMain") {
            dependsOn(commonMain)
            dependencies {
                implementation(libs.kotpass)
                // Kotpass 0.13 ships its XML builder/Commons classes inside its JAR.
                // Adding a second XML builder causes duplicate classes in Android.
                implementation(libs.okhttp)
                implementation(libs.re2j)
                implementation(libs.okio.jvm)
                implementation(libs.bouncycastle)
                implementation(libs.bouncycastle.pg)
                implementation(libs.zxcvbn)
                implementation(libs.icu4j)
            }
        }
        val androidMain = getByName("androidMain") {
            dependsOn(jvmMain)
            kotlin.srcDir("src/nativeJvmMain/kotlin")
            kotlin.srcDir(files(layout.buildDirectory.dir("generated/androidMdbx/kotlin")).builtBy(prepareAndroidMdbxSources))
            dependencies {
                implementation("net.java.dev.jna:jna:${libs.versions.jna.get()}@aar")
                implementation(libs.androidx.activity.compose)
                implementation(libs.androidx.biometric)
                // Keep Fragment aligned with Activity: older request-code checks
                // reject ActivityResultRegistry document picker requests.
                implementation(libs.androidx.fragment)
                implementation(libs.zxing.core)
                implementation(libs.zxing.android.embedded)
                implementation(libs.androidx.credentials)
                implementation(libs.androidx.work.runtime.ktx)
            }
        }
        val androidDeviceTest = getByName("androidDeviceTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.androidx.test.runner)
                implementation(libs.androidx.test.core)
                implementation(libs.androidx.test.junit)
            }
        }
        val desktopMain = getByName("desktopMain") {
            dependsOn(jvmMain)
            kotlin.srcDir("src/nativeJvmMain/kotlin")
            dependencies {
                implementation(project(":mdbxNative"))
                implementation(compose.desktop.currentOs)
                implementation(libs.pdfbox)
                implementation(libs.jna.platform)
                implementation(libs.json)
                implementation(libs.zxing.core)
            }
        }
        val desktopTest = getByName("desktopTest") {
            dependencies {
                implementation(libs.compose.ui.test.junit4)
                implementation(libs.androidx.navigationevent.compose)
                implementation(libs.okhttp.mockwebserver)
                implementation(libs.bouncycastle.pkix)
                runtimeOnly(compose.desktop.currentOs)
            }
        }
    }
}

// Keep the screen-shareable walkthrough and its synthetic vault out of the packaged app.
tasks.register<JavaExec>("runRemotePreview") {
    group = "application"
    description = "Open or restore the screen-shareable desktop UI with synthetic data only."
    val test = kotlin.targets.getByName("desktop").compilations.getByName("test")
    classpath(test.output.allOutputs, test.runtimeDependencyFiles)
    mainClass.set("com.monicapass.kmp.ui.UserExperienceNativeProbe")
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(25)) })
    jvmArgs("--enable-native-access=ALL-UNNAMED", "-Xmx2g", "-XX:ActiveProcessorCount=4")
    val fixture = layout.buildDirectory.dir("walkthrough-fixture").get().asFile
    systemProperty("monica.kmp.dataDir", fixture.absolutePath)
    systemProperty("compose.application.resources.dir", layout.buildDirectory.get().asFile.absolutePath)
    args(fixture.absolutePath)
}

tasks.withType<org.gradle.api.tasks.testing.Test>().matching { it.name == "desktopTest" }.configureEach {
    maxHeapSize = "768m"
    maxParallelForks = 1
    jvmArgs("-XX:ActiveProcessorCount=2", "-XX:+UseSerialGC")
    systemProperty("monica.kmp.dataDir", layout.buildDirectory.dir("desktop-test-data").get().asFile.absolutePath)
    systemProperty("user.language", "en")
    systemProperty("user.country", "US")
    systemProperty(
        "monica.kmp.uiEvidenceDir",
        rootProject.layout.projectDirectory.dir("docs/design/20261108-android-parity/screenshots").asFile.absolutePath,
    )
}

// The Android application is packaged by :androidApp. The KMP library owns
// platform implementation/resources and its instrumented tests.
androidComponents {
    onVariants { variant ->
        variant.sources.jniLibs?.addStaticSourceDirectory(layout.buildDirectory.dir("generated/androidMdbx/runtime/jniLibs").get().asFile.absolutePath)
        variant.sources.assets?.addStaticSourceDirectory(layout.buildDirectory.dir("generated/androidMdbx/runtime/assets").get().asFile.absolutePath)
        variant.sources.jniLibs?.addStaticSourceDirectory(layout.buildDirectory.dir("generated/androidNearby/runtime/jniLibs").get().asFile.absolutePath)
    }
}
tasks.matching { it.name.contains("merge", ignoreCase = true) &&
    (it.name.contains("JniLib") || it.name.contains("Assets")) }.configureEach {
    dependsOn(buildAndroidMdbx)
    dependsOn(buildAndroidNearby)
}

val browserLauncherDirectory = layout.buildDirectory.dir("browser-native-launcher")
val windowsDesktopHost = System.getProperty("os.name").startsWith("Windows")
val unixBrowserLauncherProperties = browserLauncherDirectory.map { it.file("MonicaBrowserNative.properties") }
val prepareUnixBrowserNativeLauncher = tasks.register("prepareUnixBrowserNativeLauncher") {
    onlyIf { !windowsDesktopHost }
    outputs.file(unixBrowserLauncherProperties)
    doLast {
        unixBrowserLauncherProperties.get().asFile.apply {
            parentFile.mkdirs()
            writeText("main-class=com.monicapass.kmp.browser.BrowserNativeHostMainKt\n" +
                "arguments=\njava-options=-Xms16m -Xmx256m -XX:ActiveProcessorCount=2 -XX:+UseSerialGC --enable-native-access=ALL-UNNAMED -Djava.awt.headless=true\n" +
                "linux-shortcut=false\n")
        }
    }
}
val compileBrowserNativeLauncher = tasks.register<Exec>("compileBrowserNativeLauncher") {
    onlyIf { windowsDesktopHost }
    val source = rootProject.file("browserNative/BrowserNativeLauncher.cs")
    val output = browserLauncherDirectory.map { it.file("MonicaBrowserNative.exe") }
    inputs.file(source)
    outputs.file(output)
    doFirst { output.get().asFile.parentFile.mkdirs() }
    commandLine("C:/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe", "/nologo", "/target:exe", "/platform:x64", "/optimize+",
        "/out:${output.get().asFile.absolutePath}", source.absolutePath)
}
val lockedTrayExecutable = layout.buildDirectory.file("windows-tray/MonicaLockedTray.exe")
val compileWindowsLockedTray = tasks.register<Exec>("compileWindowsLockedTray") {
    val output = lockedTrayExecutable.get().asFile
    val windows = windowsDesktopHost
    onlyIf { windows }
    val source = rootProject.file("windowsTray/LockedTray.cs")
    val icon = project.file("src/desktopMain/resources/icons/monica.ico")
    inputs.files(source, icon)
    outputs.file(output)
    doFirst { output.parentFile.mkdirs() }
    commandLine("C:/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe", "/nologo", "/target:winexe", "/platform:x64",
        "/optimize+", "/win32icon:${icon.absolutePath}", "/out:${output.absolutePath}", source.absolutePath)
}
val browserApplicationResources = layout.buildDirectory.dir("browser-application-resources")
val gatewayResources = layout.buildDirectory.dir("client-access")
val buildDesktopGateway = tasks.register<Exec>("buildDesktopGateway") {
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
val packagingJdk = extensions.getByType<org.gradle.jvm.toolchain.JavaToolchainService>()
    .launcherFor { languageVersion.set(JavaLanguageVersion.of(25)) }
    .map { it.metadata.installationPath.asFile.absolutePath }
val createBrowserRuntime = tasks.register<Exec>("createBrowserRuntime") {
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
tasks.named<Copy>("desktopProcessResources") {
    from(rootProject.file("pluginRuntime/examples")) {
        include("student.json", "lagoon.json", "lua54/manifest.json", "lua54/main.lua", "luau/manifest.json", "luau/main.luau")
        into("monica/extensions")
    }
}

val pluginTarget = layout.buildDirectory.dir("plugin-runtime")
val pluginRunners = listOf("lua54", "luau").map { runtime ->
    val binary = "monica-plugin-$runtime" + if (windowsDesktopHost) ".exe" else ""
    tasks.register<Exec>("buildPlugin" + runtime.replaceFirstChar { it.uppercase() }) {
        val crate = rootProject.file("pluginRuntime")
        inputs.files(rootProject.fileTree(crate) { include("src/**", "build.rs", "Cargo.*") })
        outputs.file(pluginTarget.map { it.file("release/$binary") })
        commandLine("cargo", "+1.97.0", "build", "--release", "--locked", "--manifest-path",
            crate.resolve("Cargo.toml").absolutePath, "--target-dir", pluginTarget.get().asFile.absolutePath,
            "--features", runtime)
    }
}
val nearbyTarget = layout.buildDirectory.dir("nearby")
val nearbyExecutable = nearbyTarget.map { it.file("release/monica-lan-sync" + if (windowsDesktopHost) ".exe" else "") }
val buildNearby = tasks.register<Exec>("buildNearby") {
    val crate = rootProject.file("nearby")
    inputs.files(rootProject.fileTree(crate) { include("src/**/*.rs", "Cargo.*") })
    outputs.file(nearbyExecutable)
    commandLine("cargo", "+1.97.0", "build", "--release", "--locked", "--manifest-path",
        crate.resolve("Cargo.toml").absolutePath, "--target-dir", nearbyTarget.get().asFile.absolutePath)
}
tasks.withType<Test>().matching { it.name == "desktopTest" }.configureEach {
    dependsOn("prepareBrowserApplicationResources")
    inputs.files(pluginRunners)
    systemProperty("monica.plugins.testDir", browserApplicationResources.get().dir("common").asFile.absolutePath)
    dependsOn(buildNearby)
    systemProperty("monica.nearby.testExecutable", nearbyExecutable.get().asFile.absolutePath)
}
val prepareBrowserApplicationResources = tasks.register<Sync>("prepareBrowserApplicationResources") {
    from(pluginRunners) {
        into("common/plugins")
        filePermissions { unix("rwxr-xr-x") }
    }
    dependsOn(buildNearby)
    from(nearbyExecutable) {
        into("common/nearby")
        filePermissions { unix("rwxr-xr-x") }
    }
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
    if (windowsDesktopHost) {
        dependsOn(compileWindowsLockedTray)
        from(lockedTrayExecutable) { into("windows/tray") }
        from(browserLauncherDirectory) { into("windows/native-messaging") }
    }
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
        javaHome = packagingJdk.get()
        // Leave memory and CPU headroom for other desktop applications. This bounds
        // the Java heap and JVM pool sizing, not native allocations or total CPU use.
        // 2 GiB still accommodates the supported 512 MiB Bitwarden Argon2 setting.
        // Synchronous D3D12 live resize locks Windows swap-chain presentation to DWM
        // during interactive border drags so newly exposed bounds do not flash black.
        jvmArgs += listOf(
            // Let G1 return idle pages after a large vault is locked or the window is minimized.
            "-Xms32m",
            "-XX:MinHeapFreeRatio=20",
            "-XX:MaxHeapFreeRatio=40",
            "-XX:+UseCompactObjectHeaders",
            "-Xmx2g",
            "-XX:ActiveProcessorCount=4",
            "--enable-native-access=ALL-UNNAMED",
            "-Dskiko.rendering.windows.direct3DSynchronousLiveResize=true",
        )

        // Skiko owns the D3D surface. Avoid a second accelerated pipeline for AWT peers.
        if (windowsDesktopHost) jvmArgs += listOf("-Dsun.java2d.d3d=false")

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
