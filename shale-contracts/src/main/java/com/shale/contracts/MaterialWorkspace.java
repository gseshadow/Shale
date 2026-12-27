package com.shale.contracts;

import com.shale.core.dto.*;
import com.shale.core.service.MaterialRequestServicePort;
import java.util.List;

public interface MaterialWorkspace extends MaterialRequestServicePort {
    record Rows<T>(List<T> rows) {}
    record Source(String first,String last,Integer type,String organization) {}
    record Choices(List<CaseRecords.SelectableContactRow> contacts,
                   List<CaseRecords.SelectableOrganizationRow> organizations,
                   List<OrganizationRows.OrganizationTypeRow> types,
                   List<CasePartyEntityOptionDto> parties) {}
    Choices choices(long caseId);
    int source(long caseId,Source value);
    List<TaskOperations.AssignableUserOption> employees(long caseId);
    List<CaseLinkDto> links(long caseId);
}
