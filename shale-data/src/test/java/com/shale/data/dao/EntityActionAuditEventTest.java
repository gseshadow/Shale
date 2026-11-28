package com.shale.data.dao;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.Test;

final class EntityActionAuditEventTest {
    @Test void untilRevokedApprovalLifetimeIsClosedAndRoundTripsThroughAuditReview() {
        var event=EntityActionAuditEvent.now(7,71,EntityActionAuditEvent.EntityType.AI_APPLICATION_APPROVAL,1,
                EntityActionAuditEvent.Action.UPDATED,null,null,Map.of(EntityActionAuditEvent.MetadataKey.AI_APPROVAL_LIFETIME,"UNTIL_REVOKED"));
        assertEquals("UNTIL_REVOKED",event.metadata().get(EntityActionAuditEvent.MetadataKey.AI_APPROVAL_LIFETIME));
        assertEquals(Map.of("AI_APPROVAL_LIFETIME","UNTIL_REVOKED"),EntityActionAuditDao.parseSafeMetadata("{\"AI_APPROVAL_LIFETIME\":\"UNTIL_REVOKED\"}"));
        assertThrows(IllegalArgumentException.class,()->EntityActionAuditEvent.now(7,71,EntityActionAuditEvent.EntityType.AI_APPLICATION_APPROVAL,1,
                EntityActionAuditEvent.Action.UPDATED,null,null,Map.of(EntityActionAuditEvent.MetadataKey.AI_APPROVAL_LIFETIME,"PRIVATE_VALUE")));
        assertTrue(EntityActionAuditDao.parseSafeMetadata("{\"AI_APPROVAL_LIFETIME\":\"PRIVATE_VALUE\"}").isEmpty());
    }
    @Test void rememberedConsentLifecycleUsesActualGrantAndClosedMetadata() {
        for (String event : java.util.List.of("CONNECTED","REFRESHED","DISCONNECTED","REFRESH_REUSE")) {
            var action=event.equals("CONNECTED") || event.equals("REFRESHED")
                    ? EntityActionAuditEvent.Action.UPDATED : EntityActionAuditEvent.Action.DEACTIVATED;
            var row=EntityActionAuditEvent.now(7,71,EntityActionAuditEvent.EntityType.AI_DELEGATION_GRANT,9,
                    action,null,null,Map.of(EntityActionAuditEvent.MetadataKey.AI_CONNECTION_EVENT,event,
                            EntityActionAuditEvent.MetadataKey.AI_IDLE_DAYS,30));
            assertEquals(Map.of("AI_CONNECTION_EVENT",event,"AI_IDLE_DAYS","30"),
                    EntityActionAuditDao.parseSafeMetadata(EntityActionAuditDao.metadataJson(row.metadata())));
        }
        for (String unsafe : java.util.List.of("https://private.test", "token-value", "REFRESHED ")) {
            assertThrows(IllegalArgumentException.class, () -> EntityActionAuditEvent.now(7,71,
                    EntityActionAuditEvent.EntityType.AI_DELEGATION_GRANT,9,EntityActionAuditEvent.Action.UPDATED,
                    null,null,Map.of(EntityActionAuditEvent.MetadataKey.AI_CONNECTION_EVENT,unsafe)));
        }
        assertThrows(IllegalArgumentException.class, () -> EntityActionAuditEvent.now(7,71,
                EntityActionAuditEvent.EntityType.AI_DELEGATION_GRANT,9,EntityActionAuditEvent.Action.UPDATED,
                null,null,Map.of(EntityActionAuditEvent.MetadataKey.AI_IDLE_DAYS,31)));
        assertTrue(EntityActionAuditDao.parseSafeMetadata("{\"AI_CONNECTION_EVENT\":\"secret\",\"AI_IDLE_DAYS\":31}").isEmpty());
    }
    @Test void applicationApprovalLifecycleUsesClosedSafeAuditState() {
        for (String state : java.util.List.of("PENDING","APPROVED","DENIED","REVOKED")) {
            var event=EntityActionAuditEvent.now(7,71,EntityActionAuditEvent.EntityType.AI_APPLICATION_APPROVAL,1,
                    EntityActionAuditEvent.Action.UPDATED,null,null,Map.of(EntityActionAuditEvent.MetadataKey.AI_APPROVAL_STATE,state));
            assertEquals(state,event.metadata().get(EntityActionAuditEvent.MetadataKey.AI_APPROVAL_STATE));
            assertEquals(Map.of("AI_APPROVAL_STATE",state),EntityActionAuditDao.parseSafeMetadata("{\"AI_APPROVAL_STATE\":\""+state+"\"}"));
        }
        assertThrows(IllegalArgumentException.class,()->EntityActionAuditEvent.now(7,71,EntityActionAuditEvent.EntityType.AI_APPLICATION_APPROVAL,1,
                EntityActionAuditEvent.Action.UPDATED,null,null,Map.of(EntityActionAuditEvent.MetadataKey.AI_APPROVAL_STATE,"https://vendor.test")));
        assertTrue(EntityActionAuditDao.parseSafeMetadata("{\"AI_APPROVAL_STATE\":\"arbitrary\"}").isEmpty());
    }
    @Test
    void aiControlsUseExistingMutationAuditWithoutCredentialOrCasePayloads() {
        for (var type : java.util.List.of(EntityActionAuditEvent.EntityType.AI_CLIENT_KEY,
                EntityActionAuditEvent.EntityType.AI_DELEGATION_GRANT)) {
            assertDoesNotThrow(() -> EntityActionAuditEvent.now(7,71,type,9,EntityActionAuditEvent.Action.CREATED,
                    null,null,Map.of(EntityActionAuditEvent.MetadataKey.AI_SCOPE_MASK,1)));
            assertThrows(IllegalArgumentException.class, () -> EntityActionAuditEvent.now(7,71,type,9,
                    EntityActionAuditEvent.Action.RESTORED,null,null,Map.of()));
        }
        assertEquals(Map.of("AI_SCOPE_MASK","1","ACTIVE","false"),
                EntityActionAuditDao.parseSafeMetadata("{\"AI_SCOPE_MASK\":1,\"ACTIVE\":false,\"secret\":\"sentinel\"}"));
    }
	@Test
	void caseOverviewAndIntakeAdministrativeActionsUseSafeEstablishedAuditContract() {
		assertDoesNotThrow(() -> EntityActionAuditEvent.now(7, 9,
				EntityActionAuditEvent.EntityType.CASE_OVERVIEW_CONFIGURATION, 31,
				EntityActionAuditEvent.Action.UPDATED, EntityActionAuditEvent.EntityType.CASE, 88L,
				Map.of(EntityActionAuditEvent.MetadataKey.CASE_ID, 88,
						EntityActionAuditEvent.MetadataKey.ORDERING_COUNT, 0)));
		assertDoesNotThrow(() -> EntityActionAuditEvent.now(7, 9,
				EntityActionAuditEvent.EntityType.CASE, 88, EntityActionAuditEvent.Action.UPDATED,
				null, null, Map.of(EntityActionAuditEvent.MetadataKey.CASE_ID, 88)));
	}
	@Test
	void validatesPositiveTenantActorAndEntityIds() {
		assertThrows(IllegalArgumentException.class, () -> EntityActionAuditEvent.now(0, 1, EntityActionAuditEvent.EntityType.CASE_LINK, 1, EntityActionAuditEvent.Action.CREATED, null, null, Map.of()));
		assertThrows(IllegalArgumentException.class, () -> EntityActionAuditEvent.now(1, 0, EntityActionAuditEvent.EntityType.CASE_LINK, 1, EntityActionAuditEvent.Action.CREATED, null, null, Map.of()));
		assertThrows(IllegalArgumentException.class, () -> EntityActionAuditEvent.now(1, 1, EntityActionAuditEvent.EntityType.CASE_LINK, 0, EntityActionAuditEvent.Action.CREATED, null, null, Map.of()));
	}

