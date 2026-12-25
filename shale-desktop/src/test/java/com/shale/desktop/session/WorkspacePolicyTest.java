package com.shale.desktop.session;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorkspacePolicyTest {
    private final JsonObject policy = new JsonObject();

    WorkspacePolicyTest() {
        policy.addProperty("id", 1);
        policy.addProperty("revisionNumber", 1);
        policy.addProperty("channel", "PRODUCTION");
        policy.addProperty("accessMode", "NORMAL");
        policy.addProperty("serverTime", "2026-01-01T00:00:00Z");
        policy.addProperty("latestVersion", "1.1.140");
        policy.addProperty("latestReleaseId", 2);
    }

    private WorkspacePolicy evaluate() { return WorkspacePolicy.evaluate(policy, "1.1.139", "PRODUCTION"); }

    @Test void optionalThenMandatoryAtDatabaseDeadline() {
        assertTrue(evaluate().optional());
        assertFalse(evaluate().blocked());
        policy.addProperty("minimumAllowedVersion", "1.1.140");
        policy.addProperty("minimumAllowedReleaseId", 2);
        assertTrue(evaluate().blocked());
        policy.addProperty("requiredUpdateDeadline", "2026-01-01T00:00:01Z");
        assertFalse(evaluate().blocked());
        policy.addProperty("serverTime", "2026-01-01T00:00:01Z");
        assertTrue(evaluate().blocked());
    }

    @Test void failClosedForMissingClockWrongChannelAndMaintenance() {
        policy.addProperty("accessMode", "MAINTENANCE");
        assertTrue(evaluate().blocked());
        policy.addProperty("accessMode", "NORMAL");
        policy.addProperty("channel", "DEVELOPMENT");
        assertTrue(evaluate().blocked());
        policy.addProperty("channel", "PRODUCTION");
        policy.remove("serverTime");
        assertTrue(evaluate().blocked());
    }
}
