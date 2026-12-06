plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

/** PC-App (Windows und Linux): gleiche Oberfläche wie Android, eine JAR pro Betriebssystem. */
val pkName = providers.gradleProperty("pkVersionName").get()
val pkCode = providers.gradleProperty("pkVersionCode").get()
val buildId = providers.gradleProperty("buildId").getOrElse("0")

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

val linuxRt by configurations.creating
val windowsRt by configurations.creating

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.common)
    // Entwicklung (./gradlew :desktop:run): Skia für das aktuelle System
    runtimeOnly(compose.desktop.currentOs)
    linuxRt(compose.desktop.linux_x64)
    windowsRt(compose.desktop.windows_x64)
}

compose.desktop {
    application {
        mainClass = "app.pocketkey.desktop.MainKt"
    }
}

/** Eine ausführbare JAR mit allem, was die App auf [os] braucht. */
fun fatJar(os: String, extra: Configuration) = tasks.register<Jar>("jar${os.replaceFirstChar { it.uppercase() }}") {
    group = "distribution"
    archiveFileName.set("PocketKey-$os.jar")
    destinationDirectory.set(layout.buildDirectory.dir("dist"))
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    isZip64 = true
    manifest {
        attributes(
            "Main-Class" to "app.pocketkey.desktop.MainKt",
            "PocketKey-Version" to pkName,
            "PocketKey-Code" to pkCode,
            "PocketKey-Build" to buildId,
            "PocketKey-OS" to os,
        )
    }
    from(sourceSets.main.get().output)
    val cp = configurations.runtimeClasspath.get().filter { !it.name.contains("skiko-awt-runtime") } + extra
    dependsOn(configurations.runtimeClasspath, extra)
    from({ cp.map { if (it.isDirectory) it else zipTree(it) } }) {
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/*.EC", "META-INF/versions/9/module-info.class", "module-info.class")
    }
}
fatJar("linux", linuxRt)
fatJar("windows", windowsRt)

dependencies {
    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
}
tasks.withType<Test>().configureEach { systemProperty("java.awt.headless", "true") }
