# P4D directory verification follow-up

This report supersedes the initial [acceptance holds](p4d.md) only where there is new evidence. The base of this review was 55e58f17 on PR #2051. All SQL and desktop work used the isolated revision-2 ShaleDev copy on local SQLEXPRESS.

## Transaction order

The lab-only [generator](p4d-barrier.py) copies the controller to target and adds file rendezvous points before construction of Unit, immediately before the session fence, and immediately after commit. Production code contains no barrier, alternate credentials or test route. The first point precedes the active-user HOLDLOCK. The second follows the work, including pending audit and receipt insertion. At the third point an independent database connection can already see the audit and receipt while the HTTP client is still waiting. A disable that waits behind the user lock is not evidence for disable-first ordering.

| Barrier and independently completed action | HTTP | Committed changes | Audit delta | Receipts |
|---|---|---|---|---|
| Before authorization, disable synthetic account and confirm disabled row | 403 | 0 | 0 | 0 |
| After commit, confirm audit and receipt, then disable and confirm disabled row | 200 | 1 | 1 | 1 |
| Before session fence, administrator revokes session | 401 for read and write | 0 | 0 | 0 |
| Before session fence, logout | 401 for read and write | 0 | 0 | 0 |
| Before session fence, logout and log in as a second employee | 401 for both old requests | 0 | 0 | 0 |
| Before session fence, logout and log in under another firm | 401 for both old requests | 0 | 0 | 0 |

These ten order tests used a contact detail read and primary organization mutation. The test verified the contact, contact-view audit, entity audit and receipt counts. A new login without ending the old session was not treated as revocation. These are independent API clients. See the separate JavaFX probes below for the visible outcomes.

### Repeat on a disposable copy

Use a dedicated Windows lab with the existing local-dev prerequisites, revision-2 ShaleDev_P4CDev, the synthetic Cedar and Lumen pilots and matching receipt schema. The test expects Cedar employee 13, contact 6009 named P4D Finley Lake, organizations 1 and 4, and organization type 1. It changes disposable records, creates test entities and temporarily disables the pilot. Start with no other API, desktop or lab clients. Run from the P4D worktree after compiling the modules and preparing the local-dev classpath files. Run the following in a single PowerShell 7 session.

~~~powershell
python -B docs/credential-review/p4d-barrier.py
if ($LASTEXITCODE) { throw 'Lab instrumentation failed' }
$Source=$PWD.Path
$Accelerated=$false
. ./tools/local-dev/Common.ps1
$jdbc=$jdbc.Replace('ShaleDev;','ShaleDev_P4CDev;')
if ($jdbc -notlike '*ShaleDev_P4CDev;*') { throw 'Unexpected database' }
. ./target/p4dlab/Barrier.ps1
if (Get-Instance Api) { throw 'Dedicated lab required' }
Start-Local Api
~~~

Wait for local API readiness. Run the following with the lab API only.

~~~powershell
$ErrorActionPreference='Stop'
foreach($mode in 'disable-first','commit-first','revoke','logout','employee','tenant','drop') {
    ./docs/credential-review/p4d-order-test.ps1 -Scenario $mode
    if($mode -in 'revoke','logout','employee','tenant') {
        ./docs/credential-review/p4d-order-test.ps1 -Scenario $mode -ReadOnly
    }
}
~~~

Stop the dedicated lab API and discard the fixture after testing. On failure discard the isolated copy before another run. Never use this instrumented classpath to package releases.

## Interrupted responses and receipt integrity

After a receipt became independently visible the test canceled the pending HTTP client request before the server could send its response. It verified cancellation and retried the same UUID and body. All ten replays succeeded. The contact had six receipts and one create, four updates and one deletion. The organization had four receipts and one each of create, update, delete and restore. This covers assignment, replacement and clearing as separate contact updates. A concurrent identical pair produced one new receipt and audit event and one replay. A changed body returned 409. A forced receipt insert failure returned 500 with no additional receipt and unchanged contact timestamp. The prior audit rejection exercise had the same rollback outcome.

A pending command now keeps a fingerprint and request ID per operation and entity in the document. A changed body cannot accidentally reuse the key. Unrelated operations do not share the pending slot. This is not durable reconciliation after a process crash or closing the document.

## Ranking and collection sizes

The legacy and API paths now use the same weighted comparator for all seven categories. The API retains four results per category and a lookahead, with server-side candidate batches of 100. Pages are ranked before slicing. The legacy UI groups categories separately. Suggestions retain their own provider ranking. The independent baseline used the unchanged #2050 SearchService with the synthetic employee on the same data and compared ordered ID lists with all API pages. Eleven queries matched, covering a full name, partial name, mixed contact and organization matches, organization fragments, case name with calendar results, case-number-only search, employee names and email domain, 121 member names, multiword organization name and an empty result. The largest mixed query returned 122 contacts and four organizations. Neither implementation found the case by number alone. This existing limitation requires a separate business decision. The employee comparison did not include the admin-only deleted group.

| Collection | Pages | Distinct keys | Total elapsed |
|---|---:|---:|---:|
| Contact shared links | 3 | 121 | 150 ms |
| Organization members | 7 | 122 | 108 ms |
| Contact related cases | 17 | 1,624 relationships | 3,150 ms |

These measurements are local PowerShell HTTP round trips with JSON decoding, not JavaFX paint times. Sample first-page searches took 51–370 ms on the running API. Ranking scans all matching candidate batches on each page. Broad terms can be expensive. Shared links now load independently from the profile with 50 visible rows and a lookahead. Directory pages still use offsets. Stable-fixture traversal does not prove consistency across concurrent changes. No point-in-time snapshot guarantee is made.

