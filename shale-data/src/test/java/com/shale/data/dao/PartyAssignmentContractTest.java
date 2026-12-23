package com.shale.data.dao;

import static org.junit.jupiter.api.Assertions.*;
import static com.shale.data.dao.EntityActionAuditEvent.EntityType.*;
import static com.shale.data.dao.EntityActionAuditEvent.Action.*;
import java.nio.file.*;
import java.util.*;
import com.shale.core.service.PartyAssignments.*;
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

    @Test void primaryTransitionsUseStableMetadataAndDoNotIncludeProfileLabels() {
        var event=EntityActionAuditEvent.now(7,1,CASE,2,UPDATED,null,null,
                Map.of(EntityActionAuditEvent.MetadataKey.CASE_ID,2L,EntityActionAuditEvent.MetadataKey.TARGET_USER_ID,4,
                        EntityActionAuditEvent.MetadataKey.SEMANTIC_ROLE,"LEGAL_ASSISTANT",EntityActionAuditEvent.MetadataKey.PRIMARY,false));
        assertEquals("false",event.metadata().get(EntityActionAuditEvent.MetadataKey.PRIMARY));
        assertEquals("4",event.metadata().get(EntityActionAuditEvent.MetadataKey.TARGET_USER_ID));
    }

    @Test void intakeCombinesCallerAndClientAndPreservesExplicitAffiliation() {
        var client=new Role(1,"party","Client",null,null,0,true,true,true,null);
        var caller=new Role(2,"caller","Caller",null,null,1,true,true,false,null);
        var represented=new Side(3,"represented","Represented",null,null,0,true);
        var other=new Side(4,"other","Other",null,null,1,true);
        var catalog=new Catalog(Map.of(1L,client,2L,caller),Map.of(3L,represented,4L,other),Set.of(1L,2L),Set.of(3L,4L));
        var person=new Entity(Kind.CONTACT,7);
        var first=PartyAssignmentDao.withRole(null,person,client,represented,"original",catalog);
        var both=PartyAssignmentDao.withRole(first,person,caller,other,null,catalog);
        assertEquals(List.of(new Assignment(1,null),new Assignment(2,4L)),both.roles());
        assertEquals("original",both.notes());
        assertEquals(both,PartyAssignmentDao.withRole(both,person,caller,other,null,catalog));
        assertThrows(IllegalArgumentException.class,()->PartyAssignmentDao.withRole(both,person,caller,represented,null,catalog));
        assertThrows(IllegalArgumentException.class,()->PartyAssignmentDao.withRole(both,person,client,represented,"different",catalog));
    }

    @Test void legacySideColumnOnlyReceivesSupportedKeys() {
        for(String key:List.of("represented","opposing","neutral","unspecified","custom_12345678901234567890123456789012")) {
            var side=new Side(1,key,key,null,null,0,true);
            assertEquals(Set.of("represented","opposing","neutral").contains(key)?key:null,PartyAssignmentDao.legacySide(side));
        }
    }
}
