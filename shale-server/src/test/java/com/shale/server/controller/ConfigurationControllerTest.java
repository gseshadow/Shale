package com.shale.server.controller;

import com.shale.data.runtime.DbSessionProvider;
import com.shale.core.service.ContactServicePort.DefinitionCategory;
import com.shale.server.runtime.ServerRuntimeSessionState;
import com.shale.contracts.ConfigurationWorkspace.Word;
import com.shale.data.dao.EntityActionAuditEvent;
import com.shale.data.dao.EntityActionAuditEvent.Action;
import com.shale.data.dao.EntityActionAuditEvent.EntityType;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ConfigurationControllerTest {
    @Test void unauthenticatedRequestsStopBeforeStorage(){
        var db=mock(DbSessionProvider.class);
        var json=new ObjectMapper();
        var api=new ConfigurationController(new DirectoryController(new ServerRuntimeSessionState(),db,json),json);
        assertThrows(ResponseStatusException.class,()->api.contacts(DefinitionCategory.CREDENTIAL));
        assertThrows(ResponseStatusException.class,api::organizations);
        assertThrows(ResponseStatusException.class,api::statuses);
        assertThrows(ResponseStatusException.class,api::areas);
        assertThrows(ResponseStatusException.class,api::policy);
        assertThrows(ResponseStatusException.class,api::mappings);
        assertThrows(ResponseStatusException.class,api::preferences);
        assertThrows(ResponseStatusException.class,()->api.addWord(UUID.randomUUID(),new Word("synthetic",0)));
        verifyNoInteractions(db);
    }

    @Test void lookupAuditUsesOnlyStableIdentifiers(){
        for(var type:new EntityType[]{EntityType.CASE_STATUS,EntityType.PRACTICE_AREA}){
            for(var action:new Action[]{Action.CREATED,Action.UPDATED,Action.DEACTIVATED}){
                var event=EntityActionAuditEvent.now(1,2,type,3,action,null,null,Map.of());
                assertTrue(event.metadata().isEmpty());
                assertEquals(3,event.entityId());
            }
        }
        assertThrows(IllegalArgumentException.class,()->EntityActionAuditEvent.now(1,2,
                EntityType.PRACTICE_AREA,3,Action.REORDERED,null,null,Map.of()));
        assertDoesNotThrow(()->EntityActionAuditEvent.now(1,2,
                EntityType.CASE_STATUS,3,Action.REORDERED,null,null,Map.of()));
    }
}
