package com.shale.server.controller;

import com.shale.data.runtime.DbSessionProvider;
import com.shale.core.service.NotificationServicePort;
import com.shale.data.dao.UserPreferencesDao;
import com.shale.data.dao.WorkspaceIdentityDao;
import com.shale.server.runtime.ServerRuntimeSessionState;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/workspace")
public final class WorkspaceController {
    private static final Map<String, Set<String>> VALUES = Map.of(
            "appearance.theme", Set.of("LIGHT", "DARK"),
            "my_shale_tasks.task_sort", Set.of("Due Date (Soonest)", "Due Date (Latest)"));
    private final ServerRuntimeSessionState state;
    private final WorkspaceIdentityDao identities;
    private final UserPreferencesDao preferences;
    private final NotificationServicePort notifications;

    public WorkspaceController(ServerRuntimeSessionState state, DbSessionProvider db, NotificationServicePort notifications) {
        this.state = state;
        this.identities = new WorkspaceIdentityDao(db);
        this.preferences = new UserPreferencesDao(db);
        this.notifications = notifications;
    }

    public record Context(int tenant, int employee, WorkspaceIdentityDao.Identity identity,
                          Map<String, String> preferences, Set<String> features) {}
    public record Preference(String key, String value) {}

    @GetMapping("/context")
    public ResponseEntity<Context> context() {
        var principal = state.requirePrincipal();
        int tenant = principal.shaleClientId(), user = principal.userId();
        var identity = identities.current(tenant, user)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
        var settings = new HashMap<String, String>();
        for (var row : preferences.listPreferencesForUser(tenant, user)) {
            if (allowed(row.preferenceKey(), row.preferenceValue()))
                settings.put(row.preferenceKey(), row.preferenceValue());
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Context(tenant, user, identity, settings, Set.of("preferences", "notifications")));
    }

    static boolean allowed(String key, String value) {
        if (key == null || value == null) return false;
        return switch (key) {
            case "calendar.layer.case_dates.visible", "my_shale_tasks.show_completed" -> value.equals("true") || value.equals("false");
            case "my_shale_tasks.lane_order" -> Set.of("Case Name", "Oldest Incomplete Due Date").contains(value);
            case "my_shale_tasks.case_filter", "my_shale_tasks.priority_filter" -> value.matches("[0-9]{0,18}");
            default -> VALUES.getOrDefault(key, Set.of()).contains(value);
        };
    }

    @PostMapping("/preferences")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void save(@RequestBody Preference change) {
        var p = state.requirePrincipal();
        if (!allowed(change.key(), change.value())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        preferences.upsertPreference(p.shaleClientId(), p.userId(), change.key(), change.value(), change.key().endsWith(".show_completed") ? "BOOLEAN" : "STRING", p.userId());
    }

    @PostMapping("/notifications/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void read(@PathVariable("id") long id) {
        var p = state.requirePrincipal();
        if (id < 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        notifications.markRead(p.shaleClientId(), p.userId(), id);
    }

    @PostMapping("/notifications/{id}/dismiss")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void dismiss(@PathVariable("id") long id) {
        var p = state.requirePrincipal();
        if (id < 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        notifications.dismiss(p.shaleClientId(), p.userId(), id);
    }
}
