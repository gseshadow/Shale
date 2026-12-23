package com.shale.desktop.runtime;

import static org.junit.jupiter.api.Assertions.*;
import java.lang.reflect.Proxy;
import java.sql.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class JdbcLeaseTest {
    private static <T> T fake(Class<T> type, Function<String,Object> call) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},
                (proxy,method,args)->call.apply(method.getName())));
    }

    @Test void interruptedTransactionCannotExecuteFetchOrImplicitlyCommitButCanRollBack() throws Exception {
        var allowed = new AtomicBoolean(true);
        var rollbacks = new AtomicInteger();
        var rs = fake(ResultSet.class, name -> true);
        var statement = fake(PreparedStatement.class, name -> switch(name) {
            case "executeQuery" -> rs;
            case "close" -> null;
            default -> throw new AssertionError(name);
        });
        var raw = fake(Connection.class, name -> switch(name) {
            case "prepareStatement" -> statement;
            case "rollback" -> rollbacks.incrementAndGet();
            case "close" -> null;
            default -> throw new AssertionError(name);
        });
        try(var c=JdbcLease.bind(raw,allowed::get); var s=c.prepareStatement("synthetic"); var rows=s.executeQuery()){
            assertSame(c,c.unwrap(Connection.class));
            assertTrue(rows.next());
            allowed.set(false);
            assertThrows(SQLException.class,rows::next);
            assertThrows(SQLException.class,s::executeUpdate);
            assertThrows(SQLException.class,c::commit);
            assertThrows(SQLException.class,()->c.setAutoCommit(true));
            c.rollback();
            assertEquals(1,rollbacks.get());
        }
    }
}
