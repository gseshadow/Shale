package com.shale.desktop.runtime;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.*;
import java.util.function.BooleanSupplier;

/** Check each driver call. Never close a connection from a timer or interrupt a running SQL operation. */
final class JdbcLease {
    private final BooleanSupplier valid;
    private final Connection physical;
    private final Connection connection;

    private JdbcLease(Connection physical, BooleanSupplier valid) {
        this.valid = valid;
        this.physical = physical;
        connection = wrap(physical, Connection.class);
    }

    static Connection bind(Connection physical, BooleanSupplier valid) {
        return new JdbcLease(physical, valid).connection;
    }

    private <T> T wrap(T target, Class<T> api) {
        return api.cast(Proxy.newProxyInstance(api.getClassLoader(), new Class<?>[]{api}, (proxy, method, args) -> {
            String name = method.getName();
            if (method.getDeclaringClass() == Object.class) {
                return switch (name) {
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    default -> "Desktop " + api.getSimpleName();
                };
            }
            // Restoring auto-commit can implicitly commit. Only allow rollback and disposal after loss.
            boolean cleanup = name.equals("close") || name.equals("isClosed") || name.equals("free")
                    || (name.equals("rollback") && args == null);
            if (!cleanup && !valid.getAsBoolean())
                throw new SQLInvalidAuthorizationSpecException("Desktop authentication interrupted", "28000");
            if (name.equals("isWrapperFor")) return ((Class<?>) args[0]).isInstance(proxy);
            if (name.equals("unwrap")) {
                if (((Class<?>) args[0]).isInstance(proxy)) return proxy;
                throw new SQLException("Driver unwrapping is unavailable");
            }
            try {
                Object value = method.invoke(target, args);
                if (value == null) return null;
                if (value == physical || value instanceof Connection) return connection;
                if (value instanceof CallableStatement v) return wrap(v, CallableStatement.class);
                if (value instanceof PreparedStatement v) return wrap(v, PreparedStatement.class);
                if (value instanceof Statement v) return wrap(v, Statement.class);
                if (value instanceof ResultSet v) return wrap(v, ResultSet.class);
                if (value instanceof DatabaseMetaData v) return wrap(v, DatabaseMetaData.class);
                if (value instanceof Blob v) return wrap(v, Blob.class);
                if (value instanceof NClob v) return wrap(v, NClob.class);
                if (value instanceof Clob v) return wrap(v, Clob.class);
                if (value instanceof SQLXML v) return wrap(v, SQLXML.class);
                return value;
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        }));
    }
}
