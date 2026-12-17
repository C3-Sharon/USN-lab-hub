package com.usn.labhub.user.experiment;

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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

@SpringBootTest(
        classes = UsnHubApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:w49-hardware-binding;MODE=MySQL;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.flyway.enabled=true",
                "usnhub.iot.mqtt.enabled=false",
                "usnhub.iot.operations.timeout-enabled=false"
        }
)
class HardwareVersionExperimentBindingIntegrationTest {

    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private JdbcTemplate jdbc;
    @MockBean
    private IAttendanceService attendanceService;

    private Long projectId;
    private Long otherProjectId;
    private Long projectTemplateVersionId;
    private Long systemTemplateVersionId;
    private Long learningUnitId;
    private Long publishedVersionId;
    private Long deprecatedVersionId;
    private Long draftVersionId;
    private Long otherProjectVersionId;

    @BeforeEach
    void setUp() {
        LoginVO.AttendanceInfo attendance = new LoginVO.AttendanceInfo();
        attendance.setTodayStatus(0);
        attendance.setTodayRecords(List.of());
        attendance.setWeekHours(0.0);
        attendance.setSemesterHours(0.0);
        when(attendanceService.getOverview(anyLong())).thenReturn(attendance);

        jdbc.update("DELETE FROM lab_experiment_audit_log");
        jdbc.update("DELETE FROM lab_request_idempotency");
        jdbc.update("DELETE FROM lab_experiment_feedback");
        jdbc.update("DELETE FROM lab_experiment_revision");
        jdbc.update("DELETE FROM lab_experiment_record");
        jdbc.update("UPDATE lab_learning_unit SET template_id=NULL, template_version_id=NULL");
        jdbc.update("DELETE FROM lab_experiment_template_version");
        jdbc.update("DELETE FROM lab_experiment_template");
        jdbc.update("DELETE FROM lab_project_hardware_version");
        jdbc.update("DELETE FROM lab_hardware_version");
        jdbc.update("DELETE FROM lab_hardware_product");
        jdbc.update("DELETE FROM lab_project_member WHERE project_id IN "
                + "(SELECT id FROM lab_project WHERE project_code LIKE 'W49-BIND%')");
        jdbc.update("DELETE FROM lab_project WHERE project_code LIKE 'W49-BIND%'");

        jdbc.update("""
                INSERT INTO lab_project(project_code, project_name, owner_id, status, public_visible, category)
                VALUES ('W49-BIND-P', '硬件绑定项目', 1, 'PREPARING', 0, 'hardware_project')
                """);
        projectId = jdbc.queryForObject(
                "SELECT id FROM lab_project WHERE project_code='W49-BIND-P'", Long.class);
        jdbc.update("INSERT INTO lab_project_member(project_id, user_id, project_role, joined_at) "
                + "VALUES (?, 2, 'OWNER', CURRENT_TIMESTAMP)", projectId);

        jdbc.update("""
                INSERT INTO lab_project(project_code, project_name, owner_id, status, public_visible, category)
                VALUES ('W49-BIND-OTHER', '其他硬件项目', 1, 'PREPARING', 0, 'hardware_project')
                """);
        otherProjectId = jdbc.queryForObject(
                "SELECT id FROM lab_project WHERE project_code='W49-BIND-OTHER'", Long.class);

        Long projectTemplateId = seedTemplate("W49 bind project template", "PROJECT", projectId);
        Long systemTemplateId = seedTemplate("W49 bind system template", "SYSTEM", null);
        projectTemplateVersionId = seedPublishedVersion(projectTemplateId, """
                {"schemaVersion":"1.0","type":"object","properties":{
                  "voltage":{"type":"number","title":"电压","unit":"V","displayOrder":1,
                             "minimum":0,"maximum":24,"widget":"input-number"}
                },"required":["voltage"]}
                """);
        systemTemplateVersionId = seedPublishedVersion(systemTemplateId,
                "{\"schemaVersion\":\"1.0\",\"type\":\"object\",\"properties\":{}}");
        learningUnitId = jdbc.queryForObject("SELECT MIN(id) FROM lab_learning_unit", Long.class);
        jdbc.update("UPDATE lab_learning_unit SET template_id=?, template_version_id=? WHERE id=?",
                systemTemplateId, systemTemplateVersionId, learningUnitId);

        Long productId = seedProduct(projectId, "CTRL-BIND");
        publishedVersionId = seedVersion(productId, "V1.0", "v1.0", "PUBLISHED");
        deprecatedVersionId = seedVersion(productId, "V1.1", "v1.1", "DEPRECATED");
        draftVersionId = seedVersion(productId, "V2.0", "v2.0", "DRAFT");
        Long otherProductId = seedProduct(otherProjectId, "CTRL-OTHER");
        otherProjectVersionId = seedVersion(otherProductId, "V1.0", "v1.0", "PUBLISHED");
    }

