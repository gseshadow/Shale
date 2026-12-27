package com.shale.contracts;

import com.shale.core.service.UserServicePort.*;
import java.util.List;
import java.util.Set;

public interface UserRecords {
    public record DirectoryUserRow(
			int id,
			String firstName,
			String lastName,
			String displayName,
			String email,
			String phone,
			String color,
			String initials) {
	}

    public record UserDetailRow(
			int id,
			int shaleClientId,
			String firstName,
			String lastName,
			String displayName,
			String email,
			String phone,
			String color,
			String initials,
			boolean admin,
			boolean attorney,
			boolean deleted,
			byte[] rowVer) {
	}

    public record UserProfileUpdateRequest(
			int userId,
			int shaleClientId,
			String firstName,
			String lastName,
			String email,
			String phone,
			String initials,
			String color, byte[] expectedRowVer) {
        public UserProfileUpdateRequest(
			int userId,
			int shaleClientId,
			String firstName,
			String lastName,
			String email,
			String phone,
			String initials,
			String color){this(userId,shaleClientId,firstName,lastName,email,phone,initials,color,null);}
        public UserProfileUpdateRequest {expectedRowVer=expectedRowVer==null?null:expectedRowVer.clone();}
        @Override public byte[] expectedRowVer(){return expectedRowVer==null?null:expectedRowVer.clone();}
	}

    public record UserRoleRow(int roleId, String roleName) {
	}

    public record UserCreateRequest(
			String firstName,
			String lastName,
			String email,
			String temporaryPassword,
			String color,
			String initials,
			boolean attorney,
			boolean admin) {
	}

    public record UserManagementRow(
			int id, String firstName, String lastName, String name, String email, String phone, String color, String initials,
			boolean attorney, boolean admin, boolean deleted, boolean removed, byte[] rowVer) {
	}

    public record ExistingEmailRow(int id, boolean deleted) {
	}

    public record UserUpdateRequest(int userId, byte[] expectedRowVer, String firstName, String lastName,
			String email, String phone, String initials, String color, Set<Integer> roleIds) {
		public UserUpdateRequest { expectedRowVer=expectedRowVer==null?null:expectedRowVer.clone(); roleIds=roleIds==null?Set.of():Set.copyOf(roleIds); }
		@Override public byte[] expectedRowVer(){ return expectedRowVer==null?null:expectedRowVer.clone(); }
	}

    public record UserUpdateResult(UserManagementRow user, boolean changed) {}

    List<DirectoryUserRow> searchUsers(int shaleClientId, String query);

    List<DirectoryUserRow> listUsersForTenant(int shaleClientId);

    UserDetailRow findById(int userId, int shaleClientId);

    boolean updateBasicProfile(UserProfileUpdateRequest request);

    UserDetailRow createUser(UserCreateRequest request);

    UserDetailRow createUser(UserCreateRequest request, boolean restrictedRuntime);

    List<UserManagementRow> listUsersForManagement(boolean includeInactive);

    UserUpdateResult updateManagedUser(UserUpdateRequest request);

    boolean deactivateUser(int userId);

    boolean reactivateUser(int userId);

    boolean resetPassword(int userId, String newPassword,boolean restrictedRuntime);

    boolean resetPassword(int userId, String newPassword);

    boolean removeUserFromTenant(int userId, byte[] expectedRowVer);
}
