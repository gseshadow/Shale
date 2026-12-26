# Directory integration staging review

This supersedes the paging and search holds in [the follow-up](p4d-followup.md). The evidence below comes from disposable revision-2 ShaleDev on Windows. No production measurements or deployment.

## Consistency

Run [the traversal probe](p4d-pages-test.ps1) only in the dedicated lab with the LoadFixture batch, existing seeded relationships and two firms. Independent authenticated sessions serialize page read, successful mutation and next read. A third session verifies isolation. Relationship swaps without a migrated write use an isolated SQL transaction and restoration. The script compares ordered IDs with independent SQL, including the last page.

* Four complete 21-page contact traversals matched after insert, same-count first-to-last rename, replacement and removal with consecutive changes. A separate partial-to-exact surname change invalidated a ranked continuation. All 12 settled IDs matched an independent SQL ordering. The second firm saw zero LoadFixture contacts.
* Membership reassignment and relationship swaps invalidated stale pages. Settled order matched for 122 members, 1,624 related rows and 120 shared links.
* In JavaFX a second session moved the first match to the end while each filtered contact and organization view had 100 rows. Scrolling discarded the stale continuation and reloaded 100. The next scroll produced exactly the 112 SQL IDs in order for each view. No duplicate or omitted rows.
* The organization picker received a same-count rename before Next. The first page restarted and all six pages (20/20/20/20/20/12) matched SQL in sequence, with Next disabled at the end. Contact choices share the contacts endpoint. This run did not independently compare every picker or every ranked page visually. A change after a completed last page is detected on refresh or a new request, not by a permanent subscription to SQL.

## Local search timing

Each row used four HTTP search requests for pages 0, 1, 2 and 0. Times include transport. Payload is the range of response body bytes. JavaFX times are separate trials from activation through the next rendered contact card, including session checks. The batch added 2,005 contacts and 2,005 organizations.

| Term | First ms | Subsequent ms | Bytes | JavaFX ms |
|---|---:|---|---|---:|
| LoadFixture | 464 | 31/29/30 | 2328–2346 | 844 |
| Lo | 225 | 33/28/36 | 2346–2809 | 343 |
| a | 519 | 73/34/42 | 9309–10978 | 641 |
| Lake1 | 211 | 32/25/24 | 815–827 | 310 |
| BatchP4D | 142 | 27/26/27 | 805–811 | 294 |
| P4D | 175 | 27/32/33 | 811–2315 | 280 |

Each rapid edit sequence produced one full search, two session checks and no obsolete suggestion request. This measures debounce, not cancellation of a running SQL statement. No isolated database CPU or render-only timings. Sampled process working sets were approximately 278 MB for the API and 420/426 MB for the desktops. These are neither heap retention figures nor production capacity predictions.

The isolated legacy comparator used local fixture SQL separately from the driver-free API desktop. A replay test restored an additional organization after the prior baseline. Rerunning the legacy search on the same settled fixtures matched API IDs and order for all eleven queries across cases, contacts, organizations, users, tasks and calendar events.

## Window lifetime and safety

Two concurrent JavaFX processes each completed eight cycles alternating directories, opening search results, profiles, relationship dialogs and edit dialogs. Each sampled GC left only the shell showing. Weak references retained zero of 16 closed dialogs and zero of eight sampled page controls per process. One monitored worker remained per live shell and zero after logout. A further run after two cycles showed the open contact change from the original organization label to the temporary label and back after two independent API edits. The driver-free desktop sandbox reported zero blocked SQL attempts.

These are observable retention and refresh checks. They do not count every listener invocation or establish a long-duration memory ceiling. Disposal removes subscriptions, stops queued reloads and guards late UI delivery. The prior [session-switch and draft evidence](p4d-followup.md) remains applicable. Repeated server barrier tests covered disable-before (403, no mutation, audit or receipt), commit-before (200, one edit audit and receipt), revocation, logout, employee and tenant switches, and ten interrupted-response reconciliations.

## Verification and recommendation

96 focused, 304 affected and 294 critical Maven tests passed. Counts overlap across suites. P0 passed 15 tests, SQL OUTPUT passed seven and found zero violations at 74 sites. Receipt checks rejected 13 malformed directory contracts and 15 task contracts, with three task replay checks passing. Static inventory regenerated with 69 roots, 129 routes and nine unresolved compiler diagnostics. These counts do not demonstrate runtime coverage.

Recommend integration staging after [deployment prerequisites](p4c.md#p4d-directory-prerequisites). No remaining reproducible staging blocker in the tested scope. A database-wide commit revision can cause unnecessary restarts under sustained writes, including from other firms. Measure restart frequency, cold ranking latency, cache churn, SQL change tracking storage and cleanup, and test proxy affinity before production. Repeat lifecycle checks on macOS and under prolonged use. Existing limitations include uncertain saves across process termination and unmigrated Case Parties selector wiring. No approval for production rollout is implied.
