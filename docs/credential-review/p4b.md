# P4B task management

## Pre-implementation inventory at fc946414

| Entry | Read and authority | Mutation and side effects | Navigation |
|---|---|---|---|
| MyShaleController | TaskDao assigned and created boards, completed flag, due sort, batched assignees, status, priority, dates. Local text, priority, case, status, overdue, lanes and counts | completion toggle, lane settings, existing task popup | overview, activity, dates, cards, grid |
| CaseController | active case tasks by sort, tenant users and policy | NewTaskDialog creates with assignment set. Detail dialog saves, completes, reopens or soft deletes | case profile is P4C |
| TaskDetailDialog | task and case summary, creator, status, priority, due policy, active and assignable people, timeline, notes. Legacy Task.Detail.Read and Task.Activity.Read | assignment add/remove, note add, owner edit, title, description, status, priority, due and completion. Separate callbacks before final Save | case, employee links and keyboard behavior |
| Calendar, global search, employee detail, notification targets | CalendarFeedDao task cards, SearchService suggestions, UserDetailService assigned list, task ID | open through shared editor after authorization | parent screens require their own migrations |
| Legacy HTTP | ApiReadController delegates to TaskServicePort for assigned/case lists, priority lookup, detail, create, patch, complete | primary assignment contract lacks full editor, replay and concurrency controls | retain installed clients |
| Background | TaskDueDateNotificationGenerator reads due candidates | durable reminders | outside editor scope |

CaseTaskService uses TaskDao, UserDao and NotificationDao. Legacy calls acquire separate connections. TaskDao enforces REQUIRED policy, synchronizes completion status, touches case timestamps and invokes PHI field audit on title, description, timeline and update body. WARN belongs to dialogs. Preserve timeline and notification generation. UI edit controls restrict notes to author. No employee task restore or bulk mutation entry point identified. TaskUpdates soft deletion is DAO-only. Ordinary filtering does not require another PHI read event.

The revision-2 Tasks table lacks RowVer. Serialize edits on the parent and compare an aggregate revision including child changes. Require tenant, current actor, active case and appropriate task relationship. Do not use client actor fields. Add transactional entity-action coverage and replay protection. The fixture EntityType constraint lacks TASK.

Test-impact search identified 61 candidates including TaskDao detail, status, completion, case touch and policy tests, TaskServiceAdapter, task dialog hydration, selector and presentation tests, MyShaleTaskRefreshRegressionTest, dashboard, session, audit and API tests. Check schema, SQL confinement and OUTPUT rules, P0 and selector suites.
