$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $root
$toolchain = $env:POWERPOS_ANDROID_TOOLCHAIN
if ([string]::IsNullOrWhiteSpace($toolchain)) { $toolchain = Join-Path $root '..\PowerPOS-Mobile\toolchain' }
$jdk = Join-Path $toolchain 'jdk17'
$bt = Join-Path $toolchain 'android-sdk\build-tools\34.0.0'
$androidJar = Join-Path $toolchain 'android-sdk\platforms\android-34\android.jar'
foreach ($path in @($jdk, $bt, $androidJar)) { if (-not (Test-Path $path)) { throw "Missing build dependency: $path" } }
$env:JAVA_HOME = $jdk
$env:PATH = (Join-Path $jdk 'bin') + ';' + $env:PATH
$nextVersion = Join-Path $root '..\tools\next-version.ps1'
if (-not (Test-Path $nextVersion)) { $nextVersion = Join-Path $root 'tools\next-version.ps1' }
$versionInfo = & $nextVersion -StateFile (Join-Path $root 'version.json')
$versionName = $versionInfo.Version
$versionCode = $versionInfo.Code
Write-Host "Version $versionName ($versionCode)"
$build = Join-Path $root 'build'
if (Test-Path $build) { Remove-Item $build -Recurse -Force }
New-Item -ItemType Directory -Force -Path (Join-Path $build 'gen'),(Join-Path $build 'classes'),(Join-Path $build 'dex') | Out-Null

Write-Host 'Compiling resources...'
& (Join-Path $bt 'aapt2.exe') compile --dir res -o (Join-Path $build 'res.zip')
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }
$assetArgs = @()
$assetsDir = Join-Path $root 'assets'
if (Test-Path $assetsDir) { $assetArgs = @('-A', $assetsDir) }
& (Join-Path $bt 'aapt2.exe') link -o (Join-Path $build 'base.apk') -I $androidJar --manifest AndroidManifest.xml --java (Join-Path $build 'gen') --version-code $versionCode --version-name $versionName --replace-version @assetArgs (Join-Path $build 'res.zip')
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }

$sources = @()
Get-ChildItem (Join-Path $root 'src') -Recurse -Filter '*.java' | ForEach-Object { $sources += $_.FullName }
Get-ChildItem (Join-Path $build 'gen') -Recurse -Filter 'R.java' | ForEach-Object { $sources += $_.FullName }
$ErrorActionPreference = 'Continue'
& (Join-Path $jdk 'bin\javac.exe') -source 8 -target 8 -encoding UTF-8 -classpath $androidJar -d (Join-Path $build 'classes') $sources 2>&1 | Out-Host
$javacExit = $LASTEXITCODE
$ErrorActionPreference = 'Stop'
if ($javacExit -ne 0) { throw 'javac failed' }

& (Join-Path $jdk 'bin\jar.exe') cf (Join-Path $build 'classes.jar') -C (Join-Path $build 'classes') .
& (Join-Path $bt 'd8.bat') --lib $androidJar --min-api 23 --output (Join-Path $build 'dex') (Join-Path $build 'classes.jar')
if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }

& (Join-Path $jdk 'bin\jar.exe') --update --file (Join-Path $build 'base.apk') -C (Join-Path $build 'dex') classes.dex
if ($LASTEXITCODE -ne 0) { throw 'packaging classes.dex failed' }

$aligned = Join-Path $build 'aligned.apk'
& (Join-Path $bt 'zipalign.exe') -f -p 4 (Join-Path $build 'base.apk') $aligned
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

$ks = Join-Path $root 'powerpos.keystore'
if (-not (Test-Path $ks)) {
    & (Join-Path $jdk 'bin\keytool.exe') -genkeypair -v -keystore $ks -storepass android -keypass android -alias powerpos -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=PowerPOS Client, OU=PowerPOS, O=PowerPOS, L=Bangkok, C=TH'
    if ($LASTEXITCODE -ne 0) { throw 'keytool failed' }
}

$apk = Join-Path $root ("PowerPOS-client-for-android-" + $versionName + ".apk")
if (Test-Path $apk) { Remove-Item $apk -Force }
& (Join-Path $bt 'apksigner.bat') sign --ks $ks --ks-pass pass:android --key-pass pass:android --out $apk $aligned
if ($LASTEXITCODE -ne 0) { throw 'apksigner failed' }
& (Join-Path $bt 'apksigner.bat') verify --verbose $apk
Get-Item $apk | Select-Object Name, Length, LastWriteTime
