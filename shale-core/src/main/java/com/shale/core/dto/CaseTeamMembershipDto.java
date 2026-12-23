package com.shale.core.dto;

import java.util.List;

/** Case-team membership is independent from its zero-to-many role assignments. */
public record CaseTeamMembershipDto(long membershipId, long caseId, int userId, String displayName,
		Integer legacyRoleId, boolean holdsAttorney, boolean holdsAssistant, byte[] rowVer, List<CaseTeamMemberRoleDto> roles) {
	public CaseTeamMembershipDto(long id,long caseId,int user,String name,Integer role,boolean primary,
            byte[] version,List<CaseTeamMemberRoleDto> roles) {
        this(id,caseId,user,name,role,primary && Integer.valueOf(4).equals(role),
                primary && Integer.valueOf(11).equals(role),version,roles);
    }

    public boolean primary() { return holdsAttorney || holdsAssistant; }

    public java.util.Set<String> requiredKeys() {
        var keys = new java.util.LinkedHashSet<String>();
        if (holdsAttorney) {
            keys.add("attorney");
            keys.add("responsible_attorney");
        }
        if (holdsAssistant) keys.add("legal_assistant");
        return keys;
    }

    public CaseTeamMembershipDto {
		rowVer = rowVer == null ? null : rowVer.clone();
		roles = roles == null ? List.of() : List.copyOf(roles);
	}
	@Override public byte[] rowVer() { return rowVer == null ? null : rowVer.clone(); }
}
