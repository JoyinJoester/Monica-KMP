plugins { kotlin("jvm") }

kotlin { jvmToolchain(17) }

dependencies {
    implementation("net.java.dev.jna:jna:5.15.0")
    implementation(libs.jna.platform)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(kotlin("test-junit"))
}

val nativeSource = layout.projectDirectory.dir("native")
val generatedBindings = layout.buildDirectory.dir("generated/bindings")
val nativeResources = layout.buildDirectory.dir("generated/resources")
val rustTarget = providers.gradleProperty("monicaMdbxTarget").orElse(layout.buildDirectory.dir("rust").map { it.asFile.absolutePath })
val nativeHost = System.getProperty("os.name") + "/" + System.getProperty("os.arch")
val generateNative by tasks.registering(Exec::class) {
    inputs.dir(nativeSource)
    inputs.dir("native-overlay")
    inputs.file("build-windows.ps1")
    inputs.file("build-native.py")
    inputs.property("nativeHost", nativeHost)
    outputs.dir(generatedBindings)
    outputs.dir(nativeResources)
    if (System.getProperty("os.name").startsWith("Windows")) {
        commandLine("pwsh", "-NoProfile", "-NonInteractive", "-File", file("build-windows.ps1").absolutePath,
            "-TargetDir", rustTarget.get(), "-Bindings", generatedBindings.get().asFile.absolutePath,
            "-Resources", nativeResources.get().asFile.absolutePath)
    } else {
        commandLine("python3", file("build-native.py").absolutePath,
            "--target-dir", rustTarget.get(), "--bindings", generatedBindings.get().asFile.absolutePath,
            "--resources", nativeResources.get().asFile.absolutePath)
    }
}

sourceSets.main {
    kotlin.srcDir(files(generatedBindings).builtBy(generateNative))
    resources.srcDir(files(nativeResources).builtBy(generateNative))
}
tasks.test { maxParallelForks = 1; maxHeapSize = "768m"; jvmArgs("-XX:ActiveProcessorCount=2", "-XX:+UseSerialGC") }
