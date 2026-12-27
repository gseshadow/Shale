package com.shale.ui.controller;

import com.shale.contracts.*;

import com.shale.core.dto.*;
import com.shale.core.service.MaterialItemServicePort;
import com.shale.core.service.MaterialItemServicePort.*;
import com.shale.core.service.MaterialRequestServicePort;
import com.shale.core.service.CaseServicePort;
import com.shale.contracts.MaterialWorkspace;
import com.shale.contracts.CaseRecords;
import com.shale.contracts.ContactRecords;
import com.shale.contracts.OrganizationRows;
import com.shale.ui.component.ColorCodedComboBox;
import com.shale.ui.component.UserSelectionField;
import com.shale.ui.component.dialog.AppDialogs;
import com.shale.ui.component.dialog.AssignedUserPickerDialog;
import com.shale.ui.component.factory.ContactCardFactory;
import com.shale.ui.component.factory.OrganizationCardFactory;
import com.shale.ui.component.factory.MaterialRequestCardFactory;
import com.shale.ui.component.factory.MaterialItemCardFactory;
import com.shale.ui.component.factory.UserCardFactory;
import com.shale.ui.component.factory.StatusIndicatorFactory;
import com.shale.ui.controller.support.RequestedFromWorkflowDialog;
import com.shale.ui.state.AppState;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.geometry.Rectangle2D;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import static com.shale.ui.controller.MaterialsUi.*;

import com.shale.ui.util.ActionButtonFactory;
import com.shale.ui.util.ControlStyles;
import com.shale.ui.util.ControlAvailability;
import com.shale.ui.services.CaseTaskService;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;

