# Execute only the real operator's bounded public preflight and initial password-prompt block.
# HTTP and Read-Host are mocked. No production entry point, credential constructor or SQL is invoked.
param([string]$Operator=(Join-Path $PSScriptRoot 'Start-UntilRevokedIdentities.ps1'))
$ErrorActionPreference='Stop';Set-StrictMode -Version Latest
$source=[IO.File]::ReadAllText($Operator)
$begin=$source.IndexOf(' $health=Invoke-WebRequest ')
$end=$source.IndexOf(' $ownerCredential=New-RememberedOwnerCredential ',$begin)
if($begin -lt 0 -or $end -le $begin){throw 'REAL_OPERATOR_PREFLIGHT_BLOCK_REQUIRED'}
$block=$source.Substring($begin,$end-$begin)
$tokens=$null;$errors=$null;$ast=[Management.Automation.Language.Parser]::ParseInput($block,[ref]$tokens,[ref]$errors)
if($errors.Count){throw 'PREFLIGHT_BLOCK_PARSE_FAILED'}
foreach($command in $ast.FindAll({param($node)$node -is [Management.Automation.Language.CommandAst]},$true)){
 if($command.GetCommandName() -cnotin @('Invoke-WebRequest','Read-Host')){throw 'PREFLIGHT_TEST_COMMAND_SCOPE_REQUIRED'}
}
$run=[scriptblock]::Create($block)
$global:UntilRevokedPreflightProbe=$null
function Invoke-WebRequest {
 param([string]$Uri,[switch]$SkipHttpErrorCheck,[int]$TimeoutSec)
 if(-not $SkipHttpErrorCheck -or $TimeoutSec -ne 30){throw 'PUBLIC_PROBE_CONTRACT_CHANGED'}
 $global:UntilRevokedPreflightProbe.Calls++
 if($Uri -ceq 'https://api.myshale.com/api/health'){return [pscustomobject]@{StatusCode=$global:UntilRevokedPreflightProbe.Health}}
 if($Uri -ceq 'https://api.myshale.com/mcp'){return [pscustomobject]@{StatusCode=$global:UntilRevokedPreflightProbe.Mcp}}
 throw 'UNEXPECTED_HTTP_TARGET_IN_TEST'
}
function Read-Host {
 param([string]$Prompt,[switch]$AsSecureString)
 if(-not $AsSecureString -or -not $Prompt.Contains('schema') -and -not $Prompt.Contains('service identities')){throw 'PRIVATE_OWNER_PROMPT_REQUIRED'}
 $global:UntilRevokedPreflightProbe.Prompts++
 throw 'SYNTHETIC_STOP_BEFORE_PASSWORD_INPUT'
}
$checks=[Collections.Generic.List[object]]::new()
try {
 foreach($case in @(@(200,404,$true),@(503,404,$false),@(302,404,$false),@(200,401,$false),@(200,200,$false),@(200,503,$false),@(200,302,$false),@(200,704,$false))){
  $global:UntilRevokedPreflightProbe=@{Health=$case[0];Mcp=$case[1];Calls=0;Prompts=0}
  $publicPreflight=@{HealthStatus=$null;McpStatus=$null}
  $caught=$null;try{& $run}catch{$caught=$_.Exception.Message}
  $expected=if($case[2]){'SYNTHETIC_STOP_BEFORE_PASSWORD_INPUT'}else{'PUBLIC_HEALTH_AND_MCP_OFF_REQUIRED'}
  if($caught -cne $expected -or $global:UntilRevokedPreflightProbe.Prompts -ne [int]$case[2] -or $global:UntilRevokedPreflightProbe.Calls -ne 2){throw "OPERATOR_PREFLIGHT_REGRESSION_HEALTH_$($case[0])_MCP_$($case[1])"}
  if($source.Contains('PublicPreflight=$publicPreflight') -and ($publicPreflight.HealthStatus -ne $case[0] -or $publicPreflight.McpStatus -ne $case[1])){throw 'CLOSED_PUBLIC_STATUS_OBSERVATIONS_REQUIRED'}
  $checks.Add(@{Health=$case[0];Mcp=$case[1];ReachedPasswordPrompt=[bool]$case[2];Status='PASS'})
 }
 @{Status='PASS';Checks=$checks.ToArray();RealPasswordInputs=0;SqlConnections=0;NetworkRequests=0;OperatorEntryPointInvoked=$false}|ConvertTo-Json -Depth 5
}finally{Remove-Variable -Name UntilRevokedPreflightProbe -Scope Global -ErrorAction SilentlyContinue}
