plugins {
    java
    id("xyz.jpenilla.run-paper") version "2.3.1"
}

group = "net.ucucraft"
version = "0.1.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.extendedclip.com/releases/")
    maven("https://repo.mikeprimm.com/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.4.build.61-alpha")
    compileOnly("me.clip:placeholderapi:2.11.6")
    compileOnly("us.dynmap:dynmap-api:3.4-beta-3@jar")
    if (file("../ucucraft-natural-resources").isDirectory) {
        compileOnly("net.ucucraft:ucucraft-natural-resources:0.1.0")
    } else {
        compileOnly(files("libs/ucucraft-natural-resources-0.1.0.jar"))
    }
    val menus = if (file("../ucucraft-countries").isDirectory) "com.ucucraft:countries:1.3.0"
        else files("libs/countries-1.3.0.jar")
    compileOnly(menus)
    testImplementation(menus)
    testImplementation("io.papermc.paper:paper-api:26.4.build.61-alpha")
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

tasks {
    compileJava {
        options.encoding = "UTF-8"
        options.release.set(25)
    }
    processResources {
        filteringCharset = "UTF-8"
        val props = mapOf("version" to project.version)
        inputs.properties(props)
        filesMatching("paper-plugin.yml") {
            expand(props)
        }
    }
    jar {
        archiveBaseName.set("UcucraftWeather")
    }
    test {
        useJUnitPlatform()
        systemProperty("java.awt.headless", "true")
        systemProperty("ui.previewDir", layout.buildDirectory.dir("ui-previews").get().asFile.absolutePath)
    }
    runServer {
        minecraftVersion("26.4")
    }
}
