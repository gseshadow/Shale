package com.shale.server.controller;

import com.shale.core.validation.ValueUpdate;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.List;
import java.util.EnumMap;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.shale.core.dto.CaseDetailDto;
import com.shale.core.dto.CaseOverviewDto;
import com.shale.core.dto.CaseStatusDto;
import com.shale.core.dto.PracticeAreaDto;
import com.shale.core.dto.CaseTaskListItemDto;
import com.shale.core.dto.CaseUpdateDto;
import com.shale.core.dto.TaskDetailDto;
import com.shale.core.dto.TaskPriorityOptionDto;
import com.shale.core.service.CaseServicePort;
import com.shale.core.service.CaseServicePort.AddCaseNoteCommand;
import com.shale.core.service.CaseServicePort.CreateCaseCommand;
import com.shale.core.service.CaseServicePort.UpdateCaseCoreDetailsCommand;
import com.shale.core.service.CaseServicePort.UpdateCaseStatusCommand;
import com.shale.core.service.CaseServicePort.UpdateCaseAssignmentCommand;
import com.shale.core.model.CaseDateAggregateCommand;
import com.shale.core.model.CompatibilityCaseDateMutation;
import com.shale.core.model.MigratedCaseDateKey;
import com.shale.core.service.ContactServicePort;
import com.shale.core.service.ContactServicePort.ContactDetail;
import com.shale.core.service.ContactServicePort.ContactSummary;
import com.shale.core.service.NotificationServicePort;
import com.shale.core.service.NotificationServicePort.NotificationSummary;
import com.shale.core.service.NotificationServicePort.NotificationCursor;
import com.shale.core.service.NotificationServicePort.NotificationPage;
import com.shale.core.service.NotificationServicePort.NotificationActivationTarget;
import com.shale.core.service.OrganizationServicePort;
import com.shale.core.service.OrganizationServicePort.OrganizationDetail;
import com.shale.core.service.OrganizationServicePort.OrganizationSummary;
import com.shale.core.service.OrganizationServicePort.CreateOrganizationCommand;
import com.shale.core.service.OrganizationServicePort.UpdateOrganizationCommand;
import com.shale.core.service.TaskServicePort;
import com.shale.core.service.TaskServicePort.CreateTaskCommand;
import com.shale.core.service.TaskServicePort.UpdateTaskCommand;
import com.shale.core.service.UserServicePort;
import com.shale.core.service.UserServicePort.UserDetail;
import com.shale.core.service.UserServicePort.UserSummary;
import com.shale.server.dto.PagedResponse;
import com.shale.server.runtime.ServerRuntimeSessionState;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@Tag(name = "Read API", description = "Tenant-scoped read endpoints for the Shale web app")
@SecurityRequirement(name = "bearerAuth")
public final class ApiReadController {
    public record AddCaseUpdateRequest(String noteText) {
    }

    public record CreateCaseTaskRequest(String title, String description, String dueDate) {
    }

    public record CreateCaseRequest(
            String caseName,
            String caseNumber,
            Integer practiceAreaId,
            Integer responsibleAttorneyUserId,
            List<CreateMappedCaseDateRequest> caseDates,
            String summary,
            String description) {
    }

    public record CreateMappedCaseDateRequest(String systemKey, Integer caseDateTypeId,
            String startsAt, String endsAt, Boolean allDay) {}

    public record UpdateCaseAssignmentRequest(Integer practiceAreaId, Integer responsibleAttorneyUserId) {
    }

    public record UpdateCaseCoreDetailsRequest(
            String caseName,
            String description,
            String summary,
            String expectedRowVer,
            List<MappedCaseDateUpdateRequest> mappedCaseDates) {
    }

    public record MappedCaseDateUpdateRequest(String key, String systemKey, Long occurrenceId,
            Integer caseDateTypeId, String startsAt, String endsAt, Boolean allDay,
            String occurrenceRowVer, Boolean absent, String absenceCaseRowVer) {}

    public record UpdateCaseStatusRequest(Integer statusId) {
    }

    public record UpdateTaskRequest(String title, String description, String dueDate, Integer priorityId, Integer assignedUserId) {
    }

    public record CreateContactRequest(
            String name,
            String firstName,
            String lastName,
            String email,
            String phone,
            String address,
            String dateOfBirth,
            String condition,
            Boolean deceased,String phoneExtension) {
        public CreateContactRequest(
            String name,
            String firstName,
            String lastName,
            String email,
            String phone,
            String address,
            String dateOfBirth,
            String condition,
            Boolean deceased){this(name,firstName,lastName,email,phone,address,dateOfBirth,condition,deceased,null);}

    }

    public record UpdateContactRequest(
            String name,
            String firstName,
            String lastName,
            String email,
            String phone,
            String address,
            String dateOfBirth,
            String condition,
            Boolean deceased) {
    }

    public record UpdateContactV2Request(UpdateContactRequest details,String expectedUpdatedAt,ValueUpdate phone,ValueUpdate email) {}
    public record UpdateOrganizationV2Request(UpdateOrganizationRequest details,String rowVer,ValueUpdate phone,ValueUpdate fax,ValueUpdate email) {}

    public record CreateOrganizationRequest(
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
			String notes,
			Integer organizationTypeId,String phoneExtension,String faxExtension) {
        public CreateOrganizationRequest(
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
			String notes,
			Integer organizationTypeId){this(name,phone,fax,email,website,address1,address2,city,state,postalCode,country,notes,organizationTypeId,null,null);}

    }

    public record UpdateOrganizationRequest(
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
			String notes,
			Integer organizationTypeId,
			String rowVer) {
    }

    private static final int DEFAULT_SEARCH_LIMIT = 25;

