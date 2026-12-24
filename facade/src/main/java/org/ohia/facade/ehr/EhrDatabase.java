package org.ohia.facade.ehr;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PreDestroy;
import java.util.function.Function;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.ohia.facade.common.EhrUnavailableException;
import org.ohia.facade.config.EhrProperties;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The connection to the practice's records: schema {@code ehr}, own database user. HAPI's tables are in the same
 * PostgreSQL but this user has no rights on them.
 *
 * <p>Opened, and its schema brought up to date, on first use. So the service starts without a database, and a database
 * fault stops only the practice's seat.
 */
@Component
public class EhrDatabase {

    private final EhrProperties props;
    private HikariDataSource pool;
    private boolean migrated;

    public EhrDatabase(EhrProperties props) {
        this.props = props;
    }

    /** Runs the work in one transaction: all of it is stored, or none. */
    public <T> T inTransaction(Function<JdbcTemplate, T> work) {
        HikariDataSource source = ready();
        try {
            return new TransactionTemplate(new DataSourceTransactionManager(source)).execute(status -> work.apply(new JdbcTemplate(source)));
        } catch (CannotCreateTransactionException | DataAccessResourceFailureException e) {
            throw unavailable(e);
        }
    }

    private synchronized HikariDataSource ready() {
        if (blank(props.jdbcUrl()) || blank(props.password())) {
            throw new EhrUnavailableException("The medical practice's records are switched off on this server. "
                    + "The organizer sets EHR_DB_PASSWORD (see deploy/README.md).", null);
        }
        if (pool == null) {
            HikariConfig c = new HikariConfig();
            c.setPoolName("ehr");
            c.setJdbcUrl(props.jdbcUrl());
            c.setUsername(props.user());
            c.setPassword(props.password());
            c.setMaximumPoolSize(4);
            c.setMinimumIdle(0);
            c.setConnectionTimeout(5000);
            c.setInitializationFailTimeout(-1);   // connect when asked, not now
            pool = new HikariDataSource(c);
        }
        if (!migrated) {
            try {
                Flyway.configure().dataSource(pool).schemas("ehr").locations("classpath:ehr-db").load().migrate();
                migrated = true;
            } catch (FlywayException e) {
                throw unavailable(e);
            }
        }
        return pool;
    }

    private static EhrUnavailableException unavailable(Exception e) {
        return new EhrUnavailableException("The database with the medical practice's records does not answer, or its tables could not be set up. "
                + "The reason is in this service's log.", e);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    @PreDestroy
    synchronized void close() {
        if (pool != null) {
            pool.close();
        }
    }
}
