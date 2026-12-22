# Rango em Dia, Fase 0 (base separada) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Fazer desta pasta um aplicativo próprio, o Rango em Dia, que instala ao lado do Barber Flow, do Salão em Dia e do Adega Flow sem tocar em nada deles.

**Architecture:** Cópia do código publicado da Adega (`85a3df2`, versão 0.4.4) com a identidade trocada: o que o celular e a pessoa enxergam muda, e o pacote Kotlin `com.barberflow.app` fica igual, para trazer correções da Adega. Nenhuma regra de pedido muda nesta fase: por dentro ele ainda é a Adega.

**Tech Stack:** Kotlin 2.0.21, Android Gradle Plugin 8.13.2, Jetpack Compose, Room, JUnit 4, Robolectric.

**Spec:** `docs/superpowers/specs/2026-12-22-robo-restaurante-design.md` (§7, fase 0)

**Roteiro das fases** (cada uma ganha o próprio plano ao começar): 0 identidade (este) · 1 cardápio, conta e horários (`2026-12-22-rango-em-dia-fase1-cardapio.md`) · 2 conversa no "Testar o robô", com os 15 modelos · 3 telas e primeira vez · 4 pedido, cozinha, entrega e retirada, banco · 5 tirar o que é de adega, cópia de segurança · 6 celular real.

## Global Constraints

- `applicationId = "com.robopedidos.app"`. É neutro de propósito: se o nome tiver de mudar, o aplicativo instalado continua atualizando. `namespace` continua `com.barberflow.app`.
- `versionCode = 1`, `versionName = "0.1.0"`. Nome visível `Rango em Dia`; serviço de notificações `Rango em Dia — mensagens`.
- Cor `#445C2B` (texto escuro `#34481F`, claro `#E9EFDF`).
- Banco `rango-em-dia.db`. Variáveis de ambiente com prefixo `RANGO_EM_DIA_`. Pasta de chaves, só como nome: `Documents\RangoEmDia-Licencas`.
- **Nenhuma chave é criada, lida ou copiada.** `android-app/licensing-keys.json` fica `{}`. A chave da Adega (`af-venda-2026-12`) não pode sobrar. Nunca abrir `*.pk8`, `keystore.properties`, `.env*`, `BarberFlow-Licencas`, `SalaoEmDia-Licencas`, `AdegaFlow-Licencas`.
- **Sem canal de atualização:** nenhum endereço de repositório no aplicativo. Os scripts de publicação citam `BielWeed/rango-em-dia`, que não existe, e param sem chave. Criar repositório, chave ou publicar depende do sim do Gabriel.
- Git só local, sem remoto e sem push. `adega-bot`, `barber-flow` e `salao-app` são somente leitura.
- Gradle só pela fila de `C:/rt/gradle-duas-vagas.md`, com `--no-daemon`, nunca `--stop`; pegar e soltar a vaga no mesmo script; nunca apagar vaga alheia. `java.io.tmpdir` do Robolectric em `C:\rt\ff`, apagado ao terminar.
- No Bash, não usar o operador de "e" duplo.
- Commits terminam com `Co-Authored-By: Claude Opus 5.6 <noreply@anthropic.com>`.

## Review Focus

1. Código de ativação da Adega, do Barber ou do Salão digitado no Rango em Dia: recusado (Task 2).
2. Alguém gera o APK de venda antes de existir chave própria: a construção para com uma frase clara (Task 2).
3. Cópia de segurança de um dos outros três aberta no Rango em Dia: recusada, sem mexer no banco (Task 3).
4. Pasta de chaves de outro aplicativo apontada por engano, por nome, caminho ou atalho: recusada antes de abrir qualquer arquivo (Task 2).
5. Rango em Dia e Adega no mesmo celular: ícones, dados e avisos separados (Task 5).

---

### Task 1: Trazer o código da Adega

**Files:**
- Create: tudo de `git -C C:/Users/Gabriel/Documents/adega-bot archive 85a3df2`, exceto: `docs`, `.env.example`, `.galeria-suporte`, `.kiro`, `.zcode`, `.github`, `termux`, `scripts/painel`, `scripts/barber-flow.ps1`, `ADEGA-LEIA.md`, `PROXIMO-PASSO.md`, `PAINEL-Worktrees.md`, `README.md`, `relatorio-instalacao.json`, `teste-retorno.txt`
- Create: `BASE-LEIA.md` (de qual projeto e SHA veio, o que ficou de fora, como trazer uma correção: sempre da Adega para cá, nunca o contrário)

