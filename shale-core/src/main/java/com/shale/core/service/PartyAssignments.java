package com.shale.core.service;

import java.util.*;

/** Stable IDs are scoped to the catalog read under the same tenant transaction. */
public final class PartyAssignments {
    private PartyAssignments() {}

    public record Context(int tenant,int actor,long caseId) {
        public Context {
            if (tenant<=0 || actor<=0 || caseId<=0) throw new IllegalArgumentException("Invalid case context.");
        }
    }
    public record Entry(long id,long version,Participation value,boolean removed) {}
    public enum Operation { ADD, EDIT, REMOVE, RESTORE }
    public record Change(Context context,Operation operation,long id,long expectedVersion,Participation value) {
        public Change {
            Objects.requireNonNull(context);
            Objects.requireNonNull(operation);
            if (operation==Operation.ADD ? id!=0 : id<=0) throw new IllegalArgumentException("Invalid association.");
            if(operation==Operation.ADD || operation==Operation.EDIT) Objects.requireNonNull(value);
        }
    }

    public enum Lookup { ROLE, AFFILIATION }
    public record DefinitionChange(int tenant,int actor,Lookup type,Role previousRole,Side previousSide,
            String name,String description,String color,int order,boolean active,boolean contacts,
            boolean organizations,Long suggestion) {
        public DefinitionChange {
            Objects.requireNonNull(type);
            name=Objects.requireNonNull(name).strip();
            if(name.isEmpty() || name.length()>100 || description!=null && description.length()>1000)
                throw new IllegalArgumentException("Enter a name of up to 100 characters and a description of up to 1000.");
            if(color==null || !color.matches("#[0-9a-fA-F]{6}")) throw new IllegalArgumentException("Select a color.");
            if(type==Lookup.ROLE && (previousSide!=null || active && !contacts && !organizations))
                throw new IllegalArgumentException("Choose contacts or organizations.");
            if(type==Lookup.AFFILIATION && (previousRole!=null || suggestion!=null))
                throw new IllegalArgumentException("Invalid affiliation.");
        }
    }

    public enum Kind { CONTACT, ORGANIZATION }

    public record Entity(Kind kind,long id) {
        public Entity {
            Objects.requireNonNull(kind);
            if (id<=0) throw new IllegalArgumentException("Select a directory entry.");
        }
    }

    public record Role(long id,String key,String name,String color,String description,int order,
                       boolean active,boolean contacts,boolean organizations,Long suggestion) {
        public Role {
            if (active && !contacts && !organizations)
                throw new IllegalArgumentException("Choose at least one applicable entity type.");
        }
        public boolean accepts(Kind kind) {
            return active && (kind==Kind.CONTACT ? contacts : organizations);
        }
    }

    public record Side(long id,String key,String name,String color,String description,int order,boolean active) {}

    public record Assignment(long roleId, Long overrideId) {
        public long effective(long defaultId) { return overrideId==null ? defaultId : overrideId; }
    }

    public record Participation(Entity entity,long defaultId,List<Assignment> roles,String notes) {
        public Participation {
            Objects.requireNonNull(entity);
            if(defaultId<=0) throw new IllegalArgumentException("Choose a default affiliation.");
            roles=List.copyOf(roles);
            Set<Long> ids=new HashSet<>();
            for(var role:roles) if(!ids.add(role.roleId()))
                throw new IllegalArgumentException("A role can only be assigned once.");
        }

        public Map<Long,List<Assignment>> byAffiliation() {
            Map<Long,List<Assignment>> result=new LinkedHashMap<>();
            if(roles.isEmpty()) result.put(defaultId,List.of());
            for(var role:roles) result.computeIfAbsent(role.effective(defaultId),k->new ArrayList<>()).add(role);
            return result;
        }
    }

    /** Both catalogs include historical definitions. Only tenant-effective IDs are selectable. */
    public record Catalog(Map<Long,Role> roles,Map<Long,Side> sides,Set<Long> effectiveRoles,Set<Long> effectiveSides) {
        public Catalog {
            roles=Map.copyOf(roles);
            sides=Map.copyOf(sides);
            effectiveRoles=Set.copyOf(effectiveRoles);
            effectiveSides=Set.copyOf(effectiveSides);
        }

        public List<Role> choices(Kind kind,List<Assignment> current,String filter) {
            Set<String> taken=new HashSet<>();
            for(var a:current) taken.add(identity(requireRole(a.roleId())));
            String term=filter.strip().toLowerCase(Locale.ROOT);
            return roles.values().stream().filter(r->effectiveRoles.contains(r.id()) && r.accepts(kind))
                    .filter(r->!taken.contains(identity(r)) && r.name().toLowerCase(Locale.ROOT).contains(term))
                    .sorted(Comparator.comparingInt(Role::order).thenComparing(Role::name,String.CASE_INSENSITIVE_ORDER)
                            .thenComparingLong(Role::id)).toList();
        }

        public Optional<Side> suggestion(long roleId,long selected) {
            Long id=requireRole(roleId).suggestion();
            return id==null || selected==id || !effectiveSides.contains(id) ? Optional.empty()
                    : Optional.ofNullable(sides.get(id)).filter(Side::active);
        }

        private static String identity(Role role) {
            return role.key()==null || role.key().isBlank() ? "id:"+role.id() : "key:"+role.key().toLowerCase(Locale.ROOT);
        }

        private Role requireRole(long id) {
            Role role=roles.get(id);
            if(role==null) throw new IllegalArgumentException("Role unavailable.");
            return role;
        }

        private void checkSide(long id,boolean unchanged) {
            Side side=sides.get(id);
            if(side==null || (!unchanged && (!side.active() || !effectiveSides.contains(id))))
                throw new IllegalArgumentException("Choose an available affiliation.");
        }

        /** previous must be loaded by the writer under lock, never supplied by the caller. */
        public void validate(Participation previous,Participation next) {
            if(previous!=null && !next.entity().equals(previous.entity()))
                throw new IllegalArgumentException("A participation cannot change directory identity.");
            checkSide(next.defaultId(),previous!=null && previous.defaultId()==next.defaultId());
            Map<Long,Assignment> existing=new HashMap<>();
            if(previous!=null) for(var a:previous.roles()) existing.put(a.roleId(),a);
            Set<String> seen=new HashSet<>();
            for(var a:next.roles()) {
                var role=requireRole(a.roleId());
                var old=existing.get(a.roleId());
                if(!seen.add(identity(role))) throw new IllegalArgumentException("Duplicate role.");
                if(old==null && (!effectiveRoles.contains(role.id()) || !role.accepts(next.entity().kind())))
                    throw new IllegalArgumentException("Role unavailable for this participant.");
                if(a.overrideId()!=null) checkSide(a.overrideId(),old!=null && a.overrideId().equals(old.overrideId()));
            }
        }
    }
}
