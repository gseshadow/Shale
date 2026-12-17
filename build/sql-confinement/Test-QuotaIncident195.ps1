#Requires -Version 7.4
param([Parameter(Mandatory)][ValidatePattern('^shale-quota-remediation-[a-f0-9]{10}$')][string] $Container)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
$repo = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$db = 'QuotaIncidentQual'
$folder = '/tmp/quota-install'

function Invoke-NativeSql($Container,$Database,$Login,$Sql) {
    $command = 'case "$1" in sa) export SQLCMDPASSWORD="$MSSQL_SA_PASSWORD";; fixtureOp) export SQLCMDPASSWORD="Fixture-Operator-Q71!";; fixtureWrong) export SQLCMDPASSWORD="Fixture-Wrong-Q71!";; fixtureApprover) export SQLCMDPASSWORD="Fixture-Approver-Q71!";; *) exit 99;; esac; exec /opt/mssql-tools18/bin/sqlcmd -S tcp:127.0.0.1,1433 -l 5 -C -b -W -s "|" -U "$1" -d "$2"'
    $lines = @($Sql | docker exec -i $Container /bin/sh -c $command sh $Login $Database 2>&1)
    [pscustomobject]@{ Exit = $LASTEXITCODE; Text = $lines -join [char]10 }
}

function Assert-Check([bool] $Condition, [string] $Name) {
    if (!$Condition) { throw "FAILED: $Name" }
    Write-Host "PASS $Name"
}

function Invoke-Owner([string] $Sql) {
    $result = Invoke-NativeSql $Container $db sa $Sql
    if ($result.Exit -ne 0) { throw $result.Text }
    $result.Text
}

function Invoke-Packet($Script,$Mode,$Server,$Database,$Engine) {
    $command = 'export SQLCMDPASSWORD="$MSSQL_SA_PASSWORD"; exec /opt/mssql-tools18/bin/sqlcmd -S tcp:127.0.0.1,1433 -l 5 -C -b -W -U sa -d "$1" -i "$2" -v "QuotaDeploymentMode=$3" "QuotaExpectedServer=$4" "QuotaExpectedDatabase=$5" "QuotaExpectedEngineEdition=$6" SyntheticTenantId=71 SyntheticUserId=72 OperatorDatabaseUser=fixtureOp OperatorOriginalLogin=fixtureOp "ReviewedRlsSha256=$7"'
    $lines = @(docker exec --workdir $folder $Container /bin/sh -c $command sh $db "docs/sql/$Script" $Mode $Server $Database $Engine $rlsHash 2>&1)
    [pscustomobject]@{ Exit = $LASTEXITCODE; Text = $lines -join [char]10 }
}

function New-ApprovalSql {
    param([int] $Tenant=71, [int] $User=72, [int] $Seconds=900, [int] $CallerRows=0,
          [string] $Purpose='SYNTHETIC_QUOTA_INCIDENT_195', [string] $Start='2026-12-16T19:02:36.1833530',
          [guid] $Reference=[guid]::NewGuid())
    @"
SET NOCOUNT ON;
SET ROWCOUNT $CallerRows;
DECLARE @id uniqueidentifier,@expiry datetime2(7)=DATEADD(second,$Seconds,SYSUTCDATETIME());
EXEC quota_observer.IssueIncident195Approval $Tenant,$User,'$Start','2026-12-17T19:02:36.1833530',
     '$Purpose',@expiry,'$Reference',@id OUTPUT;
SELECT @id AS AuthorizationId;
"@
}

function New-Approval([int] $Seconds=900, [int] $CallerRows=0) {
    $result = Invoke-NativeSql $Container $db fixtureApprover (New-ApprovalSql -Seconds $Seconds -CallerRows $CallerRows)
    $id = [regex]::Match($result.Text, '(?im)^[0-9a-f-]{36}$')
    if ($result.Exit -ne 0 -or !$id.Success) { throw $result.Text }
    $id.Value
}

function Invoke-Diagnostic([string] $Id,[string] $Login='fixtureOp',[int] $CallerRows=0) {
    Invoke-NativeSql $Container $db $Login "SET ROWCOUNT $CallerRows; EXEC quota_observer.RunIncident195 '$Id';"
}

function Test-Refused($Result) {
    $Result.Exit -ne 0 -and $Result.Text -match 'QUOTA_DIAGNOSTIC_REFUSED' -and
        $Result.Text -notmatch 'Summary[|]Operation|ExclusiveWindowStartUtc'
}

