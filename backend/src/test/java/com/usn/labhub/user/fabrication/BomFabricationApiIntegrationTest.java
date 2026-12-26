package com.usn.labhub.user.fabrication;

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
import org.springframework.core.io.ByteArrayResource;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

@SpringBootTest(
        classes = UsnHubApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:w51-bom-api;MODE=MySQL;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.flyway.enabled=true",
                "usnhub.iot.mqtt.enabled=false",
                "usnhub.iot.operations.timeout-enabled=false",
                "usnhub.media.storage-root=target/test-media-w51"
        }
)
class BomFabricationApiIntegrationTest {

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

        jdbc.update("DELETE FROM lab_fabrication_serial");
        jdbc.update("DELETE FROM lab_fabrication_batch");
        jdbc.update("DELETE FROM lab_hardware_fabrication_rule");
        jdbc.update("DELETE FROM lab_fabrication_order");
        jdbc.update("DELETE FROM lab_hardware_bom_line");
        jdbc.update("DELETE FROM lab_hardware_bom");
        jdbc.update("DELETE FROM lab_project_hardware_version");
        jdbc.update("DELETE FROM lab_hardware_version");
        jdbc.update("DELETE FROM lab_hardware_product");
        jdbc.update("DELETE FROM lab_component WHERE catalog_code = 'CMP-BOM-TEST'");
        jdbc.update("DELETE FROM lab_component_manufacturer WHERE code = 'BOM_TEST_MFR'");
        jdbc.update("DELETE FROM lab_component_category WHERE code = 'BOM_TEST'");
        jdbc.update("DELETE FROM lab_project_member WHERE project_id > 1");
        jdbc.update("DELETE FROM lab_project WHERE id > 1");
        jdbc.update("DELETE FROM sys_user_role WHERE user_id = 2 AND role_id IN (3, 4)");
        jdbc.update("INSERT IGNORE INTO sys_user_role(user_id, role_id) VALUES (2, 2)");
    }

    @Test
    void ownerCreatesListsPublishesAndImmutablyLocksBom() {
        String admin = token(login("admin", "admin123"));
        Long projectId = createProject(admin);
        VersionIds ids = createPublishedVersion(admin, projectId, "CTRL-BOM-1");
        long componentId = insertComponent();

        Map<String, Object> created = data(post(boms(ids), admin,
                Map.of("bomVersion", "B1", "lines",
                        List.of(Map.of("componentId", componentId, "quantity", 2,
                                "unit", "PCS", "designators", "R1,R2")))));
        assertEquals("DRAFT", created.get("status"));
        assertEquals("B1", created.get("bomVersion"));
        assertEquals(0L, ((Number) created.get("version")).longValue());
        assertEquals(1, ((List<?>) created.get("lines")).size());
        Long bomId = ((Number) created.get("id")).longValue();

        List<Map<String, Object>> boms = list(get(boms(ids), admin));
        assertEquals(1, boms.size());
        assertEquals(bomId.longValue(), ((Number) boms.get(0).get("id")).longValue());

        Map<String, Object> detail = data(get(boms(ids) + "/" + bomId, admin));
        assertEquals("R1,R2", ((Map<String, Object>) ((List<?>) detail.get("lines")).get(0))
                .get("designators"));

        assertReason(post(boms(ids), admin,
                        Map.of("bomVersion", "B1", "lines",
                                List.of(Map.of("componentId", componentId, "quantity", 1,
                                        "unit", "PCS")))),
                HttpStatus.CONFLICT, "DUPLICATE");

        Map<String, Object> published = data(postAction(
                boms(ids) + "/" + bomId + "/publish", admin, quoted(0)));
        assertEquals("PUBLISHED", published.get("status"));
        assertEquals(1L, ((Number) published.get("version")).longValue());

        assertReason(postAction(boms(ids) + "/" + bomId + "/publish", admin, quoted(1)),
                HttpStatus.CONFLICT, "IMMUTABLE");
    }

    @Test
    void maintainerCreatesBomButCannotPublish() {
        String admin = token(login("admin", "admin123"));
        String member = token(login("20260001", "20260001"));
        Long projectId = createProject(admin);
        VersionIds ids = createPublishedVersion(admin, projectId, "CTRL-BOM-2");
        long componentId = insertComponent();
        jdbc.update("INSERT INTO lab_project_member(project_id, user_id, project_role, joined_at) "
                + "VALUES (?, 2, 'MAINTAINER', CURRENT_TIMESTAMP)", projectId);

        Map<String, Object> created = data(post(boms(ids), member,
                Map.of("bomVersion", "B1", "lines",
                        List.of(Map.of("componentId", componentId, "quantity", 1, "unit", "PCS")))));
        Long bomId = ((Number) created.get("id")).longValue();

        assertReason(postAction(boms(ids) + "/" + bomId + "/publish", member, quoted(0)),
                HttpStatus.FORBIDDEN, "FORBIDDEN");
    }

    @Test
    void memberCannotCreateBom() {
        String admin = token(login("admin", "admin123"));
        String member = token(login("20260001", "20260001"));
        Long projectId = createProject(admin);
        VersionIds ids = createPublishedVersion(admin, projectId, "CTRL-BOM-3");
        long componentId = insertComponent();
        jdbc.update("INSERT INTO lab_project_member(project_id, user_id, project_role, joined_at) "
                + "VALUES (?, 2, 'MEMBER', CURRENT_TIMESTAMP)", projectId);

        assertReason(post(boms(ids), member,
                        Map.of("bomVersion", "B1", "lines",
                                List.of(Map.of("componentId", componentId, "quantity", 1,
                                        "unit", "PCS")))),
                HttpStatus.FORBIDDEN, "FORBIDDEN");
    }

    @Test
    void lineValidationRejectsBadUnitDuplicateDesignatorsAndDuplicateComponent() {
        String admin = token(login("admin", "admin123"));
        Long projectId = createProject(admin);
        VersionIds ids = createPublishedVersion(admin, projectId, "CTRL-BOM-4");
        long componentId = insertComponent();

        assertReason(post(boms(ids), admin,
                        Map.of("bomVersion", "B1", "lines",
                                List.of(Map.of("componentId", componentId, "quantity", 1,
                                        "unit", "个")))),
                HttpStatus.BAD_REQUEST, "INVALID_PARAMETER");

        assertReason(post(boms(ids), admin,
                        Map.of("bomVersion", "B1", "lines",
                                List.of(Map.of("componentId", componentId, "quantity", 1,
                                        "unit", "PCS", "designators", "R1,r1")))),
                HttpStatus.BAD_REQUEST, "INVALID_PARAMETER");

        assertReason(post(boms(ids), admin,
                        Map.of("bomVersion", "B1", "lines",
                                List.of(
                                        Map.of("componentId", componentId, "quantity", 1, "unit", "PCS"),
                                        Map.of("componentId", componentId, "quantity", 2, "unit", "PCS")))),
                HttpStatus.BAD_REQUEST, "INVALID_PARAMETER");
    }

    @Test
    void pseudoFieldStaleVersionAndDraftVersionAreRejected() {
        String admin = token(login("admin", "admin123"));
        Long projectId = createProject(admin);
        VersionIds ids = createPublishedVersion(admin, projectId, "CTRL-BOM-5");
        long componentId = insertComponent();

        assertReason(post(boms(ids), admin,
                        Map.of("bomVersion", "B1", "status", "PUBLISHED", "lines",
                                List.of(Map.of("componentId", componentId, "quantity", 1,
                                        "unit", "PCS")))),
                HttpStatus.BAD_REQUEST, "INVALID_PARAMETER");

        Map<String, Object> created = data(post(boms(ids), admin,
                Map.of("bomVersion", "B1", "lines",
                        List.of(Map.of("componentId", componentId, "quantity", 1, "unit", "PCS")))));
        Long bomId = ((Number) created.get("id")).longValue();
        assertReason(postAction(boms(ids) + "/" + bomId + "/publish", admin, quoted(99)),
                HttpStatus.CONFLICT, "STALE_VERSION");

        Long productId = createProduct(admin, projectId, "CTRL-BOM-DRAFT");
        Long draftVersionId = createVersion(admin, projectId, productId, "V1.0");
        String draftBoms = "/api/projects/" + projectId + "/hardware-products/" + productId
                + "/versions/" + draftVersionId + "/boms";
        assertReason(post(draftBoms, admin,
                        Map.of("bomVersion", "B1", "lines",
                                List.of(Map.of("componentId", componentId, "quantity", 1,
                                        "unit", "PCS")))),
                HttpStatus.CONFLICT, "VERSION_UNAVAILABLE");
    }

    @Test
    void idempotentReplayAndKeyReuseBehaveLikeContract() {
        String admin = token(login("admin", "admin123"));
        Long projectId = createProject(admin);
        VersionIds ids = createPublishedVersion(admin, projectId, "CTRL-BOM-6");
        long componentId = insertComponent();
        String key = UUID.randomUUID().toString();
        Map<String, Object> body = Map.of("bomVersion", "B1", "lines",
                List.of(Map.of("componentId", componentId, "quantity", 1, "unit", "PCS")));

        Map<String, Object> first = data(postKeyed(boms(ids), admin, body, key));
        Long bomId = ((Number) first.get("id")).longValue();
        Map<String, Object> replay = data(postKeyed(boms(ids), admin, body, key));
        assertEquals(bomId.longValue(), ((Number) replay.get("id")).longValue());
        assertEquals(Boolean.TRUE, replay.get("idempotentReplay"));

        assertReason(postKeyed(boms(ids), admin,
                        Map.of("bomVersion", "B2", "lines",
                                List.of(Map.of("componentId", componentId, "quantity", 1,
                                        "unit", "PCS"))), key),
                HttpStatus.CONFLICT, "KEY_REUSED");
    }

    @Test
    void ownerCreatesConfirmsAndCancelsFabricationOrder() {
        String admin = token(login("admin", "admin123"));
        Long projectId = createProject(admin);
        VersionIds ids = createPublishedVersion(admin, projectId, "CTRL-ORDER-1");
        long componentId = insertComponent();
        long bomId = createAndPublishBom(admin, ids, componentId, "B1");

        Map<String, Object> created = data(post(orders(ids), admin, orderBody(
                bomId, "FO-1", "2026-01-01T00:00:00Z", "嘉立创", 10)));
        assertEquals("DRAFT", created.get("status"));
        assertEquals(0, ((Number) created.get("producedQuantity")).intValue());
        Long orderId = ((Number) created.get("id")).longValue();

        List<Map<String, Object>> orders = list(get(orders(ids), admin));
        assertEquals(1, orders.size());
        assertEquals("FO-1", orders.get(0).get("orderNo"));

        Map<String, Object> confirmed = data(postAction(
                orders(ids) + "/" + orderId + "/confirm", admin, quoted(0)));
        assertEquals("ORDERED", confirmed.get("status"));
        assertEquals(1L, ((Number) confirmed.get("version")).longValue());

        assertReason(postAction(orders(ids) + "/" + orderId + "/confirm", admin, quoted(1)),
                HttpStatus.CONFLICT, "IMMUTABLE");
        assertReason(postAction(orders(ids) + "/" + orderId + "/cancel", admin, quoted(1)),
                HttpStatus.CONFLICT, "IMMUTABLE");

        Map<String, Object> second = data(post(orders(ids), admin, orderBody(
                bomId, "FO-2", "2026-01-01T00:00:00Z", "嘉立创", 1)));
        Long secondId = ((Number) second.get("id")).longValue();
        Map<String, Object> cancelled = data(postAction(
                orders(ids) + "/" + secondId + "/cancel", admin, quoted(0)));
        assertEquals("CANCELLED", cancelled.get("status"));
    }

    @Test
    void orderRejectsUnpublishedBomFutureDateBadQuantityAndPseudoField() {
        String admin = token(login("admin", "admin123"));
        Long projectId = createProject(admin);
        VersionIds ids = createPublishedVersion(admin, projectId, "CTRL-ORDER-2");
        long componentId = insertComponent();

        long draftBomId = createDraftBom(admin, ids, componentId, "B1");
        assertReason(post(orders(ids), admin, orderBody(
                        draftBomId, "FO-1", "2026-01-01T00:00:00Z", "嘉立创", 10)),
                HttpStatus.CONFLICT, "VERSION_UNAVAILABLE");

        long bomId = createAndPublishBom(admin, ids, componentId, "B2");
        assertReason(post(orders(ids), admin, orderBody(
                        bomId, "FO-2", "2999-01-01T00:00:00Z", "嘉立创", 10)),
                HttpStatus.BAD_REQUEST, "INVALID_PARAMETER");
        assertReason(post(orders(ids), admin, orderBody(
                        bomId, "FO-3", "2026-01-01T00:00:00Z", "嘉立创", 0)),
                HttpStatus.BAD_REQUEST, "INVALID_PARAMETER");

        Map<String, Object> pseudo = new java.util.HashMap<>(orderBody(
                bomId, "FO-4", "2026-01-01T00:00:00Z", "嘉立创", 10));
        pseudo.put("producedQuantity", 5);
        assertReason(post(orders(ids), admin, pseudo),
                HttpStatus.BAD_REQUEST, "INVALID_PARAMETER");
    }

    @Test
    void orderAcceptOnlyReadyAttachmentsFromSameVersion() {
        String admin = token(login("admin", "admin123"));
        Long projectId = createProject(admin);
        VersionIds ids = createPublishedVersion(admin, projectId, "CTRL-ORDER-3");
        long componentId = insertComponent();
        long bomId = createAndPublishBom(admin, ids, componentId, "B1");

        assertReason(post(orders(ids), admin, orderBody(
                        bomId, "FO-1", "2026-01-01T00:00:00Z", "嘉立创", 1,
                        List.of(999999L))),
                HttpStatus.BAD_REQUEST, "INVALID_PARAMETER");

        Map<String, Object> noAttachments = data(post(orders(ids), admin, orderBody(
                bomId, "FO-2", "2026-01-01T00:00:00Z", "嘉立创", 1)));
        assertEquals(List.of(), noAttachments.get("attachmentIds"));
    }

    @Test
    void gerberUploadIsValidatedAndReadyAttachmentLinksToOrder() {
        String admin = token(login("admin", "admin123"));
        Long projectId = createProject(admin);
        VersionIds ids = createDraftVersion(admin, projectId, "CTRL-GERBER-1");
        long componentId = insertComponent();

        String attachmentPath = "/api/projects/" + ids.projectId() + "/hardware-products/"
                + ids.productId() + "/versions/" + ids.versionId() + "/attachments";
        ResponseEntity<Map> uploaded = uploadAttachment(attachmentPath, admin, "board.gbr",
                "GERBER", "G04 comment*\nM30*".getBytes(StandardCharsets.US_ASCII), quoted(0));
        Map<String, Object> version = data(uploaded);
        List<Map<String, Object>> attachments =
                (List<Map<String, Object>>) version.get("attachments");
        assertEquals(1, attachments.size());
        Long mediaId = ((Number) attachments.get(0).get("mediaId")).longValue();

        assertReason(uploadAttachment(attachmentPath, admin, "board.txt",
                        "GERBER", "G04 comment*\nM30*".getBytes(StandardCharsets.US_ASCII),
                        quoted(1)),
                HttpStatus.UNSUPPORTED_MEDIA_TYPE, "MEDIA_TYPE_UNSUPPORTED");
        assertReason(uploadAttachment(attachmentPath, admin, "board.gbr",
                        "GERBER", "G04 missing end marker".getBytes(StandardCharsets.US_ASCII),
                        quoted(1)),
                HttpStatus.UNSUPPORTED_MEDIA_TYPE, "MEDIA_TYPE_UNSUPPORTED");

        data(postAction("/api/projects/" + ids.projectId() + "/hardware-products/"
                + ids.productId() + "/versions/" + ids.versionId() + "/publish",
                admin, quoted(1)));
        data(post("/api/projects/" + ids.projectId() + "/hardware-versions", admin,
                Map.of("hardwareVersionId", ids.versionId())));
        long bomId = createAndPublishBom(admin, ids, componentId, "B1");

        Map<String, Object> created = data(post(orders(ids), admin, orderBody(
                bomId, "FO-1", "2026-01-01T00:00:00Z", "嘉立创", 1, List.of(mediaId))));
        List<?> createdAttachments = (List<?>) created.get("attachmentIds");
        assertEquals(1, createdAttachments.size());
        assertEquals(mediaId.longValue(),
                ((Number) createdAttachments.get(0)).longValue());
    }

    @Test
    void ruleCreationUpdateAndRangeBatchCompleteOrder() {
        String admin = token(login("admin", "admin123"));
        Long projectId = createProject(admin);
        VersionIds ids = createPublishedVersion(admin, projectId, "CTRL-RULE-1");
        long componentId = insertComponent();
        Long orderId = createOrderedOrder(admin, ids, componentId, 2);

        Map<String, Object> createdRule = data(putRule(rule(ids), admin,
                ruleBody("SN-", 4, "RANGE"), "*", null));
        assertEquals(0L, ((Number) createdRule.get("version")).longValue());
        assertEquals(Boolean.FALSE, createdRule.get("locked"));

        Map<String, Object> updatedRule = data(putRule(rule(ids), admin,
                ruleBody("SN-", 4, "RANGE"), null, quoted(0)));
        assertEquals(1L, ((Number) updatedRule.get("version")).longValue());

        Map<String, Object> batch = data(post(batches(ids, orderId), admin,
                rangeBatchBody("P1", 2, 8, 1)));
        assertEquals("RECORDED", batch.get("status"));
        assertEquals(8, ((Number) batch.get("start")).intValue());
        assertEquals(List.of("SN-0008", "SN-0009"), batch.get("serials"));

        Map<String, Object> order = data(get(orders(ids) + "/" + orderId, admin));
        assertEquals("COMPLETED", order.get("status"));
        assertEquals(2, ((Number) order.get("producedQuantity")).intValue());

        List<Map<String, Object>> batches = list(get(batches(ids, orderId), admin));
        assertEquals(1, batches.size());
        assertEquals("SN-0008", ((List<?>) batches.get(0).get("serials")).get(0));

        assertReason(putRule(rule(ids), admin, ruleBody("SN-", 5, "RANGE"),
                        null, quoted(2)),
                HttpStatus.CONFLICT, "IMMUTABLE");
    }

    @Test
    void listBatchPreservesOrderAndStaleRuleVersionIsRejected() {
        String admin = token(login("admin", "admin123"));
        Long projectId = createProject(admin);
        VersionIds ids = createPublishedVersion(admin, projectId, "CTRL-RULE-2");
        long componentId = insertComponent();
        Long orderId = createOrderedOrder(admin, ids, componentId, 2);

        data(putRule(rule(ids), admin, ruleBody("SN-", 4, "LIST"), "*", null));
        data(putRule(rule(ids), admin, ruleBody("SN-", 4, "LIST"), null, quoted(0)));

        assertReason(post(batches(ids, orderId), admin,
                        listBatchBody("P1", 2, List.of(12, 8), 0)),
                HttpStatus.CONFLICT, "STALE_VERSION");

        Map<String, Object> batch = data(post(batches(ids, orderId), admin,
                listBatchBody("P2", 2, List.of(12, 8), 1)));
        assertEquals(List.of(12, 8), batch.get("numbers"));
        assertEquals(List.of("SN-0012", "SN-0008"), batch.get("serials"));
    }

    @Test
    void serialConflictRollsBackWholeBatch() {
        String admin = token(login("admin", "admin123"));
        long componentId = insertComponent();

        VersionIds first = createPublishedVersion(admin, createProject(admin), "CTRL-SERIAL-A");
        Long firstOrder = createOrderedOrder(admin, first, componentId, 1);
        data(putRule(rule(first), admin, ruleBody("SN-", 4, "RANGE"), "*", null));
        data(post(batches(first, firstOrder), admin, rangeBatchBody("P1", 1, 8, 0)));

        VersionIds second = createPublishedVersion(admin, createProject(admin), "CTRL-SERIAL-B");
        Long secondOrder = createOrderedOrder(admin, second, componentId, 1);
        data(putRule(rule(second), admin, ruleBody("SN-", 4, "RANGE"), "*", null));

        assertReason(post(batches(second, secondOrder), admin,
                        rangeBatchBody("P2", 1, 8, 0)),
                HttpStatus.CONFLICT, "SERIAL_CONFLICT");

        Map<String, Object> order = data(get(orders(second) + "/" + secondOrder, admin));
        assertEquals("ORDERED", order.get("status"));
        assertEquals(0, ((Number) order.get("producedQuantity")).intValue());
        assertTrue(list(get(batches(second, secondOrder), admin)).isEmpty());
    }

    @Test
    void concurrentRangeAllocationHasExactlyOneWinner() throws Exception {
        String admin = token(login("admin", "admin123"));
        Long projectId = createProject(admin);
        VersionIds ids = createPublishedVersion(admin, projectId, "CTRL-RULE-3");
        long componentId = insertComponent();
        Long orderId = createOrderedOrder(admin, ids, componentId, 2);
        data(putRule(rule(ids), admin, ruleBody("SN-", 4, "RANGE"), "*", null));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        Future<ResponseEntity<Map>> one = pool.submit(() -> concurrentBatch(
                admin, ids, orderId, "C1", ready, start));
        Future<ResponseEntity<Map>> two = pool.submit(() -> concurrentBatch(
                admin, ids, orderId, "C2", ready, start));
        assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();

        int success = 0;
        int conflict = 0;
        for (ResponseEntity<Map> response : List.of(one.get(10, TimeUnit.SECONDS),
                two.get(10, TimeUnit.SECONDS))) {
            if (response.getStatusCode().is2xxSuccessful()) {
                success++;
            } else if (response.getStatusCode() == HttpStatus.CONFLICT) {
                conflict++;
            }
        }
        pool.shutdownNow();
        assertEquals(1, success);
        assertEquals(1, conflict);

        assertEquals(1, list(get(batches(ids, orderId), admin)).size());
        Map<String, Object> order = data(get(orders(ids) + "/" + orderId, admin));
        assertEquals("ORDERED", order.get("status"));
        assertEquals(1, ((Number) order.get("producedQuantity")).intValue());
    }

    private Long createProject(String token) {
        Map<String, Object> created = data(post("/api/projects", token,
                Map.of("code", "BOM-" + System.nanoTime(), "name", "BOM 项目")));
        return ((Number) created.get("id")).longValue();
    }

    private Long createProduct(String token, Long projectId, String code) {
        Map<String, Object> product = data(post(
                "/api/projects/" + projectId + "/hardware-products", token,
                Map.of("code", code, "name", "控制器", "category", "控制板", "ownerId", 1)));
        return ((Number) product.get("id")).longValue();
    }

    private Long createVersion(String token, Long projectId, Long productId, String versionNo) {
        Map<String, Object> version = data(post(
                "/api/projects/" + projectId + "/hardware-products/" + productId + "/versions",
                token, Map.of("versionNo", versionNo)));
        return ((Number) version.get("id")).longValue();
    }

    private VersionIds createPublishedVersion(String token, Long projectId, String productCode) {
        Long productId = createProduct(token, projectId, productCode);
        Long versionId = createVersion(token, projectId, productId, "V1.0");
        data(postAction("/api/projects/" + projectId + "/hardware-products/" + productId
                + "/versions/" + versionId + "/publish", token, quoted(0)));
        data(post("/api/projects/" + projectId + "/hardware-versions", token,
                Map.of("hardwareVersionId", versionId)));
        return new VersionIds(projectId, productId, versionId);
    }

    private String boms(VersionIds ids) {
        return "/api/projects/" + ids.projectId() + "/hardware-products/" + ids.productId()
                + "/versions/" + ids.versionId() + "/boms";
    }

    private String orders(VersionIds ids) {
        return "/api/projects/" + ids.projectId() + "/hardware-products/" + ids.productId()
                + "/versions/" + ids.versionId() + "/fabrication-orders";
    }

    private String rule(VersionIds ids) {
        return "/api/projects/" + ids.projectId() + "/hardware-products/" + ids.productId()
                + "/versions/" + ids.versionId() + "/serial-rule";
    }

    private String batches(VersionIds ids, Long orderId) {
        return orders(ids) + "/" + orderId + "/batches";
    }

    private VersionIds createDraftVersion(String token, Long projectId, String productCode) {
        Long productId = createProduct(token, projectId, productCode);
        Long versionId = createVersion(token, projectId, productId, "V1.0");
        return new VersionIds(projectId, productId, versionId);
    }

    private long createDraftBom(String token, VersionIds ids, long componentId,
                               String bomVersion) {
        Map<String, Object> created = data(post(boms(ids), token,
                Map.of("bomVersion", bomVersion, "lines",
                        List.of(Map.of("componentId", componentId, "quantity", 1,
                                "unit", "PCS")))));
        return ((Number) created.get("id")).longValue();
    }

    private long createAndPublishBom(String token, VersionIds ids, long componentId,
                                     String bomVersion) {
        long bomId = createDraftBom(token, ids, componentId, bomVersion);
        data(postAction(boms(ids) + "/" + bomId + "/publish", token, quoted(0)));
        return bomId;
    }

    private Map<String, Object> orderBody(long bomId, String orderNo, String fabricatedAt,
                                          String supplier, int quantity) {
        return orderBody(bomId, orderNo, fabricatedAt, supplier, quantity, null);
    }

    private Map<String, Object> orderBody(long bomId, String orderNo, String fabricatedAt,
                                          String supplier, int quantity,
                                          List<Long> attachmentIds) {
        if (attachmentIds == null) {
            return Map.of("bomId", bomId, "orderNo", orderNo, "fabricatedAt", fabricatedAt,
                    "supplier", supplier, "quantity", quantity);
        }
        return Map.of("bomId", bomId, "orderNo", orderNo, "fabricatedAt", fabricatedAt,
                "supplier", supplier, "quantity", quantity, "attachmentIds", attachmentIds);
    }

    private Long createOrderedOrder(String token, VersionIds ids, long componentId, int quantity) {
        long bomId = createAndPublishBom(token, ids, componentId, "B1");
        Map<String, Object> created = data(post(orders(ids), token, orderBody(
                bomId, "FO-" + System.nanoTime(), "2026-01-01T00:00:00Z", "嘉立创", quantity)));
        Long orderId = ((Number) created.get("id")).longValue();
        data(postAction(orders(ids) + "/" + orderId + "/confirm", token, quoted(0)));
        return orderId;
    }

    private Map<String, Object> ruleBody(String prefix, int digits, String mode) {
        return Map.of("prefix", prefix, "digits", digits, "mode", mode);
    }

    private Map<String, Object> rangeBatchBody(String batchNo, int quantity, int start,
                                               long ruleVersion) {
        return Map.of("batchNo", batchNo, "quantity", quantity, "start", start,
                "ruleVersion", ruleVersion);
    }

    private Map<String, Object> listBatchBody(String batchNo, int quantity,
                                              List<Integer> numbers, long ruleVersion) {
        return Map.of("batchNo", batchNo, "quantity", quantity, "numbers", numbers,
                "ruleVersion", ruleVersion);
    }

    private ResponseEntity<Map> putRule(String path, String token, Map<String, Object> body,
                                        String ifNoneMatch, String ifMatch) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", idem());
        if (ifNoneMatch != null) {
            headers.set("If-None-Match", ifNoneMatch);
        }
        if (ifMatch != null) {
            headers.set("If-Match", ifMatch);
        }
        return rest.exchange(path, HttpMethod.PUT, new HttpEntity<>(body, headers), Map.class);
    }

    private ResponseEntity<Map> concurrentBatch(String token, VersionIds ids, Long orderId,
                                                String batchNo, CountDownLatch ready,
                                                CountDownLatch start) throws Exception {
        ready.countDown();
        if (!start.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("concurrent start timeout");
        }
        return post(batches(ids, orderId), token, rangeBatchBody(batchNo, 1, 8, 0));
    }

    private ResponseEntity<Map> uploadAttachment(String path, String token, String filename,
                                                 String kind, byte[] bytes, String ifMatch) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        headers.set("Idempotency-Key", idem());
        if (ifMatch != null) {
            headers.set("If-Match", ifMatch);
        }
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", new ByteArrayResource(bytes) {
            @Override
            public String getFilename() {
                return filename;
            }
        });
        body.add("kind", kind);
        return rest.exchange(path, HttpMethod.POST, new HttpEntity<>(body, headers), Map.class);
    }

    private long insertComponent() {
        jdbc.update("""
                INSERT INTO lab_component_category(
                    code, name, normalized_name, parent_scope_id, level, path, created_by, updated_by
                ) VALUES ('BOM_TEST', 'BOM Test', 'BOM TEST', 0, 1, '/BOM_TEST/', 1, 1)
                """);
        long categoryId = jdbc.queryForObject(
                "SELECT id FROM lab_component_category WHERE code='BOM_TEST'", Long.class);
        jdbc.update("""
                INSERT INTO lab_component_manufacturer(
                    code, name, normalized_name, created_by, updated_by
                ) VALUES ('BOM_TEST_MFR', 'BOM Manufacturer', 'BOM MANUFACTURER', 1, 1)
                """);
        long manufacturerId = jdbc.queryForObject(
                "SELECT id FROM lab_component_manufacturer WHERE code='BOM_TEST_MFR'", Long.class);
        jdbc.update("""
                INSERT INTO lab_component(
                    catalog_code, name, manufacturer_id, mpn, normalized_mpn,
                    category_id, package_type, base_unit, status, created_by, updated_by
                ) VALUES ('CMP-BOM-TEST', 'BOM Component', ?, 'BOM-001', 'BOM-001',
                          ?, 'SMD', 'PCS', 'ACTIVE', 1, 1)
                """, manufacturerId, categoryId);
        return jdbc.queryForObject(
                "SELECT id FROM lab_component WHERE catalog_code='CMP-BOM-TEST'", Long.class);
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

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> list(ResponseEntity<Map> response) {
        assertTrue(response.getStatusCode().is2xxSuccessful(), response.getStatusCode().toString());
        return (List<Map<String, Object>>) response.getBody().get("data");
    }

    private ResponseEntity<Map> get(String path, String token) {
        return exchange(path, HttpMethod.GET, token, null, null, null);
    }

    private ResponseEntity<Map> post(String path, String token, Map<String, Object> body) {
        return exchange(path, HttpMethod.POST, token, body, idem(), null);
    }

    private ResponseEntity<Map> postKeyed(String path, String token,
                                          Map<String, Object> body, String key) {
        return exchange(path, HttpMethod.POST, token, body, key, null);
    }

    private ResponseEntity<Map> postAction(String path, String token, String ifMatch) {
        return exchange(path, HttpMethod.POST, token, null, idem(), ifMatch);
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

    private record VersionIds(Long projectId, Long productId, Long versionId) {
    }
}
