#Requires -Version 7.2
# Invoke in a fresh pwsh process. Requires the local ShaleDev fixtures from PR 2038.
$ErrorActionPreference = 'Stop'
Push-Location "$PSScriptRoot\.."
try {
    Get-ChildItem Env: | Where-Object Name -Match '^(SHALE|AZURE|SPRING|WEBSITE|SQLCMD|APP_|LIVE_|NEGOTIATE|WEBPUBSUB|JAVA_TOOL_OPTIONS|_JAVA_OPTIONS|JDK_JAVA_OPTIONS|MAVEN_ARGS|MAVEN_OPTS)' |
        ForEach-Object { Remove-Item -LiteralPath ('Env:' + $_.Name) }
    $sql = 'C:\Program Files\Microsoft SQL Server\Client SDK\ODBC\180\Tools\Binn\SQLCMD.EXE'
    $local = @('-S','lpc:.\SQLEXPRESS','-E','-C','-d','ShaleDev','-b')
    $query = @"
SET NOCOUNT ON;
IF NOT EXISTS(SELECT 1 FROM sys.triggers t JOIN sys.trigger_events e ON e.object_id=t.object_id
 WHERE t.parent_id=OBJECT_ID('dbo.UserSessions') AND t.name='AiCascade_Web'
 AND t.is_disabled=0 AND t.is_instead_of_trigger=0 AND e.type_desc='UPDATE')
 THROW 51008,'Expected enabled AiCascade_Web UPDATE trigger.',1;
SELECT c.TenantId,c.AdminId,u.Id,l.TenantId,l.AdminId
FROM dbo.ShaleDevFixtures c JOIN dbo.Users u ON u.ShaleClientId=c.TenantId AND u.email LIKE 'assistant2@%' AND u.is_admin=0
CROSS JOIN dbo.ShaleDevFixtures l
WHERE c.Code='cedar' AND l.Code='lumen';
"@
    $ids = & $sql @local -h -1 -W -Q $query
    if ($LASTEXITCODE -or "$ids".Trim() -notmatch '^(\d+) (\d+) (\d+) (\d+) (\d+)$') { throw 'Check the synthetic tenants and trigger.' }
    $env:REV_CEDAR,$env:REV_ADMIN,$env:REV_OWNER,$env:REV_LUMEN,$env:REV_FOREIGN = $Matches[1..5]
    & $sql @local -i "$PSScriptRoot\session-cascade-test.sql"
    if ($LASTEXITCODE) { throw 'Cascade regression failed.' }
    $env:REVOCATION_LAB = 'ShaleDev'
    $env:REV_DB_PASSWORD = [Net.NetworkCredential]::new('local',(Import-Clixml 'C:\ShaleDev\private\runtime.xml')).Password
    & mvn -o -pl shale-server -am '-Dtest=SessionRevocationSqlServerIT,SessionManagementContractTest,SessionInvalidationPhase8AContractTest,RememberedSessionSqlTest,ServerAuthSessionLogoutTest,AdminSessionControllerTest,SessionControllerTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
    if ($LASTEXITCODE) { throw 'Server session regression failed.' }
} finally {
    $env:REV_DB_PASSWORD = $null
    $env:REVOCATION_LAB = $null
    Pop-Location
}
