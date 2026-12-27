package com.shale.ui.component.dialog;

import com.shale.contracts.*;

import java.util.*;
import com.shale.core.dto.*;
import com.shale.contracts.CaseRecords;

/** Pure staged state for the Case Team dialog. No method in this class persists data. */
public final class CaseTeamEditorState {
    public static final String RESPONSIBLE_ATTORNEY = "responsible_attorney";

    public static final class Member {
        private final long membershipId;
        private final CaseRecords.UserRow user;
        private final byte[] rowVer;
        private final LinkedHashMap<Integer, CaseTeamMemberRoleDto> persistedRoles = new LinkedHashMap<>();
        private java.util.Set<String> requiredKeys=new java.util.HashSet<>();
        public boolean primaryAssistant() { return requiredKeys.contains("legal_assistant"); }
        private final LinkedHashSet<Integer> roleIds = new LinkedHashSet<>();
        Member(long id, CaseRecords.UserRow user, byte[] rowVer) { this.membershipId=id; this.user=user; this.rowVer=copy(rowVer); }
        public long membershipId(){return membershipId;} public CaseRecords.UserRow user(){return user;}
        public byte[] rowVer(){return copy(rowVer);} public Set<Integer> roleIds(){return Collections.unmodifiableSet(roleIds);}
        public Collection<CaseTeamMemberRoleDto> persistedRoles(){return Collections.unmodifiableCollection(persistedRoles.values());}
    }

    private final List<CaseRecords.UserRow> users;
    private final Map<Integer,CaseTeamRoleDefinitionDto> definitions;
    private final LinkedHashMap<Integer,Member> members = new LinkedHashMap<>();
    private final String baseline;

    public CaseTeamEditorState(List<CaseRecords.UserRow> users, List<CaseTeamMembershipDto> baseline,
            List<CaseTeamRoleDefinitionDto> definitions) {
        this.users=(users==null?List.<CaseRecords.UserRow>of():users).stream().filter(Objects::nonNull)
                .sorted(Comparator.comparing(CaseRecords.UserRow::displayName,String.CASE_INSENSITIVE_ORDER)).toList();
        LinkedHashMap<Integer,CaseTeamRoleDefinitionDto> defs=new LinkedHashMap<>();
        (definitions==null?List.<CaseTeamRoleDefinitionDto>of():definitions).stream().filter(Objects::nonNull)
                .sorted(Comparator.comparingInt(CaseTeamRoleDefinitionDto::sortOrder).thenComparingInt(CaseTeamRoleDefinitionDto::id))
                .forEach(d->defs.put(d.id(),d)); this.definitions=Map.copyOf(defs);
        Map<Integer,CaseRecords.UserRow> byId=new HashMap<>(); this.users.forEach(u->byId.put(u.id(),u));
        for(CaseTeamMembershipDto dto:baseline==null?List.<CaseTeamMembershipDto>of():baseline){
            CaseRecords.UserRow user=byId.getOrDefault(dto.userId(),new CaseRecords.UserRow(dto.userId(),dto.displayName(),null));
            Member member=new Member(dto.membershipId(),user,dto.rowVer());
            member.requiredKeys=dto.requiredKeys();
            for(CaseTeamMemberRoleDto role:dto.roles()) if(!role.assignmentDeleted()) { member.roleIds.add(role.roleDefinitionId()); member.persistedRoles.put(role.roleDefinitionId(),role); }
            if (!member.requiredKeys.isEmpty()) {
                for (var d:definitions) {
                    if (d.active() && !d.deleted() && member.requiredKeys.contains(d.systemKey())

                            && member.persistedRoles.values().stream().noneMatch(r->d.systemKey().equals(r.systemKey())))
                        member.roleIds.add(d.id());
                }
            }
            members.put(user.id(),member);
        }
        this.baseline=fingerprint();
    }
    public List<Member> members(){return List.copyOf(members.values());}
    public List<CaseRecords.UserRow> search(String text){String q=text==null?"":text.strip().toLowerCase(Locale.ROOT);return users.stream().filter(u->!members.containsKey(u.id())).filter(u->q.isEmpty()||u.displayName().toLowerCase(Locale.ROOT).contains(q)||initials(u.displayName()).toLowerCase(Locale.ROOT).startsWith(q)).toList();}
    public Member addMember(CaseRecords.UserRow user){if(user==null||members.containsKey(user.id()))return members.get(user==null?-1:user.id());Member m=new Member(0,user,null);members.put(user.id(),m);return m;}
    public void removeMember(int userId) {
        if (members.containsKey(userId) && !members.get(userId).primaryAssistant() && members.get(userId) != responsibleAttorney()) members.remove(userId);
    }

    public boolean addRole(int userId, int roleId) {
        Member member = members.get(userId);
        var role = definitions.get(roleId);
        return member != null && role != null && role.active() && !role.deleted()
                && matchesRole(role, "") && member.roleIds.add(roleId);
    }

    public boolean required(Member member, int id) {
        var role = definitions.get(id);
        return role != null && (RESPONSIBLE_ATTORNEY.equals(role.systemKey())
                || (member.primaryAssistant() && "legal_assistant".equals(role.systemKey()))
                || ("attorney".equals(role.systemKey()) && member == responsibleAttorney()));
    }

    public void removeRole(int userId, int roleId) {
        Member member = members.get(userId);
        if (member != null && !required(member, roleId)) member.roleIds.remove(roleId);
    }

    static boolean matchesRole(CaseTeamRoleDefinitionDto role, String query) {
        return !RESPONSIBLE_ATTORNEY.equals(role.systemKey())
                && role.name().toLowerCase(Locale.ROOT).contains(query.strip().toLowerCase(Locale.ROOT));
    }

    public List<CaseTeamRoleDefinitionDto> availableRoles(int userId){Member m=members.get(userId);if(m==null)return List.of();return definitions.values().stream().filter(d->d.active()&&!d.deleted()&&matchesRole(d,"")&&!m.roleIds.contains(d.id())).sorted(Comparator.comparingInt(CaseTeamRoleDefinitionDto::sortOrder).thenComparingInt(CaseTeamRoleDefinitionDto::id)).toList();}
    public CaseTeamRoleDefinitionDto definition(int id){return definitions.get(id);} public boolean dirty(){return !baseline.equals(fingerprint());}
    public Member responsibleAttorney(){for(Member m:members.values()) if(m.requiredKeys.contains("attorney")) return m;for(Member m:members.values())for(int id:m.roleIds){CaseTeamRoleDefinitionDto d=definitions.get(id);if(d!=null&&RESPONSIBLE_ATTORNEY.equals(d.systemKey()))return m;}return null;}
    private String fingerprint(){StringBuilder b=new StringBuilder();members.values().stream().sorted(Comparator.comparingInt(m->m.user.id())).forEach(m->{b.append(m.user.id()).append(':');m.roleIds.stream().sorted().forEach(id->b.append(id).append(','));b.append(';');});return b.toString();}
    private static String initials(String name){if(name==null||name.isBlank())return "";StringBuilder b=new StringBuilder();for(String part:name.strip().split("\\s+"))if(!part.isBlank())b.append(part.charAt(0));return b.toString();}
    private static byte[] copy(byte[] v){return v==null?null:v.clone();}
}
