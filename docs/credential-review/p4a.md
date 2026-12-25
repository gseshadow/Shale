# P4A dashboard inventory

Pre-implementation trace from 40b94212. The P3 shell has no dashboard data. The legacy root is SceneManager.createMyShaleView → my-shale.fxml → MyShaleController. Inject dependencies before initialize, which installs controls, listeners and progressive refresh.

| Surface | Existing data and local behavior | Migration boundary |
|---|---|---|
| Overview and My Tasks | TaskDao assigned-to-me / created-by-me queries, due sort, completed toggle, active priorities and statuses, batch assignees, selected case dates | One scoped snapshot per requested source/sort/completion state. Retain local priority, case, status, text filters, counters, board/grid, clear filters and task buckets |
| My Cases | CaseDao statuses, CaseSummaryDao active assignment projection and selected card dates | Retain sort, search, status, summary drilldown, deadline windows, radar and cards |
| Recent activity | Ten recent assigned case updates plus local task activity, merged and capped in controller | Reuse original merge and tie ordering |
| Important dates | Local today through day 30 inclusive. Open tasks, SOL and tort notice. Calendar is a TODO, no existing dashboard event rows | Extend via CalendarFeedDao user schedule, local midnight to exclusive day 31. No timezone conversion |
| Notifications | NotificationCenterService local newest-first list, unread badge and center | P3 scoped count and page, route to existing API center |
| Preferences | UserPreferencesDao sort, completed, priority, case, lane order. UserBoardLanePreferencesDao CASE pin and collapse | Current employee only. Preserve key names |
| Refresh and actions | Section lazy load, live case invalidation, generation guards, task completion/edit/detail and PHI audit, case and employee navigation | Reconcile snapshots on API refresh. Block SQL-only destinations and edits visibly, never invoke legacy DAOs |
| Lifecycle | P3 unbound instance enrollment, heartbeat/end by owner, policy, manifest and session polling | Bind using validated durable session and current JTI. Isolate sessions, recover interrupted registration, end before logout/close and coordinate updater |
