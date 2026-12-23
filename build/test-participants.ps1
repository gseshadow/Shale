#Requires -Version 7.2
# Isolated local acceptance only. Requires the PR 2038 launcher copy described in the report.
[CmdletBinding()]param([ValidateSet('lifecycle','race','rollback')][string]$Mode='lifecycle')
$ErrorActionPreference='Stop'
$root='C:\ShaleDev\acceptance-2037'
if ((Resolve-Path "$PSScriptRoot\..").Path -ne $root) { throw 'Use the dedicated acceptance worktree.' }
Push-Location $root
try {
    . ./target/lab/tools/local-dev/Common.ps1
    if ($state -ne "$root\target\lab\private" -or $admin -notmatch 'Initial Catalog=ShaleDev_Participants;') {
        throw 'An isolated Participants launcher is required.'
    }
    $null=New-Item -ItemType Directory -Force target/lab/participant-tests
    $cp="target/lab/participant-tests;shale-data/target/classes;shale-core/target/classes;"+(Get-Content shale-desktop/target/dev.cp -Raw).Trim()
    & javac -proc:none -cp $cp -d target/lab/participant-tests build/ParticipantAcceptance.java
    if ($LASTEXITCODE) { throw 'Acceptance compile failed' }
    $db=Open-LocalDb
    try {
        $q=$db.CreateCommand()
        $q.CommandText="IF DB_NAME()<>'ShaleDev_Participants' OR (SELECT COUNT(*) FROM dbo.ShaleDevFixtures WHERE Code IN ('cedar','lumen'))<>2 THROW 51999,'Missing isolated fixtures',1;"
        $null=$q.ExecuteNonQuery()
        if ($Mode -eq 'rollback') {
            $q.CommandText="CREATE TRIGGER dbo.ParticipantAcceptanceFault ON dbo.EntityActionAuditLog AFTER INSERT AS IF EXISTS(SELECT 1 FROM inserted WHERE (EntityType='CASE_PARTY' AND Action='REMOVED') OR (EntityType='CASE' AND Action='UPDATED')) THROW 51990,'acceptance audit failure',1;"
            $null=$q.ExecuteNonQuery()
        }
        try {
            $start=[Diagnostics.ProcessStartInfo]::new((Get-Command java.exe).Source)
            $start.UseShellExecute=$false
            $start.Environment.Clear()
            foreach ($key in 'Path','SystemRoot','TEMP','TMP','USERPROFILE','USERNAME','COMPUTERNAME','WINDIR') {
                $start.Environment[$key]=[Environment]::GetEnvironmentVariable($key)
            }
            $start.Environment['PARTICIPANT_TEST_PASSWORD']=Get-LocalSecret runtime
            foreach ($item in '-cp',$cp,'ParticipantAcceptance',$Mode) { $start.ArgumentList.Add($item) }
            $child=[Diagnostics.Process]::Start($start)
            $child.WaitForExit()
            if ($child.ExitCode) { throw 'Participant acceptance failed' }
        } finally {
            if ($Mode -eq 'rollback') {
                $q.CommandText='DROP TRIGGER dbo.ParticipantAcceptanceFault'
                $null=$q.ExecuteNonQuery()
            }
        }
    } finally { $db.Dispose() }
} finally { Pop-Location }
