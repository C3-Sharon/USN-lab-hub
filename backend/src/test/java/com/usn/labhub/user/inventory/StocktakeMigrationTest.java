package com.usn.labhub.user.inventory;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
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

class StocktakeMigrationTest {

    private static final List<String> V18_TABLES = List.of(
            "LAB_STOCKTAKE",
            "LAB_STOCKTAKE_LINE"
    );

    @Test
    void migratesFromV17AndAddsStocktakeTablesAndMovementCompatibility() {
        String url = "jdbc:h2:mem:stocktake-migration;MODE=MySQL;DB_CLOSE_DELAY=-1";
        Flyway.configure()
                .dataSource(url, "sa", "")
                .locations("classpath:db/migration")
                .target("17")
                .load()
                .migrate();

        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(url, "sa", ""));
        InventoryFacts facts = insertInventoryFacts(jdbc);

        Flyway.configure()
                .dataSource(url, "sa", "")
                .locations("classpath:db/migration")
                .load()
                .migrate();

        for (String table : V18_TABLES) {
            assertEquals(1, tableCount(jdbc, table), table + " should exist");
        }
        assertUniqueIndex(jdbc, "LAB_STOCKTAKE_LINE", "UK_STOCKTAKE_LINE_BATCH");
        assertEquals(0, columnCount(jdbc, "LAB_INVENTORY_BATCH", "VERSION"));
        assertEquals(1, columnCount(jdbc, "LAB_STOCKTAKE", "SUBMITTED_AT"));
        assertEquals(1, columnCount(jdbc, "LAB_STOCKTAKE", "REVIEWED_AT"));
        assertEquals(1, columnCount(jdbc, "LAB_STOCKTAKE_LINE", "BOOK_MOVEMENT_ID"));

        insertStocktakeAdjustment(jdbc, facts.componentId, facts.batchId,
                101L, "-2.000", "8.000", "6.000");
        insertStocktakeAdjustment(jdbc, facts.componentId, facts.batchId,
                102L, "3.000", "6.000", "9.000");

