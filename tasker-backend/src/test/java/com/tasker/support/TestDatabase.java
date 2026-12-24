package com.tasker.support;

import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.Map;

/** The same PostgreSQL and PostGIS as in production, kept in memory because tests throw it away. */
public final class TestDatabase {

    private TestDatabase() {}

    public static PostgreSQLContainer create() {
        return new PostgreSQLContainer(
                DockerImageName.parse("postgis/postgis:16-3.4").asCompatibleSubstituteFor("postgres"))
                .withTmpFs(Map.of("/var/lib/postgresql/data", "rw"))
                .withCommand("postgres", "-c", "fsync=off", "-c", "full_page_writes=off");
    }
}
