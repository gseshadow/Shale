package com.shale.data.dao;

import com.shale.core.service.UserServicePort;
import com.shale.core.service.UserServicePort.*;
import com.shale.data.dao.UserDao.*;
import java.util.*;

/** Authenticated Team, profile and administration contract. No credential fields in responses. */
public interface EmployeeWorkspace {
    record Team(List<DirectoryUserRow> items) {}
    record Managed(List<UserManagementRow> users, List<FirmWideRoleDefinition> roles,
                   Map<Integer,List<FirmWideRoleAssignment>> assignments) {}
    record Definitions(List<FirmWideRoleDefinition> items) {}
    record Assignments(List<FirmWideRoleAssignment> items) {}
    record Cases(List<CaseSummaryDao.CaseGridRow> items) {}
    record Tasks(List<TaskDao.AssignedUserTaskRow> items, List<TaskDao.TaskAssignedTaskUserRow> assignees) {}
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
    List<CaseSummaryDao.CaseGridRow> cases(int id);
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
