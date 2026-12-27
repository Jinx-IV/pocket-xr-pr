# Lets GitHub sign Pocket XR's releases (docs/RELEASE.md). Run once, on the PC that has the keys. It asks for the release
# key's password one last time, checks it opens the right key, and puts the release key and the Google Play upload key in
# the "release" environment of the GitHub repository. GitHub never shows a secret again, not even to its owner, and gives
# these only to a run from main that you have approved. This never shows or saves a password, and leaves both key files
# where they are.
#
#   powershell -ExecutionPolicy Bypass -File tools\release\setup-windows.ps1
param(
    [string]$Repo = 'pocket-xr/pocket-xr',
    [string]$GradleProperties = (Join-Path $env:USERPROFILE '.gradle\gradle.properties'),
    [string]$UploadProperties = (Join-Path $PSScriptRoot '..\..\keystore.properties'),
    [string]$Keytool = 'C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe'
)
$ErrorActionPreference = 'Stop'
# README.md and docs/PLAY.md.
$ReleaseCert = '33ead4cdfac9571696abcb2aea4465891c30ed1d82571278a4a54b870ba293ad'
$UploadCert = '79d9cb0099991ac7d67aaccfdbbd5ba96270fba3817dd6967cd31048d93e2083'

# One value of a Java properties file, or nothing.
function Get-Property([string]$File, [string]$Name) {
    if (-not (Test-Path $File)) { throw "There is no $File." }
    foreach ($line in Get-Content $File -Encoding UTF8) {
        if ($line -match ('^\s*' + [regex]::Escape($Name) + '\s*[=:]\s*(.*)$')) { return $Matches[1] -replace '\\(.)', '$1' }
    }
}

# Whether the password opens the key itself (not only the file), and the key's certificate is the expected one.
function Test-SigningKey([string]$Keytool, [string]$Store, [string]$Alias, [string]$Password, [string]$Cert) {
    $ErrorActionPreference = 'Continue'
    $env:POCKETXR_CHECK = $Password
    $der = [IO.Path]::GetTempFileName()
    try {
        Remove-Item $der
        & $Keytool -certreq -keystore $Store -alias $Alias -storepass:env POCKETXR_CHECK -keypass:env POCKETXR_CHECK 2>&1 | Out-Null
        if ($LASTEXITCODE -ne 0) { return 'password' }
        & $Keytool -exportcert -keystore $Store -alias $Alias -storepass:env POCKETXR_CHECK -file $der 2>&1 | Out-Null
        if ($LASTEXITCODE -ne 0) { return 'password' }
        if ((Get-FileHash $der -Algorithm SHA256).Hash -ne $Cert) { return 'certificate' }
        return 'ok'
    } finally {
        Remove-Item Env:POCKETXR_CHECK
        Remove-Item $der -ErrorAction SilentlyContinue
    }
}

function Invoke-Gh([string[]]$Arguments, [string]$Text) {
    # Without these, Windows PowerShell can put a hidden mark in front of what it sends to gh, and turns anything but
    # plain ASCII into question marks.
    $utf8 = New-Object System.Text.UTF8Encoding $false
    $global:OutputEncoding = $utf8
    [Console]::InputEncoding = $utf8
    if ($Text) { $out = $Text | gh @Arguments } else { $out = gh @Arguments }
    if ($LASTEXITCODE -ne 0) { throw "GitHub refused: gh $($Arguments[0..1] -join ' ')" }
    $out
}

function Set-Secret([string]$Repo, [string]$Name, [string]$Value) {
    Invoke-Gh @('secret', 'set', $Name, '--env', 'release', '--repo', $Repo) $Value | Out-Null
}

if ($MyInvocation.InvocationName -eq '.') { return }

$store = Get-Property $GradleProperties 'pocketxr.storeFile'
$alias = Get-Property $GradleProperties 'pocketxr.keyAlias'
if (-not $alias) { $alias = 'pocketxr' }
if (-not $store -or -not (Test-Path $store)) { throw "The release key named in $GradleProperties was not found." }

$upStore = Get-Property $UploadProperties 'storeFile'
$upAlias = Get-Property $UploadProperties 'keyAlias'
$upPassword = Get-Property $UploadProperties 'storePassword'
if (-not $upStore -or -not (Test-Path $upStore)) { throw "The upload key named in $UploadProperties was not found." }
if ((Test-SigningKey $Keytool $upStore $upAlias $upPassword $UploadCert) -ne 'ok') { throw 'The Google Play upload key could not be opened, or is not the expected one.' }

do {
    $password = [Net.NetworkCredential]::new('', (Read-Host 'Release key password' -AsSecureString)).Password
    $result = if ($password) { Test-SigningKey $Keytool $store $alias $password $ReleaseCert } else { 'password' }
    if ($result -eq 'certificate') { throw 'That key is not the one Pocket XR releases are signed with.' }
    if ($result -ne 'ok') { Write-Host 'That password does not open the key. Try again, or press Ctrl+C to stop.' }
} until ($result -eq 'ok')
Write-Host 'The password is right. Setting up GitHub.'

# The release environment: its secrets reach only a run from main that you have approved on GitHub.
$me = Invoke-Gh @('api', 'user', '--jq', '.id')
$rules = '{"reviewers":[{"type":"User","id":' + $me + '}],"deployment_branch_policy":{"protected_branches":false,"custom_branch_policies":true}}'
Invoke-Gh @('api', '-X', 'PUT', "repos/$Repo/environments/release", '--input', '-') $rules | Out-Null
$branches = @(Invoke-Gh @('api', "repos/$Repo/environments/release/deployment-branch-policies", '--jq', '.branch_policies[].name'))
if ($branches -notcontains 'main') {
    Invoke-Gh @('api', '-X', 'POST', "repos/$Repo/environments/release/deployment-branch-policies", '-f', 'name=main') | Out-Null
    $branches = @(Invoke-Gh @('api', "repos/$Repo/environments/release/deployment-branch-policies", '--jq', '.branch_policies[].name'))
}
$reviewer = Invoke-Gh @('api', "repos/$Repo/environments/release", '--jq', '[.protection_rules[]|select(.type==\"required_reviewers\")|.reviewers[].reviewer.id]|join(\",\")')
if ("$reviewer" -ne "$me" -or ($branches -join ',') -ne 'main') { throw 'GitHub did not keep the rules for the release environment, so no key was sent.' }

Set-Secret $Repo 'RELEASE_KEY_BASE64' ([Convert]::ToBase64String([IO.File]::ReadAllBytes($store)))
Set-Secret $Repo 'RELEASE_KEY_ALIAS' $alias
Set-Secret $Repo 'RELEASE_KEY_PASSWORD' $password
Set-Secret $Repo 'UPLOAD_KEY_BASE64' ([Convert]::ToBase64String([IO.File]::ReadAllBytes($upStore)))
Set-Secret $Repo 'UPLOAD_KEY_ALIAS' $upAlias
Set-Secret $Repo 'UPLOAD_KEY_PASSWORD' $upPassword

Write-Host ''
Write-Host 'Done. You never need to type this password for a release again: approve the run on GitHub instead.' -ForegroundColor Green
Write-Host 'Keep your own copy of the key and its password. GitHub cannot give them back.'
