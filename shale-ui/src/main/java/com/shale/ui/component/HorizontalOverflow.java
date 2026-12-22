package com.shale.ui.component;

import com.shale.ui.util.ActionButtonFactory;
import com.shale.ui.util.ControlStyles;
import javafx.beans.DefaultProperty;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.*;
import javafx.scene.shape.Rectangle;

/** One natural-height row. Only the middle lane is clipped. */
@DefaultProperty("content")
public final class HorizontalOverflow extends Region {
    private final StackPane lane=new StackPane();
    private final Rectangle clip=new Rectangle();
    private final Button previous=arrow("\u2039","Scroll left",-1);
    private final Button next=arrow("\u203a","Scroll right",1);
    private HBox content;
    private Node active, pending;
    private double offset,limit,extent,rowWidth;

    public HorizontalOverflow(){
        getStyleClass().add("horizontal-overflow");
        lane.setAlignment(Pos.CENTER_LEFT);
        lane.setClip(clip);
        getChildren().addAll(previous,lane,next);
        setMinWidth(0);
        setMinHeight(USE_PREF_SIZE);
        setMaxHeight(USE_PREF_SIZE);
        addEventFilter(ScrollEvent.SCROLL,e->{
            if(limit==0||e.isControlDown()||e.isMetaDown())return;
            double delta=Math.abs(e.getDeltaX())>Math.abs(e.getDeltaY())?e.getDeltaX():e.getDeltaY();
            if(move(offset-delta))e.consume();
        });
        addEventFilter(KeyEvent.KEY_PRESSED,this::key);
    }
    private Button arrow(String text,String name,int direction){
        var b=ActionButtonFactory.semantic(text,e->move(offset+direction*extent*.75),
            ControlStyles.Purpose.NAVIGATION,ControlStyles.Size.SMALL);
        b.setAccessibleText(name);
        b.getStyleClass().add("overflow-chevron");
        b.setVisible(false);
        return b;
    }
    public HBox getContent(){return content;}
    public void setContent(HBox row){
        content=row;
        row.setMinWidth(USE_PREF_SIZE);
        row.setMaxWidth(USE_PREF_SIZE);
        lane.getChildren().setAll(row);
        rowWidth=0;offset=0;active=pending=null;
        requestLayout();
    }
    /** Called after building the fixed tab row, once per button. */
    public void followFocus(Node tab){
        tab.focusedProperty().addListener((o,a,b)->{if(b){pending=tab;requestLayout();}});
    }
    public void reveal(Node node){
        active=pending=node;
        requestLayout();
    }
    public boolean overflowing(){return limit>0;}
    public boolean canGoBack(){return offset>0;}
    public boolean canGoForward(){return offset<limit;}
    private boolean move(double value){
        double old=offset;
        offset=Math.max(0,Math.min(limit,value));
        if(content!=null)content.setTranslateX(-offset);
        previous.setDisable(!canGoBack());
        next.setDisable(!canGoForward());
        return old!=offset;
    }
    private void key(KeyEvent e){
        if(e.isAltDown()||e.isControlDown()||e.isMetaDown()||content==null)return;
        var code=e.getCode();
        if(code!=KeyCode.LEFT&&code!=KeyCode.RIGHT&&code!=KeyCode.HOME&&code!=KeyCode.END)return;
        var targets=content.getChildren().stream().filter(n->n.isManaged()&&n.isVisible()&&n.isFocusTraversable()&&!n.isDisabled()).toList();
        int index=targets.indexOf(e.getTarget());
        if(index>=0){
            int target=switch(code){
                case HOME->0;case END->targets.size()-1;
                case LEFT->Math.max(0,index-1);default->Math.min(targets.size()-1,index+1);
            };
            targets.get(target).requestFocus();
        }else if(overflowing()){
            move(switch(code){case HOME->0;case END->limit;case LEFT->offset-extent*.75;default->offset+extent*.75;});
        }else return;
        e.consume();
    }
    @Override protected double computePrefWidth(double h){
        return snappedLeftInset()+snappedRightInset()+(content==null?0:content.prefWidth(-1));
    }
    @Override protected double computePrefHeight(double w){
        double h=content==null?0:content.prefHeight(-1);
        return snappedTopInset()+snappedBottomInset()+Math.max(h,previous.prefHeight(-1));
    }
    @Override protected void layoutChildren(){
        if(content==null)return;
        double x=snappedLeftInset(),y=snappedTopInset();
        double width=Math.max(0,getWidth()-x-snappedRightInset());
        double height=Math.max(0,getHeight()-y-snappedBottomInset());
        double natural=snapSizeX(content.prefWidth(-1));
        boolean overflow=natural>width;
        double side=overflow?snapSizeX(Math.max(previous.prefWidth(-1),next.prefWidth(-1)))+5:0;
        double available=Math.max(0,width-2*side);
        boolean resized=extent!=available||natural!=rowWidth;
        extent=available;rowWidth=natural;limit=Math.max(0,natural-extent);
        previous.setVisible(overflow);next.setVisible(overflow);
        if(overflow){
            previous.resizeRelocate(x,y,side-5,height);
            next.resizeRelocate(x+width-side+5,y,side-5,height);
        }
        clip.setWidth(extent);clip.setHeight(height);
        lane.resizeRelocate(x+side,y,extent,height);
        lane.layout();
        Node target=pending!=null?pending:resized?active:null;
        pending=null;
        double desired=offset;
        if(target!=null&&target.getParent()==content&&target.isManaged()){
            var bounds=target.getBoundsInParent();
            if(bounds.getMinX()<offset)desired=bounds.getMinX();
            else if(bounds.getMaxX()>offset+extent)desired=bounds.getMaxX()-extent;
        }
        move(desired);
    }
}
