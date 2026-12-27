package com.shale.contracts;

import com.shale.core.dto.*;
import com.shale.core.service.*;
import com.shale.core.service.CaseServicePort.*;
import com.shale.core.service.ContactServicePort.*;
import com.shale.core.service.OrganizationServicePort.*;
import com.shale.core.service.TaskPolicyConfigurationServicePort.*;
import com.shale.core.service.UserDictionaryServicePort.UserDictionaryWord;
import java.util.*;

public interface ConfigurationWorkspace {
    record Mappings(List<CaseDateSemanticRoleMappingDto> items) {}
    record Contacts(List<AdministrationDefinition> items) {}
    record Organizations(List<OrganizationTypeDefinition> items) {}
    record StatusesPage(List<CaseStatusDto> effective,List<CaseStatusDto> tenant,String version) {}
    record AreasPage(List<PracticeAreaDto> effective,List<PracticeAreaDto> tenant,String version) {}
    record Change<T>(String version,T command) {}
    record Order(int first,int second) {}
    record Words(List<UserDictionaryWord> items) {}
    record Word(String word,long id) {}
    record Notifications(Map<String,Boolean> values,String version) {}

    CaseServicePort lookups();
    ContactServicePort classifications();
    OrganizationServicePort types();
    TaskPolicyConfigurationServicePort policy();
    UserDictionaryServicePort dictionary();
    Notifications notifications();
    Notifications save(Notifications command);
}
