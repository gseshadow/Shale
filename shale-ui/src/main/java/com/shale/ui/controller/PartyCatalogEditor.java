package com.shale.ui.controller;

import com.shale.core.service.CaseServicePort;
import com.shale.core.service.PartyAssignments.*;
import com.shale.ui.component.ColorCodedComboBox;
import com.shale.ui.theme.ThemeManager;
import com.shale.ui.util.ActionButtonFactory;
import com.shale.ui.util.ControlStyles;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.*;
import java.util.*;
import java.util.concurrent.*;

/** One editor shared by Settings and case assignment actions. */
public final class PartyCatalogEditor {
    private record Row(long id,String label,String color,int order,boolean active,String key) {
        String display() { return label+(active ? "" : "  ·  Inactive"); }
    }
    private static final Side NONE=new Side(0,null,"No suggestion","#64748B","",0,true);
    private final TextField search=new TextField(), name=new TextField(), order=new TextField();
    private final TextArea description=new TextArea();
    private final CheckBox active=new CheckBox("Active"), contacts=new CheckBox("Contacts"), organizations=new CheckBox("Organizations");
    private final ColorPicker color=new ColorPicker();
    private final ColorCodedComboBox<Side> suggestion=new ColorCodedComboBox<>(Side::name,Side::color);
    private final Label status=new Label(), identity=new Label();
    private final ListView<Row> list=new ListView<>();
    private final List<Row> rows=new ArrayList<>();
    private Catalog catalog;
    private final boolean roles;
    private Row editing;

    public static void open(Window owner,CaseServicePort service,int tenant,int actor,boolean roles,Executor executor,Runnable changed) {
        new PartyCatalogEditor(owner,service,tenant,actor,roles,executor,changed);
    }

    private PartyCatalogEditor(Window owner,CaseServicePort service,int tenant,int actor,boolean roles,Executor executor,Runnable changed) {
        this.roles=roles;
        Stage stage=new Stage();
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle(roles ? "Case Party Roles" : "Case Affiliations");
        search.setPromptText("Search "+stage.getTitle().toLowerCase(Locale.ROOT));
        for(Control field:List.of(search,name,description,order)) ControlStyles.formControl(field);
        description.setPrefRowCount(2);
        description.setWrapText(true);
        status.setWrapText(true);
        list.setPrefHeight(160);
        var renderer=new ColorCodedComboBox<Row>(Row::display,Row::color);
        list.setCellFactory(v->renderer.createColorCodedCell());
        list.getSelectionModel().selectedItemProperty().addListener((o,a,b)->{ if(b!=null) edit(b); });
        search.textProperty().addListener((o,a,b)->filter());
        var add=ActionButtonFactory.semantic(roles ? "New role" : "New affiliation",e->{
            list.getSelectionModel().clearSelection();
            edit(null);
        },ControlStyles.Purpose.SECONDARY,ControlStyles.Size.SMALL);
        VBox form=new VBox(7,search,list,add,identity,field("Display name",name),field("Description",description),
                new FlowPane(12,6,field("Order",order),field("Color",color),active));
        if(roles) form.getChildren().addAll(new FlowPane(10,6,contacts,organizations),field("Suggested affiliation",suggestion));
        form.setPadding(new Insets(14));
        ScrollPane scroll=new ScrollPane(form);
        scroll.setFitToWidth(true);
        var close=ActionButtonFactory.semantic("Close",e->stage.close(),ControlStyles.Purpose.SECONDARY,ControlStyles.Size.STANDARD);
        var save=ActionButtonFactory.semantic("Save",null,ControlStyles.Purpose.PRIMARY,ControlStyles.Size.STANDARD);
        VBox footer=new VBox(6,status,new HBox(10,close,save));
        footer.getStyleClass().addAll("party-window-root","participant-surface");
        footer.setPadding(new Insets(12));
        BorderPane root=new BorderPane(scroll,null,null,footer,null);
        Scene scene=new Scene(root,480,Math.min(690,Screen.getPrimary().getVisualBounds().getHeight()*.85));
        stage.setScene(scene);
        ThemeManager.application().register(scene);
        stage.setOnHidden(e->ThemeManager.application().unregister(scene));
        stage.setOnCloseRequest(e->{if(close.isDisabled()) e.consume();});
        stage.show();
        save.setDisable(true);
        form.setDisable(true);
        status.setText("Loading definitions…");
        CompletableFuture.supplyAsync(()->service.partyCatalog(tenant,actor),executor).whenComplete((data,error)->Platform.runLater(()->{
            if(error!=null){status.setText("Could not load definitions. Close and retry.");return;}
            load(data);
            form.setDisable(false);
            save.setDisable(false);
        }));
        save.setOnAction(e->{
            DefinitionChange change;
            try {
                String hex="#"+color.getValue().toString().substring(2,8).toUpperCase(Locale.ROOT);
                Side side=suggestion.getValue();
                change=new DefinitionChange(tenant,actor,roles?Lookup.ROLE:Lookup.AFFILIATION,
                        editing!=null && roles?catalog.roles().get(editing.id()):null,
                        editing!=null && !roles?catalog.sides().get(editing.id()):null,
                        name.getText(),description.getText(),hex,Integer.parseInt(order.getText().strip()),
                        active.isSelected(),contacts.isSelected(),organizations.isSelected(),side==null||side.id()==0?null:side.id());
            } catch(NumberFormatException invalid) {status.setText("Enter a whole number for display order.");return;}
              catch(IllegalArgumentException invalid) {status.setText(invalid.getMessage());return;}
            close.setDisable(true);
            save.setDisable(true);
            form.setDisable(true);
            status.setText("Saving…");
            CompletableFuture.runAsync(()->service.configurePartyLookup(change),executor).whenComplete((v,error)->Platform.runLater(()->{
                if(error==null){stage.close();changed.run();return;}
                form.setDisable(false);
                save.setDisable(false);
                close.setDisable(false);
                status.setText(error.getCause() instanceof IllegalArgumentException ? error.getCause().getMessage()
                        : "Could not save. Check your permissions and reload if the definition changed.");
            }));
        });
    }

