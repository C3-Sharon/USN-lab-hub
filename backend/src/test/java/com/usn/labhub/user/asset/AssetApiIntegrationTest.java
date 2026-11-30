package com.usn.labhub.user.asset;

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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

@SpringBootTest(
        classes = UsnHubApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:w47-asset;MODE=MySQL;DB_CLOSE_DELAY=-1",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.flyway.enabled=true",
                "usnhub.iot.mqtt.enabled=false",
                "usnhub.iot.operations.timeout-enabled=false",
                "usnhub.inventory.issue.expiry-delay-ms=3600000"
        }
)
class AssetApiIntegrationTest {
    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private JdbcTemplate jdbc;
    @MockBean
    private IAttendanceService attendanceService;

    @BeforeEach
    void setUp() {
        LoginVO.AttendanceInfo attendance = new LoginVO.AttendanceInfo();
        attendance.setTodayStatus(0);
        attendance.setTodayRecords(List.of());
        attendance.setWeekHours(0.0);
        attendance.setSemesterHours(0.0);
        when(attendanceService.getOverview(anyLong())).thenReturn(attendance);

        jdbc.update("DELETE FROM lab_asset_audit");
        jdbc.update("DELETE FROM lab_asset_loan_media");
        jdbc.update("DELETE FROM lab_asset_maintenance_media");
        jdbc.update("DELETE FROM lab_asset_loan");
        jdbc.update("DELETE FROM lab_asset_maintenance");
        jdbc.update("DELETE FROM lab_asset_conversion_command");
        jdbc.update("DELETE FROM lab_asset");
        jdbc.update("DELETE FROM lab_asset_category");
        jdbc.update("DELETE FROM lab_request_idempotency");
        jdbc.update("DELETE FROM lab_project_member WHERE user_id=2");
        jdbc.update("DELETE FROM sys_user_role WHERE user_id IN (100,101,102)");
        jdbc.update("DELETE FROM sys_user WHERE id IN (100,101,102)");
        seedTeacher();
        seedStockKeeper();
    }

    @Test
    void categoryCreateReplaysAndBlocksMemberManagement() {
        String admin = token(login("admin", "admin123"));
        String member = token(login("20260001", "20260001"));
        Map<String, Object> body = Map.of("code", "OSCILLOSCOPE", "name", "示波器", "sortOrder", 10);

        Map<String, Object> created = data(post("/api/asset-categories", admin, "cat-create-1", body));
        assertEquals("OSCILLOSCOPE", created.get("code"));
        Map<String, Object> replay = data(post("/api/asset-categories", admin, "cat-create-1", body));
        assertEquals(created.get("id"), replay.get("id"));
        assertEquals(Boolean.TRUE, replay.get("idempotentReplay"));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM lab_asset_category", Integer.class));

        assertReason(post("/api/asset-categories", member, "cat-member-1", body),
                HttpStatus.FORBIDDEN, "ASSET_OPERATION_DENIED");
        assertReason(post("/api/asset-categories", admin, "cat-create-2",
                        Map.of("code", "OSCILLOSCOPE", "name", "另一示波器", "sortOrder", 20)),
                HttpStatus.CONFLICT, "ASSET_CATEGORY_INVALID");
    }