final class CaseMaterialRequestsTabController {
    private static final Logger LOG=LoggerFactory.getLogger(CaseMaterialRequestsTabController.class); private static final DateTimeFormatter F=DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a");
    private final ExecutorService ex=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"case-material-requests-worker");t.setDaemon(true);return t;}); private final AtomicInteger gen=new AtomicInteger();
    private static final double NEW_REQUEST_WIDTH=560, NEW_REQUEST_HEIGHT=640, NEW_REQUEST_MIN_WIDTH=500, NEW_REQUEST_MIN_HEIGHT=420;
    static final double REQUEST_DETAIL_WIDTH=1080, REQUEST_DETAIL_HEIGHT=700, REQUEST_DETAIL_MIN_WIDTH=900, REQUEST_DETAIL_MIN_HEIGHT=520;
    private static final Insets REQUEST_LIST_INSETS = new Insets(8);
    private MaterialRequestCardFactory requestCardFactory = new MaterialRequestCardFactory(this::openDetail); private MaterialRequestServicePort svc; private CaseServicePort caseService; private CaseTaskService caseTaskService; private AppState state; private CaseRecords caseDao; private ContactRecords contactDao; private OrganizationRows organizationDao; private Supplier<Long> caseId; private Supplier<Window> owner; private VBox root,list; private Label title,status; private TextField search; private CheckBox showDeleted; private Button manageRequestFieldsButton; private RequestListData currentData=new RequestListData(List.of(),List.of(),List.of(),List.of()); private boolean loaded;
    private Consumer<Integer> onOpenContact, onOpenOrganization, onOpenUser; private final AtomicBoolean savingRequest=new AtomicBoolean();
    void init(MaterialRequestServicePort s, AppState a, Supplier<Long> c, Supplier<Window> o){init(s,null,null,a,null,null,null,c,o);} void init(MaterialRequestServicePort s, CaseTaskService tasks, AppState a, Supplier<Long> c, Supplier<Window> o){init(s,tasks,null,a,null,null,null,c,o);} void init(MaterialRequestServicePort s, CaseTaskService tasks, CaseServicePort cases, AppState a, CaseRecords cd, ContactRecords ctd, OrganizationRows od, Supplier<Long> c, Supplier<Window> o){svc=s;caseTaskService=tasks;caseService=cases;state=a;caseDao=cd;contactDao=ctd;organizationDao=od;caseId=c;owner=o; rebuildRequestCardFactory();refreshManagementAction();}
    void setEntityNavigation(Consumer<Integer> contact, Consumer<Integer> organization, Consumer<Integer> user){onOpenContact=contact;onOpenOrganization=organization;onOpenUser=user;rebuildRequestCardFactory();}
    private void rebuildRequestCardFactory(){requestCardFactory=new MaterialRequestCardFactory(this::openDetail,onOpenContact,onOpenOrganization,onOpenUser);}
    Node view(){ if(root!=null)return root; list=new VBox(10); list.setPadding(REQUEST_LIST_INSETS); title=title("Material Requests"); status=muted("Loading material requests…");
        Button newRequestButton=semanticButton(ControlStyles.Purpose.PRIMARY, ControlStyles.Size.STANDARD, "New Request",null);
        newRequestButton.setOnAction(e->openNewRequestWindow());
        VBox requestSection=section(title,newRequestButton,status,list);
        HBox headerContainer=(HBox)requestSection.getChildren().get(0);
        manageRequestFieldsButton=semanticButton(ControlStyles.Purpose.SECONDARY, ControlStyles.Size.SMALL, "Manage Request Fields",null);
        manageRequestFieldsButton.setId("manage-request-fields");
        headerContainer.getChildren().add(manageRequestFieldsButton);
        refreshManagementAction();
        search=new TextField();search.setPromptText("Search requests");search.getStyleClass().add("app-dialog-search-field");showDeleted=new CheckBox("Show deleted");HBox filters=new HBox(10,search,showDeleted);filters.setAlignment(Pos.CENTER_LEFT);HBox.setHgrow(search,Priority.ALWAYS);requestSection.getChildren().add(1,filters);root=new VBox(10,requestSection); root.setPadding(new Insets(8)); root.getStyleClass().add("case-main-surface");search.textProperty().addListener((o,a,b)->render(currentData));showDeleted.selectedProperty().addListener((o,a,b)->refresh());return root; }
    private void openRequestDefinitionManagement(){
        if(state==null||!state.isAdmin()||svc==null)return;
        final long capturedCase=cid(); final int capturedTenant=tenant(); final int capturedGeneration=gen.get();
        new RequestDefinitionManagementLauncher(svc,ex).open(owner.get(),capturedTenant,actor(),result->{
            if(!result.changed())return;
            ex.submit(()->{try{
                svc.listEffectiveMaterialTypes(capturedTenant);
                svc.listEffectiveRequestMethods(capturedTenant);
                svc.listEffectiveRequestStatuses(capturedTenant);
                Platform.runLater(()->{if(cid()==capturedCase&&tenant()==capturedTenant&&gen.get()==capturedGeneration)refresh();});
            }catch(RuntimeException failure){LOG.warn("Request definition refresh failed caseId={}",capturedCase,failure);}});
        });
    }
    private void refreshManagementAction(){
        Long activeCase=caseId==null?null:caseId.get();
        boolean available=state!=null&&state.isAdmin()&&svc!=null&&activeCase!=null&&activeCase>0
                &&state.getShaleClientId()!=null&&state.getShaleClientId()>0&&state.getUserId()!=null&&state.getUserId()>0;
        ControlAvailability.apply(manageRequestFieldsButton,available,e->openRequestDefinitionManagement());
    }
    private CaseMaterialItemsTabController receipts;
    Map<Long,Integer> counts=Map.of();
    void integrate(CaseMaterialItemsTabController controller){
        inventoryOwner=null;receipts=controller;countActions.clear();counts=Map.of();updateDetailActions=null;
    }
    private CaseMaterialItemsTabController inventoryOwner;
    void openLinkedRequest(long id,CaseMaterialItemsTabController owner){
        integrate(owner);
        inventoryOwner=owner;
        openDetail(id);
        refreshCounts();
    }

    private static boolean terminal(String s){return Set.of("CLOSED","CANCELLED","FULLY_RECEIVED").contains(nvl(s,"").toUpperCase(Locale.ROOT));}

    static boolean eligible(MaterialRequestSummaryDto request){
        return !request.deleted();
    }

    FlowPane inventoryActions(MaterialRequestSummaryDto request,Stage editor){
        var bar=new FlowPane(8,6);
        if(receipts==null)return bar;
        if(eligible(request))bar.getChildren().add(MaterialWindows.main("Add / Link to material",()->{
            if(receipts==null)return;
            receipts.receiveFrom(request,editor==null?receipts.owner():editor);
        }));
        var view=MaterialWindows.btn("View Materials",()->{
            if(receipts!=null)receipts.linked(request,editor==null?receipts.owner():editor);
        });
        Runnable update=()->{
            int count=counts.getOrDefault(request.id(),0);
            view.setText("View Materials ("+count+")");
            if(count==0)bar.getChildren().remove(view);
            else if(!bar.getChildren().contains(view))bar.getChildren().add(view);
        };
        update.run();
        if(editor==null)countActions.put(request.id(),update);
        return bar;
    }

    private final Map<Long,Runnable> countActions=new HashMap<>();
    private Runnable updateDetailActions;
    private static MaterialRequestSummaryDto origin(MaterialRequestDetailDto d){
        return new MaterialRequestSummaryDto(d.id(),d.shaleClientId(),d.caseId(),d.materialTypeId(),d.materialTypeName(),
            d.materialTypeSystemKey(),null,d.title(),d.requestedByUserId(),d.requestedByDisplayName(),null,
            d.assignedToUserId(),d.assignedToDisplayName(),null,d.requestedFromContactId(),d.requestedFromContactDisplayName(),
            d.requestedFromOrganizationId(),d.requestedFromOrganizationName(),d.requestedFromText(),d.requestMethod(),
            d.requestedAt(),d.status(),null,d.nextFollowUpAt(),d.followUpIntervalDays(),d.lastFollowUpAt(),d.updatedAt(),
            d.rowVer(),d.description(),d.deleted(),d.requestedRangeStartDate(),d.requestedRangeEndDate(),d.createdByUserId(),d.createdByDisplayName());
    }

    void replaceCounts(Map<Long,Integer> result){
        // The grouped query omits requests whose last material moved away.
        counts=Map.copyOf(result);
        countActions.values().forEach(Runnable::run);
        if(updateDetailActions!=null)updateDetailActions.run();
    }

    private void loadCounts(long id,int tenant,int ticket){
        var controller=receipts;
        if(controller==null)return;
        ex.submit(()->{
            try{
                Map<Long,Integer> result=new HashMap<>();
                for(var count:controller.api.requestCounts(id,tenant))result.put(count.requestId(),count.count());
                Platform.runLater(()->{
                    if(controller!=receipts||!controller.live()||stale(ticket,id))return;
                    replaceCounts(result);
                });
            }catch(RuntimeException unavailable){
                Platform.runLater(()->{
                    if(controller!=receipts||!controller.live()||stale(ticket,id))return;
                    String error="Linked material counts unavailable. Refresh to retry.";
                    if(inventoryOwner==null)show(status,error);
                    else controller.message.setText(error);
                });
            }
        });
    }
    record RequestListData(List<MaterialRequestSummaryDto> requests, List<RequestStatusDto> statuses,List<RequestMethodDto> methods,List<MaterialRequestStatusHistoryDto> statusHistory) {}
    void refreshOpenRequestCounts(CaseMaterialItemsTabController source){
        if(source==inventoryOwner&&updateDetailActions!=null)refreshCounts();
    }
    void refreshCounts(){
        loadCounts(cid(),tenant(),gen.get());
    }
    void load(){ if(!loaded) refresh(); } void refresh(){ if(inventoryOwner!=null){if(inventoryOwner.live())inventoryOwner.refreshItems();return;} long cid=cid(); int tid=tenant(); boolean include=showDeleted!=null&&showDeleted.isSelected(); int g=gen.incrementAndGet(); show(status,"Loading material requests…"); list.getChildren().clear(); runRead("list-material-requests",()->loadRequestListData(cid,tid,include), data->{ if(stale(g,cid)||(showDeleted!=null&&showDeleted.isSelected())!=include)return; loaded=true;currentData=data==null?new RequestListData(List.of(),List.of(),List.of(),List.of()):data;render(currentData);loadCounts(cid,tid,g);}, "Material requests could not be loaded."); }
    private RequestListData loadRequestListData(long cid,int tid,boolean include){List<MaterialRequestSummaryDto> requests=svc.listMaterialRequests(cid,tid,include);List<Long> ids=requests.stream().map(MaterialRequestSummaryDto::id).toList();return new RequestListData(requests,svc.listEffectiveRequestStatuses(tid),svc.listEffectiveRequestMethods(tid),svc.listStatusHistory(cid,ids,tid));}
    void render(RequestListData data){ countActions.clear();List<MaterialRequestSummaryDto> all=data.requests()==null?List.of():data.requests();List<RequestStatusDto> statuses=data.statuses()==null?List.of():data.statuses();List<RequestMethodDto> methods=data.methods()==null?List.of():data.methods();Map<Long,List<MaterialRequestStatusHistoryDto>> histories=(data.statusHistory()==null?List.<MaterialRequestStatusHistoryDto>of():data.statusHistory()).stream().collect(java.util.stream.Collectors.groupingBy(MaterialRequestStatusHistoryDto::materialRequestId,LinkedHashMap::new,java.util.stream.Collectors.toList()));String query=normalizeSearch(search==null?null:search.getText());var sorted=all.stream().filter(r->matchesSearch(r,query,statuses,methods)).sorted(Comparator.comparing((MaterialRequestSummaryDto r)->terminal(r.status())).thenComparing(r->Optional.ofNullable(r.nextFollowUpAt()).orElse(Optional.ofNullable(r.expectedResponseDate()).orElse(LocalDateTime.MAX))).thenComparingLong(MaterialRequestSummaryDto::id)).toList();title.setText("Material Requests ("+sorted.size()+")");list.getChildren().clear();if(sorted.isEmpty())show(status,all.isEmpty()?"No material requests yet.":"No requests match your search");else{hide(status);sorted.forEach(r->{RequestStatusPresentation presentation=resolveRequestStatusPresentation(statuses,r.status());Node requestCard=requestCardFactory.create(r,MaterialRequestCardFactory.Variant.LIST,presentation.name(),presentation.color(),histories.getOrDefault(r.id(),List.of()),statuses);
            var bar=inventoryActions(r,null);
            list.getChildren().add(bar.getChildren().isEmpty()?requestCard:new VBox(5,requestCard,bar));
        });}}
    static String normalizeSearch(String text){return text==null?"":text.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+"," ");}
    static boolean matchesSearch(MaterialRequestSummaryDto r,String query,List<RequestStatusDto> statuses,List<RequestMethodDto> methods){if(query==null||query.isBlank())return true;String status=resolveRequestStatusPresentation(statuses,r.status()).name();String method=methods.stream().filter(m->lookupValueMatches(m.systemKey(),m.name(),r.requestMethod())).map(RequestMethodDto::name).findFirst().orElse(readableStatusLabel(r.requestMethod()));return Stream.of(r.title(),r.requestedFromContactDisplayName(),r.requestedFromOrganizationName(),r.requestedFromText(),r.materialTypeName(),method,status,r.requestedByDisplayName(),r.assignedToDisplayName(),r.description()).filter(Objects::nonNull).map(CaseMaterialRequestsTabController::normalizeSearch).anyMatch(v->v.contains(query));}
    record RequestStatusPresentation(String name,String color) {}
    static RequestStatusPresentation resolveRequestStatusPresentation(List<RequestStatusDto> statuses,String savedStatus){
        RequestStatusDto resolved=statuses==null?null:statuses.stream().filter(Objects::nonNull).filter(s->lookupValueMatches(s.systemKey(),s.name(),savedStatus)).findFirst().orElse(null);
        return resolved==null?new RequestStatusPresentation(readableStatusLabel(savedStatus),null):new RequestStatusPresentation(resolved.name()==null||resolved.name().isBlank()?readableStatusLabel(savedStatus):resolved.name().trim(),resolved.color());
    }
    static String readableStatusLabel(String savedStatus){
        String value=nvl(savedStatus,"Unknown").replace('_',' ').trim().replaceAll("\\s+"," ");
        StringBuilder label=new StringBuilder(value.length());
        for(String word:value.split(" ")){if(label.length()>0)label.append(' ');label.append(word.substring(0,1).toUpperCase(Locale.ROOT)).append(word.substring(1).toLowerCase(Locale.ROOT));}
        return label.toString();
    }
    private void openNewRequestWindow(){ Stage stage=AppDialogs.createModalStage(owner.get(),"New Request"); stage.setResizable(true); VBox body=newRequestBody(stage); VBox root=AppDialogs.createSecondaryWindowShell(stage,"New Request",stage::close,body); root.getStyleClass().add("request-window-shell"); VBox.setVgrow(body,Priority.ALWAYS); root.setPrefSize(NEW_REQUEST_WIDTH,NEW_REQUEST_HEIGHT); root.setMinSize(NEW_REQUEST_MIN_WIDTH,NEW_REQUEST_MIN_HEIGHT); AppDialogs.installSecondaryWindowResizeHandlers(stage,root); Scene scene=new Scene(root); com.shale.ui.theme.ThemeManager.application().register(scene); stage.setScene(scene); stage.setMinWidth(NEW_REQUEST_MIN_WIDTH); stage.setMinHeight(NEW_REQUEST_MIN_HEIGHT); applyNewRequestStageSize(stage,root); stage.showAndWait(); }

    record RequestedFromSelection(String entityType, Long entityId, String label, ContactCardFactory.ContactCardModel contactModel, OrganizationCardFactory.OrganizationCardModel organizationModel) { boolean contact(){return contactModel!=null;} boolean organization(){return organizationModel!=null;} }

    VBox newRequestBody(Stage stage){ TextField titleField=new TextField(); titleField.setPromptText("New Request"); titleField.setAccessibleText("Request title, required"); titleField.setMaxWidth(Double.MAX_VALUE); AtomicReference<RequestedFromSelection> requestedFrom=new AtomicReference<>(); AtomicReference<Runnable> requestedFromValidation=new AtomicReference<>(()->{}); VBox requestedFromDisplay=new VBox(6); Button requestedFromAction=semanticButton(ControlStyles.Purpose.SECONDARY, ControlStyles.Size.STANDARD, "Add",null); Button removeRequestedFrom=semanticButton(ControlStyles.Purpose.GHOST, ControlStyles.Size.SMALL, "Remove",null); removeRequestedFrom.getStyleClass().add("app-dialog-small-action"); ContactCardFactory contactCards=new ContactCardFactory(id->{}); OrganizationCardFactory organizationCards=new OrganizationCardFactory(id->{}); HBox requestedFromActions=new HBox(8,requestedFromAction,removeRequestedFrom); requestedFromActions.setAlignment(Pos.CENTER_LEFT); Runnable renderRequestedFrom=()->{requestedFromDisplay.getChildren().clear(); RequestedFromSelection v=requestedFrom.get(); requestedFromAction.setText(v==null?"Add":"Change"); removeRequestedFrom.setVisible(v!=null); removeRequestedFrom.setManaged(v!=null); if(v!=null){Node card=v.contact()?contactCards.create(v.contactModel(),ContactCardFactory.Variant.MINI):organizationCards.create(v.organizationModel(),OrganizationCardFactory.Variant.MINI); card.getStyleClass().add("requested-from-selected-card"); requestedFromDisplay.getChildren().addAll(card,requestedFromActions);}else requestedFromDisplay.getChildren().add(requestedFromActions);}; requestedFromAction.setOnAction(e->{ RequestedFromSelection selected=showRequestedFromChooser(stage); if(selected!=null){requestedFrom.set(selected); renderRequestedFrom.run(); requestedFromValidation.get().run(); applyNewRequestStageSize(stage,(Region)stage.getScene().getRoot());}}); removeRequestedFrom.setOnAction(e->{requestedFrom.set(null); renderRequestedFrom.run(); requestedFromValidation.get().run(); applyNewRequestStageSize(stage,(Region)stage.getScene().getRoot());}); VBox requestedFromBox=new VBox(6,requestedFromDisplay); renderRequestedFrom.run(); ColorCodedComboBox<MaterialTypeDto> materialType=newLookupSelector(MaterialTypeDto::name,MaterialTypeDto::color,MaterialTypeDto::description); materialType.setPromptText("Select material type"); materialType.setAccessibleText("Material Type, required"); ColorCodedComboBox<RequestMethodDto> requestMethod=newLookupSelector(RequestMethodDto::name,RequestMethodDto::color,item->null); requestMethod.setPromptText("Select request method"); requestMethod.setAccessibleText("Request Method, required"); ColorCodedComboBox<RequestStatusDto> requestStatus=newLookupSelector(RequestStatusDto::name,RequestStatusDto::color,item->null); requestStatus.setPromptText("Select status"); requestStatus.setAccessibleText("Request Status, required"); UserSelectionField<CaseTaskService.AssignableUserOption> requestedBy=newUserSelectionField(stage,true); requestedBy.setAccessibleText("Requested By"); UserSelectionField<CaseTaskService.AssignableUserOption> assignedTo=newUserSelectionField(stage,true); assignedTo.setAccessibleText("Assigned To"); ChoiceBox<String> followUpInterval=new ChoiceBox<>(); configureFollowUpInterval(followUpInterval); DatePicker requestDate=new DatePicker(LocalDate.now()), dueDate=new DatePicker(), requestedRangeStart=new DatePicker(), requestedRangeEnd=new DatePicker(); Label nextFollowUpDisplay=muted("No recurring follow-up scheduled"); followUpInterval.valueProperty().addListener((o,a,b)->nextFollowUpDisplay.setText(calculatedFollowUpText(intervalDays(b),null))); TextArea description=new TextArea(); description.setPromptText("Description"); description.setPrefRowCount(3); description.setMinHeight(72); description.setPrefHeight(88); description.setMaxHeight(96); description.setWrapText(true); description.setMaxWidth(Double.MAX_VALUE); styleRequestControls(titleField,materialType,requestMethod,requestStatus,followUpInterval,requestDate,dueDate,requestedRangeStart,requestedRangeEnd,description); AtomicInteger loading=new AtomicInteger(5); Label formError=muted(""); formError.getStyleClass().addAll("app-dialog-error","request-window-validation"); hide(formError); AtomicBoolean saving=new AtomicBoolean(false); Button save=semanticButton(ControlStyles.Purpose.PRIMARY, ControlStyles.Size.STANDARD, "Save",null); save.setDefaultButton(true); Runnable validate=()->{String err=validateRequest(requestedFrom.get(),titleField,materialType,requestMethod,requestStatus); if(err==null)err=validateRequestedRange(requestedRangeStart.getValue(),requestedRangeEnd.getValue()); updateInvalidStates(titleField,materialType,requestMethod,requestStatus,requestedRangeStart,requestedRangeEnd); boolean disabled=!saveEligible(loading.get(),saving.get(),err); save.setDisable(disabled); save.setDefaultButton(!disabled); if(err!=null&&!saving.get()){formError.setText(err);formError.setVisible(true);formError.setManaged(true);}else hide(formError);}; requestedFromValidation.set(validate); loadNewRequestLookups(materialType,requestMethod,requestStatus,stage,loading,validate); loadNewRequestUsers(requestedBy,assignedTo,stage,loading,validate); titleField.textProperty().addListener((o,a,b)->validate.run()); materialType.valueProperty().addListener((o,a,b)->validate.run()); requestMethod.valueProperty().addListener((o,a,b)->validate.run()); requestStatus.valueProperty().addListener((o,a,b)->validate.run()); requestedRangeStart.valueProperty().addListener((o,a,b)->validate.run()); requestedRangeEnd.valueProperty().addListener((o,a,b)->validate.run()); GridPane fields=grid(); fields.getStyleClass().add("request-window-field-grid"); add(fields,0,"Title:",titleField); add(fields,1,"Requested From *:",requestedFromBox); add(fields,2,"Material Type:",materialType); add(fields,3,"Request Method:",requestMethod); add(fields,4,"Status:",requestStatus); add(fields,5,"Requested By:",requestedBy); add(fields,6,"Assigned To:",assignedTo); add(fields,7,"Request Date:",requestDate); add(fields,8,"Due Date:",dueDate); add(fields,9,"Next Follow-up:",nextFollowUpDisplay); add(fields,10,"Follow-up Interval:",followUpInterval); add(fields,11,"Requested Date Start:",requestedRangeStart); add(fields,12,"Requested Date End:",requestedRangeEnd); add(fields,13,"Description:",description); GridPane.setHgrow(titleField,Priority.ALWAYS); GridPane.setHgrow(requestedFromBox,Priority.ALWAYS); GridPane.setHgrow(materialType,Priority.ALWAYS); GridPane.setHgrow(requestMethod,Priority.ALWAYS); GridPane.setHgrow(requestStatus,Priority.ALWAYS); GridPane.setHgrow(requestedBy,Priority.ALWAYS); GridPane.setHgrow(assignedTo,Priority.ALWAYS); GridPane.setHgrow(followUpInterval,Priority.ALWAYS); GridPane.setHgrow(description,Priority.ALWAYS); Button saveRef=save; save.setOnAction(e->{ if(saveRef.isDisable())return; String err=validateRequest(requestedFrom.get(),titleField,materialType,requestMethod,requestStatus); if(err!=null){formError.setText(err);show(formError,err);return;} RequestedFromSelection rf=requestedFrom.get(); var by=requestedBy.getSelectedUser(); var assignee=assignedTo.getSelectedUser(); MaterialRequestServicePort.CreateMaterialRequestCommand cmd=toCreateCommand(rf,materialType.getValue(),titleField.getText(),description.getText(),requestMethod.getValue(),requestStatus.getValue(),by,assignee,followUpInterval.getValue(),requestDate.getValue(),dueDate.getValue(),requestedRangeStart.getValue(),requestedRangeEnd.getValue()); saveNewRequest(stage,cmd,saving,validate); }); Button cancel=semanticButton(ControlStyles.Purpose.SECONDARY, ControlStyles.Size.STANDARD, "Cancel",e->{ if(confirmDiscardNewRequest(stage))stage.close(); }); HBox footer=new HBox(10,cancel,save); footer.getStyleClass().addAll("app-dialog-actions","request-window-footer"); footer.setAlignment(Pos.CENTER_RIGHT); footer.setMinHeight(Region.USE_PREF_SIZE); VBox formContent=new VBox(18,fields,formError); formContent.getStyleClass().addAll("request-window-form-surface","request-window-section"); formContent.setPadding(new Insets(18,18,0,18)); formContent.setMaxWidth(Double.MAX_VALUE); ScrollPane formScroll=new ScrollPane(formContent); formScroll.getStyleClass().addAll("new-request-form-scroll","request-window-scroll"); formScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER); formScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED); formScroll.setFitToWidth(true); formScroll.setPannable(false); formContent.prefWidthProperty().bind(formScroll.viewportBoundsProperty().map(b->b.getWidth())); VBox.setVgrow(formScroll,Priority.ALWAYS); VBox body=new VBox(12,formScroll,footer); body.getStyleClass().addAll("request-window-root","new-request-window"); body.setPadding(new Insets(0,18,18,18)); body.setMaxWidth(Double.MAX_VALUE); body.setMaxHeight(Double.MAX_VALUE); validate.run(); return body; }
    private static Button semanticButton(ControlStyles.Purpose purpose, ControlStyles.Size size, String text, javafx.event.EventHandler<javafx.event.ActionEvent> handler) { return ActionButtonFactory.semantic(text,handler,purpose,size); }
    private static void styleRequestControls(Control... controls) { for (Control control : controls) ControlStyles.formControl(control); }
    private static void updateInvalidStates(TextField title, ComboBox<?> type, ComboBox<?> method, ComboBox<?> status, DatePicker rangeStart, DatePicker rangeEnd) {
        ControlStyles.setInvalid(title,title.getText()==null||title.getText().trim().isEmpty());
        ControlStyles.setInvalid(type,type.getValue()==null); ControlStyles.setInvalid(method,method.getValue()==null); ControlStyles.setInvalid(status,status.getValue()==null);
        boolean invalidRange=rangeStart.getValue()!=null&&rangeEnd.getValue()!=null&&rangeStart.getValue().isAfter(rangeEnd.getValue());
        ControlStyles.setInvalid(rangeStart,invalidRange); ControlStyles.setInvalid(rangeEnd,invalidRange);
    }
    private String validateRequest(RequestedFromSelection requestedFrom,TextField titleField,ComboBox<MaterialTypeDto> materialType,ComboBox<RequestMethodDto> requestMethod,ComboBox<RequestStatusDto> requestStatus){ return validateRequestFields(requestedFrom,titleField.getText(),materialType.getValue(),requestMethod.getValue(),requestStatus.getValue()); }
    static String validateRequestFields(RequestedFromSelection requestedFrom,String title,MaterialTypeDto materialType,RequestMethodDto requestMethod,RequestStatusDto requestStatus){ if(!validRequestedFrom(requestedFrom))return "Requested From is required."; if(title==null||title.trim().isEmpty())return "Title is required."; if(materialType==null)return "Material Type is required."; if(requestMethod==null)return "Request Method is required."; if(requestStatus==null)return "Status is required."; return null; }
    static boolean saveEligible(int loading,boolean saving,String validationError){return loading<=0&&!saving&&validationError==null;}
    static Integer selectedUserId(CaseTaskService.AssignableUserOption user){return user==null?null:user.id();}
    static boolean validRequestedFrom(RequestedFromSelection selection){return selection!=null&&selection.entityId()!=null&&selection.entityId()>0&&selection.contact()!=selection.organization();}
    private MaterialRequestServicePort.CreateMaterialRequestCommand toCreateCommand(RequestedFromSelection rf,MaterialTypeDto materialType,String title,String description,RequestMethodDto requestMethod,RequestStatusDto requestStatus,CaseTaskService.AssignableUserOption by,CaseTaskService.AssignableUserOption assignee,String followUpInterval,LocalDate requestDate,LocalDate dueDate,LocalDate rangeStart,LocalDate rangeEnd){ return new MaterialRequestServicePort.CreateMaterialRequestCommand(tenant(),actor(),cid(),materialType.id(),title,description,rf!=null&&rf.contact()?rf.entityId().intValue():null,rf!=null&&rf.organization()?rf.entityId().intValue():null,null,requestMethod.systemKey()==null?requestMethod.name():requestMethod.systemKey(),requestStatus.systemKey()==null?requestStatus.name():requestStatus.systemKey(),selectedUserId(by),assignee==null?null:assignee.id(),at(requestDate),rangeStart,rangeEnd,dueDate,null,intervalDays(followUpInterval)); }
    private LocalDateTime defaultRequestedAt(){ return LocalDateTime.now(); }
    static String validateRequestedRange(LocalDate start,LocalDate end){return start!=null&&end!=null&&start.isAfter(end)?"Requested Date Start cannot be after Requested Date End.":null;}
    static LocalDateTime withPreservedTime(LocalDate date,LocalDateTime persisted){if(date==null)return null;return date.atTime(persisted==null?LocalTime.MIDNIGHT:persisted.toLocalTime());}
    private static void configureFollowUpInterval(ChoiceBox<String> box){box.getItems().setAll("None","Daily","Every 3 days","Weekly","Every 2 weeks","Every 30 days");box.getSelectionModel().selectFirst();box.setMaxWidth(Double.MAX_VALUE);}
    static Integer intervalDays(String value){return switch(nvl(value,"None")){case "Daily"->1;case "Every 3 days"->3;case "Weekly"->7;case "Every 2 weeks"->14;case "Every 30 days"->30;default->null;};}
    static String intervalChoice(Integer days){return days==null?"None":switch(days){case 1->"Daily";case 3->"Every 3 days";case 7->"Weekly";case 14->"Every 2 weeks";case 30->"Every 30 days";default->"None";};}
    static String calculatedFollowUpText(Integer days,LocalDateTime saved){return days==null?(saved==null?"No recurring follow-up scheduled":"One-time: "+fmt(saved)):"Calculated when saved (approximately "+fmt(LocalDateTime.now().plusDays(days))+")";}

    private void saveNewRequest(Stage stage,MaterialRequestServicePort.CreateMaterialRequestCommand cmd,AtomicBoolean dialogSaving,Runnable validate){ if(!savingRequest.compareAndSet(false,true))return; dialogSaving.set(true); validate.run(); long c=cmd.caseId(); int g=gen.get(); ex.submit(()->{try{ if(Platform.isFxApplicationThread()) throw new IllegalStateException("Material request create must run off the JavaFX application thread."); svc.createMaterialRequest(cmd); Platform.runLater(()->{savingRequest.set(false);dialogSaving.set(false); if(stage.getScene()==null||stage.getOwner()==null||stale(g,c))return; stage.close(); refresh();});}catch(Exception x){LOG.warn("Material request create failed caseId={} generation={}",c,g,x);Platform.runLater(()->{savingRequest.set(false);dialogSaving.set(false); if(stage.getScene()!=null&&!stale(g,c)){validate.run();AppDialogs.showError(stage,"Requests",friendlyMutationError(x));}});}}); }
    private static String friendlyMutationError(Throwable x){Throwable t=x;while(t.getCause()!=null)t=t.getCause(); if(t instanceof IllegalArgumentException||t instanceof IllegalStateException){String m=t.getMessage(); if(m!=null&&!m.isBlank()&&!m.toLowerCase(Locale.ROOT).contains("sql"))return m;} return "The material request could not be saved. Please review the fields and try again."; }
    RequestedFromSelection showRequestedFromChooser(Window stage){ if(caseDao==null && !(svc instanceof MaterialWorkspace))return null; try{RequestedFromWorkflowDialog.Selection r=RequestedFromWorkflowDialog.show(stage, () -> {
            if(svc instanceof MaterialWorkspace remote) {
                var options=remote.choices(cid());
                return new RequestedFromWorkflowDialog.DirectoryData(options.contacts(),options.organizations(),options.types(),options.parties());
            }
            return new RequestedFromWorkflowDialog.DirectoryData(caseDao.findSelectableContactsForTenant(), caseDao.findSelectableOrganizationsForTenant(), organizationDao==null?List.of():organizationDao.findOrganizationTypes(), caseService==null?List.of():caseService.listRequestedFromCaseParties(cid(),tenant())); }, ex); if(r==null)return null; Long id=r.id(); String label=r.label(); if(r.createNew()){id=createRequestedFromEntity(r); label=createdRequestedFromLabel(r,id);} return id==null?null:newRequestedFromSelection(r,id,label);}catch(Exception x){LOG.warn("Requested From chooser unavailable");AppDialogs.showError(stage,"Requests","Requested From choices could not be loaded. Please try again.");return null;} }
    private RequestedFromSelection newRequestedFromSelection(RequestedFromWorkflowDialog.Selection r,Long id,String label){ if("contact".equalsIgnoreCase(r.entityType())){ ContactCardFactory.ContactCardModel m=r.contactModel()!=null?r.contactModel():new ContactCardFactory.ContactCardModel(id.intValue(),label,null,null,null,java.util.List.of()); return new RequestedFromSelection(r.entityType(),id,label,m,null);} OrganizationCardFactory.OrganizationCardModel m=r.organizationModel()!=null?r.organizationModel():new OrganizationCardFactory.OrganizationCardModel(id.intValue(),label,r.organizationTypeId(),null,null,null,null,null,null,null,null,null,null,null,null); return new RequestedFromSelection(r.entityType(),id,label,null,m); }
    private Long createRequestedFromEntity(RequestedFromWorkflowDialog.Selection r){
        if(svc instanceof MaterialWorkspace remote) {
            boolean person="contact".equalsIgnoreCase(r.entityType());
            return (long)remote.source(cid(),new MaterialWorkspace.Source(
                person?trim(r.contactFirstName()):null,person?trim(r.contactLastName()):null,
                person?null:r.organizationTypeId(),person?null:trim(r.organizationName())));
        }
        int tenant=tenant(); if("contact".equalsIgnoreCase(r.entityType())){if(contactDao==null)throw new IllegalStateException("Contact creation is unavailable."); return Long.valueOf(contactDao.createContact(new ContactRecords.CreateContactRequest(tenant,null,null,trim(r.contactFirstName()),trim(r.contactLastName()),null,null,null,null,null,false,false)));} if(organizationDao==null)throw new IllegalStateException("Organization creation is unavailable."); return Long.valueOf(organizationDao.create(new OrganizationRows.OrganizationCreateRequest(tenant,r.organizationTypeId(),trim(r.organizationName()),null,null,null,null,null,null,null,null,null,null,null)));}
    private static String createdRequestedFromLabel(RequestedFromWorkflowDialog.Selection r,Long id){ if("contact".equalsIgnoreCase(r.entityType())){String n=nvl((trim(r.contactFirstName())+" "+trim(r.contactLastName())).trim(),null); return n==null?"Contact #"+id:n;} return nvl(trim(r.organizationName()),"Organization #"+id); }
    static UserSelectionField<CaseTaskService.AssignableUserOption> materialUser(Window owner){
        return new UserSelectionField<CaseTaskService.AssignableUserOption>(
            CaseTaskService.AssignableUserOption::id,CaseTaskService.AssignableUserOption::displayName,
            CaseTaskService.AssignableUserOption::color,
            (field,candidates)->AssignedUserPickerDialog.show(owner,candidates,CaseMaterialRequestsTabController.class),
            false,user->MaterialItemCardFactory.person(user.id(),user.displayName(),user.color(),null)).useUnifiedControlStyles();
    }
    private static UserSelectionField<CaseTaskService.AssignableUserOption> newUserSelectionField(Window pickerOwner,boolean clearable){ UserSelectionField<CaseTaskService.AssignableUserOption> field=new UserSelectionField<>(CaseTaskService.AssignableUserOption::id,CaseTaskService.AssignableUserOption::displayName,CaseTaskService.AssignableUserOption::color,(ownerField,candidates)->AssignedUserPickerDialog.show(pickerOwner,candidates,CaseMaterialRequestsTabController.class),clearable).useUnifiedControlStyles(); field.setMaxWidth(Double.MAX_VALUE); return field; }
    private void loadNewRequestUsers(UserSelectionField<CaseTaskService.AssignableUserOption> requestedBy,UserSelectionField<CaseTaskService.AssignableUserOption> assignedTo,Window dialogOwner,AtomicInteger loading,Runnable after){ setUserSelectorsLoading(requestedBy,assignedTo,true); int tid=tenant(); Integer currentUserId=state==null?null:state.getUserId(); ex.submit(()->{try{ if(Platform.isFxApplicationThread()) throw new IllegalStateException("User candidates must load off the JavaFX application thread."); List<CaseTaskService.AssignableUserOption> users=svc instanceof MaterialWorkspace remote?remote.employees(cid()):caseTaskService==null?List.of():caseTaskService.loadAssignableUsers(tid); Platform.runLater(()->{List<CaseTaskService.AssignableUserOption> safe=users==null?List.of():users; requestedBy.setCandidates(safe); assignedTo.setCandidates(safe); if(currentUserId!=null&&currentUserId>0) safe.stream().filter(u->u!=null&&u.id()==currentUserId).findFirst().ifPresent(requestedBy::setSelectedUser); assignedTo.clearSelection(); setUserSelectorsLoading(requestedBy,assignedTo,false);loading.addAndGet(-2);after.run();});}catch(Exception x){LOG.warn("New Material Request user lookup failed tenantId={}",tid,x);Platform.runLater(()->{requestedBy.clearSelection();assignedTo.clearSelection();requestedBy.setLoading(false);assignedTo.setLoading(false);requestedBy.setDisable(true);assignedTo.setDisable(true);loading.addAndGet(-2);after.run();AppDialogs.showError(dialogOwner,"Requests","User choices could not be loaded. Please try again.");});}}); }
    private static void setUserSelectorsLoading(UserSelectionField<?> requestedBy,UserSelectionField<?> assignedTo,boolean loading){ requestedBy.setDisable(loading); assignedTo.setDisable(loading); requestedBy.setLoading(loading); assignedTo.setLoading(loading); }
    private static void applyNewRequestStageSize(Stage stage,Region root){ stage.getScene().getRoot().applyCss(); stage.getScene().getRoot().layout(); Rectangle2D bounds=Screen.getScreensForRectangle(stage.getX(),stage.getY(),Math.max(stage.getWidth(),1),Math.max(stage.getHeight(),1)).stream().findFirst().orElse(Screen.getPrimary()).getVisualBounds(); double width=Math.min(Math.max(NEW_REQUEST_WIDTH,root.prefWidth(-1)),bounds.getWidth()); double height=Math.min(Math.max(NEW_REQUEST_HEIGHT,root.prefHeight(width)),bounds.getHeight()); width=Math.max(Math.min(NEW_REQUEST_MIN_WIDTH,bounds.getWidth()),width); height=Math.max(Math.min(NEW_REQUEST_MIN_HEIGHT,bounds.getHeight()),height); root.setPrefSize(width,height); root.setMinSize(Math.min(NEW_REQUEST_MIN_WIDTH,width),Math.min(NEW_REQUEST_MIN_HEIGHT,height)); stage.setMinWidth(Math.min(NEW_REQUEST_MIN_WIDTH,width)); stage.setMinHeight(Math.min(NEW_REQUEST_MIN_HEIGHT,height)); stage.setWidth(width); stage.setHeight(height); Window owner=stage.getOwner(); if(owner!=null){stage.setX(owner.getX()+(owner.getWidth()-width)/2.0);stage.setY(owner.getY()+(owner.getHeight()-height)/2.0);}else stage.centerOnScreen(); if(stage.getX()<bounds.getMinX())stage.setX(bounds.getMinX()); if(stage.getY()<bounds.getMinY())stage.setY(bounds.getMinY()); if(stage.getX()+stage.getWidth()>bounds.getMaxX())stage.setX(bounds.getMaxX()-stage.getWidth()); if(stage.getY()+stage.getHeight()>bounds.getMaxY())stage.setY(bounds.getMaxY()-stage.getHeight()); }
    private static void applyStageSize(Stage stage,Region root,double preferredWidth,double preferredHeight,double minimumWidth,double minimumHeight){ stage.getScene().getRoot().applyCss(); stage.getScene().getRoot().layout(); Rectangle2D bounds=Screen.getScreensForRectangle(stage.getX(),stage.getY(),Math.max(stage.getWidth(),1),Math.max(stage.getHeight(),1)).stream().findFirst().orElse(Screen.getPrimary()).getVisualBounds(); double width=Math.min(Math.max(preferredWidth,root.prefWidth(-1)),bounds.getWidth()); double height=Math.min(Math.max(preferredHeight,root.prefHeight(width)),bounds.getHeight()); width=Math.max(Math.min(minimumWidth,bounds.getWidth()),width); height=Math.max(Math.min(minimumHeight,bounds.getHeight()),height); root.setPrefSize(width,height); root.setMinSize(Math.min(minimumWidth,width),Math.min(minimumHeight,height)); stage.setMinWidth(Math.min(minimumWidth,width)); stage.setMinHeight(Math.min(minimumHeight,height)); stage.setWidth(width); stage.setHeight(height); Window owner=stage.getOwner(); if(owner!=null){stage.setX(owner.getX()+(owner.getWidth()-width)/2.0);stage.setY(owner.getY()+(owner.getHeight()-height)/2.0);}else stage.centerOnScreen(); if(stage.getX()<bounds.getMinX())stage.setX(bounds.getMinX()); if(stage.getY()<bounds.getMinY())stage.setY(bounds.getMinY()); if(stage.getX()+stage.getWidth()>bounds.getMaxX())stage.setX(bounds.getMaxX()-stage.getWidth()); if(stage.getY()+stage.getHeight()>bounds.getMaxY())stage.setY(bounds.getMaxY()-stage.getHeight()); }
    private void loadNewRequestLookups(ColorCodedComboBox<MaterialTypeDto> materialType,ColorCodedComboBox<RequestMethodDto> requestMethod,ColorCodedComboBox<RequestStatusDto> requestStatus,Window dialogOwner,AtomicInteger loading,Runnable after){ loadLookup("material-types",materialType,()->svc.listEffectiveMaterialTypes(tenant()),null,dialogOwner,"Material Type choices could not be loaded. Please try again.",loading,after); loadLookup("request-methods",requestMethod,()->svc.listEffectiveRequestMethods(tenant()),null,dialogOwner,"Request Method choices could not be loaded. Please try again.",loading,after); loadLookup("request-statuses",requestStatus,()->svc.listEffectiveRequestStatuses(tenant()),CaseMaterialRequestsTabController::selectRequestedStatus,dialogOwner,"Request Status choices could not be loaded. Please try again.",loading,after); }
    private <T> void loadLookup(String op,ComboBox<T> lookup,Supplier<List<T>> loader,java.util.function.Consumer<ComboBox<T>> afterLoad,Window dialogOwner,String errorMessage,AtomicInteger loading,Runnable after){ lookup.setDisable(true); int tid=tenant(); ex.submit(()->{try{List<T> rows=loader.get();Platform.runLater(()->{lookup.getItems().setAll(rows==null?List.of():rows);if(afterLoad!=null)afterLoad.accept(lookup);lookup.setDisable(false);loading.decrementAndGet();after.run();});}catch(Exception x){LOG.warn("New Material Request lookup failed op={} tenantId={}",op,tid,x);Platform.runLater(()->{lookup.setDisable(true);loading.decrementAndGet();after.run();AppDialogs.showError(dialogOwner,"Requests",errorMessage);});}}); }
    private static void selectRequestedStatus(ComboBox<RequestStatusDto> requestStatus){ requestStatus.getSelectionModel().clearSelection(); requestStatus.getItems().stream().filter(s->s!=null&&"requested".equalsIgnoreCase(s.systemKey())).findFirst().ifPresent(requestStatus.getSelectionModel()::select); }
    private static <T> ColorCodedComboBox<T> newLookupSelector(java.util.function.Function<T,String> name){ return newLookupSelector(name,item->null,null); }
    private static <T> ColorCodedComboBox<T> newLookupSelector(java.util.function.Function<T,String> name,java.util.function.Function<T,String> color,java.util.function.Function<T,String> secondaryText){ return new ColorCodedComboBox<>(name,color,secondaryText); }
    boolean confirmDiscardNewRequest(Window dialogOwner){ return AppDialogs.showDiscardConfirmation(dialogOwner,"Discard New Request?","Discard New Request?","Any information entered in this request will be lost."); }
    void dispose(){ ex.shutdownNow(); }
    void resetCase(){
        deactivate();
        integrate(null);
        currentData=new RequestListData(List.of(),List.of(),List.of(),List.of());
        if(search!=null)search.clear();
        if(list!=null)list.getChildren().clear();
    }
    void deactivate(){gen.incrementAndGet();loaded=false;}
    private void openDetail(long id){ if(!Platform.isFxApplicationThread())throw new IllegalStateException("Material request details must open on the JavaFX application thread."); long capturedCase=cid(); int capturedTenant=tenant(), capturedActor=actor(), capturedGeneration=gen.get(); Stage stage=AppDialogs.createModalStage(owner.get(),"Material Request"); if(inventoryOwner!=null)inventoryOwner.track(stage); stage.setResizable(true); VBox body=editRequestBody(stage,id,capturedCase,capturedTenant,capturedActor,capturedGeneration); VBox shell=AppDialogs.createSecondaryWindowShell(stage,"Material Request",stage::close,body); shell.getStyleClass().add("request-window-shell"); VBox.setVgrow(body,Priority.ALWAYS); shell.setPrefSize(REQUEST_DETAIL_WIDTH,REQUEST_DETAIL_HEIGHT); shell.setMinSize(REQUEST_DETAIL_MIN_WIDTH,REQUEST_DETAIL_MIN_HEIGHT); AppDialogs.installSecondaryWindowResizeHandlers(stage,shell); Scene scene=new Scene(shell); com.shale.ui.theme.ThemeManager.application().register(scene); stage.setScene(scene); stage.setMinWidth(REQUEST_DETAIL_MIN_WIDTH); stage.setMinHeight(REQUEST_DETAIL_MIN_HEIGHT); applyStageSize(stage,shell,REQUEST_DETAIL_WIDTH,REQUEST_DETAIL_HEIGHT,REQUEST_DETAIL_MIN_WIDTH,REQUEST_DETAIL_MIN_HEIGHT); stage.show(); }
    VBox editRequestBody(Stage stage,long requestId,long capturedCase,int capturedTenant,int capturedActor,int capturedGeneration){ TextField titleField=new TextField(); titleField.setPromptText("New Request"); titleField.setAccessibleText("Request title, required"); titleField.setMaxWidth(Double.MAX_VALUE); AtomicReference<MaterialRequestDetailDto> detailRef=new AtomicReference<>(); AtomicReference<Runnable> detailLoaded=new AtomicReference<>(()->{}); AtomicReference<RequestedFromSelection> requestedFrom=new AtomicReference<>(); AtomicReference<Runnable> requestedFromValidation=new AtomicReference<>(()->{}); VBox requestedFromDisplay=new VBox(6); Button requestedFromAction=semanticButton(ControlStyles.Purpose.SECONDARY, ControlStyles.Size.STANDARD, "Add",null); Button removeRequestedFrom=semanticButton(ControlStyles.Purpose.GHOST, ControlStyles.Size.SMALL, "Remove",null); removeRequestedFrom.getStyleClass().add("app-dialog-small-action"); ContactCardFactory contactCards=new ContactCardFactory(id->{}); OrganizationCardFactory organizationCards=new OrganizationCardFactory(id->{}); HBox requestedFromActions=new HBox(8,requestedFromAction,removeRequestedFrom); requestedFromActions.setAlignment(Pos.CENTER_LEFT); Runnable renderRequestedFrom=()->{requestedFromDisplay.getChildren().clear(); RequestedFromSelection v=requestedFrom.get(); requestedFromAction.setText(v==null?"Add":"Change"); removeRequestedFrom.setVisible(v!=null); removeRequestedFrom.setManaged(v!=null); if(v!=null){Node card=v.contact()?contactCards.create(v.contactModel(),ContactCardFactory.Variant.MINI):organizationCards.create(v.organizationModel(),OrganizationCardFactory.Variant.MINI); card.getStyleClass().add("requested-from-selected-card"); requestedFromDisplay.getChildren().addAll(card,requestedFromActions);}else requestedFromDisplay.getChildren().add(requestedFromActions);}; requestedFromAction.setOnAction(e->{ RequestedFromSelection selected=showRequestedFromChooser(stage); if(selected!=null){requestedFrom.set(selected); renderRequestedFrom.run(); requestedFromValidation.get().run(); applyStageSize(stage,(Region)stage.getScene().getRoot(),REQUEST_DETAIL_WIDTH,REQUEST_DETAIL_HEIGHT,REQUEST_DETAIL_MIN_WIDTH,REQUEST_DETAIL_MIN_HEIGHT);}}); removeRequestedFrom.setOnAction(e->{requestedFrom.set(null); renderRequestedFrom.run(); requestedFromValidation.get().run(); applyStageSize(stage,(Region)stage.getScene().getRoot(),REQUEST_DETAIL_WIDTH,REQUEST_DETAIL_HEIGHT,REQUEST_DETAIL_MIN_WIDTH,REQUEST_DETAIL_MIN_HEIGHT);}); VBox requestedFromBox=new VBox(6,requestedFromDisplay); renderRequestedFrom.run(); ColorCodedComboBox<MaterialTypeDto> materialType=newLookupSelector(MaterialTypeDto::name,MaterialTypeDto::color,MaterialTypeDto::description); materialType.setPromptText("Select material type"); materialType.setAccessibleText("Material Type, required"); ColorCodedComboBox<RequestMethodDto> requestMethod=newLookupSelector(RequestMethodDto::name,RequestMethodDto::color,item->null); requestMethod.setPromptText("Select request method"); requestMethod.setAccessibleText("Request Method, required"); ColorCodedComboBox<RequestStatusDto> requestStatus=newLookupSelector(RequestStatusDto::name,RequestStatusDto::color,item->null); requestStatus.setPromptText("Select status"); requestStatus.setAccessibleText("Request Status, required"); UserSelectionField<CaseTaskService.AssignableUserOption> requestedBy=newUserSelectionField(stage,true); requestedBy.setAccessibleText("Requested By"); UserSelectionField<CaseTaskService.AssignableUserOption> assignedTo=newUserSelectionField(stage,true); assignedTo.setAccessibleText("Assigned To"); ChoiceBox<String> followUpInterval=new ChoiceBox<>(); configureFollowUpInterval(followUpInterval); DatePicker requestDate=new DatePicker(LocalDate.now()), dueDate=new DatePicker(), requestedRangeStart=new DatePicker(), requestedRangeEnd=new DatePicker(); Label nextFollowUpDisplay=muted("No recurring follow-up scheduled"); followUpInterval.valueProperty().addListener((o,a,b)->nextFollowUpDisplay.setText(calculatedFollowUpText(intervalDays(b),null))); TextArea description=new TextArea(); description.setPromptText("Description"); description.setPrefRowCount(3); description.setMinHeight(72); description.setPrefHeight(88); description.setMaxHeight(96); description.setWrapText(true); description.setMaxWidth(Double.MAX_VALUE); styleRequestControls(titleField,materialType,requestMethod,requestStatus,followUpInterval,requestDate,dueDate,requestedRangeStart,requestedRangeEnd,description); AtomicInteger loading=new AtomicInteger(1); Label formError=muted("Loading material request…"); formError.getStyleClass().addAll("app-dialog-error","request-window-validation"); AtomicBoolean saving=new AtomicBoolean(false); Button save=semanticButton(ControlStyles.Purpose.PRIMARY, ControlStyles.Size.STANDARD, "Save",null); save.setDefaultButton(true); Runnable validate=()->{String err=validateRequest(requestedFrom.get(),titleField,materialType,requestMethod,requestStatus); if(err==null)err=validateRequestedRange(requestedRangeStart.getValue(),requestedRangeEnd.getValue()); updateInvalidStates(titleField,materialType,requestMethod,requestStatus,requestedRangeStart,requestedRangeEnd); boolean disabled=!saveEligible(loading.get(),saving.get(),err); save.setDisable(disabled); save.setDefaultButton(!disabled); if(loading.get()>0){formError.setText("Loading material request…");show(formError,formError.getText());}else if(err!=null&&!saving.get()){formError.setText(err);show(formError,err);}else hide(formError);}; requestedFromValidation.set(validate); loadEditRequestData(requestId,capturedCase,capturedTenant,capturedActor,capturedGeneration,stage,titleField,description,detailRef,detailLoaded,requestedFrom,renderRequestedFrom,materialType,requestMethod,requestStatus,requestedBy,assignedTo,followUpInterval,requestDate,dueDate,requestedRangeStart,requestedRangeEnd,nextFollowUpDisplay,loading,validate); titleField.textProperty().addListener((o,a,b)->validate.run()); materialType.valueProperty().addListener((o,a,b)->validate.run()); requestMethod.valueProperty().addListener((o,a,b)->validate.run()); requestStatus.valueProperty().addListener((o,a,b)->validate.run()); requestedRangeStart.valueProperty().addListener((o,a,b)->validate.run()); requestedRangeEnd.valueProperty().addListener((o,a,b)->validate.run()); GridPane fields=grid(); fields.getStyleClass().add("request-window-field-grid"); add(fields,0,"Title:",titleField); add(fields,1,"Requested From *:",requestedFromBox); add(fields,2,"Material Type:",materialType); add(fields,3,"Request Method:",requestMethod); add(fields,4,"Status:",requestStatus); add(fields,5,"Requested By:",requestedBy); add(fields,6,"Assigned To:",assignedTo); Label createdBy=muted("Loading…"); createdBy.setAccessibleText("Created By: Loading"); add(fields,7,"Created By:",createdBy); add(fields,8,"Request Date:",requestDate); add(fields,9,"Due Date:",dueDate); add(fields,10,"Next Follow-up:",nextFollowUpDisplay); add(fields,11,"Follow-up Interval:",followUpInterval); add(fields,12,"Requested Date Start:",requestedRangeStart); add(fields,13,"Requested Date End:",requestedRangeEnd); add(fields,14,"Description:",description); for(Node n:List.of(titleField,requestedFromBox,materialType,requestMethod,requestStatus,requestedBy,assignedTo,followUpInterval,description))GridPane.setHgrow(n,Priority.ALWAYS); save.setOnAction(e->{ if(save.isDisable()||!saving.compareAndSet(false,true))return; String err=validateRequest(requestedFrom.get(),titleField,materialType,requestMethod,requestStatus); MaterialRequestDetailDto d=detailRef.get(); if(err!=null||d==null){saving.set(false); if(err!=null)show(formError,err); return;} saveEditRequest(stage,toUpdateCommand(d,requestedFrom.get(),materialType.getValue(),titleField.getText(),description.getText(),requestMethod.getValue(),requestStatus.getValue(),requestedBy.getSelectedUser(),assignedTo.getSelectedUser(),followUpInterval.getValue(),requestDate.getValue(),dueDate.getValue(),requestedRangeStart.getValue(),requestedRangeEnd.getValue()),saving,validate,capturedGeneration); }); Button cancel=semanticButton(ControlStyles.Purpose.SECONDARY, ControlStyles.Size.STANDARD, "Cancel",e->stage.close());Button delete=semanticButton(ControlStyles.Purpose.DANGER, ControlStyles.Size.STANDARD, "Delete",null);delete.setVisible(false);delete.setManaged(false);AtomicBoolean deleting=new AtomicBoolean();delete.setOnAction(e->{MaterialRequestDetailDto d=detailRef.get();if(d==null||d.deleted()||!deleting.compareAndSet(false,true))return;if(!AppDialogs.showConfirmation(stage,"Delete Material Request","Delete “"+nvl(d.title(),"Untitled request")+"”?","This request will be removed from the normal Requests view but retained as a deleted record.","Delete",AppDialogs.DialogActionKind.DANGER)){deleting.set(false);return;}save.setDisable(true);delete.setDisable(true);svcDelete(stage,d,capturedActor,deleting,save,delete,validate,capturedGeneration);});detailLoaded.set(()->{MaterialRequestDetailDto d=detailRef.get();
        if(updateDetailActions!=null)updateDetailActions.run();
        createdBy.setText(d==null?"Unknown":nvl(d.createdByDisplayName(),"Unknown"));createdBy.setAccessibleText("Created By: "+createdBy.getText());boolean historical=d!=null&&d.deleted();delete.setVisible(!historical);delete.setManaged(!historical);if(historical){for(Node n:List.of(titleField,requestedFromAction,removeRequestedFrom,materialType,requestMethod,requestStatus,requestedBy,assignedTo,followUpInterval,description))n.setDisable(true);save.setDisable(true);save.setVisible(false);save.setManaged(false);show(formError,"Deleted record — historical review only.");}});detailLoaded.get().run();Region footerSpacer=new Region();HBox.setHgrow(footerSpacer,Priority.ALWAYS);HBox footer=new HBox(10,delete,footerSpacer,cancel,save); footer.getStyleClass().addAll("app-dialog-actions","request-window-footer"); footer.setAlignment(Pos.CENTER_RIGHT); footer.setMinHeight(Region.USE_PREF_SIZE); VBox updatesSection=requestUpdatesSection(stage,requestId,capturedCase,capturedTenant,capturedActor,capturedGeneration,detailRef); VBox fieldsColumn=new VBox(18,fields,formError); fieldsColumn.getStyleClass().addAll("material-request-detail-fields","request-window-form-surface","request-window-section"); fieldsColumn.setPadding(new Insets(18)); fieldsColumn.setMaxWidth(Double.MAX_VALUE); ScrollPane fieldsScroll=new ScrollPane(fieldsColumn); fieldsScroll.getStyleClass().addAll("new-request-form-scroll","material-request-detail-fields-scroll","request-window-scroll"); fieldsScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER); fieldsScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED); fieldsScroll.setFitToWidth(true); fieldsScroll.setPannable(false); fieldsColumn.prefWidthProperty().bind(fieldsScroll.viewportBoundsProperty().map(b->b.getWidth())); GridPane detailBody=materialRequestDetailColumns(fieldsScroll,updatesSection); VBox.setVgrow(detailBody,Priority.ALWAYS); VBox body=new VBox(12,detailBody,footer);
        VBox actionsHost=new VBox();
        body.getChildren().add(1,actionsHost);
        actionsHost.managedProperty().bind(javafx.beans.binding.Bindings.isNotEmpty(actionsHost.getChildren()));
        AtomicBoolean edited=new AtomicBoolean();
        Runnable syncActions=()->{
            var current=detailRef.get();
            if(edited.get()||current==null||current.caseId()!=capturedCase||current.shaleClientId()!=capturedTenant||receipts==null)return;
            var actions=inventoryActions(origin(current),stage);
            if(actions.getChildren().isEmpty())actionsHost.getChildren().clear();
            else actionsHost.getChildren().setAll(actions);
        };
        updateDetailActions=syncActions;
        stage.addEventHandler(javafx.stage.WindowEvent.WINDOW_HIDDEN,e->{if(updateDetailActions==syncActions)updateDetailActions=null;});
        javafx.beans.InvalidationListener markDirty=ignored->{
            if(loading.get()==0&&detailRef.get()!=null&&edited.compareAndSet(false,true))
                actionsHost.getChildren().setAll(muted("Save or cancel your edits before managing materials."));
        };
        for(javafx.beans.Observable observable:List.<javafx.beans.Observable>of(titleField.textProperty(),description.textProperty(),
                requestedBy.selectedUserProperty(),assignedTo.selectedUserProperty(),materialType.valueProperty(),
                requestMethod.valueProperty(),requestStatus.valueProperty(),requestDate.valueProperty(),dueDate.valueProperty(),
                requestedRangeStart.valueProperty(),requestedRangeEnd.valueProperty(),followUpInterval.valueProperty()))
            observable.addListener(markDirty);
        requestedFromAction.addEventHandler(javafx.event.ActionEvent.ACTION,e->markDirty.invalidated(null));
        removeRequestedFrom.addEventHandler(javafx.event.ActionEvent.ACTION,e->markDirty.invalidated(null));
        syncActions.run(); body.getStyleClass().addAll("material-request-detail-body","request-window-root","material-request-detail-window"); body.setPadding(new Insets(0,18,18,18)); body.setMaxWidth(Double.MAX_VALUE); body.setMaxHeight(Double.MAX_VALUE); validate.run(); stage.sceneProperty().addListener((o,a,b)->{}); return body; }
    static GridPane materialRequestDetailColumns(Node fieldsColumn,Node updatesColumn){
        GridPane columns=new GridPane();columns.getStyleClass().add("material-request-detail-columns");columns.setHgap(18);columns.setMaxSize(Double.MAX_VALUE,Double.MAX_VALUE);
        ColumnConstraints fieldsConstraint=new ColumnConstraints();fieldsConstraint.setPercentWidth(58);fieldsConstraint.setHgrow(Priority.ALWAYS);fieldsConstraint.setFillWidth(true);fieldsConstraint.setMinWidth(0);
        ColumnConstraints updatesConstraint=new ColumnConstraints();updatesConstraint.setPercentWidth(42);updatesConstraint.setHgrow(Priority.ALWAYS);updatesConstraint.setFillWidth(true);updatesConstraint.setMinWidth(0);
        RowConstraints bodyRow=new RowConstraints();bodyRow.setVgrow(Priority.ALWAYS);bodyRow.setFillHeight(true);bodyRow.setMinHeight(0);
        columns.getColumnConstraints().setAll(fieldsConstraint,updatesConstraint);columns.getRowConstraints().setAll(bodyRow);columns.add(fieldsColumn,0,0);columns.add(updatesColumn,1,0);GridPane.setHgrow(fieldsColumn,Priority.ALWAYS);GridPane.setHgrow(updatesColumn,Priority.ALWAYS);GridPane.setVgrow(fieldsColumn,Priority.ALWAYS);GridPane.setVgrow(updatesColumn,Priority.ALWAYS);return columns;
    }
    VBox requestUpdatesSection(Window owner,long requestId,long caseId,int tenant,int actor,int generation,AtomicReference<MaterialRequestDetailDto> detailRef){
        Label heading=title("Updates");TextArea editor=new TextArea();editor.setPromptText("Add a note about this request…");editor.setWrapText(true);editor.setPrefRowCount(3);editor.setMaxWidth(Double.MAX_VALUE);ControlStyles.formControl(editor);Button add=semanticButton(ControlStyles.Purpose.PRIMARY, ControlStyles.Size.STANDARD, "Add Note",null);Label stateLabel=muted("Loading updates…");VBox feed=new VBox(10);AtomicBoolean submitting=new AtomicBoolean();
        Runnable validate=()->add.setDisable(submitting.get()||editor.getText()==null||editor.getText().trim().isEmpty()||editor.getText().trim().length()>4000);editor.textProperty().addListener((o,a,b)->validate.run());
        AtomicReference<Runnable> load=new AtomicReference<>();load.set(()->{stateLabel.setText("Loading updates…");stateLabel.setVisible(true);stateLabel.setManaged(true);feed.getChildren().clear();ex.submit(()->{try{List<MaterialRequestUpdateDto> rows=svc.listUpdates(caseId,requestId,tenant,actor);Platform.runLater(()->{if(stale(generation,caseId)||owner==null)return;renderRequestUpdates(feed,stateLabel,rows);});}catch(Exception failure){LOG.warn("Material request updates load failed caseId={} requestId={}",caseId,requestId,failure);Platform.runLater(()->{stateLabel.setText("Updates could not be loaded.");stateLabel.setVisible(true);stateLabel.setManaged(true);Button retry=semanticButton(ControlStyles.Purpose.SECONDARY, ControlStyles.Size.STANDARD, "Retry",e->load.get().run());feed.getChildren().setAll(retry);});}});});
        add.setOnAction(e->{String body=editor.getText()==null?"":editor.getText().trim();if(body.isEmpty()||body.length()>4000||!submitting.compareAndSet(false,true))return;validate.run();ex.submit(()->{try{svc.addNote(new MaterialRequestServicePort.AddMaterialRequestNoteCommand(tenant,actor,caseId,requestId,body));MaterialRequestDetailDto refreshed=svc.getMaterialRequest(caseId,requestId,tenant,actor).orElseThrow();Platform.runLater(()->{if(stale(generation,caseId)||owner==null)return;detailRef.set(refreshed);submitting.set(false);editor.clear();validate.run();load.get().run();refresh();});}catch(Exception failure){LOG.warn("Material request note save failed caseId={} requestId={}",caseId,requestId,failure);Platform.runLater(()->{submitting.set(false);validate.run();stateLabel.setText("Note could not be added. Your text has been kept.");stateLabel.setVisible(true);stateLabel.setManaged(true);});}});});
        HBox composerActions=new HBox(add);composerActions.setAlignment(Pos.CENTER_RIGHT);ScrollPane historyScroll=new ScrollPane(feed);historyScroll.getStyleClass().add("material-request-updates-history");historyScroll.setFitToWidth(true);historyScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);historyScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);historyScroll.setPannable(false);feed.setMaxWidth(Double.MAX_VALUE);feed.prefWidthProperty().bind(historyScroll.viewportBoundsProperty().map(b->b.getWidth()));VBox box=new VBox(10,heading,editor,composerActions,stateLabel,historyScroll);box.getStyleClass().addAll("material-request-updates","request-window-section");box.setPadding(new Insets(18));box.setMinWidth(0);box.setMaxWidth(Double.MAX_VALUE);VBox.setVgrow(historyScroll,Priority.ALWAYS);validate.run();load.get().run();return box;
    }
    static void renderRequestUpdates(VBox feed,Label stateLabel,List<MaterialRequestUpdateDto> rows){
        feed.getChildren().clear();
        List<MaterialRequestUpdateDto> safe=rows==null?List.of():rows;
        if(safe.isEmpty()){
            stateLabel.setText("No updates yet.");stateLabel.setVisible(true);stateLabel.setManaged(true);return;
        }
        stateLabel.setVisible(false);stateLabel.setManaged(false);
        for(MaterialRequestUpdateDto row:safe){
            String when=row.createdAt()==null?"Unknown time":row.createdAt().format(DateTimeFormatter.ofPattern("MMM d, yyyy 'at' h:mm a"));
            Label meta=new Label(nvl(row.actorDisplayName(),"Unknown user")+" · "+when);
            meta.getStyleClass().add("request-update-meta");
            Label body=new Label(nvl(row.body(),""));
            body.setWrapText(true);body.setMaxWidth(Double.MAX_VALUE);
            body.getStyleClass().add("request-update-body");
            VBox entry;
            if(isUserNote(row.updateType())){
                entry=new VBox(6,meta,body);
                entry.setPadding(new Insets(10,12,10,12));
                entry.getStyleClass().addAll("secondary-panel","request-update-note-card");
            }else{
                entry=new VBox(1,body,meta);
                entry.setPadding(new Insets(3,6,3,6));
                entry.getStyleClass().add("request-update-system-row");
            }
            entry.setMinWidth(0);entry.setMaxWidth(Double.MAX_VALUE);
            feed.getChildren().add(entry);
        }
    }
    static boolean isUserNote(String updateType){return "USER_NOTE".equals(updateType);}

    private void loadEditRequestData(long requestId,long capturedCase,int capturedTenant,int capturedActor,int capturedGeneration,Window dialogOwner,TextField titleField,TextArea description,AtomicReference<MaterialRequestDetailDto> detailRef,AtomicReference<Runnable> detailLoaded,AtomicReference<RequestedFromSelection> requestedFrom,Runnable renderRequestedFrom,ColorCodedComboBox<MaterialTypeDto> materialType,ColorCodedComboBox<RequestMethodDto> requestMethod,ColorCodedComboBox<RequestStatusDto> requestStatus,UserSelectionField<CaseTaskService.AssignableUserOption> requestedBy,UserSelectionField<CaseTaskService.AssignableUserOption> assignedTo,ChoiceBox<String> followUpInterval,DatePicker requestDate,DatePicker dueDate,DatePicker requestedRangeStart,DatePicker requestedRangeEnd,Label nextFollowUpDisplay,AtomicInteger loading,Runnable after){ materialType.setDisable(true);requestMethod.setDisable(true);requestStatus.setDisable(true);setUserSelectorsLoading(requestedBy,assignedTo,true); ex.submit(()->{try{ if(Platform.isFxApplicationThread())throw new IllegalStateException("Material request editor data must load off the JavaFX application thread."); MaterialRequestDetailDto d=svc.getMaterialRequest(capturedCase,requestId,capturedTenant,capturedActor).orElseThrow(); List<MaterialTypeDto> types=svc.listEffectiveMaterialTypes(capturedTenant); List<RequestMethodDto> methods=svc.listEffectiveRequestMethods(capturedTenant); List<RequestStatusDto> statuses=svc.listEffectiveRequestStatuses(capturedTenant); List<CaseTaskService.AssignableUserOption> users=svc instanceof MaterialWorkspace remote?remote.employees(cid()):caseTaskService==null?List.of():caseTaskService.loadAssignableUsers(capturedTenant); Platform.runLater(()->{ if(stale(capturedGeneration,capturedCase)||dialogOwner==null)return; detailRef.set(d); titleField.setText(nvl(d.title(),"")); description.setText(nvl(d.description(),"")); materialType.getItems().setAll(withLegacyType(types,d)); requestMethod.getItems().setAll(withLegacyMethod(methods,d.requestMethod())); requestStatus.getItems().setAll(withLegacyStatus(statuses,d.status())); requestedBy.setCandidates(withLegacyUser(users,d.requestedByUserId(),d.requestedByDisplayName())); assignedTo.setCandidates(withLegacyUser(users,d.assignedToUserId(),d.assignedToDisplayName())); selectById(materialType,d.materialTypeId()); selectMethod(requestMethod,d.requestMethod()); selectStatus(requestStatus,d.status()); selectUser(requestedBy,d.requestedByUserId()); selectUser(assignedTo,d.assignedToUserId()); followUpInterval.getSelectionModel().select(intervalChoice(d.followUpIntervalDays())); requestDate.setValue(toDate(d.requestedAt())); dueDate.setValue(d.expectedResponseDate()); requestedRangeStart.setValue(d.requestedRangeStartDate()); requestedRangeEnd.setValue(d.requestedRangeEndDate()); nextFollowUpDisplay.setText(calculatedFollowUpText(d.followUpIntervalDays(),d.nextFollowUpAt())); requestedFrom.set(selectionFromDetail(d)); renderRequestedFrom.run(); loading.decrementAndGet(); materialType.setDisable(false);requestMethod.setDisable(false);requestStatus.setDisable(false);setUserSelectorsLoading(requestedBy,assignedTo,false);detailLoaded.get().run(); after.run(); }); }catch(Exception x){LOG.warn("Material request editor load failed caseId={} requestId={}",capturedCase,requestId,x);Platform.runLater(()->{loading.decrementAndGet();after.run();AppDialogs.showError(dialogOwner,"Requests","Material request could not be loaded.");});}}); }
    private static List<MaterialTypeDto> withLegacyType(List<MaterialTypeDto> rows,MaterialRequestDetailDto d){if(rows.stream().anyMatch(x->x.id()==d.materialTypeId()))return rows;var out=new ArrayList<MaterialTypeDto>(rows);out.add(new MaterialTypeDto(d.materialTypeId(),d.shaleClientId(),d.materialTypeSystemKey(),nvl(d.materialTypeName(),"Saved material type"),null,null,0));return out;}
    private static List<RequestMethodDto> withLegacyMethod(List<RequestMethodDto> rows,String v){if(v==null||rows.stream().anyMatch(x->lookupValueMatches(x.systemKey(),x.name(),v)))return rows;var out=new ArrayList<RequestMethodDto>(rows);out.add(new RequestMethodDto(0,null,v,v,null,0,true,false));return out;}
    private static List<RequestStatusDto> withLegacyStatus(List<RequestStatusDto> rows,String v){if(v==null||rows.stream().anyMatch(x->lookupValueMatches(x.systemKey(),x.name(),v)))return rows;var out=new ArrayList<RequestStatusDto>(rows);out.add(new RequestStatusDto(0,null,v,v,0,true,false));return out;}
    private static List<CaseTaskService.AssignableUserOption> withLegacyUser(List<CaseTaskService.AssignableUserOption> rows,Integer id,String name){if(id==null||rows.stream().anyMatch(x->x.id()==id))return rows;var out=new ArrayList<CaseTaskService.AssignableUserOption>(rows);out.add(new CaseTaskService.AssignableUserOption(id,nvl(name,"User #"+id),null));return out;}
    private static void selectById(ComboBox<MaterialTypeDto> cb,int id){cb.getItems().stream().filter(x->x.id()==id).findFirst().ifPresent(cb.getSelectionModel()::select);}
    private static void selectMethod(ComboBox<RequestMethodDto> cb,String v){cb.getItems().stream().filter(x->lookupValueMatches(x.systemKey(),x.name(),v)).findFirst().ifPresent(cb.getSelectionModel()::select);}
    private static void selectStatus(ComboBox<RequestStatusDto> cb,String v){cb.getItems().stream().filter(x->lookupValueMatches(x.systemKey(),x.name(),v)).findFirst().ifPresent(cb.getSelectionModel()::select);}
    private static void selectUser(UserSelectionField<CaseTaskService.AssignableUserOption> f,Integer id){ if(id==null){f.clearSelection();return;} f.getCandidates().stream().filter(u->u.id()==id).findFirst().ifPresent(f::setSelectedUser);}
    private static String effective(String key,String name){return key==null?name:key;}
    static boolean lookupValueMatches(String key,String name,String value){if(value==null)return false;String saved=value.trim();return (key!=null&&key.trim().equalsIgnoreCase(saved))||(name!=null&&name.trim().equalsIgnoreCase(saved));}
    private static RequestedFromSelection selectionFromDetail(MaterialRequestDetailDto d){ if(d.requestedFromContactId()!=null)return new RequestedFromSelection("contact",d.requestedFromContactId().longValue(),nvl(d.requestedFromContactDisplayName(),"Contact #"+d.requestedFromContactId()),new ContactCardFactory.ContactCardModel(d.requestedFromContactId(),nvl(d.requestedFromContactDisplayName(),"Contact #"+d.requestedFromContactId()),null,null,null,java.util.List.of()),null); if(d.requestedFromOrganizationId()!=null)return new RequestedFromSelection("organization",d.requestedFromOrganizationId().longValue(),nvl(d.requestedFromOrganizationName(),"Organization #"+d.requestedFromOrganizationId()),null,new OrganizationCardFactory.OrganizationCardModel(d.requestedFromOrganizationId(),nvl(d.requestedFromOrganizationName(),"Organization #"+d.requestedFromOrganizationId()),null,null,null,null,null,null,null,null,null,null,null,null,null)); return null;}
    private MaterialRequestServicePort.UpdateMaterialRequestCommand toUpdateCommand(MaterialRequestDetailDto d,RequestedFromSelection rf,MaterialTypeDto materialType,String title,String description,RequestMethodDto requestMethod,RequestStatusDto requestStatus,CaseTaskService.AssignableUserOption by,CaseTaskService.AssignableUserOption assignee,String followUpInterval,LocalDate requestDate,LocalDate dueDate,LocalDate rangeStart,LocalDate rangeEnd){return new MaterialRequestServicePort.UpdateMaterialRequestCommand(tenant(),actor(),d.caseId(),d.id(),materialType.id(),title,description,rf!=null&&rf.contact()?rf.entityId().intValue():null,rf!=null&&rf.organization()?rf.entityId().intValue():null,d.requestedFromText(),effective(requestMethod.systemKey(),requestMethod.name()),effective(requestStatus.systemKey(),requestStatus.name()),selectedUserId(by),assignee==null?null:assignee.id(),withPreservedTime(requestDate,d.requestedAt()),rangeStart,rangeEnd,dueDate,d.nextFollowUpAt(),intervalDays(followUpInterval),d.firstReceivedAt(),d.fullyReceivedAt(),d.closedAt(),d.closedByUserId(),d.closureReason(),d.notes(),d.rowVer());}
    private void svcDelete(Stage stage,MaterialRequestDetailDto d,int capturedActor,AtomicBoolean deleting,Button save,Button delete,Runnable validate,int capturedGeneration){ex.submit(()->{try{if(Platform.isFxApplicationThread())throw new IllegalStateException("Material request deletion must run off the JavaFX application thread.");svc.deleteMaterialRequest(new MaterialRequestServicePort.DeleteMaterialRequestCommand(d.shaleClientId(),capturedActor,d.caseId(),d.id(),d.rowVer()));Platform.runLater(()->{deleting.set(false);if(stage.getScene()!=null){stage.close();refresh();}});}catch(Exception x){LOG.warn("Material request deletion failed caseId={} requestId={}",d.caseId(),d.id(),x);Platform.runLater(()->{deleting.set(false);if(stage.getScene()!=null){delete.setDisable(false);save.setDisable(false);validate.run();AppDialogs.showError(stage,"Requests",friendlyMutationError(x));}});}});}
    private void saveEditRequest(Stage stage,MaterialRequestServicePort.UpdateMaterialRequestCommand cmd,AtomicBoolean dialogSaving,Runnable validate,int capturedGeneration){ dialogSaving.set(true);validate.run(); long c=cmd.caseId(); ex.submit(()->{try{ if(Platform.isFxApplicationThread())throw new IllegalStateException("Material request update must run off the JavaFX application thread."); svc.updateMaterialRequest(cmd); Platform.runLater(()->{dialogSaving.set(false); if(stage.getScene()==null||stale(capturedGeneration,c))return; stage.close(); refresh();});}catch(Exception x){LOG.warn("Material request update failed caseId={} requestId={}",c,cmd.materialRequestId(),x);Platform.runLater(()->{dialogSaving.set(false); if(stage.getScene()!=null&&!stale(capturedGeneration,c)){validate.run();AppDialogs.showError(stage,"Requests",friendlyMutationError(x));}});}});}
    private <T>void runRead(String op,Supplier<T> work,Consumer<T> success,String message){
        long id=cid(),revision=state.sessionRevision();
        int ticket=gen.get();
        ex.submit(()->{
            try{
                T value=work.get();
                Platform.runLater(()->{
                    if(!stale(ticket,id)&&state.sessionRevision()==revision)success.accept(value);
                });
            }catch(RuntimeException failure){
                LOG.warn("Case Materials read failed op={} caseId={} generation={}",op,id,ticket);
                Platform.runLater(()->{
                    if(!stale(ticket,id)&&state.sessionRevision()==revision)showInlineError(message);
                });
            }
        });
    }
    private void showInlineError(String m){list.getChildren().clear(); Button r=semanticButton(ControlStyles.Purpose.SECONDARY,ControlStyles.Size.STANDARD,"Retry",e->refresh()); show(status,m); list.getChildren().add(r); AppDialogs.showError(owner.get(),"Requests",m);} private boolean stale(int g,long c){return g!=gen.get()||!Objects.equals(caseId.get(),c);} private long cid(){return caseId.get();} private int tenant(){return state.getShaleClientId();} private int actor(){Integer i=state.getUserId();return i==null?0:i;}

}

