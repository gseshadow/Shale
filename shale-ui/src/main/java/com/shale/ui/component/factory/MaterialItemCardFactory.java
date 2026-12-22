package com.shale.ui.component.factory;

import com.shale.core.dto.MaterialItemSummaryDto;
import com.shale.ui.util.ActionButtonFactory;
import com.shale.ui.util.ColorUtil;
import com.shale.ui.util.ControlStyles;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Separator;
import javafx.scene.text.Text;
import java.util.function.BiConsumer;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Consumer;

/** Presentation only. The caller owns selection, authorization and all loading. */
public final class MaterialItemCardFactory {
    public enum Variant { FULL, COMPACT, SELECTABLE }
    private final Consumer<Integer> user,contact,organization;

    public MaterialItemCardFactory(Consumer<Integer> user,Consumer<Integer> contact,Consumer<Integer> organization){
        this.user=user;this.contact=contact;this.organization=organization;
    }

    public static Node party(Integer contact,Integer organization,String name,Consumer<Integer> openContact,Consumer<Integer> openOrganization){
        if(name==null||name.isBlank())return null;
        if(contact!=null)return new ContactCardFactory(openContact).create(
            new ContactCardFactory.ContactCardModel(contact,name,null,null,null,List.of()),ContactCardFactory.Variant.MINI);
        if(organization!=null)return new OrganizationCardFactory(openOrganization).create(
            new OrganizationCardFactory.OrganizationCardModel(organization,name,null,null,null,null,null,null,null,null,null,null,null,null,null),OrganizationCardFactory.Variant.MINI);
        return label(name);
    }
    public static Node person(Integer id,String name,String color,Consumer<Integer> open){
        if(name==null||name.isBlank())return id==null?null:label("User #"+id);
        if(id==null)return label(name);
        var card=new UserCardFactory(open).create(new UserCardFactory.UserCardModel(id,name,color,null),UserCardFactory.Variant.MINI);
        card.usePickerPresentation();
        card.setMouseTransparent(open==null);
        card.setMaxWidth(Region.USE_PREF_SIZE);
        return card;
    }
    private static Label label(String text){
        var l=new Label(text);l.setWrapText(true);l.setMinWidth(0);l.setMinHeight(Region.USE_PREF_SIZE);return l;
    }
    private static String pretty(String s){
        if(s==null||s.isBlank())return "";
        if(s.equals("CD_DVD"))return "CD / DVD";
        return s.substring(0,1)+s.substring(1).toLowerCase(Locale.ROOT).replace('_',' ');
    }
    static String typeColor(String stored){
        String validated=ColorUtil.normalizeStoredColor(stored);
        return validated==null?"#64748B":"#"+validated.substring(0,6);
    }
    static String stateColor(String state){
        return switch(state==null?"UNKNOWN":state){
            case "IN_FIRM_CUSTODY" -> "#187451";
            case "CHECKED_OUT" -> "#EBAC39";
            case "RETURNED" -> "#2864AB";
            case "WITH_REVIEWER","RELEASED" -> "#754DA7";
            default -> "#586577"; // DESTROYED and UNKNOWN
        };
    }
    private static Label badge(String text,String color,StatusIndicatorFactory.PillSize size){
        var badge=StatusIndicatorFactory.createStatusPill(text,color,size);
        badge.setStyle("-fx-background-color: "+color+"; -fx-text-fill: "+ColorUtil.readableTextColor(color,"white","black")+";");
        badge.setWrapText(true);badge.setMinWidth(0);badge.setMinHeight(Region.USE_PREF_SIZE);
        return badge;
    }
    private static Label secondary(String text){
        var l=label(text);l.getStyleClass().add("material-secondary");return l;
    }
    private static void fact(VBox box,String name,Node value){
        if(value==null)return;
        if(value instanceof Region r)r.setMinWidth(0);
        var caption=secondary(name);caption.getStyleClass().add("material-field-label");
        VBox field=new VBox(3,caption,value);
        field.setMinWidth(0);box.getChildren().add(field);
    }
    private static String location(MaterialItemSummaryDto.Card c){
        return java.util.stream.Stream.of(c.location(),c.details()).filter(v->v!=null&&!v.isBlank())
            .collect(java.util.stream.Collectors.joining(" / "));
    }
    private static VBox column(){
        var column=new VBox(9);column.setMinWidth(0);return column;
    }
    static boolean twoColumns(double width){return width>=590;}
    private static GridPane pair(Node left,Node right,double threshold,boolean balanced){
        var grid=new GridPane();grid.setMinWidth(0);grid.setHgap(16);grid.setVgap(8);
        grid.add(left,0,0);grid.add(right,0,1);
        GridPane.setHgrow(left,Priority.ALWAYS);
        GridPane.setValignment(right,javafx.geometry.VPos.TOP);
        var a=new ColumnConstraints();var b=new ColumnConstraints();
        if(balanced){a.setPercentWidth(50);b.setPercentWidth(50);}
        else b.setMinWidth(Region.USE_PREF_SIZE);
        grid.widthProperty().addListener((o,old,width)->{
            boolean wide=balanced?twoColumns(width.doubleValue()):width.doubleValue()>=threshold;
            if(wide==!grid.getColumnConstraints().isEmpty())return;
            if(wide)grid.getColumnConstraints().setAll(a,b);else grid.getColumnConstraints().clear();
            GridPane.setColumnIndex(right,wide?1:0);GridPane.setRowIndex(right,wide?0:1);
        });
        return grid;
    }

