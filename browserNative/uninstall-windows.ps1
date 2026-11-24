param()
$ErrorActionPreference = 'Stop'
$hostName = 'com.monicapass.kmp.credentials.native_v2'
$manifestPath = Join-Path $env:LOCALAPPDATA "Monica KMP/browser-native-v2/$hostName.json"
foreach ($browser in @('Google/Chrome', 'Microsoft/Edge')) {
    $key = "HKCU:\Software\$browser\NativeMessagingHosts\$hostName"
    if (Test-Path -LiteralPath $key) {
        if ((Get-Item -LiteralPath $key).GetValue('') -ne $manifestPath -or (Get-ChildItem -LiteralPath $key).Count -gt 0) {
            throw 'The browser registration changed. Preserve it and review it first.'
        }
    }
}
if (Test-Path -LiteralPath $manifestPath) {
    $manifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
    if ($manifest.name -ne $hostName -or $manifest.type -ne 'stdio' -or
        @($manifest.allowed_origins).Count -ne 1 -or $manifest.allowed_origins[0] -ne 'chrome-extension://ocblbekhljjegadaehklnpblapjnpeho/') {
        throw 'The manifest changed. Preserve it and review it first.'
    }
}
foreach ($browser in @('Google/Chrome', 'Microsoft/Edge')) {
    $key = "HKCU:\Software\$browser\NativeMessagingHosts\$hostName"
    if (Test-Path -LiteralPath $key) { Remove-Item -LiteralPath $key }
}
if (Test-Path -LiteralPath $manifestPath) { Remove-Item -LiteralPath $manifestPath }
Write-Output 'Removed the Monica KMP v2 browser connection for the current user.'
