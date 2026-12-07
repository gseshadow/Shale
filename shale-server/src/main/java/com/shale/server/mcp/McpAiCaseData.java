package com.shale.server.mcp;

import com.shale.data.config.AcceptanceVerificationBudget;

import com.shale.data.config.DataSources;
import com.shale.data.security.ai.*;
import com.shale.server.oauth.McpOAuthProperties;
import org.springframework.core.env.Environment;
import javax.sql.DataSource;
import java.util.List;

/** Enabled Case composition has one independent AI pool and a live, separately governed catalog verifier. */
final class McpAiCaseData implements AutoCloseable {
    private final AiInstallationReadiness installation=new AiInstallationReadiness();
    private final DataSource data,verifier;
    private final List<DataSource> forbidden;
    private final String database;
    private final McpOAuthProperties identity;
    private final AiCaseDataAttestation.Contract contract;
    private final AiExternalContract externalContract;
    private final boolean combinedVerification;
    McpAiCaseData(Environment env,McpOAuthProperties identity,DataSources sources) {
        this(configuredData(env,sources),source(env,"shale.ai.data.verifier"),
                List.of(sources.auth(),sources.runtime(),source(env,"shale.ai.oauth.bootstrap")),
                env.getRequiredProperty("shale.ai.data.database"),identity,contract(env),com.shale.server.oauth.CimdRuntimeEligibility.contract(env),
                env.getProperty("shale.ai.cimd.enabled",Boolean.class,false));
    }
    McpAiCaseData(DataSource data,DataSource verifier,List<DataSource> forbidden,String database,McpOAuthProperties identity) {
        this(data,verifier,forbidden,database,identity,AiCaseDataAttestation.Contract.V1);
    }
    McpAiCaseData(DataSource data,DataSource verifier,List<DataSource> forbidden,String database,McpOAuthProperties identity,AiCaseDataAttestation.Contract contract) {
        this(data,verifier,forbidden,database,identity,contract,AiExternalContract.CIMD_V1);
    }
    McpAiCaseData(DataSource data,DataSource verifier,List<DataSource> forbidden,String database,McpOAuthProperties identity,AiCaseDataAttestation.Contract contract,AiExternalContract externalContract) {
        this(data,verifier,forbidden,database,identity,contract,externalContract,false);
    }
    private McpAiCaseData(DataSource data,DataSource verifier,List<DataSource> forbidden,String database,McpOAuthProperties identity,
            AiCaseDataAttestation.Contract contract,AiExternalContract externalContract,boolean combinedVerification) {
        this.externalContract=java.util.Objects.requireNonNull(externalContract);
        this.combinedVerification=combinedVerification;
        this.contract=java.util.Objects.requireNonNull(contract);
        this.data=java.util.Objects.requireNonNull(data);this.verifier=java.util.Objects.requireNonNull(verifier);
        this.forbidden=List.copyOf(forbidden);this.database=java.util.Objects.requireNonNull(database);this.identity=java.util.Objects.requireNonNull(identity);
        McpPayloadLogFilter.installSqlProtection();
        // The external composition attests this same predecessor before either boundary is published.
        if(!combinedVerification)ready(com.shale.data.config.InstallationVerificationBudget.deadline());
    }
    synchronized void ready(long deadline) {
        installation.requireOpen();
        try {
            if(combinedVerification)throw new AiInstallationReadiness.Unavailable();
            attestation(deadline).verify();
            if(deadline-System.nanoTime()<=0 || Thread.currentThread().isInterrupted())
                throw new AiInstallationReadiness.Unavailable();
            installation.verified();
        }
        catch(RuntimeException | Error failure) { installation.withdraw();throw failure; }
    }
    void requireInstallationReady() { installation.requireReady(); }
    AiInstallationReadiness installationReadiness() { return installation; }
    @Override public void close() { installation.close(); }
    AiCaseDataAttestation attestation(long deadline) {
        return new AiCaseDataAttestation(McpJdbcDeadline.installation(data,deadline),McpJdbcDeadline.installation(verifier,deadline),
                forbidden.stream().map(d->McpJdbcDeadline.identityProbe(d,deadline)).toList(),database,identity.issuer(),identity.resource(),
                identity.identity()==McpOAuthProperties.Identity.PRODUCTION,contract,externalContract);
    }
    AiCaseDataRequest authenticate(String token,long deadline) {
        long generation=installation.admissionGeneration();
        return installation.confirm(generation,AiCaseDataAccess.authenticate(new McpJdbcDeadline(data,deadline),token,identity.issuer(),identity.resource(),deadline));
    }
    IntegrationCaseReader reader(long deadline,AiCaseDataRequest request) {
        requireInstallationReady();
        request.requireInstallationReady();
        return new AiCaseDataAccess(new McpJdbcDeadline(data,deadline),until->new McpJdbcDeadline(data,until),request);
    }
    private static DataSource configuredData(Environment env,DataSources sources) {
        contract(env); // Reject missing/unknown versions before allocating any pool.
        com.shale.server.oauth.CimdRuntimeEligibility.contract(env);
        // Resolve every dedicated setting before allocating the independent pool.
        var config=new com.shale.data.config.Config(env::getProperty);
        com.shale.data.config.AiJdbcUrl.validate(config.aiCaseDataJdbcUrl());config.aiCaseDataUser();config.aiCaseDataPassword();
        for(String prefix:List.of("shale.ai.data.verifier","shale.ai.oauth.bootstrap")) {
            com.shale.data.config.AiJdbcUrl.validate(required(env,prefix+".jdbc-url"));
            for(String suffix:List.of(".jdbc-url",".username",".password"))required(env,prefix+suffix);
        }
        required(env,"shale.ai.data.database");
        return sources.aiCaseData();
    }
    static AiCaseDataAttestation.Contract contract(Environment env) {
        return AiCaseDataAttestation.Contract.valueOf(required(env,"shale.ai.data.contract-version"));
    }
    private static String required(Environment env,String key) {
        String value=env.getRequiredProperty(key);
        if(value.isBlank())throw new IllegalStateException("Incomplete AI Case datasource configuration.");
        return value;
    }
    private static DataSource source(Environment env,String prefix) {
        String url=com.shale.data.config.AiJdbcUrl.validate(required(env,prefix+".jdbc-url"));
        String username=required(env,prefix+".username"),password=required(env,prefix+".password");
        McpPayloadLogFilter.installSqlProtection();
        var source=new com.microsoft.sqlserver.jdbc.SQLServerDataSource();
        source.setURL(url);source.setUser(username);source.setPassword(password);
        source.setLoginTimeout(AcceptanceVerificationBudget.loginSeconds(2));source.setSocketTimeout(AcceptanceVerificationBudget.networkMillis(5000));source.setEncrypt("true");source.setTrustServerCertificate(false);
        return source;
    }
}