function Get-ClaimState([string] $Id) {
    Invoke-Owner "SET NOCOUNT ON; SELECT CONVERT(int,CASE WHEN ConsumedAtUtc IS NULL THEN 0 ELSE 1 END) AS Used,(SELECT COUNT(*) FROM quota_observer.DiagnosticAudit WHERE AuthorizationId=a.AuthorizationId) AS Audits FROM quota_observer.Approval a WHERE AuthorizationId='$Id';"
}

function Assert-Complete($Result,[string] $Id,[string] $Name) {
    Assert-Check ($Result.Exit -eq 0 -and $Result.Text -match '(?m)^TOTAL[|](NULL[|]){6}26[|]195[|]2[|]1[|]1[|]1[|]0$' -and
         $Result.Text -match '(?m)19:02:36[.]1833530[|]195[|]1[|]1[|]1$') "$Name total and boundary"
    foreach ($group in 'UTC_HOUR','ATTRIBUTION') {
        $units = 0
        $reservations = 0
        foreach ($row in (($Result.Text -split '\r?\n') | Where-Object { $_.StartsWith("$group|") })) {
            $columns = $row.Split('|')
            $reservations += [int]$columns[7]
            $units += [int]$columns[8]
        }
        Assert-Check ($units -eq 195 -and $reservations -eq 26) "$Name complete $group"
    }
    foreach ($route in 'REMEMBERED','PREDECESSOR','EXTERNAL','UNMATCHED_INVOCATION') {
        Assert-Check ($Result.Text.Contains("|$route|")) "$Name route $route"
    }
    $audit = Invoke-Owner "SET NOCOUNT ON; SELECT Reservations,ChargedUnits,ZeroCostBoundarySearches FROM quota_observer.DiagnosticAudit WHERE AuthorizationId='$Id';"
    Assert-Check ($audit -match '(?m)^26[|]195[|]1$' -and (Get-ClaimState $Id) -match '(?m)^1[|]1$') "$Name committed audit reconciles"
}

function Start-SqlJob($Login,$Sql) {
    Start-Job -ArgumentList (Get-Command Invoke-NativeSql).Definition,$Container,$db,$Login,$Sql -ScriptBlock {
        param($Body,$Container,$Database,$Login,$Sql)
        Set-Item Function:Invoke-NativeSql ([scriptblock]::Create($Body))
        Invoke-NativeSql $Container $Database $Login $Sql
    }
}

function Receive-SqlJob($Job) {
    try {
        if (!(Wait-Job $Job -Timeout 35)) { throw 'Native SQL concurrency job timed out.' }
        Receive-Job $Job
    } finally {
        Remove-Job $Job -Force
    }
}

function Wait-ForFixtureSignal($Resource) {
    $deadline = (Get-Date).AddSeconds(15)
    do {
        $state = Invoke-Owner "SET NOCOUNT ON; SELECT APPLOCK_TEST('public','$Resource','Exclusive','Session') AS IsFree;"
        if ($state -match '(?m)^0$') { return }
        Start-Sleep -Milliseconds 150
    } while ((Get-Date) -lt $deadline)
    throw 'Native SQL fixture did not reach its concurrency barrier.'
}

$metadata = docker inspect --type container --format '{{.HostConfig.NetworkMode}}|{{index .Config.Labels "shale.task"}}' $Container
Assert-Check ($LASTEXITCODE -eq 0 -and $metadata -ceq 'none|quota-remediation-local') 'network-isolated task-owned container'
$setup = Get-Content -Raw (Join-Path $PSScriptRoot 'QuotaIncident195Fixture.sql')
$prepared = Invoke-NativeSql $Container master sa $setup
if ($prepared.Exit -ne 0) { throw $prepared.Text }
Write-Host 'PASS native fixture'
$server = ((Invoke-Owner "SET NOCOUNT ON; SELECT CONVERT(sysname,SERVERPROPERTY('ServerName'));") -split '\r?\n') |
    Where-Object { $_ -match '^[a-zA-Z0-9][a-zA-Z0-9_.-]*$' } | Select-Object -Last 1
$rlsHash = ((Invoke-Owner "SET NOCOUNT ON; SELECT CONVERT(varchar(66),HASHBYTES('SHA2_256',OBJECT_DEFINITION(OBJECT_ID('sec.fn_FilterByTenant'))),1);") -split '\r?\n') |
    Where-Object { $_ -match '^0x[0-9a-fA-F]{64}$' } | Select-Object -Last 1
