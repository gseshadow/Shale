# Definitions only. No credentials, network, changes or client setup on import.
Set-StrictMode -Version Latest
function Assert-ProductionStandingApproval([string]$Phrase){if($Phrase -cne 'ACTIVATE_SHALE_MCP_STANDING_PRODUCTION'){throw 'EXACT_STANDING_ACTIVATION_APPROVAL_REQUIRED'}}
function Get-ProductionStandingFlags {
 return @('SHALE_AI_ENABLED','SHALE_AI_MCP_ENABLED','SHALE_AI_MCP_CASEDATACOMPOSITIONENABLED','SHALE_AI_MCP_SEARCHCASESENABLED','SHALE_AI_MCP_GETCASEOVERVIEWENABLED','SHALE_AI_OAUTH_COMPOSITIONENABLED','SHALE_AI_OAUTH_AUTHORIZATIONENABLED','SHALE_AI_OAUTH_EXCHANGEENABLED','SHALE_AI_CIMD_ENABLED','SHALE_AI_DCR_ENABLED','SHALE_AI_CIMD_METADATAADVERTISEMENTENABLED')
}
function New-ProductionStandingSettings($Baseline){
 if($Baseline['SPRING_PROFILES_ACTIVE'] -cne 'azure' -or $Baseline['SHALE_AI_DATA_DATABASE'] -cne 'Shale' -or $Baseline['SHALE_AI_OAUTH_IDENTITY'] -cne 'PRODUCTION' -or $Baseline['SHALE_AI_OAUTH_PUBLICORIGIN'] -cne 'https://api.myshale.com' -or $Baseline['SHALE_AI_OAUTH_BROWSERORIGIN'] -cne 'https://app.myshale.com' -or $Baseline['SHALE_AI_DATA_CONTRACTVERSION'] -cne 'V2' -or $Baseline['SHALE_AI_CIMD_CONTRACTVERSION'] -cne 'REMEMBERED_V1' -or $Baseline['SHALE_AI_ACCEPTANCE_SLOWVERIFICATION'] -cne 'false'){throw 'FIXED_REMEMBERED_STANDING_BASELINE_REQUIRED'}
 $wanted=@{};foreach($key in $Baseline.Keys){$wanted[$key]=$Baseline[$key]}
 if($wanted.Count -ne $Baseline.Count){throw 'ORDINARY_SETTING_KEY_COLLISION'}
 foreach($key in (Get-ProductionStandingFlags)){if($Baseline[$key] -cne 'false'){throw 'BASELINE_SERVING_ALREADY_ENABLED'};$wanted[$key]='true'}
 return $wanted
}
function Get-ProductionStandingActor($Identity){
 if($Identity.authenticated -isnot [bool] -or $Identity.authenticated -ne $true -or $Identity.isAdmin -isnot [bool] -or $Identity.isAdmin -ne $true -or ($Identity.userId -isnot [int] -and $Identity.userId -isnot [long]) -or ($Identity.shaleClientId -isnot [int] -and $Identity.shaleClientId -isnot [long]) -or $Identity.userId -gt [int]::MaxValue -or $Identity.shaleClientId -gt [int]::MaxValue -or $Identity.userId -le 0 -or $Identity.shaleClientId -le 0){throw 'AUTHENTICATED_TENANT_ADMIN_REQUIRED'}
 return @{User=$Identity.userId;Tenant=$Identity.shaleClientId}
}

