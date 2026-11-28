param([Parameter(Mandatory)][string]$PacketDirectory,[Parameter(Mandatory)][string]$ManifestHash,[Parameter(Mandatory)][string]$OutputDirectory)
$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'UntilRevokedIdentities.ps1')
$plan=Get-UntilRevokedIdentityPlan $PacketDirectory $ManifestHash
$ok=$false;try{New-UntilRevokedIdentitySecrets $plan ''|Out-Null}catch{if($_.Exception.Message -cne 'EXPLICIT_IDENTITY_APPROVAL_REQUIRED'){throw};$ok=$true};if(-not $ok){throw 'GENERATION_BEFORE_APPROVAL'}
$approval='PROVISION_SHALE_MCP_UNTIL_REVOKED_IDENTITIES_OFF'
$secrets=@(New-UntilRevokedIdentitySecrets $plan $approval)
$cmd=ConvertTo-UntilRevokedIdentityCommand $plan $secrets $approval
if($cmd.Parameters.Count -ne 7 -or $cmd.Body -notmatch 'DECLARE @ProvisionApproved bit=1;'){throw 'PARAMETER_PLAN_FAILED'}
if($cmd.Body.IndexOf('sp_getapplock') -lt $cmd.Body.IndexOf('BEGIN TRANSACTION;') -or $cmd.Body.IndexOf('sp_getapplock') -gt $cmd.Body.IndexOf('CREATE USER ')){throw 'IDENTITY_LOCK_NOT_BEFORE_MUTATION'}
foreach($s in $secrets){if($cmd.Body.Contains($s.Secret)){throw 'PLAINTEXT_SECRET_IN_SQL'}}
if($plan.Source -notmatch 'DECLARE @ProvisionApproved bit=0;'){throw 'SEALED_SOURCE_MUTATED'}
$vault=Join-Path $OutputDirectory 'offline-only.encrypted.json'
$protected=Save-UntilRevokedIdentitySecrets $plan $secrets $vault $approval
$raw=[IO.File]::ReadAllText($vault)
foreach($s in $secrets){if($raw.Contains($s.Secret)){throw 'PLAINTEXT_SECRET_ON_DISK'}}
if(-not $protected.RoundtripVerified){throw 'ROUNDTRIP_NOT_VERIFIED'}
$ok=$false;try{Save-UntilRevokedIdentitySecrets $plan $secrets $vault $approval|Out-Null}catch{if($_.Exception.Message -cne 'SECRET_STORE_EXISTS_NO_OVERWRITE'){throw};$ok=$true};if(-not $ok){throw 'STORE_OVERWRITE_ALLOWED'}
$wrong=[pscustomobject]@{Binding='OTHER_DATABASE'};$ok=$false
try{Read-UntilRevokedIdentitySecrets $wrong $vault|Out-Null}catch{if($_.Exception.Message -cne 'SECRET_STORE_BINDING_REFUSED'){throw};$ok=$true};if(-not $ok){throw 'WRONG_STORE_BINDING_ACCEPTED'}
$bad=@($secrets|Select-Object User,Role,Secret);$bad[0].Secret=$bad[1].Secret;$ok=$false
try{ConvertTo-UntilRevokedIdentityCommand $plan $bad $approval|Out-Null}catch{if($_.Exception.Message -cne 'SECRET_SHAPE_REFUSED'){throw};$ok=$true};if(-not $ok){throw 'DUPLICATE_SECRETS_ACCEPTED'}
$secrets=$null;$bad=$null;$cmd=$null
[pscustomobject]@{Status='PASS';Checks=@('No generation before approval','Seven parameter-bound independent passwords','No plaintext in SQL','Schema lock before mutation','Sealed template unchanged','DPAPI roundtrip','No plaintext stored','No store overwrite','Wrong binding refused','Duplicate secret refused');SqlConnections=0}|ConvertTo-Json
