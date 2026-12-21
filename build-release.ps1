# Sign the local APK using a project-specific key. The signing material stays outside the source tree.
[CmdletBinding()]
param([switch]$Offline)

$ErrorActionPreference = 'Stop'
Push-Location -LiteralPath $PSScriptRoot
try {
    if (!$env:ANDROID_HOME) { $env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
    if (!$env:JAVA_HOME) { $env:JAVA_HOME = & "$PSScriptRoot\tools\Find-Jdk.ps1" }
    $buildTools = Join-Path $env:ANDROID_HOME 'build-tools\36.0.0'
    $keytool = Join-Path $env:JAVA_HOME 'bin\keytool.exe'
    if (!(Test-Path -LiteralPath "$buildTools\apksigner.bat")) { throw 'Install Android Build Tools 36.0.0' }
    if (!(Test-Path -LiteralPath $keytool)) { throw 'Set JAVA_HOME to an installed JDK' }
    $gradleArgs = @('testDebugUnitTest','lintDebug','assembleRelease')
    if ($Offline) { $gradleArgs += '--offline' }
    & .\gradlew.bat @gradleArgs
    if ($LASTEXITCODE -ne 0) { throw 'Android build failed' }

    $signingDir = Join-Path $env:USERPROFILE '.android\palette-studio'
    $ks = Join-Path $signingDir 'release.p12'
    $passwordFile = Join-Path $signingDir 'password.dpapi'
    if (!(Test-Path -LiteralPath $signingDir)) {
        New-Item -ItemType Directory -Path $signingDir | Out-Null
    }
    if (!(Test-Path -LiteralPath $passwordFile)) {
        if (Test-Path -LiteralPath $ks) { throw 'Restore password.dpapi for this signing key' }
        $bytes = New-Object byte[] 32
        $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
        try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
        $secret = ConvertTo-SecureString -String ([Convert]::ToBase64String($bytes)) -AsPlainText -Force
        ConvertFrom-SecureString -SecureString $secret | Set-Content -LiteralPath $passwordFile -Encoding Ascii
    }
    $protected = Get-Content -LiteralPath $passwordFile | ConvertTo-SecureString
    $env:PALETTE_SIGN_PASS = [System.Net.NetworkCredential]::new('', $protected).Password
    if (!(Test-Path -LiteralPath $ks)) {
        & $keytool -genkeypair -storetype PKCS12 -keystore $ks -alias palette -keyalg RSA -keysize 3072 -validity 10950 -dname 'CN=Palette Studio, OU=Android' -storepass:env PALETTE_SIGN_PASS
        if ($LASTEXITCODE -ne 0) { throw 'Signing key generation failed' }
    }
    $apk = 'app\build\outputs\apk\release\Palette-1.1.0.apk'
    & "$buildTools\apksigner.bat" sign --ks $ks --ks-key-alias palette --ks-pass env:PALETTE_SIGN_PASS --v4-signing-enabled false --out $apk 'app\build\outputs\apk\release\app-release-unsigned.apk'
    if ($LASTEXITCODE -ne 0) { throw 'APK signing failed' }
    & "$buildTools\apksigner.bat" verify --verbose --print-certs $apk
    if ($LASTEXITCODE -ne 0) { throw 'APK verification failed' }
    & "$buildTools\zipalign.exe" -c 4 $apk
    if ($LASTEXITCODE -ne 0) { throw 'APK alignment verification failed' }
    Get-FileHash -Algorithm SHA256 -LiteralPath $apk
} finally {
    $env:PALETTE_SIGN_PASS = $null
    Pop-Location
}
