package com.shale.ui.controller;

import com.shale.core.dto.*;
import com.shale.core.service.*;
import com.shale.ui.component.factory.MaterialItemCardFactory;
import com.shale.ui.theme.*;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static com.shale.ui.controller.MaterialInventoryUiTest.*;
import static com.shale.ui.testutil.JavaFxTestSupport.runAndWait;
import static org.junit.jupiter.api.Assertions.*;

class MaterialItemWindowsTest {
    static MaterialRequestSummaryDto request(long id){
        return new MaterialRequestSummaryDto(id,1,3,4,"Medical records",null,"#4575B9",
            id==17?"April treatment records":"Prior treatment",2,"Alex Morgan","#24886B",null,null,null,null,null,
            8,"Example Regional Health Services and Outpatient Rehabilitation Center",null,"EMAIL",
            LocalDateTime.of(2026,4,12,10,0),id==17?"COMPLETED":"CANCELLED",null,null,null,null,new byte[8]);
    }
    private static MaterialItemDetailDto detail(Long requestId){
        return new MaterialItemDetailDto(1843L,null,null,"COPY",null,null,null,null,null,null,
            null,1,3L,requestId,requestId==null?null:request(requestId).title(),5,"Imaging",null,"CD_DVD","Diagnostic imaging CD",
            null,null,null,8,"Example Regional Health Services and Outpatient Rehabilitation Center",null,2,"Alex Morgan",
            LocalDateTime.of(2026,4,23,10,0),null,null,"COMPLETE",1,null,null,"Shelf B",null,null,null,"IN_FIRM_CUSTODY",
            null,null,null,null,null,null,null,null,null,2,null,null,new byte[8]);
    }
    private static <T> T fake(Class<T> type,java.lang.reflect.InvocationHandler handler){
        return type.cast(java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},handler));
    }
    private final AtomicReference<Long> association=new AtomicReference<>(17L);
    private final AtomicReference<MaterialItemServicePort.UpdateMaterialItemCommand> saved=new AtomicReference<>();
    private final CountDownLatch submitted=new CountDownLatch(1);
    private final MaterialItemServicePort api=fake(MaterialItemServicePort.class,(proxy,method,args)->{
        assertFalse(javafx.application.Platform.isFxApplicationThread());
        return switch(method.getName()){
            case "getMaterialItem" -> {assertEquals(1843L,args[1]);yield Optional.of(detail(association.get()));}
            case "search" -> {
                var search=(MaterialItemServicePort.Search)args[2];
                assertEquals(17L,search.request());
                yield List.of(sample(1,17L),sample(3,17L),sample(5,17L));
            }
            case "updateMaterialItem" -> {
                saved.set((MaterialItemServicePort.UpdateMaterialItemCommand)args[0]);submitted.countDown();
                yield detail(18L);
            }
            case "history" -> List.of();
            default -> throw new AssertionError(method);
        };
    });
    private final MaterialRequestServicePort requests=fake(MaterialRequestServicePort.class,(proxy,method,args)->{
        assertFalse(javafx.application.Platform.isFxApplicationThread());
        return switch(method.getName()){
            case "listMaterialRequests" -> List.of(request(17),request(18));
            case "listEffectiveRequestStatuses" -> List.of(new RequestStatusDto(1,1,"COMPLETED","Received","#127652",1,true,false,null));
            case "listEffectiveMaterialTypes" -> List.of(new MaterialTypeDto(5,null,null,"Imaging",null,"#24886B",1));
            default -> throw new AssertionError(method);
        };
    });
    private CaseMaterialItemsTabController setup(){
        var ui=new CaseMaterialItemsTabController(api,requests,null,null,null,3,1,2,false);
        ui.buildView();new Scene(ui.root);
        ui.users=List.of(new com.shale.ui.services.CaseTaskService.AssignableUserOption(2,"Alex Morgan","#24886B"));
        ui.afterReceipt=()->{};
        return ui;
    }
    private static Stage launch(String title,Runnable action)throws Exception{
        var populated=new CountDownLatch(1);
        Stage stage=runAndWait(()->{
            action.run();
            var s=Window.getWindows().stream().filter(w->w instanceof Stage st&&title.equals(st.getTitle()))
                .map(Stage.class::cast).findFirst().orElseThrow();
            assertTrue(s.isShowing());
            var loading=s.getScene().lookup(".progress-indicator");
            assertNotNull(loading);
            var body=(VBox)loading.getParent();
            body.getChildren().addListener((javafx.beans.InvalidationListener)o->{
                if(!body.getChildren().isEmpty()&&!body.getChildren().contains(loading))populated.countDown();
            });
            return s;
        });
        assertTrue(populated.await(8,TimeUnit.SECONDS),title);
        return stage;
    }
    private static void preview(Scene scene,String name)throws Exception{
        if(!Boolean.getBoolean("materials.previews"))return;
        var themes=new ThemeManager();themes.register(scene);
        for(var theme:Theme.values()){
            themes.setActiveTheme(theme);
            scene.getRoot().applyCss();scene.getRoot().layout();
            write(scene.snapshot(null),name+"-"+theme);
        }
    }
    @Test void batchStatusReadUpdatesRenderedReferences() throws Exception {
        var loaded=new CountDownLatch(1);
        var ui=runAndWait(()->{
            var inventory=setup();
            inventory.rows=List.of(sample(1,17L),sample(3,17L));
            inventory.renderItems();
            assertTrue(inventory.list.lookupAll(".inventory-request").stream().noneMatch(card->has(card,"Received")));
            inventory.referenceStatuses.addListener((o,a,b)->{if(!b.isEmpty())loaded.countDown();});
            inventory.loadReferenceStatuses(inventory.rows);
            return inventory;
        });
        try{
            assertTrue(loaded.await(5,TimeUnit.SECONDS));
            runAndWait(()->{
                assertEquals("#127652",ui.referenceStatuses.get().get(17L).color());
                assertEquals(2,ui.list.lookupAll(".inventory-request").stream()
                    .filter(card->card.lookupAll(".label").stream().anyMatch(node->
                        node instanceof Label number&&number.getGraphic() instanceof Label badge
                            &&"Received".equals(badge.getText()))).count());
            });
        }finally{runAndWait(ui::dispose);}
    }

    @Test void variantsKeepManagementActionsOutOfEmbeddedCards(){
        runAndWait(()->{
            var factory=new MaterialItemCardFactory(null,null,null);
            var item=sample(1,17L);
            var footer=new VBox();
            var full=factory.create(item,MaterialItemCardFactory.Variant.FULL,footer,null,null);
            assertTrue(full.getChildren().contains(footer));
            var compact=factory.create(item,MaterialItemCardFactory.Variant.COMPACT,null,17L,()->{});
            assertTrue(compact.lookupAll(".button").isEmpty());
            assertFalse(has(compact,"Request #17"));
            assertTrue(has(compact,"View details"));
            assertTrue(has(factory.create(item,MaterialItemCardFactory.Variant.COMPACT,null,null,null),"Request #17"));
            assertTrue(has(factory.create(item,MaterialItemCardFactory.Variant.COMPACT,null,18L,null),"Request #17"));
            assertTrue(has(factory.create(item,MaterialItemCardFactory.Variant.SELECTABLE,null,18L,null),"Request #17"));
            var selection=factory.create(item,MaterialItemCardFactory.Variant.SELECTABLE,null,17L,null);
            assertTrue(has(selection,"Already linked"));
            assertTrue(selection.lookupAll(".button").isEmpty());
        });
    }

    @Test void leavingCaseDisposesParentAndChildAndRejectsAnotherOpen(){
        runAndWait(()->{
            var ui=setup();
            var linked=ui.open("Linked Materials");
            linked.show();
            var child=ui.open("Material details",linked.stage);
            child.show();
            assertNull(ui.open("Material details",linked.stage));
            ui.dispose();
            assertFalse(child.stage.isShowing());
            assertFalse(linked.stage.isShowing());
            assertNull(ui.open("Linked Materials"));
        });
    }

    @Test void editFromFullCardShowsAndChangesAssociation()throws Exception{
        var ui=runAndWait(this::setup);
        try{
            var edit=launch("Edit Material",()->button(ui.itemCard(sample(1,17L)),"Edit").fire());
            runAndWait(()->{
                var scene=edit.getScene();var root=scene.getRoot();
                assertTrue(has(root.lookup("#associated-request"),request(17).title()));
                assertTrue(button(root,"Change request").isVisible());
                assertNotNull(root.lookup(".organization-card"));
                preview(scene,"edit-linked");
                button(root,"Change request").fire();
                var list=(ListView<?>)root.lookup("#request-options");
                assertEquals(0,list.getSelectionModel().getSelectedIndex());
                assertTrue(button(root,"Save").isDisabled());
                preview(scene,"edit-selector");
                list.getSelectionModel().selectLast();
                button(root,"Use request").fire();
                assertTrue(has(root.lookup("#associated-request"),request(18).title()));
                preview(scene,"edit-changed");
                button(root,"Save").fire();
            });
            assertTrue(submitted.await(5,TimeUnit.SECONDS));
            assertEquals(18L,saved.get().association().requestId());
            assertEquals(5,saved.get().materialTypeId());
            assertEquals(8,saved.get().sourceOrganizationId());
            assertArrayEquals(new byte[8],saved.get().expectedRowVer());
        }finally{runAndWait(ui::dispose);}
    }
    @Test void unlinkedEditAndPartyFallback()throws Exception{
        association.set(null);
        var ui=runAndWait(this::setup);
        try{
            var edit=launch("Edit Material",()->button(ui.itemCard(sample(1,null)),"Edit").fire());
            runAndWait(()->{
                assertTrue(has(edit.getScene().getRoot(),"No request linked"));
                preview(edit.getScene(),"edit-unlinked");
                var party=ui.new Party(edit,12,null,"Jamie Example",null);
                assertNotNull(party.view.lookup(".contact-card"));
                var manual=ui.new Party(edit,null,null,null,"Records desk");
                assertTrue(manual.manual.isVisible());
                assertEquals("Records desk",manual.text());
                button(edit.getScene().getRoot(),"Link request").fire();
                var list=(ListView<?>)edit.getScene().lookup("#request-options");
                list.getSelectionModel().selectFirst();
                button(edit.getScene().getRoot(),"Use request").fire();
                assertTrue(has(edit.getScene().getRoot(),"April treatment records"));
                button(edit.getScene().getRoot(),"Unlink request").fire();
                assertTrue(has(edit.getScene().getRoot(),"No request linked"));
            });
        }finally{runAndWait(ui::dispose);}
    }
    @Test void requestOwnsLinkedListWhichOwnsDetails()throws Exception{
        var ui=runAndWait(this::setup);
        var parent=runAndWait(()->{
            var s=new Stage();s.setScene(new Scene(new VBox(),500,320));s.show();return s;
        });
        try{
            Stage linked=launch("Linked Materials",()->{
                var r=new CaseMaterialRequestsTabController();r.integrate(ui);r.counts=Map.of(17L,3);
                var action=button(r.inventoryActions(request(17),parent),"View Materials (3)");
                action.fire();action.fire();
            });
            runAndWait(()->{
                assertSame(parent,linked.getOwner());
                assertEquals(1,Window.getWindows().stream().filter(w->w instanceof Stage s&&s.getOwner()==parent).count());
                assertEquals(3,linked.getScene().getRoot().lookupAll(".material-item-card").size());
                preview(linked.getScene(),"linked");
            });
            Stage detail=launch("Material details",()->linked.getScene().getRoot().lookupAll(".material-item-card")
                .stream().filter(c->has(c,"MAT-001843")).findFirst().orElseThrow().fireEvent(key(javafx.scene.input.KeyCode.ENTER)));
            runAndWait(()->{
                assertSame(linked,detail.getOwner());
                assertTrue(has(detail.getScene().getRoot(),"Diagnostic imaging CD"));
                preview(detail.getScene(),"linked-detail");
                detail.close();assertTrue(linked.isShowing());
                linked.close();assertTrue(parent.isShowing());
            });
        }finally{runAndWait(()->{ui.dispose();parent.close();});}
    }
}
