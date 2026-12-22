package com.shale.ui.controller;

import com.shale.core.dto.MaterialItemSummaryDto;
import com.shale.core.service.MaterialItemServicePort.Location;
import com.shale.ui.testutil.JavaFxTestSupport;
import com.shale.ui.theme.Theme;
import com.shale.ui.theme.ThemeManager;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import java.nio.file.*;
import static com.shale.ui.controller.CaseMaterialItemsTabController.*;
import static org.junit.jupiter.api.Assertions.*;

class MaterialInventoryUiTest {
    static javafx.scene.input.KeyEvent key(javafx.scene.input.KeyCode code){
        return new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED,"","",code,false,false,false,false);
    }
    static Button button(javafx.scene.Node node,String name){
        return node.lookupAll(".button").stream().filter(Button.class::isInstance).map(Button.class::cast)
            .filter(b->name.equals(b.getText())).findFirst().orElseThrow();
    }
    static boolean has(javafx.scene.Node node,String text){
        return node.lookupAll(".label").stream().anyMatch(l->l instanceof Label label&&label.getText()!=null&&label.getText().contains(text));
    }
    static MaterialItemSummaryDto sample(int n,Long request){
        var m=example(n);
        var card=new MaterialItemSummaryDto.Card(n==1?"#24886B":"#4575B9","Example Regional Health Services and Outpatient Rehabilitation Center",
            "Records room","Shelf B",null,null,request==null?null:request==17?"April treatment records":"Prior treatment",null,"#24886B",5,null,8);
        return new MaterialItemSummaryDto(m.id(),m.publicId(),1,3,request,n==1?5:4,n==1?"Imaging":"Medical records",null,
            m.format(),n==3?"Expert review packet with supplemental laboratory reports and specialist correspondence":m.name(),
            2,"Alex Morgan",m.receivedAt(),"COMPLETE",1,null,null,m.custodyStatus(),null,new byte[8],card);
    }
    static MaterialItemSummaryDto example(int index){
        String[] names={"Medical records • April visit.pdf","Diagnostic imaging CD","Original records — archive box",
            "Expert review packet","Signed records","Returned imaging films","Long specimen description ".repeat(16)};
        String[] states={"IN_FIRM_CUSTODY","IN_FIRM_CUSTODY","IN_FIRM_CUSTODY","WITH_REVIEWER","CHECKED_OUT","RETURNED","UNKNOWN"};
        String[] formats={"ELECTRONIC_FILE","CD_DVD","PAPER","PAPER","PAPER","CD_DVD","OTHER"};
        int n=index%7;
        var card=new MaterialItemSummaryDto.Card("#4575B9","Example Clinic",n==0?"Digital archive":"Records room",
            n==0?"Case folder":n==6?"Long shelf name ".repeat(12):"Shelf B",n==3?"Dr. Sample":n==4?"Jordan Lee":null,
            n==4?LocalDate.of(2020,1,1):null,n==0?"April records":null,n==6?"First set of records.\nImaging notes and supporting correspondence.\nSupplemental index and visit summaries.\nReview the enclosed archive for the original reports.":"Intake copy","#24886B",5,null,8);
        return new MaterialItemSummaryDto(1842+index,new UUID(0,index),1,3,null,4,"Medical records",null,
            formats[n],names[n],2,"Alex Morgan",LocalDateTime.of(2026,4,23,10,0),"COMPLETE",1,null,null,states[n],null,new byte[8],card);
    }

    @Test void filtersCombineAndInactiveLocationsAreExcluded(){
        assertTrue(matches(example(0),"mat-001842","IN_FIRM_CUSTODY",4,"DIGITAL",5));
        assertFalse(matches(example(0),"clinic",null,null,"PHYSICAL",null));
        assertTrue(matches(example(1),"imaging",null,null,"PHYSICAL",null));
        assertFalse(available(new Location(1,"Old",null,null,"BOTH",0,false,null),"PAPER"));
        assertFalse(available(new Location(1,"Shelf",null,null,"PHYSICAL",0,true,null),"ELECTRONIC_FILE"));
    }
    @Test void staleCallbacksAndInvalidCustodyActionsAreExcluded(){
        assertFalse(MaterialWindows.current(true,1,1));
        assertFalse(MaterialWindows.current(false,2,1));
        assertTrue(actions("WITH_REVIEWER").contains("Receive back"));
        assertEquals(List.of("Correct custody"),actions("DESTROYED"));
        assertTrue(actions("IN_FIRM_CUSTODY").contains("Check out"));
    }
    @Test void addAnotherClearsItemDetailsAndRestoresQuantity(){
        JavaFxTestSupport.runAndWait(()->{
            var title=value("Example");var quantity=value(3);var pages=value(40);var files=value(2);
            var description=notes("Example");var request=new ComboBox<String>();request.setValue("Old request");
            var copy=new ComboBox<String>();copy.setValue("ORIGINAL");
            clearItemFields(title,description,value("Box"),value("Good"),pages,files,quantity,request.valueProperty(),new ComboBox<>(),
                new DatePicker(),new DatePicker(),new ComboBox<>(),copy);
            assertEquals("",title.getText());assertEquals("",description.getText());assertEquals("1",quantity.getText());
            assertEquals("",pages.getText());assertEquals("",files.getText());assertNull(request.getValue());
            assertEquals("UNKNOWN",copy.getValue());
        });
    }
    @Test void renderSyntheticCasesInBothThemes(){
        JavaFxTestSupport.runAndWait(()->{
            var ui=new CaseMaterialItemsTabController(null,null,null,null,null,3,1,2,false);
            try{
                ui.buildView();ui.renderItems();
                assertEquals("0 materials",ui.count.getText());
                ui.rows=java.util.stream.IntStream.range(0,36).mapToObj(MaterialInventoryUiTest::example).toList();
                ui.renderItems();
                assertEquals(12,ui.list.getChildren().size());
                ui.page(1);assertEquals("13–24 of 36",ui.count.getText());
                ui.page(-1);
                var scene=new Scene(ui.root,640,840);
                var themes=new ThemeManager();themes.register(scene);
                for(var theme:Theme.values()){
                    themes.setActiveTheme(theme);ui.root.applyCss();ui.root.layout();
                    assertTrue(ui.root.lookupAll(".button").stream().noneMatch(n->n instanceof Button b&&"Delete".equals(b.getText())));
                    if(Boolean.getBoolean("materials.previews"))write(scene.snapshot(null),"integrated-"+theme.name());
                }
                assertEquals("Checked out · Alex",ui.snapshot("{\"CustodyStatus\":\"CHECKED_OUT\",\"HolderText\":\"Alex\"}"));
            }finally{ui.dispose();}
        });
    }
    @Test void fulfillmentUsesOnlyActiveCanonicalKeys(){
        var choices=outcomes(List.of(
            new com.shale.core.dto.RequestStatusDto(1,7,null,"FULLY_RECEIVED",1,true,false),
            new com.shale.core.dto.RequestStatusDto(2,7,"fully_received","Complete",2,false,false),
            new com.shale.core.dto.RequestStatusDto(3,7,"partially_received","Custom label",3,true,false)));
        assertEquals(List.of("UNCHANGED","PARTIAL"),choices.stream().map(Enum::name).toList());
    }

    @Test void linkedPagesRetainRequestAndCaseScope(){
        JavaFxTestSupport.runAndWait(()->{
            var type=com.shale.core.service.MaterialItemServicePort.class;
            var api=type.cast(java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},
                (proxy,method,args)->{
                    assertEquals("search",method.getName());
                    assertEquals(3L,args[0]);assertEquals(1,args[1]);
                    var f=(com.shale.core.service.MaterialItemServicePort.Search)args[2];
                    assertEquals(17L,f.request());
                    if(f.offset()==0)return Collections.nCopies(100,example(1));
                    assertEquals(100,f.offset());return List.of(example(0));
                }));
            var ui=new CaseMaterialItemsTabController(api,null,null,null,null,3,1,2,false);
            try{assertEquals(101,ui.linkedItems(17).size());}finally{ui.dispose();}
        });
    }

    @Test void linkedRequestOffersReceiptAndNavigationInBothThemes(){
        JavaFxTestSupport.runAndWait(()->{
            var requests=new CaseMaterialRequestsTabController();
            var ui=new CaseMaterialItemsTabController(null,null,requests,null,null,3,1,2,false);
            try{
                var request=new com.shale.core.dto.MaterialRequestSummaryDto(17,1,3,4,"Medical records",null,"#4575B9",
                    "April treatment records",2,"Alex Morgan","#24886B",null,null,null,null,null,null,null,
                    "Example Clinic","EMAIL",LocalDateTime.of(2026,4,12,10,0),"REQUESTED",null,null,null,null,new byte[8]);
                requests.integrate(ui);
                requests.counts=Map.of(17L,2);
                var panel=(VBox)requests.view();
                requests.render(new CaseMaterialRequestsTabController.RequestListData(List.of(request),List.of(),List.of(),List.of()));
                var scene=new Scene(panel,710,460);
                var state=new ThemeManager();state.register(scene);
                ui.buildView();new Scene(ui.root);ui.requestRows=List.of(request);
                ui.effectiveStatuses=List.of(
                    new com.shale.core.dto.RequestStatusDto(30,1,"partially_received","In progress",1,true,false),
                    new com.shale.core.dto.RequestStatusDto(31,1,"fully_received","Done",2,true,false));
                ui.users=List.of(new com.shale.ui.services.CaseTaskService.AssignableUserOption(2,"Alex Morgan","#24886B"));
                var closed=new com.shale.core.dto.MaterialRequestSummaryDto(18,1,3,99,"Other",null,null,
                    "Prior treatment",2,"Alex Morgan",null,null,null,null,null,null,null,null,
                    "Example Hospital","EMAIL",LocalDateTime.of(2026,3,1,10,0),"CANCELLED",null,null,null,null,new byte[8]);
                ui.requestRows=List.of(request,closed);
                var types=List.of(new com.shale.core.dto.MaterialTypeDto(4,null,null,"Medical records",null,"#4575B9",0),
                    new com.shale.core.dto.MaterialTypeDto(5,null,null,"Imaging",null,"#24886B",1));
                var form=ui.receiptForm(ui.new Sheet("Add Material"),null,types,request);
                var item=new com.shale.core.dto.MaterialItemDetailDto(
                    1843L,null,null,null,null,null,null,null,null,null,
                    null,1,3L,17L,request.title(),5,"Imaging",null,"CD_DVD","Diagnostic imaging CD",
                    null,null,null,null,null,"Example Clinic",2,null,null,null,
                    null,"COMPLETE",1,null,null,null,null,null,null,"RETURNED",
                    null,null,null,null,null,null,null,null,null,2,
                    null,null,new byte[8]);
                var edit=ui.receiptForm(ui.new Sheet("Edit Material"),item,types,null);
                var picker=ui.new Sheet("Link existing material");
                ui.existingForm(picker,MaterialItemWindowsTest.request(17),List.of(sample(1,18L),sample(5,17L),sample(3,null)));
                var inventory=(ListView<?>)picker.body.lookup("#existing-materials");
                var link=(Button)picker.footer.getChildren().getFirst();
                assertTrue(link.isDisabled());
                inventory.getSelectionModel().select(1);
                assertNull(inventory.getSelectionModel().getSelectedItem());
                inventory.getSelectionModel().select(0);
                assertFalse(link.isDisabled());
                var loading=ui.new Sheet("Add Material");
                loading.loading("Loading material and request choices...");
                for(var sheet:List.of(edit,picker,loading))state.register(sheet.stage.getScene());
                assertTrue(has(edit.body.lookup("#associated-request"),request.title()));
                assertEquals(types.get(1),((ComboBox<?>)edit.body.lookup("#receipt-type")).getValue());
                assertTrue(CaseMaterialRequestsTabController.eligible(closed));
                var receiptScene=form.stage.getScene();
                state.register(receiptScene);
                for(var theme:Theme.values()){
                    state.setActiveTheme(theme);panel.applyCss();panel.layout();
                    receiptScene.getRoot().applyCss();receiptScene.getRoot().layout();
                    picker.stage.getScene().getRoot().applyCss();
                    picker.stage.getScene().getRoot().layout();
                    inventory.requestLayout();
                    picker.stage.getScene().getRoot().layout();
                    if(Boolean.getBoolean("materials.previews")){
                        write(scene.snapshot(null),"requests-"+theme);
                        write(edit.stage.getScene().snapshot(null),"edit-"+theme);
                        write(picker.stage.getScene().snapshot(null),"picker-"+theme);
                        write(loading.stage.getScene().snapshot(null),"loading-"+theme);
                        write(receiptScene.snapshot(null),"receipt-"+theme);
                    }
                }
                inventory.fireEvent(key(javafx.scene.input.KeyCode.DOWN));
                assertEquals(2,inventory.getSelectionModel().getSelectedIndex());
                inventory.getSelectionModel().clearSelection();
                assertTrue(link.isDisabled());
                inventory.getSelectionModel().select(0);inventory.scrollTo(0);
                assertEquals(request.title(),((TextField)form.body.lookup("#receipt-title")).getText());
                assertEquals("Example Clinic",((TextField)form.body.lookup("#receipt-source")).getText());
                assertEquals(LocalDate.now(),((DatePicker)form.body.lookup("#receipt-date")).getValue());
                var choice=(ComboBox<?>)form.pinned.lookup("#receipt-fulfillment");
                assertEquals("UNCHANGED",choice.getValue().toString());
                choice.getSelectionModel().selectLast();
                assertTrue(form.footer.getChildren().get(1).isDisabled());
                var selector=(ListView<?>)form.body.lookup("#request-options");
                var kind=(ComboBox<?>)form.body.lookup("#receipt-type");
                button(form.body,"Change request").fire();
                assertEquals(request,selector.getSelectionModel().getSelectedItem());
                assertFalse(kind.isDisabled());
                kind.getSelectionModel().selectLast();
                selector.getSelectionModel().selectLast();
                button(form.body,"Use request").fire();
                assertTrue(has(form.body.lookup("#associated-request"),closed.title()));
                assertEquals(types.get(1),kind.getValue());
                assertTrue(choice.isDisabled());
                assertEquals("UNCHANGED",choice.getValue().toString());
                button(form.body,"Unlink request").fire();
                assertTrue(has(form.body,"No request linked"));
                assertEquals(types.get(1),kind.getValue());
                var inactive=ui.receiptForm(ui.new Sheet("Add Material"),null,types,closed);
                assertFalse(inactive.body.lookup("#receipt-type").isDisabled());
                assertEquals("Save",((Button)inactive.footer.getChildren().getFirst()).getText());
                var bar=requests.inventoryActions(request,null);
                assertEquals("Add / Link to material",((Button)bar.getChildren().getFirst()).getText());
                assertEquals("View Materials (2)",((Button)bar.getChildren().getLast()).getText());
                requests.replaceCounts(Map.of(18L,1));
                assertEquals(1,bar.getChildren().size());
                assertEquals(1,requests.inventoryActions(request,null).getChildren().size());
                var reassigned=requests.inventoryActions(closed,null);
                assertEquals("View Materials (1)",((Button)reassigned.getChildren().getLast()).getText());
            }finally{ui.dispose();}
        });
    }
    @Test void replacementNeedsConsentAndDuplicateIsNeverSubmitted(){
        var m=example(5);
        assertTrue(allowLink(m,17,()->fail("Independent material")));
        var linked=new MaterialItemSummaryDto(m.id(),m.publicId(),1,3,19L,5,"Imaging",null,m.format(),m.name(),
            2,"Alex",m.receivedAt(),"COMPLETE",1,null,null,"RETURNED",null,new byte[8],m.card());
        assertFalse(allowLink(linked,19,()->fail("Duplicate")));
        assertFalse(allowLink(linked,17,()->false));
        assertTrue(allowLink(linked,17,()->true));
    }

    @Test void loadingIsVisibleCancellableAndSingleInstance() throws Exception{
        var entered=new java.util.concurrent.CountDownLatch(1);
        var cancelled=new java.util.concurrent.CountDownLatch(1);
        var callbacks=new java.util.concurrent.atomic.AtomicInteger();
        var ui=JavaFxTestSupport.runAndWait(()->{
            var w=new MaterialWindows(null,1,2);new Scene(w.root);
            var sheet=w.open("Edit Material");
            sheet.start("Loading",callbacks::incrementAndGet,new MaterialWindows.Lookup<>(()->{
                entered.countDown();
                try{new java.util.concurrent.CountDownLatch(1).await();}
                catch(InterruptedException expected){cancelled.countDown();}
                return true;
            },v->callbacks.incrementAndGet()));
            assertTrue(sheet.stage.isShowing());
            assertInstanceOf(ProgressIndicator.class,sheet.body.getChildren().getFirst());
            assertEquals(1,sheet.footer.getChildren().size());
            assertNull(w.open("Edit Material"));
            return w;
        });
        try{
            assertTrue(entered.await(5,java.util.concurrent.TimeUnit.SECONDS));
            JavaFxTestSupport.runAndWait(ui::dispose);
            assertTrue(cancelled.await(5,java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(ui.worker.awaitTermination(5,java.util.concurrent.TimeUnit.SECONDS));
            JavaFxTestSupport.runAndWait(()->assertEquals(0,callbacks.get()));
        }finally{JavaFxTestSupport.runAndWait(ui::dispose);}
    }

    @Test void logoutClosesLoadingStageAndDiscardsLateResults() throws Exception{
        var state=new com.shale.ui.state.AppState();
        state.setUserId(2);state.setShaleClientId(1);
        var entered=new java.util.concurrent.CountDownLatch(1);
        var hidden=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        var rendered=new java.util.concurrent.atomic.AtomicBoolean();
        var ui=JavaFxTestSupport.runAndWait(()->{
            var w=new MaterialWindows(null,1,2);new Scene(w.root);
            w.watchSession(state,()->true);
            var sheet=w.open("Material details");
            sheet.stage.addEventHandler(javafx.stage.WindowEvent.WINDOW_HIDDEN,e->hidden.countDown());
            sheet.start("Loading",()->rendered.set(true),new MaterialWindows.Lookup<>(()->{
                entered.countDown();
                try{release.await();}catch(InterruptedException ignored){}
                return true;
            },v->rendered.set(true)));
            return w;
        });
        try{
            assertTrue(entered.await(5,java.util.concurrent.TimeUnit.SECONDS));
            state.clear();
            assertTrue(hidden.await(5,java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(ui.worker.awaitTermination(5,java.util.concurrent.TimeUnit.SECONDS));
            JavaFxTestSupport.runAndWait(()->assertFalse(rendered.get()));
        }finally{release.countDown();JavaFxTestSupport.runAndWait(ui::dispose);}
    }

    @Test void failedLookupRetriesInSameStage() throws Exception{
        var retry=new java.util.concurrent.CountDownLatch(1);
        var ready=new java.util.concurrent.CountDownLatch(1);
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        var ui=JavaFxTestSupport.runAndWait(()->{var w=new MaterialWindows(null,1,2);new Scene(w.root);return w;});
        try{
            var s=JavaFxTestSupport.runAndWait(()->{
                var sheet=ui.open("Add Material");
                sheet.footer.getChildren().addListener((javafx.beans.InvalidationListener)o->{
                    if(sheet.footer.getChildren().stream().anyMatch(n->n instanceof Button b&&b.getText().equals("Retry")))retry.countDown();
                });
                sheet.start("Loading",ready::countDown,new MaterialWindows.Lookup<>(()->{
                    if(calls.incrementAndGet()==1)throw new IllegalStateException();
                    return true;
                },v->{}));
                return sheet;
            });
            assertTrue(retry.await(5,java.util.concurrent.TimeUnit.SECONDS));
            JavaFxTestSupport.runAndWait(()->((Button)s.footer.getChildren().getFirst()).fire());
            assertTrue(ready.await(5,java.util.concurrent.TimeUnit.SECONDS));
            JavaFxTestSupport.runAndWait(()->assertTrue(s.stage.isShowing()));
            assertEquals(2,calls.get());
        }finally{JavaFxTestSupport.runAndWait(ui::dispose);}
    }

    @Test void progressClearsOnSuccessFailureAndDisposal() throws Exception {
        var done=new java.util.concurrent.CountDownLatch(1);
        var failed=new java.util.concurrent.CountDownLatch(1);
        var ref=new java.util.concurrent.atomic.AtomicReference<CaseMaterialItemsTabController>();
        JavaFxTestSupport.runAndWait(()->{
            var ui=new CaseMaterialItemsTabController(null,null,null,null,null,3,1,2,false);
            ref.set(ui);
            ui.message.textProperty().addListener((o,a,b)->{if("Unavailable".equals(b))failed.countDown();});
            ui.load(()->1,value->done.countDown(),"Unavailable","Refreshing materials...");
            assertEquals("Refreshing materials...",ui.message.getText());
        });
        var ui=ref.get();
        try{
            assertTrue(done.await(5,java.util.concurrent.TimeUnit.SECONDS));
            JavaFxTestSupport.runAndWait(()->{
                assertFalse(ui.message.isManaged());
                ui.load(()->{throw new IllegalStateException();},v->fail(),"Unavailable","");
                assertFalse(ui.message.isManaged());
            });
            assertTrue(failed.await(5,java.util.concurrent.TimeUnit.SECONDS));
            JavaFxTestSupport.runAndWait(()->{
                ui.load(()->1,v->fail(),"Unavailable");
                assertTrue(ui.message.isManaged());
                ui.dispose();
                assertFalse(ui.message.isManaged());
            });
        }finally{JavaFxTestSupport.runAndWait(ui::dispose);}
    }

    static List<MaterialItemSummaryDto> inventory(){
        String[] colors={"#148779","#F1B837","#8048CD","#DA4778"};
        String[] types={"Medical records","Imaging","Correspondence","Review packet"};
        String[] states={"CHECKED_OUT","IN_FIRM_CUSTODY","RETURNED","WITH_REVIEWER"};
        var rows=new ArrayList<MaterialItemSummaryDto>();
        for(int k=0;k<4;k++){
            var m=example(k);
            var card=new MaterialItemSummaryDto.Card(colors[k],k==0?"Example Regional Health Services and Outpatient Rehabilitation Center":
                k==1?"Taylor Reed":"Example Clinic",
                "Records room","Secure archive / North wing / Shelf B",k==0?"Jordan Lee":null,
                k==0?LocalDate.of(2027,5,4):null,k==0?"April treatment records":null,"Intake copy","#24886B",5,k==1?9:null,k==1?null:8);
            rows.add(new MaterialItemSummaryDto(m.id(),m.publicId(),1,3,k==0?17L:null,k+4,types[k],null,m.format(),
                m.name(),2,"Alex Morgan",m.receivedAt(),"COMPLETE",1,null,null,states[k],null,new byte[8],card));
        }
        return rows;
    }
    static void render(Scene scene,String kind)throws Exception{
        var themes=new ThemeManager();themes.register(scene);
        for(var theme:Theme.values()){
            themes.setActiveTheme(theme);
            for(int i=0;i<4;i++){scene.getRoot().applyCss();scene.getRoot().layout();}
            if(Boolean.getBoolean("materials.previews"))write(scene.snapshot(null),kind+"-"+theme);
        }
    }
    @Test void fullAndMinimalCardsSupportRequestKeysAndDescriptionToggle(){
        JavaFxTestSupport.runAndWait(()->{
            var ui=new CaseMaterialItemsTabController(null,null,null,null,null,3,1,2,true);
            try{
                var request=new java.util.concurrent.atomic.AtomicLong();
                ui.openRequest=request::set;
                ui.buildView();ui.rows=inventory();ui.renderItems();
                var reference=ui.list.lookup(".inventory-request");
                assertTrue(has(reference,"Request #17"));
                assertTrue(has(reference,"April treatment records"));
                assertFalse(has(reference,"Completed"));
                ui.referenceStatuses.set(Map.of(17L,new com.shale.ui.component.factory.MaterialRequestCardFactory.ReferenceStatus("Completed","#127652")));
                render(new Scene(ui.root,1024,1460),"inventory");
                assertTrue(has(reference,"Completed"));
                var first=ui.rows.get(0);
                var full=new VBox(ui.itemCard(first));
                render(new Scene(full,940,395),"full");
                assertTrue(button(full,"Delete").isVisible());
                assertFalse(button(full,"Show more").isManaged());
                full.lookup(".inventory-request").fireEvent(key(javafx.scene.input.KeyCode.ENTER));
                assertEquals(17,request.get());
                request.set(0);
                reference.fireEvent(key(javafx.scene.input.KeyCode.SPACE));
                assertEquals(17,request.get());
                request.set(0);
                reference.fireEvent(new javafx.scene.input.MouseEvent(javafx.scene.input.MouseEvent.MOUSE_CLICKED,
                    0,0,0,0,javafx.scene.input.MouseButton.PRIMARY,1,false,false,false,false,
                    false,false,false,false,false,true,null));
                assertEquals(17,request.get());
                for(var miniCard:List.of(reference,full.lookup(".organization-card-mini"),ui.list.lookup(".contact-card-mini"))){
                    var region=(javafx.scene.layout.Region)miniCard;
                    assertEquals(javafx.scene.layout.Region.USE_PREF_SIZE,region.getMaxWidth());
                    assertEquals(0,region.getMinWidth());
                }
                var mini=new VBox(ui.itemCard(new MaterialItemSummaryDto(1849,new UUID(0,7),1,3,null,4,
                    "Medical records",null,"PAPER","Intake folder",2,"Alex Morgan",first.receivedAt(),
                    "COMPLETE",1,null,null,"UNKNOWN",null,new byte[8],null)));
                render(new Scene(mini,760,310),"minimal");
                assertFalse(has(mini,"Storage location"));assertFalse(has(mini,"Associated request"));
                var narrow=new VBox(ui.itemCard(first));
                render(new Scene(narrow,425,700),"narrow");
                assertTrue(has(narrow.lookup(".inventory-request"),"Completed"));
                assertTrue(has(narrow,"Rehabilitation Center"));
                var longCard=new VBox(ui.itemCard(example(6)));
                var scene=new Scene(longCard,700,645);
                render(scene,"collapsed");
                button(longCard,"Show more").fire();
                render(scene,"expanded");
                button(longCard,"Show less").fire();
                assertTrue(button(longCard,"Show more").isManaged());
            }finally{ui.dispose();}
        });
    }

    static void write(WritableImage image,String theme)throws Exception{
        int w=(int)image.getWidth(),h=(int)image.getHeight();
        var output=new java.awt.image.BufferedImage(w,h,java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)output.setRGB(x,y,image.getPixelReader().getArgb(x,y));
        javax.imageio.ImageIO.write(output,"png",Path.of("target","materials-"+theme+".png").toFile());
    }
}