- [ ] **Step 1:** Extrair o arquivo com as exclusões, num diretório temporário novo, conferir e copiar para a raiz.
- [ ] **Step 1b:** `docs/adega/roteiro-conversa.md` vem junto: o teste `RoteiroTranscriptTest` lê esse arquivo. Sai na fase 5.
- [ ] **Step 2: Conferir que nada sensível veio.** `git ls-files -o --exclude-standard` não pode listar `*.pk8`, `*.keystore`, `*.jks`, `keystore.properties`, `.env*`, `registro.csv`. Esperado: nenhuma linha.
- [ ] **Step 3: Commit** `Base: codigo da Adega 0.4.4 (85a3df2), ainda sem identidade propria`. Este commit é a referência para comparar tudo o que mudar depois.

### Task 2: Identidade de construção, travas e nenhuma chave

**Files:**
- Modify: `settings.gradle.kts` (`rootProject.name = "RangoEmDia"`), `android-app/build.gradle.kts`, `android-app/licensing-keys.json`, `android-app/src/main/AndroidManifest.xml`, `update/UpdateDownloader.kt` (`USER_AGENT = "RangoEmDia"`), `data/AppDatabase.kt` (`DATABASE_NAME`), `scripts/*.sh`, `scripts/*.ps1`
- Modify: `license-tool/src/main/kotlin/com/barberflow/licensetool/{Main,KeyVault,UpdateKeyVault}.kt` (pasta `RangoEmDia-Licencas`, exemplo `rango-venda-AAAA-MM`)
- Rename: `Gerar-Codigo-Adega-Flow.bat` → `Gerar-Codigo-Rango-em-Dia.bat`
- Test: `IdentityTest.kt`, `activation/ActivationRuntimeTest.kt`, `data/FreshInstallDatabaseTest.kt`, testes do `license-tool` que citam a pasta

**Interfaces:**
- Produces: `BuildConfig.APPLICATION_ID == "com.robopedidos.app"`, `BuildConfig.LICENSE_KEYS_JSON == "{}"`, `AppDatabase.DATABASE_NAME == "rango-em-dia.db"`, variáveis `RANGO_EM_DIA_RELEASE_DIR`, `RANGO_EM_DIA_UPDATE_MANIFEST_URL`, `RANGO_EM_DIA_UPDATE_PUBLIC_KEY`

- [ ] **Step 1: Testes que falham**

```kotlin
// IdentityTest
@Test fun identidadePropria() {
    assertEquals("com.robopedidos.app", BuildConfig.APPLICATION_ID)
    assertEquals("RangoEmDia", UpdateDownloader.USER_AGENT)
    assertEquals("rango-em-dia.db", AppDatabase.DATABASE_NAME)
}
// ActivationRuntimeTest: no lugar dos testes que afirmam a chave af-venda-2026-12
@Test fun nasceSemNenhumaChaveDeVenda() {
    assertEquals("{}", BuildConfig.LICENSE_KEYS_JSON)
    assertTrue(ActivationRuntime.publicKeys().isEmpty())
}
@Test fun chavesDosOutrosAplicativosNaoEntram() {
    for (kid in listOf("bf-venda", "af-venda", "sed-venda")) assertFalse(BuildConfig.LICENSE_KEYS_JSON.contains(kid))
}
```

- [ ] **Step 2: Ver falhar.** `./gradlew.bat --no-daemon :android-app:testDebugUnitTest --tests "com.barberflow.app.IdentityTest" --tests "com.barberflow.app.activation.ActivationRuntimeTest"` → FAIL.
- [ ] **Step 3: `build.gradle.kts`**
  - `licensing-keys.json`: `{}` é aceito. Tamanho permitido `0..16`. As demais conferências continuam, e só entra chave com nome próprio (`rango-`); o conteúdo das três chaves públicas dos outros também é recusado, para trocar o nome não bastar
  - Versão de venda (`wantsReleaseBuild`) com zero chaves: `GradleException("O Rango em Dia ainda não tem chave de venda própria. Sem ela ninguém conseguiria ativar. A criação da chave depende da autorização do Gabriel.")`. Vem antes da conferência de assinatura.
  - Canal: `defaultUpdateManifestUrl` some. Versão de venda fora da Play sem `RANGO_EM_DIA_UPDATE_MANIFEST_URL` para com mensagem equivalente. A de teste continua sem canal.
  - Trava de pasta: a expressão passa a recusar Barber Flow, Salão em Dia (com ou sem til), `salao-app`, Adega Flow e `adega-bot`, com os mesmos quatro modos de conferir caminho que já existem, e nome de função neutro (`pointsToOtherApp`, `refuseOtherAppKeys`). Mensagem: `"Esta pasta é de outro aplicativo. O Rango em Dia tem chaves próprias em Documents\\RangoEmDia-Licencas."`
