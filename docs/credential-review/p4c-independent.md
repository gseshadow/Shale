# P4C independent verification

**Recommend isolated staging of the migrated paths only. Keep the draft open.** All new tests used Windows and disposable revision-2 ShaleDev. See the [deployment register](p4c.md), [grant rollout](p4c-role-acceptance.md) and [screen tracker](p4a.md).

## Independent JavaFX rendering

The archived 4365ef81 desktop ran the legacy SQL loader via the guarded local launcher. The API desktop ran separately with no JDBC driver and only loopback API networking. Its completed probes recorded zero prohibited connections. Only the legacy comparator required direct desktop SQL. The two JVMs independently hydrated the same fixture and opened cards via My Cases.

Matched occurrences count visible JavaFX Labeled control IDs and text as a multiset, including scrollable content. This does not compare every pixel, tooltip or visual ordering. Each overview differed by two labels. The archive had Task updated and Delete Case. The API desktop had Update available and its document title. The release banner and document title take additional vertical space. Delete remains outside this migration.

| Fixture | Archived desktop | API desktop | Matches |
|---|---|---|---|
| Overview Light | [Legacy](../previews/p4c-independent-legacy-overview-LIGHT.png) | [API](../previews/p4c-independent-api-overview-LIGHT.png) | 119 of 121 |
| Overview Dark | [Legacy](../previews/p4c-independent-legacy-overview-DARK.png) | [API](../previews/p4c-independent-api-overview-DARK.png) | 119 of 121 |
| Tasks Light | [Legacy](../previews/p4c-independent-legacy-tasks-LIGHT.png) | [API](../previews/p4c-independent-api-tasks-LIGHT.png) | 474 of 479 API labels |
| Tasks Dark | [Legacy](../previews/p4c-independent-legacy-tasks-DARK.png) | [API](../previews/p4c-independent-api-tasks-DARK.png) | 474 of 479 API labels |
| Blank number, Unicode and link | [Legacy](../previews/p4c-independent-odd-legacy-overview-DARK.png) | [API](../previews/p4c-independent-odd-api-overview-DARK.png) | 122 of 124 |
| Sparse case | [Legacy](../previews/p4c-independent-empty-legacy-overview-DARK.png) | [API](../previews/p4c-independent-empty-api-overview-DARK.png) | 95 of 97 |

| Field | Independent comparison |
|---|---|
| Header and name | Matched title, name, ID and last-update label. |
| Number | Matched populated number. Fixed the dash shown instead of the legacy blank and confirmed by rerunning both clients. |
| Description and summary | Multiline Unicode, double spaces, punctuation, accented and CJK text matched. Empty description matched. Generate Summary remains unavailable. |
| Practice and status | Matched practice ID and name, current status, timeline labels and history IDs against corresponding checks. |
| Team | Active employee IDs matched direct queries. Names and role labels matched. Former role 4 and 11 rows were excluded. |
| Primary responsibilities | One active attorney and assistant matched by name and initials. Separate attempts to add a second of either failed with SQL 2601. UX_CaseUsers_Attorney and UX_CaseUsers_Assistant each enforce one per firm and case. CasePrimaryResponsibilities projects the active flags. No constraint was disabled. Multiple simultaneous holders of one responsibility are invalid on revision 2. |
| Parties | Matched active IDs, represented side, role and name. Sparse case had none. |
| Dates and confirmations | Matched intake, injury and limitations date starts against SQL. Rendered dates and the role-specific confirmation matched. See [confirmation test](p4c-role-acceptance.md). |
| Associated link | Both empty prompt and populated synthetic reference matched. No external navigation or sharing. |
| Recent updates | IDs and text matched direct queries. Displayed text matched between clients. |
| Task activity | Total, completed count and activity count matched fixture queries. The archive materialized 11,760 labels. The API showed 32 of 1,638 tasks. The five additional API labels were Previous, range, Next and two shell labels. This is first-page evidence only. |

The empty API case initially had no team, history, dates, parties or updates. All four case-specific section requests returned zero rows and no continuation. Adding a membership and status made it navigable for the sparse desktop comparison. The archive logged ClassCastException and ExecutionException markers during its lifecycle. The views populated but those markers remain unattributed.

## Scale

One fixture simultaneously exceeded all six limits. The first run exposed a 1,000-card cap applied to the status dictionary. The dictionary now has an independent 5,000-entry limit with explicit failure above it. The board remains complete.

