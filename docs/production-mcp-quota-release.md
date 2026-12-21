# PR #2028 production operator binding

Use Windows PowerShell 7.5 and JDK 21 on the approved workstation. The
application and SQL payload source is 05a4548064922ba55d4acce409e2985435b37a02.
Use a clean checkout of the separately reviewed operator commit. Hold the
production publishing freeze, including Web, across the window. The adapter
also holds the server-only API and journal locks for each invocation.

~~~powershell
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath (Read-Host 'Path to reviewed PR #2028 tooling checkout')
$reviewed = Read-Host 'Exact approved operator commit'
if ((git rev-parse HEAD).Trim() -cne $reviewed -or @(git status --porcelain).Count) { throw 'REVIEWED_CLEAN_CHECKOUT_REQUIRED' }
$candidate = Read-Host 'Absolute path to shale-api-pr2028-05a45480.jar'
$retained = Read-Host 'Absolute path to retained PR #2026 JAR'
$parent = 'C:\ShalePrivateEvidence\PR2023-production-20261215-094315'
$state = (New-Item -ItemType Directory -Path (Join-Path $parent ('pr2028-' + [guid]::NewGuid().ToString('N')))).FullName
$run = '.\build\production-mcp\Start-DisconnectRelease.ps1'
$cfg = @{QuotaRelease=$true; ReviewedCommit=$reviewed; StateDirectory=$state}
& $run @cfg -Stage Capture -ApiJar $candidate -BaselineJar $retained
& $run @cfg -Stage Inspect
~~~

Capture checks the reviewed candidate hash
CC26D19F2F119AE004CD67B7F0A19AA2D90B1EE2A494D90E2FB463C605789611
and the retained PR #2026 hash
1E1F4CE4DC1D27A62D9DE6B19E38C7BD4E59192E28579DBAED1A963B189AA626.
Enter the existing owner credential only in the secure prompt. Use the
generated SSH command for the verified serving instance and paste the
nonce-bound worker output at the prompt. Require BASELINE and the original
API with application MCP and all five controls ON. Capture creates a new
DPAPI-protected journal and independently verified artifact copies. Keep
using the same Windows user and journal. Preserve all previous evidence.

A Capture journal without its plan receipt is incomplete. Preserve its
files and use the corrected runner for any later, separately authorized
fresh Capture. Never fill in the missing plan or reuse partial receipts.

## Forward sequence

Run one line at a time. Require verified completion before the next line.

~~~powershell
& $run @cfg -Stage Upload
& $run @cfg -Stage Promote
& $run @cfg -Stage AppOff
& $run @cfg -Stage SqlOff
& $run @cfg -Stage Switch
& $run @cfg -Stage AttestBaseline
& $run @cfg -Stage MigrateSql
& $run @cfg -Stage AttestUpdated
& $run @cfg -Stage SqlOn
& $run @cfg -Stage AppOn
& $run @cfg -Stage Verify
~~~

Type the exact case-sensitive **SHALE_PR2028_Stage** phrase for each stage,
for example **SHALE_PR2028_Upload**, **SHALE_PR2028_Promote** or
**SHALE_PR2028_MigrateSql**. Substitute the exact stage name from the command.
Capture, Inspect and Verify are read-only with respect to production.
The Attest prompts approve private configured-credential use and read-only
verification. Each other prompt authorizes only that one production write.

Upload performs conditional transfer creation. Promotion uses immutable
no-replace rename. AppOff precedes audited SqlOff. Switch requires both
OFF and fresh worker proof. The OFF-gated, transactional DDL binds six exact
procedure states, including the production reserve CRLF representation.
Attestation requires the success line for 19 configured SQL inputs.
SqlOn binds the attestation to the current OFF control revision. Verify
confirms the active artifact and fresh nonce-bound worker. After an app
settings or startup-pointer change, the runner reads the management and
SQL state, waits for the expected startup within the existing bound, and
requires a fresh worker proof and final route and SQL readbacks before
recording completion. An unresolved startup remains an incomplete intent.
Complete the
scheduled verification and synthetic functional acceptance from the main
runbook before recording acceptance.

## Ambiguous writes and recovery

Inspect first. Preserve incomplete intent and never replay its stage.
Reconcile independently checks the recorded mutation's postconditions.
Its **SHALE_PR2028_RECONCILE_Stage** prompt approves only a local completion
receipt when the expected outcome is proved. If readback is inconclusive,
keep the intent and stop for review. Use the separate read-only recovery
procedure below for an incomplete attestation.

~~~powershell
& $run @cfg -Stage Inspect
$attempt = Read-Host 'Exact recorded incomplete mutation stage'
& $run @cfg -Stage Reconcile -Attempt $attempt
~~~

### Recover an incomplete attestation

Use the existing protected journal and the corrected reviewed checkout.
Set $cfg.ReviewedCommit to the exact corrected tooling commit from the PR.
If the journal was created under the earlier binding, also set its original
commit explicitly and retain that setting for all subsequent stages.

~~~powershell
$cfg.ReviewedCommit = Read-Host 'Exact corrected reviewed operator tooling commit'
$cfg.JournalCommit = 'f9a8687d008f24db6cd74c18cfd702c2d6cff9f7'
~~~

Omit JournalCommit for a journal created at the corrected tooling commit.
Run only the command for the action with the incomplete intent.

~~~powershell
& $run @cfg -Stage Reconcile -Attempt AttestBaseline
& $run @cfg -Stage Reconcile -Attempt AttestUpdated
& $run @cfg -Stage Reconcile -Attempt AttestRestored
~~~

The respective fresh credential-use prompts are
**SHALE_PR2028_REATTEST_AttestBaseline**, **SHALE_PR2028_REATTEST_AttestUpdated**,
and **SHALE_PR2028_REATTEST_AttestRestored**. The same read-only verifier
uses the pinned candidate JAR for baseline and updated checks and the
pinned retained PR #2026 JAR for the restored check. The exact SQL
fingerprints, artifact, OFF controls, product rowversion, and policy
digest must match the original intent before and after verification.

Require a verified completion and the exact
**Native installation attested 19 configured SQL inputs.** success line.
An interruption or failure preserves the original intent and attempt
evidence. Each further read-only attempt requires fresh approval.
A completed intent cannot be reconciled again.

For rollback, execute RecoverAppOff only if application MCP is ON. Execute
RecoverSqlOff only if SQL is ON, supplying the ProductVersion independently
observed through Inspect. Execute RestoreSql only from UPDATED. Already
BASELINE requires the exact captured original fingerprints instead.
RestoreApi is required only if the candidate pointer remains active.

~~~powershell
& $run @cfg -Stage Inspect
& $run @cfg -Stage RecoverAppOff
$version = Read-Host 'Independently observed current SQL ProductVersion'
& $run @cfg -Stage RecoverSqlOff -ObservedProductVersion $version
& $run @cfg -Stage RestoreSql
& $run @cfg -Stage AttestRestored
& $run @cfg -Stage RestoreApi
& $run @cfg -Stage RestoreSqlOn
& $run @cfg -Stage RestoreAppOn
~~~

Use the separate SHALE_PR2028_Stage approvals for each invoked stage.
AttestRestored is a private read-only check of the retained JAR. SQL must
be restored and its six exact original digests verified before restoring
the PR #2026 pointer. After pointer restoration, the original live JVM
must match its retained JAR before reactivation. Keep MCP OFF and
preserve the journal if recovery verification fails.
