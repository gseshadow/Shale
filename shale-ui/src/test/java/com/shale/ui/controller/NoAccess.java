package com.shale.ui.controller;

import java.lang.reflect.Proxy;
import com.shale.contracts.EmployeeWorkspace;
import com.shale.core.service.UserServicePort;

/** Fail immediately on unexpected service work in presentation-only tests. */
final class NoAccess {
    static <T> T port(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            if (type == EmployeeWorkspace.class && method.getName().equals("roles")) return port(UserServicePort.class);
            throw new AssertionError("Unexpected service call " + method.getName());
        }));
    }

    static EmployeeWorkspace employees() {
        return port(EmployeeWorkspace.class);
    }
}
