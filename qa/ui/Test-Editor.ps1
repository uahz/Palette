#requires -Version 7.4
# Android 14 AOSP, PaletteTest, 720x1600, density 320. Never select a physical device.
[CmdletBinding()]
param(
    [string]$Apk = (Join-Path $PSScriptRoot '../../app/build/outputs/apk/release/Palette-1.0.2.apk')
)
$ErrorActionPreference = 'Stop'
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }
$adb = Join-Path $sdk 'platform-tools\adb.exe'
$serial = 'emulator-5586'
$out = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../.local-test/ui'))
$pkg = 'cn.palette.studio'
$album = 'Pictures/调色盘/'
New-Item -ItemType Directory -Force $out | Out-Null
Add-Type -AssemblyName System.Drawing

function Invoke-Device {
    $result = & $adb -s $serial @args
    if ($LASTEXITCODE) { throw "adb $args failed" }
    return $result
}
function Test-Required([bool]$Condition,[string]$Message) {
    if (!$Condition) { throw $Message }
}
function Save-Frame([string]$Name, [int]$Delay = 1100) {
    Start-Sleep -Milliseconds $Delay
    & $adb -s $serial exec-out screencap -p > "$out/$Name.png"
    if ($LASTEXITCODE) { throw "Cannot capture $Name" }
    $bmp = [System.Drawing.Bitmap]::new("$out/$Name.png")
    try {
        Test-Required ($bmp.Width -eq 720 -and $bmp.Height -eq 1600) "Unexpected screen size $Name"
    } finally { $bmp.Dispose() }
}
function Measure-PhotoDelta([string]$First, [string]$Second) {
    # Exclude the status bar, the label at the top of the photo and all tools.
    $a = [Drawing.Bitmap]::new("$out/$First.png")
    $b = [Drawing.Bitmap]::new("$out/$Second.png")
    try {
        $total = 0
        for ($y=260; $y -lt 860; $y+=12) {
            for ($x=60; $x -lt 660; $x+=12) {
                $c = $a.GetPixel($x,$y)
                $d = $b.GetPixel($x,$y)
                $total += [Math]::Abs($c.R-$d.R) + [Math]::Abs($c.G-$d.G) + [Math]::Abs($c.B-$d.B)
            }
        }
        return [Math]::Round($total/7500,3)
    } finally { $a.Dispose(); $b.Dispose() }
}
function Test-Photo([string]$First,[string]$Second,[double]$Minimum,[double]$Maximum=255) {
    $delta = Measure-PhotoDelta $First $Second
    Write-Output "RGB MAE $First -> $Second = $delta"
    Test-Required ($delta -ge $Minimum -and $delta -le $Maximum) "Photo mismatch $First to $Second"
}
function Test-MatchBitmap([string]$Name, [string]$File, [int]$X, [int]$Y, [int]$W, [int]$H) {
    # Compare normalized scene samples. Tolerate a pixel of resampling at high-contrast edges.
    $a = [Drawing.Bitmap]::new("$out/$Name.png")
    $b = [Drawing.Bitmap]::new($File)
    try {
        $total = 0
        for ($j=4; $j -lt 28; $j++) {
            for ($i=4; $i -lt 28; $i++) {
                $px = [int][Math]::Floor($X+$W*$i/32)
                $py = [int][Math]::Floor($Y+$H*$j/32)
                $c = $a.GetPixel($px,$py)
                $d = $b.GetPixel([int][Math]::Floor(($px-$X+.5)*$b.Width/$W), [int][Math]::Floor(($py-$Y+.5)*$b.Height/$H))
                $total += [Math]::Abs($c.R-$d.R) + [Math]::Abs($c.G-$d.G) + [Math]::Abs($c.B-$d.B)
            }
        }
        $delta = [Math]::Round($total/(24*24*3),3)
        Write-Output "RGB MAE $Name vs JPEG = $delta"
        Test-Required ($delta -lt 10) "Displayed image differs from $File"
    } finally { $a.Dispose(); $b.Dispose() }
}
function Get-Published {
    $rows = Invoke-Device shell content query --uri content://media/external/images/media --projection _id:_display_name:width:height:relative_path:is_pending
    foreach ($line in $rows) {
        if ($line.Contains("relative_path=$album, is_pending=0") -and
            $line -match '_id=(\d+), _display_name=(Palette_\d+_\d+_\d+\.jpg), width=(\d+), height=(\d+)') {
            [PSCustomObject]@{ Id = $Matches[1]; Name = $Matches[2]; W = $Matches[3]; H = $Matches[4] }
        }
    }
}

