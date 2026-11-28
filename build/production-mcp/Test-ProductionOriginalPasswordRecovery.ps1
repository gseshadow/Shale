param([Parameter(Mandatory)][string]$OutputDirectory)
$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'ProductionSchema.ps1')
. (Join-Path $PSScriptRoot 'ProductionExistingCredentials.ps1')
. (Join-Path $PSScriptRoot 'ProductionOriginalPasswordRecovery.ps1')
Add-Type -Path (Join-Path $PSScriptRoot '../azure-mcp-acceptance/CleanSql.cs')
$plan=[pscustomobject]@{Session=[IO.File]::ReadAllText((Join-Path $PSScriptRoot '../../work/production-mcp-package-0aadf729f0724679833a2dbddb830a8f/sql/session.sql'))}
$phrase='ROTATE_SHALE_MCP_PRODUCTION_ORIGINAL_PASSWORDS_OFF'
function MustRefuse([scriptblock]$Action,[string]$Code){$refused=$false;try{& $Action | Out-Null}catch{if($_.Exception.Message -cne $Code){throw};$refused=$true};if(-not $refused){throw ('REFUSAL_MISSING_'+$Code)}}
MustRefuse {New-OriginalRecoverySecrets 'yes'} 'EXPLICIT_ORIGINAL_ROTATION_APPROVAL_REQUIRED'
$records=@(New-OriginalRecoverySecrets $phrase);$expected=Get-OriginalRecoveryIdentities
$cmd=ConvertTo-OriginalRecoveryCommand $plan $records $phrase
if($cmd.Parameters.Count -ne 3 -or [regex]::Matches($cmd.Body,'ALTER USER \[').Count -ne 3 -or $cmd.Body -match '(?i)CREATE USER|DROP USER|ALTER ROLE|ALTER LOGIN|UPDATE dbo|DELETE FROM'){throw 'ROTATION_SCOPE_WRONG'}
foreach($r in $records){if($cmd.Body.Contains($r.Secret)){throw 'PASSWORD_IN_SQL_TEXT'}}
if([regex]::Matches($cmd.Body,'BEGIN TRANSACTION;').Count -ne 1 -or $cmd.Body -notmatch 'IF XACT_STATE\(\)<>0 ROLLBACK TRANSACTION;' -or $cmd.Body.IndexOf('WITH(UPDLOCK,HOLDLOCK)') -gt $cmd.Body.IndexOf('ALTER USER [')){throw 'TRANSACTION_OR_CONTROL_LOCK_MISSING'}
$bad=@($records|Select-Object User,Role,Secret);$bad[0].User='brian'
MustRefuse {ConvertTo-OriginalRecoveryCommand $plan $bad $phrase} 'ORIGINAL_SECRET_SHAPE_REFUSED'
MustRefuse {ConvertTo-OriginalRecoveryCommand $plan $records 'yes'} 'EXPLICIT_ORIGINAL_ROTATION_APPROVAL_REQUIRED'
$script:called=0
MustRefuse {Invoke-OriginalRecoveryChange $plan $records $phrase {throw 'OFFLINE_STORAGE_FAILURE'} {$script:called++}} 'OFFLINE_STORAGE_FAILURE'
if($script:called -ne 0){throw 'EXECUTED_BEFORE_STORAGE'}
MustRefuse {Invoke-OriginalRecoveryChange $plan $records $phrase {@{RoundtripVerified=$false;Count=3}} {$script:called++}} 'PROTECTED_ORIGINAL_RECOVERY_COPY_REQUIRED'
if($script:called -ne 0){throw 'EXECUTED_WITH_UNVERIFIED_STORAGE'}
MustRefuse {Invoke-OriginalRecoveryChange $plan $records $phrase {@{RoundtripVerified=$true;Count=3}} {$script:called++;throw 'OFFLINE_EXECUTION_FAILURE'}} 'OFFLINE_EXECUTION_FAILURE'
if($script:called -ne 1){throw 'AUTOMATIC_RETRY_DETECTED'}
$path=Join-Path $OutputDirectory 'offline-recovery.encrypted.json'
$protected=Invoke-OriginalRecoveryChange $plan $records $phrase {Save-OriginalCredentialStore $path 'OFFLINE_RECOVERY' $expected $records} {$script:called++}
if($script:called -ne 2 -or -not $protected.RoundtripVerified){throw 'APPROVED_ORDER_FAILED'}
foreach($r in $records){if([IO.File]::ReadAllText($path).Contains($r.Secret)){throw 'PLAINTEXT_STORED'}}
$records=$null;$cmd=$null;$r=$null
@{Status='PASS';SqlConnections=0;Checks=@('Approval required before generation','Exactly three fixed ALTER USER targets','No owner or new-identity substitution','Secrets bound separately','Control locks and rollback transaction','Storage failure prevents SQL','Unverified storage prevents SQL','Execution failure is not retried','Encrypted recovery roundtrip before execution')}|ConvertTo-Json
