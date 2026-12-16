param([Parameter(Mandatory)][string]$TargetDir, [Parameter(Mandatory)][string]$Bindings, [Parameter(Mandatory)][string]$Resources)
$ErrorActionPreference = 'Stop'
if (-not [Environment]::Is64BitProcess -or -not [System.Runtime.InteropServices.RuntimeInformation]::IsOSPlatform([System.Runtime.InteropServices.OSPlatform]::Windows)) { throw 'Windows x64 is required' }
$sourceRoot = Join-Path $PSScriptRoot 'native'
$manifest = Get-Content (Join-Path $sourceRoot 'ANDROID_SOURCE_MANIFEST.json') -Raw | ConvertFrom-Json
$binaryManifest = Get-Content (Join-Path $sourceRoot 'BINARY_SOURCE_MANIFEST.json') -Raw | ConvertFrom-Json
foreach ($entry in $binaryManifest.PSObject.Properties) {
    $actual = (Get-FileHash -LiteralPath (Join-Path $sourceRoot $entry.Name) -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actual -ne $entry.Value) { throw "Binary native fixture changed: $($entry.Name)" }
}
foreach ($entry in $manifest.files.PSObject.Properties) {
    # The manifest normalizes CRLF bytes, including binary format fixtures.
    # Latin1 preserves every byte; UTF-8 decoding would corrupt those fixtures.
    $original = [System.IO.File]::ReadAllBytes((Join-Path $sourceRoot $entry.Name))
    $normalized = [System.Text.Encoding]::Latin1.GetString($original).Replace("`r`n", "`n")
    $bytes = [System.Text.Encoding]::Latin1.GetBytes($normalized)
    $actual = [Convert]::ToHexString([System.Security.Cryptography.SHA256]::HashData($bytes)).ToLowerInvariant()
    if ($actual -ne $entry.Value) { throw "Pinned native source changed: $($entry.Name)" }
}
if ((& uniffi-bindgen --version) -ne 'uniffi-bindgen 0.31.1') { throw 'Install uniffi-bindgen 0.31.1 before building' }
# Compile the verified Android tree plus the separately attributed PC extension.
# Never edit the pinned reference tree to add a desktop-only ABI.
$compiledRoot = Join-Path $PSScriptRoot 'build/native-pc-source-windows-x86_64'
New-Item -ItemType Directory -Path $compiledRoot -Force | Out-Null
Get-ChildItem -LiteralPath $sourceRoot | Copy-Item -Destination $compiledRoot -Recurse -Force
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'native-overlay/pc_guarded_composite.rs') -Destination (Join-Path $compiledRoot 'crates/mdbx-ffi/src/pc_guarded_composite.rs') -Force
Add-Content -LiteralPath (Join-Path $compiledRoot 'crates/mdbx-ffi/src/lib.rs') -Value "`nmod pc_guarded_composite;" -Encoding utf8NoBOM
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'native-overlay/pc_revision.rs') -Destination (Join-Path $compiledRoot 'crates/mdbx-storage/src/pc_revision.rs') -Force
Add-Content -LiteralPath (Join-Path $compiledRoot 'crates/mdbx-storage/src/lib.rs') -Value "`npub mod pc_revision;" -Encoding utf8NoBOM
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'native-overlay/pc_snapshots.rs') -Destination (Join-Path $compiledRoot 'crates/mdbx-ffi/src/pc_snapshots.rs') -Force
Add-Content -LiteralPath (Join-Path $compiledRoot 'crates/mdbx-ffi/src/lib.rs') -Value "`nmod pc_snapshots;" -Encoding utf8NoBOM
& python (Join-Path $PSScriptRoot 'build-native.py') --apply-tree-overlay $compiledRoot
if ($LASTEXITCODE) { throw 'MDBX tree retirement overlay failed' }
& cargo build --manifest-path "$compiledRoot/Cargo.toml" --locked --release -p mdbx-ffi --jobs 1 --target-dir $TargetDir
if ($LASTEXITCODE) { throw 'MDBX native build failed' }
$library = Join-Path $TargetDir 'release/mdbx_ffi.dll'
Push-Location -LiteralPath $compiledRoot
try {
    & uniffi-bindgen generate --library $library --language kotlin --config "$sourceRoot/bindings-windows.toml" --out-dir $Bindings
    if ($LASTEXITCODE) { throw 'MDBX bindings generation failed' }
} finally { Pop-Location }
$resourceDir = Join-Path $Resources 'monica-native/windows-x86_64'
New-Item -ItemType Directory -Path $resourceDir -Force | Out-Null
Copy-Item -LiteralPath $library -Destination (Join-Path $resourceDir 'mdbx_ffi.dll')
(Get-FileHash -LiteralPath $library -Algorithm SHA256).Hash.ToLowerInvariant() | Set-Content (Join-Path $resourceDir 'mdbx_ffi.sha256') -Encoding utf8NoBOM
Copy-Item -LiteralPath "$sourceRoot/LICENSE" -Destination (Join-Path $resourceDir 'LICENSE')
