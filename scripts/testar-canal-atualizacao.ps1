# Teste de scripts/canal-atualizacao.ps1 no Windows PowerShell 5.1. Sem rede e sem chave de verdade.
#
#   .\gradlew.bat --no-daemon :license-tool:test      (gera os .jar que o teste usa)
#   .\scripts\testar-canal-atualizacao.ps1
#
# Usa git de verdade contra um repositorio local, a ferramenta de verdade com chave criada na hora, e gh,
# aapt2, gradlew e relogio do GitHub falsos. Roda uma COPIA do script com a chave publica e o endereco do
# relogio trocados: o script de publicacao nao tem opcao que desligue conferencia.
# -Script serve para apontar o teste contra uma copia sabotada e ver que ele fica vermelho.
#
# Sem acento de proposito: o Windows PowerShell 5.1 le .ps1 sem BOM como ANSI.
param([string]$Script = (Join-Path $PSScriptRoot 'canal-atualizacao.ps1'))
$ErrorActionPreference = 'Continue'

$raiz = Split-Path -Parent $PSScriptRoot
$jars = "$raiz\license-tool\build\libs\license-tool.jar", "$raiz\licensing-core\build\libs\licensing-core.jar"
$caches = if ($env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME } else { "$env:USERPROFILE\.gradle" }
$stdlib = Get-ChildItem "$caches\caches\modules-2\files-2.1\org.jetbrains.kotlin\kotlin-stdlib\*\*\kotlin-stdlib-*.jar" -ErrorAction SilentlyContinue |
  Where-Object { $_.Name -match '^kotlin-stdlib-[0-9.]+\.jar$' } |
  Sort-Object { [version]($_.BaseName -replace '^kotlin-stdlib-', '') } -Descending | Select-Object -First 1
if (-not (Test-Path $jars[0]) -or -not (Test-Path $jars[1]) -or -not $stdlib) {
  'Rode antes: .\gradlew.bat --no-daemon :license-tool:test'
  exit 2
}
$cp = ($jars + $stdlib.FullName) -join ';'

$T = Join-Path ([IO.Path]::GetTempPath()) "canal-teste-$PID-$(Get-Random)"
if ($T -match '\s') { "A pasta temporaria tem espaco no caminho: $T"; exit 2 }
$antigos = @{}
foreach ($nome in 'PATH', 'ANDROID_HOME', 'ANDROID_SDK_ROOT', 'GIT_CONFIG_GLOBAL', 'GIT_ALLOW_PROTOCOL', 'RANGO_EM_DIA_RELEASE_DIR', 'CANAL_TESTE', 'CANAL_TESTE_CP') {
  $antigos[$nome] = [Environment]::GetEnvironmentVariable($nome)
}
$pastaAntiga = (Get-Location).Path
$escuta = $null
$servidor = $null
$script:falhas = 0
$script:passou = 0

