package com.shale.data.dao;

import com.shale.data.validation.ContactValues;
import com.shale.core.semantics.RoleSemantics;
import com.shale.core.runtime.DbSessionProvider;
import com.shale.data.runtime.RuntimeSessionService;
import com.shale.core.service.UserServicePort.*;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Arrays;
import java.util.Set;
import java.util.EnumMap;
import java.util.Objects;

import org.mindrot.jbcrypt.BCrypt;

public final class UserDao {
	private final EntityActionAuditDao entityActionAuditDao = new EntityActionAuditDao();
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

	private final DbSessionProvider db;

	public UserDao(DbSessionProvider db) {
		this.db = Objects.requireNonNull(db, "db");
	}

	public UserDao(RuntimeSessionService runtime) {
		this(() -> {
			try {
				return runtime.getConnection();
			} catch (SQLException e) {
				throw new RuntimeException("Failed to open runtime user connection", e);
			}
		});
	}

	public List<DirectoryUserRow> searchUsers(int shaleClientId, String query) {
		return searchUsers(shaleClientId, query, null);
	}

	public List<DirectoryUserRow> searchUsers(int shaleClientId, String query, SuggestionBounds bounds) {
		if (shaleClientId <= 0) {
			throw new IllegalArgumentException("shaleClientId must be > 0");
		}
		String normalizedQuery = normalizeSearchQuery(query);
		if (normalizedQuery.isBlank()) {
			return List.of();
		}

		try (Connection con = db.requireConnection()) {
			verifyTenantMatchesSession(con, shaleClientId);
			String phoneColumn = existingPhoneColumn(con);
			String phoneSelect = phoneSelectExpression(phoneColumn, "u");
			String phoneDigits = normalizePhoneDigits(query);
			String phoneDigitsExpr = phoneDigitsExpression(phoneColumn, "u");

			StringBuilder sql = new StringBuilder("""
					SELECT
					  u.Id,
					  COALESCE(u.name_first, '') AS FirstName,
					  COALESCE(u.name_last, '') AS LastName,
					  LTRIM(RTRIM(
					    COALESCE(u.name_first, '') +
					    CASE WHEN COALESCE(u.name_first, '') = '' OR COALESCE(u.name_last, '') = '' THEN '' ELSE ' ' END +
					    COALESCE(u.name_last, '')
					  )) AS DisplayName,
					  COALESCE(u.email, '') AS Email,
					""");
			sql.append("\n  ").append(phoneSelect).append(",\n");
			sql.append("""
					  u.Color,
					  u.Initials
					FROM dbo.Users u
					WHERE u.ShaleClientId = ?
					  AND NULLIF(LTRIM(RTRIM(
					    COALESCE(u.name_first, '') +
					    CASE WHEN COALESCE(u.name_first, '') = '' OR COALESCE(u.name_last, '') = '' THEN '' ELSE ' ' END +
					    COALESCE(u.name_last, '')
					  )), '') IS NOT NULL
					  AND (
					    LOWER(COALESCE(u.name_first, '')) LIKE ?
					    OR LOWER(COALESCE(u.name_last, '')) LIKE ?
					    OR LOWER(LTRIM(RTRIM(
					      COALESCE(u.name_first, '') +
					      CASE WHEN COALESCE(u.name_first, '') = '' OR COALESCE(u.name_last, '') = '' THEN '' ELSE ' ' END +
					      COALESCE(u.name_last, '')
					    ))) LIKE ?
					    OR LOWER(COALESCE(u.email, '')) LIKE ?
					    OR (? <> '' AND 
					""");
			sql.append(phoneDigitsExpr);
			sql.append("""
					 LIKE ?)
					  )
					""");
			appendUserVisibilityFilters(sql, con, "u");
			sql.append("""
					ORDER BY DisplayName ASC, u.Id ASC;
					""");

			try (PreparedStatement ps = con.prepareStatement(bounds == null ? sql.toString() : bounds.sql(sql.toString(), "DisplayName", "Id", List.of("DisplayName", "FirstName", "LastName", "Email"), List.of("Phone")))) {
				String likeValue = containsPattern(normalizedQuery);
				String phoneLikeValue = containsPattern(phoneDigits);
				ps.setInt(1, shaleClientId);
				ps.setString(2, likeValue);
				ps.setString(3, likeValue);
				ps.setString(4, likeValue);
				ps.setString(5, likeValue);
				ps.setString(6, phoneDigits);
				ps.setString(7, phoneLikeValue);
				if (bounds != null) bounds.bind(ps, 8, query, List.of("DisplayName", "FirstName", "LastName", "Email"), List.of("Phone"));
				try (ResultSet rs = ps.executeQuery()) {
					List<DirectoryUserRow> out = new ArrayList<>();
					while (rs.next()) {
						out.add(new DirectoryUserRow(
							rs.getInt("Id"),
							rs.getString("FirstName"),
							rs.getString("LastName"),
							rs.getString("DisplayName"),
							rs.getString("Email"),
							rs.getString("Phone"),
							rs.getString("Color"),
							rs.getString("Initials")));
					}
					return out;
				}
			}
		} catch (SQLException e) {
			throw new RuntimeException("Failed to search tenant users (clientId=" + shaleClientId + ")", e);
		}
	}

	/** Returns the count of visible (tenant-filtered) users. */
	public int countActiveUsers() throws Exception {
		String sql = "SELECT COUNT(*) FROM dbo.Users WHERE is_deleted = 0";
		try (Connection c = db.requireConnection();
				PreparedStatement ps = c.prepareStatement(sql);
				ResultSet rs = ps.executeQuery()) {
			rs.next();
			return rs.getInt(1);
		}
	}

	public List<DirectoryUserRow> listUsersForTenant(int shaleClientId) {
		try (Connection con = db.requireConnection()) {
			verifyTenantMatchesSession(con, shaleClientId);
			String phoneColumn = existingPhoneColumn(con);
			String phoneSelect = phoneSelectExpression(phoneColumn, "u");

			StringBuilder sql = new StringBuilder("""
					SELECT
					  u.Id,
					  COALESCE(u.name_first, '') AS FirstName,
					  COALESCE(u.name_last, '') AS LastName,
					  LTRIM(RTRIM(
					    COALESCE(u.name_first, '') +
					    CASE WHEN COALESCE(u.name_first, '') = '' OR COALESCE(u.name_last, '') = '' THEN '' ELSE ' ' END +
					    COALESCE(u.name_last, '')
					  )) AS DisplayName,
					  COALESCE(u.email, '') AS Email,
					""");
			sql.append("\n  ").append(phoneSelect).append(",\n");
			sql.append("""
					  u.Color,
					  u.Initials
					FROM dbo.Users u
					WHERE u.ShaleClientId = ?
					  AND NULLIF(LTRIM(RTRIM(
					    COALESCE(u.name_first, '') +
					    CASE WHEN COALESCE(u.name_first, '') = '' OR COALESCE(u.name_last, '') = '' THEN '' ELSE ' ' END +
					    COALESCE(u.name_last, '')
					  )), '') IS NOT NULL
					""");
			appendUserVisibilityFilters(sql, con, "u");
			sql.append("""
					ORDER BY DisplayName ASC, u.Id ASC;
					""");

			try (PreparedStatement ps = con.prepareStatement(sql.toString())) {
				ps.setInt(1, shaleClientId);
				try (ResultSet rs = ps.executeQuery()) {
					List<DirectoryUserRow> out = new ArrayList<>();
					while (rs.next()) {
						out.add(new DirectoryUserRow(
								rs.getInt("Id"),
								rs.getString("FirstName"),
								rs.getString("LastName"),
								rs.getString("DisplayName"),
								rs.getString("Email"),
								rs.getString("Phone"),
								rs.getString("Color"),
								rs.getString("Initials")));
					}
					return out;
				}
			}
		} catch (SQLException e) {
			throw new RuntimeException("Failed to list tenant users (clientId=" + shaleClientId + ")", e);
		}
	}

	public UserDetailRow findById(int userId, int shaleClientId) {
		if (userId <= 0) {
			throw new IllegalArgumentException("userId must be > 0");
		}
		if (shaleClientId <= 0) {
			throw new IllegalArgumentException("shaleClientId must be > 0");
		}

		try (Connection con = db.requireConnection()) {
			verifyTenantMatchesSession(con, shaleClientId);

			String phoneColumn = existingPhoneColumn(con);
			String phoneSelect = phoneSelectExpression(phoneColumn, "u");

			StringBuilder sql = new StringBuilder("""
					SELECT
					  u.Id,
					  u.ShaleClientId,
					  COALESCE(u.name_first, '') AS FirstName,
					  COALESCE(u.name_last, '') AS LastName,
					  LTRIM(RTRIM(
					    COALESCE(u.name_first, '') +
					    CASE WHEN COALESCE(u.name_first, '') = '' OR COALESCE(u.name_last, '') = '' THEN '' ELSE ' ' END +
					    COALESCE(u.name_last, '')
					  )) AS DisplayName,
					  COALESCE(u.email, '') AS Email,
					""");
			sql.append("\n  ").append(phoneSelect).append(",\n");
			sql.append("""
					  COALESCE(u.Color, '') AS Color,
					  COALESCE(u.Initials, '') AS Initials,
					  COALESCE(u.%s, 0) AS IsAdmin,
					  COALESCE(u.%s, 0) AS IsAttorney,
					  COALESCE(u.is_deleted, 0) AS IsDeleted,
					  u.RowVer
					FROM dbo.Users u
					WHERE u.Id = ?
					  AND u.ShaleClientId = ?
					""".formatted(RoleSemantics.FLAG_IS_ADMIN, RoleSemantics.FLAG_IS_ATTORNEY));
			appendUserVisibilityFilters(sql, con, "u");
			sql.append(";");

			try (PreparedStatement ps = con.prepareStatement(sql.toString())) {
				ps.setInt(1, userId);
				ps.setInt(2, shaleClientId);
				try (ResultSet rs = ps.executeQuery()) {
					if (!rs.next()) {
						return null;
					}
					return new UserDetailRow(
							rs.getInt("Id"),
							rs.getInt("ShaleClientId"),
							rs.getString("FirstName"),
							rs.getString("LastName"),
							rs.getString("DisplayName"),
							rs.getString("Email"),
							rs.getString("Phone"),
							rs.getString("Color"),
							rs.getString("Initials"),
							rs.getBoolean("IsAdmin"),
							rs.getBoolean("IsAttorney"),
							rs.getBoolean("IsDeleted"),
							rs.getBytes("RowVer"));
				}
			}
		} catch (SQLException e) {
			throw new RuntimeException("Failed to load user by id (id=" + userId + ")", e);
		}
	}

