# P4D directory migration

See the [follow-up verification](p4d-followup.md) for corrected ranking, receipt enforcement, transaction ordering and current holds.

## Pre-edit inventory

* main.fxml and MainController own search and navigation. UniversalSearchPopup owns debounce, cancellation, keyboard selection and recent terms. SearchController and search.fxml render seven provider groups with shared card factories. SearchService and SuggestionDao use separate full and lightweight providers.
* contacts.fxml and ContactsController use ContactServicePort directory pages, classification filters and ContactCardFactory. ContactViewController owns contact.fxml, structured aggregate editing, related CaseCards, shared links and admin deletion. ContactDetailService currently binds two DAOs.
* organizations.fxml and OrganizationsController query OrganizationDao criteria, aggregate card presentations, type filters and removed records. organization.fxml uses OrganizationController, EditOrganizationDialog and OrganizationAggregateEditor. NewOrganizationController hosts the create editor.
* ApiReadController search, detail and v2 patch routes predate these aggregate commands. ContactServiceAdapter and OrganizationServiceAdapter are the reusable mutation boundary. The P4E picker needs tenant-bound, paginated rows and an authoritative ID recheck. Case Parties overrides remain case-scoped.
* Test impact includes UniversalSearchPopupTest, UniversalSearchNavigationContractTest, SearchSuggestionsTest, ContactDirectoryPhase2CDContractTest, ContactCardCredentialProductionPathTest, ContactCreateWorkflowContractTest, ContactPhase2BViewContractTest, ContactSharedLinksSectionTest, OrganizationCardPresentationTest, both service adapter suites, entity audit and authenticated lifecycle checks. Review definition management separately from ordinary profile changes.

## Implementation and evidence

Base c6e961ab incorporates #2050. The static inventory now contains 69 roots, 127 API routes including 19 directory mappings, and 1,009 classified rows. The nine compiler resolution diagnostics remain a limitation. Generic method names are normalized before mapping extraction so the private page helper cannot inherit the next method's HTTP mapping.

The API uses a tenant-scoped transaction and a live session fence. Receipt keys include tenant, actor and UUID. A mismatched operation or payload fails. Entity changes, audit append and receipt commit together. The desktop retains the pending command within its directory document for same-request recovery. Closing the document or restarting loses this in-memory request ID. Check authoritative state before starting a fresh create after an uncertain outcome. No desktop database grant or CASE_OVERVIEW_EDIT change is involved.

### Disposable revision-2 ShaleDev

Windows JavaFX ran with the SQL driver excluded and desktop outbound connections limited to the loopback API. Successful Light and Dark runs and the separate editor and keyboard probes recorded zero blocked connection attempts. The legacy comparison used a separate #2050 desktop with ShaleDev access. The API desktop exercised contact and organization cards, contact creation and update, rapid changes of search text, full search contact activation and logout. Down and Enter activated the matching contact. Searching Apricot in its organization picker produced one result and Open navigated to organization 4.

The common pool under the test SecurityManager denied even permitted local HTTP from New Organization. A separate form probe used -Djava.util.concurrent.ForkJoinPool.common.parallelism=1 with the same network restrictions. It exposed a real post-commit result type error. After correction Create Organization opened a fresh profile and Edit Organization saved the new name, independently verified by SQL. The earlier false failure left one committed synthetic row.

* Active employee and administrator aggregate calls exercised creation and edit, successful replay and stale writes. A changed payload with the same request ID returned 409. A forced audit failure left the contact version unchanged and produced no receipt. A second tenant received 404 on direct profile reads and no matching search results. Non-admin removals and removed listing returned 403. Administrator contact deletion yielded 404 on reload. Organization removal, removed listing and restoration succeeded.
* Assign, replace and clear on contact 1 returned 200 at each step. The count and checksum of 2,634 EffectiveCasePartyRoles records were unchanged after each operation. The view resolves a managed side with COALESCE(a.OverrideSideId,p.DefaultSideId) and uses the party's own organization. The contact primary organization cannot change inherited sides or override historical role affiliations. On a separate contact, replay returned the same result and the organization member list and contact profile agreed. The active profile reloads on save and navigation reloads related views. Live propagation to independent open windows remains unverified.
* An exclusive lock held an employee's primary organization write until explicit logout or administrator revocation. Both requests returned 401 after release with no new audit and no relationship change. These checks exercise the API independently of JavaFX.
* With 2,005 synthetic rows per directory, filtered pages 0, 1 and 20 returned 100, 100 and 5 distinct entries per directory, with matching totals. An absent term returned zero. This samples stable pages and does not prove snapshot consistency across concurrent inserts. The load batch was removed after measurement.

