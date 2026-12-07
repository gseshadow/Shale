package com.shale.server.mcp;

import com.shale.data.config.AcceptanceVerificationBudget;

import com.shale.data.config.DataSources;
import com.shale.data.security.ai.AiAccessTokenValidator;
import com.shale.data.security.ai.AiCaseDataAccess.AuthenticationFailure;
import com.shale.data.security.ai.AiCaseDataRequest;
import com.shale.data.security.ai.AiCimdCaseData;
import com.shale.data.security.ai.AiExternalContract;
import com.shale.server.oauth.McpOAuthProperties;
import com.shale.server.diagnostics.AiStartupControls.Control;
import com.shale.server.diagnostics.AiStartupControls.Value;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import io.modelcontextprotocol.modern.McpSchema;
import io.modelcontextprotocol.modern.server.McpServer;
import io.modelcontextprotocol.modern.server.transport.HttpServletMcpTransport;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.savedrequest.NullRequestCache;
import tools.jackson.core.*;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.json.JsonMapper;
import java.util.List;
import java.util.Map;

@Configuration(proxyBeanMethods=false)
@Import({McpSearchConfiguration.class,McpOverviewConfiguration.class,McpCimdConfiguration.class})
@EnableConfigurationProperties({McpTransportProperties.class,McpOAuthProperties.class})
public class McpTransportConfiguration {
    private McpCaseCompositionPolicy startupPolicy;
    private Map<Control, Value> startupGateControls = Map.of();

    /** Boolean-only observations; inspecting these cannot instantiate or attest an AI boundary. */
    public Map<Control, Value> startupPolicyControls() {
        return startupPolicy == null ? Map.of() : startupPolicy.startupControls();
    }

    public Map<Control, Value> startupGateControls() { return startupGateControls; }

    /** Existing bean metadata only, including replacements; never initializes a boundary/handler. */
    public Map<Control, Value> startupBoundaryRegistrations(
            org.springframework.beans.factory.config.ConfigurableListableBeanFactory factory) {
        return Map.of(Control.CASE_DATA, initialized(factory, McpAiCaseData.class),
                Control.SEARCH, initialized(factory, McpSearchHandler.class),
                Control.OVERVIEW, initialized(factory, McpOverviewHandler.class));
    }

    private static Value initialized(org.springframework.beans.factory.config.ConfigurableListableBeanFactory factory,
            Class<?> type) {
        String[] names = factory.getBeanNamesForType(type, true, false);
        if (names.length == 0) return Value.FALSE;
        return names.length == 1 && factory.containsSingleton(names[0]) ? Value.TRUE : Value.UNKNOWN;
    }

    @Bean
    McpCaseCompositionPolicy mcpCaseCompositionPolicy(Environment environment, McpOAuthProperties identity) {
        startupPolicy = new McpCaseCompositionPolicy(environment, identity);
        return startupPolicy;
    }

