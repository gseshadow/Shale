package com.shale.contracts;

import com.shale.core.dto.*;
import com.shale.core.service.PartyAssignments.*;
import java.util.List;

public record ParticipantView(Catalog catalog, List<Entry> entries, List<CasePartyDto> parties,
        List<CaseTeamMembershipDto> team, List<CaseTeamRoleDefinitionDto> roles,
        List<CaseTeamMembershipDto> removed, List<CaseRecords.UserRow> users, List<CaseRecords.UserRow> attorneys) {
    public record Lookup(String text, boolean firms) {}

    public interface Remote {
        ParticipantView participants(int id);
        Directory.Links participantChoices(String text, boolean firms);
        int createParticipantContact(ContactRecords.CreateContactRequest command);
        com.shale.core.model.Organization findById(int id);
        com.shale.core.service.OrganizationServicePort organizations();
        com.shale.core.service.CaseServicePort participantService();
    }

    public record Definitions(List<CaseTeamRoleDefinitionDto> roles) {}
}
