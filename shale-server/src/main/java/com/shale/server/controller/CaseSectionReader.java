package com.shale.server.controller;

import com.shale.data.dao.CaseProfile;
import java.sql.*;
import java.util.ArrayList;

/** Fixed, read-only summaries. Case visibility and read audit belong to the enclosing transaction. */
final class CaseSectionReader {
    static CaseProfile.Section read(Connection c, int tenant, int id, CaseProfile.Part part, int offset)
            throws SQLException {
        String query = switch (part) {
            case DATES -> """
                SELECT CONCAT(CONVERT(varchar(16),d.StartsAt,120),'  ',t.Name,'  ',d.Title) AS Caption
                FROM dbo.CaseDates d JOIN dbo.CaseDateTypes t ON t.Id=d.CaseDateTypeId
                  AND (t.ShaleClientId=d.ShaleClientId OR t.ShaleClientId IS NULL)
                WHERE d.ShaleClientId=? AND d.CaseId=? AND d.IsDeleted=0 ORDER BY d.StartsAt,d.Id
                """;
            case TEAM -> """
                SELECT CONCAT(u.name_first,' ',u.name_last) AS Caption
                FROM dbo.ActiveCaseUsers m JOIN dbo.Users u ON u.Id=m.UserId AND u.ShaleClientId=m.ShaleClientId
                WHERE m.ShaleClientId=? AND m.CaseId=? ORDER BY u.name_last,u.name_first,m.Id
                """;
            case PARTIES -> """
                SELECT COALESCE(o.Name,NULLIF(LTRIM(RTRIM(CONCAT(p.FirstName,' ',p.LastName))),''),'Unnamed party') AS Caption
                FROM dbo.ActiveCaseParties a JOIN dbo.Cases c ON c.Id=a.CaseId
                LEFT JOIN dbo.Contacts p ON p.Id=a.ContactId AND p.ShaleClientId=c.ShaleClientId
                LEFT JOIN dbo.Organizations o ON o.Id=a.OrganizationId AND o.ShaleClientId=c.ShaleClientId
                WHERE c.ShaleClientId=? AND c.Id=? ORDER BY Caption,a.Id
                """;
            case HISTORY -> """
                SELECT CONCAT(CONVERT(varchar(16),h.EffectiveDate,120),'  ',s.Name) AS Caption
                FROM dbo.CaseStatuses h JOIN dbo.Statuses s ON h.StatusId=s.Id
                WHERE s.ShaleClientId=? AND h.CaseId=? ORDER BY h.EffectiveDate DESC,h.Id DESC
                """;
            case STATUSES -> "SELECT Name AS Caption FROM dbo.Statuses WHERE ShaleClientId=? ORDER BY SortOrder,Name,Id";
            case PRACTICE_AREAS -> "SELECT Name AS Caption FROM dbo.PracticeAreas WHERE ShaleClientId=? AND IsDeleted=0 AND IsActive=1 ORDER BY Name,Id";
        };
        try (var ps = c.prepareStatement(query + " OFFSET ? ROWS FETCH NEXT 41 ROWS ONLY")) {
            ps.setInt(1, tenant);
            int i = 2;
            if (part != CaseProfile.Part.STATUSES && part != CaseProfile.Part.PRACTICE_AREAS) ps.setInt(i++,id);
            ps.setInt(i, offset);
            var rows = new ArrayList<String>();
            try (var rs = ps.executeQuery()) {
                while (rs.next()) rows.add(rs.getString(1));
            }
            boolean more = rows.size() > 40;
            if (more) rows.removeLast();
            return new CaseProfile.Section(id,part,offset,rows,more);
        }
    }
}
