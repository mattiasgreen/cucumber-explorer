dependencies {
    implementation(project(":cucumber-explorer"))
    implementation(project(":cucumber-explorer-logback"))
    implementation("io.cucumber:cucumber-java:7.34.9")
    implementation("io.cucumber:cucumber-picocontainer:7.34.9")
    implementation("org.slf4j:slf4j-api:2.0.17")

    testImplementation("io.cucumber:cucumber-junit-platform-engine:7.34.9")
    testImplementation("org.junit.platform:junit-platform-suite")
    testImplementation("com.microsoft.playwright:playwright:1.51.0")
}

tasks.named<Test>("test") {
    useJUnitPlatform {
        excludeTags("e2e")
    }
}

val e2eTest by tasks.registering(Test::class) {
    group = "verification"
    description = "Ring 3: Playwright browser E2E, WCAG accessibility, and perf/leak verification suite."
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform {
        includeEngines("junit-jupiter")
        includeTags("e2e")
    }
    systemProperty("junit.jupiter.execution.parallel.enabled", "false")
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = false
    }
    shouldRunAfter(tasks.named("test"))
}

val explorer by tasks.registering(JavaExec::class) {
    group = "application"
    description = "Launches the Cucumber Explorer workbench against the examples test suite."
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("explorer.examples.ExplorerMain")
}

val explorerDist by tasks.registering(Sync::class) {
    group = "distribution"
    description = "Packages test runtime classpath and feature resources into build/explorer-dist for QA container deployment."
    dependsOn(tasks.named("testClasses"))
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    into(layout.buildDirectory.dir("explorer-dist"))
    from(sourceSets.test.get().runtimeClasspath.filter { it.isDirectory }) {
        into("classes")
    }
    from(sourceSets.test.get().runtimeClasspath.filter { it.isFile }) {
        into("lib")
    }
}