	@Test
	void supportsRequiredVocabulary() {
		assertNotNull(EntityActionAuditEvent.EntityType.valueOf("LINK_TYPE"));
		assertNotNull(EntityActionAuditEvent.EntityType.valueOf("CASE_LINK"));
		assertNotNull(EntityActionAuditEvent.EntityType.valueOf("CASE_LINK_SHARE"));
		assertNotNull(EntityActionAuditEvent.Action.valueOf("OVERRIDE_RESET"));
		assertNotNull(EntityActionAuditEvent.Action.valueOf("PRIMARY_SET"));
		assertNotNull(EntityActionAuditEvent.Action.valueOf("REORDERED"));
	}

	@Test
	void caseDateTypeAdministrationUsesSafeStructuralMetadata() {
		for (EntityActionAuditEvent.Action action : java.util.List.of(EntityActionAuditEvent.Action.CREATED,
				EntityActionAuditEvent.Action.UPDATED, EntityActionAuditEvent.Action.ACTIVATED,
				EntityActionAuditEvent.Action.DEACTIVATED, EntityActionAuditEvent.Action.DELETED,
				EntityActionAuditEvent.Action.RESTORED)) {
			EntityActionAuditEvent event=EntityActionAuditEvent.now(7,9,EntityActionAuditEvent.EntityType.CASE_DATE_TYPE,31,action,null,null,
					Map.of(EntityActionAuditEvent.MetadataKey.CASE_DATE_TYPE_ID,31,EntityActionAuditEvent.MetadataKey.ACTIVE,action!=EntityActionAuditEvent.Action.DELETED));
			assertEquals(7,event.shaleClientId()); assertEquals(9,event.actorUserId()); assertEquals(31,event.entityId());
			String json=EntityActionAuditDao.metadataJson(event.metadata()).toLowerCase();
			assertFalse(json.matches(".*(case_id|case_date_id|name|description|label|color|note|rowver|starts_at|ends_at).*"));
		}
		assertThrows(IllegalArgumentException.class,()->EntityActionAuditEvent.now(7,9,EntityActionAuditEvent.EntityType.CASE_DATE_TYPE,31,EntityActionAuditEvent.Action.LINKED,null,null,Map.of()));
	}