Assert-Check (![string]::IsNullOrEmpty($server)) 'fixture logical server pin'
Assert-Check ($rlsHash -match '^0x[0-9a-fA-F]{64}$') 'fixture RLS pin'
docker exec $Container mkdir -p "$folder/docs/sql"
if ($LASTEXITCODE -ne 0) { throw 'Could not prepare fixture packet directory.' }
foreach ($file in 'quota-operator-install.sql','quota-operator-procedures.sql','quota-operator-target.sql','quota-operator-rollback.sql') {
    docker cp (Join-Path $repo "docs/sql/$file") ('{0}:{1}/docs/sql/{2}' -f $Container,$folder,$file)
    if ($LASTEXITCODE -ne 0) { throw "Could not copy $file to the local SQL fixture." }
}

$install = 'quota-operator-install.sql'
$rollback = 'quota-operator-rollback.sql'
$wrongTargets = @(
    @{ Mode='NONPRODUCTION'; Server='different-server'; Database=$db; Engine=3 },
    @{ Mode='NONPRODUCTION'; Server=$server; Database='different-database'; Engine=3 },
    @{ Mode='NONPRODUCTION'; Server=$server; Database=$db; Engine=5 },
    @{ Mode='PRODUCTION'; Server=$server; Database=$db; Engine=3 },
    @{ Mode='UNKNOWN'; Server=$server; Database=$db; Engine=3 }
)
foreach ($wrong in $wrongTargets) {
    $result = Invoke-Packet $install @wrong
    Assert-Check ($result.Exit -ne 0 -and $result.Text -match 'DEPLOYMENT_TARGET_REFUSED') "incorrect install target $($wrong.Mode)/$($wrong.Server)/$($wrong.Database)/$($wrong.Engine)"
}
Assert-Check ((Invoke-Owner "SELECT SCHEMA_ID(N'quota_observer') AS DiagnosticSchema;") -match '(?m)^NULL$') 'invalid installation targets left no schema'
$result = Invoke-Packet $install NONPRODUCTION $server $db 3
Assert-Check ($result.Exit -eq 0) "signed SQLCMD install: $($result.Text)"
$null = Invoke-Owner @'
ALTER ROLE QuotaIncidentOperator ADD MEMBER fixtureOp;
ALTER ROLE QuotaIncidentOperator ADD MEMBER fixtureWrong;
ALTER ROLE QuotaIncidentApprover ADD MEMBER fixtureApprover;
'@

$metadata = Invoke-Owner @'
SET NOCOUNT ON;
SELECT COUNT(*) AS SignaturesWithoutKeys FROM sys.crypt_properties p JOIN sys.certificates c ON c.thumbprint=p.thumbprint
WHERE c.name IN(N'QuotaIncident195Certificate',N'QuotaIncident195EntryCertificate')
  AND c.pvt_key_encryption_type_desc=N'NO_PRIVATE_KEY'
  AND OBJECT_SCHEMA_NAME(p.major_id)=N'quota_observer';
SELECT COUNT(*) AS NewEvidenceGrants FROM sys.database_permissions WHERE class=1
  AND grantee_principal_id IN(USER_ID(N'QuotaIncident195Signer'),USER_ID(N'QuotaIncident195EntrySigner'),
       DATABASE_PRINCIPAL_ID(N'QuotaIncidentOperator'),DATABASE_PRINCIPAL_ID(N'QuotaIncidentApprover'))
  AND major_id IN(SELECT ObjectId FROM quota_observer.IncidentEvidenceTarget);
'@
Assert-Check ($metadata -match '(?m)^3$' -and $metadata -match '(?m)^0$') 'three signatures without private keys and no grants on evidence tables'

$badApprovals = @(
    (New-ApprovalSql -Tenant 72), (New-ApprovalSql -User 73),
    (New-ApprovalSql -Start '2026-12-16T19:02:36.1833531'),
    (New-ApprovalSql -Purpose 'WRONG_PURPOSE'), (New-ApprovalSql -Seconds -1)
)
foreach ($bad in $badApprovals) {
    $result = Invoke-NativeSql $Container $db fixtureApprover $bad
    Assert-Check ($result.Exit -ne 0 -and $result.Text -match 'QUOTA_APPROVAL_REFUSED') 'incorrect scope, purpose, or expiry is not issued'
}
$result = Invoke-NativeSql $Container $db fixtureOp (New-ApprovalSql)
Assert-Check ($result.Exit -ne 0) 'operator cannot self-approve'

