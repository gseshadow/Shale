# SQL Server OUTPUT compatibility

SQL Server rejects DML returning bare OUTPUT when an enabled trigger handles the same
operation on the target (error 334). See the [reviewed sites](inventory.md) and the
[local trigger snapshot](triggers.txt). Each line in the inventory represents a clause,
including both removal and restoration through the shared lifecycle statement.
The trigger column lists only matching events. For example, Tasks has an UPDATE trigger
and its INSERT is compatible. The inventory combines actual enabled ShaleDev events with
literal declarations in checked-in schema scripts. A compatible entry requires no change
for this specific condition.

## Local checks

From the repository root, no database needed for the first two commands.

~~~powershell
python -B -m unittest discover -s build/sql-output -p test_output.py
python -B build/sql-output/check.py --write
pwsh -NoProfile -File build/test-role-output.ps1
pwsh -NoProfile -File build/test-session-revocation.ps1
~~~

The local selector includes the first command for production Java, SQL, and checker changes.
The second regenerates the inventory. Review changes in Git. No GitHub workflow is needed.
The last two commands require Windows, PowerShell 7, local ShaleDev from #2038, its synthetic
accounts, the user's DPAPI files, JDK 21 and the offline Maven cache. Run each in a fresh
process. The session suite creates normal synthetic session and audit history.

The role suite uses the restricted runtime login. It creates missing role definitions only
inside a rollback-only fixture. JDBC savepoints isolate each DAO transaction and intercept
commit/close so no fixture persists. Real server statements run with RLS and triggers enabled.
Tests check all three original error 334 shapes, DAO and adapter results, UserDetailService,
duplicate and stale commands, tenant and administrator checks, built-in guards at both layers,
audit context and injected audit failure. The service path ends below JavaFX. For visual
acceptance open User Management as a synthetic administrator, add a custom role, remove it,
restore it, and reload from a second window. Confirm stale edits require refresh.

## Review coverage and limits

The scan includes tracked and nonignored working-tree production Java across modules and
all .sql files, including resources, procedures, migrations and verification fixtures.
The local metadata review covered 50 enabled triggers and 219 procedures. Only the six
AiCascade triggers contained OUTPUT with inserted/deleted projections among the installed
SQL modules. They use INTO. ApplicationInstances has no matching INSERT trigger.
FieldConfirmationPolicies, MaterialItems and UserSessions already use INTO. No additional
incompatible target was confirmed.

The scanner recognizes common inserted/deleted projections, selected expressions, bracketed
dbo names, temp tables, UPDATE aliases, multiline strings, common concatenation and builder
forms. It treats MERGE conservatively across operations. Unresolved targets require review.
Keep DYNAMIC aligned with finite contact and organization selectors. New schema declarations
are considered even if a script might later drop or disable a trigger. Confirm any mismatch
against the intended deployment catalog. This is a lexical check, not a SQL or Java parser.
Non-dbo schemas, split keywords, arbitrary expressions, nested queries, conditional SQL,
comments inside strings, generated identifiers and cross-method builders require manual
inspection. Keep direct OUTPUT out of new triggered writes even if a test schema lacks the
trigger. Capture keys into a table variable and re-read under the same tenant and transaction
when returning values that triggers could change.

To refresh triggers.txt use the following metadata-only query on a trusted local ShaleDev
copy. Export space-delimited rows without a header, one row per trigger. Check all differences
against migration definitions before committing the snapshot.

~~~sql
SELECT OBJECT_NAME(t.parent_id) AS TargetName, t.name AS TriggerName,
       STRING_AGG(e.type_desc, ',') WITHIN GROUP (ORDER BY e.type_desc DESC) AS TriggerEvents
FROM sys.triggers t JOIN sys.trigger_events e ON t.object_id=e.object_id
WHERE t.parent_class=1 AND t.is_disabled=0 AND t.is_ms_shipped=0
GROUP BY t.parent_id,t.name
ORDER BY TargetName,TriggerName;
~~~

## Case Parties and rollout

The integrated participant migration was exercised on ShaleDev_Participants. Its 50 enabled
trigger entries matched triggers.txt. The inventory includes the dynamic PartyRoles and
PartySides writes, CaseParties and CasePartyAssignments, CaseUsers and CaseTeamMemberRoles.
None had a matching enabled INSERT or UPDATE trigger. Participation removal and restoration
use UPDATE. Legacy contact and organization link DELETE statements return no OUTPUT rows.
History and audit writes have no direct OUTPUT. No participant trigger change is required
by this catalog. Never disable a trigger to enable a write.

Retain OUTPUT INTO for UserSessions and UserFirmWideRoleAssignments. If a target gains a
matching trigger, capture identities in a table variable inside the transaction and re-read
persisted values after triggers when the caller needs them. Check the target catalog before
rollout. The local snapshot cannot establish the deployment schema.

See [participant acceptance](../../docs/participant-acceptance.md) for the new object grants,
migration order and integration results. Ship matching data, service and desktop artifacts.
