package org.ohia.facade.ehr;

import com.sun.net.httpserver.HttpServer;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;

/**
 * A real PostgreSQL set up as deploy/ does it (one database with HAPI's tables in it, and a user "ehr" that owns only
 * the schema "ehr"), and a stand-in data host that serves the practice's records.
 */
public final class EhrFixtures {

    public static final String TOKEN = "unit-test-token-123";
    public static final String AUTH = "Bearer " + TOKEN;
    static final String PASSWORD = "a-test-password";
    /** What the data host serves instead of the file in the test resources, by file name. */
    public static final Map<String, byte[]> replaced = new ConcurrentHashMap<>();
    static final EmbeddedPostgres POSTGRES;
    static final HttpServer HOST;

    static {
        try {
            POSTGRES = EmbeddedPostgres.builder().start();
            HOST = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            HOST.createContext("/testref/records/", ex -> {
                byte[] body = file(ex.getRequestURI().getPath().substring("/testref/records/".length()));
                ex.sendResponseHeaders(body == null ? 404 : 200, body == null ? -1 : body.length);
                if (body != null) {
                    ex.getResponseBody().write(body);
                }
                ex.close();
            });
            HOST.start();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private EhrFixtures() {
    }

    static byte[] file(String name) throws IOException {
        if (replaced.containsKey(name)) {
            return replaced.get(name);
        }
        try (InputStream in = EhrFixtures.class.getResourceAsStream("/uc08-kidney/records/" + name)) {
            return in == null ? null : in.readAllBytes();
        }
    }

    /** A new, empty database, and the settings that point the service at it. */
    public static String configure(DynamicPropertyRegistry r, String database) {
        String url = "jdbc:postgresql://localhost:" + POSTGRES.getPort() + "/" + database;
        try {
            sql("postgres", "CREATE DATABASE " + database);
            sql("postgres", "DO $$ BEGIN IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'ehr') THEN CREATE ROLE ehr LOGIN PASSWORD '" + PASSWORD + "'; END IF; END $$");
            sql(database, "CREATE TABLE public.hfj_resource (id int); INSERT INTO public.hfj_resource VALUES (1); CREATE SCHEMA ehr AUTHORIZATION ehr");
            String data = Files.createTempDirectory("ehr-test").toString();
            r.add("facade.data-dir", () -> data);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        r.add("facade.api-token", () -> TOKEN);
        r.add("facade.ehr.jdbc-url", () -> url);
        r.add("facade.ehr.password", () -> PASSWORD);
        r.add("facade.ehr.data-base-url", () -> "http://127.0.0.1:" + HOST.getAddress().getPort());
        r.add("facade.ehr.data-ref", () -> "testref");
        r.add("facade.ehr.records-path", () -> "records");
        return url;
    }

    static void sql(String database, String statement) throws Exception {
        try (Connection c = DriverManager.getConnection(POSTGRES.getJdbcUrl("postgres", database)); Statement s = c.createStatement()) {
            s.execute(statement);
        }
    }

    /** The database as its administrator sees it. */
    static JdbcTemplate admin(String database) {
        return new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl("postgres", database)));
    }

    /** The database as the service's own user sees it. */
    static JdbcTemplate asEhr(String url) {
        return new JdbcTemplate(new DriverManagerDataSource(url, "ehr", PASSWORD));
    }
}
