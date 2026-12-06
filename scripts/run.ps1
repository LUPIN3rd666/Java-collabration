param([string]$Config='config/demo.properties', [switch]$TestOnly, [switch]$Rebuild, [switch]$Headless)
$ErrorActionPreference='Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
try {
    if ($env:JAVA_HOME -and (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin/java.exe'))) {
        $javaExe=Join-Path $env:JAVA_HOME 'bin/java.exe'
    } else {
        $javaExe=(Get-Command java.exe -ErrorAction Stop).Source
    }
    $jar=Join-Path (Get-Location) 'target/auction-lab-1.0.0.jar'
    $needBuild=$TestOnly -or $Rebuild -or !(Test-Path -LiteralPath $jar)
    if (!$needBuild) {
        $built=(Get-Item -LiteralPath $jar).LastWriteTimeUtc
        $newer=Get-ChildItem src/main -Recurse -File | Where-Object { $_.LastWriteTimeUtc -gt $built } | Select-Object -First 1
        $needBuild=($null -ne $newer) -or ((Get-Item pom.xml).LastWriteTimeUtc -gt $built)
    }
    if ($needBuild) {
        $maven=(Get-Command mvn.cmd -ErrorAction Stop).Source
        Write-Host 'Building and running JUnit tests. First build needs Internet access.'
        & $maven '-Dmaven.repo.local=.m2' '-B' '-ntp' 'package'
        if ($LASTEXITCODE -ne 0) { throw "Maven failed with exit code $LASTEXITCODE" }
    }
    if ($TestOnly) { exit 0 }
    if (!(Test-Path -LiteralPath $Config)) { throw "Configuration file not found: $Config" }
    New-Item -ItemType Directory -Path logs -Force | Out-Null
    $runLog=Join-Path 'logs' ('application-'+(Get-Date -Format 'yyyyMMdd-HHmmss')+'-'+$PID+'.log')
    Write-Host "Starting with $javaExe and $Config"
    Write-Host "Log: $runLog"
    # Native stderr warnings must remain visible without becoming terminating PS errors.
    $ErrorActionPreference='Continue'
    if ($Headless) {
        & $javaExe '--enable-native-access=ALL-UNNAMED' '-cp' 'target/classes;target/lib/*' 'edu.course.market.DemoRunner' $Config 2>&1 | ForEach-Object { $_.ToString() } | Tee-Object -FilePath $runLog
    } else {
        $fxModulePath=(Get-ChildItem -LiteralPath 'target/lib' -Filter 'javafx-*-win.jar' | ForEach-Object { $_.FullName }) -join ';'
        & $javaExe '--enable-native-access=javafx.graphics' '--module-path' $fxModulePath '--add-modules' 'javafx.controls' '-cp' $jar 'edu.course.market.Launcher' $Config 2>&1 | ForEach-Object { $_.ToString() } | Tee-Object -FilePath $runLog
    }
    $result=$LASTEXITCODE
    if ($result -ne 0) { throw "Java failed with exit code $result" }
    exit 0
} catch {
    Write-Host "ERROR: $($_.Exception.Message)" -ForegroundColor Red
    Write-Host 'Requires JDK 21+ and Maven 3.9+. Check JAVA_HOME, PATH and the configuration.'
    exit 1
}
