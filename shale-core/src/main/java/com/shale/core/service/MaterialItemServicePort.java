package com.shale.core.service;

import com.shale.core.dto.*;
import java.time.*;
import java.util.*;

public interface MaterialItemServicePort {
    List<MaterialItemSummaryDto> listMaterialItems(long caseId, int shaleClientId);
    Optional<MaterialItemDetailDto> getMaterialItem(long caseId, long materialItemId, int shaleClientId, int actorUserId);
    MaterialItemDetailDto createMaterialItem(CreateMaterialItemCommand command);
    MaterialItemDetailDto updateMaterialItem(UpdateMaterialItemCommand command);
    MaterialItemDetailDto changeMaterialItemLocation(ChangeMaterialItemLocationCommand command);
    MaterialItemDetailDto linkMaterialItemToRequest(LinkMaterialItemToRequestCommand command);
    MaterialItemDetailDto unlinkMaterialItemFromRequest(UnlinkMaterialItemFromRequestCommand command);
    MaterialItemDetailDto releaseOrReturnMaterialItem(ReleaseOrReturnMaterialItemCommand command);
    record Location(Integer id,String name,String description,String color,String kind,int displayOrder,boolean active,byte[] rowVer) {}
    List<Location> locations(int tenant,int actor,boolean admin,Integer id,int offset);
    List<Location> selections(long caseId,int tenant,int actor,int offset);
    int saveLocation(int tenant,int actor,Location value);
    record Search(String title,Integer type,String format,String status,Integer location,Long request,LocalDate start,LocalDate end,int offset) {}
    List<MaterialItemSummaryDto> search(long caseId,int tenant,Search filter);
    enum FulfillmentChoice {
        UNCHANGED, PARTIAL, FULFILLED;
        public Optional<String> requestStatus(){
            return switch(this){
                case UNCHANGED -> Optional.empty();
                case PARTIAL -> Optional.of("PARTIALLY_RECEIVED");
                case FULFILLED -> Optional.of("FULLY_RECEIVED");
            };
        }
    }
    record Receive(CreateMaterialItemCommand item,UUID token,byte[] requestVersion,FulfillmentChoice choice) {
        public Receive {
            if(item==null || token==null) throw new IllegalArgumentException("Missing receipt");
            if(choice==null) choice=FulfillmentChoice.UNCHANGED;
            if(item.materialRequestId()==null && choice!=FulfillmentChoice.UNCHANGED)
                throw new IllegalArgumentException("A request is required for fulfillment");
            if(item.materialRequestId()!=null && (requestVersion==null || requestVersion.length!=8))
                throw new IllegalArgumentException("Reload the request");
        }
    }
    record Receipt(long id,byte[] requestVersion,boolean replayed) {
        public String materialNumber(){return String.format(Locale.ROOT,"MAT-%06d",id);}
    }
    record RequestCount(long requestId,int count){}
    Receipt receive(Receive command);
    List<RequestCount> requestCounts(long caseId,int tenant);
    record CustodyEvent(long eventId,String type,LocalDateTime effectiveAt,LocalDateTime recordedAt,int actor,Long correctsEventId,String previousState,String newState) {}
    record Transfer(int tenant,int actor,long caseId,long id,String status,Integer user,Integer contact,Integer organization,String holder,LocalDate expectedReturn,String correctionReason,byte[] version) {}
    MaterialItemDetailDto transfer(Transfer command);
    List<CustodyEvent> history(long caseId,long id,int tenant,long after);
    Optional<MaterialItemDetailDto> identify(long caseId,int tenant,String identifier);
    void softDeleteMaterialItem(SoftDeleteMaterialItemCommand command);

    record CreateMaterialItemCommand(int shaleClientId, int actorUserId, long caseId, Long materialRequestId, int materialTypeId, String format, String name, String description, Integer sourceContactId, Integer sourceOrganizationId, String sourceText, int receivedByUserId, LocalDateTime receivedAt, LocalDate relevantStartDate, LocalDate relevantEndDate, String completeness, Integer quantityCount, Integer pageCount, Integer fileCount, String storageLocation, Integer externalLinkId, String physicalCondition, String custodyStatus, Integer storageLocationId, String copyKind) {
        public CreateMaterialItemCommand(int shaleClientId, int actorUserId, long caseId, Long materialRequestId, int materialTypeId, String format, String name, String description, Integer sourceContactId, Integer sourceOrganizationId, String sourceText, int receivedByUserId, LocalDateTime receivedAt, LocalDate relevantStartDate, LocalDate relevantEndDate, String completeness, Integer quantityCount, Integer pageCount, Integer fileCount, String storageLocation, Integer externalLinkId, String physicalCondition, String custodyStatus) {
            this(shaleClientId, actorUserId, caseId, materialRequestId, materialTypeId, format, name, description, sourceContactId, sourceOrganizationId, sourceText, receivedByUserId, receivedAt, relevantStartDate, relevantEndDate, completeness, quantityCount, pageCount, fileCount, storageLocation, externalLinkId, physicalCondition, custodyStatus, null, null);
        }
        public CreateMaterialItemCommand {
            if(receivedAt==null) receivedAt=LocalDateTime.now(java.time.ZoneOffset.UTC);
            if(receivedByUserId==0) receivedByUserId=actorUserId;
            if(quantityCount==null) quantityCount=1;
            if(custodyStatus==null) custodyStatus="IN_FIRM_CUSTODY";
            if(completeness==null) completeness="UNKNOWN";
            if(sourceContactId==null && sourceOrganizationId==null && (sourceText==null || sourceText.isBlank())) sourceText="Unknown";
        }
    }
    /** Omitted change preserves the association. An explicit object with a null id clears it. */
    record RequestAssociation(Long requestId) {}

