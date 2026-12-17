package com.usn.labhub.user.hardware;

import com.usn.labhub.user.UsnHubApplication;
import com.usn.labhub.user.domain.vo.LoginVO;
import com.usn.labhub.user.service.IAttendanceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

@SpringBootTest(
        classes = UsnHubApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:w49-hardware-api;MODE=MySQL;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.flyway.enabled=true",
                "usnhub.iot.mqtt.enabled=false",
                "usnhub.iot.operations.timeout-enabled=false",
                "usnhub.media.storage-root=target/test-media-w49"
        }
)
class HardwareProductVersionApiIntegrationTest {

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

        jdbc.update("DELETE FROM lab_media_object "
                + "WHERE owner_type IN ('HARDWARE_PRODUCT', 'HARDWARE_VERSION')");
        jdbc.update("DELETE FROM lab_project_hardware_version");
        jdbc.update("DELETE FROM lab_hardware_version");
        jdbc.update("DELETE FROM lab_hardware_product");
        jdbc.update("DELETE FROM lab_project_member WHERE project_id > 1");
        jdbc.update("DELETE FROM lab_project WHERE id > 1");
        jdbc.update("DELETE FROM sys_user_role WHERE user_id = 2 AND role_id IN (3, 4)");
        jdbc.update("INSERT IGNORE INTO sys_user_role(user_id, role_id) VALUES (2, 2)");
    }

    @Test
    void ownerCreatesProductVersionPublishesAndLinks() {
        String admin = token(login("admin", "admin123"));
        Long projectId = createProject(admin);

        Map<String, Object> product = data(post(
                "/api/projects/" + projectId + "/hardware-products", admin,
                Map.of("code", "CTRL-1", "name", "控制器", "category", "控制板", "ownerId", 1)));
        assertEquals("CTRL-1", product.get("code"));
        assertEquals("ACTIVE", product.get("status"));
        assertEquals(0L, ((Number) product.get("version")).longValue());
        assertTrue(((List<?>) product.get("images")).isEmpty());
        Long productId = ((Number) product.get("id")).longValue();

        Map<String, Object> version = data(post(
                "/api/projects/" + projectId + "/hardware-products/" + productId + "/versions",
                admin, Map.of("versionNo", "V1.0")));
        assertEquals("DRAFT", version.get("status"));
        Long versionId = ((Number) version.get("id")).longValue();

        Map<String, Object> published = data(post(
                "/api/projects/" + projectId + "/hardware-products/" + productId
                        + "/versions/" + versionId + "/publish",
                admin, Map.of()));
        assertEquals("PUBLISHED", published.get("status"));

        Map<String, Object> link = data(post(
                "/api/projects/" + projectId + "/hardware-versions",
                admin, Map.of("hardwareVersionId", versionId)));
        assertEquals(versionId.longValue(), ((Number) link.get("hardwareVersionId")).longValue());

        List<Map<String, Object>> links = list(get(
                "/api/projects/" + projectId + "/hardware-versions", admin));
        assertEquals(1, links.size());

        assertReason(post(
                "/api/projects/" + projectId + "/hardware-products", admin,
                Map.of("code", "CTRL-1", "name", "重复", "category", "控制板", "ownerId", 1)),
                HttpStatus.CONFLICT, "DUPLICATE");
        assertReason(post(
                "/api/projects/" + projectId + "/hardware-versions",
                admin, Map.of("hardwareVersionId", versionId)),
                HttpStatus.CONFLICT, "DUPLICATE");
    }

    @Test
    void memberReadsMaintainerWritesDraftButCannotPublish() {
        String admin = token(login("admin", "admin123"));
        String member = token(login("20260001", "20260001"));
        Long projectId = createProject(admin);
        Long productId = createProduct(admin, projectId, "CTRL-2");
        Long versionId = createVersion(admin, projectId, productId, "V1.0");

        jdbc.update("INSERT INTO lab_project_member(project_id, user_id, project_role, joined_at) "
                + "VALUES (?, 2, 'MEMBER', CURRENT_TIMESTAMP)", projectId);
        assertEquals(HttpStatus.OK, get(
                "/api/projects/" + projectId + "/hardware-products", member).getStatusCode());
        assertReason(post(
                "/api/projects/" + projectId + "/hardware-products", member,
                Map.of("code", "CTRL-3", "name", "无权限", "category", "控制板", "ownerId", 1)),
                HttpStatus.FORBIDDEN, "HARDWARE_OPERATION_DENIED");

        jdbc.update("UPDATE lab_project_member SET project_role = 'MAINTAINER' "
                + "WHERE project_id = ? AND user_id = 2", projectId);
        Map<String, Object> draft = data(post(
                "/api/projects/" + projectId + "/hardware-products/" + productId + "/versions",
                member, Map.of("versionNo", "V1.1")));
        assertEquals("DRAFT", draft.get("status"));
        Long draftId = ((Number) draft.get("id")).longValue();

        assertReason(post(
                "/api/projects/" + projectId + "/hardware-products/" + productId
                        + "/versions/" + draftId + "/publish",
                member, Map.of()), HttpStatus.FORBIDDEN, "HARDWARE_OPERATION_DENIED");
        assertReason(post(
                "/api/projects/" + projectId + "/hardware-products/" + productId + "/versions/"
                        + versionId + "/publish",
                member, Map.of()), HttpStatus.FORBIDDEN, "HARDWARE_OPERATION_DENIED");
    }

    @Test
    void archivedProductAndDraftVersionRejectNewWrites() {
        String admin = token(login("admin", "admin123"));
        Long projectId = createProject(admin);
        Long productId = createProduct(admin, projectId, "CTRL-4");
        Long draftVersionId = createVersion(admin, projectId, productId, "V1.0");

        assertReason(post(
                "/api/projects/" + projectId + "/hardware-versions",
                admin, Map.of("hardwareVersionId", draftVersionId)),
                HttpStatus.CONFLICT, "VERSION_UNAVAILABLE");

        Map<String, Object> archived = data(post(
                "/api/projects/" + projectId + "/hardware-products/" + productId + "/archive",
                admin, Map.of()));
        assertEquals("ARCHIVED", archived.get("status"));
        assertReason(post(
                "/api/projects/" + projectId + "/hardware-products/" + productId + "/versions",
                admin, Map.of("versionNo", "V2.0")),
                HttpStatus.CONFLICT, "IMMUTABLE");
    }

    @Test
    void teacherReadsWithoutProjectMembership() {
        String admin = token(login("admin", "admin123"));
        String student = token(login("20260001", "20260001"));
        Long projectId = createProject(admin);
        createProduct(admin, projectId, "CTRL-5");

        jdbc.update("INSERT INTO sys_user_role(user_id, role_id) VALUES (2, 3)");
        List<Map<String, Object>> products = list(get(
                "/api/projects/" + projectId + "/hardware-products", student));
        assertEquals(1, products.size());
    }

    @Test
    void productImageUploadAndDeletePromotePrimary() throws IOException {
        String admin = token(login("admin", "admin123"));
        Long projectId = createProject(admin);
        Long productId = createProduct(admin, projectId, "CTRL-IMG");

        Map<String, Object> first = data(uploadImage(
                "/api/projects/" + projectId + "/hardware-products/" + productId + "/images",
                admin, "one.png", pngBytes(1)));
        List<Map<String, Object>> firstImages = (List<Map<String, Object>>) first.get("images");
        assertEquals(1, firstImages.size());
        assertEquals("PRIMARY", firstImages.get(0).get("role"));
        Long firstMediaId = ((Number) firstImages.get(0).get("mediaId")).longValue();

        Map<String, Object> second = data(uploadImage(
                "/api/projects/" + projectId + "/hardware-products/" + productId + "/images",
                admin, "two.png", pngBytes(2)));
        List<Map<String, Object>> secondImages = (List<Map<String, Object>>) second.get("images");
        assertEquals(2, secondImages.size());
        assertEquals("PRIMARY", secondImages.get(0).get("role"));
        assertEquals("GALLERY", secondImages.get(1).get("role"));

        ResponseEntity<byte[]> content = getBytes(
                "/api/projects/" + projectId + "/hardware-products/" + productId
                        + "/images/" + firstMediaId, admin);
        assertEquals(HttpStatus.OK, content.getStatusCode());

        Map<String, Object> afterDelete = data(delete(
                "/api/projects/" + projectId + "/hardware-products/" + productId
                        + "/images/" + firstMediaId, admin));
        List<Map<String, Object>> remaining =
                (List<Map<String, Object>>) afterDelete.get("images");
        assertEquals(1, remaining.size());
        assertEquals("PRIMARY", remaining.get(0).get("role"));
    }

    @Test
    void versionAttachmentUploadDownloadAndFreezeAfterPublish() throws IOException {
        String admin = token(login("admin", "admin123"));
        Long projectId = createProject(admin);
        Long productId = createProduct(admin, projectId, "CTRL-ATT");
        Long versionId = createVersion(admin, projectId, productId, "V1.0");

        Map<String, Object> uploaded = data(uploadAttachment(
                "/api/projects/" + projectId + "/hardware-products/" + productId
                        + "/versions/" + versionId + "/attachments",
                admin, "board.pdf", "application/pdf", "PCB"));
        List<Map<String, Object>> attachments =
                (List<Map<String, Object>>) uploaded.get("attachments");
        assertEquals(1, attachments.size());
        assertEquals("PCB", attachments.get(0).get("kind"));
        Long mediaId = ((Number) attachments.get(0).get("mediaId")).longValue();

        ResponseEntity<byte[]> download = getBytes(
                "/api/projects/" + projectId + "/hardware-products/" + productId
                        + "/versions/" + versionId + "/attachments/" + mediaId, admin);
        assertEquals(HttpStatus.OK, download.getStatusCode());

        data(post("/api/projects/" + projectId + "/hardware-products/" + productId
                + "/versions/" + versionId + "/publish", admin, Map.of()));
        assertReason(delete(
                "/api/projects/" + projectId + "/hardware-products/" + productId
                        + "/versions/" + versionId + "/attachments/" + mediaId, admin),
                HttpStatus.CONFLICT, "IMMUTABLE");
        assertReason(uploadAttachment(
                "/api/projects/" + projectId + "/hardware-products/" + productId
                        + "/versions/" + versionId + "/attachments",
                admin, "new.pdf", "application/pdf", "PCB"),
                HttpStatus.CONFLICT, "IMMUTABLE");
    }

    private Long createProject(String token) {
        Map<String, Object> created = data(post("/api/projects", token,
                Map.of("code", "HW-" + System.nanoTime(), "name", "硬件项目")));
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
        return rest.exchange(path, HttpMethod.GET, authorized(token), Map.class);
    }

    private ResponseEntity<Map> post(String path, String token, Map<String, Object> body) {
        return rest.exchange(path, HttpMethod.POST, authorized(token, body), Map.class);
    }

    private ResponseEntity<Map> delete(String path, String token) {
        return rest.exchange(path, HttpMethod.DELETE, authorized(token), Map.class);
    }

    private ResponseEntity<Map> uploadImage(String path, String token,
                                            String filename, byte[] bytes) {
        return upload(path, token, filename, bytes, "image/png");
    }

    private ResponseEntity<Map> uploadAttachment(String path, String token, String filename,
                                                 String contentType, String kind) {
        return upload(path + "?kind=" + kind, token, filename,
                "fake attachment".getBytes(StandardCharsets.UTF_8), contentType);
    }

    private ResponseEntity<Map> upload(String path, String token, String filename,
                                       byte[] bytes, String contentType) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        ByteArrayResource resource = new ByteArrayResource(bytes) {
            @Override
            public String getFilename() {
                return filename;
            }
        };
        HttpHeaders fileHeaders = new HttpHeaders();
        fileHeaders.setContentType(MediaType.parseMediaType(contentType));
        body.add("file", new HttpEntity<>(resource, fileHeaders));
        return rest.exchange(path, HttpMethod.POST,
                new HttpEntity<>(body, headers), Map.class);
    }

    private ResponseEntity<byte[]> getBytes(String path, String token) {
        return rest.exchange(path, HttpMethod.GET, authorized(token), byte[].class);
    }

    private byte[] pngBytes(int seed) throws IOException {
        BufferedImage image = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(new Color(seed % 255, (seed * 3) % 255, (seed * 7) % 255));
        graphics.fillRect(0, 0, 8, 8);
        graphics.dispose();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }

    private void assertReason(ResponseEntity<Map> response, HttpStatus status, String reason) {
        assertEquals(status, response.getStatusCode());
        assertEquals(reason, response.getBody().get("reason"));
    }

    private HttpEntity<Void> authorized(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return new HttpEntity<>(headers);
    }

    private HttpEntity<Map<String, Object>> authorized(String token, Map<String, Object> body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(body, headers);
    }
}