    private static VBox field(String caption,Control control) {
        Label label=new Label(caption);
        label.setLabelFor(control);
        return new VBox(3,label,control);
    }

    private void load(Catalog data) {
        catalog=data;
        suggestion.getItems().add(NONE);
        data.effectiveSides().stream().map(data.sides()::get).sorted(Comparator.comparingInt(Side::order)).forEach(side->{
            if(side.active()) suggestion.getItems().add(side);
            if(!roles) rows.add(new Row(side.id(),side.name(),side.color(),side.order(),side.active(),side.key()));
        });
        if(roles) for(long id:data.effectiveRoles()) {
            var role=data.roles().get(id);
            rows.add(new Row(id,role.name(),role.color(),role.order(),role.active(),role.key()));
        }
        rows.sort(Comparator.comparingInt(Row::order).thenComparing(Row::label));
        filter();
        edit(null);
        status.setText("");
    }

    private void filter() {
        String term=search.getText().strip().toLowerCase(Locale.ROOT);
        list.getItems().setAll(rows.stream().filter(r->r.label().toLowerCase(Locale.ROOT).contains(term)).toList());
    }

    private void edit(Row row) {
        editing=row;
        var role=roles&&row!=null ? catalog.roles().get(row.id()) : null;
        identity.setText(row==null ? "New definition" : row.key()!=null&&!row.key().startsWith("custom_")
                ? "System key · "+row.key() : "Custom definition");
        name.setText(row==null?"":row.label());
        description.setText(row==null?"":role!=null?role.description():catalog.sides().get(row.id()).description());
        active.setSelected(row==null||row.active());
        contacts.setSelected(role==null||role.contacts());
        organizations.setSelected(role==null||role.organizations());
        order.setText(Integer.toString(row==null?10*(rows.size()+1):row.order()));
        color.setValue(Color.web(row==null?"#2563EB":row.color()));
        suggestion.setValue(role==null||role.suggestion()==null?NONE:catalog.sides().get(role.suggestion()));
    }
}
