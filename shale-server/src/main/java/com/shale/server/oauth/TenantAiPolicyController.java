package com.shale.server.oauth;

import com.shale.data.security.ai.AiIntegrationSecurityService.Policy;
import com.shale.data.security.ai.AiIntegrationSecurityService.RowVersion;
import com.shale.data.security.ai.AiOAuthExchangeStore.Owner;
import com.shale.data.security.ai.AiTenantPolicySettings;
import com.shale.server.runtime.DurableSessionStore;
import com.shale.server.runtime.ServerAuthSessionService;
import com.shale.server.runtime.ShaleAuthTokenService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.HexFormat;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/settings/ai-connections")
@Profile({"azure", "prod"})
@ConditionalOnProperty(name = {"shale.ai.cimd.enabled", "shale.ai.tenant-policy-settings.enabled"}, havingValue = "true")
public final class TenantAiPolicyController {
    private final Function<Owner, AiTenantPolicySettings> settings;
    private final ShaleOAuthHuman humans;

    @Autowired
    public TenantAiPolicyController(@Qualifier("tenantAiPolicySettings") Function<Owner, AiTenantPolicySettings> settings,
                                   ShaleAuthTokenService tokens, ServerAuthSessionService auth, DurableSessionStore sessions) {
        this(settings, new ShaleOAuthHuman(tokens, auth, sessions));
    }

    TenantAiPolicyController(Function<Owner, AiTenantPolicySettings> settings, ShaleOAuthHuman humans) {
        this.settings = settings;
        this.humans = humans;
    }

    @GetMapping
    public ResponseEntity<State> inspect(HttpServletRequest request) {
        return apply(request, AiTenantPolicySettings::inspect);
    }

    @PostMapping("/enable")
    public ResponseEntity<State> enable(HttpServletRequest request, @RequestBody Enable body) {
        return apply(request, (store, session) -> store.enable(session, body.version()));
    }

    private ResponseEntity<State> apply(HttpServletRequest request,
                                       java.util.function.BiFunction<AiTenantPolicySettings, java.util.UUID, Policy> operation) {
        ShaleOAuthHuman.Identity human;
        try {
            human = humans.authenticate(request);
        } catch (SecurityException denied) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "A current browser session is required.");
        }
        try {
            Policy policy = operation.apply(settings.apply(new Owner(human.tenant(), human.user())), human.session());
            String version = policy.rowVersion() == null ? null : HexFormat.of().formatHex(policy.rowVersion().bytes());
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new State(policy.enabled(), version));
        } catch (AiTenantPolicySettings.Conflict conflict) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Tenant AI policy changed. Check its current status.");
        } catch (SecurityException denied) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Current tenant administrator access is required.");
        } catch (IllegalStateException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Tenant AI settings are unavailable.");
        }
    }

    public record State(boolean enabled, String rowVersion) { }

    public record Enable(String rowVersion) {
        private RowVersion version() {
            if (rowVersion == null) return null;
            if (!rowVersion.matches("[0-9a-f]{16}")) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid tenant policy version.");
            }
            return new RowVersion(HexFormat.of().parseHex(rowVersion));
        }
    }
}
