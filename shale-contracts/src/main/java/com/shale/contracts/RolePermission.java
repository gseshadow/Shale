package com.shale.contracts;

import java.util.List;

public record RolePermission(int roleId, String name, String systemKey, boolean active,
                             boolean enabled, String version) {
    public static final String OVERVIEW = "CASE_OVERVIEW_EDIT";
    public boolean permanent() { return "ADMIN".equals(systemKey); }
    public record Settings(List<RolePermission> roles) {}
    public record Change(Boolean enabled, String version) {}
}
