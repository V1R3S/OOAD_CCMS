param([switch]$Test, [switch]$UiTest)
$ErrorActionPreference = 'Stop'
$jdkHome = $env:JAVA_HOME
if (!$jdkHome -or !(Test-Path (Join-Path $jdkHome 'bin\javac.exe'))) {
    $localJdk = Get-ChildItem -LiteralPath "$PSScriptRoot\.tools\java" -Directory -ErrorAction SilentlyContinue | Select-Object -First 1
    $jdkHome = if ($localJdk) { $localJdk.FullName } else { $null }
}
$javac = if ($jdkHome) { Join-Path $jdkHome 'bin\javac.exe' } else { 'javac' }
$jar = if ($jdkHome) { Join-Path $jdkHome 'bin\jar.exe' } else { 'jar' }
if (!(Get-Command $javac -ErrorAction SilentlyContinue)) {
    throw 'Arena needs JDK 17 or newer. Install a JDK and set JAVA_HOME or add its bin folder to PATH. A Java runtime alone cannot build the application.'
}
$versionText = (& $javac -version 2>&1 | Out-String)
if ($versionText -notmatch 'javac (\d+)' -or [int]$Matches[1] -lt 17) {
    throw 'Arena needs JDK 17 or newer. Update JAVA_HOME to a supported JDK.'
}
Push-Location $PSScriptRoot
try {
    # Only the compiled output is removed.
    $classes = Join-Path $PSScriptRoot 'build\app-classes'
    if (Test-Path -LiteralPath $classes) { Remove-Item -LiteralPath $classes -Recurse -Force }
    New-Item -ItemType Directory -Path $classes -Force | Out-Null
    $sources = @(Get-ChildItem src\main\java -Filter *.java -Recurse | ForEach-Object FullName)
    & $javac -encoding UTF-8 --release 17 -d build\app-classes @sources
    if ($LASTEXITCODE -ne 0) { throw 'Java compilation failed.' }
    & $jar "-J-Djava.io.tmpdir=$PSScriptRoot\build" --create --file build\arena.jar --main-class edu.aau.arena.ui.ArenaApp -C build\app-classes . -C $PSScriptRoot aau.png
    if ($LASTEXITCODE -ne 0) { throw 'JAR packaging failed.' }
    Write-Host 'Built build\arena.jar'
    # The tests are JUnit tests, so Maven runs them. -UiTest adds the tests that open windows.
    if ($Test -or $UiTest) {
        $localMaven = Get-ChildItem -Path "$PSScriptRoot\.tools\maven\*\bin\mvn.cmd" -ErrorAction SilentlyContinue | Select-Object -First 1
        $maven = if (Get-Command mvn -ErrorAction SilentlyContinue) { 'mvn' } elseif ($localMaven) { $localMaven.FullName } else { throw 'The tests need Maven 3.9 or newer on the PATH.' }
        if ($jdkHome) { $env:JAVA_HOME = $jdkHome }
        $goals = @('test')
        if ($UiTest) { $goals = @('-Pui-tests', 'test') }
        & $maven -B @goals
        if ($LASTEXITCODE -ne 0) { throw 'Tests failed.' }
    }
} finally { Pop-Location }
