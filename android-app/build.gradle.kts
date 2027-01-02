import java.time.Duration
import java.util.Properties

import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.security.interfaces.ECPublicKey
import java.util.Base64
import java.net.URI
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.math.BigInteger
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

val distribuicao = providers.gradleProperty("distribuicao").orElse("apk").get()
if (distribuicao !in setOf("apk", "play")) {
    throw GradleException("Propriedade distribuicao inválida: \"$distribuicao\". Use \"apk\" (padrão) ou \"play\".")
}
val playBuild = distribuicao == "play"

fun publicBuildValue(name: String): String = providers.environmentVariable(name).orElse("").get()
fun javaLiteral(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r") + "\""
// Chaves PÚBLICAS dos outros três aplicativos, só para recusar. As de atualização do Barber Flow e do Salão não estão em
// repositório nenhum; para elas vale a trava de pasta (otherAppPath).
val otherAppsPublicKeys = mapOf(
    "Barber Flow, venda" to "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEOJ86XlW1KlVvjStzOzASs6RIVC1xWiYUwzgRpKWgX6eSupRDH3+ZfwEDX11PHdbsfuOZ/JW4FnbMrBriWnAUdQ==",
    "Salão em Dia, venda" to "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEKDL7lQExyGYGiTwk9GROG4Tfqvy9QzdPX9AnfC9axMd1ZKlpLlCqMUo5TgmENmwesqO71XYwjqh3vLflRfMcJw==",
    "Adega, venda" to "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAETKqD2F/HLiJ1WeCcI6L6LZ6IuraGAvI2DHV8bP5E3nt4azsi/Mq6SPlw/HOw1MO1G8L5Jo4OIqwL7RfSshoklw==",
    "Adega, atualização" to "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEiwlErTPAkQO5IpF/a+9AGQ+4Eq3maQx4bU6r1ui6pJ3Pu0A2PwfII0IBvboCTLqUDXuccxNv7FewjeYhuGQs6w==",
)
// Chaves públicas de venda versionadas em android-app/licensing-keys.json ({"<kid>": "<SPKI base64>"}).
// Arquivo ausente ou inválido derruba o build. `{}` (nenhuma chave) é aceito só no APK de teste: o Rango em Dia ainda não tem chave
// de venda própria, nenhum código ativa, e o APK de venda se recusa a sair (ver a trava antes de wantsReleaseBuild).
val licensingKeysText = providers.fileContents(layout.projectDirectory.file("licensing-keys.json")).asText
val publicLicenseKeys: String = run {
    val raw = try {
        licensingKeysText.get().trimStart('\uFEFF').trim()
    } catch (_: Exception) {
        throw GradleException("android-app/licensing-keys.json não foi encontrado. Ele guarda as chaves públicas de venda (kid -> SPKI base64).")
    }
    if (raw.isEmpty()) throw GradleException("android-app/licensing-keys.json está vazio.")
    // Chave de teste antiga (kid bf-teste-2026-09-a): recusada pelo nome E pelo conteúdo, para que trocar só o
    // kid no arquivo não a faça passar. É uma chave PÚBLICA (a privada nunca esteve neste repositório).
    val retiredKid = "bf-teste-2026-09-a"
    val retiredPublicKey = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEuJt3+f74n0f6g6/dY6OolWEd+LF0AIbPNuGzNRW0KBilXpnnghviqCflMPxB76MgWqcaxXwseC4WZH/BuYtyjg=="
    val canonical: Map<String, String> = try {
        require(raw.length <= 16_384)
        val values = groovy.json.JsonSlurper().parseText(raw) as Map<*, *>
        require(values.size in 0..16)
        val curve = AlgorithmParameters.getInstance("EC").apply {
            init(ECGenParameterSpec("secp256r1"))
        }.getParameterSpec(ECParameterSpec::class.java)
        values.entries.associate { (id, value) ->
            require(id is String && id.length in 1..128 && value is String)
            val key = KeyFactory.getInstance("EC").generatePublic(
                X509EncodedKeySpec(Base64.getDecoder().decode(value))) as ECPublicKey
            require(key.params.curve == curve.curve && key.params.generator == curve.generator && key.params.order == curve.order && key.params.cofactor == curve.cofactor)
            id to Base64.getEncoder().encodeToString(key.encoded)
        }
    } catch (_: Exception) {
        throw GradleException("android-app/licensing-keys.json deve conter só kid -> chave pública EC P-256 em SPKI base64.")
    }
    if (canonical.containsKey(retiredKid) || canonical.containsValue(retiredPublicKey)) {
        throw GradleException("android-app/licensing-keys.json contém a chave de teste antiga ($retiredKid). Ela nunca pode entrar num APK; use só a chave de venda.")
    }
    // Chaves PÚBLICAS de venda dos outros três aplicativos: um código deles nunca pode liberar o Rango em Dia. O nome tem de ser
    // próprio (rango-) e o conteúdo não pode ser o de nenhum deles, para que trocar só o kid não os faça passar.
    for ((appName, known) in otherAppsPublicKeys) {
        if (canonical.containsValue(known)) {
            throw GradleException("android-app/licensing-keys.json tem a chave de outro aplicativo ($appName). O Rango em Dia só aceita chave própria.")
        }
    }
    canonical.keys.firstOrNull { !it.startsWith("rango-") }?.let {
        throw GradleException("android-app/licensing-keys.json tem a chave \"$it\". O Rango em Dia só aceita chave própria, com nome começado por rango-.")
    }
    groovy.json.JsonOutput.toJson(canonical)
}

// O Rango em Dia ainda não tem canal de atualização: nenhum endereço fica gravado aqui. Criar um depende da autorização do Gabriel.

fun validateUpdateManifestUrl(url: String) {
    try {
        val uri = URI(url)
        require(url.length in 1..2048 && url.none { it.isWhitespace() || it.code < 32 })
        require(
            uri.scheme == "https" &&
                !uri.host.isNullOrBlank() &&
                uri.userInfo == null &&
                uri.rawUserInfo == null &&
                !uri.rawAuthority.orEmpty().contains('@') &&
                uri.fragment == null &&
                uri.rawFragment == null &&
                uri.port in listOf(-1, 443),
        )
        require(!otherAppPath.containsMatchIn(url)) // o canal de outro aplicativo nunca serve a este
    } catch (_: Exception) {
        throw GradleException("Update inputs require HTTPS and a base64 SPKI public EC P-256 key.")
    }
}

fun validateUpdatePublicKey(publicKey: String): String = try {
    require(publicKey.length in 1..1024 && publicKey.none { it.isWhitespace() || it.code < 32 })
    require(publicKey !in otherAppsPublicKeys.values)
    val key = KeyFactory.getInstance("EC").generatePublic(
        X509EncodedKeySpec(Base64.getDecoder().decode(publicKey)),
    ) as ECPublicKey
    val curve = AlgorithmParameters.getInstance("EC").apply {
        init(ECGenParameterSpec("secp256r1"))
    }.getParameterSpec(ECParameterSpec::class.java)
    require(
        key.params.curve == curve.curve &&
            key.params.generator == curve.generator &&
            key.params.order == curve.order &&
            key.params.cofactor == curve.cofactor,
    )
    // De novo, já no formato único: sem o "==" do fim, a mesma chave passaria na comparação de cima.
    Base64.getEncoder().encodeToString(key.encoded).also { require(it !in otherAppsPublicKeys.values) }
} catch (_: Exception) {
    throw GradleException("Update inputs require HTTPS and a base64 SPKI public EC P-256 key.")
}

// Trava do Rango em Dia: nunca assinar com as chaves dos outros três aplicativos. Confere o nome cru, o caminho absoluto,
// o canônico (expande nome curto 8.3) e o real (resolve junção/atalho), aceitando "BarberFlow", "Barber Flow",
// "barber-flow" e "barber_flow". Roda antes de abrir qualquer arquivo da pasta.
val otherAppPath = Regex("barber[\\s_-]*flow|sal[aã]o[\\s_-]*em[\\s_-]*dia|sal[aã]o[\\s_-]*app|adega[\\s_-]*(flow|bot)", RegexOption.IGNORE_CASE)
fun pointsToOtherApp(raw: String, target: java.io.File): Boolean =
    otherAppPath.containsMatchIn(raw) ||
        otherAppPath.containsMatchIn(target.absolutePath) ||
        runCatching { otherAppPath.containsMatchIn(target.canonicalPath) }.getOrDefault(false) ||
        runCatching { otherAppPath.containsMatchIn(target.toPath().toRealPath().toString()) }.getOrDefault(false)
fun refuseOtherAppKeys(): Nothing = throw GradleException("Esta pasta é de outro aplicativo. O Rango em Dia tem chaves próprias em Documents\\RangoEmDia-Release; nunca assine o Rango em Dia com a chave dos outros.")

val releaseDir: java.io.File? = providers.environmentVariable("RANGO_EM_DIA_RELEASE_DIR").orNull
    ?.takeIf { it.isNotBlank() }
    ?.let { raw ->
        val dir = file(raw)
        if (pointsToOtherApp(raw, dir)) refuseOtherAppKeys()
        dir
    }
val releaseProps: java.io.File? = releaseDir?.resolve("keystore.properties")?.takeIf { it.isFile }
// keystore.properties pode apontar storeFile para fora da pasta (absoluto, "..\\" ou atalho): a trava vale
// também para o arquivo que vai assinar e para os próprios arquivos da pasta.
val releaseStoreFile: java.io.File? = releaseProps?.let { props ->
    if (pointsToOtherApp(props.path, props)) refuseOtherAppKeys()
    val storeName = Properties().apply { props.inputStream().use { load(it) } }.getProperty("storeFile", "release.keystore")
    val store = releaseDir!!.resolve(storeName)
    if (pointsToOtherApp(storeName, store)) refuseOtherAppKeys()
    store
}
val hasReleaseSigning = releaseStoreFile?.isFile == true
val wantsReleaseBuild = gradle.startParameter.taskNames.any { task ->
    val name = task.substringAfterLast(':').lowercase()
    (name.startsWith("assemble") || name.startsWith("bundle") || name.startsWith("package")) && name.contains("release")
}

val envUpdateManifestUrl = publicBuildValue("RANGO_EM_DIA_UPDATE_MANIFEST_URL")
val envUpdatePublicKey = publicBuildValue("RANGO_EM_DIA_UPDATE_PUBLIC_KEY")

// Debug nunca lê chave-atualizacao.pub de RANGO_EM_DIA_RELEASE_DIR: fica vazio (NotConfigured),
// salvo quando RANGO_EM_DIA_UPDATE_PUBLIC_KEY for definida explicitamente. Na distribuição Play
// o autoatualizador fica desligado e as entradas são sempre vazias nos dois buildTypes.
val debugUpdatePublicKey: String = if (!playBuild && envUpdatePublicKey.isNotEmpty()) {
    validateUpdatePublicKey(envUpdatePublicKey)
} else {
    ""
}
val debugUpdateManifestUrl: String = if (!playBuild && debugUpdatePublicKey.isNotEmpty()) {
    if (envUpdateManifestUrl.isEmpty()) throw GradleException("RANGO_EM_DIA_UPDATE_PUBLIC_KEY sem RANGO_EM_DIA_UPDATE_MANIFEST_URL: o Rango em Dia não tem canal de atualização padrão.")
    envUpdateManifestUrl.also { validateUpdateManifestUrl(it) }
} else {
    ""
}

// Release (APK) exige a URL em RANGO_EM_DIA_UPDATE_MANIFEST_URL (não há padrão) e lê somente
// chave-atualizacao.pub de RANGO_EM_DIA_RELEASE_DIR (ou cai para RANGO_EM_DIA_UPDATE_PUBLIC_KEY).
// Na distribuição Play fica vazio e a trava da chave de atualização não se aplica.
val releaseUpdateManifestUrl: String = if (playBuild) {
    ""
} else {
    if (envUpdateManifestUrl.isNotEmpty()) validateUpdateManifestUrl(envUpdateManifestUrl)
    envUpdateManifestUrl
}

val releaseUpdatePubFile: java.io.File? = if (playBuild) {
    null
} else {
    releaseDir?.resolve("chave-atualizacao.pub")?.takeIf { it.isFile }
        ?.also { if (pointsToOtherApp(it.path, it)) refuseOtherAppKeys() }
}
val releaseUpdatePublicKeyRaw: String = when {
    playBuild -> ""
    releaseUpdatePubFile != null -> {
        if (releaseUpdatePubFile.length() > 4096L) {
            throw GradleException("Update inputs require HTTPS and a base64 SPKI public EC P-256 key.")
        }
        releaseUpdatePubFile.readText(Charsets.UTF_8).trimStart('\uFEFF').trim()
    }
    envUpdatePublicKey.isNotEmpty() -> envUpdatePublicKey
    else -> ""
}
val releaseUpdatePublicKey: String = if (releaseUpdatePublicKeyRaw.isNotEmpty()) {
    validateUpdatePublicKey(releaseUpdatePublicKeyRaw)
} else {
    ""
}
// O que falta para gerar a versão de venda; null = nada.
val releaseProblem: String? = when {
    publicLicenseKeys == "{}" ->
        "O Rango em Dia ainda não tem chave de venda própria: ninguém conseguiria ativar este APK. Criar a chave depende da autorização do Gabriel."
    !hasReleaseSigning -> "Para gerar o APK de venda, defina RANGO_EM_DIA_RELEASE_DIR com a pasta que tem release.keystore e keystore.properties."
    !playBuild && releaseUpdateManifestUrl.isEmpty() ->
        "Para gerar o APK de venda falta o canal de atualização (RANGO_EM_DIA_UPDATE_MANIFEST_URL). Criar o canal depende da autorização do Gabriel."
    !playBuild && releaseUpdatePublicKey.isEmpty() ->
        "Para gerar o APK de venda falta a chave pública de atualização (chave-atualizacao.pub). " +
            "Confira se RANGO_EM_DIA_RELEASE_DIR aponta para a pasta RangoEmDia-Release; se os arquivos sumiram, " +
            "restaure a cópia de segurança (pen drive) dessa pasta. Não crie outra chave: os aparelhos instalados recusam."
    else -> null
}
if (wantsReleaseBuild) releaseProblem?.let { throw GradleException(it) }
// O nome digitado não basta: "assemble", "build" e "installRelease" também empacotam a versão de venda. Aqui a trava olha as tarefas
// que vão mesmo rodar. Teste e lint da versão de venda não empacotam nada e continuam livres.
val releasePackagingTasks = setOf("packageRelease", "assembleRelease", "installRelease", "packageReleaseBundle", "signReleaseBundle", "bundleRelease")
gradle.taskGraph.whenReady {
    if (allTasks.any { it.project == project && it.name in releasePackagingTasks }) releaseProblem?.let { throw GradleException(it) }
}

android {
    namespace = "com.barberflow.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.robopedidos.app"
        minSdk = 26
        targetSdk = if (playBuild) 36 else 35
        // Um número por entrega (teste-17 = 17): o Android recusa voltar a uma versão mais velha, que leria errado o dia da volta,
        // e a atualização não conta como "o celular parou o robô".
        val entrega = 41
        versionCode = entrega
        versionName = "1.0.14"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "LICENSE_KEYS_JSON", javaLiteral(publicLicenseKeys))
        // Modo "robô ligado" (serviço em primeiro plano, ADR-0011): reforço removível. A versão da Play Store
        // sai com false; o robô (aviso, vigia, religar) funciona igual sem ele. Um só ponto de uso: KeepAlive.
        if (playBuild) {
            buildConfigField("boolean", "KEEP_ALIVE_FGS", "false")
            buildConfigField("boolean", "PLAY_DISTRIBUTION", "true")
            buildConfigField("boolean", "SELF_UPDATE_ENABLED", "false")
            buildConfigField("boolean", "DIRECT_BATTERY_EXEMPTION", "false")
        } else {
            buildConfigField("boolean", "KEEP_ALIVE_FGS", "true")
            buildConfigField("boolean", "PLAY_DISTRIBUTION", "false")
            buildConfigField("boolean", "SELF_UPDATE_ENABLED", "true")
            buildConfigField("boolean", "DIRECT_BATTERY_EXEMPTION", "true")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    if (hasReleaseSigning) {
        val props = Properties().apply { releaseProps!!.inputStream().use { load(it) } }
        signingConfigs {
            create("release") {
                storeFile = releaseStoreFile!!
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        debug {
            buildConfigField("String", "UPDATE_MANIFEST_URL", javaLiteral(debugUpdateManifestUrl))
            buildConfigField("String", "UPDATE_PUBLIC_KEY", javaLiteral(debugUpdatePublicKey))
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
            buildConfigField("String", "UPDATE_MANIFEST_URL", javaLiteral(releaseUpdateManifestUrl))
            buildConfigField("String", "UPDATE_PUBLIC_KEY", javaLiteral(releaseUpdatePublicKey))
        }
    }
    if (playBuild) {
        sourceSets.getByName("debug").manifest.srcFile("src/play/AndroidManifest.xml")
        sourceSets.getByName("release").manifest.srcFile("src/play/AndroidManifest.xml")
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isIncludeAndroidResources = true }
    // Na versão Play o RoboLigadoService sai do manifesto e nunca é iniciado (KEEP_ALIVE_FGS = false, só KeepAlive
    // o liga): o aviso de startForeground sem foregroundServiceType é sobre um serviço que não existe ali.
    if (playBuild) lint { disable += "ForegroundServiceType" }
}

// O pacote da Play sai com outro nome (android-app-play-release.aab/.apk): assim ele nunca se passa pelo APK de venda
// (android-app-release.apk) na receita de release nem no manifesto de atualização dos clientes.
if (playBuild) base { archivesName.set("android-app-play") }

// Fatiamento da suite (ver a tarefa Test abaixo): a fatia de uma classe depende so do nome da classe de NIVEL SUPERIOR
// (o "$..." de classe interna e cortado), entao uma classe e as internas dela caem sempre na mesma fatia.
fun fatiaDaClasse(arquivoClass: String, fatias: Int): Int {
    val nome = arquivoClass.removeSuffix(".class").replace('/', '.').substringBefore('$')
    val resumo = MessageDigest.getInstance("MD5").digest(nome.toByteArray(Charsets.UTF_8))
    return BigInteger(1, resumo).mod(BigInteger.valueOf(fatias.toLong())).toInt()
}

// Classes de teste com @GraphicsMode(NATIVE) (Robolectric desenha de verdade): o desenho nativo gasta memoria FORA do heap,
// que o maxHeapSize nao segura (ver a tarefa Test). Detecta lendo o bytecode ja compilado (a anotacao e o valor NATIVE no
// atributo RuntimeVisibleAnnotations), nao o texto do fonte: acha a anotacao escrita de qualquer jeito (import, nome
// completo) mas SO a que esta na CLASSE (e a herdada de uma superclasse da suite). Anotacao em METODO e o
// robolectric.properties nao entram: uma classe que so tenha @GraphicsMode(NATIVE) num metodo cai no grupo "comum", numa
// fatia comum, e o pico de memoria do desenho nativo pode voltar (o que o grupo existe para evitar). Anote a CLASSE.
val ANOTACAO_GRAPHICS_MODE = "Lorg/robolectric/annotation/GraphicsMode;"

class InfoClasse(val nome: String, val superclasse: String?, val nativaDireta: Boolean)

fun lerValorDeAnotacao(d: DataInputStream, utf8: Array<String?>, naGraphicsMode: Boolean): Boolean =
    when (d.readUnsignedByte().toChar()) {
        'e' -> { d.readUnsignedShort(); val valor = utf8[d.readUnsignedShort()]; naGraphicsMode && valor == "NATIVE" }
        '@' -> { lerAnotacao(d, utf8); false }
        '[' -> { repeat(d.readUnsignedShort()) { lerValorDeAnotacao(d, utf8, false) }; false }
        else -> { d.skipBytes(2); false }
    }

fun lerAnotacao(d: DataInputStream, utf8: Array<String?>): Boolean {
    val tipo = utf8[d.readUnsignedShort()]
    var nativa = false
    repeat(d.readUnsignedShort()) {
        d.readUnsignedShort()
        if (lerValorDeAnotacao(d, utf8, tipo == ANOTACAO_GRAPHICS_MODE)) nativa = true
    }
    return nativa
}

fun lerClasse(bytes: ByteArray): InfoClasse {
    val d = DataInputStream(ByteArrayInputStream(bytes))
    d.skipBytes(8)
    val n = d.readUnsignedShort()
    val utf8 = arrayOfNulls<String>(n)
    val classe = IntArray(n)
    var i = 1
    while (i < n) {
        when (val tag = d.readUnsignedByte()) {
            1 -> utf8[i] = d.readUTF()
            7 -> classe[i] = d.readUnsignedShort()
            8, 16, 19, 20 -> d.skipBytes(2)
            3, 4, 9, 10, 11, 12, 17, 18 -> d.skipBytes(4)
            15 -> d.skipBytes(3)
            5, 6 -> { d.skipBytes(8); i++ }
            else -> throw GradleException("Constante $tag desconhecida num .class de teste")
        }
        i++
    }
    d.skipBytes(2)
    val esta = utf8[classe[d.readUnsignedShort()]]!!
    val superIndice = d.readUnsignedShort()
    val superclasse = if (superIndice == 0) null else utf8[classe[superIndice]]
    d.skipBytes(2 * d.readUnsignedShort())
    // Campos e metodos: os atributos deles, inclusive @GraphicsMode num METODO, sao pulados de proposito (so a anotacao da
    // classe vale; ver o comentario acima). Uma classe anotada so num metodo cai no grupo "comum".
    repeat(2) {
        repeat(d.readUnsignedShort()) {
            d.skipBytes(6)
            repeat(d.readUnsignedShort()) { d.skipBytes(2); d.skipBytes(d.readInt()) }
        }
    }
    var nativa = false
    repeat(d.readUnsignedShort()) {
        val nomeAtributo = utf8[d.readUnsignedShort()]
        val tamanho = d.readInt()
        if (nomeAtributo == "RuntimeVisibleAnnotations") {
            repeat(d.readUnsignedShort()) { if (lerAnotacao(d, utf8)) nativa = true }
        } else {
            d.skipBytes(tamanho)
        }
    }
    return InfoClasse(esta, superclasse, nativa)
}

// Nomes (com ponto) das classes de NIVEL SUPERIOR que sao nativas: a propria classe, uma interna dela ou uma subclasse
// de classe nativa. A familia inteira (a de fora e as internas) fica no mesmo grupo, como no fatiamento.
fun familiasNativas(raizes: Iterable<File>): Set<String> {
    val infos = raizes.filter { it.isDirectory }.flatMap { raiz ->
        raiz.walkTopDown().filter { it.isFile && it.name.endsWith(".class") }.map { lerClasse(it.readBytes()) }.toList()
    }
    val porNome = infos.associateBy { it.nome }
    fun nativa(inicio: InfoClasse): Boolean {
        var c: InfoClasse? = inicio
        var voltas = 0
        while (c != null && voltas++ < 64) {
            if (c.nativaDireta) return true
            c = c.superclasse?.let { porNome[it] }
        }
        return false
    }
    return infos.filter { nativa(it) }.map { it.nome.replace('/', '.').substringBefore('$') }.toSet()
}

// Teste que trava não pode mais consumir o CI inteiro em silêncio: no CI (Linux) a tarefa travou 30 min sem
// imprimir nada. Nome de cada teste ao começar/terminar + teto de 30 min + log de download do Robolectric.
tasks.withType<Test>().configureEach {
    // 18/12/2026: a suíte passou de ~1.400 testes e estourava os 15 min locais por volta do teste 1.390 (CI roda 2 forks).
    // O teto continua: é ele que mata teste pendurado.
    timeout.set(Duration.ofMinutes(30))
    // O worker de teste vem com 512 MB por padrão e cada teste Robolectric de sandbox novo (FreshSandboxRunner) deixa
    // classes carregadas: perto do fim da suíte o heap fica 99% cheio e o GC roda sem parar (1.337 coletas completas
    // vistas no jstack), o teste "trava" até o teto de 15 min. 1 GB dá folga sem mudar nenhum teste.
    // 16/12/2026 23h: com 779 testes, 1 GB também encheu no CI (OutOfMemoryError + estouro dos 15 min). Um JVM
    // novo a cada 50 classes devolve a memória das sandboxes antigas; 2 GB dá folga dentro de cada lote.
    maxHeapSize = "2g"
    // 19 e 21/12/2026 (vindo do Barber Flow 2044fb7): com os testes da tela Clientes, um JVM com 25 classes enchia os 2 GB e o
    // coletor de lixo rodava sem parar (o teste parecia travado até o teto). Cada JVM de teste só devolve memória ao morrer.
    // Com pouca memória livre no computador, TEST_POR_PROCESSO baixa esse número (23/12/2026: 12 classes de tela chegaram a 4,8 GB).
    forkEvery = System.getenv("TEST_POR_PROCESSO")?.toLongOrNull() ?: 12
    // 18/12/2026 (vindo do Barber Flow 8044184): no CI (Linux, 4 núcleos, 16 GB) roda 2 processos de teste ao mesmo
    // tempo, cada um um JVM separado, sem estado estático compartilhado. Na máquina local continua 1, para não pesar o PC.
    if (System.getenv("CI") == "true") maxParallelForks = 2

    // 21/12/2026: com os ~3.000 testes (a tela Clientes trouxe ~1.500) o runner de 16 GB passou de 7,5 GB para 15,3 GB
    // usados em 3 minutos (0,7 GB livres) e caiu sem log no meio de ClientesAndBookingDefectsTest; sem a tela Clientes o
    // pico ja era 12,6 GB. A suite roda em N fatias, cada uma no seu runner: TEST_SHARDS=N e TEST_SHARD=i (0 a N-1).
    // Cada classe de teste de NIVEL SUPERIOR cai em exatamente uma fatia (MD5 do nome, modulo N, sem o "$..." das classes
    // internas: elas ficam no classpath e vao junto da classe de fora). Sem as variaveis roda tudo, como sempre.
    // Dividir ao meio nao bastou (run do 7f5887e): as duas fatias foram a ~15 GB no mesmo minuto em que rodavam as 11
    // classes com @GraphicsMode(NATIVE) (desenho de verdade, memoria fora do heap que o maxHeapSize nao segura), uma
    // delas caiu com 98 MB livres. TEST_GRUPO separa essas classes: "nativo" roda so elas, um JVM por classe e um
    // processo por vez (forkEvery=1, maxParallelForks=1); "comum" roda todas as outras (e e o que se fatia). Sem
    // TEST_GRUPO, tudo junto como sempre. Os dois filtros se combinam (grupo E fatia).
    // A fatia ou o grupo que roda 0 testes FALHA (um check que nao testou nada tem cara de verde) e escreve a lista de
    // classes que rodou em build/test-shard/, que o CI confere (fatias 0..N-1 do grupo comum + o grupo nativo, sem repeticao).
    val fatiaTexto = System.getenv("TEST_SHARD")?.trim().orEmpty()
    val fatiasTexto = System.getenv("TEST_SHARDS")?.trim().orEmpty()
    val grupoTexto = System.getenv("TEST_GRUPO")?.trim().orEmpty()
    if (grupoTexto !in setOf("", "nativo", "comum")) {
        throw GradleException("TEST_GRUPO=\"$grupoTexto\" invalido: use \"nativo\", \"comum\" ou deixe vazio (tudo).")
    }
    val fatiado = fatiaTexto.isNotEmpty() || fatiasTexto.isNotEmpty()
    if (fatiado || grupoTexto.isNotEmpty()) {
        val fatia = if (fatiado) fatiaTexto.toIntOrNull() else 0
        val fatias = if (fatiado) fatiasTexto.toIntOrNull() else 1
        if (fatia == null || fatias == null || fatias < 1 || fatia !in 0 until fatias) {
            throw GradleException(
                "TEST_SHARD=\"$fatiaTexto\" e TEST_SHARDS=\"$fatiasTexto\" invalidos: use os dois, inteiros, com 0 <= TEST_SHARD < TEST_SHARDS."
            )
        }
        val grupo = grupoTexto.ifEmpty { "todos" }
        if (grupo == "nativo") {
            // Um JVM novo por classe e um so por vez: o que o desenho nativo pega fora do heap volta ao sistema a cada
            // classe. Cada classe leva ~10 a 135 s e o grupo passou de 22 min em 30/12/2026: teto proprio de 37 min (so protege
            // de travar), dentro dos 45 do job.
            forkEvery = 1
            maxParallelForks = 1
            timeout.set(Duration.ofMinutes(37))
        }
        // Sem isto a segunda fatia rodada na mesma maquina seria dada como UP-TO-DATE (o filtro por funcao nao e entrada).
        inputs.property("fatiaDeTestes", "$grupo/$fatia/$fatias")
        // Lido do bytecode so quando o filtro roda (depois da compilacao), e so se houver grupo.
        val nativas = lazy { familiasNativas(testClassesDirs.files) }
        include { arquivo ->
            if (arquivo.isDirectory || !arquivo.name.endsWith(".class")) {
                true
            } else {
                val caminho = arquivo.relativePath.pathString
                val familia = caminho.removeSuffix(".class").replace('/', '.').substringBefore('$')
                val grupoCerto = when (grupo) {
                    "nativo" -> familia in nativas.value
                    "comum" -> familia !in nativas.value
                    else -> true
                }
                grupoCerto && fatiaDaClasse(caminho, fatias) == fatia
            }
        }
        val executadas = ConcurrentHashMap<String, AtomicInteger>()
        addTestListener(object : TestListener {
            override fun beforeSuite(suite: TestDescriptor) {}
            override fun afterSuite(suite: TestDescriptor, result: TestResult) {}
            override fun beforeTest(testDescriptor: TestDescriptor) {}
            override fun afterTest(testDescriptor: TestDescriptor, result: TestResult) {
                val classe = testDescriptor.className ?: return
                if (result.resultType == TestResult.ResultType.SKIPPED) return
                executadas.computeIfAbsent(classe.substringBefore('$')) { AtomicInteger() }.incrementAndGet()
            }
        })
        val lista = project.layout.buildDirectory.file("test-shard/$name-$grupo-fatia-$fatia-de-$fatias.txt")
        doLast {
            val testes = executadas.values.sumOf { it.get() }
            val arquivo = lista.get().asFile
            arquivo.parentFile.mkdirs()
            arquivo.writeText(
                "grupo=$grupo fatia=$fatia de=$fatias classes=${executadas.size} testes=$testes\n" +
                    executadas.keys.sorted().joinToString("") { "$it\n" }
            )
            logger.lifecycle("GRUPO $grupo, FATIA $fatia/$fatias: ${executadas.size} classes, $testes testes (lista em $arquivo)")
            if (nativas.isInitialized()) logger.lifecycle("Classes de desenho nativo detectadas na suite: ${nativas.value.size} ${nativas.value.sorted()}")
            if (testes == 0) {
                throw GradleException("O grupo $grupo, fatia $fatia/$fatias, rodou 0 testes: nenhuma classe de teste caiu nele ou o filtro as tirou todas.")
            }
        }
    }
    systemProperty("robolectric.logging.enabled", "true")
    // DistributionFlagsTest confere as flags compiladas contra a distribuição desta chamada (apk ou play).
    systemProperty("rangoemdia.distribuicao", distribuicao)
    testLogging {
        events("started", "passed", "skipped", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStandardStreams = System.getenv("CI") == "true"
    }
}

dependencies {
    implementation(project(":licensing-core"))
    implementation(project(":cardapio-core"))
    implementation("com.google.dagger:hilt-android:2.52")
    ksp("com.google.dagger:hilt-compiler:2.52")
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation(project(":license-tool"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
}
