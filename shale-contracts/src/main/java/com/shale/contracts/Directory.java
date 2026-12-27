package com.shale.contracts;

import com.shale.core.dto.*;
import com.shale.core.model.Organization;
import com.shale.core.service.ContactServicePort.*;
import com.shale.core.service.OrganizationServicePort.*;
import java.util.*;

/** Shared, typed workspace payloads. Tenant and actor are never taken from a search. */
public final class Directory {
    private Directory() {}

    /** Never merge pages from different committed directory states. */
    public static final class Changed extends RuntimeException {
        public Changed() { super("Directory results changed. Restart the list."); }
    }

    public static final class Cursor {
        private String revision;
        public synchronized void accept(int position,String current) {
            if(current==null || current.isBlank()) throw new Changed();
            if(position==0) revision=current;
            else if(!current.equals(revision)) throw new Changed();
        }
    }
    public record Contacts(int page, int size, String text, DirectoryFilters filters) {}
    public record Options(List<Definition> types, List<Definition> specialties, List<CredentialDefinition> credentials) {}
    public record Organizations(OrganizationRows.PagedResult<OrganizationRows.DirectoryOrganizationRow> page,
            Map<Integer,OrganizationRows.OrganizationCardPresentation> cards) {}
    public record Types(List<OrganizationRows.OrganizationTypeDefinitionRow> items) {}
    public record Related(List<CaseSummaryRecords.RelatedCaseRow> cases,
            Map<Long,List<SelectedCaseDateOccurrenceDto>> dates, boolean more) {}
    public record Person(ContactRecords.ContactDetailRow detail, ClassificationProfile profile,
            Related related) {}
    public record SharedLinks(List<ContactSharedCaseLinkDto> rows) {}
    public record Firm(Organization detail, byte[] version, OrganizationTypeProfile types,
            OrganizationStructuredContactProfile methods, Related related) {}
    public record Definitions(List<OrganizationTypeDefinition> items) {}
    public record Query(String text, int page, SuggestionRecords.Category category, Long id) {}
    public record Matches(List<CaseSummaryRecords.SearchCaseRow> cases,
            List<CaseSummaryRecords.DeletedCaseRow> deletedCases,
            Map<Long,List<SelectedCaseDateOccurrenceDto>> caseCardDates,
            List<ContactRecords.DirectoryContactRow> contacts, List<Organization> organizations,
            List<UserRecords.DirectoryUserRow> users, List<TaskRecords.GlobalSearchTaskRow> tasks,
            List<CalendarEventRecords.GlobalSearchCalendarEventRow> calendarEvents, boolean more) {}
    public record OrganizationEdit(int id, byte[] version, OrganizationFields fields,
            List<StagedOrganizationTypeAssignment> assignments, StructuredContactMutation methods) {}
    public record Remove(int id, byte[] version, java.time.Instant updated) {}
    public record Entry(int id,String name,String phone,String email) {
        public Entry(int id,String name){this(id,name,null,null);}
    }
    public record Links(List<Entry> entries,boolean more) {}
    public record Revision(java.time.Instant updated, byte[] version, String organization) {}
    public record Affiliation(int id,Integer organization,java.time.Instant updated) {}
    public record Receipt(int id, boolean replayed) {}

    public interface OrganizationRecords {
        Organization findById(int id);
        byte[] findOrganizationRowVer(int id, int tenant);
        boolean softDeleteOrganization(int id, Integer tenant);
        RestoreOrganizationResult restoreOrganization(RestoreOrganizationCommand command);
        List<OrganizationRows.OrganizationTypeDefinitionRow> listEffectiveOrganizationTypeDefinitions(int tenant);
        OrganizationRows.PagedResult<OrganizationRows.DirectoryOrganizationRow> findDirectoryPage(OrganizationRows.OrganizationSearchCriteria query);
        OrganizationRows.PagedResult<OrganizationRows.DirectoryOrganizationRow> findDirectoryPage(int page,int size,String query);
        Map<Integer,OrganizationRows.OrganizationCardPresentation> findCardPresentations(int tenant,List<Integer> ids);
    }
}
