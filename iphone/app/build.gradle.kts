// Le schermate dell'app Android, senza modifiche, per iPhone e, per guardarle mentre si lavora, in una finestra su questo computer.
plugins { kotlin("multiplatform"); kotlin("plugin.compose"); id("org.jetbrains.compose") }

val android = rootDir.resolve("../app/app/src/main")
/** Questi su iPhone sono scritti da capo: stanno in ponte/comune. La posta con password negli store non c'è, quindi su iPhone manca del tutto. */
val rifatti = listOf("Alerts.kt", "Skin.kt", "OfflineMaps.kt", "guide/SecretStore.kt", "net/Google.kt", "ui/Account.kt")
fun copia(nome: String, ios: Boolean) = tasks.register<CopiaAndroid>("copia$nome") {
    from = android.resolve("java/it/viaggio/giappone"); changes = rootDir.resolve("adattamenti.txt"); native = ios; into = layout.buildDirectory.dir("android/$nome")
    pick = listOf("core/", "net/", "ui/", "guide/", "AppActivity.kt", "AppViewModel.kt") + (rifatti + if (ios) listOf("net/Barcodes.kt", "net/Mailbox.kt") else emptyList()).map { "-$it" }
}
val copiaIphone = copia("Iphone", true); val copiaPc = copia("Pc", false)
val risorse = tasks.register<Risorse>("risorse") { from = android.resolve("res"); into = layout.buildDirectory.dir("risorse") }
val dati = tasks.register<DatiCostruzione>("datiCostruzione") { version = "3.0.3"; contact = "infoviaggianelmondo@gmail.com"; room = providers.environmentVariable("STANZA").orElse(""); seal = providers.environmentVariable("COPIE_KEY").orElse("3eafe77787bfa4e86dae5b8cc8e50abdb7f0e57a245793986c726bd3eef887c5"); into = layout.buildDirectory.dir("dati") }

kotlin {
    jvm("pc")
    iosArm64(); iosSimulatorArm64()
    compilerOptions { freeCompilerArgs.addAll("-Xsuppress-version-warnings", "-Xexpect-actual-classes"); suppressWarnings = true }
    val compose = "1.13.0"
    sourceSets {
        commonMain.dependencies {
            implementation("org.jetbrains.compose.runtime:runtime:$compose"); implementation("org.jetbrains.compose.foundation:foundation:$compose"); implementation("org.jetbrains.compose.material3:material3:$compose"); implementation("org.jetbrains.compose.ui:ui:$compose"); implementation("org.jetbrains.compose.ui:ui-backhandler:$compose")
            implementation("org.jetbrains.compose.material:material-icons-core:1.7.3"); implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.11.0"); implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0"); implementation("dev.chrisbanes.haze:haze:1.7.3")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
        }
        val pcMain by getting {
            kotlin.srcDirs(rootDir.resolve("ponte/android"), rootDir.resolve("ponte/comune"), rootDir.resolve("ponte/pc")); kotlin.srcDir(copiaPc); kotlin.srcDir(dati); kotlin.srcDir(risorse); resources.srcDir(android.resolve("resources"))
            dependencies { implementation("org.jetbrains.compose.desktop:desktop-jvm-windows-x64:$compose"); implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2"); implementation("com.squareup.okhttp3:okhttp:5.5.1"); implementation("org.json:json:20250517"); implementation("com.google.zxing:core:3.6.0") }
        }
        // iPhone vero e iPhone finto del Mac: stesso codice, scritto due volte perché ogni bersaglio vuole il suo elenco di cartelle.
        for (s in listOf(iosArm64Main, iosSimulatorArm64Main)) s {
            kotlin.srcDirs(rootDir.resolve("ponte/java"), rootDir.resolve("ponte/ios"), rootDir.resolve("ponte/android"), rootDir.resolve("ponte/comune"), rootDir.resolve("ponte/iphone")); kotlin.srcDir(copiaIphone); kotlin.srcDir(dati); kotlin.srcDir(risorse)
            dependencies { implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.8.0"); implementation("org.jetbrains.kotlinx:atomicfu:0.33.0"); implementation("com.squareup.okio:okio:3.19.0") }
        }
    }
}

/** L'elenco dei file che servono per aprire l'app su un computer con Windows. */
tasks.register("classiPc") { val main = kotlin.jvm("pc").compilations.getByName("main"); val cp = files(main.output.allOutputs, main.runtimeDependencyFiles); val out = layout.buildDirectory.file("classi.txt"); dependsOn("pcMainClasses"); inputs.files(cp); outputs.file(out); doLast { out.get().asFile.writeText(cp.files.joinToString(";")) } }
