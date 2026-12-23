package com.usn.labhub.user.inventory;

import com.usn.labhub.user.UsnHubApplication;
import com.usn.labhub.user.domain.vo.LoginVO;
import com.usn.labhub.user.service.IAttendanceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

@SpringBootTest(
        classes = UsnHubApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:w50-stocktake-api;MODE=MySQL;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.flyway.enabled=true",
                "usnhub.iot.mqtt.enabled=false",
                "usnhub.iot.operations.timeout-enabled=false",
                "usnhub.media.storage-root=target/test-media-w50"
        }
)
class StocktakeApiIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    @MockBean
    private IAttendanceService attendanceService;

    private Long componentId;
    private Long batchId;
    private Long multiBatchComponentId;
    private List<Long> multiBatchIds;

    @BeforeEach
    void setUp() {
        LoginVO.AttendanceInfo attendance = new LoginVO.AttendanceInfo();
        attendance.setTodayStatus(0);
        attendance.setTodayRecords(List.of());
        attendance.setWeekHours(0.0);
        attendance.setSemesterHours(0.0);
        when(attendanceService.getOverview(anyLong())).thenReturn(attendance);

        jdbc.update("DELETE FROM lab_stocktake_line");
        jdbc.update("DELETE FROM lab_stocktake");
        jdbc.update("DELETE FROM lab_request_idempotency "
                + "WHERE operation LIKE '%/api/inventory-stocktakes%'");
        jdbc.update("DELETE FROM lab_inventory_movement");
        jdbc.update("DELETE FROM lab_inventory_batch");
        jdbc.update("DELETE FROM lab_component_inventory_balance");
        jdbc.update("DELETE FROM lab_procurement_receipt_line");
        jdbc.update("DELETE FROM lab_procurement_receipt");
        jdbc.update("DELETE FROM lab_procurement_order_line");
        jdbc.update("DELETE FROM lab_procurement_order");
        jdbc.update("DELETE FROM lab_component_spec_snapshot");
        jdbc.update("DELETE FROM lab_component");
        jdbc.update("DELETE FROM lab_component_manufacturer");
        jdbc.update("DELETE FROM lab_component_category");
        jdbc.update("DELETE FROM sys_user_role WHERE user_id IN (100, 101)");
        jdbc.update("DELETE FROM sys_user WHERE id IN (100, 101)");
        seedInventoryFacts();
    }

    @Test
    void keeperCreatesSubmitsAndAdminReadsWithoutCostLeak() {
        String keeper = seedUser(100, "keeper001", "甲库管", 4);
        String admin = token(login("admin", "admin123"));

        Map<String, Object> created = data(post("/api/inventory-stocktakes", keeper, idem(),
                Map.of("lines", List.of(Map.of("batchId", batchId)))));
        assertEquals("DRAFT", created.get("status"));
        assertEquals(0L, ((Number) created.get("version")).longValue());
        assertEquals(100L, ((Number) created.get("counterId")).longValue());
        Map<String, Object> line = firstLine(created);
        assertEquals(batchId.longValue(), ((Number) line.get("batchId")).longValue());
        assertDecimal("20.000", line.get("bookQuantity"));
        assertFalse(created.containsKey("unitCost"));
        assertFalse(line.containsKey("unitCost"));
        Long id = ((Number) created.get("id")).longValue();

        Map<String, Object> submitted = data(post("/api/inventory-stocktakes/" + id + "/submit",
                keeper, idem(), quoted(0), Map.of("lines", List.of(Map.of(
                        "batchId", batchId,
                        "actualQuantity", new BigDecimal("18.000"),
                        "reason", "清点短少两件")))));
        assertEquals("PENDING_REVIEW", submitted.get("status"));
        assertEquals(1L, ((Number) submitted.get("version")).longValue());
        assertDecimal("-2.000", firstLine(submitted).get("deltaQuantity"));

        Map<String, Object> page = data(get("/api/inventory-stocktakes?page=1&pageSize=20", admin));
        assertEquals(1L, ((Number) page.get("total")).longValue());
        Map<String, Object> header = (Map<String, Object>) ((List<?>) page.get("items")).get(0);
        assertEquals(id, ((Number) header.get("id")).longValue());
        assertFalse(header.containsKey("lines"));

        Map<String, Object> detail = data(get("/api/inventory-stocktakes/" + id, admin));
        assertEquals("PENDING_REVIEW", detail.get("status"));
        assertEquals(1, ((List<?>) detail.get("lines")).size());
    }

    @Test
    void memberCannotCreateReadOrSubmit() {
        String keeper = seedUser(100, "keeper001", "甲库管", 4);
        String member = token(login("20260001", "20260001"));
        Long id = ((Number) data(post("/api/inventory-stocktakes", keeper, idem(),
                Map.of("lines", List.of(Map.of("batchId", batchId))))).get("id")).longValue();

        assertReason(post("/api/inventory-stocktakes", member, idem(),
                        Map.of("lines", List.of(Map.of("batchId", batchId)))),
                HttpStatus.FORBIDDEN, "STOCKTAKE_OPERATION_DENIED");
        assertReason(get("/api/inventory-stocktakes", member),
                HttpStatus.FORBIDDEN, "STOCKTAKE_OPERATION_DENIED");
        assertReason(get("/api/inventory-stocktakes/" + id, member),
                HttpStatus.NOT_FOUND, "STOCKTAKE_NOT_FOUND");
    }

    @Test
    void submitRejectsInvalidBatchSetAndQuantities() {
        String keeper = seedUser(100, "keeper001", "甲库管", 4);
        Long id = ((Number) data(post("/api/inventory-stocktakes", keeper, idem(),
                Map.of("lines", List.of(Map.of("batchId", batchId))))).get("id")).longValue();

        assertInvalid(post("/api/inventory-stocktakes/" + id + "/submit", keeper, idem(), quoted(0),
                Map.of("lines", List.of(
                        Map.of("batchId", batchId, "actualQuantity", new BigDecimal("18.000")),
                        Map.of("batchId", batchId, "actualQuantity", new BigDecimal("18.000"))))));
        assertInvalid(post("/api/inventory-stocktakes/" + id + "/submit", keeper, idem(), quoted(0),
                Map.of("lines", List.of(Map.of(
                        "batchId", 999L, "actualQuantity", new BigDecimal("18.000"))))));
        assertInvalid(post("/api/inventory-stocktakes/" + id + "/submit", keeper, idem(), quoted(0),
                Map.of("lines", List.of())));
        assertInvalid(post("/api/inventory-stocktakes/" + id + "/submit", keeper, idem(), quoted(0),
                Map.of("lines", List.of(Map.of(
                        "batchId", batchId, "actualQuantity", new BigDecimal("-1.000"))))));
        assertInvalid(post("/api/inventory-stocktakes/" + id + "/submit", keeper, idem(), quoted(0),
                Map.of("lines", List.of(Map.of(
                        "batchId", batchId, "actualQuantity", new BigDecimal("18.1234"))))));
        assertInvalid(post("/api/inventory-stocktakes/" + id + "/submit", keeper, idem(), quoted(0),
                Map.of("lines", List.of(Map.of(
                        "batchId", batchId, "actualQuantity", new BigDecimal("18.000"),
                        "reason", " ")))));
    }

    @Test
    void otherKeeperCannotSubmit() {
        String keeperA = seedUser(100, "keeper001", "甲库管", 4);
        String keeperB = seedUser(101, "keeper002", "乙库管", 4);
        Long id = ((Number) data(post("/api/inventory-stocktakes", keeperA, idem(),
                Map.of("lines", List.of(Map.of("batchId", batchId))))).get("id")).longValue();

        assertReason(post("/api/inventory-stocktakes/" + id + "/submit", keeperB, idem(), quoted(0),
                        Map.of("lines", List.of(Map.of(
                                "batchId", batchId,
                                "actualQuantity", new BigDecimal("18.000"),
                                "reason", "代签")))),
                HttpStatus.FORBIDDEN, "STOCKTAKE_OPERATION_DENIED");
    }

    @Test
    void submitRequiresIfMatch() {
        String keeper = seedUser(100, "keeper001", "甲库管", 4);
        Long id = ((Number) data(post("/api/inventory-stocktakes", keeper, idem(),
                Map.of("lines", List.of(Map.of("batchId", batchId))))).get("id")).longValue();
        Map<String, Object> lines = Map.of("lines", List.of(Map.of(
                "batchId", batchId, "actualQuantity", new BigDecimal("18.000"),
                "reason", "短少")));

        assertReason(post("/api/inventory-stocktakes/" + id + "/submit",
                        keeper, idem(), null, lines),
                HttpStatus.BAD_REQUEST, "INVALID_PARAMETER");
        assertReason(post("/api/inventory-stocktakes/" + id + "/submit",
                        keeper, idem(), quoted(1), lines),
                HttpStatus.CONFLICT, "VERSION_CONFLICT");
    }

    @Test
    void adminApprovesPostsAndWritesSingleAdjustment() {
        String keeper = seedUser(100, "keeper001", "甲库管", 4);
        String admin = token(login("admin", "admin123"));
        Long id = ((Number) data(post("/api/inventory-stocktakes", keeper, idem(),
                Map.of("lines", List.of(Map.of("batchId", batchId))))).get("id")).longValue();
        data(post("/api/inventory-stocktakes/" + id + "/submit", keeper, idem(), quoted(0),
                Map.of("lines", List.of(Map.of(
                        "batchId", batchId,
                        "actualQuantity", new BigDecimal("18.000"),
                        "reason", "清点短少两件")))));

        Map<String, Object> approved = data(post("/api/inventory-stocktakes/" + id + "/approve",
                admin, idem(), quoted(1), Map.of("reviewNote", "复点一致")));
        assertEquals("POSTED", approved.get("status"));
        assertEquals(2L, ((Number) approved.get("version")).longValue());
        assertEquals(1L, ((Number) approved.get("reviewerId")).longValue());
        assertDecimal("-2.000", firstLine(approved).get("deltaQuantity"));

        Integer movements = jdbc.queryForObject(
                "SELECT COUNT(*) FROM lab_inventory_movement WHERE movement_type='STOCKTAKE_ADJUSTMENT'",
                Integer.class);
        assertEquals(1, movements);
        assertDecimal("18.000", jdbc.queryForObject(
                "SELECT current_quantity FROM lab_inventory_batch WHERE id=?",
                BigDecimal.class, batchId));
        assertDecimal("18.000", jdbc.queryForObject(
                "SELECT on_hand_quantity FROM lab_component_inventory_balance WHERE component_id=?",
                BigDecimal.class, componentId));
    }

    @Test
    void adminRejectsWithoutInventoryChange() {
        String keeper = seedUser(100, "keeper001", "甲库管", 4);
        String admin = token(login("admin", "admin123"));
        Long id = ((Number) data(post("/api/inventory-stocktakes", keeper, idem(),
                Map.of("lines", List.of(Map.of("batchId", batchId))))).get("id")).longValue();
        data(post("/api/inventory-stocktakes/" + id + "/submit", keeper, idem(), quoted(0),
                Map.of("lines", List.of(Map.of(
                        "batchId", batchId,
                        "actualQuantity", new BigDecimal("18.000"),
                        "reason", "清点短少两件")))));

        Map<String, Object> rejected = data(post("/api/inventory-stocktakes/" + id + "/reject",
                admin, idem(), quoted(1), Map.of("reviewNote", "批次混放，重新盘点")));
        assertEquals("REJECTED", rejected.get("status"));
        assertEquals(2L, ((Number) rejected.get("version")).longValue());
        assertEquals(1L, ((Number) rejected.get("reviewerId")).longValue());

        Integer movements = jdbc.queryForObject(
                "SELECT COUNT(*) FROM lab_inventory_movement WHERE movement_type='STOCKTAKE_ADJUSTMENT'",
                Integer.class);
        assertEquals(0, movements);
        assertDecimal("20.000", jdbc.queryForObject(
                "SELECT current_quantity FROM lab_inventory_batch WHERE id=?",
                BigDecimal.class, batchId));
    }

    @Test
    void keeperCannotSelfReviewAndRejectRequiresNote() {
        String keeper = seedUser(100, "keeper001", "甲库管", 4);
        String admin = token(login("admin", "admin123"));
        Long id = ((Number) data(post("/api/inventory-stocktakes", keeper, idem(),
                Map.of("lines", List.of(Map.of("batchId", batchId))))).get("id")).longValue();
        Map<String, Object> lines = Map.of("lines", List.of(Map.of(
                "batchId", batchId, "actualQuantity", new BigDecimal("18.000"),
                "reason", "短少")));
        data(post("/api/inventory-stocktakes/" + id + "/submit", keeper, idem(), quoted(0), lines));

        assertReason(post("/api/inventory-stocktakes/" + id + "/approve",
                        keeper, idem(), quoted(1), Map.of("reviewNote", "复点一致")),
                HttpStatus.FORBIDDEN, "STOCKTAKE_SELF_REVIEW");
        assertReason(post("/api/inventory-stocktakes/" + id + "/reject",
                        admin, idem(), quoted(1), Map.of("reviewNote", " ")),
                HttpStatus.BAD_REQUEST, "INVALID_PARAMETER");
        assertReason(post("/api/inventory-stocktakes/" + id + "/reject",
                        admin, idem(), quoted(0), Map.of("reviewNote", "重新盘点")),
                HttpStatus.CONFLICT, "VERSION_CONFLICT");
    }

    @Test
    void createReplaysAndRejectsKeyReuse() {
        String keeper = seedUser(100, "keeper001", "甲库管", 4);
        Map<String, Object> body = Map.of("lines", List.of(Map.of("batchId", batchId)));

        Map<String, Object> created = data(post("/api/inventory-stocktakes", keeper, "replay-0001", body));
        Map<String, Object> replay = data(post("/api/inventory-stocktakes", keeper, "replay-0001", body));
        assertEquals(Boolean.TRUE, replay.get("idempotentReplay"));
        assertEquals(created.get("id"), replay.get("id"));

        assertReason(post("/api/inventory-stocktakes", keeper, "replay-0001",
                        Map.of("lines", List.of(Map.of("batchId", 999L)))),
                HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED");
    }

    @Test
    void createRejectsServerMaintainedFields() {
        String keeper = seedUser(100, "keeper001", "甲库管", 4);

        assertReason(post("/api/inventory-stocktakes", keeper, idem(),
                        Map.of("lines", List.of(Map.of("batchId", batchId, "counterId", 100)))),
                HttpStatus.BAD_REQUEST, "INVALID_PARAMETER");

        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM lab_stocktake", Integer.class);
        assertEquals(0, count);
    }

    @Test
    void submitRejectsServerMaintainedFieldsWithoutSideEffects() {
        String keeper = seedUser(100, "keeper001", "甲库管", 4);
        Long id = ((Number) data(post("/api/inventory-stocktakes", keeper, idem(),
                Map.of("lines", List.of(Map.of("batchId", batchId))))).get("id")).longValue();

        assertReason(post("/api/inventory-stocktakes/" + id + "/submit", keeper, idem(), quoted(0),
                        Map.of("lines", List.of(Map.of(
                                "batchId", batchId,
                                "actualQuantity", new BigDecimal("18.000"),
                                "reason", "短少",
                                "deltaQuantity", new BigDecimal("-2.000"))))),
                HttpStatus.BAD_REQUEST, "INVALID_PARAMETER");

        assertEquals("DRAFT", jdbc.queryForObject(
                "SELECT status FROM lab_stocktake WHERE id=?", String.class, id));
        assertEquals(0L, jdbc.queryForObject(
                "SELECT version FROM lab_stocktake WHERE id=?", Long.class, id).longValue());
        Integer movements = jdbc.queryForObject(
                "SELECT COUNT(*) FROM lab_inventory_movement WHERE movement_type='STOCKTAKE_ADJUSTMENT'",
                Integer.class);
        assertEquals(0, movements);
    }

    @Test
    void approveRejectsReviewerIdWithoutSideEffects() {
        String keeper = seedUser(100, "keeper001", "甲库管", 4);
        String admin = token(login("admin", "admin123"));
        Long id = ((Number) data(post("/api/inventory-stocktakes", keeper, idem(),
                Map.of("lines", List.of(Map.of("batchId", batchId))))).get("id")).longValue();
        data(post("/api/inventory-stocktakes/" + id + "/submit", keeper, idem(), quoted(0),
                Map.of("lines", List.of(Map.of(
                        "batchId", batchId,
                        "actualQuantity", new BigDecimal("18.000"),
                        "reason", "清点短少两件")))));

        assertReason(post("/api/inventory-stocktakes/" + id + "/approve",
                        admin, idem(), quoted(1),
                        Map.of("reviewNote", "复点一致", "reviewerId", 999)),
                HttpStatus.BAD_REQUEST, "INVALID_PARAMETER");

        assertEquals("PENDING_REVIEW", jdbc.queryForObject(
                "SELECT status FROM lab_stocktake WHERE id=?", String.class, id));
        assertEquals(1L, jdbc.queryForObject(
                "SELECT version FROM lab_stocktake WHERE id=?", Long.class, id).longValue());
        assertEquals(null, jdbc.queryForObject(
                "SELECT reviewer_id FROM lab_stocktake WHERE id=?", Object.class, id));
        Integer movements = jdbc.queryForObject(
                "SELECT COUNT(*) FROM lab_inventory_movement WHERE movement_type='STOCKTAKE_ADJUSTMENT'",
                Integer.class);
        assertEquals(0, movements);

        Map<String, Object> approved = data(post("/api/inventory-stocktakes/" + id + "/approve",
                admin, idem(), quoted(1), Map.of("reviewNote", "复点一致")));
        assertEquals("POSTED", approved.get("status"));
    }

    @Test
    void concurrentReviewPostsExactlyOnce() throws Exception {
        seedThreeBatchFacts();
        String keeperA = seedUser(100, "keeper001", "甲库管", 4);
        String keeperB = seedUser(101, "keeper002", "乙库管", 4);
        String admin = token(login("admin", "admin123"));
        Long id = ((Number) data(post("/api/inventory-stocktakes", keeperA, idem(),
                Map.of("lines", multiBatchIds.stream()
                        .map(batchId -> Map.of("batchId", batchId)).toList()))).get("id")).longValue();
        data(post("/api/inventory-stocktakes/" + id + "/submit", keeperA, idem(), quoted(0),
                Map.of("lines", List.of(
                        Map.of("batchId", multiBatchIds.get(0),
                                "actualQuantity", new BigDecimal("8.000"), "reason", "短少"),
                        Map.of("batchId", multiBatchIds.get(1),
                                "actualQuantity", new BigDecimal("13.000"), "reason", "盈余"),
                        Map.of("batchId", multiBatchIds.get(2),
                                "actualQuantity", new BigDecimal("10.000"))))));

        String keyB = idem();
        String keyAdmin = idem();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(1);
        Future<ResponseEntity<Map>> first = pool.submit(() -> {
            ready.await();
            return post("/api/inventory-stocktakes/" + id + "/approve",
                    keeperB, keyB, quoted(1), Map.of("reviewNote", "复核通过"));
        });
        Future<ResponseEntity<Map>> second = pool.submit(() -> {
            ready.await();
            return post("/api/inventory-stocktakes/" + id + "/approve",
                    admin, keyAdmin, quoted(1), Map.of("reviewNote", "复核通过"));
        });
        ready.countDown();
        ResponseEntity<Map> left = first.get();
        ResponseEntity<Map> right = second.get();
        pool.shutdown();

        boolean leftOk = left.getStatusCode().is2xxSuccessful();
        boolean rightOk = right.getStatusCode().is2xxSuccessful();
        assertTrue(leftOk ^ rightOk, "exactly one concurrent approve should win");
        ResponseEntity<Map> loser = leftOk ? right : left;
        assertReason(loser, HttpStatus.CONFLICT, "VERSION_CONFLICT");

        String winnerKey = leftOk ? keyB : keyAdmin;
        Map<String, Object> replay = data(post("/api/inventory-stocktakes/" + id + "/approve",
                leftOk ? keeperB : admin, winnerKey, quoted(1), Map.of("reviewNote", "复核通过")));
        assertEquals(Boolean.TRUE, replay.get("idempotentReplay"));

        Integer movements = jdbc.queryForObject(
                "SELECT COUNT(*) FROM lab_inventory_movement WHERE movement_type='STOCKTAKE_ADJUSTMENT'",
                Integer.class);
        assertEquals(2, movements);
    }

    @Test
    void multiBatchAdjustmentKeepsRunningBalance() {
        seedThreeBatchFacts();
        String keeper = seedUser(100, "keeper001", "甲库管", 4);
        String admin = token(login("admin", "admin123"));
        Long id = ((Number) data(post("/api/inventory-stocktakes", keeper, idem(),
                Map.of("lines", multiBatchIds.stream()
                        .map(batchId -> Map.of("batchId", batchId)).toList()))).get("id")).longValue();
        data(post("/api/inventory-stocktakes/" + id + "/submit", keeper, idem(), quoted(0),
                Map.of("lines", List.of(
                        Map.of("batchId", multiBatchIds.get(0),
                                "actualQuantity", new BigDecimal("8.000"), "reason", "短少"),
                        Map.of("batchId", multiBatchIds.get(1),
                                "actualQuantity", new BigDecimal("13.000"), "reason", "盈余"),
                        Map.of("batchId", multiBatchIds.get(2),
                                "actualQuantity", new BigDecimal("10.000"))))));

        Map<String, Object> approved = data(post("/api/inventory-stocktakes/" + id + "/approve",
                admin, idem(), quoted(1), Map.of("reviewNote", "复点一致")));
        assertEquals("POSTED", approved.get("status"));
        assertEquals(3, ((List<?>) approved.get("lines")).size());

        assertDecimal("8.000", jdbc.queryForObject(
                "SELECT current_quantity FROM lab_inventory_batch WHERE id=?",
                BigDecimal.class, multiBatchIds.get(0)));
        assertDecimal("13.000", jdbc.queryForObject(
                "SELECT current_quantity FROM lab_inventory_batch WHERE id=?",
                BigDecimal.class, multiBatchIds.get(1)));
        assertDecimal("10.000", jdbc.queryForObject(
                "SELECT current_quantity FROM lab_inventory_batch WHERE id=?",
                BigDecimal.class, multiBatchIds.get(2)));
        assertDecimal("31.000", jdbc.queryForObject(
                "SELECT on_hand_quantity FROM lab_component_inventory_balance WHERE component_id=?",
                BigDecimal.class, multiBatchComponentId));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> firstLine(Map<String, Object> body) {
        return (Map<String, Object>) ((List<?>) body.get("lines")).get(0);
    }

    private String seedUser(int id, String memberId, String username, int roleId) {
        jdbc.update("""
                INSERT INTO sys_user(
                    id,username,member_id,password,identity_id,group_id,faculty_id,status
                ) VALUES(?,?,?,?,1,1,1,1)
                """, id, username, memberId,
                "$2a$10$.D/2kDKLyVtgEABJGOO4dODj1TRUq9ZSwQ3jlAYSfbbwbR3FhLGLO");
        jdbc.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(?,?)", id, roleId);
        return token(login(memberId, "admin123"));
    }

    private void seedThreeBatchFacts() {
        jdbc.update("""
                INSERT INTO lab_component_category(
                    code,name,normalized_name,parent_scope_id,level,path,created_by,updated_by
                ) VALUES('STK_MULTI','多批盘点测试','多批盘点测试',0,1,'/STK_MULTI/',1,1)
                """);
        Long categoryId = jdbc.queryForObject(
                "SELECT id FROM lab_component_category WHERE code='STK_MULTI'", Long.class);
        jdbc.update("""
                INSERT INTO lab_component_manufacturer(code,name,normalized_name,created_by,updated_by)
                VALUES('STK_MULTI_MFR','多批制造商','多批制造商',1,1)
                """);
        Long manufacturerId = jdbc.queryForObject(
                "SELECT id FROM lab_component_manufacturer WHERE code='STK_MULTI_MFR'", Long.class);
        jdbc.update("""
                INSERT INTO lab_component(
                    catalog_code,name,manufacturer_id,mpn,normalized_mpn,category_id,
                    package_type,base_unit,status,created_by,updated_by
                ) VALUES('STK-MULTI','多批盘点电阻',?,'STK-MULTI-R','STK-MULTI-R',?,
                         '0603','PCS','ACTIVE',1,1)
                """, manufacturerId, categoryId);
        multiBatchComponentId = jdbc.queryForObject(
                "SELECT id FROM lab_component WHERE catalog_code='STK-MULTI'", Long.class);
        jdbc.update("""
                INSERT INTO lab_component_inventory_balance(
                    component_id,on_hand_quantity,unit,version,update_time
                ) VALUES(?,30.000,'PCS',1,CURRENT_TIMESTAMP)
                """, multiBatchComponentId);

        jdbc.update("""
                INSERT INTO lab_procurement_order(
                    purchase_no,title,requester_id,requester_name,currency,
                    item_subtotal,shipping_amount,discount_amount,payable_amount,
                    status,approval_required,approval_policy_version,created_by,updated_by
                ) VALUES('PUR-STK-MULTI','多批库存事实',1,'system','CNY',
                         30.00,0.00,0.00,30.00,'RECEIVED',0,1,1,1)
                """);
        Long orderId = jdbc.queryForObject(
                "SELECT id FROM lab_procurement_order WHERE purchase_no='PUR-STK-MULTI'", Long.class);
        jdbc.update("""
                INSERT INTO lab_procurement_order_line(
                    order_id,line_no,component_id,component_name,unit,
                    ordered_quantity,unit_price,line_subtotal,allocated_net_amount,
                    effective_unit_cost,received_quantity,version
                ) VALUES(?,1,?,'多批盘点电阻','PCS',30.000,1.0000,30.00,30.00,1.0000,30.000,1)
                """, orderId, multiBatchComponentId);
        Long orderLineId = jdbc.queryForObject(
                "SELECT id FROM lab_procurement_order_line WHERE order_id=?",
                Long.class, orderId);

        multiBatchIds = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            String batchNo = "BAT-STK-MULTI-" + i;
            String receiptNo = "REC-STK-MULTI-" + i;
            jdbc.update("""
                    INSERT INTO lab_procurement_receipt(
                        receipt_no,order_id,status,received_at,receiver_id,receiver_name,
                        confirmed_at,version,created_by,updated_by,active_draft_slot
                    ) VALUES(?,?,'CONFIRMED',CURRENT_TIMESTAMP,1,'system',
                             CURRENT_TIMESTAMP,1,1,1,NULL)
                    """, receiptNo, orderId);
            Long receiptId = jdbc.queryForObject(
                    "SELECT id FROM lab_procurement_receipt WHERE receipt_no=?",
                    Long.class, receiptNo);
            jdbc.update("""
                    INSERT INTO lab_procurement_receipt_line(
                        receipt_id,order_line_id,component_id,quantity,unit,version
                    ) VALUES(?,?,?,10.000,'PCS',1)
                    """, receiptId, orderLineId, multiBatchComponentId);
            Long receiptLineId = jdbc.queryForObject(
                    "SELECT id FROM lab_procurement_receipt_line WHERE receipt_id=? "
                            + "ORDER BY id DESC LIMIT 1", Long.class, receiptId);
            jdbc.update("""
                    INSERT INTO lab_inventory_batch(
                        batch_no,component_id,source_receipt_line_id,
                        initial_quantity,current_quantity,unit,unit_cost,status,created_by
                    ) VALUES(?,?,?,10.000,10.000,'PCS',1.0000,'AVAILABLE',1)
                    """, batchNo, multiBatchComponentId, receiptLineId);
            multiBatchIds.add(jdbc.queryForObject(
                    "SELECT id FROM lab_inventory_batch WHERE batch_no=?", Long.class, batchNo));
        }
    }

    private void seedInventoryFacts() {
        jdbc.update("""
                INSERT INTO lab_component_category(
                    code,name,normalized_name,parent_scope_id,level,path,created_by,updated_by
                ) VALUES('STK_API','盘点测试','盘点测试',0,1,'/STK_API/',1,1)
                """);
        Long categoryId = jdbc.queryForObject(
                "SELECT id FROM lab_component_category WHERE code='STK_API'", Long.class);
        jdbc.update("""
                INSERT INTO lab_component_manufacturer(code,name,normalized_name,created_by,updated_by)
                VALUES('STK_API_MFR','盘点制造商','盘点制造商',1,1)
                """);
        Long manufacturerId = jdbc.queryForObject(
                "SELECT id FROM lab_component_manufacturer WHERE code='STK_API_MFR'", Long.class);
        jdbc.update("""
                INSERT INTO lab_component(
                    catalog_code,name,manufacturer_id,mpn,normalized_mpn,category_id,
                    package_type,base_unit,status,created_by,updated_by
                ) VALUES('CMP-STK-001','盘点测试电阻',?,'STK-R-001','STK-R-001',?,
                         '0603','PCS','ACTIVE',1,1)
                """, manufacturerId, categoryId);
        componentId = jdbc.queryForObject(
                "SELECT id FROM lab_component WHERE catalog_code='CMP-STK-001'", Long.class);

        jdbc.update("""
                INSERT INTO lab_procurement_order(
                    purchase_no,title,requester_id,requester_name,currency,
                    item_subtotal,shipping_amount,discount_amount,payable_amount,
                    status,approval_required,approval_policy_version,created_by,updated_by
                ) VALUES('PUR-STK-API','盘点库存事实',1,'system','CNY',
                         20.00,0.00,0.00,20.00,'RECEIVED',0,1,1,1)
                """);
        Long orderId = jdbc.queryForObject(
                "SELECT id FROM lab_procurement_order WHERE purchase_no='PUR-STK-API'", Long.class);
        jdbc.update("""
                INSERT INTO lab_procurement_order_line(
                    order_id,line_no,component_id,component_name,unit,
                    ordered_quantity,unit_price,line_subtotal,allocated_net_amount,
                    effective_unit_cost,received_quantity,version
                ) VALUES(?,1,?,'盘点测试电阻','PCS',20.000,1.0000,20.00,20.00,1.0000,20.000,1)
                """, orderId, componentId);
        Long orderLineId = jdbc.queryForObject(
                "SELECT id FROM lab_procurement_order_line WHERE order_id=?", Long.class, orderId);
        jdbc.update("""
                INSERT INTO lab_procurement_receipt(
                    receipt_no,order_id,status,received_at,receiver_id,receiver_name,
                    confirmed_at,version,created_by,updated_by,active_draft_slot
                ) VALUES('REC-STK-API',?,'CONFIRMED',CURRENT_TIMESTAMP,1,'system',
                         CURRENT_TIMESTAMP,1,1,1,NULL)
                """, orderId);
        Long receiptId = jdbc.queryForObject(
                "SELECT id FROM lab_procurement_receipt WHERE receipt_no='REC-STK-API'", Long.class);
        jdbc.update("""
                INSERT INTO lab_procurement_receipt_line(
                    receipt_id,order_line_id,component_id,quantity,unit,version
                ) VALUES(?,?,?,20.000,'PCS',1)
                """, receiptId, orderLineId, componentId);
        Long receiptLineId = jdbc.queryForObject(
                "SELECT id FROM lab_procurement_receipt_line WHERE receipt_id=?", Long.class, receiptId);
        jdbc.update("""
                INSERT INTO lab_component_inventory_balance(
                    component_id,on_hand_quantity,unit,version,update_time
                ) VALUES(?,20.000,'PCS',1,CURRENT_TIMESTAMP)
                """, componentId);
        jdbc.update("""
                INSERT INTO lab_inventory_batch(
                    batch_no,component_id,source_receipt_line_id,
                    initial_quantity,current_quantity,unit,unit_cost,status,created_by
                ) VALUES('BAT-STK-001',?,?,20.000,20.000,'PCS',1.0000,'AVAILABLE',1)
                """, componentId, receiptLineId);
        batchId = jdbc.queryForObject(
                "SELECT id FROM lab_inventory_batch WHERE batch_no='BAT-STK-001'", Long.class);
        jdbc.update("""
                INSERT INTO lab_inventory_movement(
                    movement_no,movement_type,component_id,batch_id,source_type,source_id,
                    quantity_delta,balance_before,balance_after,unit,unit_cost,
                    operator_id,occurred_at,request_id
                ) VALUES('MOV-STK-001','PROCUREMENT_RECEIPT_IN',?,?,'RECEIPT_LINE',?,
                         20.000,0.000,20.000,'PCS',1.0000,1,CURRENT_TIMESTAMP,'stk-api-fact')
                """, componentId, batchId, receiptLineId);
    }

    private ResponseEntity<Map> login(String memberId, String password) {
        return rest.postForEntity("/usnhub/user/login",
                Map.of("memberId", memberId, "password", password), Map.class);
    }

    @SuppressWarnings("unchecked")
    private String token(ResponseEntity<Map> loginResponse) {
        assertEquals(HttpStatus.OK, loginResponse.getStatusCode());
        return ((Map<String, Object>) loginResponse.getBody().get("data")).get("token").toString();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> data(ResponseEntity<Map> response) {
        assertTrue(response.getStatusCode().is2xxSuccessful(), response.getStatusCode().toString());
        return (Map<String, Object>) response.getBody().get("data");
    }

    private void assertInvalid(ResponseEntity<Map> response) {
        assertReason(response, HttpStatus.BAD_REQUEST, "INVALID_PARAMETER");
    }

    private void assertDecimal(String expected, Object actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(new BigDecimal(actual.toString())));
    }

    private void assertReason(ResponseEntity<Map> response, HttpStatus status, String reason) {
        assertEquals(status, response.getStatusCode());
        assertEquals(reason, response.getBody().get("reason"));
    }

    private String idem() {
        return UUID.randomUUID().toString();
    }

    private String quoted(long version) {
        return "\"" + version + "\"";
    }

    private ResponseEntity<Map> get(String path, String token) {
        return exchange(path, HttpMethod.GET, token, null, null, null);
    }

    private ResponseEntity<Map> post(String path, String token, String key, Map<String, Object> body) {
        return exchange(path, HttpMethod.POST, token, body, key, null);
    }

    private ResponseEntity<Map> post(String path, String token, String key, String ifMatch,
                                     Map<String, Object> body) {
        return exchange(path, HttpMethod.POST, token, body, key, ifMatch);
    }

    private ResponseEntity<Map> exchange(String path, HttpMethod method, String token,
                                         Object body, String idemKey, String ifMatch) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        if (body != null) {
            headers.setContentType(MediaType.APPLICATION_JSON);
        }
        if (idemKey != null) {
            headers.set("Idempotency-Key", idemKey);
        }
        if (ifMatch != null) {
            headers.set("If-Match", ifMatch);
        }
        return rest.exchange(path, method, new HttpEntity<>(body, headers), Map.class);
    }
}
