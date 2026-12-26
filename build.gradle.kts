plugins {
    java
}

group = "io.github.stackskize"
version = "1.1.2"

/** One jar is built for each of these. */
class Target(val minecraft: String, val paperApi: String, val java: Int, val apiVersion: String = minecraft)

val targets = listOf(
    Target("1.21.11", "1.21.11-R0.1-SNAPSHOT", 21, "1.21.4"),
    Target("26.1", "26.1.2.build.74-stable", 25),
    Target("26.2", "26.2.build.135-stable", 25),
    Target("26.3", "26.3.build.278-stable", 25),
    Target("26.4", "26.4.1.build.90-beta", 25),
)

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.skriptlang.org/releases")
    maven("https://libraries.minecraft.net")
}

dependencies {
    // Shared by every target; each one adds its own Paper API below.
    compileOnly("com.github.SkriptLang:Skript:2.17.1") { isTransitive = false }
    compileOnly("com.mojang:datafixerupper:9.0.19")
    compileOnly("io.netty:netty-transport:4.1.118.Final")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.add("-Xlint:deprecation,removal")
}

// The jars below replace the default one.
tasks.compileJava { enabled = false }
tasks.jar { enabled = false }

for (target in targets) {
    val name = "Mc" + target.minecraft.replace('.', '_')

    val classpath = configurations.create("compile$name") {
        extendsFrom(configurations.compileOnly.get())
        isCanBeConsumed = false
        attributes {
            attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_API))
            attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, target.java)
        }
    }
    dependencies.add(classpath.name, "io.papermc.paper:paper-api:${target.paperApi}")

    val compile = tasks.register<JavaCompile>("compile${name}Java") {
        source = sourceSets.main.get().java
        this.classpath = classpath
        destinationDirectory = layout.buildDirectory.dir("classes/$name")
        options.release = target.java
    }

    val jar = tasks.register<Jar>("jar$name") {
        archiveClassifier = "mc${target.minecraft}"
        from(compile.flatMap { it.destinationDirectory })
        from("src/main/resources") {
            val props = mapOf("version" to project.version, "api" to target.apiVersion)
            inputs.properties(props)
            filesMatching("plugin.yml") { expand(props) }
        }
    }
    tasks.assemble { dependsOn(jar) }
}

tasks.processResources { enabled = false }
