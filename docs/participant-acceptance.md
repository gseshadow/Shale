# Participant acceptance for PR 2037

> Release hold. The [compatibility assessment and cutover runbook](../docs/participant-release.md) supersedes earlier sequencing and readiness guidance.

## Integration reconciliation after approval

Merge commit 4e3d2ec2 preserves the feature history at 0ec3f3cc and the complete codex/latest history through d824f0a9. There were no conflicts. The previous detached integration rehearsal below is historical. The review target is still codex/latest and the PR remains draft.

### Database and trigger compatibility

The 50 enabled trigger entries in ShaleDev_Participants matched the checked-in snapshot after migration. The [updated SQL inventory](../build/sql-output/inventory.md) covers 73 sites with zero flagged incompatibilities. All seven checker tests passed. The PR 2039 session revocation and PR 2040 role assignment implementations are unchanged from d824f0a9. Both targeted SQL Server suites ran seven JDBC tests apiece, with the fixture database, login and private state redirected to the dedicated lab in temporary test copies. The session cascade SQL fixture also passed. Five separate RememberedSessionSqlTest cases were skipped. They require a disposable SQL instance at loopback port 14439 with its own administrator credential and create databases. No credentials or services from another lab were used.

After a copy-only backup, all seven scripts ran again against the existing synthetic schema. Preflight found the same two ambiguous rows. Both tenant scripts ran in rollback and apply modes. No new assignments or conversions were needed. All three participant JDBC modes passed, including simultaneous restores and rollback of primary and external writes after forced audit failures. The test runner now isolates compiled test classes so old scratch DAO classes cannot shadow the merged Maven build.

The backup passed checksum verification and an actual restore with separate file paths into ShaleDev_Participants_Restore2037. DBCC CHECKDB returned no errors. Both copies had 26 history rows at restore time. The local recovery copy and backup were retained. This does not measure production-scale recovery time.

### Packaged client and accessibility

Built a local Windows jpackage app-image with a bundled JDK 21 runtime, application JARs and the development-only launcher and loopback substitutes. No installer was signed, installed or published. Packaged origin validation correctly rejected HTTP. Both packaged clients subsequently signed in to the isolated HTTPS API on 127.0.0.1 port 18037 with a short-lived local certificate and a process-specific trust store. No machine trust changes. The generated test certificate expires after three days.

The employee opened the synthetic case and Parties tab. JavaFX key events activated Add Party with Space, moved focus from search to the filter with Tab, opened the existing assignment, selected a filtered role with Enter and invoked discard confirmation with Escape. Space discarded the staged change. The editor now exposes explicit accessible names for search, notes, role search, individual result actions and role-specific overrides. Verified the focused search and result roles and names. The approved geometry, colors and control arrangement are unchanged. This is programmatic keyboard testing, without a physical screen reader.

An independent admin desktop revoked the employee session through Settings. The employee saw the revocation prompt and returned to sign-in while the admin remained signed in. The PR 2038 loopback transport carries session invalidations only. Cross-desktop party updates via the deployed live event service remain unverified. Both local clients and API were stopped.

### Regression evidence

Final scoped Maven runs passed 130 focused, 463 affected and 291 critical tests, plus three isolated MCP boot tests and the JavaFX visual test. Counts overlap. Two broader discovery runs also found three failures reproduced independently on a clean d824f0a9 worktree. CaseOverviewConfigurationContractTest line 31 expects a source fragment for date mappings. CaseTeamCardStylesTest lines 10 and 17 expect an older gradient opacity and surface treatment. The compared implementations and tests are unchanged from the integration base. No visual or date behavior was modified to satisfy those assertions.

### Before release

- Rehearse on a sanctioned, representative restored copy. Compare grants and actual enabled trigger events, adjudicate conflicting identities and role keys, and measure migration locking and recovery time at the target scale.
- Validate live party change propagation using an authorized nonproduction deployment with the intended event transport. Verify release signing, installation and assistive technology behavior on the supported Windows configuration.

## Earlier acceptance run

This was an application acceptance run on synthetic records. No customer records, production endpoints or production migrations were used. The approved visual direction is unchanged.

The original feature base was 4e285892. The integration tip was d824f0a9. PRs 2039 and 2040 corrected SQL Server trigger compatibility in session revocation and firm role writes. Their changed paths had no overlap with the feature. For the combined run the exact integration delta was applied in a detached acceptance worktree. The feature fixes were carried back separately without a branch merge, a rebase or changes to authentication or MCP. The integrated SQL OUTPUT checker reported 73 sites and zero findings. None of the participant write targets had an incompatible enabled trigger in this schema. Recheck against the deployment trigger inventory.

## Isolation and fixtures

Reviewed PR 2038 and docs/local-development.md at 82de364a in the separate tooling checkout. Used SQLPackage schema-only extraction from local ShaleDev over shared memory. Excluded users, logins, role memberships and permissions from the generated deployment. Reviewed the target and created ShaleDev_Participants on PC-000 SQLEXPRESS. The starting schema had 144 tables and 219 procedures. No shared database writes.

