# P4C firm permissions and acceptance

[P4C independent verification](p4c-independent.md) supersedes earlier parity holds and test totals. See its remaining limits before staging.

**Keep the draft on hold for parity review.** The owner resolved the five-field editing policy. The [role architecture](../../architecture/firm-wide-roles.md) supersedes the historical membership write gate. [Earlier review](p4c-review.md) records the initial measurements. All new results below use synthetic data on a disposable revision-2 ShaleDev copy. No production counts or deployment approval are implied.

## 1.1.140 operator sequence

1. Review the [consolidated register](p4c.md) and the role foundation first. Confirm all-tenant visibility, enabled tenant policies and ADMIN and ATTORNEY definitions in every firm. Before migration run just the ActiveEmployeesWithoutQualifyingRole SELECT from [verification](p4c-permissions-verify.sql). Review the aggregate with each firm under its own scope. Six synthetic employees lacked a qualifying role in the initial lab. No roles were assigned by the migration.
2. In an authorized maintenance window, stop conflicting role administration and review a backup. Run [migration](p4c-permissions.sql) as the authorized all-tenant operator. The transaction takes an application lock, creates a composite foreign key, row version, tenant filter and insert/update blocks and marks the initial seed. Initial creation seeded six grants across two fixture firms. A missing grant thereafter means off. Treat any schema or marker error as a stop.
3. Review these additional rights for the restricted API role, applied only on the lab copy. Retain existing scoped user, assignment and definition reads and audit append rights. Verify case and confirmation dependencies separately. No grant to a desktop principal is needed.

```sql
GRANT SELECT, INSERT ON dbo.FirmRolePermissions TO shale_runtime_role;
GRANT UPDATE ON dbo.FirmRolePermissions(Enabled) TO shale_runtime_role;
```

4. Run full verification under review access. Compare the no-role and no-effective-access aggregates. Check the three enabled predicates and compare seeded counts to active non-admin definitions on first creation. Run the final HAS_PERMS query as runtime and expect three ones. Rehearse a disable, rerun and verify no restored grant in isolation. Validate denial and audit rollback before enabling clients. Review older direct-write clients separately since the server cannot govern writes made outside the API.
5. On failure stop affected writes. Roll back the application only to a compatible build enforcing the same authorization. Retain the mapping, seed marker, receipts and audit history. Restore intended choices through audited admin changes. Dropping and recreating the mapping would restore revoked permissions.

## Observed authorization results

* Active administrator retained access with the permanent checkbox selected. Changing administrator permission returned 403. The [Settings pane](../previews/p4c-permissions.png) re-enabled a grant through JavaFX. A non-admin could neither list nor change grants (403). An attempt against a foreign role returned 404. Changing one firm left the second unchanged.
* A permitted nonmember saved (204). An assigned employee after revocation still read (200) and could not save (403). With a case number editor open the revoked employee could not persist the draft, remained signed in and lost edit availability. SQL confirmed the rejected value was absent.
* Deactivating the qualifying definition or removing the assignment removed access. Reactivation restored eligibility. Attorney flag resolution worked without manual assignment. A new custom role stayed off after rerun, as did the explicitly disabled grant. An enabled custom role alongside disabled roles sufficed. No qualifying role meant no edit access.
* Two requests with the same admin version produced 204 and 409 and one audit event. An injected audit failure returned 500 with no grant change. The lab trigger was removed. Two JavaFX editors of the same number produced one persisted change and one visible conflict.
* A statute-of-limitations requirement at revision one required the tenant legal-assistant role. A nonqualifying administrator received 403. The eligible employee used Confirm and the control cleared. SQL showed one confirmation for the required role. This does not certify every date policy combination.
* A blocked case read was observed in the lab before revocation. Revocation returned 204 and session validation returned 401 with the login screen restored. In a separate pending read, logout and sign-in to the other firm showed its dashboard without the earlier case. These checks exercised pending reads, not every mutation ordering.

## Presentation and scale

Windows JavaFX ran with loopback-only networking, no SQL driver or application.properties and zero prohibited connection attempts. The paired captures use the archived 4365ef81 controller and FXML hydrated with the same API projection as the current renderer in the shared shell. This isolates presentation differences. It does not independently run the legacy SQL loader. API-only controls limit unavailable operations, Tasks uses 32-row pages and the Updates rail is hidden on that tab.

| View | Archived renderer | Current |
|---|---|---|
| overview LIGHT | [legacy](../previews/p4c-legacy-overview-LIGHT.png) | [API](../previews/p4c-api-overview-LIGHT.png) |
| overview DARK | [legacy](../previews/p4c-legacy-overview-DARK.png) | [API](../previews/p4c-api-overview-DARK.png) |
| tasks LIGHT | [legacy](../previews/p4c-legacy-tasks-LIGHT.png) | [API](../previews/p4c-api-tasks-LIGHT.png) |
| tasks DARK | [legacy](../previews/p4c-legacy-tasks-DARK.png) | [API](../previews/p4c-api-tasks-DARK.png) |

Direct fixture comparisons matched case name, number, description, practice ID and label, non-engagement flag, intake ID, status history IDs, team and party IDs, one primary attorney and assistant, intake, injury and limitations date types and starts, update IDs and note text, primary link count, task totals, completion counts and activity count. Still require independent legacy projection comparison for multiple simultaneous primaries, complete summaries, indicators, link targets and formatting before staging.

Team, dates, history, parties, statuses and practice area section reads returned 200. On 1,510 dates, offsets 0 and 40 returned 40 each with more available, and 1,480 returned 30 with no next page. Browse exposes paged read-only summaries. Boundary checks do not demonstrate interactive traversal of every collection or snapshot consistency under concurrent changes.

## Regression evidence

Focused 105, affected 348 and critical 294 passed in separate Maven selections. P0 passed 15 tests, SQL OUTPUT passed seven with 74 sites checked, confinement passed six and deployment binding passed five. Disposable P4B SQL checks rejected 15 malformed definitions and passed three receipt checks. Static trace recorded 69 roots, 108 routes, 992 rows and 290 desktop entry rows with nine compiler resolution diagnostics. These counts cannot certify runtime coverage.

The expanded baseline had 14 failures in 321 tests on both the original draft and 4365ef81. Six now pass in targeted runs. CaseCardFactoryTortNoticeTest and CasesPhase3AStylingContractTest cover semantic presentation keys and restored deadline state. Two CaseTeamCardStylesTest expectations now follow theme tokens and opacity. CaseIntakeTakenByHeaderTest selects the actual metadata flow and six-pixel spacing. CaseDateCardPresentationTest covers the restored 12 percent date wash.

A separate six-class rerun still failed eight of 26 tests. CaseDateAssociatedCaseDataPathContractTest, CaseDatesPhase2CArchitectureTest and CaseDateTypeManagementContractTest each fail one legacy editor, section or configuration contract. CaseLinkSharesPhase535VisualIntegrationTest fails one and CaseLinkSharesPhase536VisualDefectsTest fails three link sharing checks around navigation, dialogs and style resets. CasesToolbarCssRuntimeTest times out after 20 seconds in the full Cases list. Those screens are outside the migrated overview paths. Keep them open for their respective migrations. No full-suite green result is claimed.
