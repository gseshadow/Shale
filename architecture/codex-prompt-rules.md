# Codex Prompt Rules

## Permanent requirement for persistent application data

Every new feature involving persistent application data must address all three layers. Reuse existing implementations wherever possible and document the contract and verification for each layer in the change.

1. **Database.** Define storage, queries, transactions, concurrency and data integrity. Preserve tenant policies and enforce constraints at the storage boundary.
2. **API.** Authenticate requests, derive actor and tenant from the authenticated context, enforce authorization, tenant isolation, validation and business rules server-side, and audit sensitive reads and meaningful changes. Preserve required API compatibility.
3. **Client.** Desktop, web and mobile interfaces perform persistent operations through authenticated APIs. Client controls may reflect permissions but cannot grant them.

Never introduce direct application database connectivity, database credentials or a SQL fallback in any desktop, web or mobile client. Database credentials belong exclusively in authorized server infrastructure. Existing legacy paths are migration obligations and are never precedent for new work. A layer that needs no change still requires review of its existing contract.


## Purpose

This file is the primary entry point for all Codex work in the Shale project.

Before making any code changes, consult this document first. Use it to determine which architecture documents, runbooks, migration guides, and project documentation are relevant to the task.

This document is the authoritative entry point for project knowledge.

> **Tests are implementation work.** Every requested behavioral change requires inspection of related tests. Update tests whose expectations have intentionally been superseded, add coverage for the new contract, and fix production code when a test reveals a genuine regression. Do not consider the task complete until the relevant tests pass.

---


## GitHub automation policy

Automated testing in GitHub Actions is disabled by explicit project-owner decision. GitHub workflows must not run Maven tests, Python selector tests, static FXML/CSS validators, JavaFX visual tests, critical or affected suites, full suites, or test-report collection. Compilation and relevant test execution are local developer/Codex responsibilities. Releases and pull requests are not blocked by GitHub test workflows. `mvn test`, focused Maven commands, `mvn -Pall-tests test`, `mvn -Pui-visual test`, and `build/test-selection/` remain optional local tools where relevant. Do not replace the removed workflows with a no-op or external test gate.

## Required Workflow

Before making changes:

1. Read this file.
2. Identify the feature area being modified.
3. Read any relevant documents in both:

   * `architecture/`
   * `docs/`
4. Inspect existing implementations before creating new ones.
5. Reuse existing patterns and components whenever possible.
6. Verify assumptions against the codebase and database schema.
7. Run compile/tests appropriate to the change.
8. Summarize:

   * Files changed
   * Reason for change
   * Risks or follow-up work

### Mandatory test-impact workflow

#### Before implementation

1. Read this primary rules document completely and read every architecture or docs file to which it routes the task.
2. Identify the production symbols and contracts being changed.
3. Perform a **pre-edit test-impact search** for every test that references the affected symbols, fields, constructors, SQL fragments, binding counts, selectors, FXML IDs, or previous behavior.
4. Create a test-impact inventory before editing production code. Adding new tests is not a substitute for reviewing and updating existing tests.

#### During implementation

1. Update production code and its existing tests together. Existing obsolete tests must be updated when the authoritative behavior intentionally supersedes them.
2. Treat every constructor, record, DTO, command, SQL-field, placeholder-count, prepared-statement binding, selector, or FXML change as requiring a repository-wide search.
3. Inspect neighboring tests for duplicated stale expectations, not only the first reported failure.
4. Distinguish obsolete expectations from genuine regressions. Never restore retired behavior solely to satisfy an obsolete test, and never weaken assertions merely to produce a green build.

#### Before completion: changed-file-to-test review

1. Review `git diff --name-only` and map each changed production file to its affected tests.
2. Search again for old field lists, constructors, method names, SQL fragments, and obsolete expectations.
3. Inspect the production and test diff, then run `python build/test-selection/select_tests.py --base <base> --head HEAD`.
4. Run directly modified tests first, then the selector's affected-area suite, then the local critical default with `mvn test`.
5. Request or run `mvn -Pall-tests test` only when the selector recommends it informationally for a cross-cutting/unknown change or the user explicitly requests it. Its result never replaces the relevant focused local checks.
6. Add or update tests only in affected areas. Never enable every historical test merely because tests are implementation work.
7. Explain why every selected test area is relevant to the changed production or test contract.

> **Relevance, not historical existence, determines routine test execution.**
8. Run Git diff checks and report the exact test and check commands executed with their results.

#### Blocked or unexecuted tests