    public boolean updateBasicProfile(UserProfileUpdateRequest request){
        Objects.requireNonNull(request,"request");
        if(request.expectedRowVer()==null||request.expectedRowVer().length==0)throw new IllegalArgumentException("User version is required. Reload the profile before saving.");
        try(Connection con=db.requireConnection()){
            verifyTenantMatchesSession(con,request.shaleClientId());con.setAutoCommit(false);
            try{
                int actor=requireCurrentPrincipalUserId(con);
                // Self-edit or active tenant administrator; tenant ownership is checked independently.
                try(var p=con.prepareStatement("SELECT 1 FROM dbo.Users WHERE Id=? AND ShaleClientId=? AND ISNULL(is_deleted,0)=0 AND ISNULL(IsRemoved,0)=0 AND (Id=? OR ISNULL(is_admin,0)=1)")){p.setInt(1,actor);p.setInt(2,request.shaleClientId());p.setInt(3,request.userId());try(var r=p.executeQuery()){if(!r.next())throw new SecurityException("You cannot edit this user profile.");}}
                var old=findManagementUser(con,request.shaleClientId(),request.userId());
                if(old==null||old.deleted()||old.removed())throw new IllegalArgumentException("Active user is unavailable.");
                if(!Arrays.equals(old.rowVer(),request.expectedRowVer()))throw new IllegalStateException("This user was changed by someone else. Reload and try again.");
                String email=validatedUserEmail(request.email(),old.email());String phone=validatedUserPhone(request.phone(),old.phone());
                var duplicate=findExistingEmail(con,request.shaleClientId(),normalizeEmail(email));if(duplicate!=null&&duplicate.id()!=request.userId())throw new IllegalArgumentException(duplicateEmailMessage(duplicate.deleted()));
                String phoneColumn=existingPhoneColumn(con);
                String sql="UPDATE dbo.Users SET name_first=?,name_last=?,email=?,Initials=?,Color=?,UpdatedAt=SYSUTCDATETIME()"+(phoneColumn==null?"":","+phoneColumn+"=?")+" WHERE Id=? AND ShaleClientId=? AND RowVer=? AND ISNULL(is_deleted,0)=0 AND ISNULL(IsRemoved,0)=0";
                try(var p=con.prepareStatement(sql)){int i=1;setNullableString(p,i++,request.firstName());setNullableString(p,i++,request.lastName());p.setString(i++,email);setNullableString(p,i++,request.initials());setNullableString(p,i++,request.color());if(phoneColumn!=null)p.setString(i++,phone);p.setInt(i++,request.userId());p.setInt(i++,request.shaleClientId());p.setBytes(i,request.expectedRowVer());if(p.executeUpdate()!=1)throw new IllegalStateException("This user was changed by someone else. Reload and try again.");}
                entityActionAuditDao.append(con,EntityActionAuditEvent.now(request.shaleClientId(),actor,EntityActionAuditEvent.EntityType.USER,request.userId(),EntityActionAuditEvent.Action.UPDATED,null,null,Map.of(EntityActionAuditEvent.MetadataKey.TARGET_USER_ID,request.userId())));
                con.commit();return true;
            }catch(SQLException|RuntimeException ex){con.rollback();throw ex;}
        }catch(SQLException ex){throw new IllegalStateException("Failed to update user profile.",ex);}
    }
    static String validatedUserEmail(String proposed,String baseline){if(Objects.equals(proposed,baseline))return baseline;return ContactValues.INSTANCE.email(proposed,true,"email").displayInput();}
    static String validatedUserPhone(String proposed,String baseline){if(Objects.equals(proposed,baseline))return baseline;var v=ContactValues.INSTANCE.phone(proposed,null,false,"phone");String stored=v==null?null:v.displayInput()+(v.extension()==null?"":" ext. "+v.extension());if(stored!=null&&stored.length()>100)throw new com.shale.core.validation.FieldValidationException("phone","display_too_long","Use a shorter phone display (at most 100 characters including the extension).");return stored;}

	public UserDetailRow createUser(UserCreateRequest request) {
        return createUser(request,false);
    }

    public UserDetailRow createUser(UserCreateRequest request, boolean restrictedRuntime) {
		Objects.requireNonNull(request, "request");
		validateCreateRequest(request);

		try (Connection con = db.requireConnection()) {
			int shaleClientId = requireCurrentShaleClientId(con);
			int actor = requireCurrentAdmin(con, shaleClientId);
			con.setAutoCommit(false);
			try {
			String email = ContactValues.INSTANCE.email(request.email(),true,"email").displayInput();
			ExistingEmailRow existingEmail = findExistingEmail(con, shaleClientId, normalizeEmail(email));
			if (existingEmail != null) {
				throw new IllegalArgumentException(duplicateEmailMessage(existingEmail.deleted()));
			}
			String passwordHash = hashPassword(request.temporaryPassword());
            if(restrictedRuntime) {
                int id;
                try(var ps=con.prepareStatement("EXEC dbo.WriteEmployeeCredentialV1 NULL,?,?,?,?,?,?,?,?")) {
                    ps.setString(1,passwordHash);
                    setNullableString(ps,2,request.firstName());
                    setNullableString(ps,3,request.lastName());
                    ps.setString(4,email);
                    setNullableString(ps,5,request.color());
                    setNullableString(ps,6,request.initials());
                    ps.setBoolean(7,request.attorney());
                    ps.setBoolean(8,request.admin());
                    try(var rs=ps.executeQuery()){
                        if(!rs.next()) throw new IllegalStateException("Employee creation failed.");
                        id=rs.getInt(1);
                    }
                }
                entityActionAuditDao.append(con,EntityActionAuditEvent.now(shaleClientId,actor,
                        EntityActionAuditEvent.EntityType.USER,id,EntityActionAuditEvent.Action.CREATED,null,null,
                        Map.of(EntityActionAuditEvent.MetadataKey.TARGET_USER_ID,id)));
                var created=findById(id,shaleClientId);
                con.commit();
                return created;
            }
			String phoneColumn = existingPhoneColumn(con);

			StringBuilder sql = new StringBuilder("""
					INSERT INTO dbo.Users (
					  name_first, name_last, email, password_hash, password_alg,
					  Color, Initials, is_attorney, is_admin, is_deleted, ShaleClientId
					""");
			if (phoneColumn != null) {
				sql.append(", ").append(phoneColumn);
			}
			sql.append("""
					)
					VALUES (?, ?, ?, ?, 'bcrypt', ?, ?, ?, ?, 0, ?
					""");
			if (phoneColumn != null) {
				sql.append(", NULL");
			}
			sql.append(")");

			try (PreparedStatement ps = con.prepareStatement(sql.toString(), Statement.RETURN_GENERATED_KEYS)) {
				int idx = 1;
				setNullableString(ps, idx++, request.firstName());
				setNullableString(ps, idx++, request.lastName());
				ps.setString(idx++, email);
				ps.setString(idx++, passwordHash);
				setNullableString(ps, idx++, request.color());
				setNullableString(ps, idx++, request.initials());
				ps.setBoolean(idx++, request.attorney());
				ps.setBoolean(idx++, request.admin());
				ps.setInt(idx++, shaleClientId);
				ps.executeUpdate();
				try (ResultSet keys = ps.getGeneratedKeys()) {
					if (keys.next()) {
						int userId = keys.getInt(1);
						entityActionAuditDao.append(con, EntityActionAuditEvent.now(shaleClientId, actor, EntityActionAuditEvent.EntityType.USER, userId, EntityActionAuditEvent.Action.CREATED, null, null, Map.of(EntityActionAuditEvent.MetadataKey.TARGET_USER_ID, userId)));
						con.commit();
						return findById(userId, shaleClientId);
					}
				}
			}
			throw new IllegalStateException("User was created but no generated id was returned.");
			} catch (SQLException | RuntimeException failure) { con.rollback(); throw failure; }
		} catch (SQLException e) {
			throw new RuntimeException("Failed to create tenant user", e);
		}
	}

	static void validateCreateRequest(UserCreateRequest request) {
		if (isBlank(request.firstName())) throw new IllegalArgumentException("First name is required.");
		if (isBlank(request.lastName())) throw new IllegalArgumentException("Last name is required.");
		if (isBlank(request.email())) throw new IllegalArgumentException("Email is required.");
		ContactValues.INSTANCE.email(request.email(),true,"email");
		validatePassword(request.temporaryPassword());
	}