final class CaseMaterialItemsTabController extends MaterialWindows {
    Consumer<Integer> openUser,openContact,openOrganization;
    Consumer<Long> openRequest;
    Runnable afterReceipt,afterLink;
    private boolean updatingFilters;
    private Long requestFilter;
    private final Button clearRequest=btn("Show all materials",()->filterRequest(null));
    final long cid;
    final MaterialRequestServicePort requests;
    final CaseMaterialRequestsTabController chooser;
    final CaseTaskService tasks;
    final CaseServicePort cases;
    final boolean admin;
    final VBox list=new VBox(10);
    final TextField query=new TextField();
    final ComboBox<String> status=options(null,"IN_FIRM_CUSTODY","WITH_REVIEWER","CHECKED_OUT","RETURNED","RELEASED","DESTROYED","UNKNOWN");
    final ComboBox<String> medium=options(null,"PHYSICAL","DIGITAL");
    final ColorCodedComboBox<MaterialTypeDto> type=new ColorCodedComboBox<>(MaterialTypeDto::name,MaterialTypeDto::color);
    final ColorCodedComboBox<Location> location=new ColorCodedComboBox<>(Location::name,Location::color);
    final Label count=muted("");
    final Button previous=btn("Previous",()->page(-1)),next=btn("Next",()->page(1));
    List<MaterialItemSummaryDto> rows=List.of();
    List<Location> locations=List.of();
    List<CaseTaskService.AssignableUserOption> users=List.of();
    List<MaterialRequestSummaryDto> requestRows=List.of();
    final javafx.beans.property.ObjectProperty<Map<Long,MaterialRequestCardFactory.ReferenceStatus>> referenceStatuses=
        new javafx.beans.property.SimpleObjectProperty<>(Map.of());
    private java.util.concurrent.Future<?> statusRead;
    private int statusGeneration;
    List<RequestStatusDto> effectiveStatuses=List.of();
    List<CaseLinkDto> links=List.of();
    int page;
    static final int SIZE=12;
    static final List<String> STATES=List.of("IN_FIRM_CUSTODY","WITH_REVIEWER","CHECKED_OUT","UNKNOWN");
    CaseMaterialItemsTabController(MaterialItemServicePort api,MaterialRequestServicePort requests,
            CaseMaterialRequestsTabController chooser,CaseTaskService tasks,CaseServicePort cases,
            long cid,int tenant,int actor,boolean admin){
        super(api,tenant,actor);this.cid=cid;this.requests=requests;this.chooser=chooser;
        this.tasks=tasks;this.cases=cases;this.admin=admin;
    }
    Node view(){Node node=buildView();refreshItems();return node;}
    Node buildView(){
        list.setPadding(new Insets(8));list.setSpacing(14);
        var inventoryScroll=scroll(list);
        inventoryScroll.getStyleClass().add("material-inventory-scroll");
        query.setPromptText("Search title, number or source");query.setPrefColumnCount(22);
        status.setPromptText("Custody");medium.setPromptText("Physical / digital");
        type.setPromptText("Material type");location.setPromptText("Storage location");
        var filters=row(status,type,medium,location,btn("Clear filters",()->{
            query.clear();for(var b:List.of(status,type,medium,location))b.setValue(null);page=0;renderItems();
        }));
        for(var b:List.of(status,type,medium,location)){
            b.setPrefWidth(165);
            b.valueProperty().addListener((o,a,v)->{if(!updatingFilters){page=0;renderItems();}});
        }
        visible(filters,false);
        query.textProperty().addListener((o,a,v)->{page=0;renderItems();});
        visible(clearRequest,false);
        root.getChildren().setAll(row(main("Add Material",()->prepare(null,null)),query,btn("Filters",()->visible(filters,!filters.isVisible())),
            btn("Refresh",this::refreshItems),clearRequest),filters,message,inventoryScroll,row(count,previous,next));
        return root;
    }
    void page(int delta){page+=delta;renderItems();}
    static boolean digital(String format){return Set.of("EMAIL","ELECTRONIC_FILE","PORTAL_ACCESS").contains(format);}
    static boolean matches(MaterialItemSummaryDto i,String text,String state,Integer type,String medium,Integer location){
        var card=i.card();
        String haystack=String.join(" ",i.name(),i.materialNumber(),i.publicId().toString(),i.materialTypeName(),
            card==null?"":card.source(),card==null?"":card.location(),card==null?"":card.preview());
        return haystack.toLowerCase(Locale.ROOT).contains(text.strip().toLowerCase(Locale.ROOT))
            &&(state==null||state.equals(i.custodyStatus()))&&(type==null||type==i.materialTypeId())
            &&(medium==null||digital(i.format())==medium.equals("DIGITAL"))
            &&(location==null||card!=null&&location.equals(card.locationId()));
    }
    List<Location> activeLocations(){
        List<Location> all=new ArrayList<>();
        while(true){
            var batch=api.selections(cid,tenant,actor,all.size());all.addAll(batch);
            if(batch.size()<100)return all.stream().filter(Location::active).toList();
        }
    }
    void filterRequest(Long requestId){
        requestFilter=requestId;page=0;visible(clearRequest,requestId!=null);
        if(requestId!=null)clearRequest.setText("Request #"+requestId+" ×  Show all");
        rows=List.of();list.getChildren().clear();refreshItems();
    }
    List<MaterialItemSummaryDto> linkedItems(long requestId){
        var result=new ArrayList<MaterialItemSummaryDto>();
        while(true){
            var batch=api.search(cid,tenant,new Search(null,null,null,null,null,requestId,null,null,result.size()));
            result.addAll(batch);
            if(batch.size()<100)return result;
        }
    }
    void refreshAssociation(){
        if(afterLink==null){refreshItems();return;}
        afterLink.run();
        if(refreshLinked!=null)refreshLinked.run();
    }
    void refreshItems(){
        if(afterReceipt!=null){afterReceipt.run();if(refreshLinked!=null)refreshLinked.run();return;}
        if(refreshLinked!=null)refreshLinked.run();
        if(chooser!=null)chooser.refreshOpenRequestCounts(this);
        Long selected=requestFilter;
        load(()->selected==null?api.listMaterialItems(cid,tenant):linkedItems(selected),items->{
            rows=items;
            loadReferenceStatuses(items);
            renderItems();
            load(()->new Lookups(requests.listEffectiveMaterialTypes(tenant),activeLocations()),data->{
                var selectedType=type.getValue();
                var selectedLocation=location.getValue();
                updatingFilters=true;
                try{
                    locations=data.locations();type.getItems().setAll(data.types());location.getItems().setAll(locations);
                    if(selectedType!=null)select(type,t->t.id()==selectedType.id());
                    if(selectedLocation!=null)select(location,l->l.id()==selectedLocation.id());
                }finally{updatingFilters=false;}
                if((selectedType!=null&&type.getValue()==null)||(selectedLocation!=null&&location.getValue()==null))
                    renderItems();
            },"Material filters unavailable. Refresh to retry.","");
        },"Case materials could not be loaded.",rows.isEmpty()?"Loading materials...":"Refreshing materials...");
    }
    void loadReferenceStatuses(List<MaterialItemSummaryDto> items){
        int ticket=++statusGeneration;
        if(statusRead!=null)statusRead.cancel(true);
        referenceStatuses.set(Map.of());
        var ids=new HashSet<Long>();
        for(var item:items)if(item.materialRequestId()!=null)ids.add(item.materialRequestId());
        if(ids.isEmpty())return;
        statusRead=worker.submit(()->{
            try{
                var summaries=allRequests();
                var statuses=requests.listEffectiveRequestStatuses(tenant);
                var result=new HashMap<Long,MaterialRequestCardFactory.ReferenceStatus>();
                for(var r:summaries){
                    if(!ids.contains(r.id())||r.status()==null||r.status().isBlank())continue;
                    var value=CaseMaterialRequestsTabController.resolveRequestStatusPresentation(statuses,r.status());
                    result.put(r.id(),new MaterialRequestCardFactory.ReferenceStatus(value.name(),value.color()));
                }
                Platform.runLater(()->{if(live()&&ticket==statusGeneration)referenceStatuses.set(Map.copyOf(result));});
            }catch(RuntimeException unavailable){
                // Optional decoration. The summary-backed request remains usable without a badge.
            }
        });
    }