    @Bean(initMethod="report")
    McpCaseReadiness mcpCaseReadiness(McpCaseCompositionPolicy policy, ObjectProvider<McpAiCaseData> boundary,
            ObjectProvider<AiCimdCaseData> external) {
        if (policy.boundaryRequired()) external.getIfAvailable(); // Complete the combined startup proof before reporting.
        return new McpCaseReadiness(policy, boundary);
    }
    static JacksonMcpJsonMapper mapper() {
        return mapper(8,8192);
    }
    /** Trusted, bounded server output includes composed schemas deeper than request arguments. */
    static JacksonMcpJsonMapper responseMapper() { return mapper(32,65536); }
    private static JacksonMcpJsonMapper mapper(int depth,int stringLength) {
        McpPayloadLogFilter.install();
        var factory=JsonFactory.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(depth).maxStringLength(stringLength).maxNumberLength(20).build()).build();
        return new JacksonMcpJsonMapper(JsonMapper.builder(factory).enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build());
    }
    static McpServer server(String version, JacksonMcpJsonMapper mapper) {
        return server(version,mapper,null);
    }
    static McpServer server(String version,JacksonMcpJsonMapper mapper,McpSearchHandler search) {
        return server(version,mapper,search,null);
    }
    static McpServer server(String version,JacksonMcpJsonMapper mapper,McpSearchHandler search,McpOverviewHandler overview) {
        return McpServer.builder().serverInfo(McpSchema.Implementation.builder("shale-mcp",version).build())
                .supportedVersions(List.of(McpGate.PROTOCOL)).jsonMapper(mapper)
                .feature(new McpCatalog(search,overview,McpSchema.Implementation.builder("shale-mcp",version).build())).build();
    }
    @Bean @Order(0)
    SecurityFilterChain mcpTransportChain(HttpSecurity http, McpTransportProperties transport, McpOAuthProperties identity,
            Environment env, ObjectProvider<AiAccessTokenValidator> validators, ObjectProvider<DeadlineAccess> bounded, ObjectProvider<McpAiCaseData> confined, McpCaseCompositionPolicy policy, ObjectProvider<AiCimdCaseData> cimd) throws Exception {
        policy.requireTransport();
        transport.validate(identity);
        http.securityMatcher(request -> {
            String path=request.getRequestURI().substring(request.getContextPath().length());
            return path.equals("/mcp") || path.equals(com.shale.server.oauth.OAuthMetadataContract.PROTECTED_RESOURCE_PATH);
        });
        http.formLogin(AbstractHttpConfigurer::disable).httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable).csrf(AbstractHttpConfigurer::disable).anonymous(AbstractHttpConfigurer::disable)
                .requestCache(c->c.requestCache(new NullRequestCache()))
                .securityContext(c->c.securityContextRepository(new NullSecurityContextRepository()))
                .sessionManagement(c->c.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(c->c.anyRequest().permitAll());
        boolean globalEnabled = env.getProperty("shale.ai.enabled",Boolean.class,false);
        http.addFilterBefore(new McpGate(transport,identity,globalEnabled,
                (token,deadline)->{
                    var protectedData=confined.getIfAvailable();
                    if(protectedData!=null) return authenticateConfined(protectedData,cimd.getIfAvailable(),token,deadline);
                    if(policy.production())throw new SecurityException("Confined ACCESS required.");
                    var fixture=validators.getIfAvailable();
                    return fixture!=null?fixture.validate(token):bounded.getObject().validate(token,deadline);
                },System::nanoTime),SecurityContextHolderFilter.class);
        var chain = http.build();
        startupGateControls = Map.of(Control.AI, Value.of(globalEnabled), Control.MCP, Value.of(transport.enabled()));
        return chain;
    }
    static AiCaseDataRequest authenticateConfined(McpAiCaseData predecessor,
            AiCimdCaseData external,String token,long deadline) {
        if(external==null) return predecessor.authenticate(token,deadline);
        // All issued tokens have the same opaque format. Prefer the configured persistent contract.
        // Only a SQL rejection permits trying the other independently authorized credential store.
        boolean persistentFirst=external.contract()==AiExternalContract.UNTIL_REVOKED_V1;
        try {
            return persistentFirst?external.authenticate(token,deadline):predecessor.authenticate(token,deadline);
        } catch(AuthenticationFailure rejected) {
            if(rejected.reason()!=AuthenticationFailure.Reason.SQL_REJECTED)
                throw rejected;
            return persistentFirst?predecessor.authenticate(token,deadline):external.authenticate(token,deadline);
        }
    }
    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnExpression("'${shale.ai.mcp.case-data-composition-enabled:false}' == 'true' || ('${shale.ai.enabled:false}' == 'true' && '${shale.ai.mcp.enabled:false}' == 'true' && ('${shale.ai.mcp.search-cases-enabled:false}' == 'true' || '${shale.ai.mcp.get-case-overview-enabled:false}' == 'true'))")
    @org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean(McpAiCaseData.class)
    McpAiCaseData mcpAiCaseData(Environment env,McpOAuthProperties identity,DataSources sources,McpCaseCompositionPolicy policy) {
        policy.requireBoundary();
        return new McpAiCaseData(env,identity,sources);
    }
    @Bean(destroyMethod="close")
    @org.springframework.boot.autoconfigure.condition.ConditionalOnExpression("'${shale.ai.enabled:false}' == 'true' && '${shale.ai.mcp.enabled:false}' == 'true' && ('${shale.ai.mcp.case-data-composition-enabled:false}' == 'true' || '${shale.ai.mcp.search-cases-enabled:false}' == 'true' || '${shale.ai.mcp.get-case-overview-enabled:false}' == 'true')")
    McpInstallationMonitor mcpInstallationMonitor(McpAiCaseData predecessor,
            ObjectProvider<AiCimdCaseData> externalProvider) {
        var external=externalProvider.getIfAvailable();
        return new McpInstallationMonitor(external==null ? McpInstallationMonitor.Scope.CASE : McpInstallationMonitor.Scope.CASE_AND_EXTERNAL,()->{
            long deadline=com.shale.data.config.InstallationVerificationBudget.deadline();
            if(external==null)predecessor.ready(deadline);
            else external.ready(deadline);
        },predecessor::close);
    }
    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean({AiAccessTokenValidator.class,DeadlineAccess.class})
    @ConditionalOnProperty(name={"shale.ai.mcp.enabled","shale.ai.enabled"},havingValue="true")
    @Profile("!azure & !prod")
    DeadlineAccess mcpAccessAuthenticator(McpOAuthProperties identity, Environment env, ObjectProvider<DataSources> sources) {
        var source=new com.microsoft.sqlserver.jdbc.SQLServerDataSource();
        source.setURL(env.getRequiredProperty("shale.ai.oauth.bootstrap.jdbc-url"));
        source.setUser(env.getRequiredProperty("shale.ai.oauth.bootstrap.username"));
        source.setPassword(env.getRequiredProperty("shale.ai.oauth.bootstrap.password"));
        source.setLoginTimeout(AcceptanceVerificationBudget.loginSeconds(2)); source.setSocketTimeout(AcceptanceVerificationBudget.networkMillis(5000));
        return (token,deadline)-> {
            var bootstrap=new McpJdbcDeadline(source,deadline);
            var runtime=new McpJdbcDeadline(sources.getObject().runtime(),deadline);
            return new AiAccessTokenValidator(()-> {
                try { return bootstrap.getConnection(); }
                catch(java.sql.SQLException unavailable) { throw new SecurityException("Integration authentication failed."); }
            },runtime,env.getProperty("shale.ai.enabled",Boolean.class,false),identity.issuer(),identity.resource()).validate(token);
        };
    }
    @FunctionalInterface interface DeadlineAccess { com.shale.data.security.ai.VerifiedIntegrationContext validate(String token,long deadline); }
    @Bean
    @ConditionalOnProperty(name="shale.ai.mcp.enabled",havingValue="true")
    org.springframework.boot.web.servlet.FilterRegistrationBean<McpBodyFilter> mcpBodyAdmission() {
        var registration=new org.springframework.boot.web.servlet.FilterRegistrationBean<>(new McpBodyFilter());
        registration.addUrlPatterns("/mcp");registration.setDispatcherTypes(jakarta.servlet.DispatcherType.REQUEST,jakarta.servlet.DispatcherType.ASYNC);
        registration.setAsyncSupported(true);registration.setOrder(org.springframework.core.Ordered.HIGHEST_PRECEDENCE+10);
        return registration;
    }
    @Bean
    @ConditionalOnProperty(name="shale.ai.mcp.enabled",havingValue="true")
    ServletRegistrationBean<HttpServletMcpTransport> mcpServlet(ObjectProvider<BuildProperties> builds,ObjectProvider<McpSearchHandler> searches,ObjectProvider<McpOverviewHandler> overviews) {
        var build=builds.getIfAvailable();
        String version=build == null ? "development" : build.getVersion();
        var mapper=mapper();
        var servlet=HttpServletMcpTransport.builder(server(version,mapper,searches.getIfAvailable(),overviews.getIfAvailable())).jsonMapper(mapper).endpoint("/mcp")
                .maxRequestSize(8192).keepAliveInterval(null)
                // The namespace security gate uses exact configured Origin values before this servlet.
                .httpHeaderValidator(headers->{})
                .contextExtractor(request->{
                    var context=new java.util.HashMap<String,Object>();context.put(McpGate.AUTHORITY,request.getAttribute(McpGate.AUTHORITY));context.put(McpGate.DEADLINE,request.getAttribute(McpGate.DEADLINE));
                    if(request.getAttribute(McpGate.ACCESS)!=null)context.put(McpGate.ACCESS,request.getAttribute(McpGate.ACCESS));
                    return McpTransportContext.create(context);
                })
                .build();
        var registration=new ServletRegistrationBean<>(servlet,"/mcp");
        registration.setName("shaleMcp");registration.setAsyncSupported(true);registration.setLoadOnStartup(1);
        return registration;
    }
}