    @Test
    void assetCreateReplaysListsAndHidesCostFromMember() {
        String admin = token(login("admin", "admin123"));
        String member = token(login("20260001", "20260001"));
        long categoryId = createCategory(admin, "POWER", "电源");

        Map<String, Object> body = assetBody(categoryId, "SN-POWER-001", 2999.00);
        Map<String, Object> created = data(post("/api/assets", admin, "asset-create-1", body));
        assertTrue(created.get("assetNo").toString().matches("AST-\\d{4}-\\d{6}"));
        assertEquals("PLACEHOLDER", created.get("imageState"));
        assertEquals("AVAILABLE", created.get("availability"));
        Map<String, Object> replay = data(post("/api/assets", admin, "asset-create-1", body));
        assertEquals(created.get("id"), replay.get("id"));
        assertEquals(Boolean.TRUE, replay.get("idempotentReplay"));

        Map<String, Object> memberDetail = data(get("/api/assets/" + created.get("id"), member));
        assertNull(memberDetail.get("purchasePrice"));
        assertNull(memberDetail.get("purchaseSource"));
        assertNull(memberDetail.get("purchaseRequestId"));
        assertEquals("电源", memberDetail.get("categoryName"));

        Map<String, Object> adminDetail = data(get("/api/assets/" + created.get("id"), admin));
        assertNotNull(adminDetail.get("purchasePrice"));
        assertEquals("PURCHASE", adminDetail.get("purchaseSource"));

        Map<String, Object> page = data(get("/api/assets?keyword=POWER", member));
        assertEquals(1, ((Number) page.get("total")).intValue());
        Map<String, Object> first = ((List<Map<String, Object>>) page.get("items")).get(0);
        assertNull(first.get("purchasePrice"));
    }

    @Test
    void assetUpdateRequiresVersionAndManageRole() {
        String admin = token(login("admin", "admin123"));
        String member = token(login("20260001", "20260001"));
        long categoryId = createCategory(admin, "METER", "仪表");

        Map<String, Object> body = assetBody(categoryId, "SN-METER-001", 100.00);
        long id = ((Number) data(post("/api/assets", admin, "asset-upd-1", body)).get("id")).longValue();

        Map<String, Object> update = assetBody(categoryId, "SN-METER-002", 120.00);
        update.put("version", 9);
        assertReason(put("/api/assets/" + id, admin, "asset-upd-2", update),
                HttpStatus.CONFLICT, "VERSION_CONFLICT");
        assertReason(put("/api/assets/" + id, member, "asset-upd-3", update),
                HttpStatus.FORBIDDEN, "ASSET_OPERATION_DENIED");

        update.put("version", 1);
        Map<String, Object> updated = data(put("/api/assets/" + id, admin, "asset-upd-4", update));
        assertEquals("SN-METER-002", updated.get("serialNo"));
        assertEquals(2, ((Number) updated.get("version")).intValue());
    }

    @Test
    void memberCannotSeeProjectAssetUntilMemberAndCostStaysHidden() {
        String admin = token(login("admin", "admin123"));
        String member = token(login("20260001", "20260001"));
        long categoryId = createCategory(admin, "BOARD", "开发板");

        Map<String, Object> body = assetBody(categoryId, "SN-BOARD-001", 99.00);
        body.put("projectId", 1);
        long id = ((Number) data(post("/api/assets", admin, "asset-proj-1", body)).get("id")).longValue();

        assertReason(get("/api/assets/" + id, member), HttpStatus.NOT_FOUND, "ASSET_NOT_FOUND");
        jdbc.update("INSERT INTO lab_project_member(project_id,user_id,project_role) VALUES(1,2,'MEMBER')");

        Map<String, Object> detail = data(get("/api/assets/" + id, member));
        assertEquals("BOARD", detail.get("categoryCode"));
        assertNull(detail.get("purchasePrice"));
        assertNull(detail.get("purchaseSource"));
    }

    @Test
    void categoryDeactivateRejectsWhenActiveAssetReferencesIt() {
        String admin = token(login("admin", "admin123"));
        long categoryId = createCategory(admin, "SCOPE", "示波器");
        Map<String, Object> body = assetBody(categoryId, "SN-SCOPE-001", 10.00);
        data(post("/api/assets", admin, "asset-cat-1", body));

        assertReason(post("/api/asset-categories/" + categoryId + "/deactivate", admin,
                        "cat-deact-1", Map.of("version", 1, "reason", "测试停用")),
                HttpStatus.CONFLICT, "ASSET_CATEGORY_INVALID");
    }

