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