    static boolean terminalReceipt(String status) {
        if (status == null) return false;
        return switch (status.strip().toUpperCase(java.util.Locale.ROOT).replace(' ', '_')) {
            case "CLOSED", "CANCELLED", "CANCELED", "FULLY_RECEIVED", "COMPLETED", "FULFILLED" -> true;
            default -> false;
        };
    }

    record UpdateMaterialItemCommand(int shaleClientId, int actorUserId, long caseId, long materialItemId, int materialTypeId, String format, String name, String description, Integer sourceContactId, Integer sourceOrganizationId, String sourceText, LocalDate relevantStartDate, LocalDate relevantEndDate, String completeness, Integer quantityCount, Integer pageCount, Integer fileCount, String physicalCondition, byte[] expectedRowVer, String copyKind, RequestAssociation association) {
        public UpdateMaterialItemCommand(int shaleClientId, int actorUserId, long caseId, long materialItemId, int materialTypeId, String format, String name, String description, Integer sourceContactId, Integer sourceOrganizationId, String sourceText, LocalDate relevantStartDate, LocalDate relevantEndDate, String completeness, Integer quantityCount, Integer pageCount, Integer fileCount, String physicalCondition, byte[] expectedRowVer, String copyKind) {
            this(shaleClientId, actorUserId, caseId, materialItemId, materialTypeId, format, name, description, sourceContactId, sourceOrganizationId, sourceText, relevantStartDate, relevantEndDate, completeness, quantityCount, pageCount, fileCount, physicalCondition, expectedRowVer, copyKind, null);
        }
        public UpdateMaterialItemCommand(int shaleClientId, int actorUserId, long caseId, long materialItemId, int materialTypeId, String format, String name, String description, Integer sourceContactId, Integer sourceOrganizationId, String sourceText, LocalDate relevantStartDate, LocalDate relevantEndDate, String completeness, Integer quantityCount, Integer pageCount, Integer fileCount, String physicalCondition, byte[] expectedRowVer) {
            this(shaleClientId, actorUserId, caseId, materialItemId, materialTypeId, format, name, description, sourceContactId, sourceOrganizationId, sourceText, relevantStartDate, relevantEndDate, completeness, quantityCount, pageCount, fileCount, physicalCondition, expectedRowVer, null);
        }
    }
    record ChangeMaterialItemLocationCommand(int shaleClientId, int actorUserId, long caseId, long materialItemId, String storageLocation, Integer externalLinkId, byte[] expectedRowVer, Integer storageLocationId) {
        public ChangeMaterialItemLocationCommand(int shaleClientId, int actorUserId, long caseId, long materialItemId, String storageLocation, Integer externalLinkId, byte[] expectedRowVer) {
            this(shaleClientId, actorUserId, caseId, materialItemId, storageLocation, externalLinkId, expectedRowVer, null);
        }
    }
    record LinkMaterialItemToRequestCommand(int shaleClientId, int actorUserId, long caseId, long materialItemId, long materialRequestId, byte[] expectedRowVer) {}
    record UnlinkMaterialItemFromRequestCommand(int shaleClientId, int actorUserId, long caseId, long materialItemId, byte[] expectedRowVer) {}
    record ReleaseOrReturnMaterialItemCommand(int shaleClientId, int actorUserId, long caseId, long materialItemId, String custodyStatus, LocalDateTime returnedOrReleasedAt, Integer returnedOrReleasedToContactId, Integer returnedOrReleasedToOrganizationId, String returnedOrReleasedToText, String returnReleaseMethod, String returnReleaseNotes, byte[] expectedRowVer, String trackingNumber) {
        public ReleaseOrReturnMaterialItemCommand(int shaleClientId, int actorUserId, long caseId, long materialItemId, String custodyStatus, LocalDateTime returnedOrReleasedAt, Integer returnedOrReleasedToContactId, Integer returnedOrReleasedToOrganizationId, String returnedOrReleasedToText, String returnReleaseMethod, String returnReleaseNotes, byte[] expectedRowVer) {
            this(shaleClientId, actorUserId, caseId, materialItemId, custodyStatus, returnedOrReleasedAt, returnedOrReleasedToContactId, returnedOrReleasedToOrganizationId, returnedOrReleasedToText, returnReleaseMethod, returnReleaseNotes, expectedRowVer, null);
        }
    }
    record SoftDeleteMaterialItemCommand(int shaleClientId, int actorUserId, long caseId, long materialItemId, byte[] expectedRowVer) {}
}