    public VBox create(MaterialItemSummaryDto i,Variant variant,Node footer,Long origin,Runnable open){
        return create(i,variant,footer,origin,open,null,null,null);
    }

    public VBox create(MaterialItemSummaryDto i,Variant variant,Node footer,Long origin,Runnable open,
                       Consumer<Long> request,BiConsumer<Long,Consumer<String>> description,
                       javafx.beans.value.ObservableValue<MaterialRequestCardFactory.ReferenceStatus> status){
        boolean full=variant==Variant.FULL;
        boolean sameRequest=origin!=null&&origin.equals(i.materialRequestId());
        boolean duplicate=variant==Variant.SELECTABLE&&sameRequest;
        var c=i.card();
        VBox box=new VBox(full?10:5);
        box.setMinWidth(0);box.setMaxWidth(Double.MAX_VALUE);
        box.setPadding(full?new Insets(13,16,12,21):new Insets(9,11,9,17));
        box.getStyleClass().addAll("shale-card","entity-card","shale-entity-card","material-item-card");
        String color=typeColor(c==null?null:c.typeColor());
        box.setStyle("-material-rail: "+color+"; -material-wash: "+ColorUtil.toCssRgba(color,.13)+";");
        var title=label(i.name());title.getStyleClass().add("material-heading");
        var custody=badge(pretty(i.custodyStatus()),stateColor(i.custodyStatus()),StatusIndicatorFactory.PillSize.DEFAULT);
        var badges=new FlowPane(8,4,secondary(i.materialNumber()));
        badges.setMinWidth(0);
        var type=badge(i.materialTypeName(),color,StatusIndicatorFactory.PillSize.COMPACT);
        type.maxWidthProperty().bind(badges.widthProperty());
        badges.getChildren().add(type);
        if(!pretty(i.format()).isBlank())badges.getChildren().add(secondary(pretty(i.format())));
        box.getChildren().addAll(pair(title,custody,365,false),badges);
        String date=i.receivedAt()==null?null:i.receivedAt().format(DateTimeFormatter.ofPattern("MMM d, yyyy"));
        Node source=c==null?null:party(c.contactId(),c.organizationId(),c.source(),full?contact:null,full?organization:null);
        if(full){
            VBox left=column(),right=column();
            if(date!=null)fact(left,"Received",label(date));
            fact(left,"Received by",person(i.receivedByUserId(),i.receivedByDisplayName(),c==null?null:c.receiverColor(),user));
            if(i.materialRequestId()!=null)fact(left,"Associated request",MaterialRequestCardFactory.reference(
                i.materialRequestId(),c==null?null:c.request(),request,status));
            if(c!=null){
                if(!location(c).isBlank()){
                    var stored=label(location(c));stored.getStyleClass().add("material-storage");
                    fact(right,"Storage location",stored);
                }
                if(source instanceof Region mini)mini.setMaxWidth(Region.USE_PREF_SIZE);
                fact(right,"Received from",source);
                if(c.holder()!=null&&!c.holder().isBlank())fact(right,"Held by",label(c.holder()));
                if(c.expected()!=null){
                    boolean late=c.expected().isBefore(LocalDate.now());
                    var due=label(c.expected().toString());
                    if(late)due.setGraphic(new javafx.scene.shape.Circle(5,javafx.scene.paint.Color.web("#D04444")));
                    fact(right,late?"Overdue":"Expected back",due);
                }
            }
            if(right.getChildren().isEmpty())box.getChildren().add(left);
            else if(left.getChildren().isEmpty())box.getChildren().add(right);
            else box.getChildren().add(pair(left,right,590,true));
            if(c!=null&&c.preview()!=null&&!c.preview().isBlank())box.getChildren().add(description(i.id(),c.preview(),description));
            if(footer!=null)box.getChildren().addAll(new Separator(),footer);
            return box;
        }
        if(duplicate){
            var linked=label("Already linked");linked.getStyleClass().add("material-storage");badges.getChildren().add(linked);
        }
        if(date!=null)badges.getChildren().add(secondary("Received "+date));
        if(source!=null){
            source.setMouseTransparent(true);source.setFocusTraversable(false);
            if(source instanceof Region r)r.setMinWidth(0);
            var from=new HBox(7,secondary("From"),source);from.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            from.setMinWidth(0);box.getChildren().add(from);
        }
        if(c!=null){
            if(!location(c).isBlank())box.getChildren().add(label("Storage: "+location(c)));
            if(c.holder()!=null&&!c.holder().isBlank())box.getChildren().add(label("Held by: "+c.holder()));
            if(c.expected()!=null)box.getChildren().add(label((c.expected().isBefore(LocalDate.now())?"Overdue: ":"Due: ")+c.expected()));
        }
        if(!sameRequest&&i.materialRequestId()!=null)box.getChildren().add(label("Request #"+i.materialRequestId()+(c==null||c.request()==null?"":" - "+c.request())));
        else if(!duplicate&&variant==Variant.SELECTABLE)box.getChildren().add(secondary("Unlinked"));
        if(variant==Variant.SELECTABLE){
            box.getStyleClass().add("shale-entity-card-selectable");
            if(duplicate){
                box.getStyleClass().add("material-already-linked");
                box.setAccessibleText(i.name()+", already linked");
            }
        }else if(open!=null){
            box.getChildren().add(label("View details  >"));
            box.getStyleClass().add("shale-entity-card-clickable");
            box.setFocusTraversable(true);
            box.setAccessibleText("Open "+i.materialNumber()+" "+i.name());
            box.setOnMouseClicked(e->{if(e.getButton()==MouseButton.PRIMARY&&e.isStillSincePress())open.run();});
            box.setOnKeyPressed(e->{if(e.getCode()==KeyCode.ENTER||e.getCode()==KeyCode.SPACE){e.consume();open.run();}});
        }
        return box;
    }

