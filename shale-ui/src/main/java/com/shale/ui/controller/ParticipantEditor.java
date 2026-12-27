package com.shale.ui.controller;

import com.shale.contracts.SuggestionBounds;

import com.shale.core.dto.*;
import com.shale.core.service.CaseServicePort;
import com.shale.core.service.CaseServicePort.*;
import com.shale.core.service.OrganizationServicePort;
import com.shale.core.service.PartyAssignments.*;
import com.shale.contracts.*;
import com.shale.ui.component.ColorCodedComboBox;
import com.shale.ui.component.dialog.*;
import com.shale.ui.component.factory.*;
import com.shale.ui.state.AppState;
import com.shale.ui.theme.ThemeManager;
import com.shale.ui.util.*;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Insets;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.*;
import javafx.util.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

import static com.shale.ui.util.ControlStyles.Purpose.*;

/** One staged editor. Search results carry typed identities, never names as keys. */
final class ParticipantEditor {
    private enum Type { TEAM, CONTACT, ORGANIZATION }
    private record Hit(Type type,int id,String name,String email,String phone,String color) {
        Entity entity() { return new Entity(Kind.valueOf(type.name()),id); }
        static Hit external(CasePartyDto p) {
            return new Hit(p.getContactId()!=null?Type.CONTACT:Type.ORGANIZATION,
                    Math.toIntExact(p.getContactId()!=null?p.getContactId():p.getOrganizationId()),
                    p.getDisplayName(),p.getEmail(),p.getPhone(),null);
        }
    }
    private record Data(Catalog catalog,List<Entry> entries,List<CaseRecords.UserRow> users,
                        List<CaseTeamMembershipDto> team,List<CaseTeamRoleDefinitionDto> definitions) {}
    private final Stage stage=new Stage();
    private final VBox body=new VBox(10), results=new VBox(6);
    private final Label status=new Label();
    private final BorderPane root=new BorderPane();
    private final TextField search=new TextField();
    private final TextArea notes=new TextArea();
    private final PauseTransition debounce=new PauseTransition(Duration.millis(240));
    private final List<Assignment> assigned=new ArrayList<>();
    private final Button save, another;
    private final AppState app;
    private final Context ctx;
    private final CaseServicePort service;
    private final IntFunction<List<CaseRecords.UserRow>> usersForTenant;
    private final com.shale.contracts.ParticipantView.Remote remote;
    private final ContactRecords contacts;
    private final OrganizationRows organizations;
    private final OrganizationServicePort organizationService;
    private final Executor executor;
    private final CaseTeamRoleManagementLauncher manager;
    private final Runnable refresh;
    private int generation;
    private boolean busy,dirty;
    private Data data;
    private Hit selected;
    private Entry previous;
    private Side side;
    private CaseTeamEditorState team;
    private CaseTeamEditorState.Member member;
    private Type type;
    private ParticipantGroups.Key initial;

    ParticipantEditor(Window owner,AppState app,long caseId,CaseServicePort service,IntFunction<List<CaseRecords.UserRow>> usersForTenant,ContactRecords contacts,
            OrganizationRows organizations,OrganizationServicePort organizationService,Executor executor,
            CaseTeamRoleManagementLauncher manager,CasePartyDto existing,ParticipantGroups.Key initial,Runnable refresh) {
        this(owner,app,caseId,service,usersForTenant,contacts,organizations,organizationService,executor,
                manager,existing,initial,refresh,null);
    }

