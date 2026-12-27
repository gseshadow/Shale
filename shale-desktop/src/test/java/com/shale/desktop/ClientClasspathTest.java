package com.shale.desktop;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNull;

class ClientClasspathTest {
    @Test void noDatabaseRuntime() {
        var loader = getClass().getClassLoader();
        for (String resource : new String[] {
                "com/shale/data/dao/UserDao.class", "com/zaxxer/hikari/HikariDataSource.class",
                "com/microsoft/sqlserver/jdbc/SQLServerDriver.class", "META-INF/services/java.sql.Driver",
                "application.properties", "application.properties.example"
        }) assertNull(loader.getResource(resource), resource);
    }
}
