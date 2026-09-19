# Uses project-local tools when available; otherwise JAVA_HOME and Maven on PATH.
# Tool archives and Maven cache are local only and ignored by Git.
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$previousJavaHome = $env:JAVA_HOME
$previousPath = $env:PATH
Push-Location $projectRoot
try {
    $localJdk = Get-ChildItem -LiteralPath "$projectRoot/.tools" -Directory -Filter 'jdk-17*' -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($localJdk) {
        $env:JAVA_HOME = $localJdk.FullName
        $env:PATH = "$($localJdk.FullName)/bin;$env:PATH"
    }
    $maven = "$projectRoot/.tools/apache-maven-3.9.9/bin/mvn.cmd"
    if (-not (Test-Path -LiteralPath $maven)) {
        $maven = (Get-Command mvn.cmd -ErrorAction Stop).Source
    }
    if ($args.Count -eq 0) {
        & $maven --batch-mode --no-transfer-progress "-Dmaven.repo.local=$projectRoot/.tools/m2" clean verify
    } else {
        & $maven --batch-mode --no-transfer-progress "-Dmaven.repo.local=$projectRoot/.tools/m2" @args
    }
    $buildExitCode = $LASTEXITCODE
} finally {
    $env:JAVA_HOME = $previousJavaHome
    $env:PATH = $previousPath
    Pop-Location
}
exit $buildExitCode