- [ ] **Step 4: Trocar o resto dos nomes** da lista de arquivos e rodar os testes do Step 2 e `:license-tool:test` → PASS.
- [ ] **Step 4b: Nome antigo não sobra.** `IdentityTest.oNomeAntigoNaoSobra` lê o código, os scripts e os arquivos de construção e falha se achar "Food Flow", "foodflow" ou "Fogão" (o dono trocou o nome para Rango em Dia em 22/12).
- [ ] **Step 5: Provar as travas**, guardando a saída: (a) `:android-app:assembleRelease` sem nada → para com a frase da chave de venda; (b) com `RANGO_EM_DIA_RELEASE_DIR` apontando para uma pasta **vazia criada no scratchpad** chamada `AdegaFlow-Licencas` → para com "Esta pasta é de outro aplicativo". Não usar as pastas verdadeiras.
- [ ] **Step 6: Commit** `Rango em Dia: identidade propria, sem chave e sem canal`

### Task 3: Nome nas telas e cópia de segurança

**Files:**
- Modify: todo arquivo de `android-app/src/main` com "Adega Flow" como nome do aplicativo (hoje 22 arquivos; achar com `git grep -n "Adega Flow\|AdegaFlow\|adegaflow\|adega-flow"`), inclusive ações de intent `com.adegaflow.app.*`
- Modify: `LocalDataTransfer.kt` (marca `"application": "Rango em Dia"`; `NOT_ADEGA_FLOW` → `NOT_RANGO_EM_DIA("Arquivo não é uma cópia do Rango em Dia.")`)
- Test: os testes que afirmam esses textos

- [ ] **Step 1: Teste que falha**, em `LocalDataTransferTest`, com o mesmo auxiliar que os testes atuais usam para montar o arquivo:

```kotlin
@Test fun recusaCopiaDosOutrosTresAplicativos() {
    for (app in listOf("Barber Flow", "Salão em Dia", "Adega Flow"))
        assertEquals(BackupValidationError.NOT_RANGO_EM_DIA, erroAoValidar(copiaCom(application = app)))
}
```

- [ ] **Step 2:** Rodar `com.barberflow.app.LocalDataTransferTest` → FAIL.
- [ ] **Step 3:** Trocar os textos. Palavras de bebida, casco e "adega" como negócio ficam: saem nas fases 3 e 5.
- [ ] **Step 4:** Rodar as classes de teste alteradas → PASS. `git grep -n "Adega Flow\|AdegaFlow\|adegaflow\|ADEGA_FLOW" -- android-app license-tool scripts "*.kts" "*.bat"` → só sobram as linhas que falam do outro aplicativo de propósito (trava e recusa de cópia).
- [ ] **Step 5: Commit** `Rango em Dia: nome nas telas e copia de seguranca propria`

### Task 4: Cor e ícone

**Files:**
- Create: `android-app/src/main/res/drawable/ic_rango_em_dia.xml` (48dp, fundo `#445C2B`, marmita branca: retângulo arredondado com tampa e duas linhas de vapor, no traço das telas aprovadas)
- Delete: `android-app/src/main/res/drawable/ic_adega_flow.xml`
- Modify: `ui/theme/BarberTheme.kt` (`primary`, `surfaceTint` e os tons derivados do vinho), `res/values/styles.xml`, `AndroidManifest.xml` e os usos de `ic_adega_flow`

- [ ] **Step 1:** Trocar. Contêiner claro `#E9EFDF`, texto sobre ele `#34481F`.
- [ ] **Step 2:** `git grep -n "ic_adega_flow\|8E2A3B" -- android-app` → vazio. Contraste de branco sobre `#445C2B` ≥ 4,5:1, calculado.
- [ ] **Step 3: Commit** `Rango em Dia: verde-oliva e icone proprio`

### Task 5: Prova do conjunto

- [ ] **Step 1:** Suíte inteira pela fila: `:licensing-core:test :license-tool:test :android-app:testDebugUnitTest :android-app:lintDebug :android-app:assembleDebug`. Colar contagem de testes e falhas. Uma falha que já exista na Adega no mesmo SHA é registrada, com prova.
- [ ] **Step 2:** `aapt2 dump badging` do APK → `name='com.robopedidos.app' versionCode='1' versionName='0.1.0'`, `application-label:'Rango em Dia'`. Procurar `af-venda` e `adega-flow` dentro do APK → nada.
- [ ] **Step 3:** No emulador, se houver memória livre: instalar o Rango em Dia ao lado de um APK de teste da Adega **já existente em disco**. Os dois abrem, cada um com seu ícone; `adb shell pm list packages` mostra os dois. Guardar a imagem em `docs/design/2026-12-restaurante/prova-fase0.png`. Sem memória: registrar como não conferido.
- [ ] **Step 4:** Revisão Opus do conjunto (ativação, travas e cópia de segurança são risco alto) sobre o commit final.

### Task 6: Conferir o conjunto (`diretor`)

- [ ] **Step 1:** Despachar o `diretor` com as palavras do Gabriel (`PEDIDO-DO-DONO.md`), este plano, os commits e as provas da Task 5. Pergunta: "este é um aplicativo separado, que não ameaça os outros três nem usa a chave deles?"
- [ ] **Step 2:** `CORRIGE` vira tarefa nova. `SEGUE` fecha a fase e atualiza o bastão.
