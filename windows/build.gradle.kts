plugins {
    id("org.jetbrains.kotlin.jvm")
    application
}

kotlin.sourceSets["main"].kotlin.srcDir("../kozos/src")
sourceSets["main"].resources.srcDir("../kozos/res/raw")

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    implementation("org.json:json:20240303")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}

application { mainClass = "com.extrowerk.szerencsekerek.MainKt" }

// Önállóan futó program, saját Java futtatókörnyezettel. Mindig arra a rendszerre készül, amelyiken fut.
val exe by tasks.registering(Exec::class) {
    dependsOn("installDist")
    val out = layout.buildDirectory.dir("exe").get().asFile
    outputs.dir(out)
    doFirst { out.deleteRecursively() }
    val windows = System.getProperty("os.name").startsWith("Windows")
    commandLine(listOf(
        System.getProperty("java.home") + "/bin/jpackage", "--type", "app-image",
        "--name", "Szerencsekerek", "--app-version", project.property("verzio") as String,
        "--input", layout.buildDirectory.dir("install/windows/lib").get().asFile.path,
        "--main-jar", "windows.jar", "--main-class", application.mainClass.get(),
        // A jdk.localedata a magyar számformátumhoz kell.
        "--add-modules", "java.desktop,jdk.localedata,jdk.unsupported",
        "--jlink-options", "--strip-debug --no-header-files --no-man-pages --compress zip-6 --include-locales=hu",
        "--dest", out.path,
    ) + if (windows) listOf("--icon", file("ikon.ico").path) else emptyList())
}

tasks.register<Zip>("csomag") {
    from(exe)
    archiveFileName = "szerencsekerek-windows.zip"
    destinationDirectory = layout.buildDirectory
}
