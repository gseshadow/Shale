package com.shale.contracts;

import com.shale.core.service.ContactServicePort.DefinitionCategory;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;

public interface ContactRecords {
    public record PagedResult<T>(List<T> items, int page, int pageSize, long total) {
    }

    public record DirectoryContactRow(
            int id,
            String firstName,
            String lastName,
            String displayName,
            String email,
            String phone,
            List<String> credentialAbbreviations,
            List<ClassificationPresentationRow> classifications
    ) {
        public DirectoryContactRow {
            credentialAbbreviations = credentialAbbreviations == null ? List.of() : List.copyOf(credentialAbbreviations);
            classifications = List.copyOf(Objects.requireNonNull(classifications, "classifications"));
        }
    }

    public record ContactCardSummaryRow(
            int id,
            String displayName,
            String email,
            String phone,
            List<String> credentialAbbreviations,
            List<ClassificationPresentationRow> classifications
    ) {
        public ContactCardSummaryRow { credentialAbbreviations = List.copyOf(credentialAbbreviations); classifications=List.copyOf(classifications); }
    }

    public record ClassificationPresentationRow(DefinitionCategory category, int definitionId, String label,
            String color, int displayOrder) { }

    public record ContactDetailRow(
            int id,
            int shaleClientId,
            String name,
            String firstName,
            String lastName,
            String displayName,
            String email,
            String phone,
            String address,
            LocalDate dateOfBirth,
            String condition,
            String notes,
            boolean deceased,
            boolean client,
            boolean deleted,
            Instant updatedAt
    ,String phoneExtension) {
        public ContactDetailRow(
            int id,
            int shaleClientId,
            String name,
            String firstName,
            String lastName,
            String displayName,
            String email,
            String phone,
            String address,
            LocalDate dateOfBirth,
            String condition,
            String notes,
            boolean deceased,
            boolean client,
            boolean deleted,
            Instant updatedAt
    ){this(id,shaleClientId,name,firstName,lastName,displayName,email,phone,address,dateOfBirth,condition,notes,deceased,client,deleted,updatedAt,null);}

    }

    public record ContactProfileUpdateRequest(
            int contactId,
            int shaleClientId,
            Integer actorUserId,
            String name,
            String firstName,
            String lastName,
            String email,
            String phone,
            String address,
            LocalDate dateOfBirth,
            String condition,
            boolean deceased,
            boolean client
    ,Instant expectedUpdatedAt,com.shale.core.validation.ValueUpdate phoneUpdate,com.shale.core.validation.ValueUpdate emailUpdate) {
        public ContactProfileUpdateRequest(
            int contactId,
            int shaleClientId,
            Integer actorUserId,
            String name,
            String firstName,
            String lastName,
            String email,
            String phone,
            String address,
            LocalDate dateOfBirth,
            String condition,
            boolean deceased,
            boolean client
    ){this(contactId,shaleClientId,actorUserId,name,firstName,lastName,email,phone,address,dateOfBirth,condition,deceased,client,null,null,null);}

    }

    public record DefinitionRow(int id, String systemKey, String name, String description, String color,
            int sortOrder, boolean active, boolean deleted) {
    }

    public record CredentialDefinitionRow(int id, String systemKey, String name, String abbreviation,
            String description, String color, int sortOrder, boolean active, boolean deleted) {
    }

    public record AdministrationDefinitionRow(DefinitionCategory category, int id, Integer shaleClientId,
            String systemKey, String name, String abbreviation, String description, String color, int sortOrder,
            boolean active, boolean deleted, byte[] rowVer) {
        public AdministrationDefinitionRow { rowVer = rowVer == null ? null : rowVer.clone(); }
        @Override public byte[] rowVer() { return rowVer == null ? null : rowVer.clone(); }
    }

