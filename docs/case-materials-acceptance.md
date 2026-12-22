# Case Materials manual acceptance

All boxes are pending. Use only an isolated full-stack environment with synthetic data. Record the commit, database version, anonymous fixture labels, tester, date and evidence for each section. Do not attach credentials or sensitive payloads.

## Setup and access

- [ ] Complete the [LocalDB rehearsal and deployment preflight](case-materials-deployment.md). Verify actual application grants, original predicate inventory and accepted deployment checks separately.
- [ ] Prepare two tenants, two cases in one tenant, an unauthorized actor, an administrator, a standard user and two simultaneous enrolled desktops. Check disabled or expired sessions fail closed.
- [ ] Test guessed UUID, material number, request ID, history and receipt routes across cases and tenants. Confirm no disclosure, mutation or tenant crossover after pooled connection reuse. Verify server-side Settings and inventory removal restrictions.

## Receipt, fulfillment and recovery

- [ ] Open Materials after Requests, create an independent digital PDF, an imaging CD and a box of originals. Check defaults, conditional controls, manual source, contact, organization, optional link, ranges and validation.
- [ ] Choose Add / Link to material then Add new material from both a request card and request detail. Check case, source, title, material type, date range, authenticated user and unchanged default. Edit the suggested title.
- [ ] Save & Add Another several times. Check request, source, receiver and shared dates persist, item-specific fields reset, and fulfillment returns to unchanged. A final choice must disable Add Another.
- [ ] Select partial then fulfilled. Check the effective system keys under renamed tenant labels, first and full receipt stamps, schedule, history, timeline and audit. Reject inactive fulfillment overrides and wrong-case or deleted targets. Different types must succeed. Cancelled, closed and fulfilled requests accept unchanged receipts only.
- [ ] Double-click, interrupt a response after commit and retry the same token. Confirm one material and one receipt event. Check a stale version returns a conflict and reload does not overwrite edits.
- [ ] Inject item, history, request change, timeline, PHI and entity audit failures on disposable fixtures. Verify the entire transaction rolls back. Check two clients racing to fulfill, edit and move.

## Navigation, storage and custody

- [ ] Verify counts exclude deleted items and support several materials per request. Open Linked Materials from Requests and link/unlink without leaving the tab. Confirm other case data never appears after rapid navigation or cancelling slow loads.
- [ ] Check search by title, source, UUID and material number. Combine status, type, medium and location filters. Verify empty, retry, recent-first, large result pagination and long descriptions.
- [ ] Create, edit, reorder and deactivate locations. Check duplicate active names, colors, classification, cross-tenant denial and historical display. Preserve unchanged inactive assignments without offering them as new choices.
- [ ] Move, check out, send to reviewer, receive back, return, release, destroy and correct with reason. Check overdue indicator, immutable identifiers, recipient, tracking, notes, before/after snapshots and correction references across more than 100 events.
- [ ] Verify removal is distinct from destruction. Confirm history survives removal. Confirm authorized read and mutation audits contain no raw sensitive values in unrestricted metadata or diagnostics.

## Usability and sign-off

- [ ] Exercise small windows, high DPI, keyboard focus, scrolling, long names, busy and disabled actions and footer buttons in both themes. Check no lost unsaved request edits on navigation.
- [ ] Verify unchanged Requests creation, editing, notes, follow-up, closure and status history. Check pre-existing inventory and old desktop compatibility restrictions.
- [ ] Record isolated SQL acceptance, full-stack manual acceptance, deployment authorization and postdeployment smoke results independently. Leave deferred features out of scope.

## Independent associations and slow networks

Use synthetic records and the updated API on an isolated system. Repeat in light and dark themes.