    private final CaseServicePort caseServicePort;
    private final TaskServicePort taskServicePort;
    private final ContactServicePort contactServicePort;
    private final NotificationServicePort notificationServicePort;
    private final OrganizationServicePort organizationServicePort;
    private final UserServicePort userServicePort;
    private final ServerRuntimeSessionState runtimeSessionState;

    public ApiReadController(
            CaseServicePort caseServicePort,
            TaskServicePort taskServicePort,
            ContactServicePort contactServicePort,
            NotificationServicePort notificationServicePort,
            OrganizationServicePort organizationServicePort,
            UserServicePort userServicePort,
            ServerRuntimeSessionState runtimeSessionState) {
        this.caseServicePort = caseServicePort;
        this.taskServicePort = taskServicePort;
        this.contactServicePort = contactServicePort;
        this.notificationServicePort = notificationServicePort;
        this.organizationServicePort = organizationServicePort;
        this.userServicePort = userServicePort;
        this.runtimeSessionState = runtimeSessionState;
    }

    @Operation(summary = "Search cases", description = "Returns the first matching cases for the authenticated tenant. Preserved list response for existing clients.")
    @GetMapping("/api/cases/search")
    public List<CaseOverviewDto> searchCases(@RequestParam(name = "query", defaultValue = "") String query) {
        String safeQuery = ApiValidation.searchQuery(query);
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        return caseServicePort.searchCases(safeQuery, shaleClientId, runtimeSessionState.requireUserId(), DEFAULT_SEARCH_LIMIT);
    }

