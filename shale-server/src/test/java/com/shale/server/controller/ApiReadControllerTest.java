package com.shale.server.controller;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;


import com.shale.core.dto.CaseDetailDto;
import com.shale.core.dto.CaseOverviewDto;
import com.shale.core.dto.CaseTaskListItemDto;
import com.shale.core.dto.CaseUpdateDto;
import com.shale.core.dto.TaskDetailDto;
import com.shale.core.model.CaseDateAggregateCommand;
import com.shale.core.model.CompatibilityCaseDateMutation;
import com.shale.core.model.MigratedCaseDateKey;
import com.shale.core.service.CaseServicePort;
import com.shale.core.service.ContactServicePort;
import com.shale.core.service.NotificationServicePort;
import com.shale.core.service.OrganizationServicePort;
import com.shale.core.service.NotificationServicePort.CalendarEventNotificationCommand;
import com.shale.core.service.NotificationServicePort.NotificationSummary;
import com.shale.core.service.NotificationServicePort.NotificationCursor;
import com.shale.core.service.NotificationServicePort.NotificationPage;
import com.shale.core.service.NotificationServicePort.NotificationActivationTarget;
import com.shale.core.service.NotificationServicePort.TaskActionNotificationCommand;
import com.shale.core.service.NotificationServicePort.TaskDueDateNotificationCommand;
import com.shale.core.service.NotificationServicePort.TaskNotificationCommand;
import com.shale.core.service.TaskServicePort;
import com.shale.core.service.TaskServicePort.CreateTaskCommand;
import com.shale.core.service.UserServicePort;
import com.shale.server.runtime.BearerTokenServerSessionResolver;
import com.shale.server.runtime.DevelopmentHeaderServerSessionResolver;
import com.shale.server.runtime.InMemoryTokenRevocationStore;
import com.shale.server.runtime.ServerPrincipal;
import com.shale.server.runtime.ServerRuntimeSessionState;
import com.shale.server.runtime.ShaleAuthTokenService;

import jakarta.servlet.http.HttpServletRequest;

class ApiReadControllerTest {
    private MockMvc mockMvc;

    @Test
    void createCaseUsesStableAuthoritativeCaseDatesAndSessionIdentity() throws Exception {
        RecordingCaseServicePort port = new RecordingCaseServicePort();
        MockMvc mvc = developmentMockMvc(port, unusedPort(TaskServicePort.class), unusedPort(ContactServicePort.class), unusedPort(NotificationServicePort.class));
        mvc.perform(post("/api/cases").contentType(MediaType.APPLICATION_JSON)
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER,"31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER,"41")
                .content("""
                   {"caseName":"Stable Dates","practiceAreaId":2,"responsibleAttorneyUserId":31,
                   "caseDates":[{"systemKey":"intake","startsAt":"2026-08-12T09:30:00","allDay":false},
                   {"systemKey":"date_of_injury","caseDateTypeId":17,"startsAt":"2026-08-01T00:00:00","allDay":true}]}"""))
                .andExpect(status().isOk());
        org.junit.jupiter.api.Assertions.assertEquals(41,port.createdCommand.shaleClientId());
        org.junit.jupiter.api.Assertions.assertEquals(31,port.createdCommand.actorUserId());
        org.junit.jupiter.api.Assertions.assertEquals("intake",port.createdCommand.caseDates().get(0).systemKey());
        org.junit.jupiter.api.Assertions.assertFalse(port.createdCommand.caseDates().get(0).allDay());
        org.junit.jupiter.api.Assertions.assertEquals(17,port.createdCommand.caseDates().get(1).caseDateTypeId());
    }

