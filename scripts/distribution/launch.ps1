param(
    [ValidateSet('Server', 'Client', 'Demo')][string]$Mode = 'Client',
    [string]$BindAddress = '0.0.0.0',
    [ValidateRange(0, 65535)][int]$TcpPort = 5050,
    [ValidateRange(0, 65535)][int]$UdpPort = 5051,
    [switch]$CheckOnly
)
$ErrorActionPreference = 'Stop'
$packageRoot = Split-Path -Parent $PSScriptRoot
try {
    $java = Join-Path $packageRoot 'runtime/bin/java.exe'
    if (-not (Test-Path -LiteralPath $java)) {
        if ($env:JAVA_HOME -and (Test-Path -LiteralPath "$env:JAVA_HOME/bin/java.exe")) {
            $java = Join-Path $env:JAVA_HOME 'bin/java.exe'
        } else {
            $java = (Get-Command java.exe -ErrorAction Stop).Source
        }
    }
    $versionInfo = New-Object System.Diagnostics.ProcessStartInfo
    $versionInfo.FileName = $java
    $versionInfo.Arguments = '-XshowSettings:properties -version'
    $versionInfo.UseShellExecute = $false
    $versionInfo.CreateNoWindow = $true
    $versionInfo.RedirectStandardOutput = $true
    $versionInfo.RedirectStandardError = $true
    $versionProcess = [System.Diagnostics.Process]::Start($versionInfo)
    try {
        $versionOutput = $versionProcess.StandardError.ReadToEndAsync()
        $versionStdout = $versionProcess.StandardOutput.ReadToEndAsync()
        if (-not $versionProcess.WaitForExit(15000)) {
            $versionProcess.Kill()
            throw 'Java version check timed out.'
        }
        $versionText = $versionOutput.Result + $versionStdout.Result
        if ($versionProcess.ExitCode -ne 0 -or $versionText -notmatch 'java.specification.version\s*=\s*(\d+)') {
            throw 'Cannot determine Java version.'
        }
        if ([int]$Matches[1] -lt 17) { throw 'Java 17 or newer is required. Check JAVA_HOME.' }
    } finally { $versionProcess.Dispose() }
    foreach ($path in @('app/java-chat-system.jar', 'lib', 'sql/init.sql')) {
        if (-not (Test-Path -LiteralPath (Join-Path $packageRoot $path))) {
            throw "Missing package file: $path. Extract the complete ZIP first."
        }
    }
    if (@(Get-ChildItem -LiteralPath (Join-Path $packageRoot 'lib') -Filter '*.jar').Count -eq 0) {
        throw 'Runtime libraries are missing. Extract the complete ZIP first.'
    }
    if ($CheckOnly) {
        Write-Output "Package OK: $packageRoot"
        Write-Output "Java: $java"
        Write-Output "Mode: $Mode"
        exit 0
    }
    Push-Location $packageRoot
    try {
        $javaArgs = @('-Dfile.encoding=UTF-8', '-cp', 'app/java-chat-system.jar;lib/*')
        if ($Mode -eq 'Server') {
            Write-Output 'Starting server. Keep this window open; press Ctrl+C to stop.'
            $javaArgs += @('com.team.chat.server.ServerMain', $BindAddress, "$TcpPort", "$UdpPort")
        } else {
            $javaArgs += 'com.team.chat.client.ClientMain'
            if ($Mode -eq 'Client') { $javaArgs += '--real' }
        }
        & $java @javaArgs
        $javaExit = $LASTEXITCODE
    } finally { Pop-Location }
    exit $javaExit
} catch {
    [Console]::Error.WriteLine("Cannot start JianXin: " + $_.Exception.Message)
    [Console]::Error.WriteLine('Read README.txt for startup and port troubleshooting.')
    exit 1
}
