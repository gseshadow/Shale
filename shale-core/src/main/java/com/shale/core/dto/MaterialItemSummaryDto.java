package com.shale.core.dto;

import java.time.LocalDateTime;

public record MaterialItemSummaryDto(long id, java.util.UUID publicId, int shaleClientId, long caseId, Long materialRequestId, int materialTypeId, String materialTypeName, String materialTypeSystemKey, String format, String name, Integer receivedByUserId, String receivedByDisplayName, LocalDateTime receivedAt, String completeness, Integer quantityCount, Integer pageCount, Integer fileCount, String custodyStatus, LocalDateTime updatedAt, byte[] rowVer, Card card) {
    public record Card(String typeColor,String source,String location,String details,String holder,
                       java.time.LocalDate expected,String request,String preview,String receiverColor,Integer locationId,Integer contactId,Integer organizationId) {}
    public MaterialItemSummaryDto(long id, java.util.UUID publicId, int shaleClientId, long caseId, Long materialRequestId, int materialTypeId, String materialTypeName, String materialTypeSystemKey, String format, String name, Integer receivedByUserId, String receivedByDisplayName, LocalDateTime receivedAt, String completeness, Integer quantityCount, Integer pageCount, Integer fileCount, String custodyStatus, LocalDateTime updatedAt, byte[] rowVer) {
        this(id, publicId, shaleClientId, caseId, materialRequestId, materialTypeId, materialTypeName, materialTypeSystemKey, format, name, receivedByUserId, receivedByDisplayName, receivedAt, completeness, quantityCount, pageCount, fileCount, custodyStatus, updatedAt, rowVer,null);
    }
    public String getMaterialNumber() { return materialNumber(); }
    public String materialNumber() { return String.format(java.util.Locale.ROOT,"MAT-%06d",id); }
}