function Invoke-ProductionStandingFlow([string]$Approval,[scriptblock]$Preflight,[scriptblock]$EnableTenants,[scriptblock]$EnableSql,[scriptblock]$EnableApp,[scriptblock]$Verify,[scriptblock]$Commit,[scriptblock]$SqlOff,[scriptblock]$TenantsOff,[scriptblock]$AppOff,[scriptblock]$OffVerify,[scriptblock]$Event){
 Assert-ProductionStandingApproval $Approval
 $mutations=$false;$success=$false;$failure=$null;$status='NOT_ACTIVATED';$cleanup=@{SqlOff=$null;TenantsOff=$null;AppOff=$null;OffVerified=$null}
 try{
  & $Preflight
  $mutations=$true
  & $Event 'TENANT_OPT_IN_ATTEMPTING';& $EnableTenants
  & $Event 'SQL_CONTROLS_ENABLE_ATTEMPTING';& $EnableSql
  & $Event 'APPLICATION_CONTROLS_ENABLE_ATTEMPTING';& $EnableApp
  & $Event 'RESIDENT_READINESS_VERIFYING';& $Verify
  & $Event 'STANDING_COMPLETION_RECORD_ATTEMPTING';& $Commit
  $success=$true;$status='STANDING_ACTIVE'
 }catch{$failure=if($_.Exception.Message -cmatch '^[A-Z][A-Z0-9_]{5,100}$'){$_.Exception.Message}else{'STANDING_ACTIVATION_FAILED'}}
 finally{
  if($mutations -and -not $success){
   foreach($item in @(@('SqlOff',$SqlOff),@('AppOff',$AppOff),@('TenantsOff',$TenantsOff),@('OffVerified',$OffVerify))){try{& $item[1];$cleanup[$item[0]]=$true}catch{$cleanup[$item[0]]=$false}}
   $status=if(@($cleanup.Values|Where-Object {$_ -ne $true}).Count -gt 0){'CLEANUP_NOT_CONFIRMED'}else{'FAILED_CONTAINED_OFF'}
  }
 }
 return @{Status=$status;FailureCode=$failure;MutationAttempted=$mutations;SuccessKeepsServing=$success;Cleanup=$cleanup}
}
function Test-StandingCompletion($Plan,$Receipt,$Report){
 if($null -eq $Receipt -or $null -eq $Report){return $false}
 try{
  return $Receipt.Status -ceq 'STANDING_ACTIVE' -and $Report.Status -ceq 'STANDING_ACTIVE' -and $Report.SuccessKeepsServing -eq $true -and $Report.ResidentReadinessVerified -eq $true -and $Report.ParticipatingTenantCount -ge 1 -and $Report.Target -ceq $Plan.AppId -and $Receipt.Target -ceq $Plan.AppId -and $Receipt.EnabledFingerprint -ceq $Plan.EnabledFingerprint -and $Receipt.BaselineFingerprint -ceq $Plan.BaselineFingerprint -and $Receipt.StartupFingerprint -ceq $Plan.StartupFingerprint -and $Receipt.ServerSHA256 -ceq $Plan.ServerSHA256 -and $Report.ServerSHA256 -ceq $Plan.ServerSHA256 -and $Receipt.PhaseId -ceq $Plan.PhaseId -and $Report.PhaseId -ceq $Plan.PhaseId
 }catch{return $false}
}

function Protect-ProductionStandingDirectory([string]$SettingsDirectory, [switch]$DisconnectRelease, [switch]$QuotaRelease) {
 $full=[IO.Path]::GetFullPath($PSScriptRoot)
 if($SettingsDirectory){
  $full=[IO.Path]::GetFullPath($SettingsDirectory)
  $work=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../work'))
  $pattern='^mcp-settings-[a-f0-9]{32}$'
  if($DisconnectRelease -or $QuotaRelease){
   $work='C:\ShalePrivateEvidence\PR2023-production-20261215-094315'
   $pattern=if($QuotaRelease){'^pr2028-[a-f0-9]{32}$'}else{'^pr2025-[a-f0-9]{32}$'}
   foreach($parent in @('C:\ShalePrivateEvidence',$work)){
    if((Get-Item -LiteralPath $parent).Attributes -band [IO.FileAttributes]::ReparsePoint){throw 'PRIVATE_DIRECTORY_SCOPE_REQUIRED'}
   }
  }
  if((Split-Path $full -Parent) -ine $work -or (Split-Path $full -Leaf) -cnotmatch $pattern -or
     ((Get-Item -LiteralPath $full).Attributes -band [IO.FileAttributes]::ReparsePoint)){throw 'PRIVATE_DIRECTORY_SCOPE_REQUIRED'}
 }elseif(-not $full.StartsWith('C:\Eclipse\Workspace\shale-parent\work\production-mcp-remembered-connection\rollout-standing-',[StringComparison]::OrdinalIgnoreCase)){throw 'PRIVATE_DIRECTORY_SCOPE_REQUIRED'}
 if(-not $IsWindows){throw 'PRIVATE_DIRECTORY_SCOPE_REQUIRED'}
 $sid=[Security.Principal.WindowsIdentity]::GetCurrent().User;$system=[Security.Principal.SecurityIdentifier]::new('S-1-5-18')
 $directory=[IO.DirectoryInfo]::new($full);$acl=[IO.FileSystemAclExtensions]::GetAccessControl($directory,[Security.AccessControl.AccessControlSections]::Access);$acl.SetAccessRuleProtection($true,$false);foreach($rule in @($acl.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier]))){$null=$acl.RemoveAccessRuleSpecific($rule)}
 $inherit=[Security.AccessControl.InheritanceFlags]::ContainerInherit -bor [Security.AccessControl.InheritanceFlags]::ObjectInherit
 foreach($identity in @($sid,$system)){$acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new($identity,[Security.AccessControl.FileSystemRights]::FullControl,$inherit,[Security.AccessControl.PropagationFlags]::None,[Security.AccessControl.AccessControlType]::Allow))}
 [IO.FileSystemAclExtensions]::SetAccessControl($directory,$acl)
 if(-not (Get-Acl -LiteralPath $full).AreAccessRulesProtected){throw 'PRIVATE_DIRECTORY_ACL_NOT_CONFIRMED'}
}
