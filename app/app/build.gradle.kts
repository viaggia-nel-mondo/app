import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keys = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

// Chiave del formato .viaggio. Questa è di prova: quella delle versioni degli store non è pubblica, e le loro copie qui non si aprono.
val seal = providers.environmentVariable("COPIE_KEY").getOrElse("3eafe77787bfa4e86dae5b8cc8e50abdb7f0e57a245793986c726bd3eef887c5").trim().also { require(it.length == 64) }

val phone = hasProperty("phone")
// -Pplay: il pacchetto per Google Play (bundleRelease). Senza la ricerca nella posta, che Google lascia solo a chi supera verifiche apposta.
val play = hasProperty("play")
// -Pcontact=…: indirizzo pubblico del progetto. Orari e foto arrivano da servizi gratuiti che vogliono sapere a chi scrivere.
val contact = (findProperty("contact") as String?).orEmpty().trim()
if (play && contact.isEmpty() && gradle.startParameter.taskNames.any { "bundleRelease" in it }) error("Per Google Play serve -Pcontact=indirizzo pubblico del progetto")

android {
    namespace = "it.viaggio.giappone"
    compileSdk = 37
    buildToolsVersion = "37.0.0"
    defaultConfig {
        // Su Google Play il nome del pacchetto resta per sempre, quindi lì non parla del Giappone. L'APK tiene quello di prima: chi lo ha già continua ad aggiornarlo.
        applicationId = if (play) "it.viaggianelmondo.app" else "it.viaggio.giappone"
        minSdk = 26
        targetSdk = 36
        // Per Android sono due app diverse, con dati separati: chi ha l'APK porta i viaggi con una copia. Il numero in più distingue i due file.
        versionCode = if (play) 41 else 40
        versionName = "3.0.2"
        buildConfigField("String", "SEAL", "\"$seal\"")
        buildConfigField("boolean", "PLAY", "$play")
        buildConfigField("String", "CONTACT", "\"$contact\"")
        // Lo spazio di Google (Firestore, piano gratuito) dove stanno i viaggi condivisi, chiusi a chiave: è il nome di un progetto Firebase, scritto nella variabile d'ambiente STANZA. Vuoto: la condivisione non compare.
        buildConfigField("String", "ROOM", "\"${providers.environmentVariable("STANZA").getOrElse("").trim()}\"")
        ndk { abiFilters += if (phone) listOf("arm64-v8a") else listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }
    signingConfigs {
        if (keys.isNotEmpty()) create("release") {
            storeFile = file(keys.getProperty("storeFile"))
            storePassword = keys.getProperty("storePassword")
            keyAlias = keys.getProperty("keyAlias")
            keyPassword = keys.getProperty("storePassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            if (keys.isNotEmpty()) signingConfig = signingConfigs.getByName("release")
        }
    }
    if (play) sourceSets.getByName("release").manifest.srcFile("src/play/AndroidManifest.xml")
    buildFeatures { compose = true; buildConfig = true }
    // L'app è in italiano: le ottanta lingue delle librerie peserebbero solo sul file.
    androidResources { localeFilters += listOf("it", "en") }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // -Pphone: solo telefoni a 64 bit, per un file sotto i 30 MB; codice e librerie restano sempre compressi.
    packaging { jniLibs.useLegacyPackaging = true; dex.useLegacyPackaging = true; resources.excludes += listOf("META-INF/{AL2.0,LGPL2.1,DEPENDENCIES,LICENSE*,NOTICE*,INDEX.LIST}", "META-INF/versions/**") }
    testOptions { unitTests.isReturnDefaultValues = true; unitTests.all { it.systemProperty("live", System.getProperty("live") ?: "false"); it.testLogging { showStandardStreams = true }; it.maxParallelForks = 4 } }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material:material-icons-core:1.7.8")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.camera:camera-camera2:1.7.0")
    implementation("androidx.camera:camera-lifecycle:1.7.0")
    implementation("androidx.camera:camera-view:1.7.0")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("org.maplibre.gl:android-sdk-opengl:13.8.1")
    implementation("dev.chrisbanes.haze:haze:1.7.3")
    // Codici dei biglietti e testo degli screenshot: tutto sul telefono.
    implementation("com.google.zxing:core:3.6.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // Accesso con Google: solo per la cartella riservata all'app nel Drive dell'utente.
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}