param(
    [Parameter(Mandatory = $true)][string]$Owner,
    [Parameter(Mandatory = $true)][string]$Repo
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $root

$env:GITHUB_REPOSITORY = "$Owner/$Repo"

& .\gradlew.bat make makePluginsJson
if ($LASTEXITCODE -ne 0) {
    throw "Gradle build failed"
}

$cs3 = Join-Path $root "FourKHdHub\build\FourKHdHub.cs3"
$plugins = Join-Path $root "build\plugins.json"

if (-not (Test-Path $cs3)) { throw "Missing $cs3" }
if (-not (Test-Path $plugins)) { throw "Missing $plugins" }

Copy-Item $cs3 (Join-Path $root "FourKHdHub.cs3") -Force
Copy-Item $plugins (Join-Path $root "plugins.json") -Force

$manifest = [ordered]@{
    name = "CloudStream Plugins"
    description = "Personal CloudStream provider repository"
    manifestVersion = 1
    pluginLists = @("https://raw.githubusercontent.com/$Owner/$Repo/main/plugins.json")
}

$json = $manifest | ConvertTo-Json -Depth 5
[IO.File]::WriteAllText(
    (Join-Path $root "repo.json"),
    $json,
    (New-Object Text.UTF8Encoding($false))
)

Write-Host ""
Write-Host "Created:"
Write-Host "  repo.json"
Write-Host "  plugins.json"
Write-Host "  FourKHdHub.cs3"
Write-Host ""
Write-Host "CloudStream repository URL:"
Write-Host "https://raw.githubusercontent.com/$Owner/$Repo/main/repo.json"