    public record AssignedDefinitionRow(long assignmentId, DefinitionRow definition, boolean historical, byte[] rowVer) {
        public AssignedDefinitionRow { rowVer=rowVer==null?null:rowVer.clone(); }
        @Override public byte[] rowVer(){return rowVer==null?null:rowVer.clone();}
    }

    public record AssignedCredentialRow(long assignmentId, CredentialDefinitionRow definition,
            int displayOrder, boolean historical, byte[] rowVer) {
        public AssignedCredentialRow { rowVer=rowVer==null?null:rowVer.clone(); }
        @Override public byte[] rowVer(){return rowVer==null?null:rowVer.clone();}
    }

    public record ClassificationProfileRow(int contactId, int shaleClientId, String prefix,
            String firstName, String middleName, String lastName, String preferredName, String suffix,
            String legacyDisplayName, java.time.LocalDate dateOfBirth, String condition, String notes, boolean deceased,
            Instant contactUpdatedAt, List<AssignedDefinitionRow> contactTypes,
            List<AssignedDefinitionRow> specialties, List<AssignedCredentialRow> credentials,
            List<ContactPhoneNumberRow> phoneNumbers, List<ContactEmailAddressRow> emailAddresses,
            List<ContactAddressRow> addresses) {
    }

    public record ContactPhoneNumberRow(long id,String kind,String displayNumber,String normalizedNumber,
            String extension,boolean primary,int sortOrder,boolean deleted,Instant createdAt,Instant updatedAt,byte[] rowVer){
        public ContactPhoneNumberRow{rowVer=rowVer==null?null:rowVer.clone();}@Override public byte[] rowVer(){return rowVer==null?null:rowVer.clone();}}

    public record ContactEmailAddressRow(long id,String kind,String emailAddress,String normalizedEmail,
            boolean primary,int sortOrder,boolean deleted,Instant createdAt,Instant updatedAt,byte[] rowVer){
        public ContactEmailAddressRow{rowVer=rowVer==null?null:rowVer.clone();}@Override public byte[] rowVer(){return rowVer==null?null:rowVer.clone();}}

    public record ContactAddressRow(long id,String kind,String addressLine1,String addressLine2,String city,
            String stateOrProvince,String postalCode,String countryCode,String legacyAddressText,boolean primary,
            int sortOrder,boolean deleted,Instant createdAt,Instant updatedAt,byte[] rowVer){
        public ContactAddressRow{rowVer=rowVer==null?null:rowVer.clone();}@Override public byte[] rowVer(){return rowVer==null?null:rowVer.clone();}}

    public record RelatedCaseRow(
            long id,
            String name,
            LocalDate intakeDate,
            LocalDate statuteOfLimitationsDate,
            LocalDate tortClaimsNoticeDeadline,
            String responsibleAttorneyName,
            String responsibleAttorneyColor,
            Boolean nonEngagementLetterSent,
            String primaryStatusName,
            String primaryStatusColor,
            String practiceAreaColor,
            String partyRoleName,
            String side,
            boolean primary,
            String notes
    ) {
    }

    public record CreateContactRequest(
            int shaleClientId,
            Integer actorUserId,
            String name,
            String firstName,
            String lastName,
            String email,
            String phone,
            String address,
            LocalDate dateOfBirth,
            String condition,
            boolean deceased,
            boolean client
    ) {
    }

    List<DirectoryContactRow> searchContacts(int shaleClientId, String query);

    ContactDetailRow findById(int contactId);

    ContactDetailRow findById(int contactId, int shaleClientId);

    boolean updateBasicProfile(ContactProfileUpdateRequest request);

    int createContact(CreateContactRequest request);

    boolean softDeleteContact(int contactId, int shaleClientId);

    public static String formatTimestamp(Instant timestamp) {
        if (timestamp == null) {
            return "—";
        }
        return java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a")
                .withZone(ZoneId.systemDefault())
                .format(timestamp);
    }
    List<DirectoryContactRow> searchContacts(int tenant, String query, SuggestionBounds bounds);
}
