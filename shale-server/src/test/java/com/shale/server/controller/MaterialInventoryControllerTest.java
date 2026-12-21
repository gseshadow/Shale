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
        assertEquals(404,assertThrows(ResponseStatusException.class,()->api.identify(31,"MAT-000001")).getStatusCode().value());
    }
}
