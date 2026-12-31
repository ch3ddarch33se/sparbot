plugins { java; id("gg.essential.loom") version "0.10.0.+" }
group = "sparbot"
version = "1.2.0"
java { toolchain.languageVersion.set(JavaLanguageVersion.of(8)) }
loom {
    // Forge 1.8.9 starts through launchwrapper, not the newer launcher the plugin assumes
    runs { named("client") { defaultMainClass("net.minecraft.launchwrapper.Launch") } }
    forge { pack200Provider.set(dev.architectury.pack200.java.Pack200Adapter()) }
}
repositories { mavenCentral() }
dependencies {
    minecraft("com.mojang:minecraft:1.8.9")
    mappings("de.oceanlabs.mcp:mcp_stable:22-1.8.9")
    forge("net.minecraftforge:forge:1.8.9-11.15.1.2318-1.8.9")
}
tasks.withType<JavaCompile> { options.encoding = "UTF-8" }
tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("mcmod.info") { expand("version" to project.version) }
}
tasks.withType<JavaExec> {
    javaLauncher.set(javaToolchains.launcherFor(java.toolchain))
}
tasks.jar { from("LICENSE", "NOTICE") }
