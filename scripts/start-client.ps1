param([switch]$Real)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
Push-Location $projectRoot
try {
    & mvn --batch-mode --no-transfer-progress -DskipTests compile
    if ($LASTEXITCODE -ne 0) { throw 'Client compilation failed.' }
    $java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/javaw.exe' } else { (Get-Command javaw.exe -ErrorAction Stop).Source }
    $clientArgs = @('-Dfile.encoding=UTF-8', '-cp', 'target/classes', 'com.team.chat.client.ClientMain')
    if ($Real) { $clientArgs += '--real' }
    Start-Process -FilePath $java -ArgumentList $clientArgs -WorkingDirectory $projectRoot
} finally { Pop-Location }
