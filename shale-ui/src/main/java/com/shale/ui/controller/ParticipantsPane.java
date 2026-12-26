package com.shale.ui.controller;

import com.shale.core.dto.*;
import com.shale.ui.util.ActionButtonFactory;
import com.shale.ui.util.ControlStyles;
import static com.shale.ui.controller.ParticipantGroups.*;
import static com.shale.ui.util.ControlStyles.Purpose.*;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import java.util.*;
import java.util.function.*;

final class ParticipantsPane extends VBox {
    private final TextField search=ControlStyles.formControl(new TextField());
    private final TextField findRole=ControlStyles.formControl(new TextField());
    private final ComboBox<Key> role=selector("All roles"),side=selector("All affiliations"),kind=selector("All types");
    private final ComboBox<Group> grouping=ControlStyles.formControl(new ComboBox<>());
    private final CheckBox removed=new CheckBox("Show removed only");
    private final Label title=new Label();
    private final VBox sections=new VBox(5);
    private ParticipantGroups data;
    private final Function<Person,Node> card;
    private final Consumer<Person> edit,remove,restore;
    private final Consumer<Key> add;
    private final Set<Key> collapsed=new HashSet<>();

    ParticipantsPane(ParticipantGroups data,Function<Person,Node> card,Consumer<Person> edit,Consumer<Person> remove,Consumer<Person> restore,Consumer<Key> add) {
        this.data=data;
        this.card=card;
        this.edit=edit;
        this.remove=remove;
        this.restore=restore;
        this.add=add;
        setSpacing(8);
        title.getStyleClass().add("section-heading");
        search.setPromptText("Name or role");
        findRole.setPromptText("Find role");
        search.setPrefColumnCount(13);
        findRole.setPrefColumnCount(9);
        grouping.getItems().setAll(Group.values());
        grouping.setValue(Group.AFFILIATION);
        grouping.setAccessibleText("Group by");
        role.getItems().setAll(data.roles);
        side.getItems().setAll(data.sides);
        kind.getItems().setAll(TEAM,CONTACT,ORG);
        findRole.textProperty().addListener((o,a,b)->{
            role.setValue(null);
            role.getItems().setAll(this.data.roles.stream().filter(r->r.label().toLowerCase(Locale.ROOT)
                    .contains(b.strip().toLowerCase(Locale.ROOT))).toList());
            role.setPromptText(role.getItems().isEmpty()?"No matches":"All roles");
            if(findRole.isFocused() && !role.getItems().isEmpty())role.show();
        });
        findRole.setOnAction(e->{role.requestFocus();role.show();});
        search.textProperty().addListener((o,a,b)->render());
        for(var box:List.of(role,side,kind,grouping))box.setOnAction(e->render());
        removed.setOnAction(e->render());
        getChildren().addAll(new FlowPane(10,5,title,button("Add Party",PRIMARY,()->add.accept(null)),removed),
                new FlowPane(6,5,search,findRole,role,side,kind,new Label("Group by"),grouping),
                new FlowPane(6,5,button("Expand all",GHOST,()->expand(true)),button("Collapse all",GHOST,()->expand(false)),
                    button("Clear filters",SECONDARY,()->{
                        search.clear();findRole.clear();role.setValue(null);side.setValue(null);kind.setValue(null);
                        removed.setSelected(false);render();
                    })),sections);
        render();
    }

    private static ComboBox<Key> selector(String prompt) {
        var box=ControlStyles.formControl(new ComboBox<Key>());
        box.setPromptText(prompt);
        box.setAccessibleText(prompt);
        box.setPrefWidth(150);
        return box;
    }
    private static Button button(String label,ControlStyles.Purpose purpose,Runnable action) {
        return ActionButtonFactory.semantic(label,e->action.run(),purpose,ControlStyles.Size.SMALL);
    }
    void refresh(ParticipantGroups replacement) {
        Key previousRole=role.getValue(), previousSide=side.getValue();
        data=replacement;
        String filter=findRole.getText().strip().toLowerCase(Locale.ROOT);
        role.getItems().setAll(data.roles.stream()
                .filter(key->key.label().toLowerCase(Locale.ROOT).contains(filter)).toList());
        side.getItems().setAll(data.sides);
        role.setValue(role.getItems().stream().filter(key->key.equals(previousRole)).findFirst().orElse(null));
        side.setValue(side.getItems().stream().filter(key->key.equals(previousSide)).findFirst().orElse(null));
        render();
    }

    private void expand(boolean value) {
        for(Node n:sections.getChildren()) if(n instanceof TitledPane pane)pane.setExpanded(value);
    }
    private void render() {
        var view=data.project(grouping.getValue(),search.getText(),role.getValue(),side.getValue(),kind.getValue(),removed.isSelected());
        title.setText((removed.isSelected()?"Removed":"Parties")+" ("+view.total()+")");
        sections.getChildren().clear();
        if(view.total()==0)sections.getChildren().add(new Label(removed.isSelected()?"No removed participants.":"No matching participants."));
        view.sections().forEach((key,people)->{
            VBox rows=new VBox(7);
            for(var visible:people)rows.getChildren().add(row(visible));
            if(people.isEmpty() && !removed.isSelected())
                rows.getChildren().add(button("Add to "+key.label(),SECONDARY,()->add.accept(key)));
            long count=people.stream().map(v->v.person().identity()).distinct().count();
            TitledPane pane=new TitledPane(key.label()+" ("+count+")",rows);
            pane.setAnimated(false);
            pane.setExpanded(!collapsed.contains(key));
            pane.expandedProperty().addListener((o,a,b)->{if(b)collapsed.remove(key);else collapsed.add(key);});
            sections.getChildren().add(pane);
        });
    }
    private Node row(Visible visible) {
        var person=visible.person();
        FlowPane labels=new FlowPane(5,4);
        for(var badge:visible.badges()) {
            String text=badge.role().label();
            if(grouping.getValue()!=Group.AFFILIATION && !badge.side().equals(TEAM)) text+=" · "+badge.side().label();
            if(badge.historical())text+=" · Historical";
            Label chip=new Label(text);
            chip.setWrapText(true);
            chip.getStyleClass().addAll("case-team-role-chip","case-team-role-chip-active");
            if(badge.color()!=null && badge.color().matches("#[0-9a-fA-F]{6}")) chip.setGraphic(new Circle(4,Color.web(badge.color())));
            labels.getChildren().add(chip);
        }
        FlowPane actions=new FlowPane(6,4);
        if(person.member()==null && person.entry()==null) actions.getChildren().add(new Label("Review legacy assignment before editing"));
        else if(removed.isSelected()) actions.getChildren().add(button("Restore",SECONDARY,()->restore.accept(person)));
        else {
            actions.getChildren().add(button(person.member()==null?"Edit assignment":"Edit team",SECONDARY,()->edit.accept(person)));
            if(person.member()==null) {
                MenuItem item=new MenuItem("Remove party from case");
                item.setOnAction(e->remove.accept(person));
                MenuButton more=new MenuButton("More",null,item);
                ControlStyles.apply(more,GHOST,ControlStyles.Size.SMALL);
                actions.getChildren().add(more);
            }
        }
        return new VBox(4,card.apply(person),labels,actions);
    }
}
