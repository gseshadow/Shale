package com.shale.ui.component.dialog;

import com.shale.contracts.*;

import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.shale.core.dto.*;
import com.shale.contracts.CaseRecords;

class CaseTeamEditorStateTest {
    private static CaseRecords.UserRow user(int id,String name){return new CaseRecords.UserRow(id,name,null);}
    private static CaseTeamRoleDefinitionDto def(int id,String key,String name,int order,boolean active,boolean deleted){return new CaseTeamRoleDefinitionDto(id,null,key,null,name,null,"#336699",order,active,deleted,key!=null,false,null,null,null,null,null,null,null);}
    private static CaseTeamMemberRoleDto assigned(long id,CaseTeamRoleDefinitionDto d){return new CaseTeamMemberRoleDto(id,d.id(),d.systemKey(),d.name(),d.active(),d.deleted(),false,null,null,new byte[]{1});}
    private static CaseTeamMembershipDto member(long id,CaseRecords.UserRow u,CaseTeamMemberRoleDto...roles){return new CaseTeamMembershipDto(id,90,u.id(),u.displayName(),null,false,new byte[]{1},List.of(roles));}

    @Test void eligibleUsersAppearSortedBeforeTypingAndFilterByNameOrInitials(){var zoe=user(3,"Zoe Young");var amy=user(1,"Amy Jaramillo");var brian=user(2,"Brian Downing");var s=new CaseTeamEditorState(List.of(zoe,brian,amy),List.of(member(7,amy)),List.of());assertEquals(List.of(brian,zoe),s.search(""),"empty search must browse all eligible users in display-name order");assertEquals(List.of(brian),s.search("down"),"typing must filter the visible candidates by display name");assertEquals(List.of(brian),s.search("bd"),"initials must identify the same stable user candidate");assertTrue(s.search("missing").isEmpty(),"unmatched filters must support the visible filtered-empty state");}
    @Test void searchSelectionStagesRolelessMemberAndExcludesItUntilRemoved(){var amy=user(1,"Amy Jaramillo");var brian=user(2,"Brian Downing");var s=new CaseTeamEditorState(List.of(amy,brian),List.of(member(7,amy)),List.of());assertEquals(List.of(brian),s.search("Brian"));var staged=s.addMember(brian);assertTrue(staged.roleIds().isEmpty(),"new membership must be roleless");assertTrue(s.search("").isEmpty(),"staged members cannot be offered twice");s.removeMember(brian.id());assertEquals(List.of(brian),s.search(""),"removed staged member must immediately return to results");}
    @Test void multipleRolesAreOrderedUniqueAndFinalRemovalPreservesMembership(){var u=user(1,"Amy");var a=def(10,null,"Case Manager",20,true,false);var b=def(11,null,"Assistant",10,true,false);var s=new CaseTeamEditorState(List.of(u),List.of(member(7,u)),List.of(a,b));assertEquals(List.of(b,a),s.availableRoles(1));assertTrue(s.addRole(1,a.id()));assertFalse(s.addRole(1,a.id()),"duplicate role must be rejected");assertTrue(s.addRole(1,b.id()));s.removeRole(1,a.id());s.removeRole(1,b.id());assertEquals(1,s.members().size());assertTrue(s.members().get(0).roleIds().isEmpty());}
    @Test void inactiveHistoricalRoleRemainsVisibleButCannotBeSelected(){var u=user(1,"Amy");var inactive=def(12,null,"Former Role",1,false,false);var role=assigned(4,inactive);var s=new CaseTeamEditorState(List.of(u),List.of(member(7,u,role)),List.of(inactive));assertEquals(Set.of(12),s.members().get(0).roleIds());assertTrue(s.availableRoles(1).isEmpty());s.removeRole(1,12);assertEquals(1,s.members().size());}
    @Test void ordinaryEditingCannotMoveOrRemoveResponsibleAttorney(){var a=user(1,"Current");var b=user(2,"Proposed");var ra=def(4,"responsible_attorney","Responsible Attorney",1,true,false);var s=new CaseTeamEditorState(List.of(a,b),List.of(member(7,a,assigned(8,ra)),member(9,b)),List.of(ra));assertFalse(s.addRole(2,4),"cancel must leave staged state unchanged");assertEquals(1,s.responsibleAttorney().user().id());s.removeRole(1,4);s.removeMember(1);assertEquals(1,s.responsibleAttorney().user().id());assertEquals(2,s.members().size());assertTrue(s.members().get(0).roleIds().contains(4));}
    @Test void dirtyStateComparesImmutableBaseline(){var u=user(1,"Amy");var s=new CaseTeamEditorState(List.of(u),List.of(),List.of());assertFalse(s.dirty());s.addMember(u);assertTrue(s.dirty());s.removeMember(1);assertFalse(s.dirty());}

    @Test void searchUsesCustomLabelsAndExcludesRenamedResponsibility() {
        var ordinary = def(7,"attorney","Trial Counsel",1,true,false);
        var primary = def(4,"responsible_attorney","Lead Counsel",2,true,false);
        var u = user(1,"Amy");
        var state = new CaseTeamEditorState(List.of(u), List.of(member(7,u)), List.of(primary,ordinary));
        assertEquals(List.of(ordinary), state.availableRoles(1), "Only ordinary roles may be selected");
        assertTrue(CaseTeamEditorState.matchesRole(ordinary," COUN "), "Search ignores case and outer spaces");
        assertFalse(CaseTeamEditorState.matchesRole(ordinary,"attorney"), "Search uses the configured label");
    }

    @Test void historicalPrimaryInheritsRenamedOrdinaryRoleWithoutWriting() {
        var u=user(3,"Fiona");
        var dto=new CaseTeamMembershipDto(7,90,3,"Fiona",11,true,new byte[]{1},List.of());
        var state=new CaseTeamEditorState(List.of(u),List.of(dto),List.of(def(21,"legal_assistant","Support",1,true,false)));
        assertTrue(state.members().get(0).primaryAssistant());
        state.removeRole(3,21);
        state.removeMember(3);
        assertEquals(Set.of(21),state.members().get(0).roleIds(),"The dedicated assignment requires membership and the ordinary role");
        assertFalse(state.dirty(),"Opening a historical case must not prompt a save");
    }

    @Test void dualMembershipRequiresBothOrdinaryRolesAndTheDesignation() {
        var u=user(9,"Taylor");
        var dual=new CaseTeamMembershipDto(7,90,9,"Taylor",null,true,true,new byte[]{1},List.of());
        var state=new CaseTeamEditorState(List.of(u),List.of(dual),List.of(
                def(1,"responsible_attorney","Lead",1,true,false),
                def(2,"attorney","Lawyer",2,true,false),
                def(3,"legal_assistant","Assistant",3,true,false)));
        var only=state.members().getFirst();
        assertSame(only,state.responsibleAttorney());
        assertTrue(only.primaryAssistant());
        assertEquals(Set.of(1,2,3),only.roleIds());
        for(int role:only.roleIds()) assertTrue(state.required(only,role));
    }
}
