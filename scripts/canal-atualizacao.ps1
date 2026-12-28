# Assina e envia o manifesto do canal de atualizacao. Passo a passo: docs/PUBLICAR-VERSAO.md.
# Teste (sem rede, chave descartavel): scripts/testar-canal-atualizacao.ps1
#
#   -Passo assinar  confere o relogio, baixa o canal, apaga o manifesto antigo e assina o novo. NAO envia nada.
#   -Passo enviar   confere o manifesto (assinatura, APK da Release, canal de agora) e so entao faz o push.
#
#   -Modo publicar  APK e output-metadata.json em <Pasta>
#   -Modo retirar   baixa o APK da Release v<Versao> para <Pasta>\retirada (versionCode lido pelo aapt2)
#   -Modo reassinar baixa o APK da Release v<Versao> para <Pasta>\reassinar
#
#   -Versao e' a versao que fica no canal. -Pasta e' a pasta de trabalho, sem espaco no caminho.
#
# Sem acento de proposito: o Windows PowerShell 5.1 le .ps1 sem BOM como ANSI.
param(
  [Parameter(Mandatory = $true)][ValidateSet('assinar', 'enviar')][string]$Passo,
  [Parameter(Mandatory = $true)][ValidateSet('publicar', 'retirar', 'reassinar')][string]$Modo,
  [Parameter(Mandatory = $true)][ValidatePattern('^[0-9][0-9A-Za-z.+_-]*$')][string]$Versao,
  [Parameter(Mandatory = $true)][string]$Pasta,
  [ValidateNotNullOrEmpty()][string]$Cofre = "$env:USERPROFILE\Documents\RangoEmDia-Release",
  [ValidateNotNullOrEmpty()][string]$Repositorio = 'https://github.com/BielWeed/rango-em-dia.git'
)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'

# A chave PUBLICA que esta dentro dos aparelhos. Nao e' parametro de proposito: manifesto assinado com outra chave
# e' recusado por todo celular. Vazia: o Rango em Dia ainda nao tem canal, e cria-lo depende da autorizacao do Gabriel.
$ChavePublica = 'MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEJ7YQZ0K3z/cSzM3hUpWUcBhv9xhLP5lGB+mDeiQtgYD6JuCogGxT96GGf/V5UJJbhiNUp68HDhCn4vRuDvKPeA=='
$UrlRelogio = 'https://github.com'
$RepoGitHub = 'BielWeed/rango-em-dia'
$Pacote = 'com.robopedidos.app'

function Parar([string]$motivo) {
  Write-Host "PARE: $motivo"
  exit 1
}

# Programa externo (git, gh, gradlew) que falha nao interrompe o script sozinho: confere o codigo de saida.
# O 1 antes da chamada faz um programa AUSENTE tambem parar, em vez de herdar o zero do anterior.
function Nativo([string]$falha, [scriptblock]$comando) {
  $ErrorActionPreference = 'Continue'
  $global:LASTEXITCODE = 1
  & $comando
  if ($global:LASTEXITCODE -ne 0) { Parar "$falha (codigo $global:LASTEXITCODE)." }
}

# O carimbo sai do relogio deste computador: adiantado, ele tranca o canal ate a hora real alcancar.
function Conferir-Relogio {
  try {
    $resposta = Invoke-WebRequest -Uri $UrlRelogio -Method Head -UseBasicParsing -TimeoutSec 20
    $github = [DateTimeOffset]::Parse([string]$resposta.Headers['Date'], [Globalization.CultureInfo]::InvariantCulture)
  } catch {
    Parar "nao consegui ler a hora do GitHub para conferir o relogio deste computador. Nada foi assinado."
  }
  $minutos = ([DateTimeOffset]::UtcNow - $github).TotalMinutes
  if ([Math]::Abs($minutos) -gt 5) {
    $lado = if ($minutos -gt 0) { 'adiantado' } else { 'atrasado' }
    Parar "o relogio deste computador esta $([Math]::Abs([int]$minutos)) minutos $lado em relacao ao GitHub. Acerte a hora e assine de novo. Nada foi assinado."
  }
}

