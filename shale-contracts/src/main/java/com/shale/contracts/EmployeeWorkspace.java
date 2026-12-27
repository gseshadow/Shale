package com.shale.contracts;

import com.shale.core.service.UserServicePort;
import com.shale.core.service.UserServicePort.*;
import com.shale.contracts.UserRecords.*;
import java.util.*;

/** Authenticated Team, profile and administration contract. No credential fields in responses. */
public interface EmployeeWorkspace {
    record Team(List<DirectoryUserRow> items) {}
    record Managed(List<UserManagementRow> users, List<FirmWideRoleDefinition> roles,
                   Map<Integer,List<FirmWideRoleAssignment>> assignments) {}
    record Definitions(List<FirmWideRoleDefinition> items) {}
    record Assignments(List<FirmWideRoleAssignment> items) {}
    record Cases(List<CaseSummaryRecords.CaseGridRow> items) {}
    record Tasks(List<TaskRecords.AssignedUserTaskRow> items, List<TaskRecords.TaskAssignedTaskUserRow> assignees) {}
    record Edit(UserUpdateRequest profile, Set<Integer> desired, List<FirmWideRoleAssignment> baseline) {}
    record Version(int userId,byte[] rowVer) {}
    record Creation(UserCreateRequest user,byte[] nonce) {
        @Override public String toString() { return "Employee creation"; }
    }
    record Reset(Version target,String password,byte[] nonce) {
        @Override public String toString() { return "Employee password reset"; }
    }
    UserServicePort roles();
    List<DirectoryUserRow> team();
    UserDetailRow detail(int id);
    Managed managed(boolean inactive);
    List<CaseSummaryRecords.CaseGridRow> cases(int id);
    Tasks tasks(int id);
    CaseManagement.Dates dates(List<Long> ids);
    void profile(UserProfileUpdateRequest request);
    void create(UserCreateRequest request);
    void edit(Edit request);
    void flags(UserUpdateRequest request);
    void deactivate(Version request);
    void reactivate(Version request);
    void remove(Version request);
    void reset(Version request,String password);
}