    @Test void versionedContactPatchDistinguishesRetainSetClearAndRejectsStaleOpeningToken()throws Exception{
        final ContactServicePort.UpdateContactCommand[] captured={null};
        String token="2026-10-06T00:00:00Z";
        ContactServicePort port=(ContactServicePort)Proxy.newProxyInstance(ContactServicePort.class.getClassLoader(),new Class<?>[]{ContactServicePort.class},(proxy,method,args)->switch(method.getName()){
            case "getContactDetail" -> Optional.of(new ContactServicePort.ContactDetail(7,41,"Person","First","Last",null,"legacy","0",null,null,null,null,false,false,token,"001"));
            case "updateContact" -> {captured[0]=(ContactServicePort.UpdateContactCommand)args[0];yield true;}
            default -> throw new AssertionError(method.getName());
        });
        MockMvc mvc=developmentMockMvc(unusedPort(CaseServicePort.class),unusedPort(TaskServicePort.class),port,unusedPort(NotificationServicePort.class));
        for(String operation:List.of(""," ,\"phone\":{\"action\":\"SET\",\"value\":\"3035550123\",\"extension\":\"002\"}"," ,\"phone\":{\"action\":\"CLEAR\"}")){
            mvc.perform(patch("/api/v2/contacts/7").header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER,"31").header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER,"41").contentType(MediaType.APPLICATION_JSON).content("{\"expectedUpdatedAt\":\""+token+"\""+operation+"}")).andExpect(status().isOk());
            assertEquals(41,captured[0].shaleClientId());assertEquals(31,captured[0].actorUserId());assertEquals(com.shale.core.validation.ValueUpdate.Action.valueOf(operation.isEmpty()?"RETAIN":operation.contains("SET")?"SET":"CLEAR"),captured[0].phoneUpdate().action());
            assertEquals(com.shale.core.validation.ValueUpdate.Action.RETAIN,captured[0].emailUpdate().action());
        }
        mvc.perform(patch("/api/v2/contacts/7").header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER,"31").header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER,"41").contentType(MediaType.APPLICATION_JSON).content("{\"expectedUpdatedAt\":\"2026-10-05T00:00:00Z\"}")).andExpect(status().isConflict());
        mvc.perform(patch("/api/v2/contacts/7").header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER,"31").header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER,"41").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
    }

    @Test void malformedPatchOperationsReturnSafeBadRequestWithoutEnteringPersistence()throws Exception{
        MockMvc mvc=developmentMockMvc(unusedPort(CaseServicePort.class),unusedPort(TaskServicePort.class),unusedPort(ContactServicePort.class),unusedPort(NotificationServicePort.class));
        for(String operation:List.of("{\"action\":\"BOGUS\"}","{\"action\":\"RETAIN\",\"value\":\"0\"}","{\"action\":\"CLEAR\",\"value\":\"0\"}"))mvc.perform(patch("/api/v2/contacts/7").contentType(MediaType.APPLICATION_JSON).content("{\"phone\":"+operation+"}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Invalid request."));
    }

    @BeforeEach
    void setUp() {
        ApiReadController apiReadController = new ApiReadController(
                unusedPort(CaseServicePort.class),
                unusedPort(TaskServicePort.class),
                unusedPort(ContactServicePort.class),
                unusedPort(NotificationServicePort.class),
                unusedPort(OrganizationServicePort.class),
                unusedPort(UserServicePort.class),
                new ServerRuntimeSessionState());

        mockMvc = MockMvcBuilders
                .standaloneSetup(new HealthController(), apiReadController)
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @SuppressWarnings("unchecked")
    private static <T> T unusedPort(Class<T> portType) {
        return (T) Proxy.newProxyInstance(
                portType.getClassLoader(),
                new Class<?>[] {portType},
                (proxy, method, args) -> {
                    throw new AssertionError("DB-backed service port should not be called before server session context exists: "
                            + method.getName());
                });
    }


    private static MockMvc developmentMockMvc(
            CaseServicePort caseServicePort,
            TaskServicePort taskServicePort,
            ContactServicePort contactServicePort,
            NotificationServicePort notificationServicePort) {
        return developmentMockMvc(caseServicePort, taskServicePort, contactServicePort,
                notificationServicePort, unusedPort(OrganizationServicePort.class));
    }

    private static MockMvc developmentMockMvc(CaseServicePort caseServicePort, TaskServicePort taskServicePort,
            ContactServicePort contactServicePort, NotificationServicePort notificationServicePort,
            OrganizationServicePort organizationServicePort) {
        ApiReadController apiReadController = new ApiReadController(caseServicePort, taskServicePort,
                contactServicePort, notificationServicePort, organizationServicePort,
                unusedPort(UserServicePort.class),
                new ServerRuntimeSessionState(new DevelopmentHeaderServerSessionResolver(), currentRequestProvider()));
        var objectMapper = tools.jackson.databind.json.JsonMapper.builder().configureForJackson2()
                .disable(tools.jackson.databind.cfg.DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS).build();
        return MockMvcBuilders.standaloneSetup(apiReadController)
                .setMessageConverters(new JacksonJsonHttpMessageConverter(objectMapper))
                .setControllerAdvice(new ApiExceptionHandler()).build();
    }


    private static MockMvc tokenMockMvc(
            ShaleAuthTokenService tokenService,
            CaseServicePort caseServicePort,
            TaskServicePort taskServicePort,
            ContactServicePort contactServicePort,
            NotificationServicePort notificationServicePort) {
        ApiReadController apiReadController = new ApiReadController(
                caseServicePort,
                taskServicePort,
                contactServicePort,
                notificationServicePort,
                unusedPort(OrganizationServicePort.class),
                unusedPort(UserServicePort.class),
                new ServerRuntimeSessionState(new BearerTokenServerSessionResolver(tokenService, new InMemoryTokenRevocationStore()), currentRequestProvider()));
        return MockMvcBuilders
                .standaloneSetup(apiReadController)
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }


    @Test
    void organizationDetailUsesSessionTenantAndPreservesRelatedCaseResponse() throws Exception {
        int[] requested = new int[2];
        OrganizationServicePort organizations = (OrganizationServicePort) Proxy.newProxyInstance(
                OrganizationServicePort.class.getClassLoader(), new Class<?>[] {OrganizationServicePort.class},
                (proxy, method, args) -> {
                    if (!method.getName().equals("getOrganizationDetail")) throw new AssertionError(method.getName());
                    requested[0] = (Integer) args[0]; requested[1] = (Integer) args[1];
                    var related = new OrganizationServicePort.RelatedCaseSummary(91,"Alpha",LocalDate.of(2026,1,2),
                            null,"Responsible Lawyer","Client","Plaintiff",true,"notes");
                    return Optional.of(new OrganizationServicePort.OrganizationDetail(7,41,null,null,"Org",null,null,
                            null,null,null,null,null,null,null,null,null,List.of(related)));
                });
        MockMvc mvc = developmentMockMvc(unusedPort(CaseServicePort.class), unusedPort(TaskServicePort.class),
                unusedPort(ContactServicePort.class), unusedPort(NotificationServicePort.class), organizations);
        mvc.perform(get("/api/organizations/7")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER,"31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER,"41"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.relatedCases[0].id").value(91))
                .andExpect(jsonPath("$.relatedCases[0].intakeDate").value("2026-01-02"))
                .andExpect(jsonPath("$.relatedCases[0].statuteOfLimitationsDate").isEmpty())
                .andExpect(jsonPath("$.relatedCases[0].responsibleAttorneyName").value("Responsible Lawyer"))
                .andExpect(jsonPath("$.relatedCases[0].partyRoleName").value("Client"));
        org.junit.jupiter.api.Assertions.assertArrayEquals(new int[] {7,41}, requested);
    }

    @Test
    void inaccessibleOrganizationUsesEstablishedNotFoundResponse() throws Exception {
        OrganizationServicePort organizations = (OrganizationServicePort) Proxy.newProxyInstance(
                OrganizationServicePort.class.getClassLoader(), new Class<?>[] {OrganizationServicePort.class},
                (proxy, method, args) -> Optional.empty());
        MockMvc mvc = developmentMockMvc(unusedPort(CaseServicePort.class), unusedPort(TaskServicePort.class),
                unusedPort(ContactServicePort.class), unusedPort(NotificationServicePort.class), organizations);
        mvc.perform(get("/api/organizations/7")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER,"31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER,"99"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.message").value("Organization not found."));
    }

	@Test void legacyOrganizationCreateRemainsFunctionalAndForwardsOptionalSingleType()throws Exception{final OrganizationServicePort.CreateOrganizationCommand[] captured={null};OrganizationServicePort port=(OrganizationServicePort)Proxy.newProxyInstance(OrganizationServicePort.class.getClassLoader(),new Class<?>[]{OrganizationServicePort.class},(p,m,a)->switch(m.getName()){case"createOrganization"->{captured[0]=(OrganizationServicePort.CreateOrganizationCommand)a[0];yield 7;}case"getOrganizationDetail"->Optional.of(new OrganizationServicePort.OrganizationDetail(7,41,12,"Provider","Org",null,null,null,null,null,null,null,null,null,null,null,List.of()));default->throw new AssertionError(m.getName());});MockMvc mvc=developmentMockMvc(unusedPort(CaseServicePort.class),unusedPort(TaskServicePort.class),unusedPort(ContactServicePort.class),unusedPort(NotificationServicePort.class),port);mvc.perform(post("/api/organizations").contentType(MediaType.APPLICATION_JSON).header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER,"31").header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER,"41").content("{\"name\":\"Org\",\"organizationTypeId\":12}" )).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(7));assertEquals(12,captured[0].organizationTypeId());assertEquals(31,captured[0].actorUserId());}

	@Test void legacyOrganizationUpdatePreservesEndpointAndForwardsTypeAndConcurrencyToken()throws Exception{final OrganizationServicePort.UpdateOrganizationCommand[] captured={null};OrganizationServicePort port=(OrganizationServicePort)Proxy.newProxyInstance(OrganizationServicePort.class.getClassLoader(),new Class<?>[]{OrganizationServicePort.class},(p,m,a)->switch(m.getName()){case"updateOrganization"->{captured[0]=(OrganizationServicePort.UpdateOrganizationCommand)a[0];yield true;}case"getOrganizationDetail"->Optional.of(new OrganizationServicePort.OrganizationDetail(7,41,13,"Firm","Org",null,null,null,null,null,null,null,null,null,null,null,List.of()));default->throw new AssertionError(m.getName());});MockMvc mvc=developmentMockMvc(unusedPort(CaseServicePort.class),unusedPort(TaskServicePort.class),unusedPort(ContactServicePort.class),unusedPort(NotificationServicePort.class),port);mvc.perform(patch("/api/organizations/7").contentType(MediaType.APPLICATION_JSON).header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER,"31").header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER,"41").content("{\"name\":\"Org\",\"organizationTypeId\":13,\"rowVer\":\"AQI=\"}" )).andExpect(status().isOk());assertEquals(13,captured[0].organizationTypeId());assertArrayEquals(new byte[]{1,2},captured[0].expectedOrganizationRowVer());}

    @Test
    void caseSearchReachesServiceLayerWithDevelopmentHeaders() throws Exception {
        RecordingCaseServicePort caseServicePort = new RecordingCaseServicePort();
        MockMvc devMockMvc = developmentMockMvc(
                caseServicePort,
                unusedPort(TaskServicePort.class),
                unusedPort(ContactServicePort.class),
                unusedPort(NotificationServicePort.class));

        devMockMvc.perform(get("/api/cases/search")
                .param("query", "smith")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].caseId").value(501))
                .andExpect(jsonPath("$[0].caseName").value("Smith v. Example"))
                .andExpect(jsonPath("$[0].caseNumber").value("CASE-501"));

        org.junit.jupiter.api.Assertions.assertEquals("smith", caseServicePort.searchQuery);
        org.junit.jupiter.api.Assertions.assertEquals(41, caseServicePort.searchShaleClientId);
        org.junit.jupiter.api.Assertions.assertEquals(25, caseServicePort.searchLimit);
    }


    @Test
    void protectedCaseSearchAcceptsRealBearerTokenPrincipal() throws Exception {
        ShaleAuthTokenService tokenService = new ShaleAuthTokenService(
                "test-auth-token-secret-that-is-long-enough", 3600, java.time.Clock.systemUTC());
        RecordingCaseServicePort caseServicePort = new RecordingCaseServicePort();
        MockMvc tokenMockMvc = tokenMockMvc(
                tokenService,
                caseServicePort,
                unusedPort(TaskServicePort.class),
                unusedPort(ContactServicePort.class),
                unusedPort(NotificationServicePort.class));
        String token = tokenService.issue(new ServerPrincipal(31, 41, "ada@example.test"));

        tokenMockMvc.perform(get("/api/cases/search")
                .param("query", "smith")
                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].caseId").value(501));

        org.junit.jupiter.api.Assertions.assertEquals("smith", caseServicePort.searchQuery);
        org.junit.jupiter.api.Assertions.assertEquals(41, caseServicePort.searchShaleClientId);
    }

    @Test
    void assignedCasesRouteDoesNotFallThroughToCaseIdRoute() throws Exception {
        RecordingCaseServicePort caseServicePort = new RecordingCaseServicePort();
        MockMvc devMockMvc = developmentMockMvc(
                caseServicePort,
                unusedPort(TaskServicePort.class),
                unusedPort(ContactServicePort.class),
                unusedPort(NotificationServicePort.class));

        devMockMvc.perform(get("/api/cases/assigned")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].caseId").value(501));

        org.junit.jupiter.api.Assertions.assertEquals(31, caseServicePort.assignedUserId);
        org.junit.jupiter.api.Assertions.assertEquals(41, caseServicePort.assignedShaleClientId);
        org.junit.jupiter.api.Assertions.assertEquals(25, caseServicePort.assignedLimit);
        org.junit.jupiter.api.Assertions.assertEquals(0L, caseServicePort.detailCaseId);
    }

    @Test
    void assignedTasksRouteReachesAssignedTaskService() throws Exception {
        RecordingTaskServicePort taskServicePort = new RecordingTaskServicePort();
        MockMvc devMockMvc = developmentMockMvc(
                unusedPort(CaseServicePort.class),
                taskServicePort,
                unusedPort(ContactServicePort.class),
                unusedPort(NotificationServicePort.class));

        devMockMvc.perform(get("/api/tasks/assigned")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(701))
                .andExpect(jsonPath("$[0].title").value("Review records"));

        org.junit.jupiter.api.Assertions.assertEquals(31, taskServicePort.assignedUserId);
        org.junit.jupiter.api.Assertions.assertEquals(41, taskServicePort.assignedShaleClientId);
        org.junit.jupiter.api.Assertions.assertEquals(0L, taskServicePort.caseId);
    }


    @Test
    void updateCaseCoreDetailsUsesSessionTenantAndReturnsUpdatedDetail() throws Exception {
        RecordingCaseServicePort caseServicePort = new RecordingCaseServicePort();
        MockMvc devMockMvc = developmentMockMvc(
                caseServicePort,
                unusedPort(TaskServicePort.class),
                unusedPort(ContactServicePort.class),
                unusedPort(NotificationServicePort.class));

        devMockMvc.perform(patch("/api/cases/501/core-details")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "caseName": "Smith v. Updated",
                          "description": "Updated detail",
                          "summary": "Updated summary",
                          "expectedRowVer": "AQ==",
                          "mappedCaseDates": [
                            {"key":"CALLER_DATE","systemKey":"intake","absent":true,"absenceCaseRowVer":"AQ=="},
                            {"key":"DATE_OF_INJURY","systemKey":"date_of_injury","absent":true,"absenceCaseRowVer":"AQ=="},
                            {"key":"DATE_OF_MEDICAL_NEGLIGENCE","systemKey":"date_of_medical_negligence","absent":true,"absenceCaseRowVer":"AQ=="},
                            {"key":"DATE_MEDICAL_NEGLIGENCE_DISCOVERED","systemKey":"date_medical_negligence_discovered","absent":true,"absenceCaseRowVer":"AQ=="},
                            {"key":"STATUTE_OF_LIMITATIONS","systemKey":"statute_of_limitations","absent":true,"absenceCaseRowVer":"AQ==","startsAt":"2027-01-02T00:00:00","allDay":true},
                            {"key":"TORT_NOTICE_DEADLINE","systemKey":"tort_notice_deadline","absent":false,"occurrenceId":82,"caseDateTypeId":12,"occurrenceRowVer":"Ag==","startsAt":null,"allDay":true},
                            {"key":"DISCOVERY_DEADLINE","systemKey":"discovery_deadline","absent":true,"absenceCaseRowVer":"AQ=="},
                            {"key":"DATE_FEE_AGREEMENT_SIGNED","systemKey":"fee_agreement_signed","absent":true,"absenceCaseRowVer":"AQ=="},
                            {"key":"DATE_NON_ENGAGEMENT_LETTER_SENT","systemKey":"non_engagement_letter_sent","absent":true,"absenceCaseRowVer":"AQ=="}
                          ]
                        }
                        """)
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.caseId").value(501))
                .andExpect(jsonPath("$.caseName").value("Smith v. Updated"))
                .andExpect(jsonPath("$.description").value("Updated detail"))
                .andExpect(jsonPath("$.summary").value("Updated summary"));

        org.junit.jupiter.api.Assertions.assertEquals(501L, caseServicePort.updateCaseId);
        org.junit.jupiter.api.Assertions.assertEquals(41, caseServicePort.updateShaleClientId);
        org.junit.jupiter.api.Assertions.assertEquals(31, caseServicePort.updateActorUserId);
        org.junit.jupiter.api.Assertions.assertEquals("Smith v. Updated", caseServicePort.updateCaseName);
        org.junit.jupiter.api.Assertions.assertEquals("CASE-501", caseServicePort.updateCaseNumber);
        org.junit.jupiter.api.Assertions.assertEquals("Updated summary", caseServicePort.updateSummary);
        org.junit.jupiter.api.Assertions.assertArrayEquals(new byte[] {1}, caseServicePort.updateExpectedRowVer);
        var create = org.junit.jupiter.api.Assertions.assertInstanceOf(CompatibilityCaseDateMutation.Create.class,
                caseServicePort.updateDates.dates().get(MigratedCaseDateKey.STATUTE_OF_LIMITATIONS));
        org.junit.jupiter.api.Assertions.assertEquals(LocalDateTime.of(2027, 1, 2, 0, 0), create.value().startsAt());
        var clear = org.junit.jupiter.api.Assertions.assertInstanceOf(CompatibilityCaseDateMutation.Clear.class,
                caseServicePort.updateDates.dates().get(MigratedCaseDateKey.TORT_NOTICE_DEADLINE));
        org.junit.jupiter.api.Assertions.assertEquals(82L, clear.occurrenceId());
        org.junit.jupiter.api.Assertions.assertArrayEquals(new byte[] {2}, clear.expectedRowVer());
    }

    @Test
    void compatibilityFamilyLookupUsesAuthenticatedTenantAndPreservesOptionalListContract() throws Exception {
        RecordingCaseServicePort cases = new RecordingCaseServicePort();
        MockMvc mvc = developmentMockMvc(cases, unusedPort(TaskServicePort.class), unusedPort(ContactServicePort.class),
                unusedPort(NotificationServicePort.class));
        mvc.perform(get("/api/lookups/case-date-types")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isOk())
                .andExpect(content().json("[\"statute_of_limitations\"]"));
        org.junit.jupiter.api.Assertions.assertEquals(41, cases.familyLookupTenant);
        org.junit.jupiter.api.Assertions.assertEquals(31, cases.familyLookupActor);
    }

    @Test
    void taskDetailReachesServiceLayerWithDevelopmentHeaders() throws Exception {
        RecordingTaskServicePort taskServicePort = new RecordingTaskServicePort();
        MockMvc devMockMvc = developmentMockMvc(
                unusedPort(CaseServicePort.class),
                taskServicePort,
                unusedPort(ContactServicePort.class),
                unusedPort(NotificationServicePort.class));

        devMockMvc.perform(get("/api/tasks/701")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(701))
                .andExpect(jsonPath("$.title").value("Review records"))
                .andExpect(jsonPath("$.caseId").value(501));

        org.junit.jupiter.api.Assertions.assertEquals(701L, taskServicePort.detailTaskId);
        org.junit.jupiter.api.Assertions.assertEquals(41, taskServicePort.detailShaleClientId);
    }


    @Test
    void updateTaskRouteReachesServiceLayerWithDevelopmentHeaders() throws Exception {
        RecordingTaskServicePort taskServicePort = new RecordingTaskServicePort();
        MockMvc devMockMvc = developmentMockMvc(
                unusedPort(CaseServicePort.class),
                taskServicePort,
                unusedPort(ContactServicePort.class),
                unusedPort(NotificationServicePort.class));

        devMockMvc.perform(patch("/api/tasks/701")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Updated task\",\"description\":\"Updated notes\",\"dueDate\":\"2026-03-04\",\"priorityId\":1,\"assignedUserId\":31}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(701));

        org.junit.jupiter.api.Assertions.assertNotNull(taskServicePort.updatedCommand);
        org.junit.jupiter.api.Assertions.assertEquals(701L, taskServicePort.updatedCommand.taskId());
        org.junit.jupiter.api.Assertions.assertEquals(41, taskServicePort.updatedCommand.shaleClientId());
        org.junit.jupiter.api.Assertions.assertEquals(31, taskServicePort.updatedCommand.actorUserId());
        org.junit.jupiter.api.Assertions.assertEquals("Updated task", taskServicePort.updatedCommand.title());
        org.junit.jupiter.api.Assertions.assertEquals("Updated notes", taskServicePort.updatedCommand.description());
        org.junit.jupiter.api.Assertions.assertEquals(LocalDateTime.of(2026, 3, 4, 0, 0), taskServicePort.updatedCommand.dueAt());
        org.junit.jupiter.api.Assertions.assertEquals(2, taskServicePort.updatedCommand.statusId());
        org.junit.jupiter.api.Assertions.assertEquals(1, taskServicePort.updatedCommand.priorityId());
        org.junit.jupiter.api.Assertions.assertEquals(31, taskServicePort.updatedCommand.assignedUserId());
    }


    @Test
    void completeTaskRouteReachesServiceLayerWithDevelopmentHeaders() throws Exception {
        RecordingTaskServicePort taskServicePort = new RecordingTaskServicePort();
        MockMvc devMockMvc = developmentMockMvc(
                unusedPort(CaseServicePort.class),
                taskServicePort,
                unusedPort(ContactServicePort.class),
                unusedPort(NotificationServicePort.class));

        devMockMvc.perform(patch("/api/tasks/701/complete")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(701))
                .andExpect(jsonPath("$.title").value("Review records"));

        org.junit.jupiter.api.Assertions.assertEquals(701L, taskServicePort.completedTaskId);
        org.junit.jupiter.api.Assertions.assertEquals(41, taskServicePort.completedShaleClientId);
        org.junit.jupiter.api.Assertions.assertEquals(31, taskServicePort.completedActorUserId);
        org.junit.jupiter.api.Assertions.assertEquals(701L, taskServicePort.detailTaskId);
        org.junit.jupiter.api.Assertions.assertEquals(41, taskServicePort.detailShaleClientId);
    }

    @Test
    void caseDetailReachesServiceLayerWithDevelopmentHeaders() throws Exception {
        RecordingCaseServicePort caseServicePort = new RecordingCaseServicePort();
        MockMvc devMockMvc = developmentMockMvc(
                caseServicePort,
                unusedPort(TaskServicePort.class),
                unusedPort(ContactServicePort.class),
                unusedPort(NotificationServicePort.class));

        devMockMvc.perform(get("/api/cases/501")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.caseId").value(501))
                .andExpect(jsonPath("$.caseName").value("Smith v. Example"))
                .andExpect(jsonPath("$.caseNumber").value("CASE-501"))
                .andExpect(jsonPath("$.responsibleAttorney").value("Ada Attorney"));

        org.junit.jupiter.api.Assertions.assertEquals(501L, caseServicePort.detailCaseId);
        org.junit.jupiter.api.Assertions.assertEquals(41, caseServicePort.detailShaleClientId);
    }


    @Test
    void caseDetailSerializesNullOptionalDatesWithDevelopmentHeaders() throws Exception {
        RecordingCaseServicePort caseServicePort = new RecordingCaseServicePort();
        caseServicePort.detail = new CaseDetailDto(6502L, "CASE-6502", "Null Dates", "Detail", "Open", "Ada Attorney", 10,
                null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, LocalDateTime.of(2026, 1, 1, 0, 0), null, List.of(), List.of());
        MockMvc devMockMvc = developmentMockMvc(
                caseServicePort,
                unusedPort(TaskServicePort.class),
                unusedPort(ContactServicePort.class),
                unusedPort(NotificationServicePort.class));

        devMockMvc.perform(get("/api/cases/6502")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.caseId").value(6502))
                .andExpect(jsonPath("$.callerDate").doesNotExist())
                .andExpect(jsonPath("$.acceptedDate").doesNotExist())
                .andExpect(jsonPath("$.closedDate").doesNotExist())
                .andExpect(jsonPath("$.deniedDate").doesNotExist())
                .andExpect(jsonPath("$.dateOfInjury").doesNotExist())
                .andExpect(jsonPath("$.statuteOfLimitations").doesNotExist())
                .andExpect(jsonPath("$.tortNoticeDeadline").doesNotExist());
    }

    @Test
    void caseDetailSerializesPopulatedDeadlineAndInjuryDatesWithDevelopmentHeaders() throws Exception {
        RecordingCaseServicePort caseServicePort = new RecordingCaseServicePort();
        caseServicePort.detail = new CaseDetailDto(6503L, "CASE-6503", "Populated Dates", "Detail", "Open", "Ada Attorney", 10,
                null, null, null, null, null, null, null, null, LocalDate.of(2026, 2, 3), LocalDate.of(2026, 3, 4), LocalDate.of(2026, 4, 5),
                null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, LocalDateTime.of(2026, 1, 1, 0, 0), new byte[] {1}, List.of(), List.of());
        MockMvc devMockMvc = developmentMockMvc(
                caseServicePort,
                unusedPort(TaskServicePort.class),
                unusedPort(ContactServicePort.class),
                unusedPort(NotificationServicePort.class));

        devMockMvc.perform(get("/api/cases/6503")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.caseId").value(6503))
                .andExpect(jsonPath("$.dateOfInjury").value("2026-02-03"))
                .andExpect(jsonPath("$.statuteOfLimitations").value("2026-03-04"))
                .andExpect(jsonPath("$.tortNoticeDeadline").value("2026-04-05"));
    }

    @Test
    void caseTasksReachServiceLayerWithDevelopmentHeaders() throws Exception {
        RecordingTaskServicePort taskServicePort = new RecordingTaskServicePort();
        MockMvc devMockMvc = developmentMockMvc(
                unusedPort(CaseServicePort.class),
                taskServicePort,
                unusedPort(ContactServicePort.class),
                unusedPort(NotificationServicePort.class));

        devMockMvc.perform(get("/api/cases/501/tasks")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(701))
                .andExpect(jsonPath("$[0].shaleClientId").value(41))
                .andExpect(jsonPath("$[0].caseId").value(501))
                .andExpect(jsonPath("$[0].title").value("Review records"));

        org.junit.jupiter.api.Assertions.assertEquals(501L, taskServicePort.caseId);
        org.junit.jupiter.api.Assertions.assertEquals(41, taskServicePort.shaleClientId);
    }


    @Test
    void createCaseTaskReachesServiceLayerWithDevelopmentHeaders() throws Exception {
        RecordingTaskServicePort taskServicePort = new RecordingTaskServicePort();
        MockMvc devMockMvc = developmentMockMvc(
                unusedPort(CaseServicePort.class),
                taskServicePort,
                unusedPort(ContactServicePort.class),
                unusedPort(NotificationServicePort.class));

        devMockMvc.perform(post("/api/cases/501/tasks")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"  Review records  \",\"description\":\"  Read intake packet  \",\"dueDate\":\"2026-01-02\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(701))
                .andExpect(jsonPath("$[0].caseId").value(501))
                .andExpect(jsonPath("$[0].title").value("Review records"));

        org.junit.jupiter.api.Assertions.assertEquals(501L, taskServicePort.createdCommand.caseId());
        org.junit.jupiter.api.Assertions.assertEquals(41, taskServicePort.createdCommand.shaleClientId());
        org.junit.jupiter.api.Assertions.assertEquals(31, taskServicePort.createdCommand.createdByUserId());
        org.junit.jupiter.api.Assertions.assertEquals("Review records", taskServicePort.createdCommand.title());
        org.junit.jupiter.api.Assertions.assertEquals("Read intake packet", taskServicePort.createdCommand.description());
        org.junit.jupiter.api.Assertions.assertEquals(LocalDateTime.of(2026, 1, 2, 0, 0), taskServicePort.createdCommand.dueAt());
        org.junit.jupiter.api.Assertions.assertNull(taskServicePort.createdCommand.priorityId());
        org.junit.jupiter.api.Assertions.assertNull(taskServicePort.createdCommand.assignedUserId());
        org.junit.jupiter.api.Assertions.assertEquals(501L, taskServicePort.caseId);
        org.junit.jupiter.api.Assertions.assertEquals(41, taskServicePort.shaleClientId);
    }

    @Test
    void createCaseTaskRejectsBlankTitle() throws Exception {
        RecordingTaskServicePort taskServicePort = new RecordingTaskServicePort();
        MockMvc devMockMvc = developmentMockMvc(
                unusedPort(CaseServicePort.class),
                taskServicePort,
                unusedPort(ContactServicePort.class),
                unusedPort(NotificationServicePort.class));

        devMockMvc.perform(post("/api/cases/501/tasks")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"   \",\"dueDate\":\"2026-01-02\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("Task title is required")));

        org.junit.jupiter.api.Assertions.assertNull(taskServicePort.createdCommand);
    }

    @Test
    void caseUpdatesReachServiceLayerWithDevelopmentHeaders() throws Exception {
        RecordingCaseServicePort caseServicePort = new RecordingCaseServicePort();
        MockMvc devMockMvc = developmentMockMvc(
                caseServicePort,
                unusedPort(TaskServicePort.class),
                unusedPort(ContactServicePort.class),
                unusedPort(NotificationServicePort.class));

        devMockMvc.perform(get("/api/cases/501/updates")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(901))
                .andExpect(jsonPath("$[0].caseId").value(501))
                .andExpect(jsonPath("$[0].noteText").value("Called client."))
                .andExpect(jsonPath("$[0].createdByDisplayName").value("Ada Attorney"));

        org.junit.jupiter.api.Assertions.assertEquals(501L, caseServicePort.updatesCaseId);
        org.junit.jupiter.api.Assertions.assertEquals(41, caseServicePort.updatesShaleClientId);
    }


    @Test
    void addCaseUpdateReachesServiceLayerWithDevelopmentHeaders() throws Exception {
        RecordingCaseServicePort caseServicePort = new RecordingCaseServicePort();
        MockMvc devMockMvc = developmentMockMvc(
                caseServicePort,
                unusedPort(TaskServicePort.class),
                unusedPort(ContactServicePort.class),
                unusedPort(NotificationServicePort.class));

        devMockMvc.perform(post("/api/cases/501/updates")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"noteText\":\"  Called client.  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(901))
                .andExpect(jsonPath("$[0].noteText").value("Called client."));

        org.junit.jupiter.api.Assertions.assertEquals(501L, caseServicePort.addNoteCaseId);
        org.junit.jupiter.api.Assertions.assertEquals(41, caseServicePort.addNoteShaleClientId);
        org.junit.jupiter.api.Assertions.assertEquals(31, caseServicePort.addNoteActorUserId);
        org.junit.jupiter.api.Assertions.assertEquals("Called client.", caseServicePort.addNoteText);
    }

    @Test
    void addCaseUpdateRejectsBlankNoteText() throws Exception {
        RecordingCaseServicePort caseServicePort = new RecordingCaseServicePort();
        MockMvc devMockMvc = developmentMockMvc(
                caseServicePort,
                unusedPort(TaskServicePort.class),
                unusedPort(ContactServicePort.class),
                unusedPort(NotificationServicePort.class));

        devMockMvc.perform(post("/api/cases/501/updates")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"noteText\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("Note text is required")));

        org.junit.jupiter.api.Assertions.assertNull(caseServicePort.addNoteText);
    }

    @Test
    void contactSearchReachesServiceLayerWithDevelopmentHeaders() throws Exception {
        RecordingContactServicePort contactServicePort = new RecordingContactServicePort();
        MockMvc devMockMvc = developmentMockMvc(
                unusedPort(CaseServicePort.class),
                unusedPort(TaskServicePort.class),
                contactServicePort,
                unusedPort(NotificationServicePort.class));

        devMockMvc.perform(get("/api/contacts/search")
                .param("query", "ada")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(801))
                .andExpect(jsonPath("$[0].displayName").value("Ada Lovelace"))
                .andExpect(jsonPath("$[0].email").value("ada@example.test"));

        org.junit.jupiter.api.Assertions.assertEquals("ada", contactServicePort.query);
        org.junit.jupiter.api.Assertions.assertEquals(41, contactServicePort.shaleClientId);
        org.junit.jupiter.api.Assertions.assertEquals(25, contactServicePort.limit);
    }


    @Test
    void createContactReachesServiceLayerWithDevelopmentHeaders() throws Exception {
        RecordingContactServicePort contactServicePort = new RecordingContactServicePort();
        MockMvc devMockMvc = developmentMockMvc(
                unusedPort(CaseServicePort.class),
                unusedPort(TaskServicePort.class),
                contactServicePort,
                unusedPort(NotificationServicePort.class));

        devMockMvc.perform(post("/api/contacts")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "name":"  Ada Byron  ",
                          "firstName":" Ada ",
                          "lastName":" Lovelace ",
                          "email":" ada@example.test ",
                          "phone":" 303-555-0123 ",
                          "address":" 123 Main ",
                          "dateOfBirth":"1980-01-02",
                          "condition":" Notes ",
                          "deceased":false
                        }
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(801))
                .andExpect(jsonPath("$.shaleClientId").value(41))
                .andExpect(jsonPath("$.displayName").value("Ada Lovelace"));

        org.junit.jupiter.api.Assertions.assertEquals(41, contactServicePort.createdCommand.shaleClientId());
        org.junit.jupiter.api.Assertions.assertEquals(31, contactServicePort.createdCommand.actorUserId());
        org.junit.jupiter.api.Assertions.assertEquals("Ada Byron", contactServicePort.createdCommand.name());
        org.junit.jupiter.api.Assertions.assertEquals("Ada", contactServicePort.createdCommand.firstName());
        org.junit.jupiter.api.Assertions.assertEquals("Lovelace", contactServicePort.createdCommand.lastName());
        org.junit.jupiter.api.Assertions.assertEquals("ada@example.test", contactServicePort.createdCommand.email());
        org.junit.jupiter.api.Assertions.assertEquals("(303) 555-0123", contactServicePort.createdCommand.phone());
        org.junit.jupiter.api.Assertions.assertEquals("123 Main", contactServicePort.createdCommand.address());
        org.junit.jupiter.api.Assertions.assertEquals("1980-01-02", contactServicePort.createdCommand.dateOfBirth());
        org.junit.jupiter.api.Assertions.assertEquals("Notes", contactServicePort.createdCommand.condition());
    }

    @Test
    void contactDetailReachesServiceLayerWithDevelopmentHeaders() throws Exception {
        RecordingContactServicePort contactServicePort = new RecordingContactServicePort();
        MockMvc devMockMvc = developmentMockMvc(
                unusedPort(CaseServicePort.class),
                unusedPort(TaskServicePort.class),
                contactServicePort,
                unusedPort(NotificationServicePort.class));

        devMockMvc.perform(get("/api/contacts/801")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(801))
                .andExpect(jsonPath("$.shaleClientId").value(41))
                .andExpect(jsonPath("$.displayName").value("Ada Lovelace"))
                .andExpect(jsonPath("$.email").value("ada@example.test"))
                .andExpect(jsonPath("$.phone").value("303-555-0123"));

        org.junit.jupiter.api.Assertions.assertEquals(801, contactServicePort.contactId);
        org.junit.jupiter.api.Assertions.assertEquals(41, contactServicePort.detailShaleClientId);
    }

    @Test
    void missingContactDetailReturnsNotFoundWithDevelopmentHeaders() throws Exception {
        RecordingContactServicePort contactServicePort = new RecordingContactServicePort();
        MockMvc devMockMvc = developmentMockMvc(
                unusedPort(CaseServicePort.class),
                unusedPort(TaskServicePort.class),
                contactServicePort,
                unusedPort(NotificationServicePort.class));

        devMockMvc.perform(get("/api/contacts/404")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.path").value("/api/contacts/404"));
    }

    @Test
    void unreadNotificationsReachesServiceLayerWithDevelopmentHeaders() throws Exception {
        RecordingNotificationServicePort notificationServicePort = new RecordingNotificationServicePort();
        MockMvc devMockMvc = developmentMockMvc(
                unusedPort(CaseServicePort.class),
                unusedPort(TaskServicePort.class),
                unusedPort(ContactServicePort.class),
                notificationServicePort);

        devMockMvc.perform(get("/api/notifications/unread")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].userId").value(31))
                .andExpect(jsonPath("$[0].shaleClientId").value(41))
                .andExpect(jsonPath("$[0].title").value("Development proof notification"));

        org.junit.jupiter.api.Assertions.assertEquals(31, notificationServicePort.userId);
        org.junit.jupiter.api.Assertions.assertEquals(41, notificationServicePort.shaleClientId);
    }

    @Test void notificationFoundationEndpointsUseAuthenticatedSessionIdentity() throws Exception {
        RecordingNotificationServicePort port=new RecordingNotificationServicePort();
        MockMvc mvc=developmentMockMvc(unusedPort(CaseServicePort.class),unusedPort(TaskServicePort.class),unusedPort(ContactServicePort.class),port);
        mvc.perform(get("/api/notifications").param("limit","25")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER,"31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER,"41"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(101));
        mvc.perform(get("/api/notifications/unread-count")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER,"31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER,"41"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.count").value(3));
		mvc.perform(get("/api/notifications/high-water")
				.header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER,"31")
				.header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER,"41"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.cursor").isNotEmpty())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Shale-Notification-Poll-Seconds", "10"));
        mvc.perform(get("/api/notifications/101/activation-target")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER,"31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER,"41"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.entityType").value("Task"))
                .andExpect(jsonPath("$.entityId").value(77)).andExpect(jsonPath("$.title").doesNotExist());
        org.junit.jupiter.api.Assertions.assertEquals(41,port.shaleClientId);
        org.junit.jupiter.api.Assertions.assertEquals(31,port.userId);
    }

    @Test void notificationActivationFailsClosedAndCursorValidationIsSanitized() throws Exception {
        RecordingNotificationServicePort port=new RecordingNotificationServicePort();
        MockMvc mvc=developmentMockMvc(unusedPort(CaseServicePort.class),unusedPort(TaskServicePort.class),unusedPort(ContactServicePort.class),port);
        mvc.perform(get("/api/notifications/999/activation-target")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER,"31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER,"41"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/notifications").param("cursor","not-a-cursor")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER,"31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER,"41"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void caseSearchPageReturnsPageContractWithDevelopmentHeaders() throws Exception {
        RecordingCaseServicePort caseServicePort = new RecordingCaseServicePort();
        caseServicePort.pageItems = List.of(RecordingCaseServicePort.secondCaseOverview());
        MockMvc devMockMvc = developmentMockMvc(
                caseServicePort,
                unusedPort(TaskServicePort.class),
                unusedPort(ContactServicePort.class),
                unusedPort(NotificationServicePort.class));

        devMockMvc.perform(get("/api/cases/search-page")
                .param("query", "smith")
                .param("page", "1")
                .param("size", "1")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].caseId").value(502))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.total").doesNotExist());

        org.junit.jupiter.api.Assertions.assertEquals("smith", caseServicePort.searchQuery);
        org.junit.jupiter.api.Assertions.assertEquals(41, caseServicePort.searchShaleClientId);
        org.junit.jupiter.api.Assertions.assertEquals(31, caseServicePort.searchActorUserId);
        org.junit.jupiter.api.Assertions.assertEquals(1, caseServicePort.searchLimit);
        assertEquals(1, caseServicePort.searchOffset);
    }


    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"0,25,0", "1,25,25", "100,100,10000"})
    void caseSearchPageDelegatesExactOffsetAndSize(int page, int size, int offset) throws Exception {
        RecordingCaseServicePort port = new RecordingCaseServicePort();
        port.pageItems = List.of(RecordingCaseServicePort.caseOverview());
        MockMvc mvc = developmentMockMvc(port, unusedPort(TaskServicePort.class),
                unusedPort(ContactServicePort.class), unusedPort(NotificationServicePort.class));
        mvc.perform(get("/api/cases/search-page").param("query", "  Élan_%[  ")
                .param("page", Integer.toString(page)).param("size", Integer.toString(size))
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].caseId").value(501))
                .andExpect(jsonPath("$.page").value(page))
                .andExpect(jsonPath("$.size").value(size))
                .andExpect(content().string(containsString("\"total\":null")))
                .andExpect(jsonPath("$.hasMore").doesNotExist());
        assertEquals("Élan_%[", port.searchQuery, "Controller must trim without changing literal search semantics");
        assertEquals(41, port.searchShaleClientId);
        assertEquals(31, port.searchActorUserId);
        assertEquals(offset, port.searchOffset, "Pass row offset, never a prefix fetch size");
        assertEquals(size, port.searchLimit);
    }

    @Test
    void caseSearchPageDefaultsAndEmptyFinalPageKeepLegacyShape() throws Exception {
        RecordingCaseServicePort port = new RecordingCaseServicePort();
        MockMvc mvc = developmentMockMvc(port, unusedPort(TaskServicePort.class),
                unusedPort(ContactServicePort.class), unusedPort(NotificationServicePort.class));
        mvc.perform(get("/api/cases/search-page")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(25));
        assertEquals(0, port.searchOffset);
        assertEquals(25, port.searchLimit);
        assertEquals("", port.searchQuery);
        port.pageItems = List.of();
        mvc.perform(get("/api/cases/search-page").param("query", "x").param("page", "100")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isOk()).andExpect(content().json(
                        "{\"items\":[],\"page\":100,\"size\":25,\"total\":null}", true));
        assertEquals(2500, port.searchOffset);
        assertEquals(25, port.searchLimit);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"-1,25", "101,25", "2147483647,100", "0,0", "0,101", "0,-1"})
    void invalidCasePageBoundsFailBeforeService(int page, int size) throws Exception {
        MockMvc mvc = developmentMockMvc(unusedPort(CaseServicePort.class), unusedPort(TaskServicePort.class),
                unusedPort(ContactServicePort.class), unusedPort(NotificationServicePort.class));
        mvc.perform(get("/api/cases/search-page").param("page", Integer.toString(page))
                .param("size", Integer.toString(size))
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void casePageQueryLengthAndAuthenticationGuardsRemain() throws Exception {
        mockMvc.perform(get("/api/cases/search-page").param("query", "x".repeat(101)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/cases/search-page").param("query", "x"))
                .andExpect(status().isUnauthorized());
        RecordingCaseServicePort port = new RecordingCaseServicePort();
        MockMvc mvc = developmentMockMvc(port, unusedPort(TaskServicePort.class),
                unusedPort(ContactServicePort.class), unusedPort(NotificationServicePort.class));
        mvc.perform(get("/api/cases/search-page").param("query", "  " + "x".repeat(100) + "  ")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isOk());
        assertEquals("x".repeat(100), port.searchQuery);
    }

    @Test
    void contactSearchPageReturnsPageContractWithDevelopmentHeaders() throws Exception {
        RecordingContactServicePort contactServicePort = new RecordingContactServicePort();
        MockMvc devMockMvc = developmentMockMvc(
                unusedPort(CaseServicePort.class),
                unusedPort(TaskServicePort.class),
                contactServicePort,
                unusedPort(NotificationServicePort.class));

        devMockMvc.perform(get("/api/contacts/search-page")
                .param("query", "ada")
                .param("page", "0")
                .param("size", "1")
                .header(DevelopmentHeaderServerSessionResolver.USER_ID_HEADER, "31")
                .header(DevelopmentHeaderServerSessionResolver.TENANT_ID_HEADER, "41"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(801))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.total").doesNotExist());

        org.junit.jupiter.api.Assertions.assertEquals("ada", contactServicePort.query);
        org.junit.jupiter.api.Assertions.assertEquals(41, contactServicePort.shaleClientId);
        org.junit.jupiter.api.Assertions.assertEquals(1, contactServicePort.limit);
    }

    @Test
    void invalidSearchInputReturnsStandardizedBadRequestBeforeDbAccess() throws Exception {
        mockMvc.perform(get("/api/cases/search").param("query", "x".repeat(101)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("Search query must be 100 characters or fewer."))
                .andExpect(jsonPath("$.path").value("/api/cases/search"));
    }

    @Test
    void invalidCaseIdReturnsStandardizedBadRequestBeforeDbAccess() throws Exception {
        mockMvc.perform(get("/api/cases/0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("caseId must be positive."))
                .andExpect(jsonPath("$.path").value("/api/cases/0"));
    }

    private static ObjectProvider<HttpServletRequest> currentRequestProvider() {
        return new ObjectProvider<>() {
            @Override
            public HttpServletRequest getObject(Object... args) {
                return getIfAvailable();
            }

            @Override
            public HttpServletRequest getIfAvailable() {
                var attributes = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
                if (attributes instanceof org.springframework.web.context.request.ServletRequestAttributes servletAttributes) {
                    return servletAttributes.getRequest();
                }
                return null;
            }

            @Override
            public HttpServletRequest getIfUnique() {
                return getIfAvailable();
            }

            @Override
            public HttpServletRequest getObject() {
                return getIfAvailable();
            }
        };
    }


    private static final class RecordingCaseServicePort implements CaseServicePort {
        private CaseServicePort.CreateCaseCommand createdCommand;
        private String searchQuery;
        private int searchShaleClientId;
        private int searchActorUserId;
        private int searchLimit;
        private int searchOffset;
        private List<CaseOverviewDto> pageItems = List.of(caseOverview(), secondCaseOverview());
        private long detailCaseId;
        private int detailShaleClientId;
        private int assignedUserId;
        private int assignedShaleClientId;
        private int assignedLimit;
        private long updatesCaseId;
        private int updatesShaleClientId;
        private long addNoteCaseId;
        private int addNoteShaleClientId;
        private int addNoteActorUserId;
        private String addNoteText;
        private long updateCaseId;
        private int updateShaleClientId;
        private int updateActorUserId;
        private String updateCaseName;
        private String updateCaseNumber;
        private LocalDate updateDateOfInjury;
        private LocalDate updateStatuteOfLimitations;
        private LocalDate updateTortNoticeDeadline;
        private String updateSummary;
        private byte[] updateExpectedRowVer;
        private CaseDateAggregateCommand updateDates;
        private CaseDetailDto detail;
        private int familyLookupTenant;
        private int familyLookupActor;

        @Override
        public List<String> listAvailableCompatibilityCaseDateFamilies(int shaleClientId, int actorUserId) {
            familyLookupTenant = shaleClientId;
            familyLookupActor = actorUserId;
            return List.of("statute_of_limitations");
        }

        @Override
        public Optional<CaseDetailDto> getCaseDetail(long caseId, int shaleClientId) {
            this.detailCaseId = caseId;
            this.detailShaleClientId = shaleClientId;
            if (detail != null) {
                return Optional.of(detail);
            }
            return Optional.of(new CaseDetailDto(caseId, "CASE-501", "Smith v. Example", "Detail", "Open", "Ada Attorney", 10,
                    null, null, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, LocalDateTime.of(2026, 1, 1, 0, 0), new byte[] {1}));
        }

        @Override
        public Optional<CaseDetailDto> getAuthoritativeCaseDetail(long caseId, int shaleClientId, int actorUserId) {
            return getCaseDetail(caseId, shaleClientId);
        }

        @Override
        public Optional<CaseOverviewDto> getCaseOverview(long caseId, int shaleClientId) {
            throw new AssertionError("getCaseOverview should not be called");
        }

        @Override
        public List<CaseOverviewDto> searchCases(String query, int shaleClientId, int actorUserId, int limit) {
            this.searchQuery = query;
            this.searchShaleClientId = shaleClientId;
            this.searchActorUserId = actorUserId;
            this.searchLimit = limit;
            return List.of(caseOverview(), secondCaseOverview());
        }

        @Override
        public List<CaseOverviewDto> searchCasesPage(String query, int shaleClientId, int actorUserId, int offset, int size) {
            this.searchQuery = query;
            this.searchShaleClientId = shaleClientId;
            this.searchActorUserId = actorUserId;
            this.searchOffset = offset;
            this.searchLimit = size;
            return pageItems;
        }

        @Override
        public List<CaseOverviewDto> listAssignedCases(int assignedUserId, int shaleClientId, int limit) {
            this.assignedUserId = assignedUserId;
            this.assignedShaleClientId = shaleClientId;
            this.assignedLimit = limit;
            return List.of(caseOverview());
        }

        @Override
        public CaseDetailDto createCase(CaseServicePort.CreateCaseCommand command) {
            createdCommand = command;
            return getCaseDetail(777L, command.shaleClientId()).orElseThrow();
        }

        @Override
        public List<CaseUpdateDto> listCaseUpdates(long caseId, int shaleClientId) {
            this.updatesCaseId = caseId;
            this.updatesShaleClientId = shaleClientId;
            return List.of(new CaseUpdateDto(901L, caseId, "Called client.",
                    LocalDateTime.of(2026, 6, 12, 15, 30),
                    null, 31, "Ada Attorney"));
        }

        @Override
        public List<com.shale.core.dto.CaseStatusDto> listCaseStatuses(int shaleClientId, boolean includeInactive) {
            return List.of(new com.shale.core.dto.CaseStatusDto(
                    1, "Open", false, 10, "#00AA00", null, "open", null, true, false));
        }

        @Override
        public List<com.shale.core.dto.CaseStatusDto> listTenantCaseStatuses(int shaleClientId, boolean includeInactive) {
            throw new AssertionError("listTenantCaseStatuses should not be called");
        }

        @Override
        public List<com.shale.core.dto.PracticeAreaDto> listPracticeAreas(int shaleClientId, boolean includeInactive) {
            throw new AssertionError("listPracticeAreas should not be called");
        }

        @Override
        public List<com.shale.core.dto.PracticeAreaDto> listTenantPracticeAreas(int shaleClientId, boolean includeInactive) {
            throw new AssertionError("listTenantPracticeAreas should not be called");
        }

        @Override
        public List<com.shale.core.dto.LinkTypeDto> listLinkTypes(int shaleClientId, boolean includeInactive) {
            throw new AssertionError("listLinkTypes should not be called");
        }

        @Override
        public List<com.shale.core.dto.LinkTypeDto> listLinkTypesForAdministration(int shaleClientId, int actorUserId) {
            throw new AssertionError("listLinkTypesForAdministration should not be called");
        }

        @Override
        public com.shale.core.dto.LinkTypeDto createLinkType(LinkTypeCommand command) {
            throw new AssertionError("createLinkType should not be called");
        }

        @Override
        public com.shale.core.dto.LinkTypeDto updateLinkType(LinkTypeCommand command) {
            throw new AssertionError("updateLinkType should not be called");
        }

        @Override
        public com.shale.core.dto.LinkTypeDto setLinkTypeActive(SetLinkTypeActiveCommand command) {
            throw new AssertionError("setLinkTypeActive should not be called");
        }

        @Override
        public void resetLinkTypeOverride(ResetLinkTypeOverrideCommand command) {
            throw new AssertionError("resetLinkTypeOverride should not be called");
        }

        @Override
        public void resetCaseDateTypeOverride(ResetCaseDateTypeOverrideCommand command) {
            throw new AssertionError("resetCaseDateTypeOverride should not be called");
        }

        @Override
        public List<com.shale.core.dto.EffectiveCaseDateTypeDto> listEffectiveCaseDateTypes(int shaleClientId, int actorUserId) {
            throw new AssertionError("listEffectiveCaseDateTypes should not be called");
        }

        @Override
        public List<com.shale.core.dto.EffectiveCaseDateTypeDto> listCaseDateTypesForAdministration(int shaleClientId, int actorUserId) {
            throw new AssertionError("listCaseDateTypesForAdministration should not be called");
        }

        @Override
        public List<com.shale.core.dto.CaseDateSemanticRoleMappingDto> listCaseDateSemanticRoleMappings(int shaleClientId, int actorUserId) {
            throw new AssertionError("listCaseDateSemanticRoleMappings should not be called");
        }

        @Override
        public com.shale.core.dto.CaseDateSemanticRoleMappingDto saveCaseDateSemanticRoleMapping(SaveCaseDateSemanticRoleMappingCommand command) {
            throw new AssertionError("saveCaseDateSemanticRoleMapping should not be called");
        }

        @Override
        public void resetCaseDateSemanticRoleMapping(ResetCaseDateSemanticRoleMappingCommand command) {
            throw new AssertionError("resetCaseDateSemanticRoleMapping should not be called");
        }

        @Override
        public List<com.shale.core.dto.CaseDateDto> listCaseDatesForCase(long caseId, int shaleClientId, int actorUserId) {
            throw new AssertionError("listCaseDatesForCase should not be called");
        }

        @Override
        public List<com.shale.core.dto.CaseDateDto> listDeletedCaseDatesForCase(long caseId, int shaleClientId, int actorUserId) {
            throw new AssertionError("listDeletedCaseDatesForCase should not be called");
        }

        @Override
        public Optional<com.shale.core.dto.CaseDateDto> getCaseDate(long caseDateId, int shaleClientId, int actorUserId) {
            throw new AssertionError("getCaseDate should not be called");
        }

        @Override
        public com.shale.core.dto.CaseDateDto createCaseDate(CreateCaseDateCommand command) {
            throw new AssertionError("createCaseDate should not be called");
        }

        @Override
        public com.shale.core.dto.CaseDateDto updateCaseDate(UpdateCaseDateCommand command) {
            throw new AssertionError("updateCaseDate should not be called");
        }

        @Override
        public void deleteCaseDate(DeleteCaseDateCommand command) {
            throw new AssertionError("deleteCaseDate should not be called");
        }

        @Override
        public com.shale.core.dto.CaseDateDto restoreCaseDate(RestoreCaseDateCommand command) {
            throw new AssertionError("restoreCaseDate should not be called");
        }

        @Override
        public com.shale.core.dto.EffectiveCaseDateTypeDto createCaseDateType(CaseDateTypeCommand command) {
            throw new AssertionError("createCaseDateType should not be called");
        }

        @Override
        public com.shale.core.dto.EffectiveCaseDateTypeDto updateCaseDateType(CaseDateTypeCommand command) {
            throw new AssertionError("updateCaseDateType should not be called");
        }

        @Override
        public com.shale.core.dto.EffectiveCaseDateTypeDto setCaseDateTypeActive(SetCaseDateTypeActiveCommand command) {
            throw new AssertionError("setCaseDateTypeActive should not be called");
        }

        @Override
        public com.shale.core.dto.PracticeAreaDto createPracticeArea(PracticeAreaCommand command) {
            throw new AssertionError("createPracticeArea should not be called");
        }

        @Override
        public com.shale.core.dto.PracticeAreaDto updatePracticeArea(PracticeAreaCommand command) {
            throw new AssertionError("updatePracticeArea should not be called");
        }

        @Override
        public void deactivatePracticeArea(int shaleClientId, int practiceAreaId) {
            throw new AssertionError("deactivatePracticeArea should not be called");
        }

        @Override
        public com.shale.core.dto.CaseStatusDto createCaseStatus(CaseStatusCommand command) {
            throw new AssertionError("createCaseStatus should not be called");
        }

        @Override
        public com.shale.core.dto.CaseStatusDto updateCaseStatus(CaseStatusCommand command) {
            throw new AssertionError("updateCaseStatus should not be called");
        }

        @Override
        public void removeCaseStatus(StatusLifecycleCommand command) {
            throw new AssertionError("removeCaseStatus should not be called");
        }

        @Override
        public com.shale.core.dto.CaseStatusDto restoreCaseStatus(StatusLifecycleCommand command) {
            throw new AssertionError("restoreCaseStatus should not be called");
        }

        @Override
        public List<com.shale.core.dto.CaseLinkDto> listCaseLinks(long caseId, int shaleClientId) {
            throw new AssertionError("listCaseLinks should not be called");
        }

        @Override
        public Optional<com.shale.core.dto.CaseLinkDto> getPrimaryCaseLink(long caseId, int shaleClientId) {
            throw new AssertionError("getPrimaryCaseLink should not be called");
        }

        @Override
        public List<com.shale.core.dto.ContactSharedCaseLinkDto> listCaseLinksSharedWithContact(int contactId, int shaleClientId) {
            throw new AssertionError("listCaseLinksSharedWithContact should not be called");
        }

        @Override
        public com.shale.core.dto.CaseLinkDto createCaseLink(CreateCaseLinkCommand command) {
            throw new AssertionError("createCaseLink should not be called");
        }

        @Override
        public com.shale.core.dto.CaseLinkDto updateCaseLink(UpdateCaseLinkCommand command) {
            throw new AssertionError("updateCaseLink should not be called");
        }

        @Override
        public com.shale.core.dto.CaseLinkDto setPrimaryCaseLink(SetPrimaryCaseLinkCommand command) {
            throw new AssertionError("setPrimaryCaseLink should not be called");
        }

        @Override
        public List<com.shale.core.dto.CaseLinkDto> reorderCaseLinks(ReorderCaseLinksCommand command) {
            throw new AssertionError("reorderCaseLinks should not be called");
        }

        @Override
        public void deleteCaseLink(DeleteCaseLinkCommand command) {
            throw new AssertionError("deleteCaseLink should not be called");
        }

        @Override
        public void addCaseNote(AddCaseNoteCommand command) {
            this.addNoteCaseId = command.caseId();
            this.addNoteShaleClientId = command.shaleClientId();
            this.addNoteActorUserId = command.actorUserId();
            this.addNoteText = command.noteText();
        }

        @Override
        public CaseDetailDto updateCaseAssignment(UpdateCaseAssignmentCommand command) {
            return getCaseDetail(command.caseId(), command.shaleClientId()).orElseThrow();
        }

        @Override
        public CaseDetailDto updateCaseCoreDetails(UpdateCaseCoreDetailsCommand command) {
            this.updateCaseId = command.caseId();
            this.updateShaleClientId = command.shaleClientId();
            this.updateActorUserId = command.actorUserId();
            this.updateCaseName = command.caseName();
            this.updateCaseNumber = command.caseNumber();
            this.updateSummary = command.summary();
            this.updateExpectedRowVer = command.expectedRowVer();
            this.updateDates = command.caseDates();
            return new CaseDetailDto(command.caseId(), command.caseNumber(), command.caseName(), command.description(), "Open", "Ada Attorney", 10,
                    null, null, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null, null,
                    null, null, null, command.summary(), null, LocalDateTime.of(2026, 1, 2, 0, 0), new byte[] {2});
        }

        @Override
        public CaseDetailDto updateCaseCurrentStatus(UpdateCaseStatusCommand command) {
            return new CaseDetailDto(command.caseId(), "CASE-501", "Smith v. Example", "Detail", "Closed", "Ada Attorney", 10,
                    null, null, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, LocalDateTime.of(2026, 1, 3, 0, 0), new byte[] {3});
        }

        @Override
        public void reorderCaseStatuses(int shaleClientId, int firstStatusId, int secondStatusId) {
            throw new AssertionError("reorderCaseStatuses should not be called");
        }

        private static CaseOverviewDto caseOverview() {
            return caseOverview(501L, "CASE-501");
        }

        private static CaseOverviewDto secondCaseOverview() {
            return caseOverview(502L, "CASE-502");
        }

        private static CaseOverviewDto caseOverview(long caseId, String caseNumber) {
            return new CaseOverviewDto(caseId, caseNumber, "Smith v. Example", "Open", 1, "#00AA00",
                    31, "Ada Attorney", "#111111", 41, "Lara Assistant", "#333333", 10, "PI", "#222222",
                    null, null, null, null, null, null, null, "Caller", "Client", List.of(),
                    "Opposing", List.of("Ada Attorney"), "Overview");
        }
    }

    private static final class RecordingTaskServicePort implements TaskServicePort {
        private long caseId;
        private int shaleClientId;
        private int assignedUserId;
        private int assignedShaleClientId;
        private long detailTaskId;
        private int detailShaleClientId;
        private long completedTaskId;
        private int completedShaleClientId;
        private int completedActorUserId;
        private CreateTaskCommand createdCommand;
        private TaskServicePort.UpdateTaskCommand updatedCommand;

        @Override
        public List<CaseTaskListItemDto> listCaseTasks(long caseId, int shaleClientId) {
            this.caseId = caseId;
            this.shaleClientId = shaleClientId;
            return List.of(new CaseTaskListItemDto(701L, shaleClientId, caseId, "Smith v. Example",
                    "Open", "#00AA00", "#222222", "Ada Attorney", "#111111", false, "Review records", "Read intake packet",
                    1, "#FFAA00", LocalDateTime.of(2026, 1, 2, 12, 0), null,
                    31, "Ada Attorney", "#111111", 32, "Case Creator",
                    LocalDateTime.of(2026, 1, 1, 9, 0), LocalDateTime.of(2026, 1, 1, 10, 0), false));
        }

        @Override
        public List<CaseTaskListItemDto> listAssignedTasks(int assignedUserId, int shaleClientId) {
            this.assignedUserId = assignedUserId;
            this.assignedShaleClientId = shaleClientId;
            return List.of(new CaseTaskListItemDto(701L, shaleClientId, 501L, "Smith v. Example",
                    "Open", "#00AA00", "#222222", "Ada Attorney", "#111111", false, "Review records", "Read intake packet",
                    1, "#FFAA00", LocalDateTime.of(2026, 1, 2, 12, 0), null,
                    assignedUserId, "Ada Attorney", "#111111", 32, "Case Creator",
                    LocalDateTime.of(2026, 1, 1, 9, 0), LocalDateTime.of(2026, 1, 1, 10, 0), false));
        }

        @Override
        public Optional<TaskDetailDto> getTaskDetail(long taskId, int shaleClientId) {
            this.detailTaskId = taskId;
            this.detailShaleClientId = shaleClientId;
            return Optional.of(new TaskDetailDto(taskId, shaleClientId, 501L, "Smith v. Example",
                    "Ada Attorney", "#111111", false, "Open", "#22AA55", "#004488", "Review records", "Read intake packet",
                    LocalDateTime.of(2026, 1, 2, 12, 0), 2, 1, null,
                    31, "Ada Attorney", "#111111", "Case Creator"));
        }

        @Override
        public List<com.shale.core.dto.TaskPriorityOptionDto> listPriorities(int shaleClientId) {
            throw new AssertionError("listPriorities should not be called");
        }

        @Override
        public List<com.shale.core.dto.TaskStatusOptionDto> listStatuses(int shaleClientId) {
            throw new AssertionError("listStatuses should not be called");
        }

        @Override
        public long createTaskWithDefaultStatus(CreateTaskCommand command) {
            this.createdCommand = command;
            return 701L;
        }

        @Override
        public void updateTask(UpdateTaskCommand command) {
            this.updatedCommand = command;
        }

        @Override
        public void completeTask(long taskId, int shaleClientId, int actorUserId) {
            this.completedTaskId = taskId;
            this.completedShaleClientId = shaleClientId;
            this.completedActorUserId = actorUserId;
        }

        @Override
        public void assignTask(long taskId, int shaleClientId, int userId, int assignedByUserId) {
            throw new AssertionError("assignTask should not be called");
        }

        @Override
        public void removeTaskAssignment(long taskId, int shaleClientId, int userId, int actorUserId) {
            throw new AssertionError("removeTaskAssignment should not be called");
        }
    }

    private static final class RecordingContactServicePort implements ContactServicePort {
        private int shaleClientId;
        private String query;
        private int limit;
        private int contactId;
        private int detailShaleClientId;
        private CreateContactCommand createdCommand;

        @Override
        public List<ContactSummary> searchContacts(int shaleClientId, String query, int limit) {
            this.shaleClientId = shaleClientId;
            this.query = query;
            this.limit = limit;
            return List.of(new ContactSummary(801, "Ada Lovelace", "ada@example.test", "303-555-0123"));
        }

        @Override
        public DirectoryPage getContactDirectoryPage(int shaleClientId, int actorUserId, int page, int pageSize, String query, ContactServicePort.DirectoryFilters filters) {
            return new DirectoryPage(List.of(), page, pageSize, 0);
        }

        @Override
        public Optional<ContactDetail> getContactDetail(int contactId, int shaleClientId) {
            this.contactId = contactId;
            this.detailShaleClientId = shaleClientId;
            if (contactId == 404) {
                return Optional.empty();
            }
            return Optional.of(new ContactDetail(contactId, shaleClientId, "Ada Lovelace", "Ada", "Lovelace",
                    "Ada Lovelace", "ada@example.test", "303-555-0123", "123 Main", "1980-01-02", "Notes", null, false, true));
        }

		@Override public List<Definition> getEffectiveContactTypes(int shaleClientId) { return List.of(); }
		@Override public List<Definition> getEffectiveSpecialties(int shaleClientId) { return List.of(); }
		@Override public List<CredentialDefinition> getEffectiveCredentialDefinitions(int shaleClientId) { return List.of(); }
		@Override public List<AdministrationDefinition> listDefinitionsForAdministration(
				DefinitionCategory category, int shaleClientId, int actorUserId) { return List.of(); }
		@Override public Optional<ClassificationProfile> getClassificationProfile(int contactId, int shaleClientId) {
			return Optional.empty();
		}

        @Override
        public int createContact(CreateContactCommand command) {
            this.createdCommand = command;
            return 801;
        }

        @Override
        public boolean updateContact(UpdateContactCommand command) {
            throw new AssertionError("updateContact should not be called");
        }

        @Override
        public boolean softDeleteContact(int contactId, int shaleClientId, int actorUserId) {
            throw new AssertionError("softDeleteContact should not be called");
        }

		@Override public DefinitionMutationResult createDefinition(CreateDefinitionCommand command) { throw unused(); }
		@Override public DefinitionMutationResult updateDefinition(UpdateDefinitionCommand command) { throw unused(); }
		@Override public DefinitionMutationResult setDefinitionActive(DefinitionLifecycleCommand command) { throw unused(); }
		@Override public DefinitionMutationResult removeDefinition(DefinitionLifecycleCommand command) { throw unused(); }
		@Override public DefinitionMutationResult restoreDefinition(DefinitionLifecycleCommand command) { throw unused(); }
		@Override public AssignmentMutationResult assignClassification(AssignClassificationCommand command) { throw unused(); }
		@Override public AssignmentMutationResult removeClassification(AssignmentLifecycleCommand command) { throw unused(); }
		@Override public AssignmentMutationResult restoreClassification(AssignmentLifecycleCommand command) { throw unused(); }
		@Override public List<AssignmentMutationResult> reorderCredentials(ReorderCredentialsCommand command) { return List.of(); }
		@Override public ContactProfileMutationResult updateContactProfile(UpdateContactProfileCommand command) { throw unused(); }
		@Override public ContactProfileMutationResult createContactProfile(CreateContactProfileCommand command) { throw unused(); }

		private static UnsupportedOperationException unused() {
			return new UnsupportedOperationException("Contact classification mutations are outside this API read test double.");
		}
    }

	private static final class RecordingNotificationServicePort implements NotificationServicePort {
		@Override public long notificationHighWaterMark(int shaleClientId, int userId) { return 101; }
        private int shaleClientId;
        private int userId;

        @Override
        public List<NotificationSummary> listUnreadNotifications(int shaleClientId, int userId) {
            this.shaleClientId = shaleClientId;
            this.userId = userId;
            return List.of(new NotificationSummary(100L, shaleClientId, userId, "INFO",
                    "Development proof notification", "Request context reached service layer.", Instant.EPOCH));
        }

		@Override
		public NotificationPage listNotifications(int shaleClientId,int userId,NotificationCursor cursor,int limit){
			this.shaleClientId=shaleClientId;this.userId=userId;
			return new NotificationPage(List.of(new NotificationSummary(101,shaleClientId,userId,"TASK","Title","Body",Instant.EPOCH)),NotificationCursor.after(101),false);
		}

		@Override public int countUnreadNotifications(int shaleClientId,int userId){this.shaleClientId=shaleClientId;this.userId=userId;return 3;}
		@Override public Optional<NotificationActivationTarget> findActivationTarget(int shaleClientId,int userId,long id){this.shaleClientId=shaleClientId;this.userId=userId;return id==101?Optional.of(new NotificationActivationTarget(id,"Task",77,55L,"ASSIGNED")):Optional.empty();}

        @Override
        public void markRead(int shaleClientId, int userId, long notificationId) {
            throw new AssertionError("markRead should not be called");
        }

        @Override
        public void dismiss(int shaleClientId, int userId, long notificationId) {
            throw new AssertionError("dismiss should not be called");
        }

        @Override
        public Optional<Long> createTaskAssignedNotification(TaskNotificationCommand command) {
            throw new AssertionError("createTaskAssignedNotification should not be called");
        }

        @Override
        public Optional<Long> createTaskNoteAddedNotification(TaskNotificationCommand command) {
            throw new AssertionError("createTaskNoteAddedNotification should not be called");
        }

        @Override
        public Optional<Long> createTaskDueDateNotification(TaskDueDateNotificationCommand command) {
            throw new AssertionError("createTaskDueDateNotification should not be called");
        }

        @Override
        public Optional<Long> createTaskActionNotification(TaskActionNotificationCommand command) {
            throw new AssertionError("createTaskActionNotification should not be called");
        }

        @Override
        public Optional<Long> createCalendarEventAssignedNotification(CalendarEventNotificationCommand command) {
            throw new AssertionError("createCalendarEventAssignedNotification should not be called");
        }
    }

    @Test
    void healthStillReturnsOk() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));
    }

    @Test
    void caseSearchFailsClosedUntilServerSessionContextExists() throws Exception {
        mockMvc.perform(get("/api/cases/search").param("query", "smith"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.message", containsString("Authentication is required")))
                .andExpect(jsonPath("$.path").value("/api/cases/search"));
    }

    @Test
    void caseDetailRouteFailsClosedUntilServerSessionContextExists() throws Exception {
        mockMvc.perform(get("/api/cases/123"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.path").value("/api/cases/123"));
    }

    @Test
    void caseTasksRouteFailsClosedUntilServerSessionContextExists() throws Exception {
        mockMvc.perform(get("/api/cases/123/tasks"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.path").value("/api/cases/123/tasks"));
    }

    @Test
    void caseUpdatesRouteFailsClosedUntilServerSessionContextExists() throws Exception {
        mockMvc.perform(get("/api/cases/123/updates"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.path").value("/api/cases/123/updates"));
    }

    @Test
    void contactSearchFailsClosedUntilServerSessionContextExists() throws Exception {
        mockMvc.perform(get("/api/contacts/search").param("query", "ada"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.path").value("/api/contacts/search"));
    }

    @Test
    void unreadNotificationsFailClosedUntilServerSessionContextExists() throws Exception {
        mockMvc.perform(get("/api/notifications/unread"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.path").value("/api/notifications/unread"));
    }
}