# Todo campo que se compara tem de existir: no PowerShell, $null -eq $null e 5 -gt $null sao verdadeiros.
function Ler-Manifesto([string]$arquivo) {
  if (-not (Test-Path -LiteralPath $arquivo)) { Parar "nao achei o manifesto $arquivo. Nada foi enviado." }
  try {
    $b64 = (Get-Content -LiteralPath $arquivo -Raw | ConvertFrom-Json).payload
    $m = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($b64)) | ConvertFrom-Json
  } catch {
    Parar "nao consegui ler o manifesto $arquivo. Nada foi enviado."
  }
  foreach ($campo in 'versionCode', 'versionName', 'issuedAt', 'sha256', 'downloadUrl') {
    if (-not $m.$campo) { Parar "o manifesto $arquivo nao tem o campo $campo. Nada foi enviado." }
  }
  return $m
}

# Mesma conta do app (SHA256withECDSA sobre os bytes do payload), com o que ja vem no Windows.
function Assinatura-Confere([string]$arquivo) {
  try {
    $envelope = Get-Content -LiteralPath $arquivo -Raw | ConvertFrom-Json
    $dados = [Convert]::FromBase64String($envelope.payload)
    $der = [Convert]::FromBase64String($envelope.signature)
    # Chave publica X.509 P-256: 26 bytes de cabecalho, o byte 4, X (32) e Y (32).
    $spki = [Convert]::FromBase64String($ChavePublica)
    if ($spki.Length -ne 91 -or $spki[26] -ne 4) { return $false }
    $blob = [byte[]](@(0x45, 0x43, 0x53, 0x31, 32, 0, 0, 0) + $spki[27..90])
    $chave = [Security.Cryptography.CngKey]::Import($blob, [Security.Cryptography.CngKeyBlobFormat]::EccPublicBlob)
    $ecdsa = New-Object Security.Cryptography.ECDsaCng($chave)
    $ecdsa.HashAlgorithm = [Security.Cryptography.CngAlgorithm]::Sha256
    # A assinatura vem em DER (dois inteiros r e s); o .NET quer os dois com 32 bytes cada, lado a lado.
    if ($der[0] -ne 0x30 -or [int]$der[1] -ne $der.Length - 2) { return $false }
    $rs = New-Object byte[] 64
    $i = 2
    foreach ($metade in 0, 1) {
      if ($der[$i] -ne 2) { return $false }
      $n = [int]$der[$i + 1]
      $inicio = $i + 2
      $i = $inicio + $n
      while ($n -gt 32) {
        if ($der[$inicio] -ne 0) { return $false }
        $inicio++
        $n--
      }
      [Array]::Copy($der, $inicio, $rs, 32 * $metade + 32 - $n, $n)
    }
    return ($i -eq $der.Length) -and $ecdsa.VerifyData($dados, $rs)
  } catch {
    return $false
  }
}

function Baixar-ApkDaRelease([string]$destino) {
  if (Test-Path -LiteralPath $destino) { Remove-Item -LiteralPath $destino -Recurse -Force }
  New-Item -ItemType Directory -Force $destino | Out-Null
  Nativo "nao consegui baixar o APK da Release v$Versao (gh). A Release existe? Nada foi enviado" {
    gh release download "v$Versao" --repo $RepoGitHub --pattern android-app-release.apk --dir $destino
  } | Out-Host
  $baixado = Join-Path $destino 'android-app-release.apk'
  if (-not (Test-Path -LiteralPath $baixado)) { Parar "o APK da Release v$Versao nao foi baixado. Nada foi enviado." }
  return $baixado
}

# versionCode e versionName lidos do proprio APK, sem digitar.
function Ler-Apk([string]$arquivo) {
  $aapt2 = $null
  foreach ($sdk in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk")) {
    if ($sdk -and (Test-Path -LiteralPath "$sdk\build-tools")) {
      $aapt2 = Get-ChildItem "$sdk\build-tools\*\aapt2*" | Where-Object { $_.Name -match '^aapt2\.(exe|cmd)$' } |
        Sort-Object { $_.Directory.Name } -Descending | Select-Object -First 1
      if ($aapt2) { break }
    }
  }
  if (-not $aapt2) { Parar "nao achei o aapt2 do Android SDK (confira ANDROID_HOME). Nada foi assinado." }
  $linhas = Nativo 'o aapt2 nao leu o APK' { & $aapt2.FullName dump badging $arquivo }
  $linha = @($linhas | Where-Object { $_ -like 'package:*' })[0]
  if ($linha -notmatch "^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'") {
    Parar "o aapt2 nao informou pacote e versao do APK. Nada foi assinado."
  }
  return @{ pacote = $Matches[1]; versionCode = [int]$Matches[2]; versionName = $Matches[3] }
}