### Timings

Local HTTP elapsed milliseconds include PowerShell response processing. First means the first measured call after adding the large batch, with the API already running. These are not cold process or JavaFX paint timings. Each row has four requests. A desktop directory operation normally adds two session checks around one endpoint call. Additional option, relationship and paging loads are separate. No complete end-to-end request trace was collected.

| Operation | First | Subsequent |
|---|---:|---|
| Contacts | 231 | 147, 259, 276 |
| Organizations | 190 | 35, 31, 32 |
| Suggestions | 305 | 245, 245, 250 |
| Full search | 463 | 264, 261, 259 |
| Contact profile | 232 | 30, 31, 31 |
| Organization profile | 138 | 27, 19, 19 |

### Paired synthetic captures

The same fixture profiles and search term were used. The API directory has one additional contact from the UI creation test. Captures precede the subtitle correction. The shell shows the API update banner. The images demonstrate the named screens, without establishing exhaustive parity.

| Screen | Legacy Light | API Light | Legacy Dark | API Dark |
|---|---|---|---|---|
| contacts | [view](../previews/p4d-legacy-contacts-LIGHT.png) | [view](../previews/p4d-api-contacts-LIGHT.png) | [view](../previews/p4d-legacy-contacts-DARK.png) | [view](../previews/p4d-api-contacts-DARK.png) |
| contact | [view](../previews/p4d-legacy-contact-LIGHT.png) | [view](../previews/p4d-api-contact-LIGHT.png) | [view](../previews/p4d-legacy-contact-DARK.png) | [view](../previews/p4d-api-contact-DARK.png) |
| organizations | [view](../previews/p4d-legacy-organizations-LIGHT.png) | [view](../previews/p4d-api-organizations-LIGHT.png) | [view](../previews/p4d-legacy-organizations-DARK.png) | [view](../previews/p4d-api-organizations-DARK.png) |
| organization | [view](../previews/p4d-legacy-organization-LIGHT.png) | [view](../previews/p4d-api-organization-LIGHT.png) | [view](../previews/p4d-legacy-organization-DARK.png) | [view](../previews/p4d-api-organization-DARK.png) |
| search | [view](../previews/p4d-legacy-search-LIGHT.png) | [view](../previews/p4d-api-search-LIGHT.png) | [view](../previews/p4d-legacy-search-DARK.png) | [view](../previews/p4d-api-search-DARK.png) |

## Regression and remaining holds

Offline Maven focused reactor (DirectoryControllerTest, SuggestionBoundsTest, search and popup, contact and organization UI contracts and adapters, contact mutation and desktop fence selection) passed 82 tests. The affected selector against c6e961ab passed 293. The focused run corrected MINI sizing, made the Windows source contract line-ending independent and checked current profile headings, sanitized logging and uncertain-outcome messaging. The standard critical reactor does not establish closure of previously deferred JavaFX suites. P0 credential_guard passed 15, SQL OUTPUT passed seven with 74 inspected sites and no findings, and disposable P4B verification rejected 15 incompatible contracts and passed three receipt checks.

Keep as draft. Full search pages currently use provider ordering rather than reproducing the legacy weighted merge. Verify relevance, search-to-case and employee selection against broader fixtures. Definition administration and remaining Calendar, Case Parties and other legacy destinations still need migration. The shared link and lookup collections need a scale review. No employment history, additional employers or contact restoration workflow is introduced. Verify multiple windows, duplicate handling, offline drafts, real transport loss and different-user reauthentication end to end. The replay exercise resubmitted successful requests, without severing a live socket. No production rollout is authorized.

The final offline Maven critical reactor passed 294 tests. Attempts to hold a pending read for revocation did not establish the required interleaving. In the separate account-disable test the harness failed to establish disable-before-write ordering and the write committed. The employee remained active and the disposable relationship was restored through the API. Neither scenario counts as a pass. Require deterministic interleaving and final audit checks before staging.
