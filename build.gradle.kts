import com.diffplug.gradle.spotless.SpotlessExtension
import com.diffplug.spotless.LineEnding
import com.github.spotbugs.snom.Confidence
import com.github.spotbugs.snom.Effort
import com.github.spotbugs.snom.SpotBugsExtension
import net.ltgt.gradle.errorprone.CheckSeverity
import net.ltgt.gradle.errorprone.errorprone
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.external.javadoc.StandardJavadocDocletOptions

plugins {
    base
    id("com.diffplug.spotless") version "8.11.0" apply false
    id("net.ltgt.errorprone") version "5.2.0" apply false
    id("com.github.spotbugs") version "6.1.7" apply false
    id("info.solidsoft.pitest") version "1.19.0-rc.1" apply false
}

val publishedLibraryModules = mapOf(
    "cucumber-explorer-api" to "Zero-dependency API contracts for Cucumber Explorer (RunContext, RunParameter, Profile, Artifact, Secret).",
    "cucumber-explorer" to "Zero-framework Cucumber-JVM exploratory testing workbench for replaying untouched Gherkin scenarios and partial slices.",
    "cucumber-explorer-logback" to "Optional per-Run SLF4J/Logback log streaming bridge for Cucumber Explorer.",
)

subprojects {
    apply(plugin = "java-library")
    apply(plugin = "pmd")
    apply(plugin = "com.diffplug.spotless")
    apply(plugin = "net.ltgt.errorprone")
    apply(plugin = "com.github.spotbugs")

    repositories {
        mavenCentral()
    }

    configure<JavaPluginExtension> {
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(25))
        }
        if (project.name in publishedLibraryModules) {
            withSourcesJar()
            withJavadocJar()
        }
    }

    if (project.name in publishedLibraryModules) {
        apply(plugin = "maven-publish")
        val moduleDescription = publishedLibraryModules.getValue(project.name)

        tasks.withType<Javadoc>().configureEach {
            (options as StandardJavadocDocletOptions).apply {
                encoding = "UTF-8"
                addStringOption("Xdoclint:none", "-quiet")
            }
        }

        configure<PublishingExtension> {
            publications {
                create<MavenPublication>("mavenJava") {
                    from(components["java"])
                    pom {
                        name.set(project.name)
                        description.set(moduleDescription)
                        url.set("https://github.com/mattiasgreen/cucumber-explorer")
                        licenses {
                            license {
                                name.set("The Apache License, Version 2.0")
                                url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                                distribution.set("repo")
                            }
                        }
                        developers {
                            developer {
                                id.set("mattiasgreen")
                                name.set("Mattias Green")
                                url.set("https://github.com/mattiasgreen")
                            }
                        }
                        scm {
                            connection.set("scm:git:git://github.com/mattiasgreen/cucumber-explorer.git")
                            developerConnection.set("scm:git:ssh://github.com/mattiasgreen/cucumber-explorer.git")
                            url.set("https://github.com/mattiasgreen/cucumber-explorer")
                        }
                    }
                }
            }
        }
    }

    val cpd by configurations.creating {
        isCanBeConsumed = false
        isCanBeResolved = true
    }

    dependencies {
        "errorprone"("com.google.errorprone:error_prone_core:2.52.0")
        "errorprone"("com.uber.nullaway:nullaway:0.14.3")
        "spotbugsPlugins"("com.h3xstream.findsecbugs:findsecbugs-plugin:1.14.0")
        "cpd"("net.sourceforge.pmd:pmd-cli:7.13.0")
        "cpd"("net.sourceforge.pmd:pmd-java:7.13.0")

        "testImplementation"(platform("org.junit:junit-bom:5.13.4"))
        "testImplementation"("org.junit.jupiter:junit-jupiter")
        "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
    }

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        if (project.name in publishedLibraryModules) {
            options.release.set(21)
        }
    }

    tasks.named<JavaCompile>("compileJava") {
        options.errorprone {
            check("NullAway", CheckSeverity.ERROR)
            option("NullAway:AnnotatedPackages", "explorer")
        }
    }

    tasks.named<JavaCompile>("compileTestJava") {
        options.errorprone.enabled = false
    }

    configure<PmdExtension> {
        toolVersion = "7.13.0"
        isConsoleOutput = true
        ruleSetFiles = rootProject.files("config/pmd/ruleset.xml")
        ruleSets = emptyList()
    }

    tasks.named("pmdTest") {
        enabled = false
    }

    val cpdMain = tasks.register<JavaExec>("cpdMain") {
        group = "verification"
        description = "Ring 1: PMD Copy-Paste Detector (CPD) over main Java sources."
        val mainJavaDir = layout.projectDirectory.dir("src/main/java")
        classpath = cpd
        mainClass.set("net.sourceforge.pmd.cli.PmdCli")
        inputs.dir(mainJavaDir).withPathSensitivity(PathSensitivity.RELATIVE).optional()
        outputs.upToDateWhen { true }
        onlyIf { mainJavaDir.asFile.exists() }
        args(
            "cpd",
            "--minimum-tokens", "50",
            "--language", "java",
            "--dir", mainJavaDir.asFile.absolutePath,
        )
    }

    configure<SpotBugsExtension> {
        toolVersion.set("4.10.5")
        ignoreFailures.set(false)
        effort.set(Effort.DEFAULT)
        reportLevel.set(Confidence.MEDIUM)
    }

    tasks.named("spotbugsTest") {
        enabled = false
    }

    configure<SpotlessExtension> {
        lineEndings = LineEnding.UNIX
        java {
            target("src/**/*.java")
            trimTrailingWhitespace()
            endWithNewline()
            removeUnusedImports()
        }
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        systemProperty("junit.jupiter.execution.parallel.enabled", "true")
        systemProperty("junit.jupiter.execution.parallel.mode.default", "concurrent")
        systemProperty("junit.jupiter.execution.parallel.mode.classes.default", "concurrent")
        testLogging {
            events("failed")
            showStandardStreams = false
        }
    }

    tasks.named("check") {
        dependsOn(cpdMain)
    }
}