function Gravar-Metadados($codigo, $nome) {
  @{ applicationId = $Pacote; elements = @(@{ outputFile = 'android-app-release.apk'; versionCode = $codigo; versionName = $nome }) } |
    ConvertTo-Json -Depth 3 | Set-Content -Encoding ASCII $metadados
}

function Barra([string]$caminho) { return $caminho -replace '\\', '/' }

if (-not $ChavePublica) { Parar "o Rango em Dia ainda nao tem chave de atualizacao propria. Nada foi feito." }
if ($Cofre -match '(?i)barber[\s_-]*flow|sal(a|\u00E3)o[\s_-]*(em[\s_-]*dia|app)|adega[\s_-]*(flow|bot)') { Parar "a pasta do cofre e' de outro aplicativo. Nada foi feito." }
if ($Pasta -notmatch '^[A-Za-z]:[\\/]') { Parar "-Pasta precisa ser um caminho completo (C:\...). Nada foi feito." }
if ($Pasta -match '\s' -or $Cofre -match '\s') { Parar "-Pasta e -Cofre nao podem ter espaco no caminho. Nada foi feito." }

$raiz = Split-Path -Parent $PSScriptRoot
$Pasta = [IO.Path]::GetFullPath($Pasta)
$canal = Join-Path $Pasta 'canal'
$trabalho = switch ($Modo) {
  'publicar' { $Pasta }
  'retirar' { Join-Path $Pasta 'retirada' }
  'reassinar' { Join-Path $Pasta 'reassinar' }
}
$apk = Join-Path $trabalho 'android-app-release.apk'
$metadados = Join-Path $trabalho 'output-metadata.json'
$manifesto = Join-Path $trabalho 'manifest.json'
$noCanal = Join-Path $canal 'manifest.json'
$urlDaVersao = "https://github.com/$RepoGitHub/releases/download/v$Versao/android-app-release.apk"

if ($Passo -eq 'assinar') {
  # Primeiro de tudo: se algo falhar daqui em diante, nao sobra manifesto antigo para enviar.
  if (Test-Path -LiteralPath $manifesto) { Remove-Item -LiteralPath $manifesto -Force }
  Conferir-Relogio
  if (Test-Path -LiteralPath $canal) { Remove-Item -LiteralPath $canal -Recurse -Force }
  New-Item -ItemType Directory -Force $Pasta | Out-Null
  Nativo 'nao consegui baixar o canal (git clone)' { git clone --quiet --branch canal-atualizacao --single-branch $Repositorio $canal }
  $velho = Ler-Manifesto $noCanal

  if ($Modo -eq 'reassinar') {
    if ($velho.versionName -ne $Versao) {
      Parar "o canal oferece a versao $($velho.versionName), nao a $Versao. Reassinar vale so para a que esta no ar."
    }
    $null = Baixar-ApkDaRelease $trabalho
    if ((Get-FileHash -LiteralPath $apk -Algorithm SHA256).Hash -ne $velho.sha256) {
      Parar "o APK da Release nao e' o que o canal oferece (SHA-256 diferente)."
    }
    Gravar-Metadados $velho.versionCode $velho.versionName
  } elseif ($Modo -eq 'retirar') {
    $null = Baixar-ApkDaRelease $trabalho
    $lido = Ler-Apk $apk
    if ($lido.pacote -ne $Pacote -or $lido.versionName -ne $Versao) {
      Parar "o APK da Release v$Versao e' $($lido.pacote) $($lido.versionName). Nada foi assinado."
    }
    Gravar-Metadados $lido.versionCode $lido.versionName
  } elseif (-not (Test-Path -LiteralPath $apk) -or -not (Test-Path -LiteralPath $metadados)) {
    Parar "faltam android-app-release.apk e output-metadata.json em $trabalho."
  }

  $referencia = if ($Modo -eq 'publicar') { '--anterior' } else { '--canal' }
  $linha = "atualizacao-manifesto --apk $(Barra $apk) --metadata $(Barra $metadados) --url $urlDaVersao --dias 120 " +
    "$referencia $(Barra $noCanal) --chave-publica $ChavePublica --saida $(Barra $manifesto) --pasta $(Barra $Cofre)"
  Push-Location $raiz
  try {
    Nativo 'a ferramenta nao assinou (motivo acima)' { .\gradlew.bat --no-daemon :license-tool:run "--args=$linha" }
  } finally {
    Pop-Location
  }

  $novo = Ler-Manifesto $manifesto
  if ($novo.versionName -ne $Versao) {
    Remove-Item -LiteralPath $manifesto -Force
    Parar "o APK e' da versao $($novo.versionName), nao da $Versao. O manifesto assinado foi apagado."
  }
  Write-Host "Assinado, nada foi enviado: $manifesto"
  Write-Host "  versao $($novo.versionName) ($($novo.versionCode)), issuedAt $($novo.issuedAt)"
  Write-Host "Proximo: o mesmo comando com -Passo enviar."
  exit 0
}