$id = New-Approval -CallerRows 1
Assert-Check ((Test-Refused (Invoke-Diagnostic $id fixtureWrong)) -and (Get-ClaimState $id) -match '(?m)^0[|]0$') 'wrong authenticated operator leaves approval unused'
Assert-Complete (Invoke-Diagnostic $id fixtureOp 1) $id 'nonzero caller ROWCOUNT'
Assert-Check (Test-Refused (Invoke-Diagnostic $id)) 'consumed approval cannot replay'

foreach ($query in 'SELECT TOP(0) RowCost FROM dbo.AiQuotaReservation;',
                    'SELECT TOP(0) ChargedUnits FROM quota_observer.DiagnosticAudit;',
                    "EXEC quota_observer.ReadApprovedIncident195 '$id';") {
    $result = Invoke-NativeSql $Container $db fixtureOp $query
    Assert-Check ($result.Exit -ne 0) 'caller has neither direct evidence reads nor private EXECUTE'
}
$context = Invoke-NativeSql $Container $db fixtureOp "SET NOCOUNT ON; SELECT IS_MEMBER('ShaleAdmins'),SESSION_CONTEXT(N'ShaleClientId'),SESSION_CONTEXT(N'PrincipalUserId');"
Assert-Check ($context.Text -match '(?m)^0[|]NULL[|]NULL$') 'no caller marker or session-context change'

$id = New-Approval
$null = Invoke-Owner 'GRANT EXECUTE ON OBJECT::quota_observer.ReadApprovedIncident195 TO fixtureOp;'
$result = Invoke-NativeSql $Container $db fixtureOp "EXEC quota_observer.ReadApprovedIncident195 '$id';"
Assert-Check ((Test-Refused $result) -and (Get-ClaimState $id) -match '(?m)^0[|]0$') 'accidental private EXECUTE grant cannot supply countersigned entry provenance'
$null = Invoke-Owner 'REVOKE EXECUTE ON OBJECT::quota_observer.ReadApprovedIncident195 FROM fixtureOp;'

$mutations = [ordered]@{
    TenantId='TenantId+1'
    ActorId='ActorId+1'
    WindowStartUtc='DATEADD(second,1,WindowStartUtc)'
    WindowEndUtc='DATEADD(second,1,WindowEndUtc)'
    Purpose="'OTHER_PURPOSE'"
    ExpectedUnits='ExpectedUnits-1'
    OperatorPrincipalId="USER_ID('fixtureWrong')"
    OperatorSid="(SELECT sid FROM sys.database_principals WHERE name=N'fixtureWrong')"
    OperatorName="N'fixtureWrong'"
    OperatorLogin="N'fixtureWrong'"
    RlsHash='CONVERT(binary(32),0xAB)'
}
$null = Invoke-Owner "SELECT $($mutations.Keys -join ',') INTO dbo.FixtureIncidentOriginal FROM quota_observer.Incident; ALTER TABLE quota_observer.Incident NOCHECK CONSTRAINT ALL;"
foreach ($field in $mutations.GetEnumerator()) {
    $id = New-Approval
    $null = Invoke-Owner "UPDATE quota_observer.Incident SET $($field.Key)=$($field.Value) WHERE Id=1;"
    Assert-Check ((Test-Refused (Invoke-Diagnostic $id)) -and (Get-ClaimState $id) -match '(?m)^0[|]0$') "post-issuance change to $($field.Key) refuses without consumption"
    $null = Invoke-Owner "UPDATE i SET $($field.Key)=o.$($field.Key) FROM quota_observer.Incident i CROSS JOIN dbo.FixtureIncidentOriginal o;"
    Assert-Check ((Test-Refused (Invoke-Diagnostic $id)) -and (Get-ClaimState $id) -match '(?m)^0[|]0$') "reverting $($field.Key) does not revive approval"
}
$null = Invoke-Owner 'ALTER TABLE quota_observer.Incident WITH CHECK CHECK CONSTRAINT ALL;'

$id = New-Approval
$null = Invoke-Owner 'UPDATE quota_observer.DeploymentTarget SET Mode=Mode WHERE Id=1;'
Assert-Check ((Test-Refused (Invoke-Diagnostic $id)) -and (Get-ClaimState $id) -match '(?m)^0[|]0$') 'deployment revision is sealed'
$id = New-Approval
$null = Invoke-Owner 'UPDATE quota_observer.IncidentEvidenceTarget SET ObjectId=ObjectId WHERE ObjectId=OBJECT_ID(N''dbo.AiQuotaReservation'');'
Assert-Check ((Test-Refused (Invoke-Diagnostic $id)) -and (Get-ClaimState $id) -match '(?m)^0[|]0$') 'evidence target revision is sealed'

