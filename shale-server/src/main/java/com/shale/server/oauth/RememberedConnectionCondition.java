package com.shale.server.oauth;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/** Trusted configuration only; dormant startup creates no management capability or route. */
public final class RememberedConnectionCondition implements Condition {
    @Override public boolean matches(ConditionContext context,AnnotatedTypeMetadata metadata) {
        var env=context.getEnvironment();
        return env.getProperty("shale.ai.cimd.enabled",Boolean.class,false)
                && ("REMEMBERED_V1".equals(env.getProperty("shale.ai.cimd.contract-version")) || "UNTIL_REVOKED_V1".equals(env.getProperty("shale.ai.cimd.contract-version")));
    }
}
