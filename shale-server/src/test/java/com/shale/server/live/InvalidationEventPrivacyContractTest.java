package com.shale.server.live;

import static org.junit.jupiter.api.Assertions.*;import java.nio.file.*;import org.junit.jupiter.api.Test;

class InvalidationEventPrivacyContractTest {
    @Test void caseUpdateHintContainsOnlyRoutingAndInvalidationData() {
        var mapper=new tools.jackson.databind.ObjectMapper();
        var hint=mapper.readTree(HttpInvalidationPublisher.caseHint(7,3,42,java.util.UUID.randomUUID()));
        assertEquals(10,hint.size());
        assertEquals("EntityUpdated",hint.get("type").asString());
        assertEquals("Case",hint.get("entityType").asString());
        assertEquals(42,hint.get("entityId").asInt());
        assertEquals(7,hint.get("shaleClientId").asInt());
        assertEquals(3,hint.get("updatedByUserId").asInt());
        assertEquals(1,hint.get("patch").size());
        assertEquals(1,hint.get("patch").get("caseUpdateAdded").asInt());
    }
	@Test void wirePayloadsAreVersionedInvalidationsWithoutSensitiveFields()throws Exception{String source=Files.readString(Path.of("src/main/java/com/shale/server/live/HttpInvalidationPublisher.java"));for(String required:new String[]{"SESSION_INVALIDATED","APPLICATION_POLICY_CHANGED","schemaVersion","sessionId","channel"})assertTrue(source.contains(required),required);for(String forbidden:new String[]{"accessToken","currentAccessJti","password","email","displayName","machineId","ipAddress","location","auditMetadata"})assertFalse(source.contains("\\\""+forbidden+"\\\""),forbidden);}
}
