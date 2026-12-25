package com.usn.labhub.user.fabrication;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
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

class BomFabricationMigrationTest {

    private static final List<String> V20_TABLES = List.of(
            "LAB_HARDWARE_BOM",
            "LAB_HARDWARE_BOM_LINE",
            "LAB_FABRICATION_ORDER",
            "LAB_HARDWARE_FABRICATION_RULE",
            "LAB_FABRICATION_BATCH",
            "LAB_FABRICATION_SERIAL"
    );

    @Test
    void migratesFromV19AndEnforcesFabricationConstraints() {
        String url = "jdbc:h2:mem:bom-fabrication-migration;MODE=MySQL;DB_CLOSE_DELAY=-1";
        Flyway.configure()
                .dataSource(url, "sa", "")
                .locations("classpath:db/migration")
                .target("19")
                .load()
                .migrate();

        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(url, "sa", ""));
        long hardwareVersionId = insertVersion(jdbc, insertProduct(jdbc));
        long componentId = insertComponent(jdbc);

        Flyway.configure()
                .dataSource(url, "sa", "")
                .locations("classpath:db/migration")
                .load()
                .migrate();

        for (String table : V20_TABLES) {
            assertEquals(1, tableCount(jdbc, table), table + " should exist");
        }
        assertUniqueIndex(jdbc, "LAB_HARDWARE_BOM", "UK_HARDWARE_BOM_VERSION_NO");
        assertUniqueIndex(jdbc, "LAB_HARDWARE_BOM_LINE", "UK_HARDWARE_BOM_LINE_COMPONENT");
        assertUniqueIndex(jdbc, "LAB_FABRICATION_ORDER", "UK_FABRICATION_ORDER_PROJECT_NO");
        assertUniqueIndex(jdbc, "LAB_HARDWARE_FABRICATION_RULE", "UK_FABRICATION_RULE_VERSION");
        assertUniqueIndex(jdbc, "LAB_FABRICATION_BATCH", "UK_FABRICATION_BATCH_PROJECT_NO");
        assertUniqueIndex(jdbc, "LAB_FABRICATION_SERIAL", "UK_FABRICATION_SERIAL_GLOBAL");

        insertMedia(jdbc, "HARDWARE_VERSION", "application/octet-stream", "GERBER", 1);
        insertMedia(jdbc, "HARDWARE_VERSION", "application/octet-stream", "STENCIL", 2);
        assertThrows(DataIntegrityViolationException.class,
                () -> insertMedia(jdbc, "HARDWARE_VERSION", "application/octet-stream", "BOGUS", 3));

        long bomId = insertBom(jdbc, hardwareVersionId, "B1", "b1");
        jdbc.update("""
                INSERT INTO lab_hardware_bom_line(bom_id, component_id, quantity, unit, designators)
                VALUES (?, ?, 2.000, 'PCS', 'R1,R2')
                """, bomId, componentId);
        long orderId = insertOrder(jdbc, hardwareVersionId, bomId, "F1", "f1");
        long ruleId = insertRule(jdbc, hardwareVersionId);
        long batchId = insertBatch(jdbc, hardwareVersionId, orderId, ruleId, "P1", "p1", 2, 8, null);
        insertSerial(jdbc, batchId, hardwareVersionId, "USN-0008", 8);

        insertBom(jdbc, hardwareVersionId, "B2", "b2");
        assertThrows(DataIntegrityViolationException.class,
                () -> insertBom(jdbc, hardwareVersionId, "B2", "b2"));

        assertThrows(DataIntegrityViolationException.class,
                () -> insertRule(jdbc, hardwareVersionId));

        insertOrder(jdbc, hardwareVersionId, bomId, "F2", "f2");
        assertThrows(DataIntegrityViolationException.class,
                () -> insertOrder(jdbc, hardwareVersionId, bomId, "F2", "f2"));

        insertBatch(jdbc, hardwareVersionId, orderId, ruleId, "P2", "p2", 2, 8, null);
        assertThrows(DataIntegrityViolationException.class,
                () -> insertBatch(jdbc, hardwareVersionId, orderId, ruleId,
                        "P2", "p2", 2, 8, null));
        assertThrows(DataIntegrityViolationException.class,
                () -> insertBatch(jdbc, hardwareVersionId, orderId, ruleId,
                        "P3", "p3", 2, 8, "[8,9]"));

