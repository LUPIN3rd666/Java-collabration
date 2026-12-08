param(
    [string]$JavaHome = 'D:\JAVA\JDK-17',
    [string]$Maven = 'D:\JAVA IntelliJ IDEA\IntelliJ IDEA 2026.2.3\plugins\maven-plugin\lib\maven3\bin\mvn.cmd',
    [string]$Repo = '',
    [switch]$DefectsOnly,
    [switch]$SkipDefects
)

$ErrorActionPreference = 'Stop'

$project = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
if ([string]::IsNullOrWhiteSpace($Repo)) {
    $Repo = (Resolve-Path (Join-Path $PSScriptRoot '..\..\.m2repo')).Path
}
$env:JAVA_HOME = $JavaHome
$java = Join-Path $JavaHome 'bin\java.exe'

# Windows PowerShell 5.1 raises a terminating NativeCommandError as soon as a
# native tool writes to stderr while $ErrorActionPreference is 'Stop'. Maven
# writes expected warnings there (for example the listener-isolation probe in
# CrossIterationProbeTest), so native calls are made with 'Continue' and their
# exit code is checked explicitly.
function Invoke-Native {
    param([string]$FilePath, [string[]]$Arguments, [ref]$ExitCode)
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        & $FilePath @Arguments
        $ExitCode.Value = $LASTEXITCODE
    }
    finally {
        $ErrorActionPreference = $previous
    }
}

function Invoke-Maven {
    param([string]$Label, [string[]]$MavenArgs)
    Write-Host ""
    Write-Host "=== $Label ===" -ForegroundColor Cyan
    $arguments = @('-B', '-ntp', "-Dmaven.repo.local=$Repo") + $MavenArgs
    $exitCode = 0
    Invoke-Native -FilePath $Maven -Arguments $arguments -ExitCode ([ref]$exitCode)
    if ($exitCode -ne 0) {
        throw "$Label failed with exit code $exitCode"
    }
}

Push-Location $project
try {
    if (-not $DefectsOnly) {
        Invoke-Maven 'Full test suite (328 tests)' @('test')
    }

    if (-not $SkipDefects) {
        Invoke-Maven 'Cross-iteration defect gate (5 probes)' @(
            '-Dintegration.defects=true',
            '-Dtest=CrossIterationProbeTest',
            'test'
        )
    }

    if (-not $DefectsOnly) {
        Invoke-Maven 'Package executable jar' @('-DskipTests', 'package')

        Write-Host ""
        Write-Host "=== CLI smoke: --simulate --steps 20 ===" -ForegroundColor Cyan
        $exitCode = 0
        Invoke-Native -FilePath $java -Arguments @(
            '-jar', 'target\stock-trading-simulator.jar',
            '--simulate', '--steps', '20', '--delay', '0'
        ) -ExitCode ([ref]$exitCode)
        if ($exitCode -ne 0) {
            throw "CLI smoke failed with exit code $exitCode"
        }
    }

    Write-Host ""
    Write-Host "Regression gate PASSED." -ForegroundColor Green
}
catch {
    Write-Host ""
    Write-Host "Regression gate FAILED: $($_.Exception.Message)" -ForegroundColor Red
    exit 1
}
finally {
    Pop-Location
}
