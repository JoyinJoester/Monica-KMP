param([Parameter(Mandatory)][string]$Root)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$env:LOCALAPPDATA = Join-Path $Root 'localapp'
$registry = @{}
$allowed = @('HKCU:\Software\Google\Chrome\NativeMessagingHosts\com.monicapass.kmp.credentials.native_v2',
    'HKCU:\Software\Microsoft\Edge\NativeMessagingHosts\com.monicapass.kmp.credentials.native_v2')
function Normalize-Key([string]$Value) { $Value.Replace('/', '\') }
function Test-Path {
    param([string]$LiteralPath, [string]$Path, [string]$PathType)
    $selected = if ($LiteralPath) { $LiteralPath } else { $Path }
    if ($selected.StartsWith('HKCU:')) { return $registry.ContainsKey((Normalize-Key $selected)) }
    Microsoft.PowerShell.Management\Test-Path @PSBoundParameters
}
function New-Item {
    param([string]$LiteralPath, [string]$Path, [string]$ItemType, [switch]$Force)
    $selected = if ($LiteralPath) { $LiteralPath } else { $Path }
    if ($selected.StartsWith('HKCU:')) {
        $key = Normalize-Key $selected
        if ($key -notin $allowed) { throw 'Unexpected registry write, including startup or protocol registration' }
        if (-not $registry.ContainsKey($key)) { $registry[$key] = $null }
        return
    }
    Microsoft.PowerShell.Management\New-Item @PSBoundParameters
}
function Get-Item {
    param([string]$LiteralPath)
    if ($LiteralPath.StartsWith('HKCU:')) {
        $value = [pscustomobject]@{Value=$registry[(Normalize-Key $LiteralPath)]}
        $value | Add-Member ScriptMethod GetValue { param($Name) $this.Value }
        return $value
    }
    Microsoft.PowerShell.Management\Get-Item @PSBoundParameters
}
function Set-Item {
    param([string]$LiteralPath, [string]$Value)
    if ($LiteralPath.StartsWith('HKCU:')) {
        $key = Normalize-Key $LiteralPath
        if ($key -notin $allowed -or -not $registry.ContainsKey($key)) { throw 'Unexpected registry update' }
        $registry[$key] = $Value
        return
    }
    throw 'Unexpected non-registry Set-Item'
}
function Get-ChildItem {
    param([string]$LiteralPath)
    if ($LiteralPath.StartsWith('HKCU:')) { return }
    Microsoft.PowerShell.Management\Get-ChildItem @PSBoundParameters
}
function Remove-Item {
    param([string]$LiteralPath)
    if ($LiteralPath.StartsWith('HKCU:')) {
        $key = Normalize-Key $LiteralPath
        if ($key -notin $allowed) { throw 'Unexpected registry removal' }
        $registry.Remove($key)
        return
    }
    Microsoft.PowerShell.Management\Remove-Item @PSBoundParameters
}
function Set-ItemProperty { throw 'Property writes, including startup, are forbidden in this fixture' }
function New-ItemProperty { throw 'Property writes are forbidden in this fixture' }
function Remove-ItemProperty { throw 'Property removals are forbidden in this fixture' }

$install = Join-Path $Root 'install.ps1'
$uninstall = Join-Path $Root 'uninstall.ps1'
$distribution = Join-Path $Root 'distribution'
& $install -DistributionDirectory $distribution
if ($registry.Count -ne 2) { throw 'Expected exactly two scoped browser registrations' }
$manifestPath = $registry[$allowed[0]]
if ($manifestPath -ne $registry[$allowed[1]]) { throw 'Browser manifest disagreement' }
$manifestBytes = [IO.File]::ReadAllBytes($manifestPath)
$manifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
if ($manifest.name -ne 'com.monicapass.kmp.credentials.native_v2' -or $manifest.type -ne 'stdio' -or
    @($manifest.allowed_origins).Count -ne 1 -or $manifest.allowed_origins[0] -ne 'chrome-extension://ocblbekhljjegadaehklnpblapjnpeho/' -or
    $manifest.path -ne (Join-Path $distribution 'app/resources/native-messaging/MonicaBrowserNative.exe')) { throw 'Invalid installed manifest' }
$registry[$allowed[0]] = 'owned-by-another-registration.json'
$installBlocked = $false
try { & $install -DistributionDirectory $distribution } catch { $installBlocked = $true }
$uninstallBlocked = $false
try { & $uninstall } catch { $uninstallBlocked = $true }
if (-not $installBlocked -or -not $uninstallBlocked -or $registry[$allowed[0]] -ne 'owned-by-another-registration.json' -or
    $registry[$allowed[1]] -ne $manifestPath -or
    [Convert]::ToBase64String([IO.File]::ReadAllBytes($manifestPath)) -ne [Convert]::ToBase64String($manifestBytes)) {
    throw 'Changed registrations or manifests were overwritten or removed'
}
$registry[$allowed[0]] = $manifestPath
& $uninstall
if ($registry.Count -ne 0 -or (Test-Path -LiteralPath $manifestPath)) { throw 'Owned registration cleanup incomplete' }
[ordered]@{created=2;removed=2;noStartupWrites=$true;changedRegistrationPreserved=$true;changedManifestPreserved=$true} | ConvertTo-Json -Compress
