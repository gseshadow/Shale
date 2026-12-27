# P4J employee management

Base 0d8b46e7 includes PR #2056. The authenticated desktop uses the existing
Team cards, employee profile, schedule, task actions, user management dialog
and role management dialog. This adds 24 employee handlers under
`/api/workspace/directory/employees`. The original constructors remain for
legacy callers and tests. No API operation falls back to those constructors.
See [role architecture](../../architecture/firm-wide-roles.md).

## Disposable verification

Only the local revision-2 ShaleDev_P4CDev fixture was used. Run
`./docs/credential-review/p4j-test.ps1` from the root with the restricted
lab API on loopback 8080, Cedar users 13 and 15 and Lumen user 14. Apply
the procedure to this throwaway fixture first. The script creates a random
synthetic user and role, then removes the user. Discard the fixture after
testing. Do not run against persistent data.

* Restricted API access returned the Team, detail, case and task projections,
  role history and admin management bundle. Non-admin management and edit
  attempts received 403. Cross-tenant details received 404 both ways.
* Repeating a creation returned the original receipt. Changing its payload
  returned 409. A profile and custom assignment committed together. Stale user
  and assignment versions returned 409. An invalid desired role after a field
  change rolled back, leaving the accepted name and exactly one UPDATE audit.
  Disabling a signed-in test account denied its existing session. Reactivation
  and removal were verified with fresh management reads.
* Windows JavaFX ran with the JDBC driver excluded and a socket guard allowing
  only loopback port 8080. The non-admin Light run loaded nine cards, opened a
  card, hid editing on a different employee, allowed self-editing and hid both
  management launchers. The Dark administrator used Settings to create a role,
  filter the employee table, edit a disposable employee and confirm deactivation.
  Independent database reads verified the role, name and disabled state.
* With the user editor open, a second authenticated session committed a new
  name and the local API was stopped and restarted. The draft remained visible.
  Submitting it left the winning name and exactly one update audit. The socket
  guard recorded zero prohibited connections. The control probes were local
  acceptance instrumentation, separate from the committed API test.
* Repeated with a fresh employee and no concurrent writer. The draft survived
  shutdown and restart of the API, then saved after reconnection. A database
  check found the intended value with one update audit row.
* The restricted fixture returned 1 for procedure execution and 0 for hash
  reads. No privilege was added to read the hash.

## Operations and limits

Follow the [consolidated register](p4c.md). The restricted lab identity had
SQL error 230 on direct INSERT due to the existing hash read denial.
The new procedure uses same-owner chaining without granting hash reads.
Apply as an authorized operator, never as the desktop. Read-only verification
under the restricted runtime must return 1 and 0 respectively.

```sql
SELECT HAS_PERMS_BY_NAME('dbo.WriteEmployeeCredentialV1','OBJECT','EXECUTE') AS CanExecute,
       HAS_PERMS_BY_NAME('dbo.Users','OBJECT','SELECT','password_hash','COLUMN') AS CanReadHash;
```

For rollback withdraw the new desktop first, drain in-flight requests and
restore the previous API. Revoke execution only when no deployed caller needs
this procedure. Preserve accounts, audit rows, assignments and request receipts.
Binary rollback cannot reverse administrative actions or restore revoked sessions.

Retry the unchanged command in the same open workspace after transport
uncertainty. Pending keys are in memory. After restart verify the committed
state with a fresh read before resubmitting. Employee lists and profile
projections keep legacy collection sizes. Exercise large firms and macOS at
staging. Password reset was not exercised against an account. No credential
rotation, production access or deployment occurred.

## Regression evidence

Focused employee, role and directory contracts passed 57 tests. The base-to-head
selector ran 99 affected tests. The Maven critical suite passed 294. These
counts overlap. The additional lifecycle contract examines the first reset
overload. It initially inspected the forwarding method. The transaction body
now precedes that overload, with no change to reset behavior or test assertions.
P0 passed 15 tests. SQL OUTPUT passed seven tests and reported zero findings
across 74 sites. The inventory lists 272 routes including 24 employee routes.
The static tracer still reports nine unresolved references. Its inventory
includes retained legacy paths and does not establish runtime SQL use.

Additional checks passed 17 data tests, 26 of 27 UI tests and all four
ApiSessionTest tests (run via Maven test with reactor dependencies).
The UI failure is UserWindowsPhase8IPresentationContractTest line 64. It
expects literal ControlStyles.setInvalid(email text in UserManagementPane.
Compiling and invoking the three original test methods against git archive
0d8b46e7 reproduced the identical line 64 failure with the other two passing.
Track this separately with the legacy email validation presentation. No
assertion was changed. The focused, affected and critical totals above are
from 5666a830 before the source-only reset overload reordering.

Recommend integration staging after procedure and runtime verification.
Keep password reset, macOS and larger-firm rehearsal on the staging checklist.
