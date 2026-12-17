# Locate a JDK without pinning developer-specific installation paths.
$ErrorActionPreference = 'Stop'
$locations = @($env:JAVA_HOME, $env:STUDIO_JDK, "$env:ProgramFiles\Android\Android Studio\jbr")
foreach ($key in 'HKLM:\SOFTWARE\Android Studio', 'HKCU:\SOFTWARE\Android Studio') {
    $studio = (Get-ItemProperty -LiteralPath $key -ErrorAction SilentlyContinue).Path
    if ($studio) { $locations += Join-Path $studio 'jbr' }
}
$compiler = Get-Command javac.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
if ($compiler) { $locations += Split-Path -Parent (Split-Path -Parent $compiler.Source) }
foreach ($location in $locations) {
    if ($location -and (Test-Path -LiteralPath (Join-Path $location 'bin\javac.exe'))) {
        return $location
    }
}
throw 'Set JAVA_HOME to a JDK installation.'
