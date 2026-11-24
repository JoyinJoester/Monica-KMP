param([Parameter(Mandatory)][string]$DistributionDirectory)
$ErrorActionPreference = 'Stop'
$distribution = (Resolve-Path -LiteralPath $DistributionDirectory).Path
$launcher = Join-Path $distribution 'app/resources/native-messaging/MonicaBrowserNative.exe'
if (-not (Test-Path -LiteralPath $launcher -PathType Leaf)) { throw 'The packaged browser native launcher is missing.' }
$hostName = 'com.monicapass.kmp.credentials.native_v2'
$manifestDirectory = Join-Path $env:LOCALAPPDATA 'Monica KMP/browser-native-v2'
New-Item -ItemType Directory -Force -Path $manifestDirectory | Out-Null
$manifestPath = Join-Path $manifestDirectory "$hostName.json"
foreach ($browser in @('Google/Chrome', 'Microsoft/Edge')) {
    $key = "HKCU:\Software\$browser\NativeMessagingHosts\$hostName"
    if ((Test-Path -LiteralPath $key) -and (Get-Item -LiteralPath $key).GetValue('') -ne $manifestPath) {
        throw 'An existing browser registration uses another manifest. Preserve it and review the registration first.'
    }
}
if (Test-Path -LiteralPath $manifestPath) {
    $previous = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
    if ($previous.name -ne $hostName -or $previous.type -ne 'stdio' -or
        @($previous.allowed_origins).Count -ne 1 -or $previous.allowed_origins[0] -ne 'chrome-extension://ocblbekhljjegadaehklnpblapjnpeho/') {
        throw 'An existing manifest has a different identity. Preserve it and review it first.'
    }
}
$manifest = [ordered]@{name=$hostName;description='Monica KMP credential connection';path=$launcher;type='stdio';allowed_origins=@('chrome-extension://ocblbekhljjegadaehklnpblapjnpeho/')} | ConvertTo-Json
[System.IO.File]::WriteAllText($manifestPath, $manifest, [System.Text.UTF8Encoding]::new($false))
foreach ($browser in @('Google/Chrome', 'Microsoft/Edge')) {
    $key = "HKCU:\Software\$browser\NativeMessagingHosts\$hostName"
    New-Item -Force -Path $key | Out-Null
    Set-Item -LiteralPath $key -Value $manifestPath
}
Write-Output 'Registered the Monica KMP browser connection for the current user.'
