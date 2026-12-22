plugins {
    id("org.jetbrains.kotlin.jvm")
    application
}

// O único JDK da máquina é o JBR do Android Studio (JDK 21): geramos bytecode 17,
// igual ao android-app, sem exigir um JDK 17 instalado (nada de jvmToolchain).
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

application {
    mainClass.set("com.barberflow.licensetool.MainKt")
}

dependencies {
    implementation(project(":licensing-core"))
    testImplementation("junit:junit:4.13.2")
}