if (-not (Test-Path -LiteralPath (Join-Path $canal '.git'))) { Parar "rode antes com -Passo assinar. Nada foi enviado." }
$novo = Ler-Manifesto $manifesto
if ($novo.versionName -ne $Versao) { Parar "o manifesto assinado e' da versao $($novo.versionName), nao da $Versao. Nada foi enviado." }
if (-not (Assinatura-Confere $manifesto)) {
  Parar "a assinatura do manifesto nao confere com a chave dos aparelhos. Nada foi enviado. Confira a pasta de chaves."
}
# O celular baixa o APK deste endereco e so instala se o SHA-256 for o do manifesto.
if ($novo.downloadUrl -ne $urlDaVersao) { Parar "o manifesto aponta para $($novo.downloadUrl), nao para a Release v$Versao. Nada foi enviado." }
$publicado = Baixar-ApkDaRelease (Join-Path $Pasta 'conferencia-release')
if ((Get-FileHash -LiteralPath $publicado -Algorithm SHA256).Hash -ne $novo.sha256) {
  Parar "o APK da Release v$Versao NAO e' o do manifesto (SHA-256 diferente): os celulares baixariam um e recusariam. Nada foi enviado."
}

Nativo 'nao consegui atualizar o canal (git pull). Nada foi enviado. Assine de novo' { git -C $canal pull --ff-only --quiet }
$velho = Ler-Manifesto $noCanal
Write-Host "canal: versao $($velho.versionName) ($($velho.versionCode)) issuedAt $($velho.issuedAt)"
Write-Host "novo : versao $($novo.versionName) ($($novo.versionCode)) issuedAt $($novo.issuedAt)"

if (-not ($novo.issuedAt -gt $velho.issuedAt)) {
  Parar "o carimbo novo nao e' mais novo que o do canal. Nada foi enviado. Assine de novo. Se repetir: relogio deste computador atrasado, ou o do canal foi assinado com o relogio adiantado numa publicacao anterior."
}
switch ($Modo) {
  'publicar' {
    if (-not ($novo.versionCode -gt $velho.versionCode)) { Parar "publicacao pede versionCode maior que o do canal. Nada foi enviado." }
    $mensagem = "Canal: versao $Versao"
  }
  'retirar' {
    if (-not ($novo.versionCode -lt $velho.versionCode)) { Parar "retirada pede versionCode menor que o do canal. Nada foi enviado." }
    $mensagem = "Canal: retirada da versao posterior a $Versao"
  }
  'reassinar' {
    if ($novo.versionCode -ne $velho.versionCode -or $novo.sha256 -ne $velho.sha256) {
      Parar "reassinar pede o mesmo versionCode e o mesmo APK do canal. Nada foi enviado."
    }
    $mensagem = "Canal: reassina a versao $Versao"
  }
}

Copy-Item -LiteralPath $manifesto -Destination $noCanal -Force
Nativo 'git add falhou. Nada foi enviado' { git -C $canal add manifest.json }
Nativo 'git commit falhou. Nada foi enviado' { git -C $canal commit --quiet -m $mensagem }
Nativo 'o push falhou. Confira o canal (passo 6) e, se ele nao mudou, assine de novo. Nunca use --force' {
  git -C $canal push --quiet origin canal-atualizacao
}
Write-Host "Enviado. Confira no ar (passo 6)."
