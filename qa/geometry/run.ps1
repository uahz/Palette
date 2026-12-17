[CmdletBinding()]
param(
    [ValidatePattern('^emulator-[0-9]+$')]
    [string]$Serial = 'emulator-5586'
)
$ErrorActionPreference = 'Stop'
$project = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$source = Join-Path $project 'app\src\main\java\cn\palette\studio'
$temp = Join-Path $project '.local-test\geometry'
$classes = Join-Path $temp 'classes'
New-Item -ItemType Directory -Force -Path $classes | Out-Null
if (!$env:ANDROID_HOME) { $env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
if (!$env:JAVA_HOME) { $env:JAVA_HOME = & "$PSScriptRoot\..\..\tools\Find-Jdk.ps1" }
$sdk = $env:ANDROID_HOME
$adb = "$sdk\platform-tools\adb.exe"
$api = "$sdk\platforms\android-34"
$mock = "$api\optional\android.test.mock.jar"
$jar = "$temp\geometry.jar"
$remote = '/data/local/tmp/palette-geometry-' + [guid]::NewGuid().ToString('N')
& "$env:JAVA_HOME\bin\javac.exe" --release 17 -cp "$api\android.jar;$mock" -encoding UTF-8 -d $classes `
    "$source\EditState.java" "$source\PhotoCanvas.java" "$source\PhotoIO.java" "$PSScriptRoot\GeometryChecks.java"
if ($LASTEXITCODE -ne 0) { throw 'Geometry checks failed to compile' }
$files = @(Get-ChildItem -Path "$classes\cn\palette\studio" -Filter '*.class' | ForEach-Object { $_.FullName })
& "$sdk\build-tools\36.0.0\d8.bat" --lib "$api\android.jar" --lib $mock --min-api 26 --output $jar $files
if ($LASTEXITCODE -ne 0) { throw 'D8 failed' }
try {
    & $adb -s $Serial push $jar "$remote.jar"
    if ($LASTEXITCODE -ne 0) { throw 'Could not copy test JAR' }
    & $adb -s $Serial shell chmod 444 "$remote.jar"
    if ($LASTEXITCODE -ne 0) { throw 'Could not mark test JAR read-only' }
    $classpath = "$remote.jar" + ':/system/framework/android.test.mock.jar'
    & $adb -s $Serial shell "CLASSPATH=$classpath app_process / cn.palette.studio.GeometryChecks $remote.bin" |
        Tee-Object -FilePath "$temp\results.log"
    if ($LASTEXITCODE -ne 0) { throw 'Geometry checks failed' }
} finally {
    & $adb -s $Serial shell rm -f "$remote.jar" "$remote.bin.9" "$remote.bin.10" "$remote.bin.11"
}
