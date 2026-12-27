package com.shale.data.service;

import com.shale.core.service.CaseServicePort;
import com.shale.core.dto.*;
import java.util.Optional;

/** Server-only minimized reads enlisted in an existing authorized transaction. */
public interface JdbcCaseServicePort extends CaseServicePort {
    default MinimizedCasePage searchMinimizedCases(java.sql.Connection connection, String query,
            int tenant, int actor, int page, int size) throws java.sql.SQLException {
        throw new UnsupportedOperationException("Implement connection-scoped minimized search.");
    }
    default Optional<MinimizedCaseOverview> readMinimizedCaseOverview(java.sql.Connection connection,
            long caseId, int tenant, int actor) throws java.sql.SQLException {
        throw new UnsupportedOperationException("Implement connection-scoped audited Overview.");
    }
}
