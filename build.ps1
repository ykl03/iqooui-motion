<#
    Builds and signs iqooui-motion.

    Requires (all under -Toolchain unless overridden by environment variables):
      android-all-15.jar          platform stubs for compiling / linking
      libxposed-api-102.jar       libxposed API 102 classes
      apksig.jar                  Google apksig (signing)
      aapt2-bin/aapt2(.exe)       resource compiler
      android-sdk/cmdline-tools/latest/bin/d8(.bat)  dexer
    JAVA_HOME must point to a JDK 17+.

    Never commit a keystore; keep it outside the repository.
#>
param(
    [Parameter(Mandatory = $true)][string]$KeystorePassword,
    [string]$Keystore = $(if ($env:ABOUTMOTION_KEYSTORE) { $env:ABOUTMOTION_KEYSTORE } else { "aboutmotion.keystore" }),
    [string]$KeystoreAlias = $(if ($env:ABOUTMOTION_KEYSTORE_ALIAS) { $env:ABOUTMOTION_KEYSTORE_ALIAS } else { "aboutmotion" }),
    [string]$Toolchain = $(if ($env:ABOUTMOTION_TOOLCHAIN) { $env:ABOUTMOTION_TOOLCHAIN } else { "toolchain" }),
    [string]$Output = "AboutMotion.apk"
)
$ErrorActionPreference = "Stop"

function Find-Tool([string[]]$Candidates, [string]$What) {
    foreach ($c in $Candidates) { if ($c -and (Test-Path -LiteralPath $c)) { return (Resolve-Path -LiteralPath $c).Path } }
    throw "Cannot find $What. Checked: $($Candidates -join ', ')"
}

$root = $PSScriptRoot
$tools = (Resolve-Path -LiteralPath $Toolchain).Path
$jdkBin = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME "bin" } else { "" }
$javac = Find-Tool @((Join-Path $jdkBin "javac.exe"), (Join-Path $jdkBin "javac")) "javac (set JAVA_HOME)"
$java = Find-Tool @((Join-Path $jdkBin "java.exe"), (Join-Path $jdkBin "java")) "java (set JAVA_HOME)"

$androidJar = Find-Tool @((Join-Path $tools "android-all-15.jar"), $env:ANDROID_JAR) "android platform jar (android-all-15.jar or ANDROID_JAR)"
$apiJar = Find-Tool @((Join-Path $tools "libxposed-api-102.jar")) "libxposed-api-102.jar"
$apksig = Find-Tool @((Join-Path $tools "apksig.jar")) "apksig.jar"
$aapt2 = Find-Tool @((Join-Path $tools "aapt2-bin\aapt2.exe"), (Join-Path $tools "aapt2-bin/aapt2"), "aapt2") "aapt2"
$d8 = Find-Tool @((Join-Path $tools "android-sdk\cmdline-tools\latest\bin\d8.bat"),
                  (Join-Path $tools "android-sdk/cmdline-tools/latest/bin/d8")) "d8"
$python = (Get-Command python -ErrorAction SilentlyContinue).Source
if (-not $python) { $python = (Get-Command python3 -ErrorAction SilentlyContinue).Source }
if (-not $python) { throw "Python 3 is required (used to unpack the linked resources)." }

$work = Join-Path $root ("build\" + [guid]::NewGuid().ToString("N"))
$classes = Join-Path $work "classes"
$dex = Join-Path $work "dex"
New-Item -ItemType Directory -Path $classes, $dex | Out-Null
$outputPath = [System.IO.Path]::GetFullPath((Join-Path $root $Output))
$unsigned = Join-Path $work "unsigned.apk"
$signerClass = Join-Path $work "signer"

try {
    $sources = Get-ChildItem -Path (Join-Path $root "src") -Filter "*.java" -Recurse | ForEach-Object { $_.FullName }
    & $javac -encoding UTF-8 -Xlint:-options -source 8 -target 8 -cp "$androidJar;$apiJar" -d $classes $sources
    if ($LASTEXITCODE -ne 0) { throw "javac failed" }

    $classFiles = Get-ChildItem -Path $classes -Filter "*.class" -Recurse | ForEach-Object { $_.FullName }
    & $d8 --min-api 28 --lib $androidJar --classpath $apiJar --output $dex $classFiles
    if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

    $compiledRes = Join-Path $work "resources.zip"
    $linked = Join-Path $work "linked.apk"
    & $aapt2 compile --dir (Join-Path $root "res") -o $compiledRes
    if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }
    & $aapt2 link -I $androidJar --manifest (Join-Path $root "AndroidManifest.xml") -o $linked $compiledRes
    if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

    $stage = Join-Path $work "stage"
    & $python -m zipfile -e $linked $stage
    Copy-Item (Join-Path $dex "classes.dex") $stage
    Copy-Item (Join-Path $root "assets\xposed\META-INF") $stage -Recurse
    & $python (Join-Path $root "repack_apk.py") $stage (Join-Path $dex "classes.dex") $unsigned
    if ($LASTEXITCODE -ne 0) { throw "APK repack failed" }

    New-Item -ItemType Directory -Path $signerClass | Out-Null
    & $javac -encoding UTF-8 -cp $apksig -d $signerClass (Join-Path $root "tools\SignApk.java")
    if ($LASTEXITCODE -ne 0) { throw "signer compile failed" }
    & $java -cp "$apksig;$signerClass" SignApk $Keystore $KeystoreAlias $KeystorePassword $unsigned $outputPath
    if ($LASTEXITCODE -ne 0) { throw "signing failed" }
    Write-Output "Built: $outputPath"
}
finally {
    Remove-Item -Recurse -Force -LiteralPath $work -ErrorAction SilentlyContinue
}
