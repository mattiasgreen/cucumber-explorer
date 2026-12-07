import java.time.Instant
import java.time.temporal.ChronoUnit

plugins {
    id("info.solidsoft.pitest")
}

val jsLint by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    api(project(":cucumber-explorer-api"))
    implementation("io.cucumber:cucumber-core:7.34.9")

    jsLint("com.google.javascript:closure-compiler:v20261123")

    testImplementation("com.tngtech.archunit:archunit-junit5:1.4.1")
    testImplementation("io.cucumber:cucumber-java:7.34.9")
    testImplementation("io.cucumber:cucumber-picocontainer:7.34.9")
}

val provenanceDir = layout.buildDirectory.dir("generated/resources/provenance")
val appVersion = project.version.toString()
val gitShaProvider = providers.exec {
    commandLine("git", "rev-parse", "--short", "HEAD")
    isIgnoreExitValue = true
}.let { execOutput ->
    execOutput.result.zip(execOutput.standardOutput.asText) { result, stdout ->
        val sha = stdout.trim()
        if (result.exitValue == 0 && sha.isNotEmpty()) sha else "dev"
    }
}

val generateProvenance by tasks.registering {
    group = "build"
    description = "Generates explorer-provenance.properties with version, gitSha, and buildTime."
    val outputDir = provenanceDir
    val versionValue = appVersion
    val gitSha = gitShaProvider
    inputs.property("version", versionValue)
    inputs.property("gitSha", gitSha)
    outputs.dir(outputDir)
    doLast {
        val dir = outputDir.get().asFile
        dir.mkdirs()
        val buildTime = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()
        val propsFile = dir.resolve("explorer-provenance.properties")
        propsFile.writeText(
            """
            version=$versionValue
            gitSha=${gitSha.get()}
            buildTime=$buildTime
            """.trimIndent() + "\n",
            Charsets.UTF_8,
        )
    }
}

sourceSets.named("main") {
    resources.srcDir(generateProvenance)
}

val verifyZeroFrameworkDeps by tasks.registering {
    group = "verification"
    description = "Verifies that cucumber-explorer has zero Jackson, Spring, Servlet, Jetty, Undertow, or Logback runtime dependencies."
    val forbiddenTokens = listOf("jackson", "springframework", "servlet", "jetty", "undertow", "logback")
    val runtimeJarNames = configurations.runtimeClasspath.map { cfg -> cfg.files.map { it.name } }
    inputs.property("runtimeJarNames", runtimeJarNames)
    outputs.upToDateWhen { true }
    doLast {
        val offending = runtimeJarNames.get().filter { jar ->
            val lower = jar.lowercase()
            forbiddenTokens.any { lower.contains(it) }
        }
        check(offending.isEmpty()) {
            "cucumber-explorer must not pull forbidden framework runtime dependencies, found: $offending"
        }
    }
}

pitest {
    pitestVersion.set("1.30.2")
    junit5PluginVersion.set("1.2.3")
    targetClasses.set(listOf("explorer.core.*"))
    targetTests.set(listOf("explorer.core.*"))
    mutationThreshold.set(80)
    threads.set(4)
    outputFormats.set(listOf("XML", "HTML"))
}

spotless {
    format("web") {
        target("src/main/resources/explorer/web/**/*.js", "src/main/resources/explorer/web/**/*.css", "src/main/resources/explorer/web/**/*.html")
        trimTrailingWhitespace()
        endWithNewline()
    }
}

val webAssetsDir = layout.projectDirectory.dir("src/main/resources/explorer/web")

val lintWebJs by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Ring 1: Static & Closure JSDoc type checking of vanilla ES6 modules (zero npm)."
    classpath = jsLint
    mainClass.set("com.google.javascript.jscomp.CommandLineRunner")
    val webDirFile = webAssetsDir.asFile
    val projectRootFile = layout.projectDirectory.asFile
    val jsInputs = objects.fileTree().from(webDirFile).matching { include("**/*.js") }
    inputs.files(jsInputs).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.upToDateWhen { true }
    workingDir = projectRootFile
    onlyIf { !jsInputs.isEmpty }
    argumentProviders.add(CommandLineArgumentProvider {
        val inputsList = jsInputs.files
            .sortedBy { it.absolutePath }
            .map { projectRootFile.toPath().relativize(it.toPath()).toString().replace('\\', '/') }
        listOf(
            "--checks_only",
            "--language_in=ECMASCRIPT_NEXT",
            "--module_resolution=BROWSER",
            "--warning_level=VERBOSE",
            "--jscomp_error=checkVars",
            "--jscomp_error=checkTypes",
            "--jscomp_error=moduleLoad",
            "--jscomp_error=duplicate",
            "--jscomp_error=const",
        ) + inputsList.flatMap { listOf("--js", it) }
    })
}

val jsTestDir = layout.projectDirectory.dir("src/test/js")

val testWebJs by tasks.registering(Exec::class) {
    group = "verification"
    description = "Ring 1: Pure ui/core/ ES6 unit tests via Node built-in test runner (zero npm)."
    val jsSources = objects.fileTree().from(webAssetsDir.asFile).matching { include("**/*.js") }
    val jsTests = objects.fileTree().from(jsTestDir.asFile).matching { include("**/*.test.mjs") }
    inputs.files(jsSources, jsTests).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.upToDateWhen { true }
    workingDir = layout.projectDirectory.asFile
    onlyIf { !jsTests.isEmpty }
    commandLine(listOf("node", "--test") + jsTests.files.sortedBy { it.absolutePath }.map { it.absolutePath })
}

tasks.named<Test>("test") {
    val glossaryFile = rootProject.layout.projectDirectory.file("GLOSSARY.md")
    inputs.file(glossaryFile).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("explorer.glossary.path", glossaryFile.asFile.absolutePath)
}

tasks.check {
    dependsOn(verifyZeroFrameworkDeps, lintWebJs, testWebJs)
}
