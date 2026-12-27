package com.shale.ui.services;

import java.util.List;
import java.util.Objects;

import com.shale.data.dao.CaseDao.CaseRow;
import com.shale.data.dao.CaseSummaryDao;
import com.shale.data.dao.CaseSummaryDao.CaseGridRow;
import com.shale.data.dao.TaskDao;
import com.shale.data.dao.TaskDao.AssignedUserTaskRow;
import com.shale.data.dao.EmployeeWorkspace;
import com.shale.data.dao.UserDao;
import com.shale.data.dao.UserDao.UserDetailRow;
import com.shale.data.dao.UserDao.UserProfileUpdateRequest;
import com.shale.core.semantics.RoleSemantics;
import com.shale.core.service.UserServicePort;
import com.shale.core.service.UserServicePort.FirmWideRoleAssignment;
import com.shale.core.service.UserServicePort.FirmWideRoleDefinition;
import com.shale.data.service.adapter.UserServiceAdapter;

import java.util.ArrayList;
import java.util.Set;
import com.shale.ui.util.PerfLog;

public final class UserDetailService {
    private EmployeeWorkspace remote;
    private List<TaskDao.TaskAssignedTaskUserRow> assignees=List.of();
    public List<TaskDao.TaskAssignedTaskUserRow> taskAssignees(){return assignees;}
    public UserDetailService(EmployeeWorkspace remote){
        this.remote=Objects.requireNonNull(remote);
        userDao=null;
        caseSummaryDao=null;
        taskDao=null;
        userService=remote.roles();
    }

	private static final int ASSIGNED_CASES_LIMIT = Integer.MAX_VALUE;

	private final UserDao userDao;
	private final CaseSummaryDao caseSummaryDao;
	private final TaskDao taskDao;
	private final UserServicePort userService;

	public UserDetailService(UserDao userDao, CaseSummaryDao caseSummaryDao, TaskDao taskDao) {
		this(userDao, caseSummaryDao, taskDao, new UserServiceAdapter(userDao));
	}

	public UserDetailService(UserDao userDao, CaseSummaryDao caseSummaryDao, TaskDao taskDao, UserServicePort userService) {
		this.userDao = Objects.requireNonNull(userDao, "userDao");
		this.caseSummaryDao = Objects.requireNonNull(caseSummaryDao, "caseSummaryDao");
		this.taskDao = Objects.requireNonNull(taskDao, "taskDao");
		this.userService = Objects.requireNonNull(userService, "userService");
	}

	public UserDetailRow loadUser(int userId, int shaleClientId) {
		long startNanos = PerfLog.start();
		PerfLog.log("DAO", "start", "method=findById page=user_view userId=" + userId + " organizationId=" + shaleClientId);
		UserDetailRow row = remote!=null?remote.detail(userId):userDao.findById(userId, shaleClientId);
		PerfLog.logDone("DAO", "method=findById page=user_view userId=" + userId + " organizationId=" + shaleClientId + " rows=" + (row == null ? 0 : 1), startNanos);
		return row;
	}

	public RoleSnapshot loadFirmWideRoles(UserDetailRow target, int actorUserId, boolean administrator) {
		Objects.requireNonNull(target, "target");
		List<FirmWideRoleDefinition> definitions = userService.listFirmWideRolesForUserView(target.shaleClientId(), actorUserId);
		List<FirmWideRoleAssignment> history = userService.listUserFirmWideRoleAssignmentsForView(target.shaleClientId(), actorUserId, target.id());
		return composeRoleSnapshot(target, definitions, history, administrator);
	}

	static RoleSnapshot composeRoleSnapshot(UserDetailRow target, List<FirmWideRoleDefinition> definitions,
			List<FirmWideRoleAssignment> history, boolean administrator) {
		List<RoleMembership> assigned = new ArrayList<>();
		List<RoleMembership> available = new ArrayList<>();
		for (FirmWideRoleDefinition definition : definitions) {
			boolean builtInAssigned = "ADMIN".equals(definition.systemKey()) ? target.admin()
					: "ATTORNEY".equals(definition.systemKey()) && target.attorney();
			FirmWideRoleAssignment active = history.stream().filter(a -> a.definitionId() == definition.id() && !a.deleted()).findFirst().orElse(null);
			FirmWideRoleAssignment removed = history.stream().filter(a -> a.definitionId() == definition.id() && a.deleted()).findFirst().orElse(null);
			RoleMembership role = new RoleMembership(definition, active != null ? active : removed);
			if (definition.builtIn() ? builtInAssigned : active != null) assigned.add(role);
			else if (administrator) available.add(role);
		}
		return new RoleSnapshot(List.copyOf(assigned), List.copyOf(available));
	}

	public boolean updateBasicProfile(UserProfileUpdateRequest request) { if(remote!=null){remote.profile(request);return true;} return userDao.updateBasicProfile(request); }

