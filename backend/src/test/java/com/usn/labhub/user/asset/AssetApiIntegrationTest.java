package com.usn.labhub.user.asset;

import com.usn.labhub.user.UsnHubApplication;
import com.usn.labhub.user.domain.vo.LoginVO;
import com.usn.labhub.user.service.IAttendanceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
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
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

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
                "spring.datasource.url=${USNHUB_TEST_MYSQL_URL:jdbc:h2:mem:w47-asset;MODE=MySQL;DB_CLOSE_DELAY=-1}",
                "spring.datasource.username=${USNHUB_TEST_MYSQL_USERNAME:sa}",
                "spring.datasource.password=${USNHUB_TEST_MYSQL_PASSWORD:}",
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

    private long conversionComponentId;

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
        jdbc.update("DELETE FROM lab_asset_maintenance");
        jdbc.update("DELETE FROM lab_asset_loan");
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

    @Test
    void fromInventoryConvertsOneUnreservedUnitAndReplays() {
        String admin = token(login("admin", "admin123"));
        String member = token(login("20260001", "20260001"));
        long categoryId = createCategory(admin, "DEV", "开发板");
        long batchId = seedConversionBatch();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("batchId", batchId);
        body.put("name", "STM32 开发板");
        body.put("categoryId", categoryId);
        body.put("model", "STM32F103");
        body.put("serialNo", "ST-CONV-001");
        body.put("location", "A201-柜-09");
        body.put("responsibleUserId", 1);
        body.put("reason", "模块一件一号资产化");

        Map<String, Object> created = data(post("/api/assets/from-inventory", admin, "conv-1", body));
        assertTrue(created.get("assetNo").toString().matches("AST-\\d{4}-\\d{6}"));
        assertEquals("IN_STOCK", created.get("status"));
        assertEquals("PURCHASE", created.get("purchaseSource"));
        assertEquals(batchId, ((Number) created.get("sourceInventoryBatchId")).longValue());
        assertNotNull(created.get("sourceMovementId"));
        assertNotNull(created.get("purchaseRequestId"));

        Map<String, Object> replay = data(post("/api/assets/from-inventory", admin, "conv-1", body));
        assertEquals(created.get("id"), replay.get("id"));
        assertEquals(Boolean.TRUE, replay.get("idempotentReplay"));

        assertBalance(batchId);
        assertConversionTrace(batchId);

        assertReason(post("/api/assets/from-inventory", member, "conv-2", body),
                HttpStatus.FORBIDDEN, "ASSET_OPERATION_DENIED");
    }

    @Test
    void loanLifecycleHappyPathAndReplay() {
        String admin = token(login("admin", "admin123"));
        String member = token(login("20260001", "20260001"));
        long categoryId = createCategory(admin, "LOAN", "借用测试");
        long assetId = ((Number) data(post("/api/assets", admin, "asset-loan-1",
                assetBody(categoryId, "SN-LOAN-001", 100.00))).get("id")).longValue();

        Map<String, Object> create = loanBody(assetId);
        Map<String, Object> created = data(post("/api/asset-loans", member, "loan-create-1", create));
        assertEquals("REQUESTED", created.get("status"));
        long loanId = ((Number) created.get("id")).longValue();
        assertTrue(created.get("loanNo").toString().matches("LOAN-\\d{8}-\\d{6}"));

        Map<String, Object> replay = data(post("/api/asset-loans", member, "loan-create-1", create));
        assertEquals(loanId, ((Number) replay.get("id")).longValue());
        assertEquals(Boolean.TRUE, replay.get("idempotentReplay"));
        assertEquals("IN_STOCK", data(get("/api/assets/" + assetId, member)).get("status"));

        Map<String, Object> handover = Map.of("loanVersion", 1, "assetVersion", 1,
                "condition", "外观完好");
        Map<String, Object> handed = data(post("/api/asset-loans/" + loanId + "/confirm-handover",
                admin, "loan-handover-1", handover));
        assertEquals("BORROWED", handed.get("loanStatus"));
        assertEquals("BORROWED", handed.get("assetStatus"));

        Map<String, Object> returnRequest = Map.of("loanVersion", 2, "condition", "NORMAL");
        Map<String, Object> requested = data(post("/api/asset-loans/" + loanId + "/request-return",
                member, "loan-return-req-1", returnRequest));
        assertEquals("RETURN_REQUESTED", requested.get("status"));

        Map<String, Object> confirm = Map.of("loanVersion", 3, "assetVersion", 2,
                "acceptedCondition", "NORMAL");
        Map<String, Object> returned = data(post("/api/asset-loans/" + loanId + "/confirm-return",
                admin, "loan-confirm-1", confirm));
        assertEquals("RETURNED", returned.get("loanStatus"));
        assertEquals("IN_STOCK", returned.get("assetStatus"));
        assertEquals("IN_STOCK", data(get("/api/assets/" + assetId, member)).get("status"));

        Map<String, Object> detail = data(get("/api/asset-loans/" + loanId, member));
        assertEquals("RETURNED", detail.get("status"));
        assertEquals(Boolean.FALSE, detail.get("overdue"));
    }

    @Test
    void cancelByBorrowerReleasesAssetAndBlocksNonBorrower() {
        String admin = token(login("admin", "admin123"));
        String member = token(login("20260001", "20260001"));
        String teacher = token(login("teacher001", "admin123"));
        long categoryId = createCategory(admin, "LOANC", "借用取消");
        long assetId = ((Number) data(post("/api/assets", admin, "asset-loan-c-1",
                assetBody(categoryId, "SN-LOANC-001", 50.00))).get("id")).longValue();

        Map<String, Object> created = data(post("/api/asset-loans", member,
                "loan-cancel-1", loanBody(assetId)));
        long loanId = ((Number) created.get("id")).longValue();

        assertReason(post("/api/asset-loans/" + loanId + "/cancel", teacher, "loan-cancel-2",
                        Map.of("loanVersion", 1, "reason", "无关成员取消")),
                HttpStatus.FORBIDDEN, "ASSET_OPERATION_DENIED");

        Map<String, Object> canceled = data(post("/api/asset-loans/" + loanId + "/cancel",
                member, "loan-cancel-3", Map.of("loanVersion", 1, "reason", "计划取消")));
        assertEquals("CANCELED", canceled.get("status"));
        assertEquals("IN_STOCK", data(get("/api/assets/" + assetId, member)).get("status"));

        data(post("/api/asset-loans", member, "loan-cancel-4", loanBody(assetId)));
    }

    @Test
    void duplicateActiveLoanReturnsConflict() {
        String admin = token(login("admin", "admin123"));
        String member = token(login("20260001", "20260001"));
        long categoryId = createCategory(admin, "LOAND", "借用重复");
        long assetId = ((Number) data(post("/api/assets", admin, "asset-loan-d-1",
                assetBody(categoryId, "SN-LOAND-001", 50.00))).get("id")).longValue();

        data(post("/api/asset-loans", member, "loan-dup-1", loanBody(assetId)));
        assertReason(post("/api/asset-loans", member, "loan-dup-2", loanBody(assetId)),
                HttpStatus.CONFLICT, "ASSET_LOAN_ACTIVE_EXISTS");
    }

    @Test
    void memberCannotHandoverAndStaleVersionReturnsBothVersions() {
        String admin = token(login("admin", "admin123"));
        String member = token(login("20260001", "20260001"));
        long categoryId = createCategory(admin, "LOANH", "借用交接");
        long assetId = ((Number) data(post("/api/assets", admin, "asset-loan-h-1",
                assetBody(categoryId, "SN-LOANH-001", 50.00))).get("id")).longValue();
        long loanId = ((Number) data(post("/api/asset-loans", member,
                "loan-h-1", loanBody(assetId))).get("id")).longValue();

        assertReason(post("/api/asset-loans/" + loanId + "/confirm-handover", member,
                        "loan-h-2", Map.of("loanVersion", 1, "assetVersion", 1,
                                "condition", "外观完好")),
                HttpStatus.FORBIDDEN, "ASSET_OPERATION_DENIED");

        ResponseEntity<Map> conflict = post("/api/asset-loans/" + loanId + "/confirm-handover",
                admin, "loan-h-3", Map.of("loanVersion", 1, "assetVersion", 9,
                        "condition", "外观完好"));
        assertReason(conflict, HttpStatus.CONFLICT, "VERSION_CONFLICT");
        Map<String, Object> conflictData = (Map<String, Object>) conflict.getBody().get("data");
        assertEquals(1, ((Number) conflictData.get("loanVersion")).intValue());
        assertEquals(1, ((Number) conflictData.get("assetVersion")).intValue());
    }

    @Test
    void damagedReturnCreatesMaintenanceAndMovesAssetToMaintenance() {
        String admin = token(login("admin", "admin123"));
        String member = token(login("20260001", "20260001"));
        long categoryId = createCategory(admin, "LOANM", "借用损坏");
        long assetId = ((Number) data(post("/api/assets", admin, "asset-loan-m-1",
                assetBody(categoryId, "SN-LOANM-001", 50.00))).get("id")).longValue();
        long loanId = ((Number) data(post("/api/asset-loans", member,
                "loan-m-1", loanBody(assetId))).get("id")).longValue();

        data(post("/api/asset-loans/" + loanId + "/confirm-handover", admin, "loan-m-2",
                Map.of("loanVersion", 1, "assetVersion", 1, "condition", "外观完好")));
        data(post("/api/asset-loans/" + loanId + "/request-return", member, "loan-m-3",
                Map.of("loanVersion", 2, "condition", "DAMAGED", "note", "屏幕碎裂")));

        Map<String, Object> returned = data(post("/api/asset-loans/" + loanId + "/confirm-return",
                admin, "loan-m-4", Map.of("loanVersion", 3, "assetVersion", 2,
                        "acceptedCondition", "DAMAGED", "acceptedNote", "确认屏幕碎裂")));
        assertEquals("RETURNED", returned.get("loanStatus"));
        assertEquals("MAINTENANCE", returned.get("assetStatus"));
        assertNotNull(returned.get("maintenanceId"));
        assertEquals("MAINTENANCE", data(get("/api/assets/" + assetId, member)).get("status"));

        Long maintenanceId = jdbc.queryForObject(
                "SELECT id FROM lab_asset_maintenance WHERE source_loan_id=?",
                Long.class, loanId);
        assertNotNull(maintenanceId);
        assertEquals("REPAIR", jdbc.queryForObject(
                "SELECT type FROM lab_asset_maintenance WHERE id=?",
                String.class, maintenanceId));
    }

    void verifyDamagedReturnRollbackAtControlledFailurePoint() {
        String admin = token(login("admin", "admin123"));
        String member = token(login("20260001", "20260001"));
        long categoryId = createCategory(admin, "LOANF", "借用故障");
        long assetId = ((Number) data(post("/api/assets", admin, "asset-loan-f-1",
                assetBody(categoryId, "SN-LOANF-001", 50.00))).get("id")).longValue();
        long loanId = ((Number) data(post("/api/asset-loans", member,
                "loan-f-1", loanBody(assetId))).get("id")).longValue();

        data(post("/api/asset-loans/" + loanId + "/confirm-handover", admin, "loan-f-2",
                Map.of("loanVersion", 1, "assetVersion", 1, "condition", "外观完好")));
        data(post("/api/asset-loans/" + loanId + "/request-return", member, "loan-f-3",
                Map.of("loanVersion", 2, "condition", "DAMAGED", "note", "屏幕碎裂")));

        assertReason(post("/api/asset-loans/" + loanId + "/confirm-return",
                        admin, "loan-f-4", Map.of("loanVersion", 3, "assetVersion", 2,
                                "acceptedCondition", "DAMAGED", "acceptedNote", "确认屏幕碎裂")),
                HttpStatus.INTERNAL_SERVER_ERROR, "ASSET_TRANSACTION_FAILED");

        assertEquals("RETURN_REQUESTED", jdbc.queryForObject(
                "SELECT status FROM lab_asset_loan WHERE id=?", String.class, loanId));
        assertEquals("BORROWED", jdbc.queryForObject(
                "SELECT status FROM lab_asset WHERE id=?", String.class, assetId));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM lab_asset_maintenance WHERE source_loan_id=?",
                Integer.class, loanId));
    }

    @Test
    void maintenanceLifecycleCompleteAndCancel() {
        String admin = token(login("admin", "admin123"));
        String member = token(login("20260001", "20260001"));
        long categoryId = createCategory(admin, "MAINT", "维护测试");
        long assetId = ((Number) data(post("/api/assets", admin, "asset-maint-1",
                assetBody(categoryId, "SN-MAINT-001", 80.00))).get("id")).longValue();

        Map<String, Object> created = data(post("/api/asset-maintenances", member,
                "mnt-create-1", Map.of("assetId", assetId, "type", "REPAIR",
                        "problemDescription", "电源接口松动", "assetVersion", 1)));
        assertEquals("CREATED", created.get("status"));
        long maintenanceId = ((Number) created.get("id")).longValue();
        assertEquals("MAINTENANCE", data(get("/api/assets/" + assetId, member)).get("status"));

        data(post("/api/asset-maintenances/" + maintenanceId + "/start", admin, "mnt-start-1",
                Map.of("version", 1, "assetVersion", 2, "assignedToUserId", 101)));
        Map<String, Object> completed = data(post("/api/asset-maintenances/" + maintenanceId
                + "/complete", admin, "mnt-complete-1", Map.of("version", 2, "assetVersion", 2,
                        "result", "REPAIRED", "disposition", "IN_STOCK",
                        "resultNote", "已修复", "cost", 50.00)));
        assertEquals("COMPLETED", completed.get("status"));
        assertEquals("IN_STOCK", data(get("/api/assets/" + assetId, member)).get("status"));

        Map<String, Object> second = data(post("/api/asset-maintenances", member,
                "mnt-create-2", Map.of("assetId", assetId, "type", "INSPECTION",
                        "problemDescription", "定期巡检", "assetVersion", 3)));
        long secondId = ((Number) second.get("id")).longValue();
        Map<String, Object> canceled = data(post("/api/asset-maintenances/" + secondId
                + "/cancel", admin, "mnt-cancel-1", Map.of("version", 1, "assetVersion", 4,
                        "reason", "计划取消")));
        assertEquals("CANCELED", canceled.get("status"));
        assertEquals("IN_STOCK", data(get("/api/assets/" + assetId, member)).get("status"));
    }

    @Test
    void maintenanceCompleteRetiredRequiresAdmin() {
        String admin = token(login("admin", "admin123"));
        String stockkeeper = token(login("stockkeeper001", "admin123"));
        long categoryId = createCategory(admin, "MAINTR", "维护退役");
        long assetId = ((Number) data(post("/api/assets", admin, "asset-maint-r-1",
                assetBody(categoryId, "SN-MAINTR-001", 80.00))).get("id")).longValue();

        long maintenanceId = ((Number) data(post("/api/asset-maintenances", admin,
                "mnt-r-1", Map.of("assetId", assetId, "type", "REPAIR",
                        "problemDescription", "老化更换", "assetVersion", 1))).get("id")).longValue();
        data(post("/api/asset-maintenances/" + maintenanceId + "/start", admin, "mnt-r-2",
                Map.of("version", 1, "assetVersion", 2, "assignedToUserId", 101)));

        assertReason(post("/api/asset-maintenances/" + maintenanceId + "/complete",
                        stockkeeper, "mnt-r-3", Map.of("version", 2, "assetVersion", 2,
                                "result", "UNREPAIRABLE", "disposition", "RETIRED",
                                "resultNote", "无法维修")),
                HttpStatus.FORBIDDEN, "ASSET_MAINTENANCE_DENIED");

        data(post("/api/asset-maintenances/" + maintenanceId + "/complete", admin, "mnt-r-4",
                Map.of("version", 2, "assetVersion", 2, "result", "UNREPAIRABLE",
                        "disposition", "RETIRED", "resultNote", "无法维修")));
        assertEquals("RETIRED", data(get("/api/assets/" + assetId, admin)).get("status"));
    }

    @Test
    void retireRequiresAdmin() {
        String admin = token(login("admin", "admin123"));
        String stockkeeper = token(login("stockkeeper001", "admin123"));
        long categoryId = createCategory(admin, "RETIRE", "退役测试");
        long assetId = ((Number) data(post("/api/assets", admin, "asset-retire-1",
                assetBody(categoryId, "SN-RETIRE-001", 30.00))).get("id")).longValue();

        assertReason(post("/api/assets/" + assetId + "/retire", stockkeeper, "retire-1",
                        Map.of("assetVersion", 1, "reason", "到期退役")),
                HttpStatus.FORBIDDEN, "ASSET_RETIRE_DENIED");
        data(post("/api/assets/" + assetId + "/retire", admin, "retire-2",
                Map.of("assetVersion", 1, "reason", "到期退役")));
        assertEquals("RETIRED", data(get("/api/assets/" + assetId, admin)).get("status"));
    }

    @Test
    void markLostInStockAndRecover() {
        String admin = token(login("admin", "admin123"));
        String member = token(login("20260001", "20260001"));
        long categoryId = createCategory(admin, "LOST", "遗失测试");
        long assetId = ((Number) data(post("/api/assets", admin, "asset-lost-1",
                assetBody(categoryId, "SN-LOST-001", 30.00))).get("id")).longValue();

        assertReason(post("/api/assets/" + assetId + "/mark-lost", member, "lost-1",
                        Map.of("assetVersion", 1, "reason", "丢失上报")),
                HttpStatus.FORBIDDEN, "ASSET_RETIRE_DENIED");
        data(post("/api/assets/" + assetId + "/mark-lost", admin, "lost-2",
                Map.of("assetVersion", 1, "reason", "盘点遗失")));
        assertEquals("LOST", data(get("/api/assets/" + assetId, admin)).get("status"));

        data(post("/api/assets/" + assetId + "/recover", admin, "lost-3", Map.of(
                "assetVersion", 2, "disposition", "IN_STOCK", "reason", "找回",
                "location", "A201-柜-02", "inspectionNote", "外观完好可复用")));
        assertEquals("IN_STOCK", data(get("/api/assets/" + assetId, admin)).get("status"));
    }

    @Test
    void markLostBorrowedSyncsLoan() {
        String admin = token(login("admin", "admin123"));
        String member = token(login("20260001", "20260001"));
        long categoryId = createCategory(admin, "LOSTB", "借出遗失");
        long assetId = ((Number) data(post("/api/assets", admin, "asset-lostb-1",
                assetBody(categoryId, "SN-LOSTB-001", 30.00))).get("id")).longValue();
        long loanId = ((Number) data(post("/api/asset-loans", member,
                "lostb-1", loanBody(assetId))).get("id")).longValue();
        data(post("/api/asset-loans/" + loanId + "/confirm-handover", admin, "lostb-2",
                Map.of("loanVersion", 1, "assetVersion", 1, "condition", "外观完好")));

        data(post("/api/assets/" + assetId + "/mark-lost", admin, "lostb-3", Map.of(
                "assetVersion", 2, "reason", "借出期间遗失", "loanId", loanId,
                "loanVersion", 2)));
        assertEquals("LOST", data(get("/api/assets/" + assetId, admin)).get("status"));
        assertEquals("LOST", data(get("/api/asset-loans/" + loanId, admin)).get("status"));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "USNHUB_TEST_MYSQL_URL", matches = "jdbc:mysql:.*")
    void serializesConcurrentLoanRequestsForSameAssetOnMySql() throws Exception {
        String admin = token(login("admin", "admin123"));
        String member = token(login("20260001", "20260001"));
        long categoryId = createCategory(admin, "LOANCONC", "并发借用");
        long assetId = ((Number) data(post("/api/assets", admin, "loan-conc-1",
                assetBody(categoryId, "SN-LOANCONC-001", 50.00))).get("id")).longValue();

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<ResponseEntity<Map>> first = executor.submit(() ->
                    concurrentLoan(member, assetId, "loan-conc-a", ready, start));
            Future<ResponseEntity<Map>> second = executor.submit(() ->
                    concurrentLoan(member, assetId, "loan-conc-b", ready, start));
            ready.await();
            start.countDown();

            long ok = 0;
            long conflict = 0;
            for (ResponseEntity<Map> response : List.of(first.get(), second.get())) {
                if (HttpStatus.OK.equals(response.getStatusCode())) {
                    ok++;
                } else {
                    assertEquals(HttpStatus.CONFLICT, response.getStatusCode(),
                            String.valueOf(response.getBody()));
                    assertEquals("ASSET_LOAN_ACTIVE_EXISTS", response.getBody().get("reason"));
                    conflict++;
                }
            }
            assertEquals(1, ok);
            assertEquals(1, conflict);
        } finally {
            executor.shutdownNow();
        }

        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM lab_asset_loan "
                        + "WHERE status IN ('REQUESTED','BORROWED','RETURN_REQUESTED')",
                Integer.class));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "USNHUB_TEST_MYSQL_URL", matches = "jdbc:mysql:.*")
    void verifiesFiveRolePermissionMatrixOnMySql() {
        String admin = token(login("admin", "admin123"));
        String teacher = token(login("teacher001", "admin123"));
        String stockkeeper = token(login("stockkeeper001", "admin123"));
        String member = token(login("20260001", "20260001"));
        String unrelated = seedUser(102, "unrelated001", "无关成员", 2);
        long categoryId = createCategory(admin, "ACL", "权限矩阵");

        long publicAssetId = ((Number) data(post("/api/assets", admin, "acl-public-1",
                assetBody(categoryId, "SN-ACL-001", 999.00))).get("id")).longValue();
        Map<String, Object> memberDetail = data(get("/api/assets/" + publicAssetId, member));
        assertNull(memberDetail.get("purchasePrice"));
        assertNull(memberDetail.get("purchaseSource"));
        Map<String, Object> unrelatedDetail = data(get("/api/assets/" + publicAssetId, unrelated));
        assertNull(unrelatedDetail.get("purchasePrice"));
        assertNotNull(data(get("/api/assets/" + publicAssetId, stockkeeper)).get("purchasePrice"));

        Map<String, Object> projectBody = assetBody(categoryId, "SN-ACL-002", 888.00);
        projectBody.put("projectId", 1);
        long projectAssetId = ((Number) data(post("/api/assets", admin, "acl-project-1",
                projectBody)).get("id")).longValue();
        assertReason(get("/api/assets/" + projectAssetId, unrelated),
                HttpStatus.NOT_FOUND, "ASSET_NOT_FOUND");

        assertReason(post("/api/asset-categories", member, "acl-cat-1",
                        Map.of("code", "ACL2", "name", "权限二", "sortOrder", 20)),
                HttpStatus.FORBIDDEN, "ASSET_OPERATION_DENIED");

        long loanId = ((Number) data(post("/api/asset-loans", member, "acl-loan-1",
                loanBody(publicAssetId))).get("id")).longValue();
        Map<String, Object> handover = Map.of("loanVersion", 1, "assetVersion", 1,
                "condition", "外观完好");
        assertReason(post("/api/asset-loans/" + loanId + "/confirm-handover", teacher,
                        "acl-handover-1", handover),
                HttpStatus.FORBIDDEN, "ASSET_OPERATION_DENIED");
        assertReason(post("/api/asset-loans/" + loanId + "/confirm-handover", member,
                        "acl-handover-2", handover),
                HttpStatus.FORBIDDEN, "ASSET_OPERATION_DENIED");
        data(post("/api/asset-loans/" + loanId + "/confirm-handover", stockkeeper,
                "acl-handover-3", handover));

        assertReason(post("/api/assets/" + publicAssetId + "/retire", stockkeeper,
                        "acl-retire-1", Map.of("assetVersion", 2, "reason", "测试退役")),
                HttpStatus.FORBIDDEN, "ASSET_RETIRE_DENIED");
    }

    private ResponseEntity<Map> concurrentLoan(String member, long assetId, String key,
                                               CountDownLatch ready, CountDownLatch start)
            throws InterruptedException {
        ready.countDown();
        start.await();
        return post("/api/asset-loans", member, key, loanBody(assetId));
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

    private Map<String, Object> loanBody(long assetId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("assetId", assetId);
        body.put("purpose", "课程实验借用");
        body.put("dueAt", LocalDateTime.now().plusDays(30).toString());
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

    private long seedConversionBatch() {
        jdbc.update("""
                INSERT INTO lab_component_category(
                    code,name,normalized_name,parent_scope_id,level,path,created_by,updated_by
                ) VALUES('ASSET_CONV','资产转换测试','资产转换测试',0,1,'/ASSET_CONV/',1,1)
                """);
        Long componentCategoryId = jdbc.queryForObject(
                "SELECT id FROM lab_component_category WHERE code='ASSET_CONV'", Long.class);
        jdbc.update("""
                INSERT INTO lab_component_manufacturer(code,name,normalized_name,created_by,updated_by)
                VALUES('ASSET_CONV_MFR','转换制造商','转换制造商',1,1)
                """);
        Long manufacturerId = jdbc.queryForObject(
                "SELECT id FROM lab_component_manufacturer WHERE code='ASSET_CONV_MFR'", Long.class);
        jdbc.update("""
                INSERT INTO lab_component(
                    catalog_code,name,manufacturer_id,mpn,normalized_mpn,category_id,
                    package_type,base_unit,status,created_by,updated_by
                ) VALUES('CMP-CONV','STM32开发板',?,'CONV-R-001','CONV-R-001',?,'LQFP','PCS','ACTIVE',1,1)
                """, manufacturerId, componentCategoryId);
        conversionComponentId = jdbc.queryForObject(
                "SELECT id FROM lab_component WHERE catalog_code='CMP-CONV'", Long.class);

        jdbc.update("""
                INSERT INTO lab_procurement_order(
                    purchase_no,title,requester_id,requester_name,currency,
                    item_subtotal,shipping_amount,discount_amount,payable_amount,
                    status,approval_required,approval_policy_version,created_by,updated_by
                ) VALUES('PUR-ASSET-CONV','资产转换事实',1,'system','CNY',
                         100.00,0.00,0.00,100.00,'RECEIVED',0,1,1,1)
                """);
        Long orderId = jdbc.queryForObject(
                "SELECT id FROM lab_procurement_order WHERE purchase_no='PUR-ASSET-CONV'", Long.class);
        jdbc.update("""
                INSERT INTO lab_procurement_order_line(
                    order_id,line_no,component_id,component_name,unit,
                    ordered_quantity,unit_price,line_subtotal,allocated_net_amount,
                    effective_unit_cost,received_quantity,version
                ) VALUES(?,1,?,'STM32开发板','PCS',10.000,10.0000,100.00,100.00,10.0000,10.000,1)
                """, orderId, conversionComponentId);
        Long orderLineId = jdbc.queryForObject(
                "SELECT id FROM lab_procurement_order_line WHERE order_id=?", Long.class, orderId);
        jdbc.update("""
                INSERT INTO lab_procurement_receipt(
                    receipt_no,order_id,status,received_at,receiver_id,receiver_name,
                    confirmed_at,version,created_by,updated_by,active_draft_slot
                ) VALUES('REC-ASSET-CONV',?,'CONFIRMED',CURRENT_TIMESTAMP,1,'system',
                         CURRENT_TIMESTAMP,1,1,1,NULL)
                """, orderId);
        Long receiptId = jdbc.queryForObject(
                "SELECT id FROM lab_procurement_receipt WHERE receipt_no='REC-ASSET-CONV'", Long.class);
        jdbc.update("""
                INSERT INTO lab_procurement_receipt_line(
                    receipt_id,order_line_id,component_id,quantity,unit,version
                ) VALUES(?,?,?,10.000,'PCS',1)
                """, receiptId, orderLineId, conversionComponentId);
        Long receiptLineId = jdbc.queryForObject(
                "SELECT id FROM lab_procurement_receipt_line WHERE receipt_id=?", Long.class, receiptId);
        jdbc.update("""
                INSERT INTO lab_component_inventory_balance(
                    component_id,on_hand_quantity,reserved_quantity,unit,version,update_time
                ) VALUES(?,10.000,0.000,'PCS',1,CURRENT_TIMESTAMP)
                """, conversionComponentId);
        jdbc.update("""
                INSERT INTO lab_inventory_batch(
                    batch_no,component_id,source_receipt_line_id,
                    initial_quantity,current_quantity,reserved_quantity,unit,unit_cost,status,created_by
                ) VALUES('BAT-ASSET-CONV',?,?,10.000,10.000,0.000,'PCS',10.0000,'AVAILABLE',1)
                """, conversionComponentId, receiptLineId);
        return jdbc.queryForObject(
                "SELECT id FROM lab_inventory_batch WHERE batch_no='BAT-ASSET-CONV'", Long.class);
    }

    private void assertBalance(long batchId) {
        BigDecimal onHand = jdbc.queryForObject(
                "SELECT on_hand_quantity FROM lab_component_inventory_balance WHERE component_id=?",
                BigDecimal.class, conversionComponentId);
        BigDecimal current = jdbc.queryForObject(
                "SELECT current_quantity FROM lab_inventory_batch WHERE id=?",
                BigDecimal.class, batchId);
        assertEquals(0, onHand.compareTo(new BigDecimal("9.000")));
        assertEquals(0, current.compareTo(new BigDecimal("9.000")));
    }

    private void assertConversionTrace(long batchId) {
        String movementType = jdbc.queryForObject(
                "SELECT movement_type FROM lab_inventory_movement WHERE movement_type='ASSET_CONVERSION_OUT' AND batch_id=?",
                String.class, batchId);
        String sourceType = jdbc.queryForObject(
                "SELECT source_type FROM lab_inventory_movement WHERE movement_type='ASSET_CONVERSION_OUT' AND batch_id=?",
                String.class, batchId);
        Long sourceId = jdbc.queryForObject(
                "SELECT source_id FROM lab_inventory_movement WHERE movement_type='ASSET_CONVERSION_OUT' AND batch_id=?",
                Long.class, batchId);
        BigDecimal balanceBefore = jdbc.queryForObject(
                "SELECT balance_before FROM lab_inventory_movement WHERE movement_type='ASSET_CONVERSION_OUT' AND batch_id=?",
                BigDecimal.class, batchId);
        BigDecimal balanceAfter = jdbc.queryForObject(
                "SELECT balance_after FROM lab_inventory_movement WHERE movement_type='ASSET_CONVERSION_OUT' AND batch_id=?",
                BigDecimal.class, batchId);
        Long commandId = jdbc.queryForObject(
                "SELECT id FROM lab_asset_conversion_command WHERE batch_id=?",
                Long.class, batchId);
        assertEquals("ASSET_CONVERSION_OUT", movementType);
        assertEquals("ASSET_CONVERSION_COMMAND", sourceType);
        assertEquals(commandId, sourceId);
        assertEquals(0, balanceBefore.compareTo(new BigDecimal("10.000")));
        assertEquals(0, balanceAfter.compareTo(new BigDecimal("9.000")));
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
