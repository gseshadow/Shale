package com.shale.server.oauth;

import com.shale.data.security.ai.AiIntegrationSecurityService.Policy;
import com.shale.data.security.ai.AiOAuthExchangeStore.Owner;
import com.shale.data.security.ai.AiTenantPolicySettings;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class TenantAiPolicyControllerTest {
    private final ShaleOAuthHuman humans = mock(ShaleOAuthHuman.class);
    private final UUID sessionA = UUID.randomUUID();
    private final UUID sessionB = UUID.randomUUID();
    private final AiTenantPolicySettings a = mock(AiTenantPolicySettings.class);
    private final AiTenantPolicySettings b = mock(AiTenantPolicySettings.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new TenantAiPolicyController(
            Map.of(new Owner(7, 71), a, new Owner(8, 81), b)::get, humans)).build();
    private static final String PATH = "/api/settings/ai-connections";

    @Test void dormantConfigurationDoesNotPublishSettings() {
        new ApplicationContextRunner().withUserConfiguration(TenantAiPolicyController.class)
                .withPropertyValues("spring.profiles.active=azure", "shale.ai.cimd.enabled=true")
                .run(context -> assertFalse(context.containsBean("tenantAiPolicyController")));
    }

    @Test void settingsDeriveTenantAndActorOnlyFromAuthenticatedBrowser() throws Exception {
        when(humans.authenticate(any())).thenReturn(new ShaleOAuthHuman.Identity(7, 71, sessionA),
                new ShaleOAuthHuman.Identity(8, 81, sessionB));
        when(a.enable(eq(sessionA), isNull())).thenReturn(new Policy(true, null));
        when(b.inspect(sessionB)).thenReturn(new Policy(false, null));

        mvc.perform(post(PATH + "/enable").param("tenant", "8").param("user", "81")
                        .contentType("application/json").content("{\"rowVersion\":null}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true))
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get(PATH)).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
        verify(a).enable(sessionA, null);
        verify(b).inspect(sessionB);
        verifyNoMoreInteractions(a, b);
    }

    @Test void requiresBrowserAndCurrentAdministratorAndHidesDatabaseErrors() throws Exception {
        when(humans.authenticate(any())).thenThrow(new SecurityException());
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        verifyNoInteractions(a, b);

        doReturn(new ShaleOAuthHuman.Identity(7, 71, sessionA)).when(humans).authenticate(any());
        when(a.inspect(sessionA)).thenThrow(new SecurityException("synthetic private detail"),
                new IllegalStateException("synthetic private detail"));
        mvc.perform(get(PATH)).andExpect(status().isForbidden());
        mvc.perform(get(PATH)).andExpect(status().isServiceUnavailable())
                .andExpect(result -> assertFalse(result.getResponse().getErrorMessage().contains("private detail")));

        mvc.perform(post(PATH + "/enable").contentType("application/json").content("{\"rowVersion\":\"bad\"}"))
                .andExpect(status().isBadRequest());
        verify(a, never()).enable(any(), any());
    }
}
