param(
    [switch]$NoStartup
)

$ErrorActionPreference = 'Stop'
$hostName = 'com.monicapass.kmp'
$chromeOrigin = 'chrome-extension://dhocecodmplfgimajabbfokjbpdglnik/'
$firefoxExtension = 'monica-kmp@monicapass.com'
$scriptRoot = (Resolve-Path -LiteralPath $PSScriptRoot).Path
$searchRoot = (Get-Item -LiteralPath $scriptRoot).Parent.Parent.Parent.FullName
$exe = Get-ChildItem -LiteralPath $searchRoot -Filter 'Monica KMP.exe' -Recurse -File | Select-Object -First 1
if ($null -eq $exe) {
    throw 'Monica KMP.exe was not found below the distribution directory.'
}
$exePath = $exe.FullName
$manifestRoot = Join-Path $env:LOCALAPPDATA 'Monica KMP\native-messaging'
New-Item -ItemType Directory -Force -Path $manifestRoot | Out-Null

$chromeManifest = [ordered]@{
    name = $hostName
    description = 'Monica KMP native messaging host'
    path = $exePath
    type = 'stdio'
    allowed_origins = @($chromeOrigin)
} | ConvertTo-Json -Depth 4
$firefoxManifest = [ordered]@{
    name = $hostName
    description = 'Monica KMP native messaging host'
    path = $exePath
    type = 'stdio'
    allowed_extensions = @($firefoxExtension)
} | ConvertTo-Json -Depth 4
Set-Content -LiteralPath (Join-Path $manifestRoot "$hostName.json") -Value $chromeManifest -Encoding UTF8
Set-Content -LiteralPath (Join-Path $manifestRoot "$hostName.firefox.json") -Value $firefoxManifest -Encoding UTF8

$registrations = @(
    "HKCU:\Software\Google\Chrome\NativeMessagingHosts\$hostName",
    "HKCU:\Software\Microsoft\Edge\NativeMessagingHosts\$hostName",
    "HKCU:\Software\Mozilla\NativeMessagingHosts\$hostName"
)
foreach ($key in $registrations) {
    New-Item -Force -Path $key | Out-Null
    $manifestPath = if ($key -like '*Mozilla*') {
        Join-Path $manifestRoot "$hostName.firefox.json"
    } else {
        Join-Path $manifestRoot "$hostName.json"
    }
    Set-Item -LiteralPath $key -Value $manifestPath
}

$protocolKey = 'HKCU:\Software\Classes\monica-kmp'
New-Item -Force -Path "$protocolKey\shell\open\command" | Out-Null
Set-Item -LiteralPath $protocolKey -Value 'URL:Monica KMP Protocol'
Set-ItemProperty -LiteralPath $protocolKey -Name 'URL Protocol' -Value ''
Set-Item -LiteralPath "$protocolKey\shell\open\command" -Value ('"{0}" "%1"' -f $exePath)

if (-not $NoStartup) {
    $runKey = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run'
    Set-ItemProperty -LiteralPath $runKey -Name 'Monica KMP' -Value ('"{0}" --startup' -f $exePath)
}

Write-Output "Installed $hostName native messaging and monica-kmp:// registration for the current user."
