param(
    [string]$Jdk = $env:JAVA_HOME,
    [string]$AndroidSdk = $env:ANDROID_HOME
)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
if (-not $Jdk -or -not (Test-Path "$Jdk\bin\javac.exe")) {
    if (Test-Path 'C:\Program Files\Java\jdk-17\bin\javac.exe') { $Jdk = 'C:\Program Files\Java\jdk-17' }
    else { throw 'Set JAVA_HOME to a JDK 17 installation' }
}
if (-not $AndroidSdk -or -not (Test-Path "$AndroidSdk\build-tools")) {
    if (Test-Path 'C:\Users\Administrator\AppData\Local\Android\Sdk\build-tools') { $AndroidSdk = 'C:\Users\Administrator\AppData\Local\Android\Sdk' }
    elseif (Test-Path 'D:\AndroidSDK\build-tools') { $AndroidSdk = 'D:\AndroidSDK' }
    else { throw 'Set ANDROID_HOME to an Android SDK installation' }
}
$bt = (Get-ChildItem "$AndroidSdk\build-tools" -Directory | Sort-Object Name -Descending | Select-Object -First 1).FullName
$platform = (Get-ChildItem "$AndroidSdk\platforms" -Directory | Sort-Object Name -Descending | Select-Object -First 1).FullName
$jdk = "$Jdk\bin"
$java = Join-Path $platform 'android.jar'

Remove-Item -Recurse -Force out,dexout,apk -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path out,dexout,apk/assets | Out-Null
Copy-Item assets/xposed_init apk/assets/xposed_init -Force

$sources = Get-ChildItem -Recurse src,stubs -Filter *.java | ForEach-Object FullName
& "$jdk\javac.exe" -encoding UTF-8 --release 8 -classpath jbcrypt-0.4.jar -d out $sources
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }

# Compile-time stubs are replaced by the real classes at runtime.
Remove-Item -Recurse -Force out/de,out/android -ErrorAction SilentlyContinue
python -c "import zipfile; zipfile.ZipFile('jbcrypt-0.4.jar').extractall('out')"
Remove-Item -Force module.jar -ErrorAction SilentlyContinue
& "$jdk\jar.exe" cf module.jar -C out .

& "$bt\d8.bat" --release --min-api 21 --lib $java --output dexout module.jar
if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }

& "$bt\aapt2.exe" link -o apk/base.apk -I $java --manifest AndroidManifest.xml -A apk/assets
if ($LASTEXITCODE -ne 0) { throw 'aapt2 failed' }

python -c "import zipfile; z=zipfile.ZipFile('apk/base.apk','a',zipfile.ZIP_DEFLATED); z.write('dexout/classes.dex','classes.dex'); z.close()"

& "$bt\zipalign.exe" -f 4 apk/base.apk apk/aligned.apk
& "$bt\apksigner.bat" sign --ks test.keystore --ks-pass pass:android --key-pass pass:android --out coolapk_spoof.apk apk/aligned.apk
if ($LASTEXITCODE -ne 0) { throw 'apksigner failed' }
Write-Host "built $(Get-Item coolapk_spoof.apk).Length bytes"