        assertThrows(DataIntegrityViolationException.class,
                () -> insertStocktakeAdjustment(jdbc, facts.componentId, facts.batchId,
                        103L, "0.000", "9.000", "9.000"));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                INSERT INTO lab_inventory_movement(
                    movement_no, movement_type, component_id, batch_id,
                    source_type, source_id, quantity_delta, balance_before,
                    balance_after, unit, unit_cost, operator_id, occurred_at, request_id
                ) VALUES ('MOV-ST-BAD-SOURCE', 'STOCKTAKE_ADJUSTMENT', ?, ?,
                          'RECEIPT_LINE', 104, -1.000, 9.000, 8.000,
                          'PCS', 10.0000, 1, CURRENT_TIMESTAMP, 'st-bad-source')
                """, facts.componentId, facts.batchId));

        long stocktakeId = insertStocktake(jdbc);
        jdbc.update("""
                INSERT INTO lab_stocktake_line(stocktake_id, batch_id, book_quantity)
                VALUES (?, ?, 10.000)
                """, stocktakeId, facts.batchId);
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                INSERT INTO lab_stocktake_line(stocktake_id, batch_id, book_quantity)
                VALUES (?, ?, 10.000)
                """, stocktakeId, facts.batchId));
    }

    @Test
    void migrationIsAdditiveAndDeclaresExactMovementCompatibility() throws IOException {
        String sql = new String(new ClassPathResource(
                "db/migration/V18__create_stocktake_tables.sql"
        ).getInputStream().readAllBytes(), StandardCharsets.UTF_8).toUpperCase();
        String normalized = sql.replace(String.valueOf((char) 96), "");

        assertFalse(normalized.contains("DROP TABLE"));
        assertFalse(normalized.contains("TRUNCATE TABLE"));
        assertFalse(normalized.contains("RENAME TABLE"));
        assertFalse(normalized.contains("ALTER TABLE LAB_INVENTORY_BATCH"));
        assertTrue(normalized.contains("CREATE TABLE LAB_STOCKTAKE"));
        assertTrue(normalized.contains("CREATE TABLE LAB_STOCKTAKE_LINE"));
        assertTrue(normalized.contains("BOOK_MOVEMENT_ID"));
        assertTrue(normalized.contains("DROP CONSTRAINT CK_INVENTORY_MOVEMENT_TYPE"));
        assertTrue(normalized.contains("DROP CONSTRAINT CK_INVENTORY_MOVEMENT_SOURCE"));
        assertTrue(normalized.contains("DROP CONSTRAINT CK_INVENTORY_MOVEMENT_QUANTITIES"));
        assertTrue(normalized.contains("'STOCKTAKE_ADJUSTMENT'"));
        assertTrue(normalized.contains("'STOCKTAKE'"));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "USNHUB_TEST_MYSQL_URL", matches = "jdbc:mysql:.*")
    void migratesOnRealMysqlAndEnforcesStocktakeConstraints() {
        String url = System.getenv("USNHUB_TEST_MYSQL_URL");
        String username = System.getenv("USNHUB_TEST_MYSQL_USERNAME");
        String password = System.getenv("USNHUB_TEST_MYSQL_PASSWORD");
        DriverManagerDataSource dataSource = new DriverManagerDataSource(url, username, password);

        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .target("17")
                .cleanDisabled(false)
                .load()
                .clean();
        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .target("17")
                .load()
                .migrate();

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        InventoryFacts facts = insertInventoryFacts(jdbc);

        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .load()
                .migrate();

        for (String table : V18_TABLES) {
            assertEquals(1, tableCount(jdbc, table), table + " should exist on MySQL");
        }
        assertUniqueIndex(jdbc, "LAB_STOCKTAKE_LINE", "UK_STOCKTAKE_LINE_BATCH");
        insertStocktakeAdjustment(jdbc, facts.componentId, facts.batchId,
                201L, "-2.000", "8.000", "6.000");
        assertThrows(DataIntegrityViolationException.class,
                () -> insertStocktakeAdjustment(jdbc, facts.componentId, facts.batchId,
                        202L, "0.000", "6.000", "6.000"));
    }

    private InventoryFacts insertInventoryFacts(JdbcTemplate jdbc) {
        jdbc.update("""
                INSERT INTO lab_component_category(
                    code, name, normalized_name, parent_scope_id, level, path,
                    created_by, updated_by
                ) VALUES ('STK_TEST', '盘点迁移测试', '盘点迁移测试', 0, 1, '/STK_TEST/', 1, 1)
                """);
        long categoryId = jdbc.queryForObject(
                "SELECT id FROM lab_component_category WHERE code='STK_TEST'", Long.class);
        jdbc.update("""
                INSERT INTO lab_component_manufacturer(
                    code, name, normalized_name, created_by, updated_by
                ) VALUES ('STK_TEST_MFR', 'Stocktake Test', 'STOCKTAKE TEST', 1, 1)
                """);
        long manufacturerId = jdbc.queryForObject(
                "SELECT id FROM lab_component_manufacturer WHERE code='STK_TEST_MFR'", Long.class);
        jdbc.update("""
                INSERT INTO lab_component(
                    catalog_code, name, manufacturer_id, mpn, normalized_mpn,
                    category_id, package_type, base_unit, status, created_by, updated_by
                ) VALUES ('CMP-92000001', '盘点迁移元器件', ?, 'STK-001', 'STK-001',
                          ?, 'SMD', 'PCS', 'ACTIVE', 1, 1)
                """, manufacturerId, categoryId);
        long componentId = jdbc.queryForObject(
                "SELECT id FROM lab_component WHERE catalog_code='CMP-92000001'", Long.class);

        jdbc.update("""
                INSERT INTO lab_procurement_order(
                    purchase_no, title, requester_id, requester_name, currency,
                    item_subtotal, shipping_amount, discount_amount, payable_amount,
                    status, approval_required, approval_policy_version,
                    created_by, updated_by
                ) VALUES ('PUR-STK-MIGRATION', '盘点迁移采购事实', 1, 'system', 'CNY',
                          80.00, 0.00, 0.00, 80.00, 'RECEIVED', 0, 1, 1, 1)
                """);
        long orderId = jdbc.queryForObject(
                "SELECT id FROM lab_procurement_order WHERE purchase_no='PUR-STK-MIGRATION'", Long.class);
        jdbc.update("""
                INSERT INTO lab_procurement_order_line(
                    order_id, line_no, component_id, component_name, unit,
                    ordered_quantity, unit_price, line_subtotal, allocated_net_amount,
                    effective_unit_cost, received_quantity, version
                ) VALUES (?, 1, ?, '盘点迁移元器件', 'PCS',
                          8.000, 10.0000, 80.00, 80.00, 10.0000, 8.000, 1)
                """, orderId, componentId);
        long orderLineId = jdbc.queryForObject(
                "SELECT id FROM lab_procurement_order_line WHERE order_id=?", Long.class, orderId);
        jdbc.update("""
                INSERT INTO lab_procurement_receipt(
                    receipt_no, order_id, status, received_at, receiver_id,
                    receiver_name, confirmed_at, version, created_by, updated_by,
                    active_draft_slot
                ) VALUES ('REC-STK-MIGRATION', ?, 'CONFIRMED', CURRENT_TIMESTAMP,
                          1, 'system', CURRENT_TIMESTAMP, 1, 1, 1, NULL)
                """, orderId);
        long receiptId = jdbc.queryForObject(
                "SELECT id FROM lab_procurement_receipt WHERE receipt_no='REC-STK-MIGRATION'", Long.class);
        jdbc.update("""
                INSERT INTO lab_procurement_receipt_line(
                    receipt_id, order_line_id, component_id, quantity, unit, version
                ) VALUES (?, ?, ?, 8.000, 'PCS', 1)
                """, receiptId, orderLineId, componentId);
        long receiptLineId = jdbc.queryForObject(
                "SELECT id FROM lab_procurement_receipt_line WHERE receipt_id=?", Long.class, receiptId);

        jdbc.update("""
                INSERT INTO lab_component_inventory_balance(
                    component_id, on_hand_quantity, unit, version
                ) VALUES (?, 8.000, 'PCS', 3)
                """, componentId);
        jdbc.update("""
                INSERT INTO lab_inventory_batch(
                    batch_no, component_id, source_receipt_line_id,
                    initial_quantity, current_quantity, unit, unit_cost,
                    status, created_by
                ) VALUES ('BAT-STK-MIGRATION', ?, ?, 8.000, 8.000,
                          'PCS', 10.0000, 'AVAILABLE', 1)
                """, componentId, receiptLineId);
        long batchId = jdbc.queryForObject(
                "SELECT id FROM lab_inventory_batch WHERE batch_no='BAT-STK-MIGRATION'", Long.class);
        jdbc.update("""
                INSERT INTO lab_inventory_movement(
                    movement_no, movement_type, component_id, batch_id,
                    source_type, source_id, quantity_delta, balance_before,
                    balance_after, unit, unit_cost, operator_id, occurred_at, request_id
                ) VALUES ('MOV-STK-MIGRATION', 'PROCUREMENT_RECEIPT_IN', ?, ?,
                          'RECEIPT_LINE', ?, 8.000, 0.000, 8.000,
                          'PCS', 10.0000, 1, CURRENT_TIMESTAMP, 'stocktake-migration-fact')
                """, componentId, batchId, receiptLineId);
        return new InventoryFacts(componentId, batchId);
    }

    private long insertStocktake(JdbcTemplate jdbc) {
        jdbc.update("""
                INSERT INTO lab_stocktake(counter_id, status, version)
                VALUES (1, 'DRAFT', 0)
                """);
        return jdbc.queryForObject(
                "SELECT MAX(id) FROM lab_stocktake", Long.class);
    }

    private void insertStocktakeAdjustment(JdbcTemplate jdbc, long componentId, long batchId,
                                           long sourceId, String delta, String before, String after) {
        jdbc.update("""
                INSERT INTO lab_inventory_movement(
                    movement_no, movement_type, component_id, batch_id,
                    source_type, source_id, quantity_delta, balance_before,
                    balance_after, unit, unit_cost, reason, operator_id, occurred_at, request_id
                ) VALUES (CONCAT('MOV-STK-ADJ-', ?), 'STOCKTAKE_ADJUSTMENT', ?, ?,
                          'STOCKTAKE', ?, ?, ?, ?,
                          'PCS', 10.0000, '清点差异', 1, CURRENT_TIMESTAMP, 'stk-adj')
                """, sourceId, componentId, batchId, sourceId, delta, before, after);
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
                WHERE UPPER(table_schema)=UPPER(SCHEMA())
                  AND UPPER(table_name)=UPPER(?) AND UPPER(column_name)=UPPER(?)
                """, Integer.class, tableName, columnName);
    }

    private void assertUniqueIndex(JdbcTemplate jdbc, String tableName, String indexName) {
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.table_constraints
                WHERE UPPER(table_name)=UPPER(?) AND UPPER(constraint_name)=UPPER(?)
                  AND constraint_type='UNIQUE'
                """, Integer.class, tableName, indexName));
    }

    private static final class InventoryFacts {
        private final long componentId;
        private final long batchId;

        private InventoryFacts(long componentId, long batchId) {
            this.componentId = componentId;
            this.batchId = batchId;
        }
    }
}
