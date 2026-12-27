package com.shale.data.runtime;

import com.shale.core.model.User;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.function.Function;

/**
 * Provides runtime (tenant-aware) connections with RLS session context. Call
 * initialize(...) after login, then use getConnection().
 */
public final class RuntimeSessionService {
	private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(RuntimeSessionService.class);

	private final DataSource runtimeDs;
	private volatile int shaleClientId = -1;
	private volatile int userId = -1;

	public RuntimeSessionService(DataSource runtimeDs) {
		this.runtimeDs = runtimeDs;
	}

	/** Initialize using explicit ids (called once after login). */
	public void initialize(int shaleClientId, int userId) {
		this.shaleClientId = shaleClientId;
		this.userId = userId;
	}

	/** Convenience overload */
	public void initialize(User user) {
		if (user == null)
			throw new IllegalArgumentException("user cannot be null");
		initialize(user.getShaleClientId(), user.getId());
	}

	/** Clear on logout */
	public void clear() {
		this.shaleClientId = -1;
		this.userId = -1;
	}

	public boolean isInitialized() {
		return shaleClientId > 0;
	}

	public Connection getConnection() throws SQLException {
        return getConnection(0);
    }

    /** Explicit bounded setup for internal integration leases; ordinary callers retain their contract. */
    public Connection getConnection(int setupTimeoutSeconds) throws SQLException {
        return getConnection(setupTimeoutSeconds, null);
    }

    /** Optionally translate a JDBC setup failure after the uninitialized connection is closed. */
    public Connection getConnection(int setupTimeoutSeconds,
            Function<SQLException, ? extends RuntimeException> setupFailure) throws SQLException {
        if (setupTimeoutSeconds < 0 || setupTimeoutSeconds > 5) throw new IllegalArgumentException("Bounded setup timeout required.");
		if (!isInitialized()) {
			throw new IllegalStateException("RuntimeSessionService not initialized.");
		}

		long started = com.shale.core.util.PerformanceLogging.start();
		Connection c = runtimeDs.getConnection();
		com.shale.contracts.SearchPerformance.log(LOG, "connection_acquisition", 0, "runtime", 0,
				com.shale.core.util.PerformanceLogging.elapsedMs(started));
		started = com.shale.core.util.PerformanceLogging.start();
		try {
			try (PreparedStatement ps = c.prepareStatement(
					"EXEC sys.sp_set_session_context @key=N'ShaleClientId', @value=?")) {
				if (setupTimeoutSeconds > 0) ps.setQueryTimeout(setupTimeoutSeconds);
				ps.setInt(1, shaleClientId);
				ps.execute();
			}
			try (PreparedStatement ps = c.prepareStatement(
					"EXEC sys.sp_set_session_context @key=N'PrincipalUserId', @value=?")) {
				if (setupTimeoutSeconds > 0) ps.setQueryTimeout(setupTimeoutSeconds);
				ps.setInt(1, userId);
				ps.execute();
			}
			com.shale.contracts.SearchPerformance.log(LOG, "session_context_setup", 0, "runtime", 0,
					com.shale.core.util.PerformanceLogging.elapsedMs(started));
			return c;
		} catch (SQLException | RuntimeException ex) {
			try { c.close(); } catch (SQLException closeFailure) { ex.addSuppressed(closeFailure); }
			if (setupFailure != null && ex instanceof SQLException sql) throw setupFailure.apply(sql);
			throw ex;
		}
	}

}
