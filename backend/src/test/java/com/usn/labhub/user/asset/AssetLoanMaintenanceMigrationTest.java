package com.usn.labhub.user.asset;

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

class AssetLoanMaintenanceMigrationTest {

    private static final List<String> V15_TABLES = List.of(
            "LAB_ASSET_CATEGORY",
            "LAB_ASSET",
            "LAB_ASSET_LOAN",
            "LAB_ASSET_MAINTENANCE",
            "LAB_ASSET_AUDIT",
            "LAB_ASSET_LOAN_MEDIA",
            "LAB_ASSET_MAINTENANCE_MEDIA",
            "LAB_ASSET_CONVERSION_COMMAND"
    );

    @Test
    void upgradesV14PreservesInventoryFactsAndEnforcesAssetConstraints() {
        String url = "jdbc:h2:mem:asset-loan-maintenance-migration;MODE=MySQL;DB_CLOSE_DELAY=-1";
        Flyway.configure()
                .dataSource(url, "sa", "")
                .locations("classpath:db/migration")
                .target("14")
                .load()
                .migrate();

        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(url, "sa", ""));
        long componentId = insertW45InventoryFacts(jdbc);
        String factsBefore = inventoryFacts(jdbc, componentId);
        String pm001Before = pm001Fact(jdbc);

        Flyway.configure()
                .dataSource(url, "sa", "")
                .locations("classpath:db/migration")
                .load()
                .migrate();

        for (String table : V15_TABLES) {
            assertEquals(1, tableCount(jdbc, table), table + " should exist");
        }
        assertEquals(factsBefore, inventoryFacts(jdbc, componentId));
        assertEquals(pm001Before, pm001Fact(jdbc));

        assertUniqueIndex(jdbc, "LAB_ASSET", "UK_ASSET_NO");
        assertUniqueIndex(jdbc, "LAB_ASSET", "UK_ASSET_NORMALIZED_SERIAL");
        assertUniqueIndex(jdbc, "LAB_ASSET", "UK_ASSET_SOURCE_MOVEMENT");
        assertUniqueIndex(jdbc, "LAB_ASSET_LOAN", "UK_ASSET_LOAN_ACTIVE_ASSET");
        assertUniqueIndex(jdbc, "LAB_ASSET_MAINTENANCE", "UK_ASSET_MAINTENANCE_ACTIVE_ASSET");

        long categoryId = insertCategory(jdbc, "ASSET_TEST_ROOT", null);
        long childCategoryId = insertCategory(jdbc, "ASSET_TEST_CHILD", categoryId);
        long assetA = insertAsset(jdbc, "AST-2026-000001", childCategoryId, "SN-A-1");
        long assetB = insertAsset(jdbc, "AST-2026-000002", childCategoryId, null);
        assertThrows(DataIntegrityViolationException.class,
                () -> insertAsset(jdbc, "AST-2026-000003", childCategoryId, "SN-A-1"));

        insertAssetMedia(jdbc, assetA, 1);
        assertThrows(DataIntegrityViolationException.class,
                () -> insertMediaWithOwner(jdbc, "UNKNOWN_OWNER", assetA, 99));

        long loanId = insertLoan(jdbc, assetA, "LOAN-20261130-000001");
        assertThrows(DataIntegrityViolationException.class,
                () -> insertLoan(jdbc, assetA, "LOAN-20261130-000002"));

        insertMaintenance(jdbc, assetB, "MNT-20261130-000001");
        assertThrows(DataIntegrityViolationException.class,
                () -> insertMaintenance(jdbc, assetB, "MNT-20261130-000002"));