    @Operation(summary = "Search cases with pagination metadata", description = "Returns a page-shaped response for web clients. total is null because no cheap count is currently available.")
    @GetMapping("/api/cases/search-page")
    public PagedResponse<CaseOverviewDto> searchCasesPage(
            @RequestParam(name = "query", defaultValue = "") String query,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "25") int size) {
        String safeQuery = ApiValidation.searchQuery(query);
        int safePage = ApiValidation.page(page);
        int safeSize = ApiValidation.size(size);
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        List<CaseOverviewDto> items = caseServicePort.searchCasesPage(
                safeQuery,
                shaleClientId,
                runtimeSessionState.requireUserId(),
                Math.multiplyExact(safePage, safeSize),
                safeSize);
        return new PagedResponse<>(items, safePage, safeSize, null);
    }

    @Operation(summary = "List my cases", description = "Returns cases assigned to the current authenticated user.")
    @GetMapping("/api/cases/assigned")
    public List<CaseOverviewDto> listAssignedCases() {
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        int userId = runtimeSessionState.requireUserId();
        return caseServicePort.listAssignedCases(userId, shaleClientId, DEFAULT_SEARCH_LIMIT);
    }

    @Operation(summary = "Create case", description = "Creates a basic tenant-scoped case and returns the refreshed case detail.")
    @PostMapping("/api/cases")
    public CaseDetailDto createCase(@RequestBody CreateCaseRequest request) {
        String caseName = ApiValidation.caseName(request == null ? null : request.caseName());
        String caseNumber = ApiValidation.optionalContactText(request == null ? null : request.caseNumber(), "caseNumber", 200);
        if (request == null || request.practiceAreaId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "practiceAreaId is required.");
        }
        if (request.responsibleAttorneyUserId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "responsibleAttorneyUserId is required.");
        }
        int practiceAreaId = Math.toIntExact(ApiValidation.positiveId(request.practiceAreaId(), "practiceAreaId"));
        int responsibleAttorneyUserId = Math.toIntExact(ApiValidation.positiveId(request.responsibleAttorneyUserId(), "responsibleAttorneyUserId"));
        List<CaseServicePort.CreateMappedCaseDate> caseDates = request.caseDates() == null ? List.of()
                : request.caseDates().stream().map(this::parseCreateCaseDate).toList();
        String summary = ApiValidation.optionalCaseSummary(request.summary());
        String description = ApiValidation.optionalCaseDescription(request.description());
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        int userId = runtimeSessionState.requireUserId();
        return caseServicePort.createCase(new CreateCaseCommand(shaleClientId, userId, caseName, caseNumber,
                practiceAreaId, responsibleAttorneyUserId, caseDates, summary, description));
    }

    private CaseServicePort.CreateMappedCaseDate parseCreateCaseDate(CreateMappedCaseDateRequest value) {
        if (value == null || value.systemKey() == null || value.systemKey().isBlank())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "caseDates.systemKey is required.");
        java.time.LocalDateTime startsAt = parseIsoDateTime(value.startsAt(), "caseDates.startsAt");
        java.time.LocalDateTime endsAt = value.endsAt() == null || value.endsAt().isBlank() ? null
                : parseIsoDateTime(value.endsAt(), "caseDates.endsAt");
        return new CaseServicePort.CreateMappedCaseDate(value.systemKey().trim(), value.caseDateTypeId(),
                startsAt, endsAt, Boolean.TRUE.equals(value.allDay()));
    }

    private static java.time.LocalDateTime parseIsoDateTime(String value, String field) {
        if (value == null || value.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + " is required.");
        try { return java.time.LocalDateTime.parse(value.trim()); }
        catch (java.time.format.DateTimeParseException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + " must be an ISO local date-time."); }
    }

    @Operation(summary = "List my tasks", description = "Returns active tasks assigned to the current authenticated user.")
    @GetMapping("/api/tasks/assigned")
    public List<CaseTaskListItemDto> listAssignedTasks() {
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        int userId = runtimeSessionState.requireUserId();
        return taskServicePort.listAssignedTasks(userId, shaleClientId);
    }

    @Operation(summary = "Get case detail", description = "Returns one tenant-scoped case detail record.")
    @GetMapping("/api/cases/{caseId:\\d+}")
    public Object getCase(@PathVariable("caseId") long caseId) {
        long safeCaseId = ApiValidation.positiveId(caseId, "caseId");
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        int actor = runtimeSessionState.requireUserId();
        return caseServicePort.getAuthoritativeCaseDetail(safeCaseId, shaleClientId, actor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Case not found."));
    }


    @Operation(summary = "Update case core details", description = "Updates safe core fields for one tenant-scoped case and returns the refreshed case detail.")
    @PatchMapping("/api/cases/{caseId:\\d+}/core-details")
    public CaseDetailDto updateCaseCoreDetails(
            @PathVariable("caseId") long caseId,
            @RequestBody UpdateCaseCoreDetailsRequest request) {
        long safeCaseId = ApiValidation.positiveId(caseId, "caseId");
        String caseName = ApiValidation.caseName(request == null ? null : request.caseName());
        String description = ApiValidation.optionalCaseDescription(request == null ? null : request.description());
        String summary = ApiValidation.optionalCaseSummary(request == null ? null : request.summary());
        byte[] expectedRowVer = parseExpectedRowVer(request == null ? null : request.expectedRowVer());
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        int userId = runtimeSessionState.requireUserId();
        CaseDetailDto current = caseServicePort.getAuthoritativeCaseDetail(safeCaseId, shaleClientId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Case not found."));
        CaseDateAggregateCommand dates = mappedDateCommand(safeCaseId, shaleClientId, userId, expectedRowVer,
                request == null ? null : request.mappedCaseDates());
        CaseDetailDto updated;
        try {
            updated = caseServicePort.updateCaseCoreDetails(new UpdateCaseCoreDetailsCommand(
                    safeCaseId, shaleClientId, userId, caseName, current.getCaseNumber(),
                    description, summary, expectedRowVer, dates));
        } catch (IllegalStateException conflict) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Case details changed. Reload before saving.");
        }
        if (updated == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Case details were changed by someone else. Refresh and try again.");
        }
        return updated;
    }

    @Operation(summary = "Update case assignment", description = "Updates assignment/classification fields for one tenant-scoped case and returns the refreshed case detail.")
    @PatchMapping("/api/cases/{caseId:\\d+}/assignment")
    public CaseDetailDto updateCaseAssignment(
            @PathVariable("caseId") long caseId,
            @RequestBody UpdateCaseAssignmentRequest request) {
        long safeCaseId = ApiValidation.positiveId(caseId, "caseId");
        if (request == null || request.practiceAreaId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "practiceAreaId is required.");
        }
        if (request.responsibleAttorneyUserId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "responsibleAttorneyUserId is required.");
        }
        int practiceAreaId = Math.toIntExact(ApiValidation.positiveId(request.practiceAreaId(), "practiceAreaId"));
        int responsibleAttorneyUserId = Math.toIntExact(ApiValidation.positiveId(request.responsibleAttorneyUserId(), "responsibleAttorneyUserId"));
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        int userId = runtimeSessionState.requireUserId();
        CaseDetailDto updated = caseServicePort.updateCaseAssignment(new UpdateCaseAssignmentCommand(
                safeCaseId, shaleClientId, userId, practiceAreaId, responsibleAttorneyUserId));
        if (updated == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Case not found.");
        }
        return updated;
    }


    @Operation(summary = "List case tasks", description = "Returns tasks for one tenant-scoped case.")
    @GetMapping("/api/cases/{caseId:\\d+}/tasks")
    public List<CaseTaskListItemDto> listCaseTasks(@PathVariable("caseId") long caseId) {
        long safeCaseId = ApiValidation.positiveId(caseId, "caseId");
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        return taskServicePort.listCaseTasks(safeCaseId, shaleClientId);
    }


    @Operation(summary = "Create case task", description = "Creates a task linked to one tenant-scoped case using the authenticated user as creator.")
    @PostMapping("/api/cases/{caseId:\\d+}/tasks")
    public List<CaseTaskListItemDto> createCaseTask(
            @PathVariable("caseId") long caseId,
            @RequestBody CreateCaseTaskRequest request) {
        long safeCaseId = ApiValidation.positiveId(caseId, "caseId");
        String title = ApiValidation.taskTitle(request == null ? null : request.title());
        String description = ApiValidation.optionalTaskDescription(request == null ? null : request.description());
        LocalDateTime dueAt = parseOptionalDueDate(request == null ? null : request.dueDate());
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        int userId = runtimeSessionState.requireUserId();
        taskServicePort.createTaskWithDefaultStatus(new CreateTaskCommand(
                safeCaseId,
                shaleClientId,
                userId,
                title,
                description,
                dueAt,
                null,
                null));
        return taskServicePort.listCaseTasks(safeCaseId, shaleClientId);
    }

    @Operation(summary = "List case updates", description = "Returns notes/updates for one tenant-scoped case.")
    @GetMapping("/api/cases/{caseId:\\d+}/updates")
    public List<CaseUpdateDto> listCaseUpdates(@PathVariable("caseId") long caseId) {
        long safeCaseId = ApiValidation.positiveId(caseId, "caseId");
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        return caseServicePort.listCaseUpdates(safeCaseId, shaleClientId);
    }


    @Operation(summary = "Add case update", description = "Adds a user-authored note/update to one tenant-scoped case.")
    @PostMapping("/api/cases/{caseId:\\d+}/updates")
    public List<CaseUpdateDto> addCaseUpdate(
            @PathVariable("caseId") long caseId,
            @RequestBody AddCaseUpdateRequest request) {
        long safeCaseId = ApiValidation.positiveId(caseId, "caseId");
        String noteText = ApiValidation.noteText(request == null ? null : request.noteText());
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        int userId = runtimeSessionState.requireUserId();
        caseServicePort.addCaseNote(new AddCaseNoteCommand(safeCaseId, shaleClientId, userId, noteText));
        return caseServicePort.listCaseUpdates(safeCaseId, shaleClientId);
    }


    @Operation(summary = "List effective case statuses", description = "Returns active effective case statuses available to the authenticated tenant for case status changes.")
    @GetMapping("/api/lookups/case-statuses")
    public List<CaseStatusDto> listCaseStatusLookup() {
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        return caseServicePort.listCaseStatuses(shaleClientId, false);
    }

    @Operation(summary = "List effective Case Date types", description = "Returns active tenant-effective Case Date families for web forms.")
    @GetMapping("/api/lookups/case-date-types")
    public List<String> listCaseDateTypeLookup() {
        return caseServicePort.listAvailableCompatibilityCaseDateFamilies(
                runtimeSessionState.requireShaleClientId(), runtimeSessionState.requireUserId());
    }

    @Operation(summary = "Update case status", description = "Changes the current status for one tenant-scoped case and returns the refreshed case detail.")
    @PatchMapping("/api/cases/{caseId:\\d+}/status")
    public CaseDetailDto updateCaseStatus(
            @PathVariable("caseId") long caseId,
            @RequestBody UpdateCaseStatusRequest request) {
        long safeCaseId = ApiValidation.positiveId(caseId, "caseId");
        int statusId = Math.toIntExact(ApiValidation.positiveId(request == null || request.statusId() == null ? 0 : request.statusId(), "statusId"));
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        int userId = runtimeSessionState.requireUserId();
        CaseDetailDto updated = caseServicePort.updateCaseCurrentStatus(new UpdateCaseStatusCommand(
                safeCaseId,
                shaleClientId,
                userId,
                statusId));
        if (updated == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Case not found.");
        }
        return updated;
    }

    @Operation(summary = "List task priorities", description = "Returns active effective task priorities available to the authenticated tenant.")
    @GetMapping("/api/lookups/task-priorities")
    public List<TaskPriorityOptionDto> listTaskPriorityLookup() {
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        return taskServicePort.listPriorities(shaleClientId);
    }

    @Operation(summary = "Get task detail", description = "Returns one tenant-scoped task detail record.")
    @GetMapping("/api/tasks/{taskId:\\d+}")
    public TaskDetailDto getTask(@PathVariable("taskId") long taskId) {
        long safeTaskId = ApiValidation.positiveId(taskId, "taskId");
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        return taskServicePort.getTaskDetail(safeTaskId, shaleClientId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found."));
    }


    @Operation(summary = "Update task detail", description = "Updates supported tenant-scoped task fields and returns the refreshed task detail.")
    @PatchMapping("/api/tasks/{taskId:\\d+}")
    public TaskDetailDto updateTask(
            @PathVariable("taskId") long taskId,
            @RequestBody UpdateTaskRequest request) {
        long safeTaskId = ApiValidation.positiveId(taskId, "taskId");
        String title = ApiValidation.taskTitle(request == null ? null : request.title());
        String description = ApiValidation.optionalTaskDescription(request == null ? null : request.description());
        LocalDateTime dueAt = parseOptionalDueDate(request == null ? null : request.dueDate());
        Integer priorityId = request == null ? null : request.priorityId();
        if (priorityId != null) {
            priorityId = Math.toIntExact(ApiValidation.positiveId(priorityId, "priorityId"));
        }
        Integer assignedUserId = request == null ? null : request.assignedUserId();
        if (assignedUserId != null) {
            assignedUserId = Math.toIntExact(ApiValidation.positiveId(assignedUserId, "assignedUserId"));
        }
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        int userId = runtimeSessionState.requireUserId();
        TaskDetailDto current = taskServicePort.getTaskDetail(safeTaskId, shaleClientId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found."));
        taskServicePort.updateTask(new UpdateTaskCommand(
                safeTaskId,
                shaleClientId,
                userId,
                title,
                description,
                dueAt,
                current.statusId(),
                priorityId,
                assignedUserId));
        return taskServicePort.getTaskDetail(safeTaskId, shaleClientId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found."));
    }


    @Operation(summary = "Complete task", description = "Marks one tenant-scoped task complete for the authenticated user.")
    @PatchMapping("/api/tasks/{taskId:\\d+}/complete")
    public TaskDetailDto completeTask(@PathVariable("taskId") long taskId) {
        long safeTaskId = ApiValidation.positiveId(taskId, "taskId");
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        int userId = runtimeSessionState.requireUserId();
        taskServicePort.completeTask(safeTaskId, shaleClientId, userId);
        return taskServicePort.getTaskDetail(safeTaskId, shaleClientId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found."));
    }


    @Operation(summary = "Create contact", description = "Creates a tenant-scoped contact for the authenticated user and returns the refreshed contact detail.")
    @PostMapping("/api/contacts")
    public ContactDetail createContact(@RequestBody CreateContactRequest request) {
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        int userId = runtimeSessionState.requireUserId();
        String firstName = ApiValidation.optionalContactNamePart(request == null ? null : request.firstName(), "First name");
        String lastName = ApiValidation.optionalContactNamePart(request == null ? null : request.lastName(), "Last name");
        String displayName = ApiValidation.optionalContactDisplayName(request == null ? null : request.name());
        if ((firstName == null || firstName.isBlank()) && (lastName == null || lastName.isBlank()) && (displayName == null || displayName.isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "At least a display name, first name, or last name is required.");
        }
        String email = ApiValidation.optionalEmail(request == null ? null : request.email(), "Email");
        String phone = ApiValidation.optionalPhone(request == null ? null : request.phone(),request==null?null:request.phoneExtension(), "phone");
        String address = ApiValidation.optionalContactText(request == null ? null : request.address(), "Address", 2000);
        String dateOfBirth = ApiValidation.optionalDateText(request == null ? null : request.dateOfBirth(), "Date of birth");
        String condition = ApiValidation.optionalContactText(request == null ? null : request.condition(), "Notes", 10000);
        int contactId = contactServicePort.createContact(new ContactServicePort.CreateContactCommand(
                shaleClientId, userId, displayName, firstName, lastName, email, phone, address, dateOfBirth, condition, request == null ? null : request.deceased()));
        return contactServicePort.getContactDetail(contactId, shaleClientId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Contact not found."));
    }

    @Operation(summary = "Get contact detail", description = "Returns one tenant-scoped contact detail record.")
    @GetMapping("/api/contacts/{contactId:\\d+}")
    public ContactDetail getContact(@PathVariable("contactId") int contactId) {
        int safeContactId = Math.toIntExact(ApiValidation.positiveId(contactId, "contactId"));
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        return contactServicePort.getContactDetail(safeContactId, shaleClientId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Contact not found."));
    }


    @Operation(summary = "Update contact detail", description = "Updates supported tenant-scoped contact fields and returns the refreshed contact detail.")
    @PatchMapping("/api/contacts/{contactId:\\d+}")
    public ContactDetail updateContact(@PathVariable("contactId") int contactId, @RequestBody UpdateContactRequest request) {
        int safeContactId = Math.toIntExact(ApiValidation.positiveId(contactId, "contactId"));
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        int userId = runtimeSessionState.requireUserId();
        String firstName = ApiValidation.optionalContactNamePart(request == null ? null : request.firstName(), "First name");
        String lastName = ApiValidation.optionalContactNamePart(request == null ? null : request.lastName(), "Last name");
        String displayName = ApiValidation.optionalContactDisplayName(request == null ? null : request.name());
        if ((firstName == null || firstName.isBlank()) && (lastName == null || lastName.isBlank()) && (displayName == null || displayName.isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "At least a display name, first name, or last name is required.");
        }
        String email = request == null ? null : request.email();
        String phone = request == null ? null : request.phone();
        String address = ApiValidation.optionalContactText(request == null ? null : request.address(), "Address", 2000);
        String dateOfBirth = ApiValidation.optionalDateText(request == null ? null : request.dateOfBirth(), "Date of birth");
        String condition = ApiValidation.optionalContactText(request == null ? null : request.condition(), "Notes", 10000);
        boolean updated = contactServicePort.updateContact(new ContactServicePort.UpdateContactCommand(
                safeContactId, shaleClientId, userId, displayName, firstName, lastName, email, phone, address, dateOfBirth, condition, request == null ? null : request.deceased()));
        if (!updated) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Contact not found.");
        }
        return contactServicePort.getContactDetail(safeContactId, shaleClientId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Contact not found."));
    }

    @PatchMapping("/api/v2/contacts/{contactId:\\d+}")
    public ContactDetail updateContactV2(@PathVariable("contactId") int contactId,@RequestBody UpdateContactV2Request request){
        int tenant=runtimeSessionState.requireShaleClientId(),actor=runtimeSessionState.requireUserId();ApiValidation.positiveId(contactId,"contactId");
        if(request==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"An update is required.");
        var old=contactServicePort.getContactDetail(contactId,tenant).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Contact not found."));var d=request.details();
        java.time.Instant expected;
        try{if(request.expectedUpdatedAt()==null&&old.updatedAt()!=null)throw new IllegalArgumentException();expected=request.expectedUpdatedAt()==null?null:java.time.Instant.parse(request.expectedUpdatedAt());}catch(java.time.DateTimeException|IllegalArgumentException invalid){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"The opening Contact timestamp is required in ISO format.");}
        if(!java.util.Objects.equals(old.updatedAt(),expected==null?null:expected.toString()))throw new ResponseStatusException(HttpStatus.CONFLICT,"Contact changed. Reload before saving.");
        boolean changed;try{changed=contactServicePort.updateContact(new ContactServicePort.UpdateContactCommand(contactId,tenant,actor,
            d==null||d.name()==null?old.name():d.name(),d==null||d.firstName()==null?old.firstName():d.firstName(),d==null||d.lastName()==null?old.lastName():d.lastName(),null,null,
            d==null||d.address()==null?old.address():d.address(),d==null||d.dateOfBirth()==null?old.dateOfBirth():d.dateOfBirth(),d==null||d.condition()==null?old.condition():d.condition(),d==null?null:d.deceased(),expected,
            request.phone()==null?ValueUpdate.retain():request.phone(),request.email()==null?ValueUpdate.retain():request.email()));}catch(IllegalStateException conflict){throw new ResponseStatusException(HttpStatus.CONFLICT,"This record changed. Reload before saving.");}
        if(!changed)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Contact not found.");
        return contactServicePort.getContactDetail(contactId,tenant).orElseThrow();
    }

    @Operation(summary = "Search contacts", description = "Returns the first matching contacts for the authenticated tenant. Preserved list response for existing clients.")
    @GetMapping("/api/contacts/search")
    public List<ContactSummary> searchContacts(@RequestParam(name = "query", defaultValue = "") String query) {
        String safeQuery = ApiValidation.searchQuery(query);
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        return contactServicePort.searchContacts(shaleClientId, safeQuery, DEFAULT_SEARCH_LIMIT);
    }

    @Operation(summary = "Search contacts with pagination metadata", description = "Returns a page-shaped contact search response. total is null because no cheap count is currently available.")
    @GetMapping("/api/contacts/search-page")
    public PagedResponse<ContactSummary> searchContactsPage(
            @RequestParam(name = "query", defaultValue = "") String query,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "25") int size) {
        String safeQuery = ApiValidation.searchQuery(query);
        int safePage = ApiValidation.page(page);
        int safeSize = ApiValidation.size(size);
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        List<ContactSummary> fetched = contactServicePort.searchContacts(
                shaleClientId,
                safeQuery,
                ApiValidation.searchLimitForPage(safePage, safeSize));
        return new PagedResponse<>(slice(fetched, safePage, safeSize), safePage, safeSize, null);
    }



    @Operation(summary = "Create organization", description = "Creates a tenant-scoped organization for the authenticated user and returns the refreshed organization detail.")
    @PostMapping("/api/organizations")
    public OrganizationDetail createOrganization(@RequestBody CreateOrganizationRequest request) {
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        int userId = runtimeSessionState.requireUserId();
        String name = ApiValidation.organizationName(request == null ? null : request.name());
        String phone = ApiValidation.optionalPhone(request == null ? null : request.phone(),request==null?null:request.phoneExtension(), "phone");
        String fax = ApiValidation.optionalPhone(request == null ? null : request.fax(),request==null?null:request.faxExtension(), "fax");
        String email = ApiValidation.optionalEmail(request == null ? null : request.email(), "Email");
        String website = ApiValidation.optionalOrganizationText(request == null ? null : request.website(), "Website", 500);
        String address1 = ApiValidation.optionalOrganizationText(request == null ? null : request.address1(), "Address line 1", 500);
        String address2 = ApiValidation.optionalOrganizationText(request == null ? null : request.address2(), "Address line 2", 500);
        String city = ApiValidation.optionalOrganizationText(request == null ? null : request.city(), "City", 200);
        String state = ApiValidation.optionalOrganizationText(request == null ? null : request.state(), "State", 100);
        String postalCode = ApiValidation.optionalOrganizationText(request == null ? null : request.postalCode(), "Zip", 100);
        String country = ApiValidation.optionalOrganizationText(request == null ? null : request.country(), "Country", 100);
        String notes = ApiValidation.optionalOrganizationText(request == null ? null : request.notes(), "Notes", 10000);
        int organizationId = organizationServicePort.createOrganization(new CreateOrganizationCommand(
                shaleClientId, userId, name, phone, fax, email, website, address1, address2, city, state, postalCode, country, notes,request==null?null:request.organizationTypeId()));
        return organizationServicePort.getOrganizationDetail(organizationId, shaleClientId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found."));
    }

    @Operation(summary = "Search organizations", description = "Returns the first matching organizations for the authenticated tenant.")
    @GetMapping("/api/organizations/search")
    public List<OrganizationSummary> searchOrganizations(@RequestParam(name = "query", defaultValue = "") String query) {
        String safeQuery = ApiValidation.searchQuery(query);
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        return organizationServicePort.searchOrganizations(shaleClientId, safeQuery, DEFAULT_SEARCH_LIMIT);
    }

    @Operation(summary = "Get organization detail", description = "Returns one tenant-scoped organization detail record.")
    @GetMapping("/api/organizations/{organizationId:\\d+}")
    public OrganizationDetail getOrganization(@PathVariable("organizationId") int organizationId) {
        int safeOrganizationId = Math.toIntExact(ApiValidation.positiveId(organizationId, "organizationId"));
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        return organizationServicePort.getOrganizationDetail(safeOrganizationId, shaleClientId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found."));
    }

    @Operation(summary = "Update organization detail", description = "Updates supported tenant-scoped organization fields and returns the refreshed organization detail.")
    @PatchMapping("/api/organizations/{organizationId:\\d+}")
    public OrganizationDetail updateOrganization(@PathVariable("organizationId") int organizationId, @RequestBody UpdateOrganizationRequest request) {
        int safeOrganizationId = Math.toIntExact(ApiValidation.positiveId(organizationId, "organizationId"));
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        int userId = runtimeSessionState.requireUserId();
		OrganizationDetail opening=organizationServicePort.getOrganizationDetail(safeOrganizationId,shaleClientId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Organization not found."));
		String name = request==null||request.name()==null?opening.name():ApiValidation.organizationName(request.name());
		String phone = request==null||request.phone()==null?opening.phone():request.phone();
		String fax = request==null||request.fax()==null?opening.fax():request.fax();
		String email = request==null||request.email()==null?opening.email():request.email();
		String website = request==null||request.website()==null?opening.website():ApiValidation.optionalOrganizationText(request.website(), "Website", 500);
		String address1 = request==null||request.address1()==null?opening.address1():ApiValidation.optionalOrganizationText(request.address1(), "Address line 1", 500);
		String address2 = request==null||request.address2()==null?opening.address2():ApiValidation.optionalOrganizationText(request.address2(), "Address line 2", 500);
		String city = request==null||request.city()==null?opening.city():ApiValidation.optionalOrganizationText(request.city(), "City", 200);
		String state = request==null||request.state()==null?opening.state():ApiValidation.optionalOrganizationText(request.state(), "State", 100);
		String postalCode = request==null||request.postalCode()==null?opening.postalCode():ApiValidation.optionalOrganizationText(request.postalCode(), "Zip", 100);
		String country = request==null||request.country()==null?opening.country():ApiValidation.optionalOrganizationText(request.country(), "Country", 100);
		String notes = request==null||request.notes()==null?opening.notes():ApiValidation.optionalOrganizationText(request.notes(), "Notes", 10000);
        boolean updated = organizationServicePort.updateOrganization(new UpdateOrganizationCommand(
                safeOrganizationId, shaleClientId, userId, name, phone, fax, email, website, address1, address2, city, state, postalCode, country, notes,request==null?null:request.organizationTypeId(),decodeOptionalRowVer(request==null?null:request.rowVer())));
        if (!updated) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found.");
        }
        return organizationServicePort.getOrganizationDetail(safeOrganizationId, shaleClientId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found."));
    }


    @PatchMapping("/api/v2/organizations/{organizationId:\\d+}")
    public OrganizationDetail updateOrganizationV2(@PathVariable("organizationId") int organizationId,@RequestBody UpdateOrganizationV2Request request){
        int tenant=runtimeSessionState.requireShaleClientId(),actor=runtimeSessionState.requireUserId();ApiValidation.positiveId(organizationId,"organizationId");
        if(request==null||request.rowVer()==null||request.rowVer().isBlank())throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"The opening Organization version is required.");
        var old=organizationServicePort.getOrganizationDetail(organizationId,tenant).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Organization not found."));var d=request.details();
        boolean saved;try{saved=organizationServicePort.updateOrganization(new UpdateOrganizationCommand(organizationId,tenant,actor,
            d==null||d.name()==null?old.name():d.name(),old.phone(),old.fax(),old.email(),d==null||d.website()==null?old.website():d.website(),
            d==null||d.address1()==null?old.address1():d.address1(),d==null||d.address2()==null?old.address2():d.address2(),d==null||d.city()==null?old.city():d.city(),d==null||d.state()==null?old.state():d.state(),d==null||d.postalCode()==null?old.postalCode():d.postalCode(),d==null||d.country()==null?old.country():d.country(),d==null||d.notes()==null?old.notes():d.notes(),d==null?null:d.organizationTypeId(),decodeOptionalRowVer(request.rowVer()),request.phone()==null?ValueUpdate.retain():request.phone(),request.fax()==null?ValueUpdate.retain():request.fax(),request.email()==null?ValueUpdate.retain():request.email()));}catch(IllegalStateException conflict){throw new ResponseStatusException(HttpStatus.CONFLICT,"This record changed. Reload before saving.");}
        if(!saved)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Organization not found.");return organizationServicePort.getOrganizationDetail(organizationId,tenant).orElseThrow();
    }

    @Operation(summary = "List case statuses", description = "Returns read-only case status settings for administrators in the authenticated tenant.")
    @GetMapping("/api/settings/case-statuses")
    public List<CaseStatusDto> listCaseStatuses() {
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        requireCurrentUserAdmin(shaleClientId);
        return caseServicePort.listTenantCaseStatuses(shaleClientId, true);
    }

    @Operation(summary = "List practice area lookup values", description = "Returns active practice areas for the authenticated tenant.")
    @GetMapping("/api/lookups/practice-areas")
    public List<PracticeAreaDto> listPracticeAreaLookups() {
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        return caseServicePort.listPracticeAreas(shaleClientId, false);
    }

    @Operation(summary = "List practice areas", description = "Returns read-only practice area settings for administrators in the authenticated tenant.")
    @GetMapping("/api/settings/practice-areas")
    public List<PracticeAreaDto> listPracticeAreas() {
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        requireCurrentUserAdmin(shaleClientId);
        return caseServicePort.listPracticeAreas(shaleClientId, true);
    }

    @Operation(summary = "List team members", description = "Returns visible users for the authenticated tenant.")
    @GetMapping("/api/users")
    public List<UserSummary> listTeamMembers() {
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        return userServicePort.listTenantUsers(shaleClientId);
    }

    @Operation(summary = "Get team member detail", description = "Returns one tenant-scoped user profile.")
    @GetMapping("/api/users/{userId:\\d+}")
    public UserDetail getTeamMember(@PathVariable("userId") int userId) {
        int safeUserId = Math.toIntExact(ApiValidation.positiveId(userId, "userId"));
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        return userServicePort.getUserDetail(safeUserId, shaleClientId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found."));
    }

    @Operation(summary = "List unread notifications", description = "Returns unread notifications for the current authenticated user and tenant.")
    @GetMapping("/api/notifications/unread")
    public List<NotificationSummary> unreadNotifications() {
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        int userId = runtimeSessionState.requireUserId();
        return notificationServicePort.listUnreadNotifications(shaleClientId, userId);
    }

    @Operation(summary = "List notifications", description = "Returns a stable cursor page for the current authenticated user and tenant.")
    @GetMapping("/api/notifications")
    public NotificationPage notifications(
            @RequestParam(name = "cursor", defaultValue = "") String cursor,
            @RequestParam(name = "limit", defaultValue = "50") int limit) {
        if (limit < 1 || limit > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be between 1 and 100.");
        }
        NotificationCursor parsedCursor;
        try {
            parsedCursor = new NotificationCursor(cursor);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "cursor is invalid.");
        }
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        int userId = runtimeSessionState.requireUserId();
        return notificationServicePort.listNotifications(shaleClientId, userId, parsedCursor, limit);
    }

    @Operation(summary = "Get notification high-water mark", description = "Returns an opaque cursor positioned at the current authenticated tenant/user maximum notification id.")
    @GetMapping("/api/notifications/high-water")
    public org.springframework.http.ResponseEntity<java.util.Map<String, String>> notificationHighWaterMark() {
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        int userId = runtimeSessionState.requireUserId();
        long highWater = notificationServicePort.notificationHighWaterMark(shaleClientId, userId);
        // Advertise the authenticated pull subscription without changing the legacy body.
        return org.springframework.http.ResponseEntity.ok()
                .cacheControl(org.springframework.http.CacheControl.noStore())
                .header("Shale-Notification-Poll-Seconds", "10")
                .body(java.util.Map.of("cursor", NotificationCursor.after(highWater).value()));
    }

    @Operation(summary = "Count unread notifications", description = "Returns the unread count for the current authenticated user and tenant.")
    @GetMapping("/api/notifications/unread-count")
    public java.util.Map<String, Integer> unreadNotificationCount() {
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        int userId = runtimeSessionState.requireUserId();
        return java.util.Map.of("count", notificationServicePort.countUnreadNotifications(shaleClientId, userId));
    }

    @Operation(summary = "Resolve a notification activation target", description = "Returns non-presentation routing identifiers for an owned active notification.")
    @GetMapping("/api/notifications/{notificationId:\\d+}/activation-target")
    public NotificationActivationTarget notificationActivationTarget(@PathVariable("notificationId") long notificationId) {
        long safeId = ApiValidation.positiveId(notificationId, "notificationId");
        int shaleClientId = runtimeSessionState.requireShaleClientId();
        int userId = runtimeSessionState.requireUserId();
        return notificationServicePort.findActivationTarget(shaleClientId, userId, safeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Notification not found."));
    }


    private static LocalDate parseOptionalIsoDate(String dateText, String fieldName) {
        String safeDateText = ApiValidation.optionalDateText(dateText, fieldName);
        if (safeDateText == null) {
            return null;
        }
        try {
            return LocalDate.parse(safeDateText);
        } catch (DateTimeParseException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, fieldName + " must be a valid calendar date.");
        }
    }

    private static byte[] parseExpectedRowVer(String expectedRowVer) {
        String safeExpectedRowVer = expectedRowVer == null ? "" : expectedRowVer.trim();
        if (safeExpectedRowVer.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "expectedRowVer is required.");
        }
        try {
            return Base64.getDecoder().decode(safeExpectedRowVer);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "expectedRowVer must be base64 encoded.");
        }
    }

    private static CaseDateAggregateCommand mappedDateCommand(long caseId,int tenant,int actor,byte[] caseRowVer,
            List<MappedCaseDateUpdateRequest> requests) {
        if(requests==null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"mappedCaseDates is required.");
        EnumMap<MigratedCaseDateKey,CompatibilityCaseDateMutation> mutations=new EnumMap<>(MigratedCaseDateKey.class);
        for(MappedCaseDateUpdateRequest request:requests){
            if(request==null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Mapped Case Date state is required.");
            MigratedCaseDateKey key;
            try { key=MigratedCaseDateKey.valueOf(request.key()); }
            catch(Exception e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid mapped Case Date key.");}
            if(!key.systemKey().equals(request.systemKey()) || mutations.containsKey(key))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid or duplicate mapped Case Date identity.");
            boolean absent=Boolean.TRUE.equals(request.absent());
            LocalDateTime starts=parseOptionalIsoDateTime(request.startsAt(),"startsAt");
            LocalDateTime ends=parseOptionalIsoDateTime(request.endsAt(),"endsAt");
            boolean allDay=request.allDay()==null || request.allDay();
            CompatibilityCaseDateMutation mutation;
            if(absent){
                if(request.occurrenceId()!=null || request.caseDateTypeId()!=null || request.occurrenceRowVer()!=null)
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Absent mapped Case Date contains occurrence identity.");
                byte[] witness=starts==null ? null : parseExpectedRowVer(request.absenceCaseRowVer());
                mutation=starts==null ? new CompatibilityCaseDateMutation.Unchanged(key)
                        : new CompatibilityCaseDateMutation.Create(key,new CompatibilityCaseDateMutation.ExpectedAbsent(witness),new CompatibilityCaseDateMutation.Value(starts,ends,allDay));
            } else {
                if(request.occurrenceId()==null || request.caseDateTypeId()==null)
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Present mapped Case Date identity is required.");
                byte[] rowVer=parseExpectedRowVer(request.occurrenceRowVer());
                mutation=starts==null ? new CompatibilityCaseDateMutation.Clear(key,request.occurrenceId(),rowVer)
                        : new CompatibilityCaseDateMutation.Update(key,request.occurrenceId(),rowVer,new CompatibilityCaseDateMutation.Value(starts,ends,allDay));
            }
            mutations.put(key,mutation);
        }
        try{return new CaseDateAggregateCommand(tenant,actor,caseId,caseRowVer,mutations);}
        catch(IllegalArgumentException e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,e.getMessage());}
    }

    private static LocalDateTime parseOptionalIsoDateTime(String value,String field){
        if(value==null || value.isBlank())return null;
        try{return LocalDateTime.parse(value.trim());}
        catch(DateTimeParseException e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,field+" must be an ISO local date-time.");}
    }

    private static LocalDateTime parseOptionalDueDate(String dueDate) {
        String safeDueDate = ApiValidation.optionalDateText(dueDate, "dueDate");
        if (safeDueDate == null) {
            return null;
        }
        try {
            return LocalDate.parse(safeDueDate).atStartOfDay();
        } catch (DateTimeParseException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Due date must use YYYY-MM-DD format.");
        }
    }

    private void requireCurrentUserAdmin(int shaleClientId) {
        int userId = runtimeSessionState.requireUserId();
        UserDetail currentUser = userServicePort.getUserDetail(userId, shaleClientId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Administrator access is required."));
        if (!currentUser.admin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Administrator access is required.");
        }
    }

    private static <T> List<T> slice(List<T> fetched, int page, int size) {
        int offset = Math.multiplyExact(page, size);
        if (offset >= fetched.size()) {
            return List.of();
        }
        int endExclusive = Math.min(offset + size, fetched.size());
        return fetched.subList(offset, endExclusive);
    }
	private static byte[] decodeOptionalRowVer(String value){if(value==null||value.isBlank())return null;try{return java.util.Base64.getDecoder().decode(value);}catch(IllegalArgumentException e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"rowVer must be Base64 encoded.");}}

}
