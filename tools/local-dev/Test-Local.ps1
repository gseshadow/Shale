#Requires -Version 7.2
# Run after Init. The default mode never resets data, signs in, or stops services.
param([string]$Source=(Resolve-Path "$PSScriptRoot\..\..").Path,[switch]$Integration)
$ErrorActionPreference='Stop'
. "$PSScriptRoot\Common.ps1"
. "$PSScriptRoot\Checks.ps1"
function Require-Check($value,$reason){if(!$value){throw $reason}}
foreach($file in Get-ChildItem $PSScriptRoot -Filter '*.ps1'){
    $errors=$null
    $null=[Management.Automation.Language.Parser]::ParseFile($file.FullName,[ref]$null,[ref]$errors)
    Require-Check (!$errors.Count) "PowerShell syntax error in $($file.Name)"
}
$launcher=Get-Content "$PSScriptRoot\Launch.ps1" -Raw
Require-Check ($launcher -notmatch 'SessionManagementService\.java|OUTPUT\s+INSERTED') 'The local launcher must not rewrite session SQL'
Require-Check ($launcher.Contains('LocalInvalidations.java')) 'Missing development notification transport'
foreach($name in 'Permissions','Seed','Reset'){
    $sql=Get-Content "$PSScriptRoot\$name.sql" -Raw
    Require-Check ($sql.Contains("DB_NAME()<>N'ShaleDev'") -and $sql.Contains('Shared memory') -and $sql.Contains('SQLEXPRESS')) 'Missing local SQL guard'
    Require-Check ($sql -notmatch '(?i)DROP DATABASE|DISABLE TRIGGER|NOCHECK|STATE\s*=\s*OFF|ALTER SERVER ROLE') 'Unexpected destructive SQL'
}
$reset=Get-Content "$PSScriptRoot\Reset.sql" -Raw
Require-Check ($reset.Contains('RESET-SHALEDEV-SAMPLE-FIELDS') -and $reset -notmatch '(?i)DELETE FROM|TRUNCATE') 'Unsafe reset'
$failed=$false
try{& "$PSScriptRoot\Dev.ps1" Reset -ConfirmReset 'incorrect'}catch{$failed=$_.Exception.Message -like '*reset phrase*'}
Require-Check $failed 'A reset without confirmation was not rejected'
Assert-Local
$count=Get-LocalValue "SELECT COUNT(*) FROM dbo.ShaleDevFixtures f JOIN dbo.ShaleClients t ON t.Id=f.TenantId JOIN dbo.Cases c ON c.Id=f.CaseId AND c.ShaleClientId=f.TenantId JOIN dbo.Tasks k ON k.Id=f.TaskId AND k.CaseId=f.CaseId WHERE f.Code IN ('cedar','lumen')"
Require-Check ($count -eq 2) 'Incomplete fixtures'
Require-Check ((Get-LocalValue "SELECT COUNT(*) FROM dbo.Users WHERE email LIKE '%@cedar.example.test' OR email LIKE '%@lumen.example.test'") -eq 12) 'Synthetic account count mismatch'
Require-Check ((Get-LocalValue "SELECT COUNT(*) FROM sys.security_policies WHERE name LIKE 'ShaleDev[_]%' AND is_enabled=0") -eq 0) 'A supplemental policy is disabled'
& "$PSScriptRoot\Dev.ps1" Verify -Source $Source
if($Integration){& "$PSScriptRoot\Dev.ps1" Acceptance -Source $Source}
Write-Host 'Local guard, fixture and JDBC checks passed'
