# Participant acceptance for PR 2037

## Scope and integration

This was an application acceptance run on synthetic records. No customer records, production endpoints or production migrations were used. The approved visual direction is unchanged.

The feature base is 4e285892. The integration tip was d824f0a9. PRs 2039 and 2040 corrected SQL Server trigger compatibility in session revocation and firm role writes. Their changed paths had no overlap with the feature. For the combined run the exact integration delta was applied in a detached acceptance worktree. The feature fixes were carried back separately without a branch merge, a rebase or changes to authentication or MCP. The integrated SQL OUTPUT checker reported 73 sites and zero findings. None of the participant write targets had an incompatible enabled trigger in this schema. Recheck against the deployment trigger inventory.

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

## Remaining review gates

- On a sanctioned restored production-like copy, validate grants, policies, triggers, catalog key collisions and actual duplicate or conflicting primary records. Decide canonical association IDs with the data owner. Rehearse backup restoration, measure locking and reconcile counts before any production change.
- Verify release-environment identity, real-time invalidation between independent desktops and packaged-client keyboard and accessibility behavior. Local development substitutes intentionally isolate external integrations. Keep the PR draft pending review.
