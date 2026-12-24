package com.shale.ui.controller;

import static org.junit.jupiter.api.Assertions.*;
import static com.shale.ui.controller.ParticipantGroups.*;
import com.shale.core.dto.CasePartyDto;
import com.shale.core.service.PartyAssignments.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class ParticipantGroupsTest {
    static Catalog catalog() {
        Catalog catalog=new Catalog(Map.of(
                1L,new Role(1,"defendant","Defendant","#BE123C","",10,true,true,true,null),
                2L,new Role(2,"treating_provider","Treating Provider","#0F766E","",20,true,true,true,null)),
                Map.of(1L,new Side(1,"represented","Represented","#0F766E","",10,true),
                       2L,new Side(2,"opposing","Opposing","#BE123C","",20,true),
                       3L,new Side(3,"neutral","Neutral","#2563EB","",30,true),
                       4L,new Side(4,"unspecified","Unspecified","#64748B","",40,true)),
                Set.of(1L,2L),Set.of(1L,2L,3L,4L));
        return catalog;
    }

    static ParticipantGroups fixture() {
        Catalog catalog=catalog();
        var person=new Entry(1,1,new Participation(new Entity(Kind.CONTACT,5),2,
                List.of(new Assignment(1,null),new Assignment(2,3L)),null),false);
        var firm=new Entry(2,1,new Participation(new Entity(Kind.ORGANIZATION,5),1,List.of(),null),false);
        var contact=new CasePartyDto(1,3,5L,null,1,"Defendant","defendant","opposing",true,null,null,null,
                "contact","Morgan Reeves, MD","","",List.of(),List.of());
        var org=new CasePartyDto(2,3,null,5L,0,null,null,null,false,null,null,null,
                "organization","Harbor Health","","",List.of(),List.of());
        return new ParticipantGroups(catalog,List.of(person,firm),List.of(contact,org),List.of(),List.of());
    }

    @Test void multipleSectionsOneParticipantAndRolelessOrganization() {
        var data=fixture();
        View view=data.project(Group.AFFILIATION,"",null,null,null,false);
        assertEquals(2,view.total(),"Typed identities remain distinct even with the same directory id");
        assertEquals(5,view.sections().size(),"Empty sections are retained");
        var opposing=view.sections().get(new Key("side:opposing","Opposing")).get(0);
        var neutral=view.sections().get(new Key("side:neutral","Neutral")).get(0);
        assertSame(opposing.person(),neutral.person());
        assertEquals("Defendant",opposing.badges().get(0).role().label());
        assertEquals("Treating Provider",neutral.badges().get(0).role().label());
        assertEquals(2,data.project(Group.ENTITY,"",null,null,CONTACT,false).sections().get(CONTACT).get(0).badges().size());
        assertEquals(1,data.project(Group.ROLE,"",null,null,null,false).sections().get(NONE).size());
    }

    @Test void combinedFiltersMustMatchTheSameRole() {
        var data=fixture();
        Key defendant=new Key("role:defendant","Defendant");
        assertEquals(0,data.project(Group.ROLE,"reeves",defendant,new Key("side:neutral","Neutral"),CONTACT,false).total());
        assertEquals(1,data.project(Group.ROLE,"REEVES",defendant,new Key("side:opposing","Opposing"),CONTACT,false).total());
    }

    @Test void renamedDefinitionsKeepOneFilterIdentity() {
        var original=new Key("side:opposing","Opposing");
        var renamed=new Key("side:opposing","Other side");
        assertEquals(1,new HashSet<>(List.of(original,renamed)).size());
        assertEquals(1,fixture().project(Group.AFFILIATION,"",null,renamed,null,false).total());
        assertNotEquals(renamed,new Key("role:opposing","Other side"));
    }
}
