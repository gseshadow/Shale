import javafx.application.Application;
import javafx.stage.Stage;
import javafx.scene.control.*;
import javafx.animation.*;
import javafx.util.Duration;
import com.shale.desktop.MainApp;

public final class DevDesktop extends Application {
    private final MainApp app=new MainApp();
    private Timeline marker;
    private boolean attempted;
    @Override public void start(Stage stage) throws Exception {
        String prefix="[DEVELOPMENT | ShaleDev] ";
        stage.titleProperty().addListener((o,old,title)->{
            if(title!=null&&!title.startsWith(prefix))stage.setTitle(prefix+title.replace(prefix,""));
        });
        Thread.setDefaultUncaughtExceptionHandler((thread,error)->error.printStackTrace());
        app.start(stage);
        marker=new Timeline(new KeyFrame(Duration.millis(400),event->{
            if(stage.getScene()==null)return;
            var root=stage.getScene().getRoot();
            if(root.lookup("#loginRoot")==null || root.getProperties().containsKey("local-filled"))return;
            if(root.lookup("#emailField") instanceof TextField email &&
                    root.lookup("#passwordField") instanceof PasswordField password && email.getText().isBlank()){
                root.getProperties().put("local-filled",true);
                email.setText(System.getenv("DEV_EMAIL"));
                password.setText(System.getenv("DEV_PASSWORD"));
                if("1".equals(System.getenv("DEV_EXERCISE")) && !attempted){
                    attempted=true;
                    ((CheckBox)root.lookup("#stayLoggedInCheckBox")).setSelected(true);
                    ((Button)root.lookup("#signInButton")).fire();
                }
            }
        }));
        marker.setCycleCount(Animation.INDEFINITE);
        marker.play();
        if(!stage.getTitle().startsWith(prefix))stage.setTitle(prefix+stage.getTitle());
    }
    @Override public void stop() throws Exception {if(marker!=null)marker.stop();app.stop();}
    public static void main(String[] args){launch(args);}
}
