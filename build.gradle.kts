plugins { base }

check(gradle.gradleVersion == "9.9.4") { "Use the reviewed Gradle wrapper." }

// Intentionally independent of the Android and Kotlin Gradle plugins until the native milestone.
// The exact CLI archive is verified before compilation. No Android artefacts are produced.
val simulationChecks = tasks.register<Exec>("simulationChecks") {
    group = "verification"
    description = "Run Kotlin and design checks with synthetic events"
    commandLine("bash", "scripts/check.sh")
}
tasks.check { dependsOn(simulationChecks) }

tasks.wrapper {
    gradleVersion = "9.9.4"
    distributionType = Wrapper.DistributionType.BIN
    distributionSha256Sum = "b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b"
    networkTimeout = 60000
}
