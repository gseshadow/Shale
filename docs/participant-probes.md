# Local compatibility probes for PR #2037

See the [release assessment](participant-release.md) for fixtures, scope, SQL errors and semantic failures.
Each column pairs that build with that database. OK means the call returned, with collection size or a scalar marker where recorded. A dash means no comparable probe. JDBC numbers without OK are SQL Server errors. Writes were rolled back. HTTP values are response status codes.

## JDBC

| Probe | Original old | Original new | Expanded old | Expanded new | Converted old | Converted new |
|---|---|---|---|---|---|---|
| overview | OK value | 208 | OK value | OK value | OK value | OK value |
| detail | OK value | 208 | OK value | OK value | OK value | OK value |
| cases | OK value | 208 | OK value | OK value | OK value | OK value |
| casePicker | 207 | 208 | 207 | 207 | 207 | 207 |
| duplicate | OK 0 | 208 | OK 0 | OK 0 | OK 0 | OK 0 |
| recent | OK 1 | 208 | OK 1 | OK 1 | OK 1 | OK 1 |
| parties | OK 1 | 208 | OK 1 | OK 1 | OK 1 | OK 1 |
| catalog | OK 3 | 207 | OK 33 | OK 33 | OK 33 | OK 33 |
| linkContacts | OK 0 | 208 | OK 0 | OK 0 | OK 0 | OK 0 |
| linkOrg | OK 1 | 208 | OK 1 | OK 1 | OK 1 | OK 1 |
| sharing | OK 1 | 208 | OK 1 | OK 1 | OK 1 | OK 1 |
| requested | OK 1 | 208 | OK 1 | OK 1 | OK 1 | OK 1 |
| team | OK 3 | 208 | OK 3 | OK 3 | OK 3 | OK 3 |
| membership | OK 3 | 207 | OK 3 | OK 3 | OK 3 | OK 3 |
| caseTasks | OK 1 | 208 | OK 1 | OK 1 | OK 1 | OK 1 |
| myTasks | OK 1 | 208 | OK 1 | OK 1 | OK 1 | OK 1 |
| board | OK 1 | 208 | OK 1 | OK 1 | OK 1 | OK 1 |
| assignee | OK 1 | 208 | OK 1 | OK 1 | OK 1 | OK 1 |
| taskDetail | OK value | 208 | OK value | OK value | OK value | OK value |
| calendar | OK 2 | OK 2 | OK 2 | OK 2 | OK 2 | OK 2 |
| schedule | OK 1 | 208 | OK 1 | OK 1 | OK 1 | OK 1 |
| caseCalendar | OK 2 | OK 2 | OK 2 | OK 2 | OK 2 | OK 2 |
| taskCards | OK 1 | 208 | OK 1 | OK 1 | OK 1 | OK 1 |
| unread | OK 0 | 208 | OK 0 | OK 0 | OK 0 | OK 0 |
| contactDelete | OK value | 208 | OK value | 229 | 547 | 229 |
| related | OK 1 | 208 | OK 1 | OK 1 | OK 1 | OK 1 |
| documents | OK value | 208 | OK value | OK value | OK value | OK value |
| calCases | OK 1 | 208 | OK 1 | OK 1 | OK 1 | OK 1 |
| search | OK 1 | 208 | OK 1 | OK 1 | OK 1 | OK 1 |
| deleted | OK 0 | 208 | OK 0 | OK 0 | OK 0 | OK 0 |
| apiSearch | OK 1 | 208 | OK 1 | OK 1 | OK 1 | OK 1 |
| apiAssigned | OK 1 | 208 | OK 1 | OK 1 | OK 1 | OK 1 |
| userDetail | OK 1 | 208 | OK 1 | OK 1 | OK 1 | OK 1 |
| assignedBoard | OK 1 | 208 | OK 1 | OK 1 | OK 1 | OK 1 |
| minSearch | OK value | 208 | OK value | OK value | OK value | OK value |
| minAssigned | OK value | 208 | OK value | OK value | OK value | OK value |
| minOverview | OK value | 208 | OK value | OK value | OK value | OK value |
| notificationPage | OK value | OK value | OK value | OK value | OK value | OK value |
| report | OK 0 | 208 | OK 0 | OK 0 | OK 0 | OK 0 |
| edit | OK value | - | OK value | - | OK value | - |
| remove | OK value | - | OK value | - | 547 | - |
| assistant | OK value | - | 2601 | - | 2601 | - |
| entries | - | 208 | - | OK 0 | - | OK 1 |

## Additional JDBC

| Probe | Original old | Original new | Expanded old | Expanded new | Converted old | Converted new |
|---|---|---|---|---|---|---|
| grid | - | 208 | - | - | - | OK value |
| gridCount | - | OK value | - | - | - | OK value |
| export | - | 208 | - | - | - | OK 1 |
| summary | - | 208 | - | - | - | OK 1 |
| statusTotals | - | OK 1 | - | - | - | OK 1 |
| caseUserRoles | - | 208 | - | - | - | OK 2 |
| caseRelated | - | OK 1 | - | - | - | OK 1 |
| relatedOrg | - | 208 | - | - | - | OK 0 |
| pageWithRow | - | 208 | - | - | - | OK value |
| unreadCount | - | OK value | - | - | - | OK value |
| history | - | OK 1 | - | - | - | OK 1 |

## HTTP GET

| Probe | Original old | Original new | Expanded old | Expanded new | Converted old | Converted new |
|---|---|---|---|---|---|---|
| /api/cases/search?query=Moss | 200 | 500 | 200 | 200 | 200 | 200 |
| /api/cases/assigned | 200 | 500 | 200 | 200 | 200 | 200 |
| /api/cases/1 | 200 | 500 | 200 | 200 | 200 | 200 |
| /api/cases/1/tasks | 200 | 500 | 200 | 200 | 200 | 200 |
| /api/tasks/assigned | 200 | 500 | 200 | 200 | 200 | 200 |
| /api/tasks/1 | 200 | 500 | 200 | 200 | 200 | 200 |
| /api/cases/1/updates | 200 | 200 | 200 | 200 | 200 | 200 |
| /api/contacts/1 | 200 | 200 | 200 | 200 | 200 | 200 |
| /api/notifications/unread | 200 | 500 | 200 | 200 | 200 | 200 |
