package com.shale.server.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.shale.contracts.CaseProfile;
import java.sql.*;
import org.junit.jupiter.api.Test;

class CaseSectionReaderTest {
    private CaseProfile.Section page(CaseProfile.Part part, int offset, int size, int changed) throws Exception {
        var c = mock(Connection.class);
        var ps = mock(PreparedStatement.class);
        var rs = mock(ResultSet.class);
        when(c.prepareStatement(contains("ORDER BY"))).thenReturn(ps);
        when(ps.executeQuery()).thenReturn(rs);
        int[] row = {0};
        when(rs.next()).thenAnswer(i -> ++row[0] <= size);
        when(rs.getLong(1)).thenAnswer(i -> (long)(row[0] == changed ? 1000 : row[0]));
        when(rs.getString(2)).thenReturn("same caption");
        return CaseSectionReader.read(c,1,2,part,offset);
    }

    @Test void oversizedStatusDictionaryDoesNotTruncateOrBlockDashboardCards() {
        var rows = java.util.Collections.nCopies(1505, "status");
        assertSame(rows, DashboardController.caseStatusDictionary(rows));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> DashboardController.caseStatusDictionary(java.util.Collections.nCopies(5001, "status")));
    }

    @Test void identityChangesOutsidePageInvalidateContinuationEvenForEqualLabels() throws Exception {
        for (var part : CaseProfile.Part.values()) {
            var first = page(part,0,81,0);
            assertTrue(first.more());
            assertEquals(40,first.rows().size());
            assertEquals(first.revision(),page(part,40,81,0).revision());
            var last = page(part,80,81,0);
            assertFalse(last.more());
            assertEquals(1,last.rows().size());
            assertNotEquals(first.revision(),page(part,40,81,1).revision());
            assertTrue(page(part,0,0,0).rows().isEmpty());
        }
    }
}
