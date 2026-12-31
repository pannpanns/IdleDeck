$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

if (!$env:JAVA_HOME) {
    foreach ($candidate in @('D:\Android Studio\jbr', 'C:\Program Files\Android\Android Studio\jbr')) {
        if (Test-Path (Join-Path $candidate 'bin\javac.exe')) {
            $env:JAVA_HOME = $candidate
            break
        }
    }
}
if (!$env:ANDROID_HOME) { $env:ANDROID_HOME = 'D:\AndroidSDK' }

$buildTools = Join-Path $env:ANDROID_HOME 'build-tools\36.0.0'
$env:Path = "$env:JAVA_HOME\bin;$buildTools;$env:Path"
$androidJar = Join-Path $env:ANDROID_HOME 'platforms\android-35\android.jar'
$d8Jar = Join-Path $buildTools 'lib\d8.jar'
$apksignerJar = Join-Path $buildTools 'lib\apksigner.jar'

function Invoke-BuildStep {
    param([string]$Exe, [string[]]$ArgsList)
    Write-Host ">> $Exe $($ArgsList -join ' ')"
    & $Exe @ArgsList
    if ($LASTEXITCODE -ne 0) {
        throw "$Exe failed with exit code $LASTEXITCODE"
    }
}

$buildDir = Join-Path $PSScriptRoot 'build'
$classesDir = Join-Path $buildDir 'classes'
$dexDir = Join-Path $buildDir 'dex'
$outDir = Join-Path $PSScriptRoot 'outputs'

if (Test-Path $buildDir) { Remove-Item -Recurse -Force $buildDir }
New-Item -ItemType Directory -Force $classesDir, $dexDir, $outDir | Out-Null

$resZip = Join-Path $buildDir 'res.zip'
$baseApk = Join-Path $buildDir 'base.apk'
$appJar = Join-Path $buildDir 'app.jar'
$alignedApk = Join-Path $buildDir 'aligned.apk'
$outApk = Join-Path $outDir 'IdleDeck-Android-1.1.10.apk'

# 1. Compile & link Android resources
Invoke-BuildStep 'aapt2.exe' @('compile', '--dir', 'res', '-o', $resZip)
Invoke-BuildStep 'aapt2.exe' @('link', '-I', $androidJar, '--manifest', 'AndroidManifest.xml', '-o', $baseApk, $resZip)

# 2. Compile Java sources
$javaFiles = Get-ChildItem -Path 'src' -Filter '*.java' -Recurse | ForEach-Object { $_.FullName }
Invoke-BuildStep 'javac.exe' (@('-encoding', 'UTF-8', '--release', '11', '-classpath', "$androidJar;libs/*", '-d', $classesDir) + $javaFiles)

# 3. Package & dex with d8
Invoke-BuildStep 'jar.exe' @('cf', $appJar, '-C', $classesDir, '.')
Invoke-BuildStep 'java.exe' @('-cp', $d8Jar, 'com.android.tools.r8.D8', '--lib', $androidJar, '--min-api', '29', '--output', $dexDir, $appJar, 'libs\api.jar', 'libs\provider.jar', 'libs\aidl.jar', 'libs\shared.jar')
Invoke-BuildStep 'jar.exe' @('uf', $baseApk, '-C', $dexDir, 'classes.dex')

# 4. Align APK
Invoke-BuildStep 'zipalign.exe' @('-f', '4', $baseApk, $alignedApk)

# 5. Sign APK
if ((Test-Path 'local.p12') -xor (Test-Path 'password.txt')) { throw 'Keystore pair incomplete.' }
if (!(Test-Path 'local.p12')) {
    $env:IDLEDECK_PASSWORD = [guid]::NewGuid().ToString('N')
    Set-Content -Path 'password.txt' -Value $env:IDLEDECK_PASSWORD -NoNewline
    Invoke-BuildStep 'keytool.exe' @('-genkeypair', '-alias', 'idledeck', '-keystore', 'local.p12', '-storepass:env', 'IDLEDECK_PASSWORD', '-keyalg', 'RSA', '-keysize', '3072', '-validity', '10000', '-dname', 'CN=IdleDeck Local')
}
$env:IDLEDECK_PASSWORD = (Get-Content -Path 'password.txt' -Raw).Trim()
Invoke-BuildStep 'java.exe' @('-jar', $apksignerJar, 'sign', '--ks', 'local.p12', '--ks-pass', 'env:IDLEDECK_PASSWORD', '--v4-signing-enabled', 'false', '--out', $outApk, $alignedApk)

# 6. Verify signature & dump badging
Invoke-BuildStep 'java.exe' @('-jar', $apksignerJar, 'verify', '--verbose', $outApk)
Invoke-BuildStep 'aapt2.exe' @('dump', 'badging', $outApk)

$apkSize = (Get-Item $outApk).Length
Write-Host ""
Write-Host "Build complete:"
Write-Host "  APK: $outApk ($apkSize bytes)"