$id = New-Approval
$writer = Start-SqlJob sa @'
BEGIN TRANSACTION;
UPDATE quota_observer.Incident SET ExpectedUnits=ExpectedUnits WHERE Id=1;
DECLARE @lock int;
EXEC @lock=sys.sp_getapplock @Resource='QuotaFixtureWriter',@LockMode='Exclusive',@LockOwner='Transaction';
IF @lock<0 THROW 51000,'Fixture barrier failed',1;
WAITFOR DELAY '00:00:06';
COMMIT;
'@
Wait-ForFixtureSignal 'QuotaFixtureWriter'
$during = Invoke-Diagnostic $id
$written = Receive-SqlJob $writer
Assert-Check ($written.Exit -eq 0 -and (Test-Refused $during) -and (Test-Refused (Invoke-Diagnostic $id)) -and
    (Get-ClaimState $id) -match '(?m)^0[|]0$') 'concurrent configuration writer cannot produce output from stale approval'

$id = New-Approval
$null = Invoke-Owner @'
CREATE TRIGGER quota_observer.FixtureAuditBarrier ON quota_observer.DiagnosticAudit AFTER INSERT AS
BEGIN
    SET NOCOUNT ON;
    DECLARE @lock int;
    EXEC @lock=sys.sp_getapplock @Resource='QuotaFixtureAudit',@LockMode='Exclusive',@LockOwner='Transaction';
    IF @lock<0 THROW 51000,'Fixture barrier failed',1;
    WAITFOR DELAY '00:00:06';
END;
'@
$reader = Start-SqlJob fixtureOp "EXEC quota_observer.RunIncident195 '$id';"
Wait-ForFixtureSignal 'QuotaFixtureAudit'
$concurrent = Invoke-NativeSql $Container $db sa 'SET LOCK_TIMEOUT 800; UPDATE quota_observer.Incident SET ExpectedUnits=ExpectedUnits WHERE Id=1;'
$read = Receive-SqlJob $reader
Assert-Check ($concurrent.Exit -ne 0 -and $concurrent.Text -match '1222') 'successful diagnostic locks scope until audit commit'
Assert-Complete $read $id 'concurrent audit hold'
$null = Invoke-Owner 'DROP TRIGGER quota_observer.FixtureAuditBarrier;'

$reference = [guid]::NewGuid()
$issueSql = New-ApprovalSql -Reference $reference
$one = Start-SqlJob fixtureApprover $issueSql
$two = Start-SqlJob fixtureApprover $issueSql
$issued = @((Receive-SqlJob $one),(Receive-SqlJob $two))
Assert-Check (@($issued | Where-Object Exit -eq 0).Count -eq 1) 'concurrent duplicate approval reference has one winner'
$id = New-Approval
$one = Start-SqlJob fixtureOp "EXEC quota_observer.RunIncident195 '$id';"
$two = Start-SqlJob fixtureOp "EXEC quota_observer.RunIncident195 '$id';"
$race = @((Receive-SqlJob $one),(Receive-SqlJob $two))
Assert-Check (@($race | Where-Object Exit -eq 0).Count -eq 1 -and
              @($race | Where-Object { Test-Refused $_ }).Count -eq 1 -and
              (Get-ClaimState $id) -match '(?m)^1[|]1$') 'concurrent consumption has one output and one committed audit'

$id = New-Approval -Seconds 3
Start-Sleep -Seconds 4
Assert-Check ((Test-Refused (Invoke-Diagnostic $id)) -and (Get-ClaimState $id) -match '(?m)^0[|]0$') 'stored approval expiry returns nothing'

$id = New-Approval
$null = Invoke-Owner 'ALTER AUTHORIZATION ON OBJECT::dbo.AiQuotaReservation TO fixtureWrong;'
Assert-Check ((Test-Refused (Invoke-Diagnostic $id)) -and (Get-ClaimState $id) -match '(?m)^0[|]0$') 'missing SELECT on broken ownership chain returns nothing'
$null = Invoke-Owner 'ALTER AUTHORIZATION ON OBJECT::dbo.AiQuotaReservation TO SCHEMA OWNER;'

