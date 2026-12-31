// Il pezzo che Xcode mette nel programma per iPhone. Dentro c'è tutta l'app, ma da fuori si vedono solo le tre funzioni di src/Ingresso.kt.
plugins { kotlin("multiplatform") }

kotlin {
    // Il nome non può essere quello dell'app: in Swift sarebbero due cose diverse chiamate allo stesso modo.
    listOf(iosArm64(), iosSimulatorArm64()).forEach { it.binaries.framework { baseName = "Motore"; isStatic = true; binaryOption("bundleId", "it.viaggianelmondo.motore") } }
    sourceSets { for (s in listOf(iosArm64Main, iosSimulatorArm64Main)) s { kotlin.srcDir("src"); dependencies { implementation(project(":app")) } } }
}

/** Ciò che l'app legge dal proprio pacchetto: loghi, carattere, elenchi. Sono i file di Android, messi in una cartella sola. */
tasks.register<Sync>("dati") {
    val android = rootDir.resolve("../app/app/src/main")
    from(android.resolve("assets")) { include("loghi.txt", "doto-licenza.txt", "loghi/*.png") }
    from(rootDir.resolve("risorse")) { include("versioni.json") }
    from(android.resolve("res/font")) { into("font") }
    from(android.resolve("resources")) { include("*.txt", "*.bin") }
    into(layout.buildDirectory.dir("dati"))
}
