[CmdletBinding()]
param(
    [ValidatePattern('^(emulator-[0-9]+|127\.0\.0\.1:16512)$')][string]$Serial = 'emulator-5586',
    [ValidateRange(1,8)][int[]]$Cases = (1..8),
    [string]$Sdk = $env:ANDROID_HOME,
    [string]$Jdk = $env:JAVA_HOME
)
$ErrorActionPreference = 'Stop'
if (!$Sdk) { $Sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
if (!$Jdk) { $Jdk = & "$PSScriptRoot\..\..\tools\Find-Jdk.ps1" }
$root = (Resolve-Path -LiteralPath "$PSScriptRoot\..\..").Path
$adb = Join-Path $Sdk 'platform-tools\adb.exe'
$javac = Join-Path $Jdk 'bin\javac.exe'
$java = Join-Path $Jdk 'bin\java.exe'
$android = Get-ChildItem -Path "$Sdk\platforms\android-*\android.jar" |
    Sort-Object FullName -Descending | Select-Object -First 1 -ExpandProperty FullName
$d8 = Get-ChildItem -Path "$Sdk\build-tools\*\lib\d8.jar" |
    Sort-Object FullName -Descending | Select-Object -First 1 -ExpandProperty FullName
if (!$android -or !$d8) { throw 'Android SDK platform and build tools required.' }
if ((& $adb -s $Serial get-state) -ne 'device') { throw "Start the target emulator before running this check." }

$work = Join-Path $root '.local-test\engine'
$null = New-Item -ItemType Directory -Path $work -Force
$source = Join-Path $root 'app\src\main\java\cn\palette\studio'
& $javac "-J-Djava.io.tmpdir=$work" --release 17 -encoding UTF-8 -classpath $android -d $work "$source\PhotoEngine.java" "$source\Curves.java" "$PSScriptRoot\EngineRegression.java"
if ($LASTEXITCODE) { throw "Java compilation failed." }
$jar = Join-Path $work 'engine.jar'
& $java "-Djava.io.tmpdir=$work" -cp $d8 com.android.tools.r8.D8 --min-api 26 --lib $android --output $jar "$work\EngineRegression.class" "$work\cn\palette\studio\PhotoEngine.class" "$work\cn\palette\studio\Curves.class"
if ($LASTEXITCODE) { throw "DEX compilation failed." }

$remote = '/data/local/tmp/palette-qa-engine-' + [guid]::NewGuid().ToString('N') + '.jar'
$ids = ($Cases | Sort-Object -Unique) -join ' '
try {
    & $adb -s $Serial push $jar $remote
    if ($LASTEXITCODE) { throw "Unable to stage test DEX." }
    & $adb -s $Serial shell "chmod 444 $remote && CLASSPATH=$remote app_process /system/bin EngineRegression $ids"
    if ($LASTEXITCODE) { throw "Engine tests failed." }
} finally {
    & $adb -s $Serial shell "rm -f $remote"
    if ($LASTEXITCODE) { Write-Warning "Could not clean up temporary test file $remote" }
}
