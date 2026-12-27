# P4G — Materials and Material Requests

Base f64687f5 includes PR #2053. The two existing case sections run inside the authenticated desktop document. The API-only path has no desktop SQL pool, connection setting or DAO fallback. The original installed-client adapters remain in source.

## Contracts and rollout

The inventory client reuses the case materials and administrator storage-location contracts. The workspace transport supports lists, scalar location IDs, optional missing details and version conflicts. The existing receipt form owns the receipt token through a retry and rotates it only on success. No automatic replay of arbitrary inventory writes was added.

The request bridge resolves users, source choices, linked case parties, case links, definitions, history, notes and follow-ups. Tenant, employee and case authorization come from the server session. The existing request adapter owns validation and domain side effects. Request mutations enlist in the P4D transaction with a scoped request ID and payload digest. If a follow-up read fails, retrying the identical submission reuses the same ID. An uncertain operation with changed input requires reconciliation. A new process cannot recover the document's in-memory operation IDs. Verify stored state before resubmitting after a crash.

Administration uses the existing definition launcher and location window. The service checks administrator access separately from ordinary case access. The deployment sequence and rollback are in the [1.1.140 register](p4c.md#p4g-materials-and-material-requests).

## Windows acceptance

Only the disposable revision-2 ShaleDev_P4CDev copy and the local guarded API were used. The fixture already had inventory, location and receipt-token schema. The empty test definition tables were populated with a synthetic Portal method and draft, requested, partially received and fully received statuses. These are fixture setup details, not production seed instructions.

* Opened a case through search and the case card. Requests displayed New Request and the linked-material count. Materials displayed Add Material and Custody. Used Add Material, selected the type, entered a title and saved. The card appeared and independent SQL counted one row.
* Used Move, changed location details and confirmed the stored location and custody history. Two separate desktop processes opened Move on the same first item. Both drafts were present before either submission. The first location persisted. The second editor kept its draft and displayed the conflict. An earlier run exposed a 500 response from the exception handler. After correction, the API test independently required 409 and checked the winning value.
* Stopped the isolated API with an unsaved receipt. The editor retained the text through the interruption and shell recovery. Saving after reconnection displayed the card and produced one stored row. The local launcher needed a retry while Maven was recompiling classes.
* Ran `./docs/credential-review/p4g-test.ps1` with the disposable loopback API and synthetic Cedar and Lumen users. It requires the revision-2 test case, contact and material type with ID 1, the above lookups and P4D receipts. It leaves synthetic records in the disposable copy. Verified actor reconstruction, role and cross-tenant denials, request creation, replay, changed-payload rejection, two-session stale editing, partial and complete receipt, two duplicate receipt retries, exactly two associations and stale custody rejection.
* JavaFX ran without packaged database configuration or SQL driver. A connection guard allowed only the local API. The runs reported zero blocked connection attempts.

* Fired Save twice on a new JavaFX receipt. One card was displayed and the database contained exactly one matching item.
* A second tenant signed in and selected its case through JavaFX. Two attempts stopped before the Materials tab. Independent GET /api/workspace/cases/2 returned 500. This parent profile route is unchanged in P4G. The cause was not established. The second tenant's material search returned exactly its own item and request listing returned 200. The first tenant received 404 on the same search, item and request. API isolation passed. Second-tenant JavaFX inventory presentation remains unverified. Recheck the isolated parent fixture and profile separately.

## Regression and residual work

Focused Maven selection covered Material tests, DirectoryControllerTest, DesktopWriteFenceTest and CaseTimelineCoverageContractTest. The selector used base f64687f5 and implementation head 725fd8a7. Suite counts overlap.

* 195 focused, 298 affected and 294 critical Maven tests passed locally. P0 credential guard passed 15 tests. SQL OUTPUT checks passed seven tests with zero findings at 74 sites.
* The optional full historical profile was not run. The JavaFX probes are local lab harnesses. Two preliminary launches overlapped Maven class replacement and were excluded from acceptance. The committed PowerShell test exercises the API and SQL independently.

Recommend integration staging after the register checks. Rehearse Settings mutations, alternate custody dispositions, request follow-up notifications, live cross-window invalidation, large directory pickers and macOS windows before release. The legacy picker still requests full tenant choices on demand. No deployed notification service, production data or release artifact was used.
