package com.shale.ui.controller;

import com.shale.core.dto.*;
import com.shale.core.service.PartyAssignments.*;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Display projections retain the original assignment identity across role and affiliation groups. */
final class ParticipantGroups {
    enum Group { AFFILIATION, ROLE, ENTITY }
    record Key(String id,String label) {
        @Override public boolean equals(Object other){return other instanceof Key key && id.equals(key.id);}
        @Override public int hashCode(){return id.hashCode();}
        @Override public String toString(){return label;}
    }
    record Badge(Key role,Key side,String color,boolean historical) {}
    record Person(String identity,String name,Key kind,CaseTeamMembershipDto member,CasePartyDto party,Entry entry,List<Badge> badges) {}
    record Visible(Person person,List<Badge> badges) {}
    record View(Map<Key,List<Visible>> sections,int total) {}
    static final Key TEAM=new Key("team","Case Team"), CONTACT=new Key("contact","Contacts"),
        ORG=new Key("organization","Organizations"), NONE=new Key("none","No roles assigned"),
        REVIEW=new Key("review","Legacy review"), REMOVED=new Key("removed","Removed");
    private final Set<Long> removedMembers=new HashSet<>();
    final List<Person> people=new ArrayList<>();
    final Set<Key> sides=new LinkedHashSet<>(),roles=new LinkedHashSet<>();

    private static Key side(Side side) {
        return new Key("side:"+Objects.requireNonNullElse(side.key(),"#"+side.id()),side.name());
    }

    ParticipantGroups(Catalog catalog,List<Entry> entries,List<CasePartyDto> directory,
            List<CaseTeamMembershipDto> members,List<CaseTeamRoleDefinitionDto> definitions) {
        this(catalog,entries,directory,members,definitions,List.of());
    }

    ParticipantGroups(Catalog catalog,List<Entry> entries,List<CasePartyDto> directory,
            List<CaseTeamMembershipDto> active,List<CaseTeamRoleDefinitionDto> definitions,List<CaseTeamMembershipDto> removed) {
        var members=new ArrayList<>(active);
        members.addAll(removed);
        removed.forEach(m->removedMembers.add(m.membershipId()));
        catalog.effectiveSides().stream().map(catalog.sides()::get).filter(Side::active)
                .sorted(Comparator.comparingInt(Side::order).thenComparing(Side::name)).map(ParticipantGroups::side).forEach(sides::add);
        Map<Long,Entry> indexed=entries.stream().collect(Collectors.toMap(Entry::id,Function.identity()));
        Map<Integer,CaseTeamRoleDefinitionDto> defs=definitions.stream().collect(Collectors.toMap(CaseTeamRoleDefinitionDto::id,Function.identity()));
        for(var member:members) {
            List<Badge> badges=new ArrayList<>();
            Set<String> keys=new HashSet<>();
            for(var assignment:member.roles()) if(!assignment.assignmentDeleted()) {
                var def=defs.get(assignment.roleDefinitionId());
                String key=Objects.requireNonNullElse(assignment.systemKey(),"#"+assignment.roleDefinitionId());
                if(keys.add(key)) badges.add(new Badge(new Key("team:"+key,assignment.name()),TEAM,
                    def==null?null:def.color(),!assignment.definitionActive()||assignment.definitionDeleted()));
            }
            if(member.primary()) {
                if(Objects.equals(member.legacyRoleId(),com.shale.core.semantics.RoleSemantics.ROLE_RESPONSIBLE_ATTORNEY)) {
                    inherit(badges,keys,"attorney","Attorney",definitions);
                    inherit(badges,keys,"responsible_attorney","Responsible Attorney",definitions);
                }
                if(Objects.equals(member.legacyRoleId(),com.shale.core.semantics.RoleSemantics.ROLE_LEGAL_ASSISTANT)) {
                    inherit(badges,keys,"legal_assistant","Legal Assistant",definitions);
                    badges.add(new Badge(new Key("primary:assistant","Primary Legal Assistant"),TEAM,null,false));
                }
            }
            if(badges.isEmpty())badges.add(new Badge(NONE,TEAM,null,false));
            people.add(new Person("user:"+member.userId(),member.displayName(),TEAM,member,null,null,badges));
        }
        for(var party:directory) {
            Entry entry=indexed.get(party.getId());
            List<Badge> badges=new ArrayList<>();
            if(entry==null) {
                badges.add(new Badge(new Key("legacy:"+party.getPartyRoleId(),Objects.toString(party.getPartyRoleName(),"Unknown")),REVIEW,null,true));
            } else {
                Participation value=entry.value();
                for(var group:value.byAffiliation().entrySet()) {
                    Side definition=catalog.sides().get(group.getKey());
                    Key affiliation=definition==null?REVIEW:side(definition);
                    if(group.getValue().isEmpty())badges.add(new Badge(NONE,affiliation,null,false));
                    for(var a:group.getValue()) {
                        Role role=catalog.roles().get(a.roleId());
                        if(role==null) {badges.add(new Badge(REVIEW,affiliation,null,true));continue;}
                        Key key=new Key("role:"+Objects.requireNonNullElse(role.key(),"#"+role.id()),role.name());
                        badges.add(new Badge(key,affiliation,role.color(),!role.accepts(value.entity().kind()) ||
                                !catalog.effectiveRoles().contains(role.id()) || definition==null || !definition.active()));
                    }
                }
            }
            Key kind=party.getContactId()!=null?CONTACT:ORG;
            String identity=kind.id()+":"+(party.getContactId()!=null?party.getContactId():party.getOrganizationId());
            people.add(new Person(identity,party.getDisplayName(),kind,null,party,entry,badges));
        }
        for(var person:people) for(var badge:person.badges) {
            roles.add(badge.role);
            if(!badge.side.equals(TEAM))sides.add(badge.side);
        }
    }

