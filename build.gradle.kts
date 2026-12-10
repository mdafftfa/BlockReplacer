plugins {
    id("java")
}

group = "org.mdafftfa"
version = "1.0-SNAPSHOT"

repositories {
    mavenLocal()
    mavenCentral()

    maven("https://repo.maven.apache.org/maven2/")

    maven("https://repo.opencollab.dev/main/")

    maven("https://repo.powernukkitx.org/releases")
    maven("https://repo.powernukkitx.org/snapshots/")

    maven("https://jitpack.io")
    maven("https://repo.opencollab.dev/maven-releases/")
    maven("https://repo.opencollab.dev/maven-snapshots/")
}

dependencies {
    compileOnly("org.powernukkitx:server:3.0.0-SNAPSHOT")
    compileOnly("org.projectlombok:lombok:1.18.30")
    annotationProcessor("org.projectlombok:lombok:1.18.30")
    implementation("org.iq80.leveldb:leveldb:0.12")
}


tasks.test {
    useJUnitPlatform()
}