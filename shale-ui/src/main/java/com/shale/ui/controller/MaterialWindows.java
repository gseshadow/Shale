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

class MaterialWindows {
    Supplier<Window> ownerOverride;
    final MaterialItemServicePort api;
    final int tenant,actor;
    final ExecutorService worker=Executors.newFixedThreadPool(4,r->{
        Thread t=new Thread(r,"case-material-items-worker");t.setDaemon(true);return t;
    });
    final VBox root=new VBox(10);
    final Label message=muted("");
    private final Set<Stage> windows=new HashSet<>();
    private boolean disposed;
    private BooleanSupplier active=()->true;
    private Runnable detach=()->{};
    void watchSession(com.shale.ui.state.AppState state,BooleanSupplier currentCase){
        long revision=state.sessionRevision();
        active=()->state.sessionRevision()==revision && currentCase.getAsBoolean();
        Runnable changed=()->Platform.runLater(this::dispose);
        state.addIdentityListener(changed);
        detach=()->state.removeIdentityListener(changed);
    }
    boolean live(){return !disposed && active.getAsBoolean();}

    Sheet open(String heading){
        return live()?open(heading,owner()):null;
    }
    Window owner(){
        if(ownerOverride!=null)return ownerOverride.get();
        return root.getScene()==null?null:root.getScene().getWindow();
    }
    Sheet open(String heading,Window parent){
        if(!live()||(parent!=null&&!parent.isShowing()))return null;
        for(Stage existing:windows)if(existing.isShowing()&&existing.getOwner()==parent){
            existing.toFront();
            return null;
        }
        return new Sheet(heading,parent);
    }
    record Lookup<T>(Supplier<T> read,Consumer<T> accept) {}
    private int generation;
    private Future<?> read;

    MaterialWindows(MaterialItemServicePort api,int tenant,int actor){
        this.api=api;this.tenant=tenant;this.actor=actor;
        root.setStyle("-fx-background-color: -shale-color-section-surface;");
        message.managedProperty().bind(message.textProperty().isNotEmpty());
        root.setPadding(new javafx.geometry.Insets(10));
        root.setMinSize(0,0);
    }
    void track(Stage stage){
        windows.add(stage);
        stage.addEventHandler(javafx.stage.WindowEvent.WINDOW_HIDDEN,e->windows.remove(stage));
    }
    void dispose(){
        message.setText("");
        if(disposed)return;
        disposed=true;
        detach.run();
        generation++;
        for(Stage stage:List.copyOf(windows)) stage.hide();
        worker.shutdownNow();
        root.getChildren().clear();
    }
    static boolean current(boolean disposed,int generation,int ticket){return !disposed && generation==ticket;}
    <T> void load(Supplier<T> work,Consumer<T> success,String error){
        load(work,success,error,"Loading...");
    }
    <T> void load(Supplier<T> work,Consumer<T> success,String error,String progress){
        if(!live())return;
        if(read!=null) read.cancel(true);
        int ticket=++generation;
        message.setText(progress);
        read=worker.submit(()->{
            try{
                T result=work.get();
                Platform.runLater(()->{if(live()&&current(disposed,generation,ticket)){message.setText("");success.accept(result);}});
            }catch(RuntimeException ex){
                Platform.runLater(()->{if(live()&&current(disposed,generation,ticket)){
                    message.setText("");
                    if(ownerOverride!=null)AppDialogs.showError(ownerOverride.get(),"Materials",error);
                    else message.setText(error);
                }});
            }
        });
    }
    static VBox surface(){
        var box=card();
        box.getStyleClass().add("shale-entity-card");
        box.setPadding(new javafx.geometry.Insets(14));
        return box;
    }
    static Button btn(String text,Runnable action){
        return ActionButtonFactory.semantic(text,e->action.run(),ControlStyles.Purpose.SECONDARY,ControlStyles.Size.SMALL);
    }
    static Button main(String text,Runnable action){
        return ActionButtonFactory.semantic(text,e->action.run(),ControlStyles.Purpose.PRIMARY,ControlStyles.Size.STANDARD);
    }
    static Button danger(String text,Runnable action){
        return ActionButtonFactory.semantic(text,e->action.run(),ControlStyles.Purpose.DANGER,ControlStyles.Size.SMALL);
    }
    static FlowPane row(Node... nodes){return new FlowPane(8,6,nodes);}
    static ScrollPane scroll(Node node){
        var pane=new ScrollPane(node);pane.setFitToWidth(true);pane.setMinSize(0,0);
        pane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);VBox.setVgrow(pane,Priority.ALWAYS);return pane;
    }
    static String pretty(String value){
        if(value==null||value.isBlank())return "";
        if(value.equals("CD_DVD"))return "CD / DVD";
        String lower=value.replace('_',' ').toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0))+lower.substring(1);
    }
    static <T> ComboBox<T> choices(Collection<T> values,Function<T,String> label){
        ComboBox<T> box=ControlStyles.formControl(new ComboBox<>());
        box.setConverter(new javafx.util.StringConverter<>(){
            public String toString(T v){return v==null?"":label.apply(v);}
            public T fromString(String v){return null;}
        });
        box.getItems().setAll(values);box.setMaxWidth(Double.MAX_VALUE);return box;
    }
    static ComboBox<String> options(String value,String... keys){
        var box=choices(Arrays.asList(keys),MaterialWindows::pretty);box.setValue(value);return box;
    }
    static VBox field(String name,Node node){
        Label label=strong(name);label.setLabelFor(node);
        if(node instanceof Control c) c.setMaxWidth(Double.MAX_VALUE);
        return new VBox(4,label,node);
    }
    static void visible(Node n,boolean show){n.setVisible(show);n.setManaged(show);}
    static void info(VBox box,String name,Object value){
        if(value!=null&&!value.toString().isBlank())box.getChildren().add(line(name,value.toString()));
    }
    static Label tag(String text,String color){
        var label=strong(text);
        if(color!=null&&color.matches("#[a-fA-F0-9]{6}")) label.setGraphic(new javafx.scene.shape.Circle(5,javafx.scene.paint.Color.web(color)));
        return label;
    }
    static boolean confirm(Window owner,String action,String explanation){
        return AppDialogs.showConfirmation(owner,action,action+"?",explanation,action,AppDialogs.DialogActionKind.DANGER);
    }
    class Sheet {
        final Stage stage;
        final VBox body=new VBox(10);
        final FlowPane footer=row();
        final VBox pinned=new VBox(4);
        final Label feedback=muted("");
        boolean busy;
        final ScrollPane viewport=scroll(body);
        Sheet(String heading){this(heading,owner());}
        Sheet(String heading,Window parent){
            stage=AppDialogs.createModalStage(parent,heading);
            windows.add(stage);
            stage.setOnHidden(e->{
                cancelReads();windows.remove(stage);
                if(parent!=null&&parent.isShowing()&&live())parent.requestFocus();
            });
            stage.setOnCloseRequest(e->{if(busy)e.consume();});
            body.setPadding(new javafx.geometry.Insets(12));body.setMinWidth(0);
            feedback.managedProperty().bind(feedback.textProperty().isNotEmpty());
            pinned.managedProperty().bind(javafx.beans.binding.Bindings.isNotEmpty(pinned.getChildren()));
            VBox layout=new VBox(6,viewport,feedback,pinned,footer);
            footer.setPadding(new javafx.geometry.Insets(8));
            VBox.setVgrow(layout,Priority.ALWAYS);
            VBox shell=AppDialogs.createSecondaryWindowShell(stage,heading,()->{if(!busy)stage.close();},layout);
            shell.getStyleClass().add("request-window-shell");
            stage.setResizable(true);
            AppDialogs.installSecondaryWindowResizeHandlers(stage,shell);
            var bounds=javafx.stage.Screen.getPrimary().getVisualBounds();
            Scene scene=new Scene(shell,Math.min(600,bounds.getWidth()*.9),Math.min(720,bounds.getHeight()*.88));
            com.shale.ui.theme.ThemeManager.application().register(scene);
            stage.setScene(scene);
            scene.setOnKeyPressed(e->{if(!busy&&e.getCode()==javafx.scene.input.KeyCode.ESCAPE)stage.close();});
        }
        private final List<Future<?>> pending=new ArrayList<>();
        private int epoch,remaining;
        void cancelReads(){
            epoch++;
            for(var task:pending)task.cancel(true);
            pending.clear();
        }
        void loading(String text){
            viewport.setVvalue(0);
            body.getChildren().setAll(new ProgressIndicator(),muted(text));
            pinned.getChildren().clear();
            feedback.setText("");
            configure();
            if(!stage.isShowing())stage.show();
        }
        void start(String text,Runnable ready,Lookup<?>... lookups){
            if(!live())return;
            cancelReads();
            loading(text);
            int ticket=epoch;
            remaining=lookups.length;
            Runnable failed=()->{
                cancelReads();
                body.getChildren().setAll(muted("Could not load this window. Check your connection and case access."));
                configure(main("Retry",()->start(text,ready,lookups)));
                ((Button)footer.getChildren().getLast()).setText("Close");
            };
            for(var lookup:lookups)submit(lookup,ticket,ready,failed);
        }
        private <T> void submit(Lookup<T> lookup,int ticket,Runnable ready,Runnable failed){
            pending.add(worker.submit(()->{
                try{
                    T value=lookup.read().get();
                    Platform.runLater(()->{
                        if(!valid(ticket))return;
                        try{
                            lookup.accept().accept(value);
                            if(--remaining==0){
                                pending.clear();
                                body.getChildren().clear();
                                ready.run();
                            }
                        }catch(RuntimeException failure){failed.run();}
                    });
                }catch(RuntimeException failure){
                    Platform.runLater(()->{if(valid(ticket))failed.run();});
                }
            }));
        }
        boolean valid(int ticket){return ticket==epoch&&stage.isShowing()&&live();}
        <T> void secondary(Supplier<T> read,Consumer<T> success,Runnable failed){
            int ticket=epoch;
            pending.add(worker.submit(()->{
                try{
                    T value=read.get();
                    Platform.runLater(()->{if(valid(ticket))success.accept(value);});
                }catch(RuntimeException failure){
                    Platform.runLater(()->{if(valid(ticket))failed.run();});
                }
            }));
        }
        void show(Node... buttons){configure(buttons);stage.show();}
        void configure(Node... buttons){
            footer.getChildren().setAll(buttons);
            footer.getChildren().add(btn(buttons.length==0?"Close":"Cancel",stage::close));
        }
        void busy(boolean value){busy=value;footer.setDisable(value);body.setDisable(value);pinned.setDisable(value);}
        <T> void run(Supplier<T> operation,Consumer<T> success,Runnable reload){
            if(busy||!live()||!stage.isShowing())return;
            busy(true);feedback.setText("Working…");
            worker.submit(()->{
                try{
                    T result=operation.get();
                    Platform.runLater(()->{
                        if(!live()||!stage.isShowing())return;
                        busy(false);feedback.setText("");success.accept(result);
                    });
                }catch(RuntimeException ex){
                    boolean conflict=String.valueOf(ex.getMessage()).contains("(409)");
                    Platform.runLater(()->{
                        if(!live()||!stage.isShowing())return;
                        busy(false);
                        feedback.setText(conflict?"Another user changed this record. Reload before continuing.":"Could not complete this action. Check the fields and your access, then try again.");
                        if(conflict)footer.getChildren().setAll(main("Reload",()->{stage.close();reload.run();}),btn("Cancel",stage::close));
                    });
                }
            });
        }
    }
}
