package com.shale.ui.controller;

import com.shale.contracts.*;

import com.shale.core.dto.*;
import com.shale.core.service.CaseServicePort;
import com.shale.core.service.PartyAssignments.*;
import com.shale.contracts.CaseRecords;
import com.shale.ui.component.factory.UserCardFactory;
import com.shale.ui.state.AppState;
import com.shale.ui.testutil.JavaFxTestSupport;
import com.shale.ui.theme.*;
import javafx.application.Platform;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import static com.shale.ui.testutil.JavaFxTestSupport.runAndWait;

/** Advisory snapshots. Only synthetic service responses and directory entries are used. */
class ParticipantVisualTest {
    final AppState app=new AppState();
    final ParticipantGroups sample=ParticipantGroupsTest.fixture();
    final List<CaseRecords.UserRow> users=List.of(new CaseRecords.UserRow(1,"Fiona Brooks","#2563EB"),
            new CaseRecords.UserRow(2,"Amy King","#0F766E"));
    final List<CaseTeamMembershipDto> team=List.of(new CaseTeamMembershipDto(1,3,1,"Fiona Brooks",11,true,new byte[]{1},List.of()));
    final List<CaseTeamRoleDefinitionDto> definitions=List.of(def(1,"legal_assistant","Legal Assistant"),
            def(2,"attorney","Attorney"),def(3,"paralegal","Paralegal"));
    static CaseTeamRoleDefinitionDto def(int id,String key,String name) {
        return new CaseTeamRoleDefinitionDto(id,null,key,null,name,null,"#2563EB",id,true,false,true,false,null,null,null,null,null,null,null);
    }
    final List<Change> writes=new ArrayList<>();
    final CaseServicePort service=(CaseServicePort)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{CaseServicePort.class},
        (proxy,method,args)->switch(method.getName()) {
            case "changeParticipant"->{writes.add((Change)args[0]);yield null;}
            case "partyCatalog"->ParticipantGroupsTest.catalog();
            case "participants"->sample.people.stream().map(ParticipantGroups.Person::entry).toList();
            case "listCaseTeamMemberships"->team;
            case "listAssignableTeamRoles"->definitions;
            default->throw new AssertionError("Unexpected call "+method.getName());
        });

    static Object field(Object target,String name) throws Exception {
        var f=target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }
    static void set(Object target,String name,Object value) throws Exception {
        var f=target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target,value);
    }
    static void capture(Parent root,String name,Theme theme) throws Exception {
        for(int width:new int[]{710,465}) {
            root.resize(width,width==710?700:430);
            root.applyCss();
            root.layout();
            var image=root.snapshot(null,null);
            int w=(int)image.getWidth(),h=(int)image.getHeight();
            BufferedImage out=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
            int[] pixels=new int[w*h];
            image.getPixelReader().getPixels(0,0,w,h,javafx.scene.image.PixelFormat.getIntArgbInstance(),pixels,0,w);
            out.setRGB(0,0,w,h,pixels,0,w);
            Path folder=Path.of("target","participant-previews");
            Files.createDirectories(folder);
            ImageIO.write(out,"png",folder.resolve(theme+"-"+name+"-"+width+".png").toFile());
        }
    }
    static Group unmanaged(Parent root) {
        root.setManaged(false);
        return new Group(root);
    }
    static void standalone(Parent root,String label,Theme theme) throws Exception {
        Scene scene=new Scene(unmanaged(root));
        ThemeManager.application().register(scene);
        try {capture(root,label,theme);} finally {ThemeManager.application().unregister(scene);}
    }
    @Test void syntheticParticipants() throws Exception {
        JavaFxTestSupport.ensureToolkitStarted();
        app.setShaleClientId(7);app.setUserId(9);app.setAdmin(true);
        for(Theme theme:List.of(Theme.LIGHT,Theme.DARK)) {
            runAndWait(()->{Platform.setImplicitExit(false);ThemeManager.application().setActiveTheme(theme);});
            for(int index=-1;index<2;index++) {
                CasePartyDto selected=index<0?null:sample.people.get(index).party();
                var editor=runAndWait(()->new ParticipantEditor(null,app,3,service,t->users,null,null,null,Runnable::run,null,selected,null,()->{}));
                if(index<0) Thread.sleep(550);
                runAndWait(()->{
                    Stage stage=(Stage)field(editor,"stage");
                    Parent root=stage.getScene().getRoot();
                    try {
                        if(selected==null) {
                            capture(root,"search",theme);
                            org.junit.jupiter.api.Assertions.assertNotNull(((TextField)field(editor,"search")).getAccessibleText());
                            org.junit.jupiter.api.Assertions.assertTrue(root.lookupAll(".button").stream()
                                    .anyMatch(node->node instanceof Button b && b.isCancelButton() && "Cancel".equals(b.getText())));
                            VBox results=(VBox)field(editor,"results");
                            ((Button)((VBox)results.getChildren().get(0)).getChildren().get(1)).fire();
                            capture(root,"internal",theme);
                            var picker=(ComboBox<?>)((VBox)field(editor,"body")).getChildren().stream().filter(n->n instanceof ComboBox).findFirst().orElseThrow();
                            if(picker!=null) {
                                picker.requestFocus();
                                picker.show();
                                for(var window:List.copyOf(Window.getWindows())) if(window instanceof PopupWindow && window.isShowing()){
                                    var popup=window.getScene().getRoot();
                                    popup.applyCss();popup.layout();capture(popup,"selector",theme);
                                }
                                picker.hide();
                            }
                        } else {
                            capture(root,selected.getContactId()!=null?"contact":"organization",theme);
                            if(selected.getContactId()!=null) {
                                writes.clear();
                                var body=(VBox)field(editor,"body");
                                var remove=body.getChildren().stream().filter(FlowPane.class::isInstance)
                                        .map(FlowPane.class::cast).flatMap(row->row.getChildren().stream())
                                        .filter(Button.class::isInstance).map(Button.class::cast)
                                        .filter(button->"Remove role".equals(button.getText())).findFirst().orElseThrow();
                                remove.fire();
                                org.junit.jupiter.api.Assertions.assertTrue(writes.isEmpty(),"Role removal must stay staged");
                                var save=(Button)field(editor,"save");
                                org.junit.jupiter.api.Assertions.assertTrue(save.isFocusTraversable());
                                save.fire();
                                org.junit.jupiter.api.Assertions.assertEquals(1,writes.size());
                                var change=writes.get(0);
                                org.junit.jupiter.api.Assertions.assertEquals(Operation.EDIT,change.operation());
                                org.junit.jupiter.api.Assertions.assertEquals(1,change.expectedVersion());
                                org.junit.jupiter.api.Assertions.assertEquals(List.of(new Assignment(2,3L)),change.value().roles());
                            }
                        }
                    } finally {stage.hide();}
                });
            }
            for(boolean role:List.of(true,false)) {
                runAndWait(()->{PartyCatalogEditor.open(null,service,7,9,role,Runnable::run,()->{});});
                runAndWait(()->{
                    Stage admin=(Stage)Window.getWindows().stream().filter(w->w instanceof Stage).findFirst().orElseThrow();
                    try {
                        Parent root=admin.getScene().getRoot();
                        ((ListView<?>)root.lookup(".list-view")).getSelectionModel().selectFirst();
                        capture(root,role?"roles":"affiliations",theme);
                    } finally {admin.hide();}
                });
            }
            runAndWait(()->{
                var controller=new CaseController();
                set(controller,"teamFlow",new FlowPane(6,6));
                set(controller,"userCardFactory",new UserCardFactory(i->{}));
                var method=CaseController.class.getDeclaredMethod("renderAuthoritativeTeam",List.class);
                method.setAccessible(true);
                method.invoke(controller,team);
                VBox practice=new VBox(10,new Label("Practice & Team"),(Node)field(controller,"teamFlow"));
                practice.getStyleClass().addAll("party-window-root","participant-surface");
                standalone(practice,"overview",theme);
                var card=CaseController.class.getDeclaredMethod("createPartyEntityCard",CasePartyDto.class,double.class,
                        Class.forName("com.shale.ui.controller.CaseController$PartyRenderMode"));
                card.setAccessible(true);
                Object mode=Arrays.stream(card.getParameterTypes()[2].getEnumConstants()).filter(m->m.toString().equals("READ_ONLY_MINI")).findFirst().orElseThrow();
                for(boolean history:List.of(false,true)) {
                    var entries=sample.people.stream().map(p->new Entry(p.entry().id(),1,p.entry().value(),history)).toList();
                    var data=new ParticipantGroups(ParticipantGroupsTest.catalog(),entries,sample.people.stream().map(ParticipantGroups.Person::party).toList(),team,definitions);
                    var pane=new ParticipantsPane(data,p->{
                        if(p.member()!=null)return new UserCardFactory(i->{}).create(new UserCardFactory.UserCardModel(1,p.name(),"#2563EB",null),UserCardFactory.Variant.MINI);
                        try {return (Node)card.invoke(controller,p.party(),260.0,mode);}catch(Exception e){throw new RuntimeException(e);}
                    },p->{},p->{},p->{},k->{});
                    if(history)((CheckBox)field(pane,"removed")).fire();
                    ScrollPane scroll=new ScrollPane(pane);
                    scroll.setFitToWidth(true);
                    standalone(scroll,history?"history":"parties",theme);
                }
            });
        }
    }
}