- [ ] Add an independent material. Later create requests of other types in open, completed, cancelled and custom states. Find each by title, party, status or date. Exclude deleted, cross-case and cross-tenant records.
- [ ] From a card and request detail choose Add / Link to material. Verify suggested fields. Change type, try an unavailable suggestion, switch requests and clear the selector. Save & Add Another must retain the actual selection. Verify unchanged status, completion date, follow-up and request type.
- [ ] Edit the independent item and link it while changing the title. Reopen to check preselection. Edit only notes, replace, then clear. Verify source, receipt, location, type and custody history remain intact. Test an older client omitting association.
- [ ] From Details use Link request, View request, Change request and Unlink request. Verify refreshed details, cards, both counts, linked windows and return paths without reopening Case View.
- [ ] From a completed request search existing materials by number. Include returned items. Filter to unlinked only. Cancel replacement then confirm. Reject duplicate selection. Verify one inventory row, no fulfillment change and correct link audits.
- [ ] Race a second editor and delete a target before save. Verify conflict or rejection without partial metadata. Inject audit failure on an isolated fixture and verify full rollback, including PHI entries. Confirm no false custody events.
- [ ] Delay services. Open Add, Edit, Details, request-side Add, existing item picker, change request and Move. Check one immediately visible shell, progress, Close, disabled or absent Save, responsive UI and stable placement. Repeat rapid clicks. Cancel, switch case and log out with reads outstanding. Check no stale callbacks or orphan windows.
- [ ] Fail one lookup, retry in place, and independently fail history. Confirm no automatic write retry on expired session or dropped response. Reconcile inventory before retrying an uncertain save.

## Desktop card refinement

Use synthetic records in Light and Dark, including a small window and high DPI.

- [ ] Open Materials and check long titles, permanent numbers, type and custody indicators, source, receiver initials, storage, overdue date and permission-aware actions. Check keyboard operation and non-admin permissions.
- [ ] Click Edit on linked and independent materials. Verify the title and Associated Request appear at the top. Link a different type or completed request, cancel a change, confirm another and explicitly unlink. Reopen after each save. Verify lookup failure or a stale version never clears a saved association.
- [ ] Check existing contact and organization mini cards in Add, Edit, Details and transfer or return workflows. Check free text and historical snapshots retain their original meaning.
- [ ] From a request card and its details open View Materials. Check Requests stays selected and the search, filters, scroll and request editor remain intact. Open a compact card with mouse or Enter. Close Details then Linked Materials and confirm focus returns in order.
- [ ] In Link existing material, search and filter, move with arrow keys, skip Already linked, clear selection, cancel and confirm reassignment. Check the previous and new counts, returned materials and selection contrast. Check empty inventory, no matches, no unlinked items and all-linked states.
- [ ] Add from Linked Materials, then unlink the last item in Details. Verify the linked window refreshes to an empty state. Delay and fail a load, retry, double-click, close while loading, change case and sign out. Check no duplicate, stale or orphaned windows.

## Responsive inventory and Case View

- [ ] Check both themes at default and increased Windows scaling. Resize across the column transition with long titles, sources, storage, missing associations and pale or saturated type colors. Verify all fields, two-line collapse, full expansion beyond 180 characters and Delete only for administrators.
- [ ] Open an associated request by keyboard and mouse. Close and verify Materials, filters, page and scroll position. Check unavailable and deleted records and switch cases during a slow read.
- [ ] Delay item reads and filter options independently. Refresh, retry failures and leave during loading. Check populated rows stay usable, progress clears and expansion survives option completion.
- [ ] Exercise picker selection, duplicate prevention, reassignment confirmation and linked detail return by keyboard.
- [ ] Resize through 1600, 1366, 1024 and 850 logical pixels where supported. Restore a late tab, switch cases and check tab height, active selection, focus, history order, current status, both chevrons, Home/End, arrow keys, horizontal trackpad and wheel handoff at limits.

- [ ] In both themes, confirm short Received From contact and organization cards hug their names and long names wrap on narrow cards. Check the associated request number, title and configured status against Requests. Delay or fail the status lookup and open the reference using click, Space and Enter.
- [ ] Check Linked Materials shows its parent once. Verify the picker still shows other request links and duplicate markers. Open a linked card and return to the same window.