    private static void inherit(List<Badge> badges,Set<String> keys,String key,String label,List<CaseTeamRoleDefinitionDto> definitions) {
        if(!keys.add(key))return;
        var definition=definitions.stream().filter(d->key.equals(d.systemKey())).findFirst().orElse(null);
        badges.add(new Badge(new Key("team:"+key,definition==null?label:definition.name()),TEAM,
                definition==null?null:definition.color(),false));
    }

    View project(Group group,String query,Key role,Key affiliation,Key kind,boolean removed) {
        Map<Key,List<Visible>> sections=new LinkedHashMap<>();
        Set<String> identities=new HashSet<>();
        if(group==Group.AFFILIATION && !removed) {
            sections.put(TEAM,new ArrayList<>());
            sides.forEach(s->sections.put(s,new ArrayList<>()));
        }
        String term=query.strip().toLowerCase(Locale.ROOT);
        for(var person:people) {
            if((person.member!=null ? removedMembers.contains(person.member.membershipId()) : person.entry!=null && person.entry.removed())!=removed || kind!=null && !kind.equals(person.kind)) continue;
            if(!Objects.toString(person.name,"").toLowerCase(Locale.ROOT).contains(term)
                    && person.badges.stream().noneMatch(b->b.role.label.toLowerCase(Locale.ROOT).contains(term)))continue;
            Map<Key,List<Badge>> matches=new LinkedHashMap<>();
            for(var badge:person.badges) {
                if(role!=null && !role.equals(badge.role) || affiliation!=null && !affiliation.equals(badge.side))continue;
                Key key=switch(group){case AFFILIATION->badge.side;case ROLE->badge.role;case ENTITY->person.kind;};
                matches.computeIfAbsent(key,k->new ArrayList<>()).add(badge);
            }
            if(!matches.isEmpty())identities.add(person.identity);
            matches.forEach((key,badges)->sections.computeIfAbsent(key,k->new ArrayList<>()).add(new Visible(person,badges)));
        }
        return new View(sections,identities.size());
    }
}
