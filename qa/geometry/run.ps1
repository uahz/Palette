[CmdletBinding()]
param(
    [ValidatePattern('^(emulator-[0-9]+|127\.0\.0\.1:16512)$')]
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

# PhotoIO uses androidx.exifinterface and androidx.annotation. Take the resolved jars from the
# Gradle cache so the standalone javac/D8 run matches the app build. Run assembleDebug first.
function Get-AndroidxJar([string]$Path) {
    $root = Join-Path $env:USERPROFILE ".gradle\caches\modules-2\files-2.1\$Path"
    $file = Get-ChildItem -Path $root -Recurse -File -Include '*.jar','*.aar' -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if (!$file) { throw "Missing $Path in the Gradle cache. Run .\gradlew.bat assembleDebug first." }
    if ($file.Extension -eq '.jar') { return $file.FullName }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $out = Join-Path $temp ($file.BaseName + '.jar')
    $zip = [IO.Compression.ZipFile]::OpenRead($file.FullName)
    try {
        $entry = $zip.GetEntry('classes.jar')
        if (!$entry) { throw "No classes.jar inside $($file.FullName)" }
        [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $out, $true)
    } finally { $zip.Dispose() }
    return $out
}
$exifJar = Get-AndroidxJar 'androidx.exifinterface\exifinterface'
$annotationJar = Get-AndroidxJar 'androidx.annotation'
$kotlinJar = Get-AndroidxJar 'org.jetbrains.kotlin\kotlin-stdlib'
$classpath = @("$api\android.jar", $mock, $exifJar, $annotationJar, $kotlinJar) -join ';'

& "$env:JAVA_HOME\bin\javac.exe" --release 17 -cp $classpath -encoding UTF-8 -d $classes `
    "$source\EditState.java" "$source\Curves.java" "$source\PhotoCanvas.java" "$source\PhotoIO.java" "$PSScriptRoot\GeometryChecks.java"
if ($LASTEXITCODE -ne 0) { throw 'Geometry checks failed to compile' }
$files = @(Get-ChildItem -Path "$classes\cn\palette\studio" -Filter '*.class' | ForEach-Object { $_.FullName })
& "$sdk\build-tools\36.0.0\d8.bat" --lib "$api\android.jar" --lib $mock --min-api 26 --output $jar $files $exifJar $annotationJar
if ($LASTEXITCODE -ne 0) { throw 'D8 failed' }
if ((& $adb -s $Serial get-state) -ne 'device') { throw "Start the target emulator $Serial before running this check." }
try {
    & $adb -s $Serial push $jar "$remote.jar"
    if ($LASTEXITCODE -ne 0) { throw 'Could not copy test JAR' }
    & $adb -s $Serial shell chmod 444 "$remote.jar"
    if ($LASTEXITCODE -ne 0) { throw 'Could not mark test JAR read-only' }
    $runtime = "$remote.jar" + ':/system/framework/android.test.mock.jar'
    & $adb -s $Serial shell "CLASSPATH=$runtime app_process / cn.palette.studio.GeometryChecks $remote.bin" |
        Tee-Object -FilePath "$temp\results.log"
    if ($LASTEXITCODE -ne 0) { throw 'Geometry checks failed' }
} finally {
    & $adb -s $Serial shell rm -f "$remote.jar" "$remote.bin.9" "$remote.bin.10" "$remote.bin.11"
}