	public static String normalizeEmail(String email) {
		return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
	}

	public static String hashPassword(String plaintext) {
		return BCrypt.hashpw(plaintext, BCrypt.gensalt());
	}

	private static boolean isBlank(String value) {
		return value == null || value.trim().isEmpty();
	}

	public List<UserManagementRow> listUsersForManagement(boolean includeInactive) {
		try (Connection con = db.requireConnection()) {
			int tenant = requireCurrentShaleClientId(con); requireCurrentAdmin(con, tenant);
			String phone = existingPhoneColumn(con);
			String sql = "SELECT Id,COALESCE(name_first,'') FirstName,COALESCE(name_last,'') LastName," +
				"LTRIM(RTRIM(COALESCE(name_first,'')+CASE WHEN COALESCE(name_first,'')='' OR COALESCE(name_last,'')='' THEN '' ELSE ' ' END+COALESCE(name_last,''))) DisplayName," +
				"COALESCE(email,'') Email," + phoneSelectExpression(phone, null) + ",COALESCE(Color,'') Color,COALESCE(Initials,'') Initials," +
				"COALESCE(is_attorney,0) IsAttorney,COALESCE(is_admin,0) IsAdmin,COALESCE(is_deleted,0) IsDeleted,COALESCE(IsRemoved,0) IsRemoved,RowVer FROM dbo.Users WHERE ShaleClientId=? AND COALESCE(IsRemoved,0)=0" +
				(includeInactive ? "" : " AND COALESCE(is_deleted,0)=0") + " ORDER BY IsDeleted,DisplayName,Id";
			try (PreparedStatement ps=con.prepareStatement(sql)) { ps.setInt(1,tenant); try(ResultSet rs=ps.executeQuery()) {
				List<UserManagementRow> out=new ArrayList<>(); while(rs.next()) out.add(managementRow(rs)); return out;
			}}
		} catch(SQLException e){ throw new RuntimeException("Failed to list users for management",e); }
	}

	public record UserUpdateRequest(int userId, byte[] expectedRowVer, String firstName, String lastName,
			String email, String phone, String initials, String color, Set<Integer> roleIds) {
		public UserUpdateRequest { expectedRowVer=expectedRowVer==null?null:expectedRowVer.clone(); roleIds=roleIds==null?Set.of():Set.copyOf(roleIds); }
		@Override public byte[] expectedRowVer(){ return expectedRowVer==null?null:expectedRowVer.clone(); }
	}
	public record UserUpdateResult(UserManagementRow user, boolean changed) {}

	/** Atomic administrative profile/role update. Lifecycle and credentials are deliberately excluded. */
	public UserUpdateResult updateManagedUser(UserUpdateRequest request) {
		Objects.requireNonNull(request,"request");
		String first=trimRequired(request.firstName(),"First name"), last=trimRequired(request.lastName(),"Last name");
		String email=request.email();
		if(request.expectedRowVer()==null||request.expectedRowVer().length==0) throw new IllegalArgumentException("User version is required.");
		if(!Set.of(RoleSemantics.ROLE_ADMIN,RoleSemantics.ROLE_ATTORNEY).containsAll(request.roleIds())) throw new IllegalArgumentException("An unsupported user role was supplied.");
		try(Connection con=db.requireConnection()) { int tenant=requireCurrentShaleClientId(con), actor=requireCurrentAdmin(con,tenant); con.setAutoCommit(false);
			try {
				UserManagementRow old=findManagementUser(con,tenant,request.userId()); if(old==null) throw new IllegalArgumentException("User was not found for this tenant.");
				if(old.removed()) throw new IllegalArgumentException("Removed users cannot be edited.");
				if(!Arrays.equals(old.rowVer(),request.expectedRowVer())) throw new IllegalStateException("This user was changed by someone else. Reload and try again.");
                email=validatedUserEmail(request.email(),old.email());
				ExistingEmailRow duplicate=findExistingEmail(con,tenant,normalizeEmail(email)); if(duplicate!=null&&duplicate.id()!=request.userId()) throw new IllegalArgumentException(duplicateEmailMessage(duplicate.deleted()));
				boolean admin=request.roleIds().contains(RoleSemantics.ROLE_ADMIN), attorney=request.roleIds().contains(RoleSemantics.ROLE_ATTORNEY);
				if(old.admin()&&!admin&&(!old.deleted()&&countActiveAdmins(con,tenant)<=1)) throw new IllegalArgumentException("Cannot remove the last active admin in this tenant.");
				String phoneColumn=existingPhoneColumn(con); String phoneValue=validatedUserPhone(request.phone(),old.phone()), initials=blankToNull(request.initials()), color=blankToNull(request.color());
				boolean changed=!old.firstName().equals(first)||!old.lastName().equals(last)||!Objects.equals(old.email(),email)||!Objects.equals(old.phone(),phoneValue)||!Objects.equals(blankToNull(old.initials()),initials)||!Objects.equals(blankToNull(old.color()),color)||old.admin()!=admin||old.attorney()!=attorney;
				if(!changed){ con.commit(); return new UserUpdateResult(old,false); }
				String sql="UPDATE dbo.Users SET name_first=?,name_last=?,email=?,Initials=?,Color=?,is_admin=?,is_attorney=?,UpdatedAt=SYSUTCDATETIME()"+(phoneColumn==null?"":","+phoneColumn+"=?")+" WHERE Id=? AND ShaleClientId=? AND RowVer=?";
				try(PreparedStatement ps=con.prepareStatement(sql)){int i=1;ps.setString(i++,first);ps.setString(i++,last);ps.setString(i++,email);setNullableString(ps,i++,initials);setNullableString(ps,i++,color);ps.setBoolean(i++,admin);ps.setBoolean(i++,attorney);if(phoneColumn!=null)ps.setString(i++,phoneValue);ps.setInt(i++,request.userId());ps.setInt(i++,tenant);ps.setBytes(i++,request.expectedRowVer());if(ps.executeUpdate()!=1)throw new IllegalStateException("This user was changed by someone else. Reload and try again.");}
				var md=new EnumMap<EntityActionAuditEvent.MetadataKey,Object>(EntityActionAuditEvent.MetadataKey.class);md.put(EntityActionAuditEvent.MetadataKey.TARGET_USER_ID,request.userId());md.put(EntityActionAuditEvent.MetadataKey.ADMIN_ROLE,admin);md.put(EntityActionAuditEvent.MetadataKey.ATTORNEY_ROLE,attorney);
				entityActionAuditDao.append(con,EntityActionAuditEvent.now(tenant,actor,EntityActionAuditEvent.EntityType.USER,request.userId(),EntityActionAuditEvent.Action.UPDATED,null,null,md)); con.commit();
				return new UserUpdateResult(findManagementUser(con,tenant,request.userId()),true);
			}catch(Exception ex){try{con.rollback();}catch(SQLException ignored){} if(ex instanceof RuntimeException re)throw re; throw new IllegalStateException("Failed to update user.",ex);}
		}catch(SQLException e){throw new RuntimeException("Failed to update user.",e);}
	}
	private static String trimRequired(String v,String label){String n=v==null?"":v.trim();if(n.isEmpty())throw new IllegalArgumentException(label+" is required.");return n;}
	private static String blankToNull(String v){if(v==null)return null;String n=v.trim();return n.isEmpty()?null:n;}

	public ExistingEmailRow findExistingEmailForCurrentTenant(String email) {
		String normalizedEmail = normalizeEmail(email);
		if (normalizedEmail.isBlank()) {
			return null;
		}
		try (Connection con = db.requireConnection()) {
			int shaleClientId = requireCurrentShaleClientId(con);
			return findExistingEmail(con, shaleClientId, normalizedEmail);
		} catch (SQLException e) {
			throw new RuntimeException("Failed to validate user email", e);
		}
	}

	public boolean deactivateUser(int userId) {
		if (userId <= 0) throw new IllegalArgumentException("userId must be > 0");
		try (Connection con = db.requireConnection()) { con.setAutoCommit(false);
			int shaleClientId = requireCurrentShaleClientId(con);
			int principalUserId = requireCurrentAdmin(con, shaleClientId);
			UserManagementRow lifecycleTarget = findManagementUser(con, shaleClientId, userId);
			if (lifecycleTarget != null && lifecycleTarget.removed()) throw new IllegalArgumentException("Removed users cannot be deactivated.");
			if (userId == principalUserId) throw new IllegalArgumentException("You cannot deactivate yourself.");
			UserManagementRow target = findManagementUser(con, shaleClientId, userId);
			if (target == null) throw new IllegalArgumentException("User was not found for this tenant.");
			if (target.admin() && countActiveAdmins(con, shaleClientId) <= 1) {
				throw new IllegalArgumentException("Cannot deactivate the last active admin in this tenant.");
			}
			try (PreparedStatement ps = con.prepareStatement("UPDATE dbo.Users SET is_deleted = 1 WHERE Id = ? AND ShaleClientId = ?")) {
				ps.setInt(1, userId);
				ps.setInt(2, shaleClientId);
				boolean changed=ps.executeUpdate()>0;if(changed)revokeAllSessions(con,shaleClientId,userId);con.commit();return changed;
			}
		} catch (SQLException e) {
			throw new RuntimeException("Failed to deactivate user", e);
		}
	}