JavaFX Browse, Previous and Next traversed each section, returned to page one, repeated page two, checked offset 800 and reached offset 1,480. Totals were team 1,506, parties 1,502, dates 1,504, history 1,504, statuses 1,505 and practice areas 1,503. These lists have fixed visibility predicates and no interactive filter. The menu only opens above 1,500, so empty results were exercised through API and reader tests.

The server streams ordered IDs and captions under serializable isolation and retains 40 captions. A revision covers every ordered ID and length-delimited caption. Moving a team member between requests cleared the list and displayed a reopen instruction. Tests cover equal labels with different IDs for all readers. Each page requires a full ordered scan. Measure contention on staging before rollout.

## Pending writes

The harness held case or user locks and observed blocked HTTP requests before release. These results separate SQL outcomes from JavaFX evidence.

| Intervention | Result |
|---|---|
| Logout or administrator revocation | 401, unchanged case and zero new CASE audit events |
| Logout then another employee or another tenant signs in | Both new logins succeeded. Both old requests returned 401, unchanged case, zero CASE audit. Earlier pending reads exercised workspace replacement. |
| Disable user under user lock | 404, unchanged case, zero CASE audit. Two earlier fixture setup failures left the employee authorized and those writes committed. They were excluded from denial evidence and the synthetic number restored. |
| Remove grant | 403, unchanged case and zero CASE audit |
| Rotate bearer while blocked | Refresh succeeded. Old write returned 401, unchanged case and zero CASE audit. Automatic renewals also ran during JavaFX comparisons. |
| Discard successful response | One CASE audit. Original-version replay returned 409 and refresh confirmed the committed value. Restored via a fresh versioned write. This models a lost acknowledgment without cutting a socket. |

The earlier two-editor test produced one winner and one conflict. In JavaFX the connection guard blocked new connections during an open edit. The draft was present before, during and after the interval. Saving after recovery displayed the expected number. Two independent authenticated JVMs observed the Settings checkbox disable and re-enable the other employee's edit control. Administrator remained checked and disabled. See [role matrix](p4c-role-acceptance.md) for other eligibility evidence.

The [transaction boundary](../../architecture/firm-wide-roles.md) orders writes against revocation. HTTP tests do not demonstrate every final JavaFX screen or guarantee draft retention after a failed submission. Real transport loss after commit remains unverified.

## Deployment and follow-up

Migration rerun succeeded in all-firm scope and rejected tenant context with 51205. Checks cover two tenant function probes, predicate shapes and partition metadata against locked counts. Metadata can lag. Stop on discrepancies and reconcile with the operator's independent firm roster. Retain the [aggregate no-role report](p4c-permissions-verify.sql). Initial synthetic count was six. New firms and roles require explicit grants except permanent administrator authority. Apply the restricted permissions in the register and verify tenant policies, receipts and audits. Older direct SQL clients remain outside API enforcement.

The eight failures below reproduced on unchanged 4365ef81 and the separate 26-test rerun. No tests were weakened in this pass. Follow each with its [screen migration](p4a.md).

| Test method | Deferred phase |
|---|---|
| sharedDialogReusesEstablishedMiniFactoryBeforeEveryOccurrenceField | Associated-case date editor |
| datesSectionUsesEstablishedCaseViewSectionArchitecture | Full Dates tab |
| caseActionIsAdminOnlyAndRefreshesAllDependentReadModelsWithoutOccurrenceMutation | Date-type administration |
| contactCardsCanBeDisplayOnlyWithoutNavigating | Case-link sharing contact navigation |
| caseLinkDialogsUseRoundedTransparentShellContract | Case-link sharing dialogs |
| miniContactCardNamesUsePrimaryTextToken | Case-link sharing contact styling |
| variantSwitchingClearsMiniTextClassesAndInlineStyles | Case-link sharing variant changes |
| realStylesheetRendersCasesClassificationsWithoutCssWarnings | Full Cases list toolbar, 20-second timeout |

Focused 57, affected 348 and critical 294 passed in separate Maven runs. P0 passed 15. SQL OUTPUT passed seven with 74 sites and zero findings. Disposable P4B rejected 15 incompatible contracts and passed three receipt checks. Static trace recorded 69 roots, 108 routes, 993 rows and 290 desktop entry rows with nine compiler resolution diagnostics. Legacy source counts do not establish functional coverage.
