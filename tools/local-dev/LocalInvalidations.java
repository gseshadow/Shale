package localdev;

import com.shale.core.model.ReleaseChannel;
import com.shale.server.live.InvalidationPublisher;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/** Replace only the outbound transport in the isolated API process. */
public final class LocalInvalidations implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    @Override public void initialize(ConfigurableApplicationContext context) {
        context.getBeanFactory().addBeanPostProcessor(new BeanPostProcessor() {
            @Override public Object postProcessAfterInitialization(Object bean, String name) {
                if (!(bean instanceof InvalidationPublisher)) return bean;
                return new InvalidationPublisher() {
                    @Override public void sessionInvalidated(int tenant, UUID session) {
                        try {
                            Files.writeString(Path.of("hint-" + session), Integer.toString(tenant));
                        } catch (IOException failure) {
                            throw new IllegalStateException("Local invalidation unavailable");
                        }
                    }
                    @Override public void applicationPolicyChanged(ReleaseChannel channel) {
                        // Only session invalidation is emulated.
                    }
                };
            }
        });
    }
}