## Case Parties

Independent bidirectional SQL EXCEPT checks after assigning, replacing and clearing compared 2,635 underlying party rows, 2,399 assignment rows, 2,634 effective roles and 121 link shares. Keys, contact and organization IDs, merges, side defaults and scopes, overrides, effective sides, primary flags, removal fields and available row versions were unchanged. This included 775 overrides. A second run added a distinct organization participant on one of the same cases and soft-deleted one synthetic shared link before taking the baseline. The organization record and historical link remained byte-for-byte stable on all three mutations, including their row versions. Removed role history was empty. No employment history, multiple employers or contact restore was added.

## Windows acceptance

Two driver-free JavaFX processes used separate homes and restricted outbound sockets. Both selected the same contact via search. In the writer window the existing mini-card picker replaced the organization, cleared the reference and reassigned it. The open observer showed the original organization, replacement, no organization and then the original organization without reopening. A second two-window run edited the same contact, committed one name and retained the other draft with the conflict message. The first connectivity simulation in that run did not reliably block an already-open HTTP connection and is not counted as offline evidence.

For the offline exercise the lab API actually stopped while a remembered-login contact editor was open, exceeding the 25-second bearer lifetime. The first two runs exposed two premature disposal paths. The final run used the corrected API desktop and ordinary local API build. The disconnected editor retained the draft through a failed save. Automatic renewal restored the same contact at polling tick 121. Save Changes at tick 141 succeeded. An independent SQL read found the expected name and one recent receipt. The FXML regression attaches and detaches the controller three times, checks worker ownership and then disposes twice. This does not measure all listeners.

The actual shared-links controls showed pages 1, 2, 3 and 2 on the synthetic contact. The member dialog traversed seven pages (six full and one single-member page after a separate contact changed organization). Keyboard activation used the existing field key events in the earlier probe. These runs reported zero blocked outbound attempts with the SQL driver absent. A transient failure preserves the editor's worker and in-memory replay identity until the same session recovers. A terminal session invalidation still discards the editor.

## Deployment and regression

Review the [1.1.140 register](p4c.md). Operator verification includes six exact columns, default and positive ID check, trusted composite actor FK, enabled ascending clustered PK, duplicate handling, filter and insert block, and direct grants. The synthetic [negative suite](p4d-receipts-test.ps1) rejected 13 malformed contracts with transaction rollback. The separate [effective permission check](p4d-runtime-verify.sql) passed in the disposable runtime user context. Run both operator and actual runtime checks before enabling writes. No desktop grant, application credential or audit schema change is required. Existing unrelated privileges must be reviewed independently.

The focused offline Maven selection passed 94 tests, including the JavaFX lifecycle, paging and ranking tests. The affected plan from c6e961ab passed 302 and the critical Maven reactor passed 294. An earlier affected run saw a changing method signature during recompilation and was rerun after the change. P0 passed 15 tests. Seven SQL OUTPUT tests passed and the validator found zero issues across 74 sites. P4B rejected 15 malformed replay configurations and passed three receipt checks. The static trace has 69 roots, 129 HTTP mappings and 1,010 classified rows with nine unresolved compiler diagnostics. These counts do not represent screen acceptance.

Additional JavaFX revocation checks used test-only barriers specifically after materializing the contact response and after receipt insertion. A second client revoked the single newly issued synthetic session and checked revocation in an independent SQL connection before releasing the request. In both runs JavaFX returned to login with zero child windows and zero blocked connection attempts. There was no new contact mutation audit or receipt. The separate pending-read test above verified sensitive read audit rollback.

The directory append guard checks prior size, total, duplicate identities and expected page length. A detected shift discards the append and restarts from the first page. Same-count concurrent reordering without overlap and cross-page changes in secondary lists can still evade this guard. Selection dialogs and profile pages are live views, not frozen snapshots.

Two additional JavaFX probes paused contact detail reads. Explicit logout removed the contact view while each request was still held. After release the login controls authenticated the second Cedar employee in one run and the Lumen employee in the other. Both ended at My Shale without the previous profile and logged out normally. The UI does not sign in another user until the previous logout completes. The separate API tests deliberately completed the second login before releasing the original request.

During a member-list test a second API client reassigned a synthetic contact into the organization and then out again. The still-open final page went from one entry to two and back to one. No manual refresh was used. The UI probes used JavaFX controls and inspected the resulting scene on Windows. No SQL driver was loaded in the API desktop.

A separate API organization edit changed the display name and then restored it. The contact window showed the original name at tick 21, replacement at tick 24 and original name again at tick 39 without reopening the profile. Live revision checks run every eight seconds when a profile is visible and an owned editor is not open. This adds a revision request plus the existing session checks per interval. The member dialog separately checks its active page.

## Staging decision

Historical recommendation superseded by [the integration review](p4d-closeout.md). Keep the PR in draft. The ordering and replay blockers are resolved for the tested paths. A focused lab rehearsal is appropriate. Full staging still needs concurrent traversal tests for related cases, links and selection results under insertion, removal and same-count reordering. The remaining offset-based collections cannot promise an unchanged result set across requests. Also check broad-search cost on representative data and independent listener counts after extended window churn. Desktop replay across process termination remains outside the demonstrated recovery guarantee. Preserve the case-team policy review in the 1.1.140 register.