	@Test
	void metadataIsAllowlistedAndDefensivelyCopied() {
		var metadata = new java.util.EnumMap<EntityActionAuditEvent.MetadataKey, Object>(EntityActionAuditEvent.MetadataKey.class);
		metadata.put(EntityActionAuditEvent.MetadataKey.CASE_ID, 42L);
		EntityActionAuditEvent event = EntityActionAuditEvent.now(7, 9, EntityActionAuditEvent.EntityType.CASE_LINK, 11, EntityActionAuditEvent.Action.UPDATED, null, null, metadata);
		metadata.put(EntityActionAuditEvent.MetadataKey.CONTACT_ID, 55);
		assertEquals(Map.of(EntityActionAuditEvent.MetadataKey.CASE_ID, "42"), event.metadata());
		assertThrows(UnsupportedOperationException.class, () -> event.metadata().put(EntityActionAuditEvent.MetadataKey.ACTIVE, "true"));
	}

	@Test
	void rejectsUnsafeMetadataValues() {
		assertThrows(IllegalArgumentException.class, () -> EntityActionAuditEvent.now(7, 9, EntityActionAuditEvent.EntityType.CASE_LINK, 11, EntityActionAuditEvent.Action.UPDATED, null, null, Map.of(EntityActionAuditEvent.MetadataKey.CASE_ID, new byte[] {1, 2})));
		assertThrows(IllegalArgumentException.class, () -> EntityActionAuditEvent.now(7, 9, EntityActionAuditEvent.EntityType.CASE_LINK, 11, EntityActionAuditEvent.Action.UPDATED, null, null, Map.of(EntityActionAuditEvent.MetadataKey.CASE_ID, "x".repeat(129))));
	}

	@Test
	void writerSerializesOnlyAllowlistedMetadataAndDoesNotExposeSensitiveKeys() {
		String json = EntityActionAuditDao.metadataJson(Map.of(EntityActionAuditEvent.MetadataKey.CASE_LINK_ID, "12"));
		assertEquals("{\"CASE_LINK_ID\":\"12\"}", json);
		assertFalse(json.toLowerCase().contains("url"));
		assertFalse(json.toLowerCase().contains("note"));
	}

