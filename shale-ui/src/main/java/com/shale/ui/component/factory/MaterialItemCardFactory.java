package com.shale.ui.component.factory;

import com.shale.core.dto.MaterialItemSummaryDto;
import javafx.geometry.Insets;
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
    private static String stateColor(String state){
        return switch(state){case "IN_FIRM_CUSTODY"->"#238764";case "CHECKED_OUT","WITH_REVIEWER"->"#C27B19";
            case "DESTROYED"->"#C53D45";default->"#64748B";};
    }
    private static void fact(VBox box,String key,String value){
        if(value!=null&&!value.isBlank())box.getChildren().add(label(key+": "+value));
    }

    public VBox create(MaterialItemSummaryDto i,Variant variant,Node footer,Long origin,Runnable open){
        boolean full=variant==Variant.FULL;
        boolean duplicate=variant==Variant.SELECTABLE && origin!=null && origin.equals(i.materialRequestId());
        var c=i.card();
        VBox box=new VBox(6);
        box.setMinWidth(0);box.setMaxWidth(Double.MAX_VALUE);
        box.setPadding(new Insets(full?14:10));
        box.getStyleClass().addAll("shale-card","entity-card","shale-entity-card","material-item-card");
        var title=label(i.name());
        title.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");
        var badges=new FlowPane(8,5,label(i.materialNumber()),
            StatusIndicatorFactory.createStatusPill(i.materialTypeName(),c==null?null:c.typeColor(),StatusIndicatorFactory.PillSize.COMPACT),
            StatusIndicatorFactory.createStatusPill(pretty(i.custodyStatus()),stateColor(i.custodyStatus()),StatusIndicatorFactory.PillSize.COMPACT));
        badges.setMinWidth(0);
        if(!pretty(i.format()).isBlank())badges.getChildren().add(label(pretty(i.format())));
        box.getChildren().addAll(title,badges);
        if(duplicate){
            var linked=label("Already linked");
            linked.setStyle("-fx-font-weight: bold;");
            badges.getChildren().add(linked);
        }
        var receipt=new FlowPane(8,4);receipt.setMinWidth(0);
        if(i.receivedAt()!=null)(full?receipt:badges).getChildren().add(label("Received "+i.receivedAt().format(DateTimeFormatter.ofPattern("MMM d, yyyy"))));
        if(full){
            var by=person(i.receivedByUserId(),i.receivedByDisplayName(),c==null?null:c.receiverColor(),user);
            if(by!=null)receipt.getChildren().add(by);
        }
        if(c!=null){
            Node from=party(c.contactId(),c.organizationId(),c.source(),full?contact:null,full?organization:null);
            if(from!=null){
                if(from instanceof Region region){region.setMinWidth(0);region.maxWidthProperty().bind(box.widthProperty().subtract(78));}
                if(!full){from.setMouseTransparent(true);from.setFocusTraversable(false);}
                receipt.getChildren().addAll(label(full?"from":"From"),from);
            }
        }
        if(!receipt.getChildren().isEmpty())box.getChildren().add(receipt);
        if(c!=null){
            fact(box,"Storage",String.join(" / ",java.util.stream.Stream.of(c.location(),c.details()).filter(v->v!=null&&!v.isBlank()).toList()));
            fact(box,"Held by",c.holder());
            if(c.expected()!=null){
                boolean late=c.expected().isBefore(LocalDate.now());
                var due=label((late?"Overdue - ":"Due ")+c.expected());
                if(late)due.setGraphic(new javafx.scene.shape.Circle(5,javafx.scene.paint.Color.web("#D04444")));
                box.getChildren().add(due);
            }
        }
        if(!duplicate&&i.materialRequestId()!=null)fact(box,"Request","#"+i.materialRequestId()+(c==null||c.request()==null?"":" - "+c.request()));
        else if(!duplicate&&variant==Variant.SELECTABLE)box.getChildren().add(label("Unlinked"));
        if(full){
            if(c!=null&&c.preview()!=null&&!c.preview().isBlank())box.getChildren().add(label(c.preview()));
            if(footer!=null)box.getChildren().add(footer);
        }else if(variant==Variant.SELECTABLE){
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
}