The isolated checkout is C:\ShaleDev\acceptance-2037. Its generated target/lab contains the private launcher copy, synthetic credentials, separate profiles, class snapshot and migration runner. Leave it outside source control. The launcher pins the new database, dedicated SQL logins, encrypted TCP loopback on 51433 and local API on 18037. It clears inherited application settings, uses the existing dev TLS and live-update substitutes, and denies external network access. The local Spring profile uses generated secrets. Do not run the shared workspace launcher against the acceptance database. Stop only the isolated launcher. Its desktop and API were stopped after verification.

Both the application and runtime JDBC identities passed the local probe. Seeded cedar and lumen with twelve users across admin, attorney, assistant and employee profiles. The synthetic roles for cedar mapped the existing legacy IDs 4, 7 and 11. Included an unrelated chart reviewer assignment, a roleless member, a represented primary contact with notes, and two conflicting legacy associations in lumen. The schema-only copy initially lacked date presentation defaults. Added local case card and Overview intake selections so the application could resolve them.

## Migration observations

Use the sequence in [the cutover guide](../architecture/participant-migration.md). Both tenants ran preflight first. Team history, catalog, association and audit schema steps succeeded with the original policies enabled. Ran both tenant data scripts with rollback first. Verified zero assignment children and both initial team role links remained. Cedar planned three team links and one external conversion. Lumen reported both duplicate rows and planned no conversion. Apply matched the plan. Repeating all four schema steps and both tenant data steps created no more links or conversions. The two exceptions remained unconverted. The catalog contained 33 roles including legacy entries and four affiliations before test customization.

The restricted runtime initially needed small additive grants for the new objects. These were the local grants, subject to deployment identity review.

    GRANT SELECT ON dbo.ActiveCaseUsers TO shale_runtime_role
    GRANT SELECT ON dbo.ActiveCaseParties TO shale_runtime_role
    GRANT SELECT ON dbo.EffectiveCasePartyRoles TO shale_runtime_role
    GRANT SELECT, INSERT, UPDATE ON dbo.CasePartyAssignments TO shale_runtime_role
    GRANT INSERT ON dbo.CasePartyHistory TO shale_runtime_role

After desktop and JDBC activity all 29 policies were enabled. No disabled or untrusted foreign keys or checks, disabled triggers, orphan assignments or duplicate managed active identities were found. Confirmed prior snapshots, lifecycle events and role/catalog audit rows. Runtime sessions inspected on this instance used only the acceptance database. Legacy unknowns require explicit resolution before cutover.

## Reusable service checks

Run only in this initialized worktree with its PR 2038 classes and private state. The JDBC test requires the fixture case numbers, fixed synthetic identities and restricted SQL runtime. It mutates synthetic assignments and adds catalog entries. Close the isolated application before injecting a failure. The rollback mode creates a temporary fault trigger in this database and removes it in a finally block.

    pwsh -NoProfile -File build/test-participants.ps1 -Mode lifecycle
    pwsh -NoProfile -File build/test-participants.ps1 -Mode race
    pwsh -NoProfile -File build/test-participants.ps1 -Mode rollback

All passed through CaseServiceAdapter and production DAOs. Covered both primary responsibilities, prior-role retention, stale changes, protected and roleless membership, internal removal and restoration with the same identity and assignments, tenant denial, non-admin catalog rejection, custom role and affiliation creation, default inheritance, explicit override, notes, inactive role retention and soft restoration. Two concurrent edits and two simultaneous additions each admitted one writer. Repeat runs exercised competing restores. Injected audit failures rolled back both external removal and attorney reassignment, including team versions and role links.

## Desktop and regression evidence

Launched MainApp through the isolated wrapper and signed in to the local API. JavaFX controls were driven on the live application thread with persisted SQL data. This was separate from the earlier screenshot harness. Exercised team search, role filtering, Save & Add Another, existing-contact search, a second Witness role with Neutral override, notes, both quick-create dialogs, organization type and Law Firm assignment, cancellation and reselection, a roleless contact, removal and restoration, role grouping, filtering to one distinct person, Settings creation of a role and affiliation, assistant and attorney reassignment, and Overview refresh. After reopening with remembered login the saved data and badges were present. Switched themes and requested 1024 × 730 and 1480 × 900 windows. This verifies the control paths, without a new visual approval or a native keyboard accessibility review.

A live rebuild briefly made a quick-create class unavailable. Repeated from a fixed class snapshot and verified both quick-create paths. The real schema also exposed a short legacy Side column constrained to three values. Managed custom values now retain their foreign key and project NULL in that column. Removed a redundant Add Party action and corrected the roleless Overview label. Verified both after reopening.

Offline Maven on the combined tree passed 460 selector-chosen tests and 291 critical tests. The three MCP boot cases passed in a separate environment without the inherited variable. Other suites used a generated test secret. The last focused run passed 188 tests including both new defect checks. Counts overlap. No new failures required a fresh unrelated baseline. See [existing baseline evidence](participant-baseline.md) for the base-only intake and environment findings.