	@Test
	void eventTimestampIsUtcInstant() {
		Instant now = Instant.now();
		EntityActionAuditEvent event = new EntityActionAuditEvent(0, 7, 9, EntityActionAuditEvent.EntityType.LINK_TYPE, 3, EntityActionAuditEvent.Action.CREATED, now, null, null, null, "TEST", Map.of());
		assertSame(now, event.occurredAtUtc());
	}
	@Test
	void allowsCaseMaterialsEntitiesActionsAndSafeMetadata() {
		var metadata = new java.util.EnumMap<EntityActionAuditEvent.MetadataKey, Object>(EntityActionAuditEvent.MetadataKey.class);
		metadata.put(EntityActionAuditEvent.MetadataKey.CASE_ID, 42L);
		metadata.put(EntityActionAuditEvent.MetadataKey.MATERIAL_REQUEST_ID, 77L);
		metadata.put(EntityActionAuditEvent.MetadataKey.REQUEST_STATUS, "REQUESTED");
		EntityActionAuditEvent event = EntityActionAuditEvent.now(7, 9, EntityActionAuditEvent.EntityType.MATERIAL_REQUEST, 77, EntityActionAuditEvent.Action.STATUS_CHANGED, null, null, metadata);
		assertEquals("77", event.metadata().get(EntityActionAuditEvent.MetadataKey.MATERIAL_REQUEST_ID));
		assertEquals("REQUESTED", event.metadata().get(EntityActionAuditEvent.MetadataKey.REQUEST_STATUS));

		assertNotNull(EntityActionAuditEvent.EntityType.valueOf("MATERIAL_TYPE"));
		assertNotNull(EntityActionAuditEvent.EntityType.valueOf("MATERIAL_REQUEST_FOLLOW_UP"));
		assertNotNull(EntityActionAuditEvent.EntityType.valueOf("MATERIAL_ITEM"));
		assertNotNull(EntityActionAuditEvent.Action.valueOf("FOLLOW_UP_ADDED"));
		assertNotNull(EntityActionAuditEvent.Action.valueOf("LOCATION_UPDATED"));
		assertNotNull(EntityActionAuditEvent.Action.valueOf("RELEASED"));
		assertThrows(IllegalArgumentException.class, () -> EntityActionAuditEvent.now(7, 9, EntityActionAuditEvent.EntityType.MATERIAL_ITEM, 88, EntityActionAuditEvent.Action.PRIMARY_SET, null, null, Map.of()));
	}

	@Test
	void userAdministrationAuditUsesOnlySafeIdentifiersAndRoleState() {
		EntityActionAuditEvent updated=EntityActionAuditEvent.now(7,9,EntityActionAuditEvent.EntityType.USER,11,EntityActionAuditEvent.Action.UPDATED,null,null,Map.of(EntityActionAuditEvent.MetadataKey.TARGET_USER_ID,11,EntityActionAuditEvent.MetadataKey.ADMIN_ROLE,false,EntityActionAuditEvent.MetadataKey.ATTORNEY_ROLE,true));
		assertEquals(Map.of(EntityActionAuditEvent.MetadataKey.TARGET_USER_ID,"11",EntityActionAuditEvent.MetadataKey.ADMIN_ROLE,"false",EntityActionAuditEvent.MetadataKey.ATTORNEY_ROLE,"true"),updated.metadata());
		EntityActionAuditEvent removed=EntityActionAuditEvent.now(7,9,EntityActionAuditEvent.EntityType.USER,11,EntityActionAuditEvent.Action.REMOVED,null,null,Map.of(EntityActionAuditEvent.MetadataKey.TARGET_USER_ID,11,EntityActionAuditEvent.MetadataKey.ACTIVE,false));
		String json=EntityActionAuditDao.metadataJson(removed.metadata());
		assertFalse(json.toLowerCase().matches(".*(email|phone|password|credential|rowver).*"));
	}

	@Test
	void formConfigurationReplacementUsesSafeAuthoritativeVocabulary() {
		var metadata = new java.util.EnumMap<EntityActionAuditEvent.MetadataKey, Object>(EntityActionAuditEvent.MetadataKey.class);
		metadata.put(EntityActionAuditEvent.MetadataKey.FORM_CONFIGURATION_ID, 41L);
		metadata.put(EntityActionAuditEvent.MetadataKey.FORM_KEY, "NEW_INTAKE");
		metadata.put(EntityActionAuditEvent.MetadataKey.SECTION_COUNT, 2);
		metadata.put(EntityActionAuditEvent.MetadataKey.CONFIGURED_FIELD_COUNT, 5);
		metadata.put(EntityActionAuditEvent.MetadataKey.INITIAL_CREATION, false);
		EntityActionAuditEvent event = EntityActionAuditEvent.now(7, 9, EntityActionAuditEvent.EntityType.FORM_CONFIGURATION, 41, EntityActionAuditEvent.Action.UPDATED, null, null, metadata);
		assertEquals(7, event.shaleClientId());
		assertEquals(9, event.actorUserId());
		assertEquals(41, event.entityId());
		assertEquals("NEW_INTAKE", event.metadata().get(EntityActionAuditEvent.MetadataKey.FORM_KEY));
		assertEquals("5", event.metadata().get(EntityActionAuditEvent.MetadataKey.CONFIGURED_FIELD_COUNT));
		assertThrows(IllegalArgumentException.class, () -> EntityActionAuditEvent.now(7, 9, EntityActionAuditEvent.EntityType.FORM_CONFIGURATION, 41, EntityActionAuditEvent.Action.DELETED, null, null, Map.of()));
	}

}