    ParticipantEditor(Window owner,AppState app,long caseId,CaseServicePort service,IntFunction<List<CaseRecords.UserRow>> usersForTenant,ContactRecords contacts,
            OrganizationRows organizations,OrganizationServicePort organizationService,Executor executor,
            CaseTeamRoleManagementLauncher manager,CasePartyDto existing,ParticipantGroups.Key initial,Runnable refresh, com.shale.contracts.ParticipantView.Remote remote) {
        this.remote=remote;
        this.app=app;
        this.initial=initial;
        this.ctx=new Context(app.getShaleClientId(),app.getUserId(),caseId);
        this.service=service;
        this.usersForTenant=usersForTenant;
        this.contacts=contacts;
        this.organizations=organizations;
        this.organizationService=organizationService;
        this.executor=executor;
        this.manager=manager;
        this.refresh=refresh;
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle(existing==null?"Add Party":"Edit Party");
        body.setPadding(new Insets(16));
        root.getStyleClass().add("party-window-shell");
        ScrollPane scroll=new ScrollPane(body);
        scroll.getStyleClass().add("party-window-scroll");
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        root.setCenter(scroll);
        status.setWrapText(true);
        save=button("Save",PRIMARY,()->save(false));
        another=button("Save & Add Another",SECONDARY,()->save(true));
        Button cancel=button("Cancel",SECONDARY,()->{if(discard())stage.close();});
        cancel.setCancelButton(true);
        VBox footer=new VBox(8,status,new FlowPane(8,6,cancel,another,save));
        footer.getStyleClass().addAll("party-window-root","participant-surface");
        footer.setPadding(new Insets(12));
        root.setBottom(footer);
        for(Control control:List.of(search,notes)) ControlStyles.formControl(control);
        notes.setAccessibleText("Case-specific notes");
        notes.setPrefRowCount(3);
        notes.setWrapText(true);
        notes.textProperty().addListener((o,a,b)->dirty=true);
        search.setPromptText("Search users, contacts and organizations");
        search.setAccessibleText(search.getPromptText());
        search.textProperty().addListener((o,a,b)->schedule());
        debounce.setOnFinished(e->query());
        Scene scene=new Scene(root);
        ThemeManager.application().register(scene);
        stage.setScene(scene);
        stage.setOnCloseRequest(e->{if(busy || !discard())e.consume();});
        stage.setOnHidden(e->{generation++;debounce.stop();ThemeManager.application().unregister(scene);});
        WindowSizingUtil.sizeModalStage(stage,owner,720,670,460,380);
        stage.show();
        reload(existing==null?null:Hit.external(existing),existing==null?0:existing.getId());
    }

    private static Button button(String text,ControlStyles.Purpose purpose,Runnable run) {
        return ActionButtonFactory.semantic(text,e->run.run(),purpose,ControlStyles.Size.SMALL);
    }

    private boolean discard() {
        return !dirty || AppDialogs.showConfirmation(stage,"Discard changes","Discard staged assignment changes?",
                "Directory entries already created will remain.","Discard",AppDialogs.DialogActionKind.DANGER);
    }

    private <T> void work(Supplier<T> task,Consumer<T> done) {
        if(busy)return;
        generation++;
        busy=true;
        root.setDisable(true);
        status.setText("Working…");
        CompletableFuture.supplyAsync(task,executor).whenComplete((value,error)->Platform.runLater(()->{
            if(!stage.isShowing())return;
            busy=false;
            root.setDisable(false);
            status.setText("");
            if(error==null) done.accept(value);
            else status.setText("Could not complete the change. Check access and reload if the case changed.");
        }));
    }

    private void reload(Hit hit,long id) {
        work(()->{
            if(remote!=null) {
                var view=remote.participants(Math.toIntExact(ctx.caseId()));
                return new Data(view.catalog(),view.entries(),view.users(),view.team(),view.roles());
            }
            return new Data(service.partyCatalog(ctx.tenant(),ctx.actor()),service.participants(ctx),
                usersForTenant.apply(ctx.tenant()),service.listCaseTeamMemberships(ctx.tenant(),ctx.actor(),ctx.caseId()),
                service.listAssignableTeamRoles(ctx.tenant(),ctx.actor()));},loaded->{
            data=loaded;
            if(hit==null) browse();
            else if(id!=0 && loaded.entries.stream().noneMatch(e->e.id()==id)) {
                status.setText("This legacy association needs review before editing.");
                save.setDisable(true);
                another.setDisable(true);
            } else select(hit);
        });
    }

