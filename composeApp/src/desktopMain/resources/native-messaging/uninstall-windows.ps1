param()

$ErrorActionPreference = 'Stop'
$hostName = 'com.monicapass.kmp'
$keys = @(
    "HKCU:\Software\Google\Chrome\NativeMessagingHosts\$hostName",
    "HKCU:\Software\Microsoft\Edge\NativeMessagingHosts\$hostName",
    "HKCU:\Software\Mozilla\NativeMessagingHosts\$hostName"
)
foreach ($key in $keys) {
    if (Test-Path -LiteralPath $key) { Remove-Item -LiteralPath $key -Recurse -Force }
}
$protocolKey = 'HKCU:\Software\Classes\monica-kmp'
if (Test-Path -LiteralPath $protocolKey) { Remove-Item -LiteralPath $protocolKey -Recurse -Force }
$runKey = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run'
if (Test-Path -LiteralPath $runKey) { Remove-ItemProperty -LiteralPath $runKey -Name 'Monica KMP' -ErrorAction SilentlyContinue }
$manifestRoot = Join-Path $env:LOCALAPPDATA 'Monica KMP\native-messaging'
if (Test-Path -LiteralPath $manifestRoot) { Remove-Item -LiteralPath $manifestRoot -Recurse -Force }
Write-Output "Removed $hostName native messaging, startup, and protocol registrations."