	public boolean reactivateUser(int userId) {
		if (userId <= 0) throw new IllegalArgumentException("userId must be > 0");
		try (Connection con = db.requireConnection()) {
			int shaleClientId = requireCurrentShaleClientId(con);
			requireCurrentAdmin(con, shaleClientId);
			UserManagementRow target = findManagementUser(con, shaleClientId, userId);
			if (target == null) throw new IllegalArgumentException("User was not found for this tenant.");
			if (target.removed()) throw new IllegalArgumentException("Removed users cannot be reactivated.");
			try (PreparedStatement ps = con.prepareStatement("UPDATE dbo.Users SET is_deleted = 0 WHERE Id = ? AND ShaleClientId = ? AND COALESCE(IsRemoved,0)=0")) {
				ps.setInt(1, userId);
				ps.setInt(2, shaleClientId);
				return ps.executeUpdate() > 0;
			}
		} catch (SQLException e) {
			throw new RuntimeException("Failed to reactivate user", e);
		}
	}

	public boolean resetPassword(int userId, String newPassword) {
        return resetPassword(userId,newPassword,false);
    }

    public boolean resetPassword(int userId, String newPassword,boolean restrictedRuntime) {
		if (userId <= 0) throw new IllegalArgumentException("userId must be > 0");
		validatePassword(newPassword);
		String passwordHash = hashPassword(newPassword);
		try (Connection con = db.requireConnection()) { con.setAutoCommit(false);
			int shaleClientId = requireCurrentShaleClientId(con);
			requireCurrentAdmin(con, shaleClientId);
			UserManagementRow target = findManagementUser(con, shaleClientId, userId);
			if (target == null) throw new IllegalArgumentException("User was not found for this tenant.");
			if (target.removed()) throw new IllegalArgumentException("Passwords cannot be reset for removed users.");
			if(restrictedRuntime) {
                try(var ps=con.prepareStatement("EXEC dbo.WriteEmployeeCredentialV1 ?,?")){
                    ps.setInt(1,userId);
                    ps.setString(2,passwordHash);
                    try(var r=ps.executeQuery()){
                        if(!r.next() || r.getInt(1)!=userId)throw new IllegalStateException("Employee unavailable.");
                    }
                }
                revokeAllSessions(con,shaleClientId,userId);
                con.commit();
                return true;
            }
            try (PreparedStatement ps = con.prepareStatement("UPDATE dbo.Users SET password_hash = ?, password_alg = 'bcrypt' WHERE Id = ? AND ShaleClientId = ? AND COALESCE(IsRemoved,0)=0")) {
				ps.setString(1, passwordHash);
				ps.setInt(2, userId);
				ps.setInt(3, shaleClientId);
				boolean changed=ps.executeUpdate()>0;if(changed)revokeAllSessions(con,shaleClientId,userId);con.commit();return changed;
			}
		} catch (SQLException e) {
			throw new RuntimeException("Failed to reset user password", e);
		}
	}


	/** Permanently removes tenant membership without deleting the historical Users row. */
	public boolean removeUserFromTenant(int userId, byte[] expectedRowVer) {
		if(userId<=0) throw new IllegalArgumentException("userId must be > 0");
		if(expectedRowVer==null||expectedRowVer.length==0) throw new IllegalArgumentException("User version is required.");
		try(Connection con=db.requireConnection()) { int tenant=requireCurrentShaleClientId(con), actor=requireCurrentAdmin(con,tenant); con.setAutoCommit(false);
			try { UserManagementRow target=findManagementUser(con,tenant,userId);
				if(target==null) throw new IllegalArgumentException("User was not found for this tenant.");
				if(target.removed()) throw new IllegalArgumentException("User has already been removed from this tenant.");
				if(userId==actor) throw new IllegalArgumentException("You cannot remove yourself from this tenant.");
				if(!Arrays.equals(target.rowVer(),expectedRowVer)) throw new IllegalStateException("This user was changed by someone else. Reload and try again.");
				if(target.admin()&&!target.deleted()&&countActiveAdmins(con,tenant)<=1) throw new IllegalArgumentException("Cannot remove the last active admin in this tenant.");
				try(PreparedStatement ps=con.prepareStatement("UPDATE dbo.Users SET is_deleted=1,IsRemoved=1,RemovedAt=SYSUTCDATETIME(),RemovedByUserId=?,UpdatedAt=SYSUTCDATETIME() WHERE Id=? AND ShaleClientId=? AND IsRemoved=0 AND RowVer=?")){ps.setInt(1,actor);ps.setInt(2,userId);ps.setInt(3,tenant);ps.setBytes(4,expectedRowVer);if(ps.executeUpdate()!=1)throw new IllegalStateException("This user was changed by someone else. Reload and try again.");}
				revokeAllSessions(con,tenant,userId);
				var md=new EnumMap<EntityActionAuditEvent.MetadataKey,Object>(EntityActionAuditEvent.MetadataKey.class);md.put(EntityActionAuditEvent.MetadataKey.TARGET_USER_ID,userId);md.put(EntityActionAuditEvent.MetadataKey.ACTIVE,false);
				entityActionAuditDao.append(con,EntityActionAuditEvent.now(tenant,actor,EntityActionAuditEvent.EntityType.USER,userId,EntityActionAuditEvent.Action.REMOVED,null,null,md));con.commit();return true;
			}catch(Exception ex){try{con.rollback();}catch(SQLException ignored){}if(ex instanceof RuntimeException re)throw re;throw new IllegalStateException("Failed to remove user from tenant.",ex);}
		}catch(SQLException e){throw new RuntimeException("Failed to remove user from tenant.",e);}
	}
	private static int revokeAllSessions(Connection con,int tenant,int user)throws SQLException{try(PreparedStatement p=con.prepareStatement("UPDATE dbo.UserSessions SET RevokedAt=SYSUTCDATETIME(),RevocationReason='SECURITY',UpdatedAt=SYSUTCDATETIME() WHERE ShaleClientId=? AND UserId=? AND RevokedAt IS NULL")){p.setInt(1,tenant);p.setInt(2,user);return p.executeUpdate();}}


	public List<UserRoleRow> listAssignedRoles(int userId, int shaleClientId) {
		if (userId <= 0 || shaleClientId <= 0) {
			throw new IllegalArgumentException("userId and shaleClientId must be > 0");
		}

		try (Connection con = db.requireConnection()) {
			verifyTenantMatchesSession(con, shaleClientId);
			String sql = """
					SELECT
					  COALESCE(u.%s, 0) AS IsAdmin,
					  COALESCE(u.%s, 0) AS IsAttorney
					FROM dbo.Users u
					WHERE u.Id = ?
					  AND u.ShaleClientId = ?
					""".formatted(RoleSemantics.FLAG_IS_ADMIN, RoleSemantics.FLAG_IS_ATTORNEY);
			StringBuilder sqlBuilder = new StringBuilder(sql);
			appendUserVisibilityFilters(sqlBuilder, con, "u");
			try (PreparedStatement ps = con.prepareStatement(sqlBuilder.toString())) {
				ps.setInt(1, userId);
				ps.setInt(2, shaleClientId);
				try (ResultSet rs = ps.executeQuery()) {
					if (!rs.next()) {
						return List.of();
					}
					List<UserRoleRow> out = new ArrayList<>();
					if (rs.getBoolean("IsAdmin")) {
						out.add(new UserRoleRow(RoleSemantics.ROLE_ADMIN, RoleSemantics.roleLabel(RoleSemantics.ROLE_ADMIN)));
					}
					if (rs.getBoolean("IsAttorney")) {
						out.add(new UserRoleRow(RoleSemantics.ROLE_ATTORNEY, RoleSemantics.roleLabel(RoleSemantics.ROLE_ATTORNEY)));
					}
					return out;
				}
			}
		} catch (SQLException e) {
			throw new RuntimeException("Failed to list assigned roles for user (id=" + userId + ")", e);
		}
	}

	/**
	 * Authoritative firm-wide eligibility check for the current database actor.
	 * ADMIN and ATTORNEY deliberately continue to resolve from dbo.Users flags;
	 * tenant-defined roles resolve from active assignment rows.
	 */
	public boolean currentActorHasFirmWideRole(int shaleClientId, int firmWideRoleDefinitionId) {
		if (shaleClientId <= 0 || firmWideRoleDefinitionId <= 0) {
			throw new IllegalArgumentException("shaleClientId and firmWideRoleDefinitionId must be > 0");
		}
		try (Connection con = db.requireConnection()) {
			verifyTenantMatchesSession(con, shaleClientId);
			Integer actorUserId = requireCurrentPrincipalUserId(con);
			String sql = roleEligibilitySql(false);
            try (PreparedStatement ps = con.prepareStatement(sql)) {
				ps.setInt(1, firmWideRoleDefinitionId);
				ps.setInt(2, actorUserId);
				ps.setInt(3, shaleClientId);
				try (ResultSet rs = ps.executeQuery()) {
					if (!rs.next()) throw new IllegalStateException("Firm-wide role eligibility query returned no result.");
					return rs.getBoolean(1);
				}
			}
		} catch (SQLException e) {
			throw new RuntimeException("Failed to check firm-wide role eligibility", e);
		}
	}

