/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.storage.rdbms;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;

import org.apache.logging.log4j.Logger;
import org.dspace.services.factory.DSpaceServicesFactory;

/**
 * Caches the seeded unit-test H2 database (Flyway migrations + registry/metadata callbacks)
 * in a SQL snapshot during the lifetime of a test JVM, then restores it for subsequent
 * test classes instead of rerunning the migrations and importers.
 *
 * @author Vincenzo Mecca (vins01-4science - vincenzo.mecca at 4science.com)
 */
public final class TestDatabaseSnapshot {

    private static final Logger log = org.apache.logging.log4j.LogManager.getLogger(TestDatabaseSnapshot.class);
    private static final String ENABLED_PROPERTY = "dspace.test.db.snapshot";

    private static Path snapshotFile;

    private TestDatabaseSnapshot() { }

    public static boolean restoreIfAvailable() throws SQLException {
        if (!isEnabled() || snapshotFile == null || !Files.isRegularFile(snapshotFile)) {
            return false;
        }
        long start = System.nanoTime();
        try (Connection connection = getDataSource().getConnection();
             Statement statement = connection.createStatement()) {
            if (!isH2(connection)) {
                return false;
            }
            // The H2 in-memory database can still contain the schema from a previous
            // test class in the same JVM (e.g. legacy AbstractIntegrationTest classes
            // sharing the kernel). Clear it before replaying the snapshot DDL.
            statement.execute("DROP ALL OBJECTS");
            statement.execute("RUNSCRIPT FROM '" + escape(snapshotFile) + "' CHARSET 'UTF-8'");
        }
        log.info("Restored unit-test database snapshot {} in {} ms",
                 snapshotFile, (System.nanoTime() - start) / 1_000_000);
        return true;
    }

    public static void saveSnapshot() throws SQLException {
        if (!isEnabled()) {
            return;
        }
        long start = System.nanoTime();
        try (Connection connection = getDataSource().getConnection();
             Statement statement = connection.createStatement()) {
            if (!isH2(connection)) {
                return;
            }
            if (snapshotFile == null) {
                try {
                    snapshotFile = Files.createTempFile("dspace-unit-db-", ".sql");
                    snapshotFile.toFile().deleteOnExit();
                } catch (IOException e) {
                    throw new SQLException("Unable to create unit-test database snapshot file", e);
                }
            }
            statement.execute("SCRIPT TO '" + escape(snapshotFile) + "' CHARSET 'UTF-8'");
        }
        log.info("Saved unit-test database snapshot {} in {} ms",
                 snapshotFile, (System.nanoTime() - start) / 1_000_000);
    }

    private static boolean isEnabled() {
        return !"false".equalsIgnoreCase(System.getProperty(ENABLED_PROPERTY, "true"));
    }

    private static boolean isH2(Connection connection) throws SQLException {
        return connection.getMetaData().getDatabaseProductName().toLowerCase().contains("h2");
    }

    private static String escape(Path path) {
        return path.toAbsolutePath().toString().replace("'", "''");
    }

    private static DataSource getDataSource() {
        return DSpaceServicesFactory.getInstance()
                                    .getServiceManager()
                                    .getServiceByName("dataSource", DataSource.class);
    }
}
