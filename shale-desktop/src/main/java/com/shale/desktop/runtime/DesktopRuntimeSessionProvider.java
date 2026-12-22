package com.shale.desktop.runtime;

import com.shale.core.runtime.DbSessionProvider;
import com.shale.data.runtime.RuntimeSessionService;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;

public final class DesktopRuntimeSessionProvider implements DbSessionProvider {

	private RuntimeSessionService runtime;
    private java.util.function.BooleanSupplier authorized=()->true;
    public synchronized void guard(java.util.function.BooleanSupplier guard){authorized=guard;}

	public synchronized void setRuntime(RuntimeSessionService runtime) {
		this.runtime = Objects.requireNonNull(runtime, "runtime");
	}

	public synchronized void clear() {
		this.runtime = null;authorized=()->true;
	}

	@Override
	public synchronized Connection requireConnection() {
		if (runtime == null) {
			throw new IllegalStateException("Database access requested before login");
		}
		try {
			if(!authorized.getAsBoolean())throw new IllegalStateException("Authentication interrupted. Waiting for reconnection.");
            return runtime.getConnection();
		} catch (SQLException e) {
			e.printStackTrace();
			return null;
		}
	}
}
