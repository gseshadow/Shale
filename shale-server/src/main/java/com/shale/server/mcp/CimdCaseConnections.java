package com.shale.server.mcp;

import javax.sql.DataSource;
import java.util.Objects;
import java.util.function.LongFunction;

/** Supplied restricted sources, bounded by the original request deadline. No pool ownership. */
public record CimdCaseConnections(LongFunction<DataSource> data,LongFunction<DataSource> reviewer,
        LongFunction<DataSource> installationData,LongFunction<DataSource> installationReviewer) {
    public CimdCaseConnections(LongFunction<DataSource> data,LongFunction<DataSource> reviewer) {
        this(data,reviewer,data,reviewer);
    }
    public CimdCaseConnections {Objects.requireNonNull(data);Objects.requireNonNull(reviewer);Objects.requireNonNull(installationData);Objects.requireNonNull(installationReviewer);}
    @Override public String toString(){return "CimdCaseConnections[redacted]";}
    /** Existing deadline decoration shared with manual MCP composition. */
    public static LongFunction<DataSource> installationBounded(DataSource source){return deadline->McpJdbcDeadline.installation(source,deadline);}
    public static LongFunction<DataSource> bounded(DataSource source){return deadline->new McpJdbcDeadline(source,deadline);}
}
