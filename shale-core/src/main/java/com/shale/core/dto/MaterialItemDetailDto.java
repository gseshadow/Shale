package com.shale.core.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record MaterialItemDetailDto(long id, java.util.UUID publicId, Integer storageLocationId, String copyKind, Integer holderUserId, Integer holderContactId, Integer holderOrganizationId, String holderText, LocalDate expectedReturnDate, Integer dispositionByUserId, String trackingNumber, int shaleClientId, long caseId, Long materialRequestId, String materialRequestTitle, int materialTypeId, String materialTypeName, String materialTypeSystemKey, String format, String name, String description, Integer sourceContactId, String sourceContactDisplayName, Integer sourceOrganizationId, String sourceOrganizationName, String sourceText, int receivedByUserId, String receivedByDisplayName, LocalDateTime receivedAt, LocalDate relevantStartDate, LocalDate relevantEndDate, String completeness, Integer quantityCount, Integer pageCount, Integer fileCount, String storageLocation, Integer externalLinkId, String externalLinkDisplayName, String physicalCondition, String custodyStatus, LocalDateTime returnedOrReleasedAt, Integer returnedOrReleasedToContactId, String returnedOrReleasedToContactDisplayName, Integer returnedOrReleasedToOrganizationId, String returnedOrReleasedToOrganizationName, String returnedOrReleasedToText, String returnReleaseMethod, String returnReleaseNotes, LocalDateTime createdAt, int createdByUserId, LocalDateTime updatedAt, Integer updatedByUserId, byte[] rowVer) {
    public String getMaterialNumber() { return materialNumber(); }
    public String materialNumber() { return String.format(java.util.Locale.ROOT,"MAT-%06d",id); }
}