    @Test
    @SuppressWarnings("unchecked")
    void bindsPublishedVersionKeepsBindingOnOmitAndUnbindsWithExplicitNull() {
        String member = token(login("20260001", "20260001"));

        Map<String, Object> body = projectBody();
        body.put("hardwareVersionId", publishedVersionId);
        Map<String, Object> record = data(post("/api/experiment-records", member, "bind-1", body));
        Long recordId = number(record.get("id"));
        Map<String, Object> revision = (Map<String, Object>) record.get("currentRevision");
        Long revisionId = number(revision.get("id"));
        Map<String, Object> bound = data(get("/api/experiment-records/" + recordId
                + "/revisions/" + revisionId, member));
        assertEquals(publishedVersionId, number(bound.get("hardwareVersionId")));
        assertNull(bound.get("hardwareVersionRef"));

        Map<String, Object> detail = data(get("/api/experiment-records/" + recordId, member));
        Map<String, Object> detailRevision = (Map<String, Object>) detail.get("currentRevision");
        assertEquals(publishedVersionId, number(detailRevision.get("hardwareVersionId")));

        Map<String, Object> update = revisionBody(5.1, 1, 1);
        Map<String, Object> saved = data(put("/api/experiment-records/" + recordId
                + "/revisions/" + revisionId, member, update));
        Map<String, Object> kept = data(get("/api/experiment-records/" + recordId
                + "/revisions/" + revisionId, member));
        assertEquals(publishedVersionId, number(kept.get("hardwareVersionId")));
        assertEquals(2, saved.get("recordVersion"));

        Map<String, Object> unbind = revisionBody(5.2, 2, 2);
        unbind.put("hardwareVersionId", null);
        data(put("/api/experiment-records/" + recordId + "/revisions/" + revisionId, member, unbind));
        Map<String, Object> unbound = data(get("/api/experiment-records/" + recordId
                + "/revisions/" + revisionId, member));
        assertNull(unbound.get("hardwareVersionId"));
    }

    @Test
    void rejectsDeprecatedDraftCrossProjectAndLearningOnlyBinding() {
        String member = token(login("20260001", "20260001"));

        assertReason(post("/api/experiment-records", member, "bind-dep",
                withVersion(projectBody(), deprecatedVersionId)),
                HttpStatus.CONFLICT, "VERSION_UNAVAILABLE");
        assertReason(post("/api/experiment-records", member, "bind-draft",
                withVersion(projectBody(), draftVersionId)),
                HttpStatus.CONFLICT, "VERSION_UNAVAILABLE");
        assertReason(post("/api/experiment-records", member, "bind-other",
                withVersion(projectBody(), otherProjectVersionId)),
                HttpStatus.CONFLICT, "VERSION_UNAVAILABLE");

        Map<String, Object> learningBody = learningBody();
        learningBody.put("hardwareVersionId", publishedVersionId);
        assertReason(post("/api/experiment-records", member, "bind-learning", learningBody),
                HttpStatus.BAD_REQUEST, "INVALID_PARAMETER");
    }

    @Test
    void rejectsIdTogetherWithChangedLegacyText() {
        String member = token(login("20260001", "20260001"));

        Map<String, Object> create = projectBody();
        create.put("hardwareVersionId", publishedVersionId);
        create.put("hardwareVersionRef", "V1.0");
        assertReason(post("/api/experiment-records", member, "bind-text", create),
                HttpStatus.BAD_REQUEST, "INVALID_PARAMETER");

        Map<String, Object> record = data(post("/api/experiment-records", member, "bind-text-2",
                withVersion(projectBody(), publishedVersionId)));
        Long recordId = number(record.get("id"));
        Long revisionId = number(((Map<?, ?>) record.get("currentRevision")).get("id"));
        Map<String, Object> update = revisionBody(5.1, 1, 1);
        update.put("hardwareVersionId", publishedVersionId);
        update.put("hardwareVersionRef", "changed");
        assertReason(put("/api/experiment-records/" + recordId + "/revisions/" + revisionId,
                member, update), HttpStatus.BAD_REQUEST, "INVALID_PARAMETER");
    }

