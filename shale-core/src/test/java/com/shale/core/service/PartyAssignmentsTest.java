package com.shale.core.service;

import com.shale.core.service.PartyAssignments.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PartyAssignmentsTest {
    final Entity doctor=new Entity(Kind.CONTACT,4), hospital=new Entity(Kind.ORGANIZATION,4);
    final Role witness=new Role(1,"witness","Witness",null,null,2,true,true,false,null);
    final Role court=new Role(2,"court","Court",null,null,1,true,false,true,2L);
    final Role expert=new Role(3,"expert","Expert",null,null,0,true,true,true,null);
    final Role former=new Role(4,null,"Old",null,null,0,false,false,false,null);
    final Catalog catalog=new Catalog(Map.of(1L,witness,2L,court,3L,expert,4L,former),
            Map.of(1L,new Side(1,"opposing","Opposing",null,null,1,true),
                   2L,new Side(2,"neutral","Neutral",null,null,2,true)),Set.of(1L,2L,3L,4L),Set.of(1L,2L));

    @Test void applicabilityAppliesToSelectorsAndForgedWrites() {
        assertEquals(List.of(expert,witness),catalog.choices(doctor.kind(),List.of(),""));
        assertEquals(List.of(expert,court),catalog.choices(hospital.kind(),List.of(),""));
        assertEquals(List.of(witness),catalog.choices(doctor.kind(),List.of()," ITN "));
        assertThrows(IllegalArgumentException.class,()->catalog.validate(null,new Participation(doctor,1,List.of(new Assignment(2,null)),null)));
        assertThrows(IllegalArgumentException.class,()->catalog.validate(null,new Participation(hospital,1,List.of(new Assignment(1,null)),null)));
        assertNotEquals(doctor,hospital);
    }

    @Test void equalExplicitOverrideSurvivesDefaultChange() {
        var roles=List.of(new Assignment(1,null),new Assignment(3,1L));
        var old=new Participation(doctor,1,roles,null);
        var next=new Participation(doctor,2,roles,null);
        catalog.validate(old,next);
        assertEquals(Map.of(1L,List.of(roles.get(1)),2L,List.of(roles.get(0))),next.byAffiliation());
        assertEquals(Map.of(2L,List.of()),new Participation(doctor,2,List.of(),null).byAffiliation());
        assertEquals(2L,catalog.suggestion(2,1).orElseThrow().id());
        assertTrue(catalog.suggestion(2,2).isEmpty());
    }

    @Test void keepExistingWithoutGrantingNewInactiveOrForeignReferences() {
        var old=new Participation(doctor,1,List.of(new Assignment(4,null)),null);
        catalog.validate(old,new Participation(doctor,1,old.roles(),"updated"));
        assertThrows(IllegalArgumentException.class,()->catalog.validate(null,old));
        assertThrows(IllegalArgumentException.class,()->catalog.validate(null,new Participation(doctor,99,List.of(),null)));
        assertThrows(IllegalArgumentException.class,()->catalog.validate(null,new Participation(doctor,1,List.of(new Assignment(1,99L)),null)));
        assertThrows(IllegalArgumentException.class,()->new Participation(doctor,0,List.of(),null));
        assertThrows(IllegalArgumentException.class,()->new Participation(doctor,1,List.of(new Assignment(1,null),new Assignment(1,1L)),null));
    }

    @Test void activeRoleMustHaveAnEntityType() {
        assertThrows(IllegalArgumentException.class,()->new DefinitionChange(7,1,Lookup.ROLE,null,null,
                "Caller","","#2563EB",5,true,false,false,null));
        assertThrows(IllegalArgumentException.class,()->new DefinitionChange(7,1,Lookup.AFFILIATION,null,null,
                "Neutral","","malformed",5,true,false,false,null));
    }
}
