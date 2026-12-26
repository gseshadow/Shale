package com.shale.ui.controller;

import com.shale.core.service.MaterialItemServicePort;
import com.shale.core.service.MaterialItemServicePort.*;
import com.shale.ui.component.dialog.AppDialogs;
import com.shale.ui.util.ControlStyles;
import com.shale.ui.util.ActionButtonFactory;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import javafx.stage.Window;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import static com.shale.ui.controller.MaterialsUi.*;

public final class MaterialLocationSettings extends MaterialWindows {
    private final VBox cards=new VBox(8);
    private int offset;
    private final Button previous=btn("Previous",()->page(-100));
    private final Button next=btn("Next",()->page(100));

    public MaterialLocationSettings(MaterialItemServicePort api,int tenant,int actor){super(api,tenant,actor);}

    public void open(Window owner){
        Stage stage=AppDialogs.createModalStage(owner,"Storage Locations");
        root.getChildren().setAll(row(main("Add Location",()->edit(null)),btn("Refresh",this::refresh)),
            message,scroll(cards),row(previous,next,btn("Close",stage::close)));
        var shell=AppDialogs.createSecondaryWindowShell(stage,"Storage Locations",stage::close,root);
        VBox.setVgrow(root,Priority.ALWAYS);
        stage.setResizable(true);
        AppDialogs.installSecondaryWindowResizeHandlers(stage,shell);
        var scene=new Scene(shell,580,560);
        com.shale.ui.theme.ThemeManager.application().register(scene);
        stage.setScene(scene);stage.setOnHidden(e->dispose());stage.show();refresh();
    }
    void page(int change){offset=Math.max(0,offset+change);refresh();}
    void refresh(){
        final int start=offset;
        previous.setDisable(true);next.setDisable(true);
        load(()->api.locations(tenant,actor,true,null,start),rows->{
            cards.getChildren().clear();
            previous.setDisable(start==0);next.setDisable(rows.size()<100);
            if(rows.isEmpty())cards.getChildren().add(muted("No more locations."));
            for(var l:rows){
                var box=surface();
                box.getChildren().addAll(tag(l.name(),l.color()),muted(pretty(l.kind())+" · Order "+l.displayOrder()+
                    (l.active()?" · Active":" · Inactive")));
                info(box,"Description",l.description());
                box.getChildren().add(btn("Edit",()->edit(l)));cards.getChildren().add(box);
            }
        },"Locations could not be loaded. Check administrator access.");
    }
    void edit(Location l){
        var s=new Sheet(l==null?"Add Location":"Edit Location");
        var name=new TextField(l==null?"":l.name());
        var description=new TextArea(l==null?"":l.description());description.setPrefRowCount(3);description.setWrapText(true);
        var color=new ColorPicker(javafx.scene.paint.Color.web(l==null||l.color()==null?"#6C757D":l.color()));
        var kind=options(l==null?"BOTH":l.kind(),"PHYSICAL","DIGITAL","BOTH");
        var order=new TextField(l==null?"0":Integer.toString(l.displayOrder()));
        var active=new CheckBox("Active");active.setSelected(l==null||l.active());
        s.body.getChildren().addAll(field("Name *",name),field("Description",description),field("Color",color),
            field("Used for",kind),field("Display order",order),active,muted("Inactive locations stay on existing materials."));
        s.show(main("Save",()->{
            try{
                int rank=Integer.parseInt(order.getText().trim());
                if(rank<0||name.getText().isBlank()||name.getText().length()>150||description.getText().length()>500)
                    throw new IllegalArgumentException();
                String hex="#"+color.getValue().toString().substring(2,8).toUpperCase(Locale.ROOT);
                var value=new Location(l==null?null:l.id(),name.getText().trim(),description.getText(),hex,
                    kind.getValue(),rank,active.isSelected(),l==null?null:l.rowVer());
                s.run(()->api.saveLocation(tenant,actor,value),id->{s.stage.close();refresh();},this::refresh);
            }catch(IllegalArgumentException ex){s.feedback.setText("Enter a name, a short description and a nonnegative order.");}
        }));
    }
}