    private void browse() {
        dirty=false;
        selected=null;
        status.setText("");
        save.setDisable(true);
        another.setDisable(true);
        search.clear();
        type=ParticipantGroups.TEAM.equals(initial)?Type.TEAM:null;
        var tabs=new FlowPane(6,6);
        ToggleGroup group=new ToggleGroup();
        String[] names={"All","Team Members","Contacts","Organizations"};
        for(int i=0;i<names.length;i++) {
            Type choice=i==0?null:Type.values()[i-1];
            ToggleButton b=new ToggleButton(names[i]);
            ControlStyles.apply(b,SECONDARY,ControlStyles.Size.SMALL);
            b.setToggleGroup(group);
            b.setSelected(choice==type);
            b.setOnAction(e->{b.setSelected(true);type=choice;schedule();});
            tabs.getChildren().add(b);
        }
        body.getChildren().setAll(search,tabs,new FlowPane(8,6,button("+ New Contact",SECONDARY,this::newContact),
                button("+ New Organization",SECONDARY,this::newOrganization)),results);
        search.requestFocus();
        schedule();
    }

    private void schedule() {
        generation++;
        results.getChildren().clear();
        debounce.playFromStart();
    }

    private void query() {
        if(selected!=null || data==null || busy)return;
        int ticket=generation;
        String q=search.getText().strip();
        Type mode=type;
        var users=data.users;
        status.setText("Searching…");
        CompletableFuture.supplyAsync(()->{
            List<Hit> found=new ArrayList<>();
            if(mode==null || mode==Type.TEAM) users.stream().filter(u->u.displayName()!=null &&
                    u.displayName().toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT))).limit(5)
                    .forEach(u->found.add(new Hit(Type.TEAM,u.id(),u.displayName(),null,null,u.color())));
            if(remote!=null && !q.isBlank()) {
                if(mode==null || mode==Type.CONTACT)
                    for(var c:remote.participantChoices(q,false).entries())
                        found.add(new Hit(Type.CONTACT,c.id(),c.name(),c.email(),c.phone(),null));
                if(mode==null || mode==Type.ORGANIZATION)
                    for(var o:remote.participantChoices(q,true).entries())
                        found.add(new Hit(Type.ORGANIZATION,o.id(),o.name(),o.email(),o.phone(),null));
                return found;
            }
            if(!q.isBlank() && contacts!=null && (mode==null || mode==Type.CONTACT))
                for(var c:contacts.searchContacts(ctx.tenant(),q,new SuggestionBounds(5)))
                    found.add(new Hit(Type.CONTACT,c.id(),c.displayName(),c.email(),c.phone(),null));
            if(!q.isBlank() && organizations!=null && (mode==null || mode==Type.ORGANIZATION))
                for(var o:organizations.searchOrganizations(q,new SuggestionBounds(5)))
                    found.add(new Hit(Type.ORGANIZATION,o.getId(),o.getName(),o.getEmail(),o.getPhone(),null));
            return found;
        },executor).whenComplete((found,error)->Platform.runLater(()->{
            if(ticket!=generation || selected!=null || !stage.isShowing())return;
            results.getChildren().clear();
            if(error!=null){status.setText("Search unavailable. Please try again.");return;}
            status.setText(found.isEmpty()?q.isBlank()?"Type a name to search.":"No matches. Create a contact or organization above.":"");
            for(Hit hit:found) {
                Entry entry=entry(hit);
                boolean exists=hit.type==Type.TEAM ? data.team.stream().anyMatch(m->m.userId()==hit.id) : entry!=null;
                String action=entry!=null && entry.removed()?"Restore":exists?"Already on case · Edit":"Choose";
                Button choose=button(action,SECONDARY,()->select(hit));
                choose.setAccessibleText(action+" "+hit.name);
                results.getChildren().add(new VBox(4,card(hit),choose));
            }
        }));
    }

    private Entry entry(Hit hit) {
        return hit.type==Type.TEAM ? null : data.entries.stream().filter(e->e.value().entity().equals(hit.entity()))
                .min(Comparator.comparing(Entry::removed)).orElse(null);
    }

    private Node card(Hit h) {
        Node card=switch(h.type) {
            case TEAM -> new UserCardFactory(i->{}).create(new UserCardFactory.UserCardModel(h.id,h.name,h.color,null),UserCardFactory.Variant.MINI);
            case CONTACT -> new ContactCardFactory(i->{}).create(new ContactCardFactory.ContactCardModel(h.id,h.name,null,h.email,h.phone,List.of()),ContactCardFactory.Variant.MINI);
            case ORGANIZATION -> new OrganizationCardFactory(i->{}).create(new OrganizationCardFactory.OrganizationCardModel(
                    h.id,h.name,null,null,h.phone,h.email,null,null,null,null,null,null,null,null,h.color),OrganizationCardFactory.Variant.MINI);
        };
        card.setMouseTransparent(true);
        return new VBox(2,new Label(switch(h.type){case TEAM->"Team member";case CONTACT->"Contact";case ORGANIZATION->"Organization";}),card);
    }

    private void select(Hit hit) {
        generation++;
        debounce.stop();
        selected=hit;
        previous=entry(hit);
        if(previous!=null && previous.removed()) {
            if(!AppDialogs.showConfirmation(stage,"Restore party","Restore this participant and saved roles?",
                    "Historical roles will be retained. Review them after restoration.","Restore",AppDialogs.DialogActionKind.PRIMARY)) {
                browse();return;
            }
            Change change=new Change(ctx,Operation.RESTORE,previous.id(),previous.version(),null);
            work(()->{service.changeParticipant(change);return true;},ok->{refresh.run();reload(hit,0);});
            return;
        }
        assigned.clear();
        notes.clear();
        side=null;
        if(previous==null && initial!=null) {
            side=data.catalog.effectiveSides().stream().map(data.catalog.sides()::get).filter(Side::active)
                    .filter(d->initial.id().equals("side:"+Objects.requireNonNullElse(d.key(),"#"+d.id()))).findFirst().orElse(null);
        }
        if(previous!=null) {
            assigned.addAll(previous.value().roles());
            notes.setText(previous.value().notes());
            side=data.catalog.sides().get(previous.value().defaultId());
        }
        if(hit.type==Type.TEAM) {
            team=new CaseTeamEditorState(data.users,data.team,data.definitions);
            member=team.addMember(new CaseRecords.UserRow(hit.id,hit.name,hit.color));
        }
        dirty=false;
        render();
    }

    private void render() {
        status.setText("");
        body.getChildren().setAll(card(selected),button("Change",GHOST,()->{if(discard()) browse();}));
        save.setDisable(false);
        another.setDisable(false);
        if(selected.type==Type.TEAM) internal(); else external();
    }

    private <T> void picker(List<T> source,Function<T,String> label,Function<T,String> color,Consumer<T> action) {
        TextField field=ControlStyles.formControl(new TextField());
        field.setPromptText("Find a role");
        field.setAccessibleText(field.getPromptText());
        var combo=new ColorCodedComboBox<>(label,color);
        combo.setMaxWidth(Double.MAX_VALUE);
        combo.setAccessibleText("Add role");
        Consumer<String> update=q->{
            combo.getItems().setAll(source.stream().filter(t->label.apply(t).toLowerCase(Locale.ROOT)
                    .contains(q.strip().toLowerCase(Locale.ROOT))).toList());
            combo.setPromptText(combo.getItems().isEmpty()?"No matching roles":"Add role");
            combo.setDisable(combo.getItems().isEmpty());
            if(field.isFocused() && !combo.isDisabled())combo.show();
        };
        update.accept("");
        field.textProperty().addListener((o,a,b)->update.accept(b));
        field.setOnAction(e->{combo.requestFocus();combo.show();});
        combo.setOnAction(e->{if(combo.getValue()!=null){dirty=true;action.accept(combo.getValue());}});
        body.getChildren().addAll(field,combo);
    }

    private void internal() {
        if(member.primaryAssistant()) body.getChildren().add(new Label("Primary Legal Assistant · Required"));
        for(int id:member.roleIds()) {
            var role=team.definition(id);
            String name=role==null ? member.persistedRoles().stream().filter(r->r.roleDefinitionId()==id)
                    .map(CaseTeamMemberRoleDto::name).findFirst().orElse("Historical role") : role.name();
            boolean required=team.required(member,id);
            Label title=new Label(name+(required?" · Required":role==null || !role.active()?" · Historical":""));
            FlowPane row=new FlowPane(8,4,title);
            if(required) title.setTooltip(new Tooltip("Change the dedicated assignment in Overview first."));
            else row.getChildren().add(button("Remove role",GHOST,()->{team.removeRole(selected.id,id);dirty=true;render();}));
            body.getChildren().add(row);
        }
        picker(team.availableRoles(selected.id),CaseTeamRoleDefinitionDto::name,CaseTeamRoleDefinitionDto::color,
                role->{team.addRole(selected.id,role.id());render();});
        if(app.isAdmin() && manager!=null) body.getChildren().add(button("Manage Roles",SECONDARY,()->{
            if(dirty){status.setText("Save or discard staged changes before managing team roles.");return;}
            manager.open(stage,ctx.tenant(),ctx.actor(),result->{if(result.changed())reload(selected,0);});
        }));
    }

    private ColorCodedComboBox<Side> sides(Long value,boolean inherit) {
        var box=new ColorCodedComboBox<Side>(s->s.name()+(s.active()?"":" (Inactive)"),Side::color);
        box.setPromptText("Select affiliation");
        box.setAccessibleText(inherit?"Role affiliation":"Default affiliation, required");
        if(inherit)box.getItems().add(new Side(0,null,"Inherit default","#64748B","",0,true));
        data.catalog.effectiveSides().stream().map(data.catalog.sides()::get).filter(Side::active)
                .sorted(Comparator.comparingInt(Side::order).thenComparing(Side::name)).forEach(box.getItems()::add);
        if(value!=null) box.setValue(data.catalog.sides().get(value));
        else if(inherit)box.getSelectionModel().selectFirst();
        return box;
    }

    private void external() {
        Catalog cat=data.catalog;
        var defaultSide=sides(side==null?null:side.id(),false);
        defaultSide.setOnAction(e->{side=defaultSide.getValue();dirty=true;render();});
        body.getChildren().addAll(new Label("Default affiliation (required)"),defaultSide);
        for(Assignment a:assigned) {
            Role role=cat.roles().get(a.roleId());
            boolean historical=!cat.effectiveRoles().contains(role.id()) || !role.accepts(selected.entity().kind());
            Label title=new Label(role.name()+(!role.active()?" · Inactive":historical?" · Historical":""));
            var override=sides(a.overrideId(),true);
            override.setAccessibleText("Affiliation for "+role.name());
            override.setOnAction(e->{
                Side choice=override.getValue();
                if(choice==null)return;
                assigned.set(assigned.indexOf(a),new Assignment(a.roleId(),choice.id()==0?null:choice.id()));
                dirty=true;
                render();
            });
            FlowPane row=new FlowPane(8,5,title,override,button("Remove role",GHOST,()->{assigned.remove(a);dirty=true;render();}));
            if(a.overrideId()==null)cat.suggestion(a.roleId(),side==null?0:side.id()).ifPresent(s->
                    row.getChildren().add(button("Use "+s.name()+" for this role",SECONDARY,()->{
                        assigned.set(assigned.indexOf(a),new Assignment(a.roleId(),s.id()));dirty=true;render();
                    })));
            body.getChildren().add(row);
        }
        picker(cat.choices(selected.entity().kind(),assigned,""),Role::name,Role::color,role->{
            assigned.add(new Assignment(role.id(),null));render();
        });
        body.getChildren().addAll(new Label("Case-specific notes"),notes);
        if(app.isAdmin())body.getChildren().add(new FlowPane(8,4,button("Manage Roles",SECONDARY,()->manage(true)),
                button("Manage Affiliations",SECONDARY,()->manage(false))));
    }

    private void manage(boolean roles) {
        PartyCatalogEditor.open(stage,service,ctx.tenant(),ctx.actor(),roles,executor,()->work(
                ()->service.partyCatalog(ctx.tenant(),ctx.actor()),catalog->{
                    data=new Data(catalog,data.entries,data.users,data.team,data.definitions);
                    if(side!=null)side=catalog.sides().get(side.id());
                    render();
                }));
    }

    private void save(boolean more) {
        if(busy || selected==null)return;
        Runnable write;
        if(selected.type==Type.TEAM) {
            var desired=team.members().stream().map(m->new CaseTeamUpdateMember(m.membershipId(),m.user().id(),
                    m.rowVer(),List.copyOf(m.roleIds()))).toList();
            var command=new CaseTeamUpdateCommand(ctx.tenant(),ctx.actor(),ctx.caseId(),desired,data.team);
            write=()->service.updateCaseTeam(command);
        } else {
            if(side==null){status.setText("Choose a default affiliation.");return;}
            var value=new Participation(selected.entity(),side.id(),assigned,notes.getText());
            try {data.catalog.validate(previous==null?null:previous.value(),value);}
            catch(IllegalArgumentException problem){status.setText(problem.getMessage());return;}
            var command=new Change(ctx,previous==null?Operation.ADD:Operation.EDIT,previous==null?0:previous.id(),
                    previous==null?0:previous.version(),value);
            write=()->service.changeParticipant(command);
        }
        work(()->{write.run();return true;},ok->{
            dirty=false;
            refresh.run();
            if(more) {initial=null;save.setDisable(true);another.setDisable(true);reload(null,0);}
            else stage.close();
        });
    }

    private void newContact() {
        if(remote==null && contacts==null){status.setText("Contact creation unavailable.");return;}
        var dialog=new CreateContactDialog(stage);
        dialog.prefill(search.getText());
        dialog.showAndWait(ctx.tenant()).ifPresent(draft->{
            var request=new ContactRecords.CreateContactRequest(ctx.tenant(),ctx.actor(),null,draft.firstName(),draft.lastName(),
                    draft.email(),draft.phone(),null,null,null,false,draft.client());
            work(()->remote!=null ? remote.createParticipantContact(request) : contacts.createContact(request),id->select(new Hit(Type.CONTACT,id,
                    (Objects.toString(draft.firstName(),"")+" "+Objects.toString(draft.lastName(),"")).strip(),
                    draft.email(),draft.phone(),null)));
        });
    }

    private void newOrganization() {
        if(organizationService==null || (remote==null && organizations==null)){status.setText("Organization creation unavailable.");return;}
        try {
            FXMLLoader loader=new FXMLLoader(getClass().getResource("/fxml/new-organization.fxml"));
            Parent content=loader.load();
            Stage dialog=new Stage();
            dialog.initOwner(stage);
            dialog.initModality(Modality.WINDOW_MODAL);
            dialog.setTitle("New Organization");
            NewOrganizationController controller=loader.getController();
            controller.prefillName(search.getText());
            controller.init(app,organizationService,dialog,id->work(()->remote!=null ? remote.findById(id) : organizations.findById(id),o->
                    select(new Hit(Type.ORGANIZATION,id,o.getName(),o.getEmail(),o.getPhone(),null))));
            Scene scene=new Scene(content);
            ThemeManager.application().register(scene);
            dialog.setScene(scene);
            dialog.setOnHidden(e->ThemeManager.application().unregister(scene));
            WindowSizingUtil.sizeModalStage(dialog,stage,900,680,680,480);
            dialog.showAndWait();
        } catch(java.io.IOException error) { status.setText("Could not open the organization editor."); }
    }
}
