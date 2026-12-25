# P3 workspace dependency matrix

Pre-implementation trace at c493d4d8 (PR #2046). Order follows MainApp, LoginController.completeAuthentication, DesktopUiRuntimeBridge, SceneManager.showMain / showMainShell and MainController. Parallel workers can overlap.

| Step | Blocking dependency before P3 | P3 boundary |
|---|---|---|
| 1 Launch | Local attempt reconciliation and machine ID. Legacy DesktopConfig builds auth and lazy runtime pools before login. | Keep P2 API origin and protected store. Never enter legacy configuration from this path. |
| 2 Sign in | P2 desktop-session or restore, journal and GET auth/me. Legacy AuthService uses JDBC before enrollment. | Reuse P2. Check tenant and user on every profile read. |
| 3 Runtime | Legacy bridge establishes JDBC context and registers machine. Live negotiation, heartbeat and session checks use separate workers. | Authenticated instance POST, heartbeat and end. No client tenant or employee selectors. |
| 4 Appearance | Login worker reads UserPreferencesDao before showing main. | Own settings through request-scoped provider. Apply theme on FX before revealing shell. |
| 5 Compatibility | Manifest check in login worker. SceneManager.showMain waits for policy coordinator and safe drain. Release policy and release references use SQL. | Authenticated current policy with server clock and channel, existing resolver, packaged manifest check. No workspace if mandatory or unverifiable. |
| 6 Shell | showMainShell starts personal dictionary load then inflates main.fxml and binds search, notifications, update controls and user state. | Keep MainController and existing shell. Fence search and dictionary until their domain contracts exist. |
| 7 Workers | Session polling, due scans, role refresh, live invalidations, activity observer, scheduler, instance heartbeat and policy refresh. | Serialized API work with FX generation checks. Defer business scans, automatic installation and push. |
| 8 Initial route | MY_SHALE loads task, calendar and case data. Navigation factories construct DAOs. | Keep nav and outlet. Explicit unavailable state for business data. No empty success or SQL bridge. |
| 9 After first frame | WhatsNewCoordinator reads release history and per-user release state. | Defer release history acknowledgement. Keep compatibility enforcement independent. |
| 10 Exit | Stop subscriptions and activity, end instance, clear runtime. Logout revokes while ordinary close retains remember state. | Drain queued work, best-effort authenticated end before token teardown. |