	public void addRoleToUser(UserDetailRow target, RoleMembership role, int actorUserId) {
		if (role.definition().builtIn()) updateBuiltInRole(target, role.definition(), true);
		else if (role.assignment() != null && role.assignment().deleted())
			userService.restoreFirmWideRoleAssignment(new UserServicePort.FirmWideRoleAssignmentLifecycleCommand(target.shaleClientId(), actorUserId, role.assignment().id(), role.assignment().rowVer()));
		else userService.assignFirmWideRole(new UserServicePort.FirmWideRoleAssignmentCommand(target.shaleClientId(), actorUserId, target.id(), role.definition().id()));
	}

	public void removeRoleFromUser(UserDetailRow target, RoleMembership role, int actorUserId) {
		if (role.definition().builtIn()) updateBuiltInRole(target, role.definition(), false);
		else if (role.assignment() != null)
			userService.removeFirmWideRoleAssignment(new UserServicePort.FirmWideRoleAssignmentLifecycleCommand(target.shaleClientId(), actorUserId, role.assignment().id(), role.assignment().rowVer()));
	}

	private void updateBuiltInRole(UserDetailRow target, FirmWideRoleDefinition definition, boolean enabled) {
		Set<Integer> roles = new java.util.HashSet<>();
		if (target.admin()) roles.add(RoleSemantics.ROLE_ADMIN);
		if (target.attorney()) roles.add(RoleSemantics.ROLE_ATTORNEY);
		int roleId = "ADMIN".equals(definition.systemKey()) ? RoleSemantics.ROLE_ADMIN : RoleSemantics.ROLE_ATTORNEY;
		if (enabled) roles.add(roleId); else roles.remove(roleId);
		var request=new UserDao.UserUpdateRequest(target.id(), target.rowVer(), target.firstName(), target.lastName(), target.email(), target.phone(), target.initials(), target.color(), roles);
        if(remote!=null)remote.flags(request);else userDao.updateManagedUser(request);
	}

	public record RoleMembership(FirmWideRoleDefinition definition, FirmWideRoleAssignment assignment) {
		public String name() { return definition.name(); }
	}
	public record RoleSnapshot(List<RoleMembership> assigned, List<RoleMembership> available) { }

	public List<CaseRow> loadAssignedCases(int shaleClientId, int userId) {
		System.out.println("[TRACE ASSIGNED_CASES][UserDetailService.loadAssignedCases] "
				+ "daoMethod=listActiveAssignedForUserDetail "
				+ "selectedUserId=" + userId
				+ " limit=" + ASSIGNED_CASES_LIMIT);
		List<CaseRow> rows = (remote!=null?remote.cases(userId):caseSummaryDao.listActiveAssignedForUserDetail(shaleClientId, userId, ASSIGNED_CASES_LIMIT))
				.stream().map(UserDetailService::toCaseRow).toList();
		System.out.println("[TRACE ASSIGNED_CASES][UserDetailService.loadAssignedCases] "
				+ "selectedUserId=" + userId
				+ " serviceRowsReceived=" + (rows == null ? 0 : rows.size()));
		return rows;
	}
	public java.util.Map<Long,List<com.shale.core.dto.SelectedCaseDateOccurrenceDto>> loadAssignedCaseCardDates(
			int shaleClientId, int actorUserId, List<CaseRow> rows) {
		return loadCaseCardDates(shaleClientId, actorUserId, rows.stream().map(CaseRow::id).toList());
	}
	public java.util.Map<Long,List<com.shale.core.dto.SelectedCaseDateOccurrenceDto>> loadCaseCardDates(
			int shaleClientId, int actorUserId, java.util.Collection<? extends Number> caseIds) {
		if(remote!=null)return remote.dates(caseIds.stream().map(Number::longValue).toList()).entries();
        return caseSummaryDao.resolveCardDates(caseIds, shaleClientId, actorUserId);
	}

	private static CaseRow toCaseRow(CaseGridRow row) {
		var summary = row.summary();
		return new CaseRow(summary.caseId(), summary.caseName(), row.intakeDate(),
				row.statuteOfLimitationsDate(), summary.primaryStatusId(), summary.responsibleAttorneyId(),
				summary.responsibleAttorneyName(), summary.responsibleAttorneyColor(), row.nonEngagementLetterSent(),
				summary.primaryStatusName(), summary.primaryStatusColor(), row.practiceAreaColor(), row.clientName(),
				row.opposingPartiesName(), row.latestCaseUpdate(), row.description(), row.dateOfIncident(),
				row.tortClaimsNoticeDeadline(), summary.updatedAt());
	}

	public List<AssignedUserTaskRow> loadAssignedTasks(int shaleClientId, int userId) {
		long startNanos = PerfLog.start();
		PerfLog.log("DAO", "start", "method=listActiveTasksForAssigneeInTenant page=user_view userId=" + userId + " organizationId=" + shaleClientId);
		var snapshot=remote==null?null:remote.tasks(userId);
        if(snapshot!=null)assignees=snapshot.assignees();
        List<AssignedUserTaskRow> rows = snapshot!=null?snapshot.items():taskDao.listActiveTasksForAssigneeInTenant(shaleClientId, userId);
		PerfLog.logDone("DAO", "method=listActiveTasksForAssigneeInTenant page=user_view userId=" + userId + " organizationId=" + shaleClientId + " rows=" + (rows == null ? 0 : rows.size()), startNanos);
		return rows;
	}
}
