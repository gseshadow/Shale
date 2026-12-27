package com.shale.server.controller;

import com.shale.contracts.CaseProfile;
import java.sql.*;
import java.util.ArrayList;

/** Fixed, read-only summaries. Case visibility and read audit belong to the enclosing transaction. */
final class CaseSectionReader {
    static CaseProfile.Section read(Connection c, int tenant, int id, CaseProfile.Part part, int offset)
            throws SQLException {
        String query = switch (part) {
            case DATES -> """
                SELECT d.Id, CONCAT(CONVERT(varchar(16),d.StartsAt,120),'  ',t.Name,'  ',d.Title) AS Caption
                FROM dbo.CaseDates d JOIN dbo.CaseDateTypes t ON t.Id=d.CaseDateTypeId
                  AND (t.ShaleClientId=d.ShaleClientId OR t.ShaleClientId IS NULL)
                WHERE d.ShaleClientId=? AND d.CaseId=? AND d.IsDeleted=0 ORDER BY d.StartsAt,d.Id
                """;
            case TEAM -> """
                SELECT m.Id, CONCAT(u.name_first,' ',u.name_last) AS Caption
                FROM dbo.ActiveCaseUsers m JOIN dbo.Users u ON u.Id=m.UserId AND u.ShaleClientId=m.ShaleClientId
                WHERE m.ShaleClientId=? AND m.CaseId=? ORDER BY u.name_last,u.name_first,m.Id
                """;
            case PARTIES -> """
                SELECT a.Id, COALESCE(o.Name,NULLIF(LTRIM(RTRIM(CONCAT(p.FirstName,' ',p.LastName))),''),'Unnamed party') AS Caption
                FROM dbo.ActiveCaseParties a JOIN dbo.Cases c ON c.Id=a.CaseId
                LEFT JOIN dbo.Contacts p ON p.Id=a.ContactId AND p.ShaleClientId=c.ShaleClientId
                LEFT JOIN dbo.Organizations o ON o.Id=a.OrganizationId AND o.ShaleClientId=c.ShaleClientId
                WHERE c.ShaleClientId=? AND c.Id=? ORDER BY Caption,a.Id
                """;
            case HISTORY -> """
                SELECT h.Id, CONCAT(CONVERT(varchar(16),h.EffectiveDate,120),'  ',s.Name) AS Caption
                FROM dbo.CaseStatuses h JOIN dbo.Statuses s ON h.StatusId=s.Id
                WHERE s.ShaleClientId=? AND h.CaseId=? ORDER BY h.EffectiveDate DESC,h.Id DESC
                """;
            case STATUSES -> "SELECT Id, Name AS Caption FROM dbo.Statuses WHERE ShaleClientId=? ORDER BY SortOrder,Name,Id";
            case PRACTICE_AREAS -> "SELECT Id, Name AS Caption FROM dbo.PracticeAreas WHERE ShaleClientId=? AND IsDeleted=0 AND IsActive=1 ORDER BY Name,Id";
        };
        // Stream the ordered projection under the caller's serializable transaction.
        // Include stable identities so duplicate labels cannot hide insertions or moves.
        java.security.MessageDigest digest;
        try { digest = java.security.MessageDigest.getInstance("SHA-256"); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
        try (var ps = c.prepareStatement(query)) {
            ps.setQueryTimeout(20);
            ps.setInt(1, tenant);
            int i = 2;
            if (part != CaseProfile.Part.STATUSES && part != CaseProfile.Part.PRACTICE_AREAS) ps.setInt(i++,id);
            var rows = new ArrayList<String>(40);
            var header = java.nio.ByteBuffer.allocate(12);
            long index = 0;
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    String caption = rs.getString(2);
                    byte[] bytes = caption.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    digest.update(header.clear().putLong(rs.getLong(1)).putInt(bytes.length).array());
                    digest.update(bytes);
                    if (index++ >= offset && rows.size() < 40) rows.add(caption);
                }
            }
            return new CaseProfile.Section(id,part,offset,rows,index > offset + 40L,
                    java.util.HexFormat.of().formatHex(digest.digest()));
        }
    }
}
