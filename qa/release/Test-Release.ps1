# Run from any directory. Reads the packaged APK without installing or extracting it.
# Windows PowerShell 5.1 or PowerShell 7 on Windows, Android Build Tools 36, JDK 17+.
[CmdletBinding()]
param(
    [string]$Apk,
    [string]$Sdk = $env:ANDROID_HOME,
    [string]$JavaHome = $env:JAVA_HOME
)
$ErrorActionPreference = 'Stop'
if (!$Apk) { $Apk = Join-Path $PSScriptRoot '..\..\app\build\outputs\apk\release\Palette-1.0.2.apk' }
if (!$Sdk) { $Sdk = $env:ANDROID_SDK_ROOT }
if (!$Sdk) { $Sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$buildTools = Join-Path $Sdk 'build-tools\36.0.0'
$aapt = Join-Path $buildTools 'aapt.exe'
$align = Join-Path $buildTools 'zipalign.exe'
$signer = Join-Path $buildTools 'lib\apksigner.jar'
if (!$JavaHome) { $JavaHome = & "$PSScriptRoot\..\..\tools\Find-Jdk.ps1" }
if ($JavaHome) { $java = Join-Path $JavaHome 'bin\java.exe' }
else { $java = (Get-Command java.exe -CommandType Application).Source }
$Apk = (Resolve-Path -LiteralPath $Apk).ProviderPath
foreach ($path in @($aapt, $align, $signer, $java)) {
    if (!(Test-Path -LiteralPath $path -PathType Leaf)) { throw "Missing tool $path" }
}

# Read UTF-8 directly even if the local Windows console uses a legacy code page.
function Read-ToolResult([string]$Exe, [string[]]$Parameters) {
    $p = New-Object System.Diagnostics.Process
    try {
        $p.StartInfo.FileName = $Exe
        $p.StartInfo.Arguments = ($Parameters | ForEach-Object { '"' + $_ + '"' }) -join ' '
        $p.StartInfo.UseShellExecute = $false
        $p.StartInfo.CreateNoWindow = $true
        $p.StartInfo.RedirectStandardOutput = $true
        $p.StartInfo.RedirectStandardError = $true
        $p.StartInfo.StandardOutputEncoding = [Text.Encoding]::UTF8
        [void]$p.Start()
        $out = $p.StandardOutput.ReadToEndAsync()
        $err = $p.StandardError.ReadToEndAsync()
        $p.WaitForExit()
        if ($p.ExitCode -ne 0) { throw "$Exe failed ($($p.ExitCode)) $($err.Result) $($out.Result)" }
        return $out.Result
    } finally { $p.Dispose() }
}
function Confirm-Release([int]$Number, [string]$Name, [bool]$Condition) {
    if (!$Condition) { throw "FAIL $Number $Name" }
    Write-Output "PASS $Number $Name"
}

Add-Type -AssemblyName System.IO.Compression.FileSystem
Add-Type -AssemblyName System.Drawing
$file = [IO.Compression.ZipFile]::OpenRead($Apk)
$tempApk = $null
try {
    $cert = Read-ToolResult $java @('-jar',$signer,'verify','--verbose','--print-certs',$Apk)
    Confirm-Release 17 'APK v2 and v3 signatures' (
        $cert -match 'Verified using v2 scheme [^\r\n]+: true' -and
        $cert -match 'Verified using v3 scheme [^\r\n]+: true')
    $null = Read-ToolResult $align @('-c','-P','16','4',$Apk)
    Confirm-Release 18 'ZIP alignment' $true
    # Some Windows aapt binaries cannot parse non-ASCII path arguments.
    # Stage an identical file in this case. The APK itself remains read-only.
    $inspectionPath = $Apk
    if ($Apk -match '[^\x00-\x7f]') {
        $tempApk = [IO.Path]::GetTempFileName()
        [IO.File]::Copy($Apk,$tempApk,$true)
        if ((Get-FileHash -LiteralPath $tempApk).Hash -ne (Get-FileHash -LiteralPath $Apk).Hash) {
            throw "Temporary APK integrity check failed"
        }
        $inspectionPath = $tempApk
    }
    $badging = Read-ToolResult $aapt @('dump','badging',$inspectionPath)
    $tree = Read-ToolResult $aapt @('dump','xmltree',$inspectionPath,'AndroidManifest.xml')
    $label = -join ([char[]]@(0x8c03,0x8272,0x76d8))
    $icon = [regex]::Match($badging, "application-icon-\d+:'([^']+)'").Groups[1].Value
    $iconTree = if ($icon -and $file.GetEntry($icon)) {
        Read-ToolResult $aapt @('dump','xmltree',$inspectionPath,$icon)
    }
    Confirm-Release 19 "cn.palette.studio / $label / adaptive icon" (
        $badging.Contains("package: name='cn.palette.studio'") -and
        $badging.Contains("application-label:'$label'") -and
        $iconTree -match 'E: adaptive-icon ' -and $iconTree -match 'E: background ' -and
        $iconTree -match 'E: foreground ')
    Confirm-Release 20 'minSdk 26 / targetSdk 37' (
        $badging.Contains("sdkVersion:'26'") -and $badging.Contains("targetSdkVersion:'37'"))
    # aapt includes the legacy read permission implied by write on Android 8 and 9.
    $permissions = @($badging -split '\r?\n' | Where-Object { $_ -match '^uses-permission' })
    $unexpected = @($permissions | Where-Object {
        $_ -notmatch "^uses-permission: name='android\.permission\.(WRITE|READ)_EXTERNAL_STORAGE' maxSdkVersion='28'$"
    })
    Confirm-Release 21 'Storage through API 28 only, no Internet permission' (
        $unexpected.Count -eq 0 -and
        $permissions -contains "uses-permission: name='android.permission.WRITE_EXTERNAL_STORAGE' maxSdkVersion='28'" -and
        $tree -notmatch 'android\.permission\.INTERNET')
    $activity = [regex]::Matches($tree,'(?ms)^( +)E: activity .*?(?=^\1E: |\z)') |
        ForEach-Object { $_.Value } | Where-Object { $_.Contains('"cn.palette.studio.EditorActivity"') } |
        Select-Object -First 1
    $filters = @($activity -split '(?m)^ +E: intent-filter ' | Select-Object -Skip 1)
    $launcher = @($filters | Where-Object {
        $_.Contains('"android.intent.action.MAIN"') -and $_.Contains('"android.intent.category.LAUNCHER"')
    })
    $share = @($filters | Where-Object {
        $_.Contains('"android.intent.action.SEND"') -and $_.Contains('"android.intent.category.DEFAULT"') -and
        $_.Contains('"image/*"')
    })
    Confirm-Release 22 'Exported EditorActivity with launcher and image share filters' (
        $badging.Contains("launchable-activity: name='cn.palette.studio.EditorActivity'") -and
        $null -ne $activity -and
        $activity -match 'android:exported[^\r\n]*0xffffffff' -and $launcher.Count -gt 0 -and $share.Count -gt 0)
    # AGP metadata and public APK signature records (META-INF/*.RSA and *.SF) are expected.
    $extras = @($file.Entries.FullName |
        Where-Object { $_ -ne 'META-INF/com/android/build/gradle/app-metadata.properties' } |
        Where-Object {
        $_ -match '(?i)(^|/)(build|src|\.gradle|\.git|\.idea|\.local-test|gradle|qa|gradlew[^/]*)(/|$)' -or
        $_ -match '(?i)\.(jks|keystore|p12|pfx|key|pem|crt|cer|der|pk8|java|kt|kts|gradle|ps1|bat|class|apk|aab|idsig|log)$' -or
        $_ -match '(?i)(^|/)(local|gradle|keystore|signing)\.properties$'
    })
    Confirm-Release 23 'No debug/test flags, debug signer or stray key/build files' (
        $badging -notmatch 'application-debuggable' -and
        $tree -notmatch 'android:(debuggable|testOnly)[^\r\n]*0xffffffff' -and
        $cert -notmatch 'certificate DN:[^\r\n]*Android Debug' -and $extras.Count -eq 0)
    $entry = $file.GetEntry('assets/sample.jpg')
    if (!$entry) { throw 'FAIL 24 Missing assets/sample.jpg' }
    $stream = $entry.Open()
    $memory = New-Object IO.MemoryStream
    try {
        $stream.CopyTo($memory)
        $memory.Position = 0
        $sample = [Drawing.Image]::FromStream($memory,$true,$true)
        try {
            Confirm-Release 24 "Decoded sample JPEG $($sample.Width)x$($sample.Height)" (
                $sample.RawFormat.Guid -eq [Drawing.Imaging.ImageFormat]::Jpeg.Guid -and
                $sample.Width -gt 0 -and $sample.Height -gt 0)
        } finally { $sample.Dispose() }
    } finally { $stream.Dispose(); $memory.Dispose() }
    Write-Output "APK SHA-256 $((Get-FileHash -LiteralPath $Apk -Algorithm SHA256).Hash)"
} finally {
    $file.Dispose()
    if ($tempApk) { Remove-Item -LiteralPath $tempApk -Force }
}
