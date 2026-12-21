package com.shale.core.dto;

import java.time.LocalDateTime;

public record MaterialItemSummaryDto(long id, java.util.UUID publicId, int shaleClientId, long caseId, Long materialRequestId, int materialTypeId, String materialTypeName, String materialTypeSystemKey, String format, String name, Integer receivedByUserId, String receivedByDisplayName, LocalDateTime receivedAt, String completeness, Integer quantityCount, Integer pageCount, Integer fileCount, String custodyStatus, LocalDateTime updatedAt, byte[] rowVer) {
    public String getMaterialNumber() { return materialNumber(); }
    public String materialNumber() { return String.format(java.util.Locale.ROOT,"MAT-%06d",id); }
}