	private static String roleEligibilitySql(boolean permission) {
        return """
					SELECT CASE WHEN EXISTS (
					  SELECT 1
					  FROM dbo.Users u WITH (HOLDLOCK)
					  JOIN dbo.FirmWideRoleDefinitions d WITH (HOLDLOCK)
					    ON %s AND d.ShaleClientId=u.ShaleClientId
					   AND d.IsActive=1 AND d.IsDeleted=0
					  LEFT JOIN dbo.UserFirmWideRoleAssignments a WITH (HOLDLOCK)
					    ON a.ShaleClientId=u.ShaleClientId AND a.UserId=u.Id
					   AND a.FirmWideRoleDefinitionId=d.Id AND a.IsDeleted=0
					  WHERE u.Id=? AND u.ShaleClientId=?
					    AND COALESCE(u.is_deleted,0)=0 AND COALESCE(u.IsRemoved,0)=0
					    AND ((d.SystemKey='ADMIN' AND COALESCE(u.is_admin,0)=1)
					      OR (d.SystemKey='ATTORNEY' AND COALESCE(u.is_attorney,0)=1)
					      OR (d.SystemKey NOT IN ('ADMIN','ATTORNEY') AND a.Id IS NOT NULL))
					) THEN 1 ELSE 0 END
					""".formatted(permission ? """
                        EXISTS (SELECT 1 FROM dbo.FirmRolePermissions g WITH (HOLDLOCK)
                          WHERE g.ShaleClientId=d.ShaleClientId AND g.RoleId=d.Id
                            AND g.PermissionKey=? AND g.Enabled=1)
                        """ : "d.Id=?");
    }

    /** Hold eligibility through the caller's mutation transaction. */
    public static boolean mayEditOverview(Connection c, int tenant, int actor) throws SQLException {
        verifyTenantMatchesSession(c, tenant);
        if (requireCurrentPrincipalUserId(c) != actor) return false;
        try (var q = c.prepareStatement("""
                SELECT is_admin FROM dbo.Users WITH (HOLDLOCK)
                WHERE ShaleClientId=? AND Id=? AND ISNULL(is_deleted,0)=0 AND ISNULL(IsRemoved,0)=0
                """)) {
            q.setInt(1, tenant);
            q.setInt(2, actor);
            try (var r = q.executeQuery()) {
                if (!r.next()) return false;
                if (r.getBoolean(1)) return true;
            }
        }
        try (var q = c.prepareStatement(roleEligibilitySql(true))) {
            q.setString(1, RolePermission.OVERVIEW);
            q.setInt(2, actor);
            q.setInt(3, tenant);
            try (var r = q.executeQuery()) { return r.next() && r.getBoolean(1); }
        }
    }

    public List<FirmWideRoleDefinition> listFirmWideRolesForAdministration(int tenant,int actor){
		try(Connection c=db.requireConnection()){requireRoleAdmin(c,tenant,actor);try(PreparedStatement p=c.prepareStatement("SELECT Id,ShaleClientId,SystemKey,Name,IsActive,IsDeleted,RowVer FROM dbo.FirmWideRoleDefinitions WHERE ShaleClientId=? ORDER BY SortOrder,Name,Id")){p.setInt(1,tenant);try(ResultSet r=p.executeQuery()){List<FirmWideRoleDefinition> out=new ArrayList<>();while(r.next())out.add(roleDefinition(r));return List.copyOf(out);}}}catch(SQLException e){throw new RuntimeException("Failed to list firm-wide roles",e);}}

	public List<FirmWideRoleAssignment> listUserFirmWideRoleAssignments(int tenant,int actor,int user){
		if(user<=0)throw new IllegalArgumentException("userId must be > 0");
		try(Connection c=db.requireConnection()){requireRoleAdmin(c,tenant,actor);requireTenantUser(c,tenant,user);String sql="SELECT a.Id,a.UserId,a.FirmWideRoleDefinitionId,d.Name,a.IsDeleted,a.RowVer FROM dbo.UserFirmWideRoleAssignments a JOIN dbo.FirmWideRoleDefinitions d ON d.Id=a.FirmWideRoleDefinitionId AND d.ShaleClientId=a.ShaleClientId WHERE a.ShaleClientId=? AND a.UserId=? ORDER BY a.IsDeleted,d.SortOrder,d.Name,a.Id";try(PreparedStatement p=c.prepareStatement(sql)){p.setInt(1,tenant);p.setInt(2,user);try(ResultSet r=p.executeQuery()){List<FirmWideRoleAssignment> out=new ArrayList<>();while(r.next())out.add(roleAssignment(r));return List.copyOf(out);}}}catch(SQLException e){throw new RuntimeException("Failed to list user firm-wide role assignments",e);}}

	public List<FirmWideRoleDefinition> listFirmWideRolesForUserView(int tenant,int actor){
		try(Connection c=db.requireConnection()){requireRoleViewer(c,tenant,actor);try(PreparedStatement p=c.prepareStatement("SELECT Id,ShaleClientId,SystemKey,Name,IsActive,IsDeleted,RowVer FROM dbo.FirmWideRoleDefinitions WHERE ShaleClientId=? AND IsActive=1 AND IsDeleted=0 ORDER BY SortOrder,Name,Id")){p.setInt(1,tenant);try(ResultSet r=p.executeQuery()){List<FirmWideRoleDefinition> out=new ArrayList<>();while(r.next())out.add(roleDefinition(r));return List.copyOf(out);}}}catch(SQLException e){throw new RuntimeException("Failed to list firm-wide roles for user view",e);}
	}

	/** Loads all current tenant-user assignment history with one set-based assignment query. */
	public Map<Integer,List<FirmWideRoleAssignment>> listTenantUserFirmWideRoleAssignments(int tenant,int actor,boolean includeInactive){
		try(Connection c=db.requireConnection()){
			requireRoleAdmin(c,tenant,actor);
			String sql="SELECT a.Id,a.UserId,a.FirmWideRoleDefinitionId,d.Name,a.IsDeleted,a.RowVer " +
					"FROM dbo.UserFirmWideRoleAssignments a " +
					"JOIN dbo.FirmWideRoleDefinitions d ON d.Id=a.FirmWideRoleDefinitionId AND d.ShaleClientId=a.ShaleClientId " +
					"JOIN dbo.Users u ON u.Id=a.UserId AND u.ShaleClientId=a.ShaleClientId AND COALESCE(u.IsRemoved,0)=0 " +
					(includeInactive ? "" : "AND COALESCE(u.is_deleted,0)=0 ") +
					"WHERE a.ShaleClientId=? ORDER BY a.UserId,a.IsDeleted,d.SortOrder,d.Name,a.Id";
			try(PreparedStatement p=c.prepareStatement(sql)){
				p.setInt(1,tenant);
				try(ResultSet r=p.executeQuery()){
					Map<Integer,List<FirmWideRoleAssignment>> mutable=new LinkedHashMap<>();
					while(r.next()) mutable.computeIfAbsent(r.getInt("UserId"),ignored->new ArrayList<>()).add(roleAssignment(r));
					Map<Integer,List<FirmWideRoleAssignment>> out=new LinkedHashMap<>();
					mutable.forEach((user,assignments)->out.put(user,List.copyOf(assignments)));
					return Map.copyOf(out);
				}
			}
		}catch(SQLException e){throw new RuntimeException("Failed to list tenant user firm-wide role assignments",e);}
	}

	public List<FirmWideRoleAssignment> listUserFirmWideRoleAssignmentsForView(int tenant,int actor,int user){
		if(user<=0)throw new IllegalArgumentException("userId must be > 0");
		try(Connection c=db.requireConnection()){requireRoleViewer(c,tenant,actor);requireTenantUser(c,tenant,user);String sql="SELECT a.Id,a.UserId,a.FirmWideRoleDefinitionId,d.Name,a.IsDeleted,a.RowVer FROM dbo.UserFirmWideRoleAssignments a JOIN dbo.FirmWideRoleDefinitions d ON d.Id=a.FirmWideRoleDefinitionId AND d.ShaleClientId=a.ShaleClientId WHERE a.ShaleClientId=? AND a.UserId=? AND d.IsActive=1 AND d.IsDeleted=0 ORDER BY a.IsDeleted,d.SortOrder,d.Name,a.Id";try(PreparedStatement p=c.prepareStatement(sql)){p.setInt(1,tenant);p.setInt(2,user);try(ResultSet r=p.executeQuery()){List<FirmWideRoleAssignment> out=new ArrayList<>();while(r.next())out.add(roleAssignment(r));return List.copyOf(out);}}}catch(SQLException e){throw new RuntimeException("Failed to list user firm-wide roles for user view",e);}
	}

	public FirmWideRoleDefinition createFirmWideRole(CreateFirmWideRoleCommand x){Objects.requireNonNull(x,"command");String name=firmRoleName(x.name());return roleTx(x.shaleClientId(),x.actorUserId(),c->{rejectDuplicateRoleName(c,x.shaleClientId(),name,0);String key="CUSTOM_"+java.util.UUID.randomUUID().toString().replace("-","").toUpperCase(Locale.ROOT);try(PreparedStatement p=c.prepareStatement("INSERT dbo.FirmWideRoleDefinitions(ShaleClientId,SystemKey,Name,CreatedByUserId) OUTPUT inserted.Id,inserted.ShaleClientId,inserted.SystemKey,inserted.Name,inserted.IsActive,inserted.IsDeleted,inserted.RowVer VALUES(?,?,?,?)")){p.setInt(1,x.shaleClientId());p.setString(2,key);p.setString(3,name);p.setInt(4,x.actorUserId());try(ResultSet r=p.executeQuery()){r.next();FirmWideRoleDefinition d=roleDefinition(r);auditRole(c,x.shaleClientId(),x.actorUserId(),d.id(),EntityActionAuditEvent.Action.CREATED);return d;}}});}