    @Test
    void duplicateSerialReturnsConflict() {
        String admin = token(login("admin", "admin123"));
        long categoryId = createCategory(admin, "POWER2", "电源二");
        data(post("/api/assets", admin, "asset-dup-1",
                assetBody(categoryId, "sn-dup-001", 1.00)));

        assertReason(post("/api/assets", admin, "asset-dup-2",
                        assetBody(categoryId, "SN-DUP-001", 2.00)),
                HttpStatus.CONFLICT, "ASSET_SERIAL_NO_DUPLICATE");
    }

    private long createCategory(String admin, String code, String name) {
        return ((Number) data(post("/api/asset-categories", admin, "cat-" + code,
                Map.of("code", code, "name", name, "sortOrder", 10))).get("id")).longValue();
    }

    private Map<String, Object> assetBody(long categoryId, String serialNo, double price) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", "测试资产");
        body.put("categoryId", categoryId);
        body.put("model", "M1");
        body.put("serialNo", serialNo);
        body.put("location", "A201-柜-01");
        body.put("responsibleUserId", 1);
        body.put("purchaseSource", "PURCHASE");
        body.put("purchaseDate", "2026-09-10");
        body.put("purchasePrice", price);
        return body;
    }

    private void seedTeacher() {
        jdbc.update("""
                INSERT INTO sys_user(
                    id,username,member_id,password,identity_id,group_id,faculty_id,status
                ) VALUES(100,'审批老师','teacher001',
                         '$2a$10$.D/2kDKLyVtgEABJGOO4dODj1TRUq9ZSwQ3jlAYSfbbwbR3FhLGLO',1,1,1,1)
                """);
        jdbc.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(100,3)");
    }

    private void seedStockKeeper() {
        jdbc.update("""
                INSERT INTO sys_user(
                    id,username,member_id,password,identity_id,group_id,faculty_id,status
                ) VALUES(101,'库存管理员','stockkeeper001',
                         '$2a$10$.D/2kDKLyVtgEABJGOO4dODj1TRUq9ZSwQ3jlAYSfbbwbR3FhLGLO',1,1,1,1)
                """);
        jdbc.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(101,4)");
    }

    private ResponseEntity<Map> login(String memberId, String password) {
        return rest.postForEntity("/usnhub/user/login",
                Map.of("memberId", memberId, "password", password), Map.class);
    }

    @SuppressWarnings("unchecked")
    private String token(ResponseEntity<Map> response) {
        assertEquals(HttpStatus.OK, response.getStatusCode(), String.valueOf(response.getBody()));
        return ((Map<String, Object>) response.getBody().get("data")).get("token").toString();
    }

    private ResponseEntity<Map> get(String path, String token) {
        return rest.exchange(path, HttpMethod.GET, authorized(token, null, null), Map.class);
    }

    private ResponseEntity<Map> post(String path, String token, String key, Map<String, Object> body) {
        return rest.exchange(path, HttpMethod.POST, authorized(token, key, body), Map.class);
    }

    private ResponseEntity<Map> put(String path, String token, String key, Map<String, Object> body) {
        return rest.exchange(path, HttpMethod.PUT, authorized(token, key, body), Map.class);
    }

    private HttpEntity<?> authorized(String token, String key, Map<String, Object> body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (key != null) {
            headers.set("Idempotency-Key", key);
        }
        return body == null ? new HttpEntity<>(headers) : new HttpEntity<>(body, headers);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> data(ResponseEntity<Map> response) {
        assertEquals(HttpStatus.OK, response.getStatusCode(), String.valueOf(response.getBody()));
        return (Map<String, Object>) response.getBody().get("data");
    }

    private void assertReason(ResponseEntity<Map> response, HttpStatus status, String reason) {
        assertEquals(status, response.getStatusCode(), String.valueOf(response.getBody()));
        if (reason != null) {
            assertEquals(reason, response.getBody().get("reason"));
        }
    }
}
