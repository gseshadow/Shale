# Windows desktop authentication acceptance

## Repeatable same-machine check

Follow [local development](../local-development.md) to initialize ShaleDev once.
Use the merged tooling with the **same clean checkout** for both processes.
The commands below assume the default Cedar employee. Start with no managed
processes running and a signed-out synthetic profile for the login check.

~~~powershell
$dev = 'C:\ShaleDev\workspace\tools\local-dev\Dev.ps1'
$src = (git rev-parse --show-toplevel)
pwsh -NoProfile -File $dev Start -Source $src -Accelerated -Account employee -ExerciseLogin
# Open the synthetic case, type a unique unsent update and observe two renewals.
pwsh -NoProfile -File $dev PauseApi
# Leave SQL running. Wait over four minutes after the last successful rotation.
pwsh -NoProfile -File $dev Api -Source $src -Accelerated -SkipBuild
# Allow up to five minutes for backoff and polling. Verify the same unsent text.
# Discard only the synthetic draft, close normally and test remembered reopening.
pwsh -NoProfile -File $dev Stop
pwsh -NoProfile -File $dev Start -Source $src -Accelerated -Account employee
~~~

Check the window title during interruption and after recovery. Run the local
integration checks while the API is available. They create their own sessions.
Do not use SkipBuild after changing source. Stop the managed pair when done.
See the [PR 2036 acceptance record](desktop-session-renewal-2036.md).

## Separate sleep and resume lab

Use a disposable Windows VM and Windows user, JDK 21, Maven, and this branch.
Use a seeded, isolated Shale test installation with the existing desktop-session migrations,
a synthetic case, two nonproduction accounts (employee and administrator) and a stable
machine installation ID. Block outbound access except to the test database and test LiveBus.
Use a separate admin workstation or VM so that suspension does not stop the admin client.
Never reuse a real employee profile or copy the DPAPI file. Do not record HTTP bodies,
Authorization headers, debugger object dumps, environment dumps or credential contents.

## Start the test environment

1. Import the reactor into the IDE. Prepare the branch's server and desktop development
   launch profiles with test-only application and runtime JDBC URLs and logins. Check both
   SHALE_APP_JDBC_URL and SHALE_RT_JDBC_URL and their DB_URL aliases. Point
   NEGOTIATE_ENDPOINT_URL and the live publish/negotiate overrides at the isolated hub.
   Disable production fallbacks and production update services. Use normal bound bearer
   authentication. Do not supply development identity headers.
2. In a fresh PowerShell 7 process on the disposable server host, load only the lab
   environment. In that process set the following overrides. Start the server from
   that same process using the existing development build or the executable server jar
   from this branch. Keep the server running on another host if testing real sleep.

~~~powershell
$env:SHALE_AUTH_TOKEN_SECRET = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(48))
$env:SHALE_AUTH_TOKEN_TTL_SECONDS = '240'
$env:SHALE_AUTH_SESSION_BINDING_CUTOVER_AT = [DateTime]::UtcNow.AddDays(-1).ToString('o')
# LabServerJar is the absolute path of the test Spring Boot executable jar
java -jar $LabServerJar
~~~

3. Run the unpackaged desktop (com.shale.desktop.MainApp) from a separate process
   with APP_ENV=dev and SHALE_SERVER_API_BASE_URL set to the lab HTTPS origin.
   For a same-machine lab only, http://127.0.0.1:8080 is a supported development
   override. Never give the desktop the signing secret. Check the initial renewal
   timing against 240 seconds before proceeding. Do not use setx or edit shared settings.
4. Keep a sanitized event log, timestamps, and pass/fail notes. Open Devices and Sessions
   in the separate admin client to observe the same session and absolute expiry. Inspect
   only file presence and modification time in the employee VM.

~~~powershell
Get-Item -LiteralPath "$env:LOCALAPPDATA\Shale\credentials\remember.dpapi" |
    Select-Object LastWriteTimeUtc, Length
~~~

## Exercise each scenario

- Sign in with Stay logged in, open the synthetic case and type a unique unsaved note.
  Minimize for seven minutes. Expect at least two successful renewals, normally about
  two to three minutes apart with a 60-second check and 120-second lead. Verify the
  same session and absolute deadline, protected file updates, no warning, and intact
  editor text. Save once near the next rotation and confirm one persisted mutation.
- Immediately after a new login, suspend the employee VM for five minutes while the
  server clock continues. Resume online. Within a check interval plus network latency,
  expect silent recovery and the same note. Repeat with the VM network disconnected
  before resume. Verify reads and saves are blocked and the title indicates retry.
  Reconnect and allow the capped backoff (up to four minutes plus one check). Verify
  automatic recovery, no duplicate saves and no administrator warning.
- With lab JDBC still connected, use the lab gateway to return 503 on validation and
  restore. Repeat with 404 and malformed success bodies on restore across expiry.
  Expect the protected journal to survive, access to pause and the next successful
  rotation to recover. Remove each fault before the next scenario.
- For existing handles, run JdbcLeaseTest. In a debugger suspend only a worker thread
  after preparing a statement in a synthetic case transaction, before executing it.
  Interrupt validation or revoke from the second client. Wait for the desktop signal,
  resume the worker and verify SQLState 28000 on execution, result fetching or commit.
  Confirm rollback and close work, and check from the second client that the transaction
  did not commit. Reconnect and use a new connection. A SQL operation already inside
  the driver may finish. Never force-close the driver during a write.
- Revoke the current employee session through the separate admin account while a fresh
  bearer is valid. Expect one security warning after the matching hint or next check.
  Repeat while in backoff, restoring gateway connectivity just before revocation. The
  matching hint should trigger an immediate check. With LiveBus unavailable verify
  polling instead. Relaunch and verify no restoration. Repeat with account disablement.
  A generic invalid sign-in prompt is expected when eligibility filtering hides the row.
  Re-enable the lab account only through its ordinary admin workflow.
- Sign in again, close normally and reopen under the same Windows user. Verify silent
  protected restoration and file rotation. Explicitly sign out while online. Confirm
  the server session ended, the file is gone and reopening requires sign-in. Repeat
  without Stay logged in and wait five minutes. Expect a sign-in prompt and no file.
- Repeat the interruption and warning cases in Light and Dark themes. Record actual
  behavior separately from automated tests. The four-minute override changes only the
  bearer. Never shorten or extend the 30-day saved-session deadline.

Close the test processes and discard the VM and lab credentials. No production setting,
SQL operation, installer, or deployment is part of this procedure.