	public FirmWideRoleDefinition renameFirmWideRole(RenameFirmWideRoleCommand x){Objects.requireNonNull(x,"command");requireVersion(x.expectedRowVer());String name=firmRoleName(x.name());return roleTx(x.shaleClientId(),x.actorUserId(),c->{FirmWideRoleDefinition old=requireCustomRole(c,x.shaleClientId(),x.definitionId());rejectDuplicateRoleName(c,x.shaleClientId(),name,x.definitionId());try(PreparedStatement p=c.prepareStatement("UPDATE dbo.FirmWideRoleDefinitions SET Name=?,UpdatedAt=SYSUTCDATETIME(),UpdatedByUserId=? OUTPUT inserted.Id,inserted.ShaleClientId,inserted.SystemKey,inserted.Name,inserted.IsActive,inserted.IsDeleted,inserted.RowVer WHERE Id=? AND ShaleClientId=? AND RowVer=? AND IsDeleted=0")){p.setString(1,name);p.setInt(2,x.actorUserId());p.setInt(3,x.definitionId());p.setInt(4,x.shaleClientId());p.setBytes(5,x.expectedRowVer());try(ResultSet r=p.executeQuery()){if(!r.next())throw roleConflict();FirmWideRoleDefinition d=roleDefinition(r);auditRole(c,x.shaleClientId(),x.actorUserId(),d.id(),EntityActionAuditEvent.Action.UPDATED);return d;}}});}

	public FirmWideRoleDefinition setFirmWideRoleActive(FirmWideRoleLifecycleCommand x,boolean active){Objects.requireNonNull(x,"command");requireVersion(x.expectedRowVer());return roleTx(x.shaleClientId(),x.actorUserId(),c->{requireCustomRole(c,x.shaleClientId(),x.definitionId());try(PreparedStatement p=c.prepareStatement("UPDATE dbo.FirmWideRoleDefinitions SET IsActive=?,UpdatedAt=SYSUTCDATETIME(),UpdatedByUserId=? OUTPUT inserted.Id,inserted.ShaleClientId,inserted.SystemKey,inserted.Name,inserted.IsActive,inserted.IsDeleted,inserted.RowVer WHERE Id=? AND ShaleClientId=? AND RowVer=? AND IsDeleted=0")){p.setBoolean(1,active);p.setInt(2,x.actorUserId());p.setInt(3,x.definitionId());p.setInt(4,x.shaleClientId());p.setBytes(5,x.expectedRowVer());try(ResultSet r=p.executeQuery()){if(!r.next())throw roleConflict();FirmWideRoleDefinition d=roleDefinition(r);auditRole(c,x.shaleClientId(),x.actorUserId(),d.id(),active?EntityActionAuditEvent.Action.ACTIVATED:EntityActionAuditEvent.Action.DEACTIVATED);return d;}}});}

	/** Soft deletion intentionally retains every assignment row and safely disables future eligibility. */
	public void deleteFirmWideRole(FirmWideRoleLifecycleCommand x){Objects.requireNonNull(x,"command");requireVersion(x.expectedRowVer());roleTx(x.shaleClientId(),x.actorUserId(),c->{requireCustomRole(c,x.shaleClientId(),x.definitionId());try(PreparedStatement p=c.prepareStatement("UPDATE dbo.FirmWideRoleDefinitions SET IsDeleted=1,IsActive=0,DeletedAt=SYSUTCDATETIME(),DeletedByUserId=?,UpdatedAt=SYSUTCDATETIME(),UpdatedByUserId=? WHERE Id=? AND ShaleClientId=? AND RowVer=? AND IsDeleted=0")){p.setInt(1,x.actorUserId());p.setInt(2,x.actorUserId());p.setInt(3,x.definitionId());p.setInt(4,x.shaleClientId());p.setBytes(5,x.expectedRowVer());if(p.executeUpdate()!=1)throw roleConflict();auditRole(c,x.shaleClientId(),x.actorUserId(),x.definitionId(),EntityActionAuditEvent.Action.DELETED);return null;}});}

	// OUTPUT rows precede AFTER triggers. Read the persisted version and definition on this transaction.
	private static final String ASSIGNMENT_RESULT = """
			; SELECT a.Id,a.UserId,a.FirmWideRoleDefinitionId,d.Name,a.IsDeleted,a.RowVer
			  FROM @changed c
			  JOIN dbo.UserFirmWideRoleAssignments a ON a.Id=c.Id AND a.ShaleClientId=?
			  JOIN dbo.FirmWideRoleDefinitions d ON d.Id=a.FirmWideRoleDefinitionId AND d.ShaleClientId=a.ShaleClientId;
			""";

	public FirmWideRoleAssignment assignFirmWideRole(FirmWideRoleAssignmentCommand x) {
		Objects.requireNonNull(x,"command");
		return roleTx(x.shaleClientId(),x.actorUserId(),c -> {
			requireTenantUser(c,x.shaleClientId(),x.userId());
			FirmWideRoleDefinition d = requireCustomRole(c,x.shaleClientId(),x.definitionId());
			if (!d.active() || d.deleted())
				throw new IllegalArgumentException("Only an active tenant-defined role can be assigned.");
			try (PreparedStatement q=c.prepareStatement("SELECT 1 FROM dbo.UserFirmWideRoleAssignments WHERE ShaleClientId=? AND UserId=? AND FirmWideRoleDefinitionId=? AND IsDeleted=0")) {
				q.setInt(1,x.shaleClientId());
				q.setInt(2,x.userId());
				q.setInt(3,x.definitionId());
				try (ResultSet r=q.executeQuery()) {
					if (r.next()) throw new IllegalArgumentException("The user already has this firm-wide role.");
				}
			}
			String sql = """
					DECLARE @changed TABLE (Id bigint NOT NULL);
					INSERT dbo.UserFirmWideRoleAssignments(ShaleClientId,UserId,FirmWideRoleDefinitionId,CreatedByUserId)
					OUTPUT inserted.Id INTO @changed VALUES(?,?,?,?)
					""" + ASSIGNMENT_RESULT;
			try (PreparedStatement p=c.prepareStatement(sql)) {
				p.setInt(1,x.shaleClientId());
				p.setInt(2,x.userId());
				p.setInt(3,x.definitionId());
				p.setInt(4,x.actorUserId());
				p.setInt(5,x.shaleClientId());
				return readAndAuditAssignment(c,p,x.shaleClientId(),x.actorUserId(),EntityActionAuditEvent.Action.ADDED);
			}
		});
	}

	private FirmWideRoleAssignment readAndAuditAssignment(Connection c, PreparedStatement p, int tenant, int actor,
			EntityActionAuditEvent.Action action) throws SQLException {
		FirmWideRoleAssignment changed;
		try (ResultSet r = p.executeQuery()) {
			if (!r.next()) throw roleConflict();
			changed = roleAssignment(r);
		}
		auditAssignment(c,tenant,actor,changed,action);
		return changed;
	}


	public void removeFirmWideRoleAssignment(FirmWideRoleAssignmentLifecycleCommand x){assignmentLifecycle(x,false);}
	public FirmWideRoleAssignment restoreFirmWideRoleAssignment(FirmWideRoleAssignmentLifecycleCommand x){return assignmentLifecycle(x,true);}
	private FirmWideRoleAssignment assignmentLifecycle(FirmWideRoleAssignmentLifecycleCommand x, boolean restore) {
		Objects.requireNonNull(x,"command");
		requireVersion(x.expectedRowVer());
		return roleTx(x.shaleClientId(),x.actorUserId(),c -> {
			String sql = """
					SELECT a.IsDeleted,d.SystemKey,d.IsActive,d.IsDeleted DefinitionDeleted
					FROM dbo.UserFirmWideRoleAssignments a JOIN dbo.FirmWideRoleDefinitions d
					ON d.Id=a.FirmWideRoleDefinitionId AND d.ShaleClientId=a.ShaleClientId
					WHERE a.Id=? AND a.ShaleClientId=?
					""";
			try (PreparedStatement p=c.prepareStatement(sql)) {
				p.setLong(1,x.assignmentId());
				p.setInt(2,x.shaleClientId());
				try (ResultSet r=p.executeQuery()) {
					if (!r.next()) throw new IllegalArgumentException("Firm-wide role assignment was not found.");
					String key=r.getString("SystemKey");
					if ("ADMIN".equals(key) || "ATTORNEY".equals(key))
						throw new IllegalArgumentException("Built-in membership is managed through user flags.");
					if (restore && (!r.getBoolean("IsActive") || r.getBoolean("DefinitionDeleted")))
						throw new IllegalArgumentException("An inactive or deleted role assignment cannot be restored.");
					if (r.getBoolean("IsDeleted") != restore)
						throw new IllegalArgumentException(restore ? "The assignment is already active." : "The assignment is already removed.");
				}
			}
			String update = "DECLARE @changed TABLE (Id bigint NOT NULL); UPDATE dbo.UserFirmWideRoleAssignments SET "
					+ (restore ? "IsDeleted=0,DeletedAt=NULL,DeletedByUserId=NULL"
							: "IsDeleted=1,DeletedAt=SYSUTCDATETIME(),DeletedByUserId=?")
					+ " OUTPUT inserted.Id INTO @changed WHERE Id=? AND ShaleClientId=? AND RowVer=? AND IsDeleted=?"
					+ ASSIGNMENT_RESULT;
			try (PreparedStatement p=c.prepareStatement(update)) {
				int i=1;
				if (!restore) p.setInt(i++,x.actorUserId());
				p.setLong(i++,x.assignmentId());
				p.setInt(i++,x.shaleClientId());
				p.setBytes(i++,x.expectedRowVer());
				p.setBoolean(i++,restore);
				p.setInt(i,x.shaleClientId());
				return readAndAuditAssignment(c,p,x.shaleClientId(),x.actorUserId(),
						restore ? EntityActionAuditEvent.Action.RESTORED : EntityActionAuditEvent.Action.REMOVED);
			}
		});
	}


