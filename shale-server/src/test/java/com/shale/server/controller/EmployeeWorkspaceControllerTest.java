package com.shale.server.controller;

import com.shale.data.runtime.DbSessionProvider;
import com.shale.core.service.UserServicePort.FirmWideRoleAssignment;
import com.shale.server.runtime.ServerRuntimeSessionState;
import com.shale.contracts.EmployeeWorkspace.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EmployeeWorkspaceControllerTest {
    @Test void authenticationPrecedesAccess() {
        var db=mock(DbSessionProvider.class);
        var api=new EmployeeWorkspaceController(new DirectoryController(
                new ServerRuntimeSessionState(),db,new ObjectMapper()));
        var key=UUID.randomUUID();
        var target=new Version(12,new byte[8]);
        assertThrows(ResponseStatusException.class,api::team);
        assertThrows(ResponseStatusException.class,()->api.detail(12));
        assertThrows(ResponseStatusException.class,()->api.management(true));
        assertThrows(ResponseStatusException.class,()->api.deactivate(key,target));
        assertThrows(ResponseStatusException.class,()->api.remove(key,target));
        assertThrows(ResponseStatusException.class,()->api.reset(key,new Reset(target,"synthetic",new byte[32])));
        verifyNoInteractions(db);
    }

    @Test void assignmentVersionSetMustMatchExactly() {
        var a=new FirmWideRoleAssignment(1,2,3,"A",false,new byte[]{1});
        var b=new FirmWideRoleAssignment(2,2,4,"B",false,new byte[]{2});
        var changed=new FirmWideRoleAssignment(2,2,4,"B",true,new byte[]{3});
        var actual=List.of(a,b);
        EmployeeWorkspaceController.verifyAssignments(actual,List.of(b,a));
        for(var stale:List.of(List.of(a),List.of(a,a),List.of(a,changed),List.of(a,b,changed))) {
            var failure=assertThrows(ResponseStatusException.class,
                    ()->EmployeeWorkspaceController.verifyAssignments(actual,stale));
            assertEquals(409,failure.getStatusCode().value());
        }
    }
}
