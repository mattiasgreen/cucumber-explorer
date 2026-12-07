val verifyZeroTransitiveDeps by tasks.registering {
    group = "verification"
    description = "Verifies that cucumber-explorer-api has zero external compile or runtime dependencies."
    val compileFiles = configurations.compileClasspath.map { cfg -> cfg.files.map { it.name } }
    val runtimeFiles = configurations.runtimeClasspath.map { cfg -> cfg.files.map { it.name } }
    inputs.property("compileFiles", compileFiles)
    inputs.property("runtimeFiles", runtimeFiles)
    outputs.upToDateWhen { true }
    doLast {
        val compile = compileFiles.get()
        val runtime = runtimeFiles.get()
        check(compile.isEmpty()) {
            "cucumber-explorer-api must have zero compile dependencies, found: $compile"
        }
        check(runtime.isEmpty()) {
            "cucumber-explorer-api must have zero runtime dependencies, found: $runtime"
        }
    }
}

tasks.check {
    dependsOn(verifyZeroTransitiveDeps)
}
