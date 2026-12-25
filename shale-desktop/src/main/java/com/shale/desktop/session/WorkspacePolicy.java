package com.shale.desktop.session;

import com.google.gson.JsonObject;
import com.shale.core.dto.ApplicationPolicyView;
import com.shale.core.model.*;
import com.shale.core.service.ApplicationUpdatePolicyResolver;
import java.time.Instant;

public record WorkspacePolicy(boolean blocked, boolean optional, String message, ApplicationUpdatePolicyState state, String target) {
    static WorkspacePolicy evaluate(JsonObject json, String version, String channel) {
        var running = SemanticVersion.parse(version);
        var latest = reference(json, "latest");
        var policy = new ApplicationPolicyView(json.get("id").getAsLong(),
                ReleaseChannel.valueOf(json.get("channel").getAsString()), json.get("revisionNumber").getAsLong(),
                latest, reference(json, "minimumRecommended"), reference(json, "minimumAllowed"),
                instant(json, "requiredUpdateDeadline"), ApplicationAccessMode.valueOf(json.get("accessMode").getAsString()),
                instant(json, "publishedAt"), instant(json, "serverTime"), null);
        var state = new ApplicationUpdatePolicyResolver().resolve(running, ReleaseChannel.valueOf(channel),
                policy, policy.serverTime());
        if (policy.accessMode() != ApplicationAccessMode.NORMAL || policy.serverTime() == null
                || state == ApplicationUpdatePolicyState.UNKNOWN)
            return new WorkspacePolicy(true, false, "Workspace unavailable under the current release policy.", ApplicationUpdatePolicyState.UNKNOWN, "");
        var target = switch (state) {
            case REQUIRED_DEADLINE_REACHED, REQUIRED_BEFORE_DEADLINE -> policy.minimumAllowed();
            case RECOMMENDED -> policy.minimumRecommended();
            default -> latest;
        };
        String versionTarget = target == null ? "" : target.version().toString();
        if (state == ApplicationUpdatePolicyState.REQUIRED_DEADLINE_REACHED)
            return new WorkspacePolicy(true, false, "Update required to continue.", state, versionTarget);
        if (state == ApplicationUpdatePolicyState.REQUIRED_BEFORE_DEADLINE)
            return new WorkspacePolicy(false, true, "Update required by " + policy.requiredUpdateDeadline(), state, versionTarget);
        boolean available = state == ApplicationUpdatePolicyState.RECOMMENDED
                || latest != null && running.compareTo(latest.version()) < 0;
        return new WorkspacePolicy(false, available, available ? "Update available" : "", state, versionTarget);
    }

    private static Instant instant(JsonObject json, String key) {
        return json.has(key) && !json.get(key).isJsonNull() ? Instant.parse(json.get(key).getAsString()) : null;
    }

    private static ApplicationPolicyView.ReleaseReference reference(JsonObject json, String prefix) {
        var version = json.get(prefix + "Version");
        var id = json.get(prefix + "ReleaseId");
        if (version == null || version.isJsonNull()) {
            if (id != null && !id.isJsonNull()) throw new IllegalArgumentException();
            return null;
        }
        return new ApplicationPolicyView.ReleaseReference(id.getAsLong(), SemanticVersion.parse(version.getAsString()));
    }
}
