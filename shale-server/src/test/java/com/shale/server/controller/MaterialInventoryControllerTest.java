package com.shale.server.controller;

import com.shale.core.service.CaseServicePort;
import com.shale.server.runtime.*;
import java.lang.reflect.Proxy;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class MaterialInventoryControllerTest {
    @Test void conflictHandlersReturnRedactedStatusInsteadOfThrowingFromExceptionHandler(){
        var items=new MaterialInventoryController(new ServerRuntimeSessionState(),null,()->{throw new AssertionError();});
        for(var reason:java.util.List.of("Material item changed.","Material changed.","Material changed","Request changed")){
            var result=items.conflict(new IllegalStateException(reason));
            assertEquals(409,result.getStatusCode().value());
            assertNull(result.getBody());
        }
        assertEquals(500,items.conflict(new IllegalStateException("unclassified")).getStatusCode().value());
        var places=new MaterialLocationController(new ServerRuntimeSessionState(),()->{throw new AssertionError();});
        assertEquals(409,places.conflict(new IllegalStateException("Location changed")).getStatusCode().value());
    }

    @Test void anonymousHistoryCannotReachPersistence(){
        var api=new MaterialInventoryController(new ServerRuntimeSessionState(),null,
            ()->{throw new AssertionError("Anonymous history reached SQL");});
        assertEquals(401,assertThrows(ResponseStatusException.class,()->api.history(1,2,0)).getStatusCode().value());
    }

    @Test void possessionOfNumberDoesNotBypassAuthoritativeCaseLookup(){
        var state=new ServerRuntimeSessionState(request->ServerSessionContext.authenticated(new ServerPrincipal(4,7,null)),
            new DefaultListableBeanFactory().getBeanProvider(jakarta.servlet.http.HttpServletRequest.class));
        var cases=(CaseServicePort)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{CaseServicePort.class},
            (proxy,method,args)->{
                assertEquals("getAuthoritativeCaseDetail",method.getName());
                assertArrayEquals(new Object[]{31L,7,4},args);
                return Optional.empty();
            });
        var api=new MaterialInventoryController(state,cases,()->{throw new AssertionError("Denied case reached material SQL");});
        var command=new com.shale.core.service.MaterialItemServicePort.CreateMaterialItemCommand(
            999,999,31,8L,7,"PAPER","Synthetic",null,null,null,null,2,null,null,null,null,null,null,null,null,null,null,null);
        var receipt=new com.shale.core.service.MaterialItemServicePort.Receive(command,java.util.UUID.randomUUID(),
            new byte[8],com.shale.core.service.MaterialItemServicePort.FulfillmentChoice.FULFILLED);
        assertEquals(404,assertThrows(ResponseStatusException.class,()->api.receive(31,receipt)).getStatusCode().value());
        var update=new com.shale.core.service.MaterialItemServicePort.UpdateMaterialItemCommand(999,999,999,7,4,
            "PAPER","Synthetic",null,null,null,"Clinic",null,null,"UNKNOWN",1,null,null,null,new byte[8],"COPY",
            new com.shale.core.service.MaterialItemServicePort.RequestAssociation(9L));
        assertEquals(404,assertThrows(ResponseStatusException.class,()->api.updateMaterialItem(31,update)).getStatusCode().value());
        assertEquals(404,assertThrows(ResponseStatusException.class,()->api.counts(31)).getStatusCode().value());
        assertEquals(404,assertThrows(ResponseStatusException.class,()->api.identify(31,"MAT-000001")).getStatusCode().value());
    }
}
