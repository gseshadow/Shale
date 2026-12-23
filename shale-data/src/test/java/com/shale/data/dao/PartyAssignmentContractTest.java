package com.shale.data.dao;

import static org.junit.jupiter.api.Assertions.*;
import static com.shale.data.dao.EntityActionAuditEvent.EntityType.*;
import static com.shale.data.dao.EntityActionAuditEvent.Action.*;
import java.nio.file.*;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PartyAssignmentContractTest {
    @Test void adapterReachesTenantWriter() throws Exception {
        String source=Files.readString(Path.of("src/main/java/com/shale/data/service/adapter/CaseServiceAdapter.java"));
        assertTrue(source.contains("requireCaseTeamMembershipDao().restoreMember(command)"));
        assertTrue(source.contains("requireCaseTeamMembershipDao().listRemoved(tenant,actor,caseId)"));
        assertTrue(source.contains("updateCaseAssignment(command.caseId(), command.shaleClientId(), command.actorUserId()"),
                "The legacy practice and attorney gateway must retain the authenticated actor");
        assertTrue(source.contains("requireCaseTeamRoleDao().listForAssignment(tenant,actor)"));
        for(String method:new String[]{"configure(change)","catalog(tenant,actor)","list(context)","change(change)"})
            assertTrue(source.contains("partyWriter()."+method),"Missing production delegation for "+method);
    }

    @Test void parentAndRoleLifecycleHaveCaseScopedAuditWithoutNotes() {
        for(var entity:new EntityActionAuditEvent.EntityType[]{CASE_PARTY,CASE_PARTY_ASSIGNMENT})
            for(var action:new EntityActionAuditEvent.Action[]{ADDED,REMOVED,RESTORED,UPDATED}) {
                var event=EntityActionAuditEvent.now(7,1,entity,3,action,CASE,2L,Map.of(EntityActionAuditEvent.MetadataKey.CASE_ID,2L));
                assertEquals(2L,event.parentEntityId(),"Case parent must survive audit construction");
            }
    }
}
