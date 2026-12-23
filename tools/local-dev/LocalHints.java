package localdev;
import com.shale.desktop.live.LiveEventDispatcher;
import com.shale.desktop.session.DesktopServerSession;
import com.shale.desktop.net.LiveBus;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

public final class LocalHints {
    // Only the public session id and tenant discriminator, never a grant.
    public static void start(LiveEventDispatcher dispatcher, DesktopServerSession session) {
        Thread.ofVirtual().start(()->{
            while(!Thread.currentThread().isInterrupted()){
                try {
                    Thread.sleep(500);
                    var current=session.current().orElse(null);
                    if(current==null)continue;
                    var path=Path.of("hint-"+current.sessionId());
                    if(!Files.isRegularFile(path))continue;
                    int tenant=Integer.parseInt(Files.readString(path).trim());
                    dispatcher.dispatch(new LiveBus.Event(1,UUID.randomUUID().toString(),Instant.now().toString(),
                        "SESSION_INVALIDATED",null,null,0,tenant,null,"","{}",current.sessionId().toString(),null));
                    Files.deleteIfExists(path);
                }catch(InterruptedException e){return;}
                catch(java.io.IOException|NumberFormatException ignored){/* polling remains authoritative */}
            }
        });
    }
}
