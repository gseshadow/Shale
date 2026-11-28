param([Parameter(Mandatory)][string]$OutputDirectory)
$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'ProductionExistingCredentials.ps1')
$expected=@([pscustomobject]@{User='offline_case';Role='AiCaseDataRuntime'},[pscustomobject]@{User='offline_catalog';Role='AiCaseDataCatalogVerifier'},[pscustomobject]@{User='offline_bootstrap';Role='AiIntegrationBootstrap'})
$records=@();for($i=0;$i -lt 3;$i++){$records+=[pscustomobject]@{User=$expected[$i].User;Role=$expected[$i].Role;Secret=('OFFLINE_SENTINEL_'+$i+'!')}}
$path=Join-Path $OutputDirectory 'offline-originals.encrypted.json';$binding='OFFLINE_TEST_ONLY'
$r=Save-OriginalCredentialStore $path $binding $expected $records
if(-not $r.RoundtripVerified){throw 'ROUNDTRIP_FAILED'}
$text=[IO.File]::ReadAllText($path);foreach($s in $records){if($text.Contains($s.Secret)){throw 'PLAINTEXT_ON_DISK'}}
$ok=$false;try{Save-OriginalCredentialStore $path $binding $expected $records|Out-Null}catch{if($_.Exception.Message -cne 'ORIGINAL_STORE_EXISTS_NO_OVERWRITE'){throw};$ok=$true};if(-not $ok){throw 'OVERWRITE_ALLOWED'}
$ok=$false;try{Read-OriginalCredentialStore $path 'WRONG_CONTEXT' $expected|Out-Null}catch{if($_.Exception.Message -cne 'ORIGINAL_STORE_BINDING_REFUSED'){throw};$ok=$true};if(-not $ok){throw 'WRONG_BINDING_ACCEPTED'}
$bad=@($records|Select-Object User,Role,Secret);$bad[0].Role='AiExternalCaseRuntimeV2'
$ok=$false;try{Assert-OriginalCredentialShape $expected $bad}catch{$ok=$true};if(-not $ok){throw 'NEW_CAPABILITY_ADOPTED'}
$bad=@($records|Select-Object User,Role,Secret);$bad[0].Secret=$bad[1].Secret
$ok=$false;try{Assert-OriginalCredentialShape $expected $bad}catch{if($_.Exception.Message -cne 'ORIGINAL_PASSWORDS_NOT_INDEPENDENT'){throw};$ok=$true};if(-not $ok){throw 'DUPLICATE_PASSWORD_ACCEPTED'}
$bad=@($records|Select-Object User,Role,Secret);$bad[0].User='database_owner'
$ok=$false;try{Assert-OriginalCredentialShape $expected $bad}catch{$ok=$true};if(-not $ok){throw 'OWNER_SUBSTITUTION_ACCEPTED'}
$records=$null;$bad=$null;$s=$null
[pscustomobject]@{Status='PASS';Checks=@('Encrypted roundtrip','No plaintext on disk','No overwrite','Wrong binding refused','Other capability refused','Duplicate passwords refused','Owner substitution refused');SqlConnections=0}|ConvertTo-Json