	private <T>T roleTx(int tenant,int actor,RoleWork<T> work){try(Connection c=db.requireConnection()){c.setAutoCommit(false);try{requireRoleAdmin(c,tenant,actor);T result=work.run(c);c.commit();return result;}catch(Exception e){c.rollback();if(e instanceof RuntimeException re)throw re;throw new RuntimeException(e);}}catch(SQLException e){throw new RuntimeException("Firm-wide role operation failed",e);}}
	private static void requireRoleAdmin(Connection c,int tenant,int actor)throws SQLException{verifyTenantMatchesSession(c,tenant);Integer sessionActor=requireCurrentPrincipalUserId(c);if(sessionActor!=actor)throw new SecurityException("Requested actor does not match session context.");try(PreparedStatement p=c.prepareStatement("SELECT 1 FROM dbo.Users WHERE id=? AND ShaleClientId=? AND is_admin=1 AND COALESCE(is_deleted,0)=0 AND COALESCE(IsRemoved,0)=0")){p.setInt(1,actor);p.setInt(2,tenant);try(ResultSet r=p.executeQuery()){if(!r.next())throw new SecurityException("Administrator authorization is required.");}}}
	private static void requireRoleViewer(Connection c,int tenant,int actor)throws SQLException{verifyTenantMatchesSession(c,tenant);Integer sessionActor=requireCurrentPrincipalUserId(c);if(sessionActor!=actor)throw new SecurityException("Requested actor does not match session context.");requireTenantUser(c,tenant,actor);}
	private static void requireTenantUser(Connection c,int tenant,int user)throws SQLException{try(PreparedStatement p=c.prepareStatement("SELECT 1 FROM dbo.Users WHERE id=? AND ShaleClientId=? AND COALESCE(IsRemoved,0)=0")){p.setInt(1,user);p.setInt(2,tenant);try(ResultSet r=p.executeQuery()){if(!r.next())throw new IllegalArgumentException("User was not found for this tenant.");}}}
	private static FirmWideRoleDefinition requireCustomRole(Connection c,int tenant,int id)throws SQLException{try(PreparedStatement p=c.prepareStatement("SELECT Id,ShaleClientId,SystemKey,Name,IsActive,IsDeleted,RowVer FROM dbo.FirmWideRoleDefinitions WHERE Id=? AND ShaleClientId=?")){p.setInt(1,id);p.setInt(2,tenant);try(ResultSet r=p.executeQuery()){if(!r.next())throw new IllegalArgumentException("Firm-wide role was not found for this tenant.");FirmWideRoleDefinition d=roleDefinition(r);if(d.builtIn())throw new IllegalArgumentException("Administrator and Attorney definitions are protected.");return d;}}}
	private static void rejectDuplicateRoleName(Connection c,int tenant,String name,int exclude)throws SQLException{try(PreparedStatement p=c.prepareStatement("SELECT 1 FROM dbo.FirmWideRoleDefinitions WHERE ShaleClientId=? AND IsDeleted=0 AND LOWER(LTRIM(RTRIM(Name)))=LOWER(?) AND Id<>?")){p.setInt(1,tenant);p.setString(2,name);p.setInt(3,exclude);try(ResultSet r=p.executeQuery()){if(r.next())throw new IllegalArgumentException("A firm-wide role with that name already exists.");}}}
	private static String firmRoleName(String name){String n=name==null?"":name.trim();if(n.isEmpty()||n.length()>100)throw new IllegalArgumentException("Role name is required and must be at most 100 characters.");return n;}
	private static void requireVersion(byte[] v){if(v==null||v.length==0)throw new IllegalArgumentException("Role version is required.");}
	private static IllegalStateException roleConflict(){return new IllegalStateException("The firm-wide role changed. Refresh and try again.");}
	private static FirmWideRoleDefinition roleDefinition(ResultSet r)throws SQLException{return new FirmWideRoleDefinition(r.getInt("Id"),r.getInt("ShaleClientId"),r.getString("SystemKey"),r.getString("Name"),r.getBoolean("IsActive"),r.getBoolean("IsDeleted"),r.getBytes("RowVer"));}
	private static FirmWideRoleAssignment roleAssignment(ResultSet r)throws SQLException{return new FirmWideRoleAssignment(r.getLong("Id"),r.getInt("UserId"),r.getInt("FirmWideRoleDefinitionId"),r.getString("Name"),r.getBoolean("IsDeleted"),r.getBytes("RowVer"));}
	private void auditRole(Connection c,int tenant,int actor,long id,EntityActionAuditEvent.Action action)throws SQLException{entityActionAuditDao.append(c,EntityActionAuditEvent.now(tenant,actor,EntityActionAuditEvent.EntityType.FIRM_WIDE_ROLE,id,action,null,null,java.util.Map.of(EntityActionAuditEvent.MetadataKey.DEFINITION_ID,id)));}
	private void auditAssignment(Connection c,int tenant,int actor,FirmWideRoleAssignment a,EntityActionAuditEvent.Action action)throws SQLException{entityActionAuditDao.append(c,EntityActionAuditEvent.now(tenant,actor,EntityActionAuditEvent.EntityType.USER_FIRM_WIDE_ROLE,a.id(),action,EntityActionAuditEvent.EntityType.USER,(long)a.userId(),java.util.Map.of(EntityActionAuditEvent.MetadataKey.TARGET_USER_ID,a.userId(),EntityActionAuditEvent.MetadataKey.DEFINITION_ID,a.definitionId())));}
	@FunctionalInterface private interface RoleWork<T>{T run(Connection c)throws Exception;}

	public List<UserRoleRow> listAssignableRoles(int userId, int shaleClientId) {
		if (userId <= 0 || shaleClientId <= 0) {
			throw new IllegalArgumentException("userId and shaleClientId must be > 0");
		}

		List<UserRoleRow> assigned = listAssignedRoles(userId, shaleClientId);
		java.util.Set<Integer> assignedIds = new java.util.HashSet<>();
		for (UserRoleRow row : assigned) {
			assignedIds.add(row.roleId());
		}
		List<UserRoleRow> available = new ArrayList<>();
		if (!assignedIds.contains(RoleSemantics.ROLE_ADMIN)) {
			available.add(new UserRoleRow(RoleSemantics.ROLE_ADMIN, RoleSemantics.roleLabel(RoleSemantics.ROLE_ADMIN)));
		}
		if (!assignedIds.contains(RoleSemantics.ROLE_ATTORNEY)) {
			available.add(new UserRoleRow(RoleSemantics.ROLE_ATTORNEY, RoleSemantics.roleLabel(RoleSemantics.ROLE_ATTORNEY)));
		}
		return available;
	}

	public boolean addRoleToUser(int userId, int roleId, int shaleClientId) {
		return updateUserRoleFlag(userId, roleId, shaleClientId, true);
	}

	public boolean removeRoleFromUser(int userId, int roleId, int shaleClientId) {
		return updateUserRoleFlag(userId, roleId, shaleClientId, false);
	}

	private boolean updateUserRoleFlag(int userId, int roleId, int shaleClientId, boolean enabled) {
		if (userId <= 0 || roleId <= 0 || shaleClientId <= 0) {
			throw new IllegalArgumentException("userId, roleId, and shaleClientId must be > 0");
		}

		String column = roleFlagColumn(roleId);
		try (Connection con = db.requireConnection()) {
			verifyTenantMatchesSession(con, shaleClientId);
			if (!tableHasColumn(con, "Users", column)) {
				throw new IllegalStateException("User role column is not available: " + column);
			}

			StringBuilder sql = new StringBuilder("UPDATE dbo.Users SET ")
					.append(column).append(" = ?\n")
					.append("WHERE Id = ?\n")
					.append("  AND ShaleClientId = ?");
			appendUserVisibilityFilters(sql, con, null);
			sql.append(";");

			try (PreparedStatement ps = con.prepareStatement(sql.toString())) {
				ps.setBoolean(1, enabled);
				ps.setInt(2, userId);
				ps.setInt(3, shaleClientId);
				return ps.executeUpdate() > 0;
			}
		} catch (SQLException e) {
			throw new RuntimeException("Failed to update user role flag (userId=" + userId + ", roleId=" + roleId + ")", e);
		}
	}

	private static String roleFlagColumn(int roleId) {
		return RoleSemantics.roleFlagColumn(roleId);
	}

	private static String existingPhoneColumn(Connection con) throws SQLException {
		for (String column : List.of("Phone", "PhoneCell", "phone_cell", "PhoneNumber", "phone", "phone_number")) {
			if (tableHasColumn(con, "Users", column)) {
				return column;
			}
		}
		return null;
	}


	private static String normalizeSearchQuery(String query) {
		if (query == null) {
			return "";
		}
		return query.trim().toLowerCase(java.util.Locale.ROOT);
	}

	private static String containsPattern(String normalizedQuery) {
		return "%" + normalizedQuery + "%";
	}

