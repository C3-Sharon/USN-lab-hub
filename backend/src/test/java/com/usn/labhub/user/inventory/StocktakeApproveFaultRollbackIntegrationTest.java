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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

@SpringBootTest(
        classes = UsnHubApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.profiles.active=test",
                "spring.datasource.url=jdbc:h2:mem:w50-stocktake-fault;MODE=MySQL;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.flyway.enabled=true",
                "usnhub.iot.mqtt.enabled=false",
                "usnhub.iot.operations.timeout-enabled=false",
                "usnhub.media.storage-root=target/test-media-w50-fault",
                "usnhub.stocktake.test-fault-point=AFTER_FIRST_MOVEMENT"
        }
)
class StocktakeApproveFaultRollbackIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    @MockBean
    private IAttendanceService attendanceService;

    private Long componentId;
    private Long batchId;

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
        jdbc.update("DELETE FROM lab_component");
        jdbc.update("DELETE FROM lab_component_manufacturer");
        jdbc.update("DELETE FROM lab_component_category");
        jdbc.update("DELETE FROM sys_user_role WHERE user_id IN (100, 101)");
        jdbc.update("DELETE FROM sys_user WHERE id IN (100, 101)");
        seedFacts();
    }

    @Test
    void approveFaultRollsBackEveryFact() {
        String keeperA = seedUser(100, "keeper001", "甲库管", 4);
        String keeperB = seedUser(101, "keeper002", "乙库管", 4);
        String admin = token(login("admin", "admin123"));
        Long id = ((Number) data(post("/api/inventory-stocktakes", keeperA, idem(),
                Map.of("lines", List.of(Map.of("batchId", batchId))))).get("id")).longValue();
        data(post("/api/inventory-stocktakes/" + id + "/submit", keeperA, idem(), quoted(0),
                Map.of("lines", List.of(Map.of(
                        "batchId", batchId,
                        "actualQuantity", new BigDecimal("18.000"),
                        "reason", "清点短少两件")))));

        assertReason(post("/api/inventory-stocktakes/" + id + "/approve",
                        keeperB, idem(), quoted(1), Map.of("reviewNote", "复点一致")),
                HttpStatus.INTERNAL_SERVER_ERROR, "STOCKTAKE_TRANSACTION_FAILED");

        Map<String, Object> after = data(get("/api/inventory-stocktakes/" + id, admin));
        assertEquals("PENDING_REVIEW", after.get("status"));
        assertEquals(1L, ((Number) after.get("version")).longValue());
        assertEquals(0, countMovements());
        assertDecimal("20.000", jdbc.queryForObject(
                "SELECT current_quantity FROM lab_inventory_batch WHERE id=?",
                BigDecimal.class, batchId));
        assertDecimal("20.000", jdbc.queryForObject(
                "SELECT on_hand_quantity FROM lab_component_inventory_balance WHERE component_id=?",
                BigDecimal.class, componentId));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM lab_request_idempotency WHERE operation LIKE '%/approve%'",
                Integer.class));
    }

    private void seedFacts() {
        jdbc.update("""
                INSERT INTO lab_component_category(
                    code,name,normalized_name,parent_scope_id,level,path,created_by,updated_by
                ) VALUES('STK_FLT','盘点故障测试','盘点故障测试',0,1,'/STK_FLT/',1,1)
                """);
        Long categoryId = jdbc.queryForObject(
                "SELECT id FROM lab_component_category WHERE code='STK_FLT'", Long.class);
        jdbc.update("""
                INSERT INTO lab_component_manufacturer(code,name,normalized_name,created_by,updated_by)
                VALUES('STK_FLT_MFR','故障制造商','故障制造商',1,1)
                """);
        Long manufacturerId = jdbc.queryForObject(
                "SELECT id FROM lab_component_manufacturer WHERE code='STK_FLT_MFR'", Long.class);
        jdbc.update("""
                INSERT INTO lab_component(
                    catalog_code,name,manufacturer_id,mpn,normalized_mpn,category_id,
                    package_type,base_unit,status,created_by,updated_by
                ) VALUES('CMP-STK-FLT','盘点故障电阻',?,'STK-FLT-R','STK-FLT-R',?,
                         '0603','PCS','ACTIVE',1,1)
                """, manufacturerId, categoryId);
        componentId = jdbc.queryForObject(
                "SELECT id FROM lab_component WHERE catalog_code='CMP-STK-FLT'", Long.class);
        jdbc.update("""
                INSERT INTO lab_component_inventory_balance(
                    component_id,on_hand_quantity,unit,version,update_time
                ) VALUES(?,20.000,'PCS',1,CURRENT_TIMESTAMP)
                """, componentId);
        jdbc.update("""
                INSERT INTO lab_procurement_order(
                    purchase_no,title,requester_id,requester_name,currency,
                    item_subtotal,shipping_amount,discount_amount,payable_amount,
                    status,approval_required,approval_policy_version,created_by,updated_by
                ) VALUES('PUR-STK-FLT','盘点故障事实',1,'system','CNY',
                         20.00,0.00,0.00,20.00,'RECEIVED',0,1,1,1)
                """);
        Long orderId = jdbc.queryForObject(
                "SELECT id FROM lab_procurement_order WHERE purchase_no='PUR-STK-FLT'", Long.class);
        jdbc.update("""
                INSERT INTO lab_procurement_order_line(
                    order_id,line_no,component_id,component_name,unit,
                    ordered_quantity,unit_price,line_subtotal,allocated_net_amount,
                    effective_unit_cost,received_quantity,version
                ) VALUES(?,1,?,'盘点故障电阻','PCS',20.000,1.0000,20.00,20.00,1.0000,20.000,1)
                """, orderId, componentId);
        Long orderLineId = jdbc.queryForObject(
                "SELECT id FROM lab_procurement_order_line WHERE order_id=?", Long.class, orderId);
        jdbc.update("""
                INSERT INTO lab_procurement_receipt(
                    receipt_no,order_id,status,received_at,receiver_id,receiver_name,
                    confirmed_at,version,created_by,updated_by,active_draft_slot
                ) VALUES('REC-STK-FLT',?,'CONFIRMED',CURRENT_TIMESTAMP,1,'system',
                         CURRENT_TIMESTAMP,1,1,1,NULL)
                """, orderId);
        Long receiptId = jdbc.queryForObject(
                "SELECT id FROM lab_procurement_receipt WHERE receipt_no='REC-STK-FLT'", Long.class);
        jdbc.update("""
                INSERT INTO lab_procurement_receipt_line(
                    receipt_id,order_line_id,component_id,quantity,unit,version
                ) VALUES(?,?,?,20.000,'PCS',1)
                """, receiptId, orderLineId, componentId);
        Long receiptLineId = jdbc.queryForObject(
                "SELECT id FROM lab_procurement_receipt_line WHERE receipt_id=?",
                Long.class, receiptId);
        jdbc.update("""
                INSERT INTO lab_inventory_batch(
                    batch_no,component_id,source_receipt_line_id,
                    initial_quantity,current_quantity,unit,unit_cost,status,created_by
                ) VALUES('BAT-STK-FLT',?,?,20.000,20.000,'PCS',1.0000,'AVAILABLE',1)
                """, componentId, receiptLineId);
        batchId = jdbc.queryForObject(
                "SELECT id FROM lab_inventory_batch WHERE batch_no='BAT-STK-FLT'", Long.class);
    }

    private int countMovements() {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM lab_inventory_movement WHERE movement_type='STOCKTAKE_ADJUSTMENT'",
                Integer.class);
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
        assertTrue(response.getStatusCode().is2xxSuccessful());
        return (Map<String, Object>) response.getBody().get("data");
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
