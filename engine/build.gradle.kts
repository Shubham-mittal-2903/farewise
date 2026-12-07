plugins {
    id("org.jetbrains.kotlin.jvm")
    application
}

dependencies {
    testImplementation(kotlin("test"))
}

kotlin { jvmToolchain(17) }

application { mainClass.set("com.drivertruth.engine.SimulatorKt") }

tasks.test { useJUnitPlatform() }
