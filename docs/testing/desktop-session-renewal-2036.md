# PR 2036 Windows acceptance record

Windows local lab, 23 December 2026 UTC. Only synthetic ShaleDev accounts and
loopback services were used. SQL Express kept its triggers, RLS and audit paths.
The feature history and 4b22a325 were joined at 67170a16. Only pom.xml conflicted.
The integration POM and authentication assertion safeguards were retained.
SessionManagementService and UserDao match the integrated SQL corrections.

## Procedure and observations

Use the [Windows procedure](desktop-session-renewal-windows.md). The managed
launcher built the server and desktop from one source root. No session SQL adapter
was used. The isolated notification transport replaces hosted delivery. A private
JavaFX test observer in the local launcher exercised navigation, typed into the
case update composer, checked the same visible control and took synthetic scene
snapshots. It also held driver objects obtained from the desktop provider.
No test observer or accelerated setting is shipped.

- At 67170a16 the login form with remember enabled created a DPAPI file. Normal
  close preserved it. Reopening restored the employee without a prompt.
- After the 05:54:59 restore, the draft was entered at 05:55:05. Renewals at
  05:56:59 and 05:58:59 left the editor intact. SQL remained running when
  validation lost the API at 05:59:59. The window title indicated interruption.
  A brief launcher restart between polls did not restore desktop access.
  Renewals failed at 06:00:59, 06:01:59 and 06:02:59. At 06:03:08 the bearer
  was past its four-minute deadline, the draft remained visible, and no security
  dialog appeared. Automatic recovery at 06:04:59 cleared the interruption
  without another login or a change to the draft.
- An uncommitted insert into a connection-local temporary table, statement and
  result set were open before interruption. Cursor advance, execution, commit,
  auto-commit enablement and new acquisition failed during suspension. Rollback
  succeeded. The old lease stayed invalid after recovery and a new SELECT succeeded.
  Already dispatched driver calls may finish. No thread forcibly closed the connection.
- API checks confirmed 30 days at issuance, a four-minute bearer, unchanged
  session ID and absolute deadline across two rotations, stale bearer rejection,
  employee denial at the admin endpoint, cross-tenant denial, logout and rejection
  of revoked remembered credentials. A revoked bound token returned 401 with
  X-Shale-Session-State security-revoked and no-store on the personal list.
- Review found successful HTTP statuses with missing or malformed session lists
  could resume access. Commit 4eb778d3 requires a 200 and a nonempty list with
  usable session and user IDs. The endpoint caps history at 100 records, so a
  current-session flag on that page is not required.
- An HTTP policy denial interrupted logout in the virtual-thread observer run.
  Commit 322a9045 treats transport denial as temporary and permits local logout
  to finish. After a clean rebuild with a platform-thread observer, the login
  screen returned, DPAPI was removed and SQL recorded USER_LOGOUT. The denied
  transport case is covered separately by a synthetic HTTP test.
- On that rebuild, UserDao deactivation of the active Cedar employee at 06:10:49
  blocked password login. At 06:11:27 validation and restore both rejected the
  session. The desktop cleared its bearer and file, showed the session-ended
  dialog with the draft visible and returned to login after dismissal. Generic
  rejection does not identify an administrator. The fixture was reactivated.
- After another login and healthy poll, administrative revocation at 06:13:33
  stopped access by 06:13:35 through the local hint and authoritative check.
  The draft remained behind the dialog, DPAPI was removed and dismissal returned
  to login. The managed pair was stopped.

## Regression and limits

Final code at 322a9045 passed 59 focused, 305 affected and 294 critical Maven
tests. Coverage includes lost rotation responses, retries, queued API mutations,
logout races, stale identity and immediate revocation during backoff.
The timed outage run preceded the two HTTP hardening changes. Final focused
tests cover both changes and the rebuilt UI exercised validation and termination.
The SQL revocation harness passed 20 tests including seven real trigger tests.
Five RememberedSessionSqlTest cases require their separate disposable SQL
listener on 14439, unavailable here. The local API rotation and revocation
checks above used ShaleDev instead. All seven SQL OUTPUT checks and eleven
deployment binding and SQL confinement checks passed.

The all-tests reactor stopped dependent modules on ten data failures. The same
ten methods failed on a fresh detached 4b22a325 control, covering migration,
case grid, dates, reporting and configuration contracts. The synthetic case
also logged a missing overview date configuration during loading. The update
composer was usable. Neither issue was changed here.

The authentication isolation canary passed. A local scan of 2,009 logs, event
files and reports found no known credential values, bearer JWT pattern or
credential-named XML properties. Surefire 3.5.6 can include JVM properties on
failure despite enablePropertiesElement being false. Keep secrets out of JVM
properties, retain the test fork exclusions and restrict access to raw reports.
The earlier exposure still requires separate operator review and rotation
unless the affected key was confirmed disposable.

Actual Windows sleep, wake with the network still unavailable, and revocation
while asleep remain manual. Repeat on a disposable machine with the server
awake and check both themes and hosted hint delivery. No workstation power
operation, hosted service access or production change was performed.

Release the API first. The reported d824f0a9 deployment supports restore but
lacks the explicit security marker. Older desktops ignore the additive header.
Release the desktop second. No migration or production lifetime, credential,
Azure setting or trigger change is required by this PR. Offline logout clears
local authority but cannot guarantee immediate server revocation.