        assertThrows(DataIntegrityViolationException.class,
                () -> insertSerial(jdbc, batchId, hardwareVersionId, "USN-0008", 8));
    }

    @Test
    void migrationIsAdditiveAndExtendsOnlyMediaKind() throws IOException {
        String sql = new String(new ClassPathResource(
                "db/migration/V20__create_bom_fabrication_tables.sql"
        ).getInputStream().readAllBytes(), StandardCharsets.UTF_8).toUpperCase();
        String normalized = sql.replace(String.valueOf((char) 96), "");

        assertFalse(normalized.contains("DROP TABLE"));
        assertFalse(normalized.contains("TRUNCATE TABLE"));
        assertFalse(normalized.contains("RENAME TABLE"));
        assertFalse(normalized.contains("ALTER TABLE LAB_INVENTORY_BATCH"));
        assertTrue(normalized.contains("CREATE TABLE LAB_HARDWARE_BOM"));
        assertTrue(normalized.contains("CREATE TABLE LAB_HARDWARE_BOM_LINE"));
        assertTrue(normalized.contains("CREATE TABLE LAB_FABRICATION_ORDER"));
        assertTrue(normalized.contains("CREATE TABLE LAB_HARDWARE_FABRICATION_RULE"));
        assertTrue(normalized.contains("CREATE TABLE LAB_FABRICATION_BATCH"));
        assertTrue(normalized.contains("CREATE TABLE LAB_FABRICATION_SERIAL"));
        assertTrue(normalized.contains("'GERBER'"));
        assertTrue(normalized.contains("'STENCIL'"));
    }

    private long insertProduct(JdbcTemplate jdbc) {
        jdbc.update("""
                INSERT INTO lab_hardware_product(
                    project_id, code, normalized_code, name, category, owner_id,
                    status, version, created_by, updated_by
                ) VALUES (1, 'W51-P1', 'w51-p1', 'W51 Test Product', 'BOARD', 1,
                          'ACTIVE', 0, 1, 1)
                """);
        return jdbc.queryForObject(
                "SELECT id FROM lab_hardware_product WHERE code='W51-P1'", Long.class);
    }

    private long insertVersion(JdbcTemplate jdbc, long productId) {
        jdbc.update("""
                INSERT INTO lab_hardware_version(
                    product_id, version_no, normalized_version_no, status, version, created_by, updated_by
                ) VALUES (?, 'V1', 'v1', 'PUBLISHED', 0, 1, 1)
                """, productId);
        return jdbc.queryForObject(
                "SELECT id FROM lab_hardware_version WHERE product_id=? AND version_no='V1'",
                Long.class, productId);
    }

    private long insertComponent(JdbcTemplate jdbc) {
        jdbc.update("""
                INSERT INTO lab_component_category(
                    code, name, normalized_name, parent_scope_id, level, path, created_by, updated_by
                ) VALUES ('W51_TEST', 'W51 Migration', 'W51 MIGRATION', 0, 1, '/W51_TEST/', 1, 1)
                """);
        long categoryId = jdbc.queryForObject(
                "SELECT id FROM lab_component_category WHERE code='W51_TEST'", Long.class);
        jdbc.update("""
                INSERT INTO lab_component_manufacturer(
                    code, name, normalized_name, created_by, updated_by
                ) VALUES ('W51_MFR', 'W51 Manufacturer', 'W51 MANUFACTURER', 1, 1)
                """);
        long manufacturerId = jdbc.queryForObject(
                "SELECT id FROM lab_component_manufacturer WHERE code='W51_MFR'", Long.class);
        jdbc.update("""
                INSERT INTO lab_component(
                    catalog_code, name, manufacturer_id, mpn, normalized_mpn,
                    category_id, package_type, base_unit, status, created_by, updated_by
                ) VALUES ('CMP-W51', 'W51 Component', ?, 'W51-001', 'W51-001',
                          ?, 'SMD', 'PCS', 'ACTIVE', 1, 1)
                """, manufacturerId, categoryId);
        return jdbc.queryForObject(
                "SELECT id FROM lab_component WHERE catalog_code='CMP-W51'", Long.class);
    }

    private long insertBom(JdbcTemplate jdbc, long hardwareVersionId, String bomVersion, String normalized) {
        jdbc.update("""
                INSERT INTO lab_hardware_bom(
                    hardware_version_id, bom_version, normalized_bom_version, status, version,
                    created_by, updated_by
                ) VALUES (?, ?, ?, 'DRAFT', 0, 1, 1)
                """, hardwareVersionId, bomVersion, normalized);
        return jdbc.queryForObject(
                "SELECT id FROM lab_hardware_bom WHERE hardware_version_id=? AND bom_version=?",
                Long.class, hardwareVersionId, bomVersion);
    }

    private long insertOrder(JdbcTemplate jdbc, long hardwareVersionId, long bomId,
                             String orderNo, String normalized) {
        jdbc.update("""
                INSERT INTO lab_fabrication_order(
                    project_id, hardware_version_id, bom_id, order_no, normalized_order_no,
                    fabricated_at, supplier, quantity, produced_quantity, status, version,
                    created_by, updated_by
                ) VALUES (1, ?, ?, ?, ?, CURRENT_TIMESTAMP, 'Vendor', 10, 0, 'DRAFT', 0, 1, 1)
                """, hardwareVersionId, bomId, orderNo, normalized);
        return jdbc.queryForObject(
                "SELECT id FROM lab_fabrication_order WHERE project_id=1 AND order_no=?",
                Long.class, orderNo);
    }

    private long insertRule(JdbcTemplate jdbc, long hardwareVersionId) {
        jdbc.update("""
                INSERT INTO lab_hardware_fabrication_rule(
                    hardware_version_id, prefix, digits, mode, locked, version, created_by, updated_by
                ) VALUES (?, 'USN-', 4, 'RANGE', 0, 0, 1, 1)
                """, hardwareVersionId);
        return jdbc.queryForObject(
                "SELECT id FROM lab_hardware_fabrication_rule WHERE hardware_version_id=?",
                Long.class, hardwareVersionId);
    }

    private long insertBatch(JdbcTemplate jdbc, long hardwareVersionId, long orderId, long ruleId,
                             String batchNo, String normalized, int quantity, Integer start, String numbersJson) {
        jdbc.update("""
                INSERT INTO lab_fabrication_batch(
                    project_id, hardware_version_id, fabrication_order_id, rule_id,
                    batch_no, normalized_batch_no, quantity, start, numbers_json, status, version,
                    created_by, updated_by
                ) VALUES (1, ?, ?, ?, ?, ?, ?, ?, ?, 'RECORDED', 0, 1, 1)
                """, hardwareVersionId, orderId, ruleId, batchNo, normalized, quantity, start, numbersJson);
        return jdbc.queryForObject(
                "SELECT id FROM lab_fabrication_batch WHERE project_id=1 AND batch_no=?",
                Long.class, batchNo);
    }

    private void insertSerial(JdbcTemplate jdbc, long batchId, long hardwareVersionId,
                              String serial, int serialNumber) {
        jdbc.update("""
                INSERT INTO lab_fabrication_serial(
                    batch_id, hardware_version_id, serial, serial_number, created_by
                ) VALUES (?, ?, ?, ?, 1)
                """, batchId, hardwareVersionId, serial, serialNumber);
    }

    private void insertMedia(JdbcTemplate jdbc, String ownerType, String contentType,
                             String kind, long uploadedBy) {
        jdbc.update("""
                INSERT INTO lab_media_object(
                    owner_type, owner_id, role, status, original_file_name,
                    content_type, size_bytes, width, height, sha256,
                    original_object_key, display_object_key, kind, uploaded_by
                ) VALUES (?, 999, 'GALLERY', 'READY', ?, ?, 32, 0, 0, ?,
                          ?, ?, ?, ?)
                """, ownerType, "attachment-" + uploadedBy + ".gbr", contentType,
                Long.toHexString(uploadedBy).repeat(64).substring(0, 64),
                "w51/" + uploadedBy + "/original", "w51/" + uploadedBy + "/display", kind, uploadedBy);
    }

    private int tableCount(JdbcTemplate jdbc, String tableName) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.tables
                WHERE UPPER(table_schema)=UPPER(SCHEMA()) AND UPPER(table_name)=UPPER(?)
                """, Integer.class, tableName);
    }

    private void assertUniqueIndex(JdbcTemplate jdbc, String tableName, String indexName) {
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.table_constraints
                WHERE UPPER(table_name)=UPPER(?) AND UPPER(constraint_name)=UPPER(?)
                  AND constraint_type='UNIQUE'
                """, Integer.class, tableName, indexName));
    }

}
