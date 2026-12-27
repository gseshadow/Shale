package com.shale.contracts;

import java.util.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import com.shale.core.model.Organization;

public interface OrganizationRows {
    public record PagedResult<T>(List<T> items, int page, int pageSize, long total) {
	}

    public enum DirectorySort { NAME }

    public enum SortDirection { ASC, DESC }

    public enum OrganizationLifecycleMode { ACTIVE_ONLY, REMOVED_ONLY }

    public record OrganizationSearchCriteria(int shaleClientId, String searchText,
			List<Integer> organizationTypeIds, DirectorySort sortField, SortDirection sortDirection,
			OrganizationLifecycleMode lifecycleMode, int offset, int pageSize) {
		public OrganizationSearchCriteria(int tenant,String text,List<Integer> types,DirectorySort sort,
				SortDirection direction,int offset,int size){this(tenant,text,types,sort,direction,OrganizationLifecycleMode.ACTIVE_ONLY,offset,size);}
		public OrganizationSearchCriteria {
			if (shaleClientId <= 0) throw new IllegalArgumentException("shaleClientId must be > 0");
			searchText = normalizeSearch(searchText);
			organizationTypeIds = organizationTypeIds == null ? List.of() : organizationTypeIds.stream()
					.filter(Objects::nonNull).filter(id -> id > 0).distinct().toList();
			sortField = sortField == null ? DirectorySort.NAME : sortField;
			sortDirection = sortDirection == null ? SortDirection.ASC : sortDirection;
			lifecycleMode = lifecycleMode == null ? OrganizationLifecycleMode.ACTIVE_ONLY : lifecycleMode;
			if (offset < 0) throw new IllegalArgumentException("offset must be >= 0");
			if (pageSize <= 0 || pageSize > 100) throw new IllegalArgumentException("pageSize must be between 1 and 100");
		}
	}

    public record SelectableCaseRow(long id, String name) {
	}

    public record OrganizationTypeRow(int organizationTypeId, String name) {
	}

    public record OrganizationTypeDefinitionRow(int organizationTypeId, Integer shaleClientId, String systemKey,
			String name, String description, String color, int sortOrder, boolean active, boolean deleted,
			byte[] rowVer) {
		public OrganizationTypeDefinitionRow { rowVer = rowVer == null ? null : rowVer.clone(); }
		@Override public byte[] rowVer() { return rowVer == null ? null : rowVer.clone(); }
	}

    public record AssignedOrganizationTypeRow(long assignmentId, int organizationTypeId, boolean primary,
			int sortOrder, OrganizationTypeDefinitionRow definition, byte[] rowVer) {
		public AssignedOrganizationTypeRow { rowVer = rowVer == null ? null : rowVer.clone(); }
		@Override public byte[] rowVer() { return rowVer == null ? null : rowVer.clone(); }
	}

    public record OrganizationTypeProfileRow(int organizationId, int shaleClientId,
			Integer compatibilityOrganizationTypeId, boolean compatibilityConsistent,
			List<AssignedOrganizationTypeRow> assignments) {
		public OrganizationTypeProfileRow { assignments = List.copyOf(assignments); }
	}

    public record StructuredContactProfileRow(int organizationId, int shaleClientId, LegacyContactRow legacy,
			List<PhoneRow> phones, List<EmailRow> emails, List<AddressRow> addresses, List<WebsiteRow> websites) {
		public StructuredContactProfileRow { phones=List.copyOf(phones);emails=List.copyOf(emails);addresses=List.copyOf(addresses);websites=List.copyOf(websites); }
	}

    public record LegacyContactRow(String phone,String fax,String email,String website,String address1,String address2,
			String city,String state,String postalCode,String country) { }

    public record LifecycleRow(Instant createdAt,Integer createdBy,Instant updatedAt,Integer updatedBy,
			Instant deletedAt,Integer deletedBy) { }

    public record PhoneRow(long id,int tenant,int organization,String kind,String display,String normalized,String extension,
			boolean primary,int sortOrder,boolean deleted,LifecycleRow lifecycle,byte[] rowVer) { public PhoneRow{rowVer=copy(rowVer);}@Override public byte[] rowVer(){return copy(rowVer);} }

    public record EmailRow(long id,int tenant,int organization,String kind,String email,String normalized,
			boolean primary,int sortOrder,boolean deleted,LifecycleRow lifecycle,byte[] rowVer) { public EmailRow{rowVer=copy(rowVer);}@Override public byte[] rowVer(){return copy(rowVer);} }

    public record AddressRow(long id,int tenant,int organization,String kind,String line1,String line2,String city,String state,
			String postal,String country,String legacyText,boolean primary,int sortOrder,boolean deleted,LifecycleRow lifecycle,byte[] rowVer) { public AddressRow{rowVer=copy(rowVer);}@Override public byte[] rowVer(){return copy(rowVer);} }

    public record WebsiteRow(long id,int tenant,int organization,String kind,String website,boolean primary,int sortOrder,
			boolean deleted,LifecycleRow lifecycle,byte[] rowVer) { public WebsiteRow{rowVer=copy(rowVer);}@Override public byte[] rowVer(){return copy(rowVer);} }

    public record OrganizationOptionRow(Integer organizationId, String name) {
	}

    public record DirectoryOrganizationRow(
			Integer id,
			String name,
			Integer organizationTypeId,
			String organizationTypeName,
			String phone,
			String email,
			String website,
			String city,
			String state,
			boolean deleted,
			byte[] rowVer
	) {
		public DirectoryOrganizationRow(Integer id,String name,Integer typeId,String typeName,String phone,String email,
				String website,String city,String state){this(id,name,typeId,typeName,phone,email,website,city,state,false,null);}
		public DirectoryOrganizationRow { rowVer=copy(rowVer); }
		@Override public byte[] rowVer(){return copy(rowVer);}
	}

    public record OrganizationCardType(long assignmentId,int definitionId,String label,String color,boolean primary,int sortOrder) { }

    public record OrganizationCardPresentation(List<OrganizationCardType> types,String phone,String phoneNormalized,
			String phoneExtension,String email,String address,String website) {
		public OrganizationCardPresentation { types=List.copyOf(types); }
	}

    public record OrganizationCreateRequest(
			int shaleClientId,
			int organizationTypeId,
			String name,
			String phone,
			String fax,
			String email,
			String website,
			String address1,
			String address2,
			String city,
			String state,
			String postalCode,
			String country,
			String notes
	) {
	}

    List<Organization> searchOrganizations(String query);

    Map<Integer,OrganizationCardPresentation> findCardPresentations(int shaleClientId,List<Integer> organizationIds);

    Organization findById(int organizationId);

    @Deprecated(forRemoval = false)
	int create(OrganizationCreateRequest request);

    List<OrganizationTypeRow> findOrganizationTypes();
    private static byte[] copy(byte[] value){return value==null?null:value.clone();}
    private static String normalizeSearch(String searchName) {
		if (searchName == null) {
			return "";
		}
		return searchName.trim();
	}
    List<Organization> searchOrganizations(String query, SuggestionBounds bounds);
}