    record Lookups(List<MaterialTypeDto> types,List<Location> locations){}
    void renderItems(){
        var result=rows.stream().filter(i->matches(i,query.getText(),status.getValue(),
            type.getValue()==null?null:type.getValue().id(),medium.getValue(),location.getValue()==null?null:location.getValue().id())).toList();
        page=Math.max(0,Math.min(page,(result.size()-1)/SIZE));
        list.getChildren().clear();
        if(result.isEmpty())list.getChildren().add(muted(rows.isEmpty()?"No materials received yet.":"No matching materials."));
        int end=Math.min(result.size(),(page+1)*SIZE);
        for(var i:result.subList(page*SIZE,end))list.getChildren().add(itemCard(i));
        count.setText(result.isEmpty()?"0 materials":(page*SIZE+1)+"–"+end+" of "+result.size());
        previous.setDisable(page==0);next.setDisable(end>=result.size());
        if(list.getParent()!=null)for(Node n:root.getChildren())if(n instanceof ScrollPane p)p.setVvalue(0);
    }
    static List<String> actions(String state){
        List<String> result=new ArrayList<>();
        if(STATES.contains(state)){
            if(state.equals("IN_FIRM_CUSTODY"))result.addAll(List.of("Check out","Send to reviewer"));
            else result.add("Receive back");
            result.addAll(List.of("Return","Release","Record destruction"));
        }
        result.add("Correct custody");return result;
    }
    MaterialItemCardFactory cards(){return new MaterialItemCardFactory(openUser,openContact,openOrganization);}
    Node itemCard(MaterialItemSummaryDto i){
        var footer=row(btn("View Details",()->detail(i.id())),btn("Edit",()->prepare(i.id(),null)));
        if(STATES.contains(i.custodyStatus()))footer.getChildren().add(btn("Move",()->action(i.id(),"Move")));
        MenuButton menu=new MenuButton("Custody");
        ControlStyles.apply(menu,ControlStyles.Purpose.SECONDARY,ControlStyles.Size.SMALL);
        for(String name:actions(i.custodyStatus())){
            MenuItem entry=new MenuItem(name);entry.setOnAction(e->action(i.id(),name));menu.getItems().add(entry);
        }
        footer.getChildren().add(menu);
        footer.setMinWidth(0);
        HBox.setHgrow(footer,Priority.ALWAYS);
        var actions=new HBox(10,footer);
        actions.setMinWidth(0);
        actions.setAlignment(Pos.CENTER_LEFT);
        if(admin){
            var remove=danger("Delete",()->remove(i.id()));
            remove.setMinWidth(Region.USE_PREF_SIZE);
            actions.getChildren().add(remove);
        }
        return cards().create(i,MaterialItemCardFactory.Variant.FULL,actions,null,null,openRequest,this::expandDescription,
            i.materialRequestId()==null?null:referenceStatuses.map(values->values.get(i.materialRequestId())));
    }
    // Search returns at most 180 characters. Only a deliberate expansion reads the full record.
    void expandDescription(long id,Consumer<String> display){
        if(!live())return;
        worker.submit(()->{
            try{
                String text=fetch(id).description();
                Platform.runLater(()->{if(live())display.accept(text);});
            }catch(RuntimeException failure){
                Platform.runLater(()->{if(live())display.accept(null);});
            }
        });
    }
    static String join(String... values){return Stream.of(values).filter(v->v!=null&&!v.isBlank()).collect(java.util.stream.Collectors.joining(" · "));}
    MaterialItemDetailDto fetch(long id){
        return api.getMaterialItem(cid,id,tenant,actor).orElseThrow();
    }
    List<MaterialRequestSummaryDto> allRequests(){
        return requests.listMaterialRequests(cid,tenant).stream()
            .filter(r->r.caseId()==cid && r.shaleClientId()==tenant && !r.deleted()).toList();
    }
    static String requestLabel(MaterialRequestSummaryDto r){
        return join("#"+r.id(),r.title(),r.materialTypeName(),r.requestedFromContactDisplayName(),
            r.requestedFromOrganizationName(),r.requestedFromText(),pretty(r.status()),
            r.requestedAt()==null?null:r.requestedAt().toLocalDate().toString());
    }
    static Node requestCard(MaterialRequestSummaryDto r){
        Node card=new MaterialRequestCardFactory().create(r,MaterialRequestCardFactory.Variant.COMPACT,pretty(r.status()),null);
        card.getStyleClass().add("material-request-choice");
        return card;
    }
    static <T> ListView<T> cardList(java.util.function.Function<T,Node> renderer){
        var list=new ListView<T>();
        list.getStyleClass().add("material-card-list");
        list.setMinWidth(0);
        list.setCellFactory(view->new ListCell<>(){
            {setContentDisplay(ContentDisplay.GRAPHIC_ONLY);prefWidthProperty().bind(view.widthProperty().subtract(22));}
            @Override protected void updateItem(T item,boolean empty){
                super.updateItem(item,empty);
                Node card=empty||item==null?null:renderer.apply(item);
                if(card instanceof Region r){
                    r.prefWidthProperty().bind(view.widthProperty().subtract(26));
                    r.setMouseTransparent(true);
                }
                setGraphic(card);
            }
        });
        return list;
    }
    record RequestPicker(VBox field,javafx.beans.property.BooleanProperty cleared,VBox picker) {}
    static RequestPicker requestField(javafx.beans.property.ObjectProperty<MaterialRequestSummaryDto> selected,
                                      Long id,List<MaterialRequestSummaryDto> all){
        var cleared=new javafx.beans.property.SimpleBooleanProperty();
        var summary=new VBox(6);summary.setId("associated-request");
        var search=value(null);search.setPromptText("Search by title, source, type, status or date");
        var options=CaseMaterialItemsTabController.<MaterialRequestSummaryDto>cardList(CaseMaterialItemsTabController::requestCard);
        options.setPrefHeight(265);options.setPlaceholder(muted("No matching requests"));
        options.setId("request-options");
        Runnable filter=()->options.getItems().setAll(all.stream().filter(r->
            requestLabel(r).toLowerCase(Locale.ROOT).contains(search.getText().strip().toLowerCase(Locale.ROOT))).toList());
        search.textProperty().addListener(o->filter.run());
        var choose=main("Use request",()->{
            var target=options.getSelectionModel().getSelectedItem();
            if(target!=null)selected.set(target);
        });
        choose.disableProperty().bind(options.getSelectionModel().selectedItemProperty().isNull());
        var picker=new VBox(5,search,options);visible(picker,false);
        var change=btn("Link request",()->{
            search.clear();filter.run();options.getSelectionModel().clearSelection();
            if(selected.get()!=null){options.getSelectionModel().select(selected.get());options.scrollTo(selected.get());}
            visible(picker,true);search.requestFocus();
        });
        var unlink=btn("Unlink request",()->{cleared.set(true);selected.set(null);});
        Runnable render=()->{
            var r=selected.get();
            boolean missing=r==null&&id!=null&&!cleared.get();
            summary.getChildren().setAll(r!=null?requestCard(r):muted(missing?"Request #"+id+" unavailable - kept unless changed":"No request linked"));
            change.setText(r==null&&!missing?"Link request":"Change request");
            visible(unlink,r!=null||missing);visible(picker,false);
        };
        picker.getChildren().add(row(choose,btn("Cancel selection",render)));
        choose.addEventHandler(javafx.event.ActionEvent.ACTION,e->render.run());
        options.setOnKeyPressed(e->{if(e.getCode()==javafx.scene.input.KeyCode.ENTER){e.consume();choose.fire();}});
        if(id!=null)selected.set(all.stream().filter(r->r.id()==id).findFirst().orElse(null));
        selected.addListener(o->render.run());cleared.addListener(o->render.run());render.run();
        var header=row(strong("Associated Request"),change,unlink);
        var section=new VBox(6,header,summary,picker);
        return new RequestPicker(section,cleared,picker);
    }
    private Runnable refreshLinked;
    void linked(MaterialRequestSummaryDto origin,Window parent){
        if(origin.caseId()!=cid||origin.shaleClientId()!=tenant||origin.deleted())return;
        var s=open("Linked Materials",parent);
        if(s==null)return;
        var items=new ArrayList<MaterialItemSummaryDto>();
        refreshLinked=()->s.start("Loading linked materials...",()->linkedForm(s,origin,items),
            new Lookup<>(()->linkedItems(origin.id()),v->{items.clear();items.addAll(v);}));
        s.stage.addEventHandler(javafx.stage.WindowEvent.WINDOW_HIDDEN,e->refreshLinked=null);
        refreshLinked.run();
    }
    void linkedForm(Sheet s,MaterialRequestSummaryDto origin,List<MaterialItemSummaryDto> items){
        rows=List.copyOf(items);
        var materialCards=cards();
        s.body.getChildren().addAll(requestCard(origin),strong(items.size()==1?"1 linked material":items.size()+" linked materials"));
        if(items.isEmpty())s.body.getChildren().add(muted("No materials linked. Add a new material or link an existing one."));
        for(var item:items)s.body.getChildren().add(materialCards.create(item,MaterialItemCardFactory.Variant.COMPACT,
            null,origin.id(),()->detail(item.id(),s.stage)));
        s.configure(main("Add / Link to material",()->receiveFrom(origin,s.stage)));
        ((Button)s.footer.getChildren().getLast()).setText("Close");
    }
    void receiveFrom(MaterialRequestSummaryDto origin,Window parent){
        if(origin.caseId()!=cid||origin.shaleClientId()!=tenant||origin.deleted())return;
        var s=open("Add / Link to material",parent);
        if(s==null)return;
        s.body.getChildren().addAll(requestCard(origin),
            main("Add new material",()->{s.stage.close();prepare(null,origin,parent);}),
            btn("Link existing material",()->{s.stage.close();existing(origin,parent);}));
        s.configure();s.stage.setHeight(Math.min(340,s.stage.getScene().getHeight()));s.stage.show();
    }
    void existing(MaterialRequestSummaryDto origin,Window parent){
        var s=open("Link existing material",parent);
        if(s==null)return;
        var items=new ArrayList<MaterialItemSummaryDto>();
        s.start("Loading case materials...",()->existingForm(s,origin,items),
            new Lookup<>(()->api.listMaterialItems(cid,tenant),v->{items.clear();items.addAll(v);}));
    }
    static String materialLabel(MaterialItemSummaryDto item){
        return join(item.materialNumber(),item.name(),item.materialTypeName(),
            item.receivedAt()==null?null:item.receivedAt().toLocalDate().toString(),pretty(item.custodyStatus()),
            item.materialRequestId()==null?"Unlinked":join("Request #"+item.materialRequestId(),item.card()==null?null:item.card().request()));
    }
    void existingForm(Sheet s,MaterialRequestSummaryDto origin,List<MaterialItemSummaryDto> items){
        var search=value(null);search.setPromptText("Search by number, title, type, status or request");
        var independent=new CheckBox("Unlinked only");
        var materialCards=cards();
        var list=CaseMaterialItemsTabController.<MaterialItemSummaryDto>cardList(i->
            materialCards.create(i,MaterialItemCardFactory.Variant.SELECTABLE,null,origin.id(),null));
        list.setId("existing-materials");
        s.viewport.setFitToHeight(true);
        list.setMinHeight(140);VBox.setVgrow(list,Priority.ALWAYS);
        list.setPrefHeight(400);
        s.feedback.setPadding(new Insets(0,12,0,12));
        var selection=list.getSelectionModel();
        java.util.function.Predicate<MaterialItemSummaryDto> duplicate=i->i!=null&&Objects.equals(i.materialRequestId(),origin.id());
        list.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED,e->{
            int step=switch(e.getCode()){case DOWN->1;case UP->-1;default->0;};
            if(step==0)return;
            e.consume();
            int index=selection.getSelectedIndex();
            if(index<0&&step<0)index=list.getItems().size();
            for(int k=index+step;k>=0&&k<list.getItems().size();k+=step){
                if(!duplicate.test(list.getItems().get(k))){selection.clearAndSelect(k);list.scrollTo(k);break;}
            }
        });
        var eligible=items.stream().filter(i->i.caseId()==cid&&i.shaleClientId()==tenant).toList();
        var countLabel=muted("");
        var empty=muted("");
        var add=btn("Add new material",()->{s.stage.close();prepare(null,origin,s.stage.getOwner());});
        var placeholder=new VBox(8,empty,add);placeholder.setAlignment(Pos.CENTER);
        list.setPlaceholder(placeholder);
        Runnable filter=()->{
            selection.clearSelection();
            list.getItems().setAll(eligible.stream().filter(i->!independent.isSelected()||i.materialRequestId()==null)
                .filter(i->materialLabel(i).toLowerCase(Locale.ROOT).contains(search.getText().strip().toLowerCase(Locale.ROOT))).toList());
            boolean all=!eligible.isEmpty()&&eligible.stream().allMatch(duplicate);
            empty.setText(eligible.isEmpty()?"No materials yet.":!search.getText().isBlank()?"No materials match this search.":
                all?"All materials are already linked.":"No unlinked materials.");
            countLabel.setText(all?"All materials are already linked.":list.getItems().size()+" results");
            if(all&&!list.getItems().isEmpty())s.pinned.getChildren().setAll(btn("Add new material",()->add.fire()));
            else s.pinned.getChildren().clear();
        };
        search.textProperty().addListener(o->filter.run());independent.selectedProperty().addListener(o->filter.run());filter.run();
        s.body.getChildren().addAll(requestCard(origin),search,row(independent,countLabel),list);
        var link=main("Link material",()->{
            var item=list.getSelectionModel().getSelectedItem();
            if(item==null||!allowLink(item,origin.id(),()->confirm(s.stage,"Replace request",
                materialLabel(item)+"\nReplace its association with "+requestLabel(origin)+"?")))return;
            var command=new LinkMaterialItemToRequestCommand(tenant,actor,cid,item.id(),origin.id(),item.rowVer());
            s.run(()->api.linkMaterialItemToRequest(command),saved->{s.stage.close();refreshAssociation();},()->existing(origin,s.stage.getOwner()));
        });
        link.setDisable(true);
        list.getSelectionModel().selectedItemProperty().addListener((o,a,b)->{
            if(duplicate.test(b)){
                selection.clearSelection();link.setDisable(true);s.feedback.setText("Already linked to this request.");return;
            }
            link.setDisable(b==null);
            s.feedback.setText(b==null?"Select a material to link.":b.materialNumber()+
                (b.materialRequestId()==null?" selected":" - replaces request #"+b.materialRequestId()+" after confirmation"));

        });
        s.configure(link);
    }
    static boolean allowLink(MaterialItemSummaryDto item,long target,java.util.function.BooleanSupplier confirm){
        return item.materialRequestId()==null || (!Objects.equals(item.materialRequestId(),target)&&confirm.getAsBoolean());
    }
    void prepare(Long id,MaterialRequestSummaryDto origin){
        prepare(id,origin,owner());
    }
    void prepare(Long id,MaterialRequestSummaryDto origin,Window parent){
        var s=open(id==null?"Add Material":"Edit Material",parent);
        if(s==null)return;
        var item=new AtomicReference<MaterialItemDetailDto>();
        var types=new AtomicReference<List<MaterialTypeDto>>();
        var jobs=new ArrayList<Lookup<?>>();
        jobs.add(new Lookup<>(()->requests.listEffectiveMaterialTypes(tenant),types::set));
        jobs.add(new Lookup<>(this::allRequests,v->requestRows=v));
        if(id==null){
            jobs.add(new Lookup<>(this::activeLocations,v->locations=v));
            jobs.add(new Lookup<>(()->requests instanceof MaterialWorkspace remote ? remote.employees(cid) : tasks.loadAssignableUsers(tenant),v->users=v));
            jobs.add(new Lookup<>(()->requests instanceof MaterialWorkspace remote ? remote.links(cid) : cases.listCaseLinks(cid,tenant),v->links=v));
            jobs.add(new Lookup<>(()->requests.listEffectiveRequestStatuses(tenant),v->effectiveStatuses=v));
        }else jobs.add(new Lookup<>(()->fetch(id),item::set));
        s.start("Loading material and request choices...",()->{
            var current=origin==null?null:requestRows.stream().filter(r->r.id()==origin.id()).findFirst().orElseThrow();
            receipt(s,item.get(),types.get(),current);
        },jobs.toArray(Lookup<?>[]::new));
    }
    class Party {
        final TextField manual=new TextField();
        final VBox view=new VBox(5);
        Integer contact,organization;
        Party(Stage stage,Integer contactId,Integer orgId,String label,String text){
            contact=contactId;organization=orgId;
            manual.setPromptText("Name or other source");manual.setText(text);
            var selected=new VBox(4);
            selected.managedProperty().bind(javafx.beans.binding.Bindings.isNotEmpty(selected.getChildren()));
            Node initial=MaterialItemCardFactory.party(contactId,orgId,label,openContact,openOrganization);
            if(initial!=null)selected.getChildren().add(initial);
            visible(manual,contact==null&&organization==null);
            view.getChildren().addAll(selected,manual,row(btn("Contact or organization",()->{
                var pick=chooser.showRequestedFromChooser(stage);if(pick==null)return;
                contact=pick.contact()?pick.entityId().intValue():null;
                organization=pick.organization()?pick.entityId().intValue():null;
                manual.clear();visible(manual,false);
                selected.getChildren().setAll(pick.contact()?new ContactCardFactory(openContact).create(pick.contactModel(),ContactCardFactory.Variant.MINI):
                    new OrganizationCardFactory(openOrganization).create(pick.organizationModel(),OrganizationCardFactory.Variant.MINI));
            }),btn("Clear",()->{contact=null;organization=null;selected.getChildren().clear();manual.clear();visible(manual,true);})));
        }
        String text(){return manual.isVisible()?manual.getText():null;}
        boolean empty(){return contact==null&&organization==null&&(text()==null||text().isBlank());}
    }
    static Integer number(TextField field){
        if(field.getText()==null||field.getText().isBlank())return null;
        int n=Integer.parseInt(field.getText().trim());if(n<0)throw new NumberFormatException();return n;
    }
    static TextField value(Object o){return new TextField(o==null?"":o.toString());}
    static TextArea notes(String text){var area=new TextArea(text==null?"":text);area.setPrefRowCount(3);area.setWrapText(true);return area;}
    static <T> void select(ComboBox<T> box,java.util.function.Predicate<T> predicate){
        box.setValue(box.getItems().stream().filter(predicate).findFirst().orElse(null));
    }
    static boolean available(Location l,String format){
        return l.active()&&(l.kind().equals("BOTH")||format==null||l.kind().equals(digital(format)?"DIGITAL":"PHYSICAL"));
    }
    ColorCodedComboBox<Location> stores(String format){
        var box=new ColorCodedComboBox<Location>(Location::name,Location::color);
        box.getItems().setAll(locations.stream().filter(l->available(l,format)).toList());return box;
    }
    static void clearItemFields(TextField title,TextArea description,TextField detail,TextField condition,
            TextField pages,TextField files,TextField qty,javafx.beans.property.ObjectProperty<?> request,ComboBox<?> link,DatePicker start,
            DatePicker end,ComboBox<String> completeness,ComboBox<String> copy){
        title.clear();description.clear();detail.clear();condition.clear();pages.clear();files.clear();qty.setText("1");
        request.setValue(null);link.setValue(null);start.setValue(null);end.setValue(null);
        completeness.setValue("UNKNOWN");copy.setValue("UNKNOWN");
    }
    static String suggestion(MaterialRequestSummaryDto r){
        return r.title()==null||r.title().isBlank()?r.materialTypeName():r.title();
    }
    static List<FulfillmentChoice> outcomes(List<RequestStatusDto> statuses){
        return Arrays.stream(FulfillmentChoice.values()).filter(choice->choice==FulfillmentChoice.UNCHANGED ||
            statuses.stream().anyMatch(status->status.active()&&!status.deleted()&&
                choice.requestStatus().orElseThrow().equalsIgnoreCase(status.systemKey()))).toList();
    }
    static String fulfillmentLabel(FulfillmentChoice choice){
        return switch(choice){
            case UNCHANGED->"Leave request unchanged";
            case PARTIAL->"Mark partially fulfilled";
            case FULFILLED->"Mark fulfilled";
        };
    }
    void receipt(Sheet s,MaterialItemDetailDto item,List<MaterialTypeDto> types,MaterialRequestSummaryDto origin){
        receiptForm(s,item,types,origin);
        s.body.lookup("#receipt-title").requestFocus();
        s.viewport.setVvalue(0);
    }
    Sheet receiptForm(Sheet s,MaterialItemDetailDto item,List<MaterialTypeDto> types,MaterialRequestSummaryDto origin){
        boolean add=item==null;
        var token=new AtomicReference<>(UUID.randomUUID());
        var versions=new HashMap<Long,byte[]>();
        for(var r:requestRows)versions.put(r.id(),r.rowVer());
        var title=value(add?null:item.name());title.setPromptText("e.g. Hospital records");
        var kind=new ColorCodedComboBox<MaterialTypeDto>(MaterialTypeDto::name,MaterialTypeDto::color);
        kind.getItems().setAll(types);
        if(!add)select(kind,t->t.id()==item.materialTypeId());
        var format=options(add?"PAPER":item.format(),"PAPER","ELECTRONIC_FILE","CD_DVD","EMAIL","PORTAL_ACCESS","PHYSICAL_OBJECT","OTHER");
        var date=new DatePicker(LocalDate.now());
        var receiver=CaseMaterialRequestsTabController.materialUser(s.stage);
        receiver.setCandidates(users);receiver.setSelectedUser(users.stream().filter(u->u.id()==actor).findFirst().orElse(null));
        var source=origin!=null?new Party(s.stage,origin.requestedFromContactId(),origin.requestedFromContactId()==null?origin.requestedFromOrganizationId():null,
            join(origin.requestedFromContactDisplayName(),origin.requestedFromOrganizationName()),origin.requestedFromText()):
            new Party(s.stage,add?null:item.sourceContactId(),add?null:item.sourceOrganizationId(),
            add?null:join(item.sourceContactDisplayName(),item.sourceOrganizationName()),add?null:item.sourceText());
        var availableLocations=locations;
        var store=stores(format.getValue());var detail=value(null);var description=notes(add?null:item.description());
        var request=new javafx.beans.property.SimpleObjectProperty<MaterialRequestSummaryDto>();
        var start=new DatePicker(add?null:item.relevantStartDate());var end=new DatePicker(add?null:item.relevantEndDate());
        var fulfillment=choices(outcomes(effectiveStatuses),CaseMaterialItemsTabController::fulfillmentLabel);
        fulfillment.setValue(FulfillmentChoice.UNCHANGED);
        fulfillment.setId("receipt-fulfillment");title.setId("receipt-title");kind.setId("receipt-type");
        date.setId("receipt-date");source.manual.setId("receipt-source");
        var outcome=field("Request fulfillment",fulfillment);
        visible(outcome,false);
        request.addListener((o,a,b)->{
            fulfillment.setValue(FulfillmentChoice.UNCHANGED);
            boolean terminal=b!=null&&MaterialItemServicePort.terminalReceipt(b.status());
            fulfillment.setDisable(terminal);
            visible(outcome,add&&b!=null);
        });
        var note=muted("This request is complete or closed. Linking leaves fulfillment unchanged.");
        note.visibleProperty().bind(fulfillment.disableProperty());note.managedProperty().bind(note.visibleProperty());
        outcome.getChildren().add(note);
        Long initial=add?(origin==null?null:Long.valueOf(origin.id())):item.materialRequestId();
        var association=requestField(request,initial,requestRows);
        if(origin!=null){
            select(kind,t->t.id()==origin.materialTypeId());
            if(kind.getValue()==null)s.feedback.setText("Suggested type unavailable. Select a material type.");
            title.setText(suggestion(origin));
            start.setValue(origin.requestedRangeStartDate());end.setValue(origin.requestedRangeEndDate());
        }
        var completeness=options(add?"UNKNOWN":item.completeness(),"UNKNOWN","COMPLETE","PARTIAL","DUPLICATE","UNUSABLE","SUPERSEDED");
        var qty=value(add?Integer.valueOf(1):item.quantityCount());var pages=value(add?null:item.pageCount());
        var files=value(add?null:item.fileCount());var condition=value(add?null:item.physicalCondition());
        var copy=options(add||item.copyKind()==null?"UNKNOWN":item.copyKind(),"UNKNOWN","ORIGINAL","COPY");
        var link=choices(links,CaseLinkDto::displayName);
        var physical=field("Physical condition",condition);var digitalFiles=field("File count",files);
        Runnable adapt=()->{
            boolean electronic=digital(format.getValue());
            visible(physical,!electronic);visible(digitalFiles,electronic||"CD_DVD".equals(format.getValue()));
            store.getItems().setAll(availableLocations.stream().filter(l->available(l,format.getValue())).toList());
            store.setValue(null);
        };
        format.valueProperty().addListener((o,a,b)->adapt.run());adapt.run();
        s.body.getChildren().add(field("Title *",title));
        s.body.getChildren().addAll(association.field(),field("Material Type *",kind));
        s.body.getChildren().add(field("Format",format));
        if(add)s.body.getChildren().addAll(field("Date received",date),field("Received by",receiver));
        s.body.getChildren().add(field("Received from",source.view));
        if(add)s.body.getChildren().addAll(field("Storage location",store),field("Location details",detail));
        s.body.getChildren().add(field("Description",description));
        VBox extra=new VBox(8);
        if(add){

            extra.getChildren().addAll(field("External link",link),btn("Clear link",()->link.setValue(null)));
            outcome.setPadding(new Insets(0,12,0,12));
            s.pinned.getChildren().add(outcome);
        }
        extra.getChildren().addAll(row(field("Relevant start",start),field("Relevant end",end)),
            field("Completeness",completeness),field("Quantity",qty),field("Original or copy",copy),
            field("Page count",pages),digitalFiles,physical);
        var more=new TitledPane("Additional Details",extra);more.setExpanded(false);s.body.getChildren().add(more);
        Consumer<Boolean> save=another->{
            if(s.busy)return;
            if(title.getText().isBlank()||kind.getValue()==null||date.getValue()==null||date.getValue().isAfter(LocalDate.now())){
                s.feedback.setText("Enter a title, material type and valid receipt date.");return;
            }
            if(start.getValue()!=null&&end.getValue()!=null&&start.getValue().isAfter(end.getValue())){
                s.feedback.setText("The end date must follow the start date.");return;
            }
            try{
                int typeId=kind.getValue().id();String fmt=format.getValue();String name=title.getText().strip();
                var n=number(qty);if(n!=null&&n==0)throw new NumberFormatException();
                String from=source.empty()?"Unknown":source.text();
                Integer fileCount=digitalFiles.isVisible()||!add?number(files):null;
                String state=physical.isVisible()||!add?condition.getText():null;
                if(add){

                    var c=new CreateMaterialItemCommand(tenant,actor,cid,request.getValue()==null?null:request.getValue().id(),typeId,
                        fmt,name,description.getText(),source.contact,source.organization,from,
                        receiver.getSelectedUser()==null?actor:receiver.getSelectedUser().id(),date.getValue().atStartOfDay(),
                        start.getValue(),end.getValue(),completeness.getValue(),n,number(pages),fileCount,detail.getText(),
                        link.getValue()==null?null:Math.toIntExact(link.getValue().externalLinkId()),state,"IN_FIRM_CUSTODY",
                        store.getValue()==null?null:store.getValue().id(),copy.getValue());
                    var selected=request.getValue();
                    if(another&&fulfillment.getValue()==FulfillmentChoice.FULFILLED){
                        s.feedback.setText("Use Save for the final item, or leave fulfillment unchanged to add another.");return;
                    }
                    var command=new Receive(c,token.get(),selected==null?null:versions.get(selected.id()),fulfillment.getValue());
                    s.run(()->api.receive(command),saved->{
                        if(saved.replayed()||!another)s.stage.close();
                        else{
                            clearItemFields(title,description,detail,condition,pages,files,qty,request,link,start,end,completeness,copy);
                            token.set(UUID.randomUUID());
                            if(selected!=null){
                                versions.put(selected.id(),saved.requestVersion());
                                request.setValue(selected);
                                start.setValue(selected.requestedRangeStartDate());end.setValue(selected.requestedRangeEndDate());
                            }
                            fulfillment.setValue(FulfillmentChoice.UNCHANGED);
                            more.setExpanded(false);
                            s.feedback.setText(saved.materialNumber()+" saved");title.requestFocus();
                        }
                        if(command.choice()==FulfillmentChoice.UNCHANGED)refreshAssociation();
                        else refreshItems();
                    },this::refreshItems);
                }else{
                    Long target=request.getValue()==null?null:Long.valueOf(request.getValue().id());
                    boolean untouched=target==null && !association.cleared().get();
                    var change=untouched||Objects.equals(target,initial)?null:new RequestAssociation(target);
                    var c=new UpdateMaterialItemCommand(tenant,actor,cid,item.id(),typeId,fmt,name,description.getText(),
                        source.contact,source.organization,from,start.getValue(),end.getValue(),completeness.getValue(),
                        n,number(pages),fileCount,state,item.rowVer(),copy.getValue(),change);
                    s.run(()->api.updateMaterialItem(c),saved->{s.stage.close();refreshItems();},()->prepare(item.id(),null));
                }
            }catch(NumberFormatException error){s.feedback.setText("Use whole numbers and a quantity of at least one.");}
        };
        Button submit=main("Save",()->save.accept(false));submit.setDefaultButton(true);
        submit.disableProperty().bind(association.picker().visibleProperty());

        if(add){
            var another=btn("Save & Add Another",()->save.accept(true));
            another.disableProperty().bind(fulfillment.valueProperty().isEqualTo(FulfillmentChoice.FULFILLED).or(association.picker().visibleProperty()));
            fulfillment.valueProperty().addListener((o,a,b)->submit.setText(b==FulfillmentChoice.FULFILLED?"Save & Fulfill":"Save"));
            s.configure(submit,another);
        }else s.configure(submit);
        return s;
    }
    void remove(long id){
        if(!admin)return;
        var s=open("Delete inventory record");
        if(s==null)return;
        var item=new AtomicReference<MaterialItemDetailDto>();
        s.start("Loading material...",()->{
            var d=item.get();
            s.body.getChildren().addAll(strong(d.name()),muted("Remove this incorrect entry? This does not record destruction."));
            var c=new SoftDeleteMaterialItemCommand(tenant,actor,cid,id,d.rowVer());
            s.configure(danger("Delete",()->s.run(()->{api.softDeleteMaterialItem(c);return true;},
                saved->{s.stage.close();refreshItems();},()->remove(id))));
        },new Lookup<>(()->fetch(id),item::set));
    }
    void action(long id,String name){
        var s=open(name.equals("Move")?"Move Material":name);
        if(s==null)return;
        var item=new AtomicReference<MaterialItemDetailDto>();
        var jobs=new ArrayList<Lookup<?>>();
        jobs.add(new Lookup<>(()->fetch(id),item::set));
        if(name.equals("Move")){
            jobs.add(new Lookup<>(this::activeLocations,v->locations=v));
            jobs.add(new Lookup<>(()->requests instanceof MaterialWorkspace remote ? remote.links(cid) : cases.listCaseLinks(cid,tenant),v->links=v));
        }else if(name.equals("Check out")||name.equals("Correct custody"))
            jobs.add(new Lookup<>(()->requests instanceof MaterialWorkspace remote ? remote.employees(cid) : tasks.loadAssignableUsers(tenant),v->users=v));
        s.start("Loading material...",()->{
            var d=item.get();
            if(!actions(d.custodyStatus()).contains(name)&&!(name.equals("Move")&&STATES.contains(d.custodyStatus()))){
                s.feedback.setText("Custody changed. Refresh and choose another action.");return;
            }
            custody(s,d,name);
        },jobs.toArray(Lookup<?>[]::new));
    }
    void custody(Sheet s,MaterialItemDetailDto d,String name){
        boolean move=name.equals("Move"),correct=name.equals("Correct custody"),destroy=name.equals("Record destruction");
        boolean disposition=destroy||name.equals("Return")||name.equals("Release");
        String target=switch(name){
            case "Return"->"RETURNED";case "Release"->"RELEASED";case "Record destruction"->"DESTROYED";
            case "Check out"->"CHECKED_OUT";case "Send to reviewer"->"WITH_REVIEWER";default->"IN_FIRM_CUSTODY";
        };

        s.body.getChildren().add(strong(d.name()));
        var store=stores(d.format());select(store,l->l.id().equals(d.storageLocationId()));
        var details=value(d.storageLocation());var link=choices(links,CaseLinkDto::displayName);
        select(link,l->Objects.equals(d.externalLinkId(),Math.toIntExact(l.externalLinkId())));
        var preserve=new CheckBox("Keep current location");preserve.setSelected(true);
        store.valueProperty().addListener((o,a,b)->preserve.setSelected(false));
        if(move)s.body.getChildren().addAll(preserve,field("Storage location",store),field("Location details",details),field("External link",link),
            btn("Clear location and link",()->{preserve.setSelected(false);store.setValue(null);link.setValue(null);details.clear();}));
        var to=choices(STATES,MaterialWindows::pretty);to.setValue(target);
        var employee=CaseMaterialRequestsTabController.materialUser(s.stage);employee.setCandidates(users);
        Party party=new Party(s.stage,null,null,null,null);var due=new DatePicker();var reason=notes(null);
        var date=new DatePicker(LocalDate.now());var method=options("IN_PERSON","IN_PERSON","MAIL","EMAIL","PHONE","FAX","PORTAL","OTHER");
        var tracking=value(null);var notes=notes(null);
        if(correct)s.body.getChildren().addAll(field("Corrected state",to),field("Reason *",reason));
        if(disposition){
            if(!destroy)s.body.getChildren().add(field("Recipient *",party.view));
            else method.setValue("OTHER");
            s.body.getChildren().addAll(field("Disposition date",date),field("Method",method));
            if(!destroy)s.body.getChildren().add(field("Tracking number",tracking));
            s.body.getChildren().add(field("Notes",notes));
        }else if(!move){
            var user=field("Employee *",employee);var reviewer=field("Reviewer *",party.view);var expected=field("Expected return",due);
            s.body.getChildren().addAll(user,reviewer,expected);
            Runnable adapt=()->{visible(user,to.getValue().equals("CHECKED_OUT"));visible(reviewer,to.getValue().equals("WITH_REVIEWER"));
                visible(expected,user.isVisible()||reviewer.isVisible());};
            to.valueProperty().addListener((o,a,b)->adapt.run());adapt.run();
        }
        Runnable save=()->{
            Supplier<MaterialItemDetailDto> operation;
            if(move){
                var c=new ChangeMaterialItemLocationCommand(tenant,actor,cid,d.id(),details.getText(),
                    link.getValue()==null?null:Math.toIntExact(link.getValue().externalLinkId()),d.rowVer(),
                    preserve.isSelected()?d.storageLocationId():store.getValue()==null?null:store.getValue().id());
                operation=()->api.changeMaterialItemLocation(c);
            }else if(disposition){
                if((!destroy&&party.empty())||date.getValue()==null||date.getValue().isBefore(d.receivedAt().toLocalDate())||date.getValue().isAfter(LocalDate.now())){
                    s.feedback.setText("Check the recipient and disposition date.");return;
                }
                if(!confirm(s.stage,name,destroy?"Record physical destruction. The inventory record and history will remain.":"Record final disposition of this material."))return;
                var when=date.getValue().atStartOfDay();if(when.isBefore(d.receivedAt()))when=d.receivedAt();
                var c=new ReleaseOrReturnMaterialItemCommand(tenant,actor,cid,d.id(),target,when,party.contact,party.organization,
                    party.text(),method.getValue(),notes.getText(),d.rowVer(),tracking.getText());
                operation=()->api.releaseOrReturnMaterialItem(c);
            }else{
                boolean check=to.getValue().equals("CHECKED_OUT"),review=to.getValue().equals("WITH_REVIEWER");
                if(check&&employee.getSelectedUser()==null||review&&party.empty()||correct&&reason.getText().isBlank()
                    ||(check||review)&&due.getValue()!=null&&due.getValue().isBefore(LocalDate.now())){
                    s.feedback.setText("Check the holder, return date and required fields.");return;
                }
                var c=new Transfer(tenant,actor,cid,d.id(),to.getValue(),check?employee.getSelectedUser().id():null,
                    review?party.contact:null,review?party.organization:null,review?party.text():null,
                    check||review?due.getValue():null,correct?reason.getText():null,d.rowVer());
                operation=()->api.transfer(c);
            }
            s.run(operation,saved->{s.stage.close();refreshItems();},()->detail(d.id(),s.stage.getOwner()));
        };
        s.configure(destroy?danger(name,save):main(name,save));
    }
    String userName(Integer id){
        if(id==null)return null;
        return users.stream().filter(u->u.id()==id).map(CaseTaskService.AssignableUserOption::displayName).findFirst().orElse("User "+id);
    }
    void showPerson(VBox box,String label,Integer id,String name,String color){
        var u=users.stream().filter(v->Objects.equals(v.id(),id)).findFirst().orElse(null);
        if((name==null||name.isBlank())&&u==null){info(box,label,userName(id));return;}
        var node=MaterialItemCardFactory.person(id,name==null||name.isBlank()?u.displayName():name,u==null?color:u.color(),openUser);
        if(node!=null)box.getChildren().add(field(label,node));
    }
    void showParty(VBox box,String label,Integer contact,Integer org,String name){
        var node=MaterialItemCardFactory.party(contact,org,name,openContact,openOrganization);
        if(node!=null)box.getChildren().add(field(label,node));
        else if(contact!=null||org!=null)info(box,label,contact!=null?"Contact #"+contact:"Organization #"+org);
    }
    void detail(long id){
        detail(id,owner());
    }
    void detail(long id,Window parent){
        var s=open("Material details",parent);
        if(s==null)return;
        var item=new AtomicReference<MaterialItemDetailDto>();
        s.start("Loading material details...",()->showRecord(s,item.get()),new Lookup<>(()->fetch(id),item::set));
    }
    void showRecord(Sheet s,MaterialItemDetailDto d){
        s.cancelReads();s.configure();s.feedback.setText("");
        var body=s.body;body.getChildren().clear();
        var summary=rows.stream().filter(i->i.id()==d.id()).map(MaterialItemSummaryDto::card).filter(Objects::nonNull).findFirst().orElse(null);
        body.getChildren().addAll(strong(d.name()),row(title(d.materialNumber()),btn("Copy number",()->{
            var content=new javafx.scene.input.ClipboardContent();content.putString(d.materialNumber());
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
        })),strong("General"));
        info(body,"Type",d.materialTypeName());info(body,"Format",pretty(d.format()));info(body,"Description",d.description());
        info(body,"Quantity",d.quantityCount());info(body,"Copy",pretty(d.copyKind()));info(body,"Condition",d.physicalCondition());
        info(body,"Pages",d.pageCount());info(body,"Files",d.fileCount());info(body,"Completeness",pretty(d.completeness()));
        body.getChildren().add(strong("Receipt"));
        if(d.receivedAt()!=null)info(body,"Received",d.receivedAt().format(DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a")));
        var by=new VBox();
        Runnable renderUsers=()->{
            by.getChildren().clear();
            showPerson(by,"Received by",d.receivedByUserId(),d.receivedByDisplayName(),summary==null?null:summary.receiverColor());
        };
        renderUsers.run();body.getChildren().add(by);
        showParty(body,"Received from",d.sourceContactId(),d.sourceOrganizationId(),
            join(d.sourceContactDisplayName(),d.sourceOrganizationName(),d.sourceText()));
        info(body,"Relevant start",d.relevantStartDate());info(body,"Relevant end",d.relevantEndDate());
        if(d.materialRequestId()!=null)info(body,"Request",join("#"+d.materialRequestId(),d.materialRequestTitle()));
        if(d.materialRequestId()!=null && openRequest!=null)body.getChildren().add(btn("View request",()->{
            s.stage.close();openRequest.accept(d.materialRequestId());
        }));
        body.getChildren().add(btn(d.materialRequestId()==null?"Link request":"Change request",()->changeRequest(s,d)));
        body.getChildren().add(strong("Location and custody"));info(body,"Status",pretty(d.custodyStatus()));
        info(body,"Location",join(summary==null?null:summary.location(),d.storageLocation()));
        info(body,"Link",d.externalLinkDisplayName());
        var holder=new VBox();body.getChildren().add(holder);
        Runnable renderHolder=()->{
            holder.getChildren().clear();
            String name=summary==null?d.holderText():summary.holder();
            if(d.holderUserId()!=null)showPerson(holder,"Held by",d.holderUserId(),name,null);
            else showParty(holder,"Held by",d.holderContactId(),d.holderOrganizationId(),name);
        };
        renderHolder.run();
        info(body,"Expected back",d.expectedReturnDate());
        if(d.returnedOrReleasedAt()!=null){
            body.getChildren().add(strong("Disposition"));info(body,"Date",d.returnedOrReleasedAt());
            showParty(body,"Recipient",d.returnedOrReleasedToContactId(),d.returnedOrReleasedToOrganizationId(),join(d.returnedOrReleasedToContactDisplayName(),d.returnedOrReleasedToOrganizationName(),d.returnedOrReleasedToText()));
            showPerson(body,"Recorded by",d.dispositionByUserId(),null,null);info(body,"Method",pretty(d.returnReleaseMethod()));
            info(body,"Tracking",d.trackingNumber());info(body,"Notes",d.returnReleaseNotes());
        }
        var events=new VBox(8);Button more=btn("Load history",()->{});
        body.getChildren().addAll(strong("Custody history"),events,more);
        more.setOnAction(e->history(s,d,events,more,0));
        more.setDisable(true);
        if(!users.isEmpty())history(s,d,events,more,0);
        else s.secondary(()->requests instanceof MaterialWorkspace remote ? remote.employees(cid) : tasks.loadAssignableUsers(tenant),people->{users=people;renderUsers.run();renderHolder.run();history(s,d,events,more,0);},
            ()->history(s,d,events,more,0));
    }
    void changeRequest(Sheet s,MaterialItemDetailDto d){
        s.start("Loading associated requests...",()->{
            var search=value(null);search.setPromptText("Search requests");
            var options=CaseMaterialItemsTabController.<MaterialRequestSummaryDto>cardList(CaseMaterialItemsTabController::requestCard);
            options.setPrefHeight(420);options.setPlaceholder(muted("No matching requests"));
            Runnable filter=()->{
                options.getItems().setAll(requestRows.stream().filter(r->requestLabel(r).toLowerCase(Locale.ROOT)
                    .contains(search.getText().strip().toLowerCase(Locale.ROOT))).toList());
                options.getItems().stream().filter(r->Objects.equals(r.id(),d.materialRequestId())).findFirst()
                    .ifPresent(r->{options.getSelectionModel().select(r);options.scrollTo(r);});
            };
            search.textProperty().addListener(o->filter.run());filter.run();
            var box=options.getSelectionModel().selectedItemProperty();
            s.body.getChildren().addAll(strong("Associated Request"),search,options);
            var save=main("Link request",()->{
                var target=box.getValue();
                if(target==null||Objects.equals(target.id(),d.materialRequestId()))return;
                var c=new LinkMaterialItemToRequestCommand(tenant,actor,cid,d.id(),target.id(),d.rowVer());
                s.run(()->api.linkMaterialItemToRequest(c),r->{refreshAssociation();showRecord(s,r);},()->detail(d.id(),s.stage.getOwner()));
            });
            save.disableProperty().bind(box.map(r->Objects.equals(r.id(),d.materialRequestId())).orElse(true));
            s.configure(save,btn("Back",()->showRecord(s,d)));
            if(d.materialRequestId()!=null)s.footer.getChildren().add(btn("Unlink request",()->{
                var c=new UnlinkMaterialItemFromRequestCommand(tenant,actor,cid,d.id(),d.rowVer());
                s.run(()->api.unlinkMaterialItemFromRequest(c),r->{refreshAssociation();showRecord(s,r);},()->detail(d.id(),s.stage.getOwner()));
            }));
        },new Lookup<>(this::allRequests,v->requestRows=v));
    }
    static String prop(com.google.gson.JsonObject obj,String key){
        return obj.has(key)&&!obj.get(key).isJsonNull()?obj.get(key).getAsString():null;
    }
    static String ref(com.google.gson.JsonObject o,String key,String label){
        String value=prop(o,key);return value==null?null:label+" "+value;
    }
    String snapshot(String json){
        if(json==null||json.isBlank())return "";
        var o=com.google.gson.JsonParser.parseString(json).getAsJsonObject();
        String user=prop(o,"HolderUserId");
        return join(pretty(prop(o,"CustodyStatus")),prop(o,"LocationName"),prop(o,"StorageLocation"),
            user==null?null:userName(Integer.valueOf(user)),prop(o,"HolderText"),ref(o,"HolderContactId","Contact"),
            ref(o,"HolderOrganizationId","Organization"),ref(o,"ExternalLinkId","Link"));
    }
    void history(Sheet s,MaterialItemDetailDto d,VBox events,Button more,long after){
        more.setText("Loading history...");more.setDisable(true);
        s.secondary(()->api.history(cid,d.id(),tenant,after),batch->{
            more.setDisable(false);
            if(batch.isEmpty()&&after==0)events.getChildren().add(muted("No recorded custody events."));
            for(var event:batch){
                var cell=surface();cell.getChildren().addAll(strong(pretty(event.type())),muted(event.effectiveAt().format(DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a"))));
                showPerson(cell,"Recorded by",event.actor(),null,null);
                try{
                    info(cell,"Before",snapshot(event.previousState()));info(cell,"After",snapshot(event.newState()));
                    var o=com.google.gson.JsonParser.parseString(event.newState()).getAsJsonObject();
                    info(cell,"Expected back",prop(o,"ExpectedReturnDate"));info(cell,"Method",pretty(prop(o,"ReturnReleaseMethod")));
                    info(cell,"Recipient",join(prop(o,"ReturnedOrReleasedToText"),ref(o,"ReturnedOrReleasedToContactId","Contact"),ref(o,"ReturnedOrReleasedToOrganizationId","Organization")));
                    info(cell,"Tracking",prop(o,"TrackingNumber"));info(cell,"Notes",prop(o,"ReturnReleaseNotes"));
                    if("CORRECTION".equals(event.type())){info(cell,"Reason",prop(o,"CorrectionReason"));info(cell,"Corrects event",event.correctsEventId());}
                }catch(RuntimeException malformed){cell.getChildren().add(muted("Event details unavailable."));}
                events.getChildren().add(cell);
            }
            visible(more,batch.size()==100);
            if(batch.size()==100){more.setText("More history");more.setOnAction(e->history(s,d,events,more,batch.get(99).eventId()));}
        },()->{more.setDisable(false);more.setText("Retry history");});
    }
}

final class MaterialsUi { private MaterialsUi(){}
    static Label title(String s){Label l=new Label(s);l.setStyle("-fx-font-size:16px;-fx-font-weight:bold;");return l;} static Label strong(String s){Label l=new Label(s);l.setStyle("-fx-font-weight:bold;");l.setWrapText(true);return l;} static Label muted(String s){Label l=new Label(s);l.setStyle("-fx-opacity:.75;");l.setWrapText(true);return l;} static Label pill(String s){Label l=new Label(s);l.getStyleClass().add("shale-status-pill");return l;} static Label line(String k,String v){Label l=new Label(k+": "+v);l.setWrapText(true);return l;} static Label text(String k,String v){return line(k,nvl(v,"Not provided"));} static Button primary(String s){return ActionButtonFactory.primary(s,null);} static VBox card(){VBox v=new VBox(6);v.setPadding(new Insets(10));v.getStyleClass().addAll("shale-card","entity-card");return v;} static VBox section(Label t,Button b,Label s,VBox list){HBox h=new HBox(8,t,new Region(),b);HBox.setHgrow(h.getChildren().get(1),Priority.ALWAYS);h.setAlignment(Pos.CENTER_LEFT);ScrollPane sp=new ScrollPane(list);sp.setFitToWidth(true);VBox v=new VBox(10,h,s,sp);VBox.setVgrow(sp,Priority.ALWAYS);v.setPadding(new Insets(10));v.getStyleClass().add("shale-surface-section");return v;} static VBox section(Label t,Label s,VBox list){ScrollPane sp=new ScrollPane(list);sp.setFitToWidth(true);VBox v=new VBox(10,t,s,sp);VBox.setVgrow(sp,Priority.ALWAYS);v.setPadding(new Insets(10));v.getStyleClass().add("shale-surface-section");return v;} static void show(Label l,String s){l.setText(s);l.setVisible(true);l.setManaged(true);} static void hide(Label l){l.setVisible(false);l.setManaged(false);} static Dialog<Void> dialog(String t){Dialog<Void>d=new Dialog<>();d.setTitle(t);d.getDialogPane().setPrefSize(720,620);return d;} static void button(Dialog<?>d,ButtonType t,Runnable r){Node n=d.getDialogPane().lookupButton(t);n.addEventFilter(javafx.event.ActionEvent.ACTION,e->{e.consume();r.run();});} static String trim(String s){return s==null?null:s.trim();} static String nvl(String s,String v){return s==null||s.isBlank()?v:s;} static String fmt(LocalDateTime t){return t==null?"Not set":t.format(DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a"));} static String fmt(LocalDate d){return d==null?"Not set":d.toString();} static String source(String c,String o,String t){return nvl(c,nvl(o,nvl(t,"Not provided")));} static String val(Object o){return o==null?"—":o.toString();} static Integer num(TextField f){try{String s=f.getText();return s==null||s.isBlank()?null:Integer.valueOf(s.trim());}catch(Exception e){return null;}} static Integer nonneg(TextField f){Integer n=num(f);return n==null?null:Math.max(0,n);} static LocalDateTime at(LocalDate d){return d==null?null:d.atStartOfDay();} static LocalDate toDate(LocalDateTime d){return d==null?null:d.toLocalDate();} static GridPane grid(){GridPane g=new GridPane();g.setHgap(10);g.setVgap(8);g.setPadding(new Insets(12));ColumnConstraints labels=new ColumnConstraints(132,132,132);labels.setHgrow(Priority.NEVER);ColumnConstraints controls=new ColumnConstraints();controls.setHgrow(Priority.ALWAYS);controls.setFillWidth(true);g.getColumnConstraints().setAll(labels,controls);return g;} static void add(GridPane g,int r,String label,Node n){Label l=new Label(label);l.setWrapText(false);l.setMinWidth(Region.USE_PREF_SIZE);g.add(l,0,r);g.add(n,1,r);}
}
