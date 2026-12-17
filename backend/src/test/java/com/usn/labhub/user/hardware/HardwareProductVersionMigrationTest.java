package com.usn.labhub.user.hardware;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HardwareProductVersionMigrationTest {

    private static final List<String> V17_TABLES = List.of(
            "LAB_HARDWARE_PRODUCT",
            "LAB_HARDWARE_VERSION",
            "LAB_PROJECT_HARDWARE_VERSION"
    );

    @Test
    void migratesFromV16AndExtendsMediaForNonImageAttachments() {
        String url = "jdbc:h2:mem:hardware-product-version-migration;MODE=MySQL;DB_CLOSE_DELAY=-1";
        Flyway.configure()
                .dataSource(url, "sa", "")
                .locations("classpath:db/migration")
                .target("16")
                .load()
                .migrate();

        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(url, "sa", ""));

        Flyway.configure()
                .dataSource(url, "sa", "")
                .locations("classpath:db/migration")
                .load()
                .migrate();

        for (String table : V17_TABLES) {
            assertEquals(1, tableCount(jdbc, table), table + " should exist");
        }

        assertUniqueIndex(jdbc, "LAB_HARDWARE_PRODUCT", "UK_HARDWARE_PRODUCT_PROJECT_CODE");
        assertUniqueIndex(jdbc, "LAB_HARDWARE_VERSION", "UK_HARDWARE_VERSION_PRODUCT_NO");
        assertUniqueIndex(jdbc, "LAB_PROJECT_HARDWARE_VERSION", "UK_PROJECT_HARDWARE_VERSION");

        assertEquals(1, columnCount(jdbc, "LAB_EXPERIMENT_REVISION", "HARDWARE_VERSION_ID"));
        assertEquals(1, columnCount(jdbc, "LAB_MEDIA_OBJECT", "KIND"));

        insertMedia(jdbc, "HARDWARE_VERSION", "application/pdf", 0, 0, "PCB", 1);
        assertThrows(DataIntegrityViolationException.class,
                () -> insertMedia(jdbc, "UNKNOWN", "image/png", 8, 8, null, 2));
        assertThrows(DataIntegrityViolationException.class,
                () -> insertMedia(jdbc, "HARDWARE_VERSION", "application/pdf", 0, 0, "BOGUS", 3));
    }

    @Test
    void migrationIsAdditive() throws IOException {
        String sql = new String(new ClassPathResource(
                "db/migration/V17__create_hardware_product_version_tables.sql"
        ).getInputStream().readAllBytes(), StandardCharsets.UTF_8).toUpperCase();
        String normalized = sql.replace(String.valueOf((char) 96), "");

        assertFalse(normalized.contains("DROP TABLE"));
        assertFalse(normalized.contains("TRUNCATE TABLE"));
        assertFalse(normalized.contains("RENAME TABLE"));
        assertTrue(normalized.contains("DROP CONSTRAINT CK_MEDIA_OWNER_TYPE"));
        assertTrue(normalized.contains("DROP CONSTRAINT CK_MEDIA_CONTENT_TYPE"));
        assertTrue(normalized.contains("DROP CONSTRAINT CK_MEDIA_DIMENSIONS"));
        assertTrue(normalized.contains("'HARDWARE_PRODUCT'"));
        assertTrue(normalized.contains("'HARDWARE_VERSION'"));
        assertTrue(normalized.contains("'APPLICATION/PDF'"));
        assertTrue(normalized.contains("ADD COLUMN KIND"));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "USNHUB_TEST_MYSQL_URL", matches = "jdbc:mysql:.*")
    void migratesOnRealMysqlAndEnforcesMediaConstraints() {
        String url = System.getenv("USNHUB_TEST_MYSQL_URL");
        String username = System.getenv("USNHUB_TEST_MYSQL_USERNAME");
        String password = System.getenv("USNHUB_TEST_MYSQL_PASSWORD");
        DriverManagerDataSource dataSource = new DriverManagerDataSource(url, username, password);
        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .target("16")
                .load()
                .migrate();

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        long uploadedBy = jdbc.queryForObject(
                "SELECT id FROM sys_user ORDER BY id LIMIT 1", Long.class);

        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .load()
                .migrate();

        for (String table : V17_TABLES) {
            assertEquals(1, tableCount(jdbc, table), table + " should exist on MySQL");
        }
        assertUniqueIndex(jdbc, "LAB_HARDWARE_PRODUCT", "UK_HARDWARE_PRODUCT_PROJECT_CODE");
        assertUniqueIndex(jdbc, "LAB_HARDWARE_VERSION", "UK_HARDWARE_VERSION_PRODUCT_NO");
        assertUniqueIndex(jdbc, "LAB_PROJECT_HARDWARE_VERSION", "UK_PROJECT_HARDWARE_VERSION");
        assertEquals(1, columnCount(jdbc, "LAB_EXPERIMENT_REVISION", "HARDWARE_VERSION_ID"));
        assertEquals(1, columnCount(jdbc, "LAB_MEDIA_OBJECT", "KIND"));

        jdbc.update("""
                DELETE FROM lab_media_object
                WHERE owner_type = 'HARDWARE_VERSION' AND owner_id = 999
                """);
        insertMedia(jdbc, "HARDWARE_VERSION", "application/pdf", 0, 0, "PCB", uploadedBy);
        assertThrows(DataAccessException.class,
                () -> insertMedia(jdbc, "UNKNOWN", "image/png", 8, 8, null, uploadedBy));
        assertThrows(DataAccessException.class,
                () -> insertMedia(jdbc, "HARDWARE_VERSION", "application/pdf", 0, 0, "BOGUS", uploadedBy));
    }

    private int tableCount(JdbcTemplate jdbc, String tableName) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.tables
                WHERE UPPER(table_schema)=UPPER(SCHEMA()) AND UPPER(table_name)=UPPER(?)
                """, Integer.class, tableName);
    }

    private int columnCount(JdbcTemplate jdbc, String tableName, String columnName) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                WHERE UPPER(table_name)=UPPER(?) AND UPPER(column_name)=UPPER(?)
                """, Integer.class, tableName, columnName);
    }

    private void assertUniqueIndex(JdbcTemplate jdbc, String tableName, String indexName) {
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.table_constraints
                WHERE UPPER(table_name)=UPPER(?) AND UPPER(constraint_name)=UPPER(?)
                  AND constraint_type='UNIQUE'
                """, Integer.class, tableName, indexName));
    }

    private void insertMedia(JdbcTemplate jdbc, String ownerType, String contentType,
                             int width, int height, String kind, long uploadedBy) {
        jdbc.update("""
                INSERT INTO lab_media_object(
                    owner_type, owner_id, role, status, original_file_name,
                    content_type, size_bytes, width, height, sha256,
                    original_object_key, display_object_key, kind, uploaded_by
                ) VALUES (?, 999, 'GALLERY', 'READY', ?, ?, 32, ?, ?, ?,
                          ?, ?, ?, ?)
                """, ownerType, "attachment-" + uploadedBy + ".bin", contentType, width, height,
                Long.toHexString(uploadedBy).repeat(64).substring(0, 64),
                "hw/" + uploadedBy + "/original", "hw/" + uploadedBy + "/display", kind, uploadedBy);
    }
}
