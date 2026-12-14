// AGP brings additional tools, including a separate lint classpath. Keep the
// security fixes on those classpaths only. Do not rewrite app dependencies.
subprojects {
    val toolVersions = mapOf(
        "com.google.guava:guava" to "33.8.0-jre",
        "org.apache.commons:commons-lang3" to "3.22.0",
        "org.apache.httpcomponents:httpclient" to "4.5.14",
        "org.bitbucket.b_c:jose4j" to "0.9.7",
        "org.bouncycastle:bcpkix-jdk18on" to "1.87",
        "org.bouncycastle:bcprov-jdk18on" to "1.87",
        "org.bouncycastle:bcutil-jdk18on" to "1.87",
        "org.jdom:jdom2" to "2.0.6.1",
        "org.jetbrains.kotlin:kotlin-gradle-plugin" to "2.5.0"
    )
    fun ResolutionStrategy.secureTools() {
        eachDependency {
            toolVersions[requested.group + ":" + requested.name]?.let {
                useVersion(it)
                because("Pin reviewed build and lint dependencies. See docs/TOOLCHAIN.md.")
            }
        }
    }
    buildscript.configurations.configureEach { resolutionStrategy.secureTools() }
    configurations.matching { it.name == "androidLintTool" }.configureEach {
        resolutionStrategy.secureTools()
    }
}