	private static String normalizePhoneDigits(String value) {
		if (value == null) {
			return "";
		}
		StringBuilder digits = new StringBuilder();
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			if (Character.isDigit(c)) {
				digits.append(c);
			}
		}
		return digits.toString();
	}

	private static String phoneDigitsExpression(String phoneColumn, String alias) {
		if (phoneColumn == null || phoneColumn.isBlank()) {
			return "CAST(NULL AS NVARCHAR(255))";
		}
		String prefix = (alias == null || alias.isBlank()) ? "" : alias + ".";
		String value = "COALESCE(" + prefix + phoneColumn + ", '')";
		return "REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(" + value
				+ ", ' ', ''), '-', ''), '(', ''), ')', ''), '.', ''), '+', ''), '/', '')";
	}

	private static String phoneSelectExpression(String phoneColumn, String alias) {
		String prefix = (alias == null || alias.isBlank()) ? "" : alias + ".";
		if (phoneColumn == null || phoneColumn.isBlank()) {
			return "CAST(NULL AS NVARCHAR(255)) AS Phone";
		}
		return "NULLIF(LTRIM(RTRIM(" + prefix + phoneColumn + ")), '') AS Phone";
	}

	private static void appendUserVisibilityFilters(StringBuilder sql, Connection con, String alias) throws SQLException {
		String prefix = (alias == null || alias.isBlank()) ? "" : alias + ".";
		boolean hasIsActive = tableHasColumn(con, "Users", "IsActive");
		boolean hasIsDeleted = tableHasColumn(con, "Users", "IsDeleted");
		boolean hasIsDeletedLower = tableHasColumn(con, "Users", "is_deleted");
		boolean hasIsRemoved = tableHasColumn(con, "Users", "IsRemoved");

		if (hasIsRemoved) {
			sql.append("\n  AND (").append(prefix).append("IsRemoved = 0 OR ").append(prefix).append("IsRemoved IS NULL)");
		}
		if (hasIsActive) {
			sql.append("\n  AND (").append(prefix).append("IsActive = 1 OR ").append(prefix).append("IsActive IS NULL)");
		}
		if (hasIsDeleted) {
			sql.append("\n  AND (").append(prefix).append("IsDeleted = 0 OR ").append(prefix).append("IsDeleted IS NULL)");
		}
		if (hasIsDeletedLower) {
			sql.append("\n  AND (").append(prefix).append("is_deleted = 0 OR ").append(prefix).append("is_deleted IS NULL)");
		}
	}

	private static void verifyTenantMatchesSession(Connection con, int requestedShaleClientId) throws SQLException {
		int currentShaleClientId = requireCurrentShaleClientId(con);
		if (requestedShaleClientId != currentShaleClientId) {
			throw new IllegalArgumentException("shaleClientId does not match current session");
		}
	}

	private static ExistingEmailRow findExistingEmail(Connection con, int shaleClientId, String normalizedEmail) throws SQLException {
		String sql = """
				SELECT TOP 1 Id, COALESCE(is_deleted, 0) AS IsDeleted
				FROM dbo.Users
				WHERE ShaleClientId = ?
				  AND COALESCE(email_norm, LOWER(LTRIM(RTRIM(email)))) = ?
				ORDER BY COALESCE(is_deleted, 0) ASC, Id ASC
				""";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setInt(1, shaleClientId);
			ps.setString(2, normalizedEmail);
			try (ResultSet rs = ps.executeQuery()) {
				if (!rs.next()) return null;
				return new ExistingEmailRow(rs.getInt("Id"), rs.getBoolean("IsDeleted"));
			}
		}
	}

	public static String duplicateEmailMessage(boolean inactive) {
		return inactive
				? "A user with this email already exists but is inactive. Reactivate the existing account instead."
				: "A user with this email already exists.";
	}

	static void validatePassword(String password) {
		if (password == null || password.length() < 8) {
			throw new IllegalArgumentException("Password must be at least 8 characters.");
		}
	}

	private static UserManagementRow findManagementUser(Connection con,int tenant,int userId)throws SQLException{
		String phone=existingPhoneColumn(con);String sql="SELECT Id,COALESCE(name_first,'') FirstName,COALESCE(name_last,'') LastName,LTRIM(RTRIM(COALESCE(name_first,'')+' '+COALESCE(name_last,''))) DisplayName,COALESCE(email,'') Email,"+phoneSelectExpression(phone,null)+",COALESCE(Color,'') Color,COALESCE(Initials,'') Initials,COALESCE(is_attorney,0) IsAttorney,COALESCE(is_admin,0) IsAdmin,COALESCE(is_deleted,0) IsDeleted,COALESCE(IsRemoved,0) IsRemoved,RowVer FROM dbo.Users WHERE Id=? AND ShaleClientId=?";
		try(PreparedStatement ps=con.prepareStatement(sql)){ps.setInt(1,userId);ps.setInt(2,tenant);try(ResultSet rs=ps.executeQuery()){return rs.next()?managementRow(rs):null;}}
	}
	private static UserManagementRow managementRow(ResultSet rs)throws SQLException{return new UserManagementRow(rs.getInt("Id"),rs.getString("FirstName"),rs.getString("LastName"),rs.getString("DisplayName"),rs.getString("Email"),rs.getString("Phone"),rs.getString("Color"),rs.getString("Initials"),rs.getBoolean("IsAttorney"),rs.getBoolean("IsAdmin"),rs.getBoolean("IsDeleted"),rs.getBoolean("IsRemoved"),rs.getBytes("RowVer"));}

	private static int countActiveAdmins(Connection con, int shaleClientId) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement("SELECT COUNT(*) FROM dbo.Users WHERE ShaleClientId = ? AND COALESCE(is_deleted, 0) = 0 AND COALESCE(is_admin, 0) = 1")) {
			ps.setInt(1, shaleClientId);
			try (ResultSet rs = ps.executeQuery()) {
				rs.next();
				return rs.getInt(1);
			}
		}
	}


	private static int requireCurrentAdmin(Connection con, int shaleClientId) throws SQLException {
		Integer principalUserId = requireCurrentPrincipalUserId(con);
		String sql = "SELECT COALESCE(is_admin, 0) FROM dbo.Users WHERE Id = ? AND ShaleClientId = ? AND COALESCE(is_deleted, 0) = 0";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setInt(1, principalUserId);
			ps.setInt(2, shaleClientId);
			try (ResultSet rs = ps.executeQuery()) {
				if (!rs.next() || !rs.getBoolean(1)) {
					throw new SecurityException("Only admin users can create users.");
				}
			}
		}
		return principalUserId;
	}

	private static Integer requireCurrentPrincipalUserId(Connection con) throws SQLException {
		String sql = "SELECT CAST(SESSION_CONTEXT(N'PrincipalUserId') AS INT);";
		try (PreparedStatement ps = con.prepareStatement(sql);
				ResultSet rs = ps.executeQuery()) {
			if (!rs.next()) {
				throw new IllegalStateException("PrincipalUserId session context is missing.");
			}
			Integer principalUserId = getNullableInt(rs, 1);
			if (principalUserId == null || principalUserId <= 0) {
				throw new IllegalStateException("PrincipalUserId session context is missing.");
			}
			return principalUserId;
		}
	}

	private static int requireCurrentShaleClientId(Connection con) throws SQLException {
		String sql = "SELECT CAST(SESSION_CONTEXT(N'ShaleClientId') AS INT);";
		try (PreparedStatement ps = con.prepareStatement(sql);
				ResultSet rs = ps.executeQuery()) {
			if (!rs.next()) {
				throw new IllegalStateException("ShaleClientId session context is missing.");
			}
			Integer shaleClientId = getNullableInt(rs, 1);
			if (shaleClientId == null || shaleClientId <= 0) {
				throw new IllegalStateException("ShaleClientId session context is missing.");
			}
			return shaleClientId;
		}
	}

	private static String firstExistingTable(Connection con, String... tableNames) throws SQLException {
		for (String tableName : tableNames) {
			if (tableExists(con, tableName)) {
				return tableName;
			}
		}
		return null;
	}

	private static boolean tableExists(Connection con, String tableName) throws SQLException {
		String sql = """
				SELECT 1
				FROM INFORMATION_SCHEMA.TABLES
				WHERE TABLE_SCHEMA = 'dbo'
				  AND TABLE_NAME = ?
				""";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setString(1, tableName);
			try (ResultSet rs = ps.executeQuery()) {
				return rs.next();
			}
		}
	}

	private static String firstExistingColumn(Connection con, String tableName, String... columnNames) throws SQLException {
		for (String columnName : columnNames) {
			if (tableHasColumn(con, tableName, columnName)) {
				return columnName;
			}
		}
		return null;
	}

	private static boolean tableHasColumn(Connection con, String tableName, String columnName) throws SQLException {
		String sql = """
				SELECT 1
				FROM INFORMATION_SCHEMA.COLUMNS
				WHERE TABLE_SCHEMA = 'dbo'
				  AND TABLE_NAME = ?
				  AND COLUMN_NAME = ?
				""";
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setString(1, tableName);
			ps.setString(2, columnName);
			try (ResultSet rs = ps.executeQuery()) {
				return rs.next();
			}
		}
	}

	private static void setNullableString(PreparedStatement ps, int index, String value) throws SQLException {
		if (value == null || value.isBlank()) {
			ps.setNull(index, java.sql.Types.NVARCHAR);
			return;
		}
		ps.setString(index, value.trim());
	}

	private static void setNullableInteger(PreparedStatement ps, int index, Integer value) throws SQLException {
		if (value == null) {
			ps.setNull(index, java.sql.Types.INTEGER);
			return;
		}
		ps.setInt(index, value);
	}

	private static Integer getNullableInt(ResultSet rs, String col) throws SQLException {
		int value = rs.getInt(col);
		return rs.wasNull() ? null : value;
	}

	private static Integer getNullableInt(ResultSet rs, int colIndex) throws SQLException {
		int value = rs.getInt(colIndex);
		return rs.wasNull() ? null : value;
	}
}