        insertAssetConversionMovement(jdbc, componentId);
        assertThrows(DataIntegrityViolationException.class,
                () -> insertMovementWithType(jdbc, componentId, "STOCKTAKE_ADJUSTMENT"));
    }

    @Test
    void migrationIsAdditiveAndExtendsMediaAndMovementChecks() throws IOException {
        String sql = new String(new ClassPathResource(
                "db/migration/V15__create_asset_loan_maintenance_tables.sql"
        ).getInputStream().readAllBytes(), StandardCharsets.UTF_8).toUpperCase();
        String normalized = sql.replace(String.valueOf((char) 96), "");

        assertFalse(normalized.contains("DROP TABLE"));
        assertFalse(normalized.contains("TRUNCATE TABLE"));
        assertFalse(normalized.contains("RENAME TABLE"));
        assertFalse(normalized.contains("DELETE FROM LAB_INVENTORY_MOVEMENT"));
        assertFalse(normalized.contains("UPDATE LAB_INVENTORY_MOVEMENT"));
        assertFalse(normalized.contains("CREATE TABLE LAB_REQUEST_IDEMPOTENCY"));
        assertTrue(normalized.contains("DROP CONSTRAINT CK_MEDIA_OWNER_TYPE"));
        assertTrue(normalized.contains("DROP CONSTRAINT CK_INVENTORY_MOVEMENT_TYPE"));
        assertTrue(normalized.contains("DROP CONSTRAINT CK_INVENTORY_MOVEMENT_SOURCE"));
        assertTrue(normalized.contains("DROP CONSTRAINT CK_INVENTORY_MOVEMENT_QUANTITIES"));
        assertTrue(sql.contains("'ASSET'"));
        assertTrue(sql.contains("'ASSET_CONVERSION_OUT'"));
        assertTrue(sql.contains("'ASSET_CONVERSION_COMMAND'"));
        assertFalse(sql.contains("'STOCKTAKE_ADJUSTMENT'"));
    }

    private long insertW45InventoryFacts(JdbcTemplate jdbc) {
        jdbc.update("""
                INSERT INTO lab_component_category(
                    code, name, normalized_name, parent_scope_id, level, path,
                    created_by, updated_by
                ) VALUES ('ASSET_MIG', '资产迁移测试', '资产迁移测试', 0, 1, '/ASSET_MIG/', 1, 1)
                """);
        long categoryId = jdbc.queryForObject(
                "SELECT id FROM lab_component_category WHERE code='ASSET_MIG'", Long.class);
        jdbc.update("""
                INSERT INTO lab_component_manufacturer(
                    code, name, normalized_name, created_by, updated_by
                ) VALUES ('ASSET_MIG_MFR', 'Asset Migration', 'ASSET MIGRATION', 1, 1)
                """);
        long manufacturerId = jdbc.queryForObject(
                "SELECT id FROM lab_component_manufacturer WHERE code='ASSET_MIG_MFR'", Long.class);
        jdbc.update("""
                INSERT INTO lab_component(
                    catalog_code, name, manufacturer_id, mpn, normalized_mpn,
                    category_id, package_type, base_unit, status, created_by, updated_by
                ) VALUES ('CMP-92000001', '资产迁移元器件', ?, 'ASSET-001', 'ASSET-001',
                          ?, 'SMD', 'PCS', 'ACTIVE', 1, 1)
                """, manufacturerId, categoryId);
        long componentId = jdbc.queryForObject(
                "SELECT id FROM lab_component WHERE catalog_code='CMP-92000001'", Long.class);

        jdbc.update("""
                INSERT INTO lab_procurement_order(
                    purchase_no, title, requester_id, requester_name, currency,
                    item_subtotal, shipping_amount, discount_amount, payable_amount,
                    status, approval_required, approval_policy_version, created_by, updated_by
                ) VALUES ('PUR-ASSET-MIGRATION', '资产迁移采购事实', 1, 'system', 'CNY',
                          10.00, 0.00, 0.00, 10.00, 'RECEIVED', 0, 1, 1, 1)
                """);
        long orderId = jdbc.queryForObject(
                "SELECT id FROM lab_procurement_order WHERE purchase_no='PUR-ASSET-MIGRATION'", Long.class);
        jdbc.update("""
                INSERT INTO lab_procurement_order_line(
                    order_id, line_no, component_id, component_name, unit,
                    ordered_quantity, unit_price, line_subtotal, allocated_net_amount,
                    effective_unit_cost, received_quantity, version
                ) VALUES (?, 1, ?, '资产迁移元器件', 'PCS',
                          1.000, 10.0000, 10.00, 10.00, 10.0000, 1.000, 1)
                """, orderId, componentId);
        long orderLineId = jdbc.queryForObject(
                "SELECT id FROM lab_procurement_order_line WHERE order_id=?", Long.class, orderId);
        jdbc.update("""
                INSERT INTO lab_procurement_receipt(
                    receipt_no, order_id, status, received_at, receiver_id,
                    receiver_name, confirmed_at, version, created_by, updated_by, active_draft_slot
                ) VALUES ('REC-ASSET-MIGRATION', ?, 'CONFIRMED', CURRENT_TIMESTAMP,
                          1, 'system', CURRENT_TIMESTAMP, 1, 1, 1, NULL)
                """, orderId);
        long receiptId = jdbc.queryForObject(
                "SELECT id FROM lab_procurement_receipt WHERE receipt_no='REC-ASSET-MIGRATION'", Long.class);
        jdbc.update("""
                INSERT INTO lab_procurement_receipt_line(
                    receipt_id, order_line_id, component_id, quantity, unit, version
                ) VALUES (?, ?, ?, 1.000, 'PCS', 1)
                """, receiptId, orderLineId, componentId);
        long receiptLineId = jdbc.queryForObject(
                "SELECT id FROM lab_procurement_receipt_line WHERE receipt_id=?", Long.class, receiptId);

        jdbc.update("""
                INSERT INTO lab_component_inventory_balance(
                    component_id, on_hand_quantity, unit, version
                ) VALUES (?, 1.000, 'PCS', 1)
                """, componentId);
        jdbc.update("""
                INSERT INTO lab_inventory_batch(
                    batch_no, component_id, source_receipt_line_id,
                    initial_quantity, current_quantity, unit, unit_cost, status, created_by
                ) VALUES ('BAT-ASSET-MIGRATION', ?, ?, 1.000, 1.000, 'PCS', 10.0000, 'AVAILABLE', 1)
                """, componentId, receiptLineId);
        long batchId = jdbc.queryForObject(
                "SELECT id FROM lab_inventory_batch WHERE batch_no='BAT-ASSET-MIGRATION'", Long.class);
        jdbc.update("""
                INSERT INTO lab_inventory_movement(
                    movement_no, movement_type, component_id, batch_id,
                    source_type, source_id, quantity_delta, balance_before,
                    balance_after, unit, unit_cost, operator_id, occurred_at, request_id
                ) VALUES ('MOV-ASSET-MIGRATION', 'PROCUREMENT_RECEIPT_IN', ?, ?,
                          'RECEIPT_LINE', ?, 1.000, 0.000, 1.000,
                          'PCS', 10.0000, 1, CURRENT_TIMESTAMP, 'migration-w47-fact')
                """, componentId, batchId, receiptLineId);
        return componentId;
    }

    private String inventoryFacts(JdbcTemplate jdbc, long componentId) {
        return jdbc.queryForObject("""
                SELECT CONCAT(
                    b.on_hand_quantity, ':', b.unit, ':', b.version, ':', b.reserved_quantity, ':',
                    ib.batch_no, ':', ib.current_quantity, ':', ib.reserved_quantity, ':',
                    m.movement_no, ':', m.movement_type, ':', m.quantity_delta
                )
                FROM lab_component_inventory_balance b
                JOIN lab_inventory_batch ib ON ib.component_id=b.component_id
                JOIN lab_inventory_movement m ON m.batch_id=ib.id
                WHERE b.component_id=?
                """, String.class, componentId);
    }

    private String pm001Fact(JdbcTemplate jdbc) {
        return jdbc.queryForObject("""
                SELECT CONCAT(device_code, ':', project_id, ':', status)
                FROM iot_device WHERE device_code='PM-001'
                """, String.class);
    }

    private long insertCategory(JdbcTemplate jdbc, String code, Long parentId) {
        jdbc.update("""
                INSERT INTO lab_asset_category(
                    code, name, parent_id, status, sort_order, version, created_by, updated_by
                ) VALUES (?, ?, ?, 'ACTIVE', 10, 1, 1, 1)
                """, code, code + " 分类", parentId);
        return jdbc.queryForObject(
                "SELECT id FROM lab_asset_category WHERE code=?", Long.class, code);
    }

    private long insertAsset(JdbcTemplate jdbc, String assetNo, long categoryId, String serialNo) {
        String normalized = serialNo == null ? null : serialNo;
        jdbc.update("""
                INSERT INTO lab_asset(
                    asset_no, name, category_id, serial_no, normalized_serial_no,
                    location, status, responsible_user_id, purchase_source, purchase_source_note,
                    version, created_by, create_time, updated_by, update_time
                ) VALUES (?, '测试资产', ?, ?, ?, 'A201-柜-01', 'IN_STOCK', 1,
                          'OTHER', '测试资产来源', 1, 1, CURRENT_TIMESTAMP, 1, CURRENT_TIMESTAMP)
                """, assetNo, categoryId, serialNo, normalized);
        return jdbc.queryForObject(
                "SELECT id FROM lab_asset WHERE asset_no=?", Long.class, assetNo);
    }

    private long insertLoan(JdbcTemplate jdbc, long assetId, String loanNo) {
        jdbc.update("""
                INSERT INTO lab_asset_loan(
                    loan_no, asset_id, asset_no, asset_name, borrower_user_id, borrower_name,
                    purpose, due_at, status, version, created_by, create_time, updated_by, update_time
                ) VALUES (?, ?, 'AST-2026-000001', '测试资产', 2, '测试学生',
                          '迁移测试借用', DATEADD('DAY', 1, CURRENT_TIMESTAMP),
                          'REQUESTED', 1, 2, CURRENT_TIMESTAMP, 2, CURRENT_TIMESTAMP)
                """, loanNo, assetId);
        return jdbc.queryForObject(
                "SELECT id FROM lab_asset_loan WHERE loan_no=?", Long.class, loanNo);
    }

    private long insertMaintenance(JdbcTemplate jdbc, long assetId, String maintenanceNo) {
        jdbc.update("""
                INSERT INTO lab_asset_maintenance(
                    maintenance_no, asset_id, asset_no, asset_name, type, status,
                    reported_by, reported_at, problem_description, version,
                    created_by, create_time, updated_by, update_time
                ) VALUES (?, ?, 'AST-2026-000002', '测试资产', 'REPAIR', 'CREATED',
                          1, CURRENT_TIMESTAMP, '迁移测试维护', 1, 1, CURRENT_TIMESTAMP, 1, CURRENT_TIMESTAMP)
                """, maintenanceNo, assetId);
        return jdbc.queryForObject(
                "SELECT id FROM lab_asset_maintenance WHERE maintenance_no=?", Long.class, maintenanceNo);
    }

    private long insertAssetMedia(JdbcTemplate jdbc, long assetId, int suffix) {
        return insertMediaWithOwner(jdbc, "ASSET", assetId, suffix);
    }

    private long insertMediaWithOwner(JdbcTemplate jdbc, String ownerType, long ownerId, int suffix) {
        jdbc.update("""
                INSERT INTO lab_media_object(
                    owner_type, owner_id, role, status, original_file_name,
                    content_type, size_bytes, width, height, sha256,
                    original_object_key, display_object_key, sort_order,
                    ready_dedup_slot, ready_primary_slot, uploaded_by
                ) VALUES (?, ?, 'GALLERY', 'READY', ?, 'image/png', 32, 8, 8, ?,
                          ?, ?, 0, 1, NULL, 1)
                """, ownerType, ownerId, "asset-" + suffix + ".png",
                Integer.toHexString(suffix).repeat(64).substring(0, 64),
                "asset/" + suffix + "/original", "asset/" + suffix + "/display");
        return jdbc.queryForObject(
                "SELECT id FROM lab_media_object WHERE original_object_key=?",
                Long.class, "asset/" + suffix + "/original");
    }

    private void insertAssetConversionMovement(JdbcTemplate jdbc, long componentId) {
        long batchId = jdbc.queryForObject(
                "SELECT id FROM lab_inventory_batch WHERE component_id=?", Long.class, componentId);
        jdbc.update("""
                INSERT INTO lab_inventory_movement(
                    movement_no, movement_type, component_id, batch_id,
                    source_type, source_id, quantity_delta, balance_before,
                    balance_after, unit, unit_cost, operator_id, occurred_at, request_id
                ) VALUES ('MOV-ASSET-CONVERSION', 'ASSET_CONVERSION_OUT', ?, ?,
                          'ASSET_CONVERSION_COMMAND', 999999, -1.000, 1.000, 0.000,
                          'PCS', 10.0000, 1, CURRENT_TIMESTAMP, 'w47-conversion-check')
                """, componentId, batchId);
    }

    private void insertMovementWithType(JdbcTemplate jdbc, long componentId, String movementType) {
        long batchId = jdbc.queryForObject(
                "SELECT id FROM lab_inventory_batch WHERE component_id=?", Long.class, componentId);
        jdbc.update("""
                INSERT INTO lab_inventory_movement(
                    movement_no, movement_type, component_id, batch_id,
                    source_type, source_id, quantity_delta, balance_before,
                    balance_after, unit, unit_cost, operator_id, occurred_at, request_id
                ) VALUES ('MOV-ASSET-INVALID', ?, ?, ?,
                          'WRITE_OFF_COMMAND', 999998, -1.000, 1.000, 0.000,
                          'PCS', 10.0000, 1, CURRENT_TIMESTAMP, 'w47-invalid-check')
                """, movementType, componentId, batchId);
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