try {
  $cofre = "$T\cofre"
  $outroCofre = "$T\outro-cofre"
  $repo = "$T\repo"
  $remoto = "$T\remoto.git"
  New-Item -ItemType Directory -Force "$repo\scripts", "$T\bin", "$T\releases", "$T\sdk\build-tools\34.0.0" | Out-Null

  # gradlew falso: chama a ferramenta real e recusa cofre fora da area temporaria.
  Set-Content -Encoding ASCII "$repo\gradlew.bat" "@powershell -NoProfile -ExecutionPolicy Bypass -File `"%~dp0falso-gradle.ps1`" %*`r`n@exit /b %ERRORLEVEL%"
  Set-Content -Encoding ASCII "$repo\falso-gradle.ps1" @'
if (Test-Path "$env:CANAL_TESTE\gradle-falha") { 'gradle falso: BUILD FAILED'; exit 1 }
$a = @($args | Where-Object { $_ -like '--args=*' })
if (-not $a) { exit 0 }
$partes = @($a[0].Substring(7) -split ' ')
$i = [array]::IndexOf($partes, '--pasta')
if ($i -lt 0 -or -not $partes[$i + 1].Replace('/', '\').StartsWith($env:CANAL_TESTE)) { 'gradle falso: cofre fora da area temporaria'; exit 9 }
& java -cp $env:CANAL_TESTE_CP com.barberflow.licensetool.MainKt @partes
exit $LASTEXITCODE
'@
  Set-Content -Encoding ASCII "$T\bin\gh.cmd" "@powershell -NoProfile -ExecutionPolicy Bypass -File `"%~dp0falso-gh.ps1`" %*`r`n@exit /b %ERRORLEVEL%"
  Set-Content -Encoding ASCII "$T\bin\falso-gh.ps1" @'
Add-Content "$env:CANAL_TESTE\gh.log" ($args -join ' ')
$apk = "$env:CANAL_TESTE\releases\$($args[2]).apk"
switch ($args[1]) {
  'download' { if (-not (Test-Path $apk)) { 'gh falso: release not found'; exit 1 }; Copy-Item -Force $apk (Join-Path $args[-1] 'android-app-release.apk') }
  'view' { if (-not (Test-Path $apk)) { exit 1 } }
  'create' { if (Test-Path "$env:CANAL_TESTE\gh-falha") { exit 1 }; Copy-Item -Force $args[3] $apk }
}
exit 0
'@
  # aapt2 falso: o "APK" e' um texto "pacote versionCode versionName conteudo".
  Set-Content -Encoding ASCII "$T\sdk\build-tools\34.0.0\aapt2.cmd" "@powershell -NoProfile -ExecutionPolicy Bypass -File `"%~dp0falso-aapt2.ps1`" %*`r`n@exit /b %ERRORLEVEL%"
  Set-Content -Encoding ASCII "$T\sdk\build-tools\34.0.0\falso-aapt2.ps1" @'
$p = (Get-Content $args[-1] -Raw).Trim() -split ' '
"package: name='$($p[0])' versionCode='$($p[1])' versionName='$($p[2])' platformBuildVersionName='16'"
exit 0
'@

  # relogio falso do GitHub: responde o cabecalho Date com o desvio (em minutos) escrito em relogio.txt.
  Set-Content -Encoding ASCII "$T\relogio.txt" '0'
  $escuta = New-Object Net.Sockets.TcpListener([Net.IPAddress]::Loopback, 0)
  $escuta.Start()
  $porta = $escuta.LocalEndpoint.Port
  $servidor = [PowerShell]::Create()
  [void]$servidor.AddScript({
      param($escuta, $arquivo)
      while ($true) {
        $cliente = $escuta.AcceptTcpClient()
        $fluxo = $cliente.GetStream()
        $leitor = New-Object IO.StreamReader($fluxo)
        while ($leitor.ReadLine()) { }
        $desvio = (Get-Content $arquivo -Raw).Trim()
        if ($desvio -ne 'mudo') {
          $cabecalho = if ($desvio -eq 'semdata') { '' } else { "Date: $([DateTime]::UtcNow.AddMinutes([double]$desvio).ToString('r'))`r`n" }
          $bytes = [Text.Encoding]::ASCII.GetBytes("HTTP/1.1 200 OK`r`n${cabecalho}Content-Length: 0`r`nConnection: close`r`n`r`n")
          $fluxo.Write($bytes, 0, $bytes.Length)
        }
        $cliente.Close()
      }
    }).AddArgument($escuta).AddArgument("$T\relogio.txt")
  [void]$servidor.BeginInvoke()

  $env:CANAL_TESTE = $T
  $env:CANAL_TESTE_CP = $cp
  $env:ANDROID_HOME = "$T\sdk"
  $env:ANDROID_SDK_ROOT = ''
  Set-Content -Encoding ASCII "$T\gitconfig" "[core]`n`tautocrlf = true`n[user]`n`tname = teste`n`temail = teste@localhost"
  $env:GIT_CONFIG_GLOBAL = "$T\gitconfig"
  $env:GIT_ALLOW_PROTOCOL = 'file'
  $env:PATH = "$T\bin;$($antigos['PATH'])"
  if (-not (Get-Command gh).Source.StartsWith($T)) { throw 'o gh falso nao esta na frente do PATH' }

  function Ferramenta { & java -cp $cp com.barberflow.licensetool.MainKt @args }
  $chave = (Ferramenta atualizacao-chaves --pasta $cofre | Out-String).Trim()
  Ferramenta atualizacao-chaves --pasta $outroCofre | Out-Null
  if ($chave -notmatch '^[A-Za-z0-9+/=]{100,}$') { throw "nao gerou a chave descartavel: $chave" }

  $texto = [IO.File]::ReadAllText((Resolve-Path $Script), [Text.Encoding]::UTF8)
  foreach ($troca in @(
      @("(?m)^\`$ChavePublica = '[^']*'", "`$ChavePublica = '$chave'"),
      @("(?m)^\`$UrlRelogio = 'https://github.com'", "`$UrlRelogio = 'http://127.0.0.1:$porta/'"))) {
    if ([regex]::Matches($texto, $troca[0]).Count -ne 1) { throw "o teste nao achou no script a linha $($troca[0])" }
    $texto = [regex]::Replace($texto, $troca[0], $troca[1].Replace('$', '$$'))
  }
  [IO.File]::WriteAllText("$repo\scripts\canal-atualizacao.ps1", $texto)

  # ---------- ajudantes ----------
  function Apk($arquivo, $codigo, $nome, $pacote = 'com.robopedidos.app', $conteudo = 'a') {
    New-Item -ItemType Directory -Force (Split-Path $arquivo) | Out-Null
    Set-Content -Encoding ASCII $arquivo "$pacote $codigo $nome $conteudo"
  }
  function Metadados($pasta, $codigo, $nome) {
    Set-Content -Encoding ASCII "$pasta\output-metadata.json" "{`"applicationId`":`"com.robopedidos.app`",`"elements`":[{`"outputFile`":`"android-app-release.apk`",`"versionCode`":$codigo,`"versionName`":`"$nome`"}]}"
  }
  function Release($codigo, $nome, $pacote = 'com.robopedidos.app', $conteudo = 'a') { Apk "$T\releases\v$nome.apk" $codigo $nome $pacote $conteudo }
  function SemRelease($nome) { Remove-Item "$T\releases\v$nome.apk" -ErrorAction SilentlyContinue }
  # pasta de publicacao: APK e metadados em <pasta>, e a Release com o mesmo APK
  function Build($pasta, $codigo, $nome, $conteudo = 'a') {
    Apk "$pasta\android-app-release.apk" $codigo $nome 'com.robopedidos.app' $conteudo
    Metadados $pasta $codigo $nome
    New-Item -ItemType Directory -Force "$T\releases" | Out-Null
    Copy-Item -Force "$pasta\android-app-release.apk" "$T\releases\v$nome.apk"
  }
  function Relogio($desvio) { Set-Content -Encoding ASCII "$T\relogio.txt" $desvio }
  function Ler($json) { $b = ($json | ConvertFrom-Json).payload; [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($b)) | ConvertFrom-Json }
  function NoAr { Ler ((git -C $remoto show canal-atualizacao:manifest.json) -join '') }
  function Cabeca { git -C $remoto rev-parse canal-atualizacao }
  function Confere($rotulo, [bool]$ok, $detalhe) {
    if ($ok) { $script:passou++; "ok    $rotulo" } else { $script:falhas++; "FALHA $rotulo :: $detalhe" }
  }
  function Canal([string]$passo, [string]$modo, $versao, $pasta, $repositorio = $remoto, $chaves = $cofre) {
    $global:LASTEXITCODE = 0
    try {
      $script:saida = (& "$repo\scripts\canal-atualizacao.ps1" -Passo $passo -Modo $modo -Versao $versao -Pasta $pasta -Cofre $chaves -Repositorio $repositorio *>&1 | Out-String -Width 4000)
      $script:codigo = $global:LASTEXITCODE
    } catch {
      $script:saida = "$_"
      $script:codigo = -1
    }
  }
  function Para($rotulo, $trecho) { Confere $rotulo (($script:codigo -eq 1) -and ($script:saida -match "PARE: .*$trecho")) "codigo $($script:codigo): $($script:saida)" }
  function Passa($rotulo) { Confere $rotulo (($script:codigo -eq 0) -and ($script:saida -match 'Assinado, nada foi enviado|Enviado\.')) "codigo $($script:codigo): $($script:saida)" }
  function Intacto($rotulo, $antes) { Confere "${rotulo}: o canal nao mudou" ((Cabeca) -eq $antes) (NoAr) }

  # canal inicial 0.3.8 (20)
  Build "$T\semente-apk" 20 '0.3.8'
  git init --quiet --bare $remoto
  git init --quiet "$T\semente"
  git -C "$T\semente" checkout --quiet -b canal-atualizacao
  Ferramenta atualizacao-manifesto --apk "$T\semente-apk\android-app-release.apk" --metadata "$T\semente-apk\output-metadata.json" --url https://github.com/BielWeed/rango-em-dia/releases/download/v0.3.8/android-app-release.apk --primeira --saida "$T\semente\manifest.json" --pasta $cofre | Out-Null
  git -C "$T\semente" add manifest.json
  git -C "$T\semente" commit --quiet -m 'canal inicial'
  git -C "$T\semente" push --quiet $remoto canal-atualizacao
  Confere 'canal inicial' ((NoAr).versionCode -eq 20) (NoAr)

  '=== publicar'
  $out = "$T\out"; Build $out 21 '0.3.9'
  $antes = Cabeca
  Canal enviar publicar 0.3.9 $out; Para 'enviar sem assinar' 'rode antes'
  Canal assinar publicar 0.3.9 $out; Passa 'assinar'
  Intacto 'assinar' $antes
  SemRelease '0.3.9'
  Canal enviar publicar 0.3.9 $out; Para 'Release ausente' 'nao consegui baixar o APK'
  Intacto 'Release ausente' $antes
  Release 21 '0.3.9' 'com.robopedidos.app' 'recompilado'
  Canal enviar publicar 0.3.9 $out; Para 'APK da Release diferente' 'NAO e'' o do manifesto'
  Intacto 'APK da Release diferente' $antes
  Confere 'e o clone do canal nao foi tocado' ((Ler (Get-Content "$out\canal\manifest.json" -Raw)).versionCode -eq 20) 'clone alterado'
  Copy-Item -Force "$out\android-app-release.apk" "$T\releases\v0.3.9.apk"
  Canal enviar publicar 0.3.9 $out; Passa 'enviar'
  Confere 'o canal ficou com 0.3.9 (21)' ((NoAr).versionCode -eq 21) (NoAr)
  $antes = Cabeca
  Canal enviar publicar 0.3.9 $out; Para 'enviar de novo' 'carimbo novo'
  Intacto 'enviar de novo' $antes

  '=== o que impede assinar'
  Build $out 22 '0.4.0'
  Canal assinar publicar 0.4.0 $out; Passa 'assinar a proxima'
  New-Item -ItemType File "$T\gradle-falha" | Out-Null
  Canal assinar publicar 0.4.0 $out; Para 'gradle falhou' 'a ferramenta nao assinou'
  Confere 'e o manifesto antigo foi apagado' (-not (Test-Path "$out\manifest.json")) 'sobrou'
  Canal enviar publicar 0.4.0 $out; Para 'enviar depois da falha' 'nao achei o manifesto'
  Remove-Item "$T\gradle-falha"
  Canal assinar publicar 0.4.0 $out "$T\nao-existe.git"; Para 'clone falhou' 'nao consegui baixar o canal'
  Confere 'e nao ha manifesto' (-not (Test-Path "$out\manifest.json")) 'sobrou'
  Canal assinar publicar 0.4.1 $out; Para 'versao pedida diferente do APK' 'o APK e'' da versao 0.4.0'
  Confere 'e o assinado foi apagado' (-not (Test-Path "$out\manifest.json")) 'sobrou'
  Canal assinar publicar 0.4.0 $out $remoto $outroCofre; Para 'outra chave no cofre' 'a ferramenta nao assinou'
  Confere 'e nao ha manifesto' (-not (Test-Path "$out\manifest.json")) 'sobrou'
  Relogio 10; Canal assinar publicar 0.4.0 $out; Para 'relogio do PC atrasado' 'minutos atrasado'
  Relogio -10; Canal assinar publicar 0.4.0 $out; Para 'relogio do PC adiantado' 'minutos adiantado'
  Relogio semdata; Canal assinar publicar 0.4.0 $out; Para 'GitHub sem hora' 'nao consegui ler a hora'
  Relogio mudo; Canal assinar publicar 0.4.0 $out; Para 'GitHub sem resposta' 'nao consegui ler a hora'
  Confere 'e nada foi assinado' (-not (Test-Path "$out\manifest.json")) 'sobrou'
  Relogio 4; Canal assinar publicar 0.4.0 $out; Passa 'quatro minutos de diferenca passam'
  Relogio 0

  '=== manifesto trocado ou adulterado'
  $antes = Cabeca
  Canal assinar publicar 0.4.0 $out
  $u = 'https://github.com/BielWeed/rango-em-dia/releases/download/v0.4.0/android-app-release.apk'
  Ferramenta atualizacao-manifesto --apk "$out\android-app-release.apk" --metadata "$out\output-metadata.json" --url $u --primeira --saida "$out\manifest.json" --pasta $outroCofre | Out-Null
  Canal enviar publicar 0.4.0 $out; Para 'manifesto assinado com outra chave' 'assinatura do manifesto nao confere'
  Intacto 'outra chave' $antes
  Canal assinar publicar 0.4.0 $out
  $j = Get-Content "$out\manifest.json" -Raw | ConvertFrom-Json
  $p = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($j.payload)) -replace '"issuedAt":(\d+)', '"issuedAt":9$1'
  Set-Content -Encoding ASCII "$out\manifest.json" "{`"payload`":`"$([Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($p)))`",`"signature`":`"$($j.signature)`"}"
  Canal enviar publicar 0.4.0 $out; Para 'manifesto adulterado' 'assinatura do manifesto nao confere'
  Intacto 'adulterado' $antes

  '=== pull, push e programa ausente'
  Canal assinar publicar 0.4.0 $out
  Rename-Item $remoto 'remoto-fora.git'
  Canal enviar publicar 0.4.0 $out; Para 'git pull falhou' 'nao consegui atualizar o canal'
  Rename-Item "$T\remoto-fora.git" 'remoto.git'
  Intacto 'git pull falhou' $antes
  $git = Split-Path (Get-Command git).Source
  $java = Split-Path (Get-Command java).Source
  $env:PATH = "$git;$java;$env:SystemRoot\System32;$env:SystemRoot\System32\WindowsPowerShell\v1.0"
  # Em processo separado, como quem publica: dentro do try deste teste o erro de "programa nao achado"
  # viraria excecao antes de chegar a conferencia do codigo de saida.
  $script:saida = (& powershell -NoProfile -ExecutionPolicy Bypass -File "$repo\scripts\canal-atualizacao.ps1" -Passo enviar -Modo publicar -Versao 0.4.0 -Pasta $out -Cofre $cofre -Repositorio $remoto | Out-String -Width 4000)
  $script:codigo = $LASTEXITCODE
  Para 'gh ausente nao passa por sucesso' 'nao consegui baixar o APK'
  $env:PATH = "$T\bin;$($antigos['PATH'])"
  Intacto 'gh ausente' $antes
  [IO.File]::WriteAllText("$remoto\hooks\pre-receive", "#!/bin/sh`nexit 1`n")
  Canal enviar publicar 0.4.0 $out; Para 'push recusado' 'o push falhou'
  Remove-Item "$remoto\hooks\pre-receive"
  Intacto 'push recusado' $antes

  '=== retirar'
  Build $out 22 '0.4.0'
  Canal assinar publicar 0.4.0 $out; Canal enviar publicar 0.4.0 $out; Passa 'publicar 0.4.0'
  $base = "$T\base"; $antes = Cabeca
  SemRelease '0.3.9'
  Canal assinar retirar 0.3.9 $base; Para 'Release ausente' 'nao consegui baixar o APK'
  Release 21 '0.3.7'; Copy-Item -Force "$T\releases\v0.3.7.apk" "$T\releases\v0.3.9.apk"
  Canal assinar retirar 0.3.9 $base; Para 'APK de outra versao' 'com.robopedidos.app 0.3.7'
  Release 21 '0.3.9' 'com.barberflow.app'
  Canal assinar retirar 0.3.9 $base; Para 'APK de outro aplicativo' 'com.barberflow.app'
  Release 21 '0.3.9'
  Canal assinar retirar 0.3.9 $base; Passa 'assinar retirada'
  Confere 'versionCode lido do APK' ((Ler (Get-Content "$base\retirada\manifest.json" -Raw)).versionCode -eq 21) 'codigo errado'
  Canal enviar publicar 0.3.9 $base; Para 'modo errado no envio' 'nao achei o manifesto'
  Release 21 '0.3.9' 'com.robopedidos.app' 'trocado-depois'
  Canal enviar retirar 0.3.9 $base; Para 'Release trocada depois de assinar' 'NAO e'' o do manifesto'
  Intacto 'Release trocada' $antes
  Release 21 '0.3.9'
  Canal enviar retirar 0.3.9 $base; Passa 'enviar retirada'
  Confere 'o canal voltou a 0.3.9 (21)' ((NoAr).versionCode -eq 21) (NoAr)
  Release 23 '0.4.1'; $antes = Cabeca
  Canal assinar retirar 0.4.1 $base; Canal enviar retirar 0.4.1 $base; Para 'retirada para versao maior' 'retirada pede versionCode menor'
  Intacto 'retirada para versao maior' $antes

  '=== reassinar'
  $r = "$T\reas"; $r2 = "$T\reas2"
  Canal assinar reassinar 0.4.0 $r; Para 'versao que nao esta no ar' 'o canal oferece'
  SemRelease '0.3.9'
  Canal assinar reassinar 0.3.9 $r; Para 'gh falhou' 'nao consegui baixar o APK'
  Release 21 '0.3.9' 'com.robopedidos.app' 'outro'
  Canal assinar reassinar 0.3.9 $r; Para 'APK diferente do canal' 'nao e'' o que o canal oferece'
  Release 21 '0.3.9'
  $carimbo = (NoAr).issuedAt
  Canal assinar reassinar 0.3.9 $r; Passa 'assinar reassinatura'
  Canal assinar reassinar 0.3.9 $r2; Canal enviar reassinar 0.3.9 $r2; Passa 'outra janela reassina e envia'
  $antes = Cabeca
  Canal enviar reassinar 0.3.9 $r; Para 'canal mudou entre assinar e enviar' 'carimbo novo'
  Intacto 'canal mudou' $antes
  Confere 'mesmo versionCode, carimbo mais novo' (((NoAr).versionCode -eq 21) -and ((NoAr).issuedAt -gt $carimbo)) (NoAr)

  '=== canal sem carimbo (comparacao com vazio)'
  Canal assinar reassinar 0.3.9 $r
  git -C "$T\semente" pull --quiet $remoto canal-atualizacao
  $sem = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes('{"versionCode":21,"versionName":"0.3.9","sha256":"a","downloadUrl":"https://x"}'))
  Set-Content -Encoding ASCII "$T\semente\manifest.json" "{`"payload`":`"$sem`",`"signature`":`"AAAA`"}"
  git -C "$T\semente" commit --quiet -am 'sem carimbo'
  git -C "$T\semente" push --quiet $remoto canal-atualizacao
  $antes = Cabeca
  Canal enviar reassinar 0.3.9 $r; Para 'canal sem issuedAt' 'nao tem o campo issuedAt'
  Intacto 'canal sem issuedAt' $antes
  git -C "$T\semente" revert --no-edit HEAD | Out-Null
  git -C "$T\semente" push --quiet $remoto canal-atualizacao

  '=== parametros vazios ou ruins nao chegam a rodar'
  New-Item -ItemType Directory -Force "$out\canal" | Out-Null; Set-Content "$out\canal\marca.txt" 'x'
  foreach ($caso in @(@('versao vazia', '', $out), @('versao nula', $null, $out), @('pasta vazia', '0.4.0', ''), @('pasta nula', '0.4.0', $null))) {
    Canal assinar publicar $caso[1] $caso[2]
    Confere "$($caso[0]): recusado" ($script:codigo -eq -1) "codigo $($script:codigo): $($script:saida)"
  }
  Confere 'e nada foi apagado' (Test-Path "$out\canal\marca.txt") 'apagou'
  Canal assinar publicar 0.4.0 "$T\com espaco"; Para 'pasta com espaco' 'nao podem ter espaco'
  Canal assinar publicar 0.4.0 'relativa'; Para 'pasta relativa' 'caminho completo'

  '=== linhas do script como estao nos documentos (mais -Cofre e -Repositorio do teste)'
  $doc = [IO.File]::ReadAllText("$raiz\docs\PUBLICAR-VERSAO.md", [Text.Encoding]::UTF8)
  $linhas = @([regex]::Matches($doc, '(?m)^\.\\scripts\\canal-atualizacao\.ps1[^\r\n]*') | ForEach-Object { $_.Value })
  Confere 'o documento traz as seis chamadas' ($linhas.Count -eq 6) "$($linhas.Count)"
  function Doc($passo, $modo) {
    $linha = @($linhas | Where-Object { $_ -match "-Passo $passo -Modo $modo " })[0]
    $global:LASTEXITCODE = 0
    $resposta = (Invoke-Expression "$linha -Cofre `$cofre -Repositorio `$remoto" *>&1 | Out-String -Width 4000)
    Confere $linha ($linha -and $global:LASTEXITCODE -eq 0) $resposta
  }
  Set-Location $repo
  $v = '0.4.0'; $out = "$T\doc-out"; Build $out 22 '0.4.0'
  Doc assinar publicar; Doc enviar publicar
  $ant = '0.3.9'; $base = "$T\doc-base"; Release 21 '0.3.9'
  Doc assinar retirar; Doc enviar retirar
  $v = '0.3.9'; $pasta = "$T\doc-reas"
  Doc assinar reassinar; Doc enviar reassinar

  '=== blocos dos documentos'
  $blocos = @([regex]::Matches($doc, '(?ms)^```powershell\s*?\r?\n(.*?)^```') | ForEach-Object { $_.Groups[1].Value })
  function Bloco($trecho) { @($blocos | Where-Object { $_ -match $trecho })[0] }
  function Rodar($bloco) { $global:LASTEXITCODE = 0; (Invoke-Expression $bloco *>&1 | Out-String -Width 4000) }
  $passo1 = Bloco 'assembleRelease'; $criar = Bloco 'gh release create'
  $apagar = Bloco 'gh release delete'; $noAr = Bloco 'Invoke-WebRequest "https://raw'
  $rel = $cofre; $out = "$T\passo1"; $v = '0.5.0'
  Apk "$out\android-app-release.apk" 1 '0.0.1'
  Apk "$repo\android-app\build\outputs\apk\release\android-app-release.apk" 2 '0.5.0'
  Metadados "$repo\android-app\build\outputs\apk\release" 2 '0.5.0'
  New-Item -ItemType File "$T\gradle-falha" | Out-Null
  $resposta = Rodar $passo1
  Confere 'passo 1 com build falho: PARE e nenhum APK na pasta' (($resposta -match 'PARE: o build falhou') -and -not (Test-Path "$out\android-app-release.apk")) $resposta
  Remove-Item "$T\gradle-falha"
  $resposta = Rodar $passo1
  Confere 'passo 1 com build bom: copia APK e metadados' ((Test-Path "$out\android-app-release.apk") -and (Test-Path "$out\output-metadata.json")) $resposta
  Remove-Item "$T\gh.log" -ErrorAction SilentlyContinue
  $resposta = Rodar $criar
  Confere '5a cria a Release' ((Test-Path "$T\releases\v0.5.0.apk") -and $resposta -notmatch 'PARE') $resposta
  Remove-Item "$T\gh.log"
  $resposta = Rodar $criar
  Confere '5a com Release ja existente: PARE sem tentar criar' (($resposta -match 'PARE: a Release v0.5.0 ja existe') -and -not (Select-String -Path "$T\gh.log" -Pattern 'release create' -Quiet)) $resposta
  SemRelease '0.5.0'; New-Item -ItemType File "$T\gh-falha" | Out-Null
  $resposta = Rodar $criar
  Confere '5a com criacao falha: PARE' ($resposta -match 'PARE: a Release nao foi criada') $resposta
  Remove-Item "$T\gh-falha", "$T\gh.log" -ErrorAction SilentlyContinue
  $v = ''; $retirada = ''; $assinado = ''
  $resposta = Rodar $criar; Confere '5a sem $v: PARE' ($resposta -match 'PARE') $resposta
  $resposta = Rodar $apagar; Confere 'R0 sem $retirada: PARE' ($resposta -match 'PARE') $resposta
  $resposta = Rodar $noAr; Confere 'passo 6 sem $assinado: PARE' ($resposta -match 'PARE') $resposta
  $rel = ''; $resposta = Rodar $passo1; Confere 'passo 1 sem $rel: PARE' ($resposta -match 'PARE') $resposta
  Confere 'nenhum gh rodou com variavel vazia' (-not (Test-Path "$T\gh.log")) (Get-Content "$T\gh.log" -ErrorAction SilentlyContinue)
} catch {
  $script:falhas++
  "FALHA o teste parou no meio: $_ ($($_.InvocationInfo.ScriptLineNumber))"
} finally {
  if ($escuta) { $escuta.Stop() }
  if ($servidor) { $servidor.Dispose() }
  Set-Location $pastaAntiga
  foreach ($nome in $antigos.Keys) { [Environment]::SetEnvironmentVariable($nome, $antigos[$nome]) }
  Remove-Item -LiteralPath $T -Recurse -Force -ErrorAction SilentlyContinue
}

"passaram: $($script:passou)  FALHAS: $($script:falhas)"
if ($script:falhas) { exit 1 }
exit 0