1. A dependency or environment failure does not excuse test-impact inspection. If tests cannot execute, inspect and update every related test statically.
2. Clearly state that the implementation remains unverified. Never claim success for an unexecuted test or describe a newly written test as passing when it was not run.
3. Do not report the task complete when required verification did not execute.

### Tests must protect contracts, not framework internals

1. Ordinary visual corrections (CSS colors, backgrounds, borders, radius, padding, spacing, typography, and semantic style classes) normally require visual inspection plus static CSS/resource validation—not a new rendered-geometry regression test.
2. FXML presentation changes may verify resource loading, controller IDs, required nodes, and event-handler wiring. Do not turn them into rendered dimension or JavaFX skin contracts.
3. Do not reproduce JavaFX skin sizing algorithms in tests. Release-blocking tests must not depend on internal skin-node selectors such as `.scroll-bar`, viewport arithmetic, popup containment, scene timing, text measurement, or post-layout clipping calculations.
4. Tests primarily dependent on exact pixels, skin nodes, internal selectors, scrollbars, popup/window positioning, platform text metrics, or padding-derived rendered geometry belong only in the advisory `mvn -Pui-visual test` profile.
5. Exact values may be asserted in blocking tests only when they are intentional Shale design tokens or declared resource properties; do not infer a blocking geometry contract from the rendered result.
6. Never add or loosen a rendered-geometry test merely to make an ordinary styling fix pass. Delete obsolete framework-calculation tests rather than preserving superseded source structure.

### Review the complete failing test

1. Before changing a failed test, inspect every assertion in the method and inspect neighboring tests for related assumptions.
2. Do not patch only the first failing assertion when the method contains related geometry or implementation-detail assumptions.
3. If successive failures expose different assertions in the same method, stop incremental patching and reassess the entire testing model against the supported contract.

### Unverified runtime changes

1. If Codex cannot execute the focused test because of Maven, network, dependency, JavaFX, or environment failure, it must not claim the task is complete.
2. When runtime verification is unavailable, avoid inventing new rendered-geometry calculations. Keep unverified changes minimal and explicitly identify the exact local command a developer must run.
3. A compile error introduced during test refactoring is unacceptable. Perform every available static check and inspect all references before handing off an unverified change.

### Required verification sequence

For a behavioral change:

1. Run focused affected tests.
2. Run the repository selector's affected-area module and dependency suite.
3. Run the local critical reactor with `mvn test`.
4. Run `mvn -Pall-tests test` only as non-blocking information for selector escalation/cross-cutting changes, or on explicit user direction.
5. Do not treat the release script as the first validation of the critical suite.

Use the established cross-module Maven form where necessary:

