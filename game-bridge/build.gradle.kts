plugins {
    java
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
    options.encoding = "UTF-8"
}

tasks.jar {
    archiveFileName.set("game-bridge.jar")
    manifest.attributes("Premain-Class" to "org.anmican.bridge.GameBridge")
}
