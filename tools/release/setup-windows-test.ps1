# Tries setup-windows.ps1's parts with a stand-in key and a stand-in gh. Run by the release workflow on pull requests.
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'setup-windows.ps1')
function Assert($Ok, [string]$What) { if (-not $Ok) { throw "FAILED: $What" }; Write-Host "ok   $What" }

$dir = Join-Path $env:RUNNER_TEMP 'setup test'
New-Item -ItemType Directory -Force $dir | Out-Null
$Keytool = Join-Path $env:JAVA_HOME 'bin\keytool.exe'
$store = Join-Path $dir 'stand-in.jks'
$password = 'st4nd in $1 & ok'
$env:STAND_IN = $password
$ErrorActionPreference = 'Continue'
& $Keytool -genkeypair -keystore $store -storetype PKCS12 -alias pocketxr -storepass:env STAND_IN -keypass:env STAND_IN -keyalg RSA -keysize 2048 -validity 2 -dname 'CN=Stand-in' 2>&1 | Out-Null
$der = Join-Path $dir 'cert.der'
& $Keytool -exportcert -keystore $store -alias pocketxr -storepass:env STAND_IN -file $der 2>&1 | Out-Null
$ErrorActionPreference = 'Stop'
$cert = (Get-FileHash $der -Algorithm SHA256).Hash.ToLower()

$properties = Join-Path $dir 'gradle.properties'
@('# comment', "pocketxr.storeFile=$($store -replace '\\', '\\' -replace ':', '\:')", 'pocketxr.keyAlias = pocketxr') | Set-Content $properties -Encoding ASCII
Assert ((Get-Property $properties 'pocketxr.storeFile') -eq $store) 'reads an escaped path'
Assert ((Get-Property $properties 'pocketxr.keyAlias') -eq 'pocketxr') 'reads the alias'
Assert (-not (Get-Property $properties 'missing')) 'a missing property is nothing'

Assert ((Test-SigningKey $Keytool $store 'pocketxr' $password $cert) -eq 'ok') 'takes the right password'
Assert ((Test-SigningKey $Keytool $store 'pocketxr' 'wrong password' $cert) -eq 'password') 'refuses a wrong password'
Assert ((Test-SigningKey $Keytool $store 'pocketxr' $password $ReleaseCert) -eq 'certificate') 'refuses another key'
Assert (-not $env:POCKETXR_CHECK) 'clears the password'

# What reaches a program through the pipe, as gh would get it.
$bin = Join-Path $dir 'bin'
New-Item -ItemType Directory -Force $bin | Out-Null
'import sys; print(sys.stdin.buffer.read().rstrip(b"\r\n").hex())' | Set-Content (Join-Path $bin 'gh.py') -Encoding ASCII
'@python "%~dp0gh.py"' | Set-Content (Join-Path $bin 'gh.cmd') -Encoding ASCII
$env:PATH = "$bin;$env:PATH"
$tricky = "p$([char]0xE4)ss `$1 ""quoted"""
$want = -join ([Text.Encoding]::UTF8.GetBytes($tricky) | ForEach-Object { $_.ToString('x2') })
$got = Invoke-Gh @('secret', 'set') $tricky
Write-Host "sent $want, arrived $got"
Assert ($got -eq $want) 'a secret arrives unchanged'
Write-Host 'setup-windows-test: OK'
exit 0