```bash
mvn -pl <module> -am -Dtest=<TestClass> \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

### Local test quality

Every test treated as a local completion requirement must:

1. State the user-visible, business, security, data-integrity, or architectural regression it prevents.
2. Be deterministic in its supported environment.
3. Have an actionable failure message.
4. Avoid coupling unrelated contracts into one large test method.

---

## Test Maintenance Is Part of Every Change

For every implementation or behavioral change:

1. Identify and inspect tests related to the classes, controls, workflows, commands, service ports, database objects, migrations, and behavior being changed. Include relevant unit, integration, migration-contract, UI-contract, semantic-control, and regression tests.
2. Evaluate test failures against the newly requested behavior:
   * If a test still represents the intended contract, fix the production regression.
   * If the requested change intentionally supersedes the old behavior, update the outdated test.
3. Update outdated tests in the same task:
   * Do not preserve obsolete production behavior solely to satisfy an old test.
   * Do not weaken tests merely to make the build pass.
   * Replace obsolete assertions, fixtures, selectors, or workflow assumptions with assertions that verify the new authoritative behavior.
4. Add or extend regression coverage for newly introduced behavior where appropriate.
5. Inspect neighboring and related tests for duplicated stale assumptions rather than stopping after the first test failure.
6. Run focused tests during implementation, the repository selector, the affected-area suite, and the critical suite before completion. Use the full-suite profile only when selection escalates or explicit direction requires it.

An implementation task is not complete until:

* The requested behavior is implemented.
* Related tests have been reviewed.
* Obsolete expectations have been updated.
* New behavior has appropriate regression coverage.
* Genuine regressions have been fixed.
* The relevant tests pass.

---

## Documentation Hierarchy

Documentation should be consulted in this order:

1. `architecture/codex-prompt-rules.md`
2. Relevant files in `architecture/`
3. Relevant files in `docs/`
4. Existing source code

When architecture documents and assumptions conflict:

* Architecture documents take precedence.
* Verified source code behavior takes precedence over assumptions.

---

## Documentation Review Requirements

Before implementing any feature:

Identify and review all documentation relevant to the area being modified.

Examples:

### Database Changes

Review:

* `architecture/database-schema.md`
* `architecture/tenancy-and-rls.md`

### UI Changes

Review:

* `architecture/development-rules.md`
* `architecture/design-system.md`

### Live Updates

Review:

* `architecture/live-update-architecture.md`

### System Architecture

Review:

* `architecture/system-overview.md`

### Web/API Work

Review all relevant web migration and deployment documentation under:

* `docs/`

Including (when applicable):

* `web-api-step-2.md`
* `web-api-step-3.md`
* `web-api-readiness.md`
* `azure-app-service-deployment.md`
* Any newer web migration documents
* Any deployment runbooks relevant to the task

### Release / Packaging Work

Review:

* Release checklists
* Packaging guides
* Deployment runbooks
* Platform-specific build documentation

under:

* `docs/`

Do not begin implementation until relevant documentation has been reviewed.

---

## Architecture Documents

### Database Work

Read:

* `architecture/database-schema.md`
* `architecture/tenancy-and-rls.md`

Required:

* Do not guess table names.
* Do not guess column names.
* Do not guess role ids.
* Verify schema before writing SQL.
* Preserve tenant filtering.
* Preserve soft-delete filtering.
* Preserve existing DAO patterns.

---

### UI Work

Read:

* `architecture/development-rules.md`
* `architecture/design-system.md`

This applies to tasks that change JavaFX UI, React UI, CSS, FXML, shared components, dialogs, cards, buttons, styling, layout, or design.

Required:

* Reuse existing card components.
* Reuse existing card factories.
* Reuse existing navigation patterns.
* Reuse existing dialogs and controls when practical.
* Follow existing controller/service patterns.
* Preserve the Shale design system and visual identity.

Do not create duplicate implementations when an existing component already solves the problem.

#### Required JavaFX semantic controls

Before adding or changing an ordinary JavaFX action, read the **Unified JavaFX controls** section of
`architecture/design-system.md`. Construct programmatic buttons with
`ActionButtonFactory.semantic(text, handler, ControlStyles.Purpose, ControlStyles.Size)` or call
`ControlStyles.apply(...)` on an FXML-injected `Button`/`ToggleButton` in `initialize()`, after injection.
The supported purposes are `PRIMARY`, `SECONDARY`, `GHOST`, `DANGER`, and `NAVIGATION`; the supported
sizes are `STANDARD` and `SMALL`. Do not spell their CSS classes in controllers.

For selectors, the general-purpose API is the ordinary DTO-typed JavaFX `ComboBox<T>` or `ChoiceBox<T>`
opted into the shared shell with `ControlStyles.formControl(...)`. Use `ColorCodedComboBox<T>` for
database lookup DTOs with authoritative colors, and `UserSelector<T>` (or `UserSelectionField<T>` when
the compact picker shell is required) for user DTOs. Do not replace DTOs with rendered strings, copy
cell factories, or add local/broad `.combo-box` styling. Extend a shared component with a narrowly
scoped reusable capability when these APIs cannot express the interaction.

---

### Live Updates / Notifications

Read:

* `architecture/live-update-architecture.md`

Required:

* Preserve tenant isolation.
* Preserve PubSub group routing.
* Do not bypass the dispatcher architecture.
* Follow existing notification patterns.

---

### System-Level Changes

Read:

* `architecture/system-overview.md`

Required:

* Respect module boundaries.
* Preserve service-port architecture.
* Avoid coupling UI directly to persistence.
* Preserve established modular boundaries.

---

## Database Safety Rules

SQL verification output must not use SQL Server keywords or `SET`-option names as bare column aliases.
In particular, never write bare `RowCount`. Prefer a descriptive non-keyword alias such as
`MatchingCount`, `FindingCount`, or `AuditRowCount`. If a keyword is unavoidable, delimit it with
brackets, though a descriptive alias is preferred. Verification result columns must clearly
distinguish informational counts from failure/finding counts.

Before modifying SQL:

1. Verify all referenced columns exist.
2. Verify all referenced tables exist.
3. Verify joins match existing patterns.
4. Verify role values from documented role mappings.
5. Verify status mappings before use.
6. Prefer existing queries and DTO mappings when possible.

If a field cannot be verified:

* Do not invent a column name.
* Do not assume a relationship.
* Verify from the schema or existing code first.

---

## Debugging Rules

When a reported fix does not appear to work:

Do not immediately make additional assumptions.

Instead:

1. Identify the exact code path being executed.
2. Verify the modified component is the component actually displayed.
3. Trace data through:

   * Database
   * DAO
   * DTO
   * ViewModel
   * Service
   * UI Binding
4. Confirm the final displayed control receives the expected data.
5. Use logging to prove the failure point when necessary.

Examples:

* UI changes that compile but do not appear.
* Grid columns that remain blank.
* Filters that do not affect displayed results.
* Notification updates that do not appear.
* Layout changes that have no visible effect.

---

## Layout Rules

When fixing sizing or layout issues:

Do not inspect only the target control.

Inspect the entire parent hierarchy:

* BorderPane
* VBox
* HBox
* AnchorPane
* ScrollPane
* TableView
* ListView

Verify:

* VGrow/HGrow settings
* Anchor constraints
* Preferred sizes
* Maximum sizes
* Parent container behavior

A layout fix is not complete until the visible UI behaves correctly.

---

## Reuse First

Before creating:

* New card
* New dialog
* New navigation flow
* New service
* New DAO
* New DTO
* New notification type
* New UI component

Search for an existing implementation that can be reused or extended.

Reuse is preferred over replacement.

---

## Shale-Specific Rules

### Cases

Use existing case navigation patterns.

Double-clicking, card clicks, mini-card clicks, and case-opening behavior should reuse existing navigation infrastructure.

### Cards

Shale already has card and mini-card implementations.

When asked to add a card or mini-card:

* Reuse existing card factories when possible.
* Match existing card behavior and styling.
* Do not create parallel card systems.

### Multi-Tenancy

Tenant isolation is mandatory.

Never:

* Bypass RLS intentionally.
* Remove tenant filters.
* Cross tenant boundaries.
* Open runtime connections without proper tenant initialization.

---

## Web Application Rules

For all web application work:

* Reuse existing API contracts whenever possible.
* Do not duplicate business logic already implemented in shared services.
* Keep authentication aligned with the bearer-token architecture.
* Follow existing API response patterns.
* Review migration documentation before introducing new APIs.
* Prefer extending existing endpoints over creating redundant endpoints.

---

## Definition of Done

A task is not complete because it compiles.

A task is complete when:

1. Code compiles.
2. Related tests have been reviewed and maintained, and the relevant tests pass.
3. Relevant documentation was reviewed.
4. The visible UI behaves correctly.
5. The actual user-reported issue is resolved.
6. No existing functionality is broken.
7. Architecture rules remain satisfied.

## Service/gateway, test portability, and audit-review rules

When adding service-port or gateway methods, add explicit production delegation and a regression test proving the production adapter/gateway reaches the intended DAO method. Interface defaults must not mimic legitimate empty results or successful no-op mutations; unsupported defaults should throw an actionable `UnsupportedOperationException`.

Tests that inspect source or FXML must be resilient to LF and CRLF line endings and harmless formatting changes. Prefer behavioral tests, XML parsing, reflection, or brace-depth method extraction over exact multiline string blocks, indentation, tabs, or neighboring-method assumptions.

Every new feature, material domain change, and administrative/settings mutation must establish audit-log compatibility during architecture and implementation review before completion. This review must identify sensitive reads/views and all meaningful domain or administrative mutations; map them to Shale's established PHI audit, PHI read audit, or entity-action audit framework; preserve tenant, actor, entity, parent, and case context where applicable; apply the established PHI/sensitive-value sanitization and metadata allowlist rules; add focused audit-event tests; and explicitly document any action intentionally not audited and why. Architecture documents must include this audit-compatibility review whenever they are created or materially reviewed. Do not mandate audit rows for every trivial UI interaction; focus on sensitive access and meaningful domain or administrative actions. If the established audit architecture cannot safely represent an action without leaking sensitive values or changing schema, document the exact gap and defer a scoped audit enhancement rather than creating timeline events or ad-hoc audit records. When a filtered unique index enforces one active selected row, replacement transactions must clear the old selected row and insert the replacement in the same transaction, and raw database constraint text must not be shown to ordinary users.


### Entity-action audit rules

For every mutation, inspect audit compatibility before coding. Identify the authoritative DAO/service seam that owns the business transaction, write entity-action audit events on the same SQL `Connection` before commit, and roll back the business mutation if the audit insert fails. Do not let UI code construct authoritative audit rows, do not audit after commit/asynchronously, and do not serialize sensitive payloads, DTOs, RowVer bytes, SQL, or exception text. Completion reports must state whether audit integration used the existing schema, required a migration, or was deferred for scoped architecture work.