    private static VBox description(long id,String preview,BiConsumer<Long,Consumer<String>> load){
        var text=secondary(preview);text.setMinHeight(0);
        var action=ActionButtonFactory.semantic("Show more",null,ControlStyles.Purpose.GHOST,ControlStyles.Size.SMALL);
        var box=new VBox(2,text,action);box.setMinWidth(0);
        var measure=new Text(preview);
        var sample=new Text("Ag\\nAg");
        class Expansion {
            boolean expanded,needsDetail=load!=null&&preview.length()>=180;
            void update(){
                sample.setFont(text.getFont());measure.setFont(text.getFont());
                measure.setWrappingWidth(Math.max(1,box.getWidth()));
                double twoLines=Math.ceil(sample.getLayoutBounds().getHeight())+1;
                boolean longText=needsDetail||measure.getLayoutBounds().getHeight()>twoLines;
                action.setManaged(longText);action.setVisible(longText);
                text.setMaxHeight(expanded?Double.MAX_VALUE:twoLines);
                action.setText(expanded?"Show less":"Show more");
            }
            void toggle(){
                if(needsDetail){
                    action.setDisable(true);action.setText("Loading...");
                    load.accept(id,full->{
                        action.setDisable(false);
                        if(full==null){action.setText("Retry description");return;}
                        text.setText(full);measure.setText(full);needsDetail=false;expanded=true;update();
                    });
                }else{expanded=!expanded;update();}
            }
        }
        var state=new Expansion();
        action.setOnAction(e->state.toggle());
        box.widthProperty().addListener((o,a,b)->state.update());
        text.fontProperty().addListener((o,a,b)->state.update());
        state.update();
        return box;
    }
}
