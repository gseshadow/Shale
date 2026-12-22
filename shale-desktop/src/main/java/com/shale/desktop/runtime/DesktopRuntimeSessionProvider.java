package com.shale.desktop.runtime;

import com.shale.core.runtime.DbSessionProvider;
import com.shale.data.runtime.RuntimeSessionService;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

public final class DesktopRuntimeSessionProvider implements DbSessionProvider {
    private RuntimeSessionService runtime;
    private BooleanSupplier authorized = () -> true;
    private LongSupplier interruptions = () -> 0L;
    private volatile long generation;

    public synchronized void guard(BooleanSupplier guard) {
        guard(guard, () -> 0L);
    }

    public synchronized void guard(BooleanSupplier guard, LongSupplier counter) {
        generation++;
        authorized = Objects.requireNonNull(guard);
        interruptions = Objects.requireNonNull(counter);
    }

    public synchronized void setRuntime(RuntimeSessionService runtime) {
        generation++;
        this.runtime = Objects.requireNonNull(runtime, "runtime");
    }

    public synchronized void clear() {
        generation++;
        runtime = null;
        authorized = () -> true;
        interruptions = () -> 0L;
    }

    @Override
    public synchronized Connection requireConnection() {
        if (runtime == null) throw new IllegalStateException("Database access requested before login");
        long login = generation;
        var guard = authorized;
        var counter = interruptions;
        long epoch = counter.getAsLong();
        BooleanSupplier valid = () -> generation == login && guard.getAsBoolean() && counter.getAsLong() == epoch;
        if (!valid.getAsBoolean()) throw new IllegalStateException("Authentication interrupted. Waiting for reconnection.");
        try {
            Connection connection = runtime.getConnection();
            if (!valid.getAsBoolean()) {
                connection.close();
                throw new IllegalStateException("Authentication interrupted during connection setup.");
            }
            return JdbcLease.bind(connection, valid);
        } catch (SQLException e) {
            throw new IllegalStateException("Database connection unavailable.", e);
        }
    }
}