$avd = (Invoke-Device emu avd name | Select-Object -First 1).Trim()
Test-Required ($avd -eq 'PaletteTest') 'Unexpected AVD'
Test-Required ((Invoke-Device shell getprop ro.build.version.sdk) -eq '34') 'Android 14 required'
Test-Required ((Invoke-Device shell wm size) -eq 'Physical size: 720x1600') 'Expected 720x1600'
Test-Required ((Invoke-Device shell wm density) -eq 'Physical density: 320') 'Expected 320 dpi'
$installed = (Invoke-Device shell pm path $pkg).Trim().Substring(8)
$hash = (Get-FileHash -LiteralPath $Apk -Algorithm SHA256).Hash
Test-Required ((Invoke-Device shell sha256sum $installed).StartsWith($hash.ToLowerInvariant())) 'Installed APK differs from given APK'
Write-Output "APK SHA-256 $hash"
$launch = Invoke-Device shell am start -W -S -n "$pkg/.EditorActivity"
Test-Required (($launch -contains 'LaunchState: COLD') -and ($launch -contains 'Status: ok')) 'Cold start failed'
Save-Frame '25-sample' 1500
Test-MatchBitmap '25-sample' (Join-Path $PSScriptRoot '../../app/src/main/assets/sample.jpg') 21 136 678 848
Write-Output 'PASS 25 Cold start and sample'

Invoke-Device shell input swipe 299 1230 100 1190 420
Save-Frame '26-pad' 1700
Test-Photo '25-sample' '26-pad' 5
Invoke-Device shell input swipe 580 1362 339 1362 350
Save-Frame '26-strength' 1700
Test-Photo '26-pad' '26-strength' 3
Test-Required ((Measure-PhotoDelta '25-sample' '26-strength') -lt (Measure-PhotoDelta '25-sample' '26-pad')) 'Strength did not reduce effect'
Write-Output 'PASS 26 Tone and color pad, style strength'

Invoke-Device shell input tap 270 1445
Start-Sleep -Milliseconds 400
Invoke-Device shell input swipe 490 1318 270 1318 360
Save-Frame '27-exposure' 1700
Test-Photo '26-strength' '27-exposure' 5
Write-Output 'PASS 27 Manual exposure'

$hold = Start-Process -FilePath $adb -ArgumentList @('-s',$serial,'shell','input','swipe','350','520','350','520','3000') -WindowStyle Hidden -PassThru
try { Save-Frame '28-held' 1000 } finally { $hold.WaitForExit() }
Save-Frame '28-released' 500
Test-Photo '25-sample' '28-held' 0 0.25
Test-Photo '27-exposure' '28-released' 0 0.25
Write-Output 'PASS 28 Press to view original, release to restore edits'

Invoke-Device shell input tap 450 1445
Save-Frame '29-thumbnails' 1900
Invoke-Device shell input tap 612 1200
Save-Frame '29-filter' 1500
Test-Photo '27-exposure' '29-thumbnails' 0 0.25
Test-Photo '29-thumbnails' '29-filter' 2
Write-Output 'PASS 29 Filter preview'

Invoke-Device shell input tap 630 1445
Save-Frame '30-free' 500
Invoke-Device shell input tap 214 1315
Save-Frame '30-square' 500
Test-Photo '30-free' '30-square' .5
$existing = @(Get-Published)
Invoke-Device shell input tap 630 92
$new = @()
for ($n=0; $n -lt 16; $n++) {
    Start-Sleep -Milliseconds 700
    $new = @(Get-Published | Where-Object { $_.Id -notin $existing.Id })
    if ($new.Count -gt 0) { break }
}
Test-Required ($new.Count -eq 1) 'Expected one newly published JPEG'
$photo = $new[0]
Test-Required ($photo.W -eq 1122 -and $photo.H -eq 1122) 'MediaStore did not report 1122x1122'
$export = "$out/30-export.jpg"
Invoke-Device pull "/sdcard/$album$($photo.Name)" $export
$bitmap = [Drawing.Bitmap]::new($export)
try {
    Test-Required ($bitmap.Width -eq 1122 -and $bitmap.Height -eq 1122) 'Wrong JPEG dimensions'
} finally { $bitmap.Dispose() }
Write-Output "PASS 30 Square 1122x1122 JPEG, MediaStore ID $($photo.Id), $($photo.Name)"

Start-Sleep -Seconds 3
Invoke-Device shell input tap 58 1020
Save-Frame '31-undo' 1400
Test-Photo '30-free' '31-undo' 0 .25
Invoke-Device shell input tap 145 1020
Save-Frame '31-redo' 1400
Test-Photo '30-square' '31-redo' 0 .25
Invoke-Device shell input tap 634 1020
Start-Sleep -Milliseconds 800
Invoke-Device shell input tap 88 1445
Save-Frame '31-reset' 1200
Test-Photo '25-sample' '31-reset' 0 .25
Write-Output 'PASS 31 Undo, redo and reset'

Invoke-Device shell input tap 86 95
Save-Frame '32-picker' 2000
$focus = Invoke-Device shell dumpsys window | Select-String 'mCurrentFocus='
Test-Required ("$focus" -match 'PhotoPicker') 'System picker not in foreground'
Invoke-Device shell input tap 110 1030
Save-Frame '32-reloaded' 2000
$focus = Invoke-Device shell dumpsys window | Select-String 'mCurrentFocus='
Test-Required ("$focus" -match 'cn\.palette\.studio/(cn\.palette\.studio)?\.EditorActivity') 'Editor did not regain focus'
Test-MatchBitmap '32-reloaded' $export 0 200 720 720
Write-Output "PASS 32 System picker reload, preview matches exported JPEG. Evidence: $out"