$id = New-Approval
$null = Invoke-Owner 'ALTER SECURITY POLICY sec.TenantFilter WITH (STATE=OFF);'
Assert-Check ((Test-Refused (Invoke-Diagnostic $id)) -and (Get-ClaimState $id) -match '(?m)^0[|]0$') 'disabled RLS returns nothing'
$null = Invoke-Owner 'ALTER SECURITY POLICY sec.TenantFilter WITH (STATE=ON);'
$null = Invoke-Owner 'CREATE FUNCTION sec.fn_Alternate(@tenant int) RETURNS TABLE WITH SCHEMABINDING AS RETURN SELECT 1 AS allowed WHERE @tenant=0;'
$null = Invoke-Owner 'ALTER SECURITY POLICY sec.TenantFilter ALTER FILTER PREDICATE sec.fn_Alternate(ShaleClientId) ON dbo.AiQuotaReservation;'
Assert-Check ((Test-Refused (Invoke-Diagnostic $id)) -and (Get-ClaimState $id) -match '(?m)^0[|]0$') 'altered RLS returns nothing'
$null = Invoke-Owner 'ALTER SECURITY POLICY sec.TenantFilter ALTER FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiQuotaReservation;'

$id = New-Approval
$null = Invoke-Owner "CREATE TRIGGER quota_observer.FixtureAuditFailure ON quota_observer.DiagnosticAudit AFTER INSERT AS THROW 51000,'Fixture audit unavailable',1;"
Assert-Check ((Test-Refused (Invoke-Diagnostic $id)) -and (Get-ClaimState $id) -match '(?m)^0[|]0$') 'audit failure produces no results and rolls back consumption'
$null = Invoke-Owner 'DROP TRIGGER quota_observer.FixtureAuditFailure;'

$id = New-Approval
$null = Invoke-Owner "DELETE dbo.AiQuotaReservation WHERE ShaleClientId=71 AND UserId=72 AND AdmittedAt>'2026-12-16T19:02:36.1833530' AND AdmittedAt<'2026-12-17T19:02:36.1833530';"
$empty = Invoke-Diagnostic $id
Assert-Check ($empty.Exit -eq 0 -and $empty.Text -match '(?m)^TOTAL[|](NULL[|]){6}0[|]0[|]0[|]0[|]0[|]0[|]-195$' -and
              (Get-ClaimState $id) -match '(?m)^1[|]1$') 'empty window returns one audited zero total'

$counts = Invoke-Owner 'SET NOCOUNT ON; SELECT (SELECT COUNT(*) FROM quota_observer.Approval) AS Approvals,(SELECT COUNT(*) FROM quota_observer.DiagnosticAudit) AS Audits;'
foreach ($wrong in $wrongTargets) {
    $result = Invoke-Packet $rollback @wrong
    Assert-Check ($result.Exit -ne 0 -and $result.Text -match 'DEPLOYMENT_TARGET_REFUSED') "incorrect rollback target $($wrong.Mode)/$($wrong.Server)/$($wrong.Database)/$($wrong.Engine)"
}
$reader = Invoke-Owner "SET NOCOUNT ON; SELECT OBJECT_ID(N'quota_observer.RunIncident195',N'P') AS EntryPoint;"
Assert-Check ($reader -notmatch '(?m)^NULL$') 'incorrect rollback targets left the entry point installed'
$null = Invoke-Owner "UPDATE quota_observer.DeploymentTarget SET Mode='PRODUCTION' WHERE Id=1;"
$result = Invoke-Packet $rollback NONPRODUCTION $server $db 3
Assert-Check ($result.Exit -ne 0 -and $result.Text -match 'ROLLBACK_TARGET_REFUSED') 'rollback must match the installed deployment identity'
$null = Invoke-Owner "UPDATE quota_observer.DeploymentTarget SET Mode='NONPRODUCTION' WHERE Id=1;"
$result = Invoke-Packet $rollback NONPRODUCTION $server $db 3
Assert-Check ($result.Exit -eq 0 -and $result.Text -match 'DISABLED_HISTORY_RETAINED') 'rollback removes entry points and both signing identities'
$result = Invoke-Packet $rollback NONPRODUCTION $server $db 3
Assert-Check ($result.Exit -eq 0 -and $result.Text -match 'DISABLED_HISTORY_RETAINED') 'rollback remains safely repeatable'
$after = Invoke-Owner 'SET NOCOUNT ON; SELECT (SELECT COUNT(*) FROM quota_observer.Approval) AS Approvals,(SELECT COUNT(*) FROM quota_observer.DiagnosticAudit) AS Audits;'
Assert-Check ($after -ceq $counts) 'rollback preserves every approval and committed audit'
