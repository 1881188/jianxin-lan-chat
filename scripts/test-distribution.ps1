param([Parameter(Mandatory=$true)][string]$ArchivePath)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$archive = (Resolve-Path -LiteralPath $ArchivePath).Path
$expectedHash = (Get-Content -LiteralPath "$archive.sha256" -Raw).Split(' ')[0].Trim()
if ((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -ne $expectedHash) { throw 'Archive checksum differs.' }
$testRoot = Join-Path $projectRoot ('.tools/distribution-smoke/check-' + [guid]::NewGuid().ToString('N'))
# Chinese characters and spaces exercise Windows path quoting after extraction.
$extractRoot = Join-Path $testRoot ('extracted ' + [char]0x89C1 + [char]0x4FE1)
[void](New-Item -ItemType Directory -Path $extractRoot)
Expand-Archive -LiteralPath $archive -DestinationPath $extractRoot
$package = @(Get-ChildItem -LiteralPath $extractRoot -Directory)
if ($package.Count -ne 1) { throw 'Expected one package directory.' }
$packageRoot = $package[0].FullName
foreach ($file in Get-ChildItem -LiteralPath $packageRoot -Recurse -File) {
    if ($file.Extension -in @('.db', '.sqlite', '.sqlite3') -or $file.Name -match 'junit|surefire|test-classes') {
        throw "Runtime ZIP contains unwanted data or test dependency: $($file.Name)"
    }
}
foreach ($line in Get-Content -LiteralPath "$packageRoot/SHA256SUMS.txt") {
    if ($line -notmatch '^([0-9a-f]{64})  (.+)$') { throw 'Invalid checksum manifest.' }
    $expected = $Matches[1]
    $filePath = Join-Path $packageRoot $Matches[2]
    if ((Get-FileHash -LiteralPath $filePath -Algorithm SHA256).Hash -ne $expected) { throw "File checksum differs: $filePath" }
}
foreach ($entry in @('start-server.cmd', 'start-client.cmd', 'start-demo.cmd')) {
    & "$packageRoot/$entry" -CheckOnly
    if ($LASTEXITCODE -ne 0) { throw "Packaged launcher check failed: $entry" }
}
$jdk = Get-ChildItem -LiteralPath "$projectRoot/.tools" -Directory -Filter 'jdk-17*' -ErrorAction SilentlyContinue | Select-Object -First 1
$jdkHome = if ($jdk) { $jdk.FullName } elseif ($env:JAVA_HOME) { $env:JAVA_HOME } else { throw 'Set JAVA_HOME to JDK 17 to compile the smoke probe.' }
$probeClasses = Join-Path $testRoot 'probe-classes'
[void](New-Item -ItemType Directory -Path $probeClasses)
$classpath = "$packageRoot/app/java-chat-system.jar;$packageRoot/lib/*"
& "$jdkHome/bin/javac.exe" --release 17 -encoding UTF-8 -cp $classpath -d $probeClasses "$PSScriptRoot/distribution/DistributionSmoke.java"
if ($LASTEXITCODE -ne 0) { throw 'Smoke probe compilation failed.' }
$java = "$packageRoot/runtime/bin/java.exe"
if (-not (Test-Path -LiteralPath $java)) { $java = "$jdkHome/bin/java.exe" }
$start = New-Object System.Diagnostics.ProcessStartInfo
$start.FileName = $java
# ProcessStartInfo uses the native Windows quoting rules; all paths are quoted separately.
$start.Arguments = '-Dfile.encoding=UTF-8 -cp "' + $classpath + ';' + $probeClasses + '" DistributionSmoke "' + $packageRoot + '"'
$start.WorkingDirectory = $testRoot
$start.UseShellExecute = $false
$start.CreateNoWindow = $true
$start.RedirectStandardOutput = $true
$start.RedirectStandardError = $true
$process = [System.Diagnostics.Process]::Start($start)
try {
    $stdout = $process.StandardOutput.ReadToEndAsync()
    $stderr = $process.StandardError.ReadToEndAsync()
    if (-not $process.WaitForExit(90000)) {
        & "$env:WINDIR/System32/taskkill.exe" /PID $process.Id /T /F | Out-Null
        throw 'Package smoke probe timed out; its own process tree was stopped.'
    }
    $stdout.Result | Tee-Object -FilePath "$testRoot/smoke-result.txt"
    $stderr.Result | Add-Content -LiteralPath "$testRoot/smoke-result.txt"
    if ($process.ExitCode -ne 0) { throw "Package smoke probe failed. See $testRoot/smoke-result.txt" }
} finally { $process.Dispose() }
Write-Output "SMOKE EVIDENCE: $testRoot"
