param([switch]$SkipTests, [switch]$WithoutRuntime, [switch]$AllowDirty)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
Push-Location $projectRoot
try {
    $revision = (& git rev-parse --verify HEAD).Trim()
    if ($LASTEXITCODE -ne 0) { throw 'Cannot determine source revision.' }
    $dirty = [bool](& git status --porcelain)
    if ($dirty -and -not $AllowDirty) { throw 'Commit your changes first, or use -AllowDirty for a trial package.' }
    $suffix = if ($WithoutRuntime) { '-no-runtime' } else { '' }
    $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
    $name = "JianXin-Windows-x64-$stamp-$($revision.Substring(0,7))$suffix"
    $packageRoot = Join-Path $projectRoot "outputs/packages/$name"
    # Unique output directories avoid overwriting a package or mixing stale dependencies.
    if (Test-Path -LiteralPath $packageRoot) { throw "Output already exists: $packageRoot" }
    [void](New-Item -ItemType Directory -Path "$packageRoot/app", "$packageRoot/lib", "$packageRoot/sql", "$packageRoot/scripts")
    $mavenArgs = @('-Pdistribution', "-Ddistribution.libDirectory=$packageRoot/lib", 'verify')
    if ($SkipTests) { $mavenArgs += '-DskipTests' }
    & powershell.exe -NoProfile -ExecutionPolicy Bypass -File "$PSScriptRoot/maven.ps1" @mavenArgs
    if ($LASTEXITCODE -ne 0) { throw 'Maven build failed; the incomplete output is not a release package.' }
    [xml]$pom = Get-Content -LiteralPath "$projectRoot/pom.xml" -Raw
    $jar = "$projectRoot/target/$($pom.project.artifactId)-$($pom.project.version).jar"
    Copy-Item -LiteralPath $jar -Destination "$packageRoot/app/java-chat-system.jar"
    Copy-Item -LiteralPath "$projectRoot/sql/init.sql" -Destination "$packageRoot/sql/init.sql"
    Copy-Item -LiteralPath "$PSScriptRoot/distribution/launch.ps1" -Destination "$packageRoot/scripts/launch.ps1"
    foreach ($file in @('start-server.cmd', 'start-client.cmd', 'start-demo.cmd', 'README.txt')) {
        Copy-Item -LiteralPath "$PSScriptRoot/distribution/$file" -Destination $packageRoot
    }
    if (-not $WithoutRuntime) {
        $jdk = Get-ChildItem -LiteralPath "$projectRoot/.tools" -Directory -Filter 'jdk-17*' -ErrorAction SilentlyContinue | Select-Object -First 1
        $jdkHome = if ($jdk) { $jdk.FullName } elseif ($env:JAVA_HOME) { $env:JAVA_HOME } else { throw 'Set JAVA_HOME to JDK 17 to include a runtime.' }
        $releaseInfo = Get-Content -LiteralPath "$jdkHome/release" -Raw
        if ($releaseInfo -notmatch 'JAVA_VERSION="17[."]' -or $releaseInfo -notmatch 'OS_ARCH="(amd64|x86_64)"' -or $releaseInfo -notmatch 'OS_NAME="Windows"') {
            throw 'The bundled runtime must be built from a Windows x64 JDK 17.'
        }
        & "$jdkHome/bin/jlink.exe" --add-modules java.se,jdk.unsupported --strip-debug --no-header-files --no-man-pages --compress=2 --output "$packageRoot/runtime"
        if ($LASTEXITCODE -ne 0) { throw 'jlink failed.' }
        # Retain vendor license/notice files as well as jlink's per-module legal directory.
        foreach ($notice in @('LICENSE', 'NOTICE')) {
            if (Test-Path -LiteralPath "$jdkHome/$notice") { Copy-Item -LiteralPath "$jdkHome/$notice" -Destination "$packageRoot/runtime/$notice" }
        }
    }
    $version = @(
        'JianXin LAN Chat', "Source commit: $revision", "Working tree modified: $dirty",
        "Built at: $(Get-Date -Format 'yyyy-MM-ddTHH:mm:sszzz')", 'Platform: Windows x64',
        "Bundled Java 17 runtime: $(-not $WithoutRuntime)", "Tests executed by this build: $(-not $SkipTests)",
        'Default ports: TCP 5050 / UDP 5051', 'Server database and uploads are NOT included.'
    )
    $version | Set-Content -LiteralPath "$packageRoot/VERSION.txt" -Encoding UTF8
    $hashes = Get-ChildItem -LiteralPath $packageRoot -File -Recurse | Sort-Object FullName | ForEach-Object {
        $relative = $_.FullName.Substring($packageRoot.Length + 1).Replace('\','/')
        "$( (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant())  $relative"
    }
    $hashes | Set-Content -LiteralPath "$packageRoot/SHA256SUMS.txt" -Encoding UTF8
    $archive = "$packageRoot.zip"
    Compress-Archive -LiteralPath $packageRoot -DestinationPath $archive -CompressionLevel Optimal
    $zipHash = (Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash.ToLowerInvariant()
    "$zipHash  $name.zip" | Set-Content -LiteralPath "$archive.sha256" -Encoding ASCII
    Write-Output "PACKAGE: $archive"
    Write-Output "SHA256: $zipHash"
} finally { Pop-Location }