    private Long seedTemplate(String title, String scope, Long projectId) {
        jdbc.update("INSERT INTO lab_experiment_template(title, scope, project_id, created_by) "
                + "VALUES (?, ?, ?, 1)", title, scope, projectId);
        return jdbc.queryForObject(
                "SELECT MAX(id) FROM lab_experiment_template WHERE title=?", Long.class, title);
    }

    private Long seedPublishedVersion(Long templateId, String schema) {
        jdbc.update("""
                INSERT INTO lab_experiment_template_version(
                    template_id, version, version_code, status, draft_slot,
                    schema_json, field_count, created_by, published_by, published_at
                ) VALUES (?, '1.0.0', 10000, 'PUBLISHED', NULL, ?, 1, 1, 1, CURRENT_TIMESTAMP)
                """, templateId, schema);
        return jdbc.queryForObject(
                "SELECT MAX(id) FROM lab_experiment_template_version WHERE template_id=?",
                Long.class, templateId);
    }

    private Long seedProduct(Long projectId, String code) {
        jdbc.update("""
                INSERT INTO lab_hardware_product(
                    project_id, code, normalized_code, name, category, owner_id, created_by, updated_by
                ) VALUES (?, ?, LOWER(?), '控制器', '控制板', 1, 1, 1)
                """, projectId, code, code);
        return jdbc.queryForObject(
                "SELECT id FROM lab_hardware_product WHERE project_id=? AND code=?",
                Long.class, projectId, code);
    }

    private Long seedVersion(Long productId, String versionNo, String normalizedNo, String status) {
        jdbc.update("""
                INSERT INTO lab_hardware_version(
                    product_id, version_no, normalized_version_no, status, created_by, updated_by
                ) VALUES (?, ?, ?, ?, 1, 1)
                """, productId, versionNo, normalizedNo, status);
        return jdbc.queryForObject(
                "SELECT id FROM lab_hardware_version WHERE product_id=? AND version_no=?",
                Long.class, productId, versionNo);
    }

    private Map<String, Object> projectBody() {
        Map<String, Object> body = new HashMap<>();
        body.put("title", "硬件版本绑定实验");
        body.put("projectId", projectId);
        body.put("templateVersionId", projectTemplateVersionId);
        body.put("contentJson", Map.of("voltage", 5.0));
        return body;
    }

    private Map<String, Object> learningBody() {
        Map<String, Object> body = new HashMap<>();
        body.put("title", "学习记录绑定实验");
        body.put("learningUnitId", learningUnitId);
        body.put("templateVersionId", systemTemplateVersionId);
        body.put("contentJson", Map.of());
        return body;
    }

    private Map<String, Object> withVersion(Map<String, Object> body, Long versionId) {
        body.put("hardwareVersionId", versionId);
        return body;
    }

    private Map<String, Object> revisionBody(double voltage, int recordVersion, int revisionVersion) {
        Map<String, Object> body = new HashMap<>();
        body.put("recordVersion", recordVersion);
        body.put("revisionVersion", revisionVersion);
        body.put("contentJson", Map.of("voltage", voltage));
        return body;
    }

    private ResponseEntity<Map> login(String memberId, String password) {
        return rest.postForEntity("/usnhub/user/login",
                Map.of("memberId", memberId, "password", password), Map.class);
    }

    @SuppressWarnings("unchecked")
    private String token(ResponseEntity<Map> response) {
        assertEquals(HttpStatus.OK, response.getStatusCode());
        return ((Map<String, Object>) response.getBody().get("data")).get("token").toString();
    }

    private ResponseEntity<Map> get(String path, String token) {
        return rest.exchange(path, HttpMethod.GET, authorized(token, null, null), Map.class);
    }

    private ResponseEntity<Map> post(String path, String token, String key, Map<String, Object> body) {
        return rest.exchange(path, HttpMethod.POST, authorized(token, key, body), Map.class);
    }

    private ResponseEntity<Map> put(String path, String token, Map<String, Object> body) {
        return rest.exchange(path, HttpMethod.PUT, authorized(token, null, body), Map.class);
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
        assertEquals(reason, response.getBody().get("reason"));
    }

    private Long number(Object value) {
        return ((Number) value).longValue();
    }
}
