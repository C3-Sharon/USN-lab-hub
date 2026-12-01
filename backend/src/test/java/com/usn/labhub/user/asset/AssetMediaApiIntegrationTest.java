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
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

@SpringBootTest(
        classes = UsnHubApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=${USNHUB_TEST_MYSQL_URL:jdbc:h2:mem:w47-asset-media;MODE=MySQL;DB_CLOSE_DELAY=-1}",
                "spring.datasource.username=${USNHUB_TEST_MYSQL_USERNAME:sa}",
                "spring.datasource.password=${USNHUB_TEST_MYSQL_PASSWORD:}",
                "spring.flyway.enabled=true",
                "usnhub.iot.mqtt.enabled=false",
                "usnhub.iot.operations.timeout-enabled=false",
                "usnhub.inventory.issue.expiry-delay-ms=3600000"
        }
)
class AssetMediaApiIntegrationTest {
    private static final Path MEDIA_ROOT = Path.of(System.getenv().getOrDefault(
            "USNHUB_TEST_MEDIA_ROOT", Path.of("target", "test-media-asset").toString())).toAbsolutePath();

    @DynamicPropertySource
    static void mediaProperties(DynamicPropertyRegistry registry) {
        registry.add("usnhub.media.storage-root", () -> MEDIA_ROOT.toString());
    }

    @Autowired private TestRestTemplate rest;
    @Autowired private JdbcTemplate jdbc;
    @MockBean private IAttendanceService attendanceService;

    private long categoryId;
    private long assetId;

    @BeforeEach
    void setUp() throws Exception {
        LoginVO.AttendanceInfo attendance = new LoginVO.AttendanceInfo();
        attendance.setTodayRecords(List.of());
        when(attendanceService.getOverview(anyLong())).thenReturn(attendance);

        jdbc.update("DELETE FROM lab_asset_audit");
        jdbc.update("DELETE FROM lab_asset_loan_media");
        jdbc.update("DELETE FROM lab_asset_maintenance_media");
        jdbc.update("DELETE FROM lab_asset_maintenance");
        jdbc.update("DELETE FROM lab_asset_loan");
        jdbc.update("DELETE FROM lab_asset");
        jdbc.update("DELETE FROM lab_asset_category");
        jdbc.update("DELETE FROM lab_media_object");
        jdbc.update("DELETE FROM lab_request_idempotency");
        jdbc.update("DELETE FROM lab_project_member WHERE user_id=2");
        clearMediaFiles();

        String admin = token(login("admin", "admin123"));
        categoryId = createCategory(admin, "MEDIA", "媒体测试");
        assetId = ((Number) data(post("/api/assets", admin, "asset-media-seed",
                assetBody(categoryId, "SN-MEDIA-001", 88.00, null))).get("id")).longValue();
    }

    @Test
    @SuppressWarnings("unchecked")
    void uploadsReplaysDeduplicatesAndDeniesMember() throws Exception {
        String admin = token(login("admin", "admin123"));
        byte[] image = imageBytes(1);

        Map<String, Object> first = data(upload(admin, "upload-1", image, "first.png", 1, 10));
        Map<String, Object> media = (Map<String, Object>) first.get("media");
        Long mediaId = number(media.get("mediaId"));
        assertEquals(mediaId, number(first.get("primaryMediaId")));
        assertEquals("PRIMARY", media.get("role"));
        assertEquals(2, integer(first.get("assetVersion")));
        assertFileCounts(1);

        Map<String, Object> replay = data(upload(admin, "upload-1", image, "first.png", 1, 10));
        assertEquals(Boolean.TRUE, replay.get("idempotentReplay"));
        assertEquals(mediaId, number(((Map<String, Object>) replay.get("media")).get("mediaId")));
        assertFileCounts(1);

        Map<String, Object> duplicate = data(upload(admin, "upload-dup", image, "dup.png", 2, 20));
        assertEquals(mediaId, number(((Map<String, Object>) duplicate.get("media")).get("mediaId")));
        assertEquals(1, readyCount());
        assertFileCounts(1);

        String member = token(login("20260001", "20260001"));
        ResponseEntity<Map> denied = upload(member, "member-upload", imageBytes(2), "denied.png", 2, 20);
        assertEquals(HttpStatus.FORBIDDEN, denied.getStatusCode());
        assertEquals("ASSET_OPERATION_DENIED", denied.getBody().get("reason"));
        assertFileCounts(1);
    }

    @Test
    @SuppressWarnings("unchecked")
    void switchesPrimaryReordersAndDeletesToPlaceholder() throws Exception {
        String admin = token(login("admin", "admin123"));
        Long first = number(((Map<String, Object>) data(upload(admin, "order-1", imageBytes(201),
                "1.png", 1, 30)).get("media")).get("mediaId"));
        Long second = number(((Map<String, Object>) data(upload(admin, "order-2", imageBytes(202),
                "2.png", 2, 20)).get("media")).get("mediaId"));
        Long third = number(((Map<String, Object>) data(upload(admin, "order-3", imageBytes(203),
                "3.png", 3, 10)).get("media")).get("mediaId"));

        Map<String, Object> primary = data(putJson("/api/assets/" + assetId + "/images/"
                + second + "/primary", admin, Map.of("assetVersion", 4, "mediaVersion", 1)));
        assertEquals(second, number(primary.get("primaryMediaId")));
        assertEquals(5, integer(primary.get("assetVersion")));
        Map<Long, Map<String, Object>> byId = index((List<Map<String, Object>>) primary.get("images"));
        assertEquals("GALLERY", byId.get(first).get("role"));
        assertEquals("PRIMARY", byId.get(second).get("role"));

        Map<String, Object> ordered = data(putJson("/api/assets/" + assetId + "/images/order", admin,
                Map.of("assetVersion", 5, "items", List.of(
                        Map.of("mediaId", third, "mediaVersion", 1, "sortOrder", 30),
                        Map.of("mediaId", first, "mediaVersion", 2, "sortOrder", 20),
                        Map.of("mediaId", second, "mediaVersion", 2, "sortOrder", 10)))));
        assertEquals(6, integer(ordered.get("assetVersion")));
        assertEquals(List.of(second, first, third), ((List<Map<String, Object>>) ordered.get("images"))
                .stream().map(item -> number(item.get("mediaId"))).toList());

        Map<String, Object> firstDelete = data(deleteJson("/api/assets/" + assetId + "/images/"
                + second, admin, Map.of("assetVersion", 6, "mediaVersion", 3, "reason", "更换主图")));
        assertEquals(7, integer(firstDelete.get("assetVersion")));
        assertEquals(first, number(firstDelete.get("primaryMediaId")));

        Map<String, Object> clear = data(deleteJson("/api/assets/" + assetId + "/images/"
                + first, admin, Map.of("assetVersion", 7, "mediaVersion", 4, "reason", "清空")));
        assertEquals(8, integer(clear.get("assetVersion")));
        assertEquals(third, number(clear.get("primaryMediaId")));

        Map<String, Object> empty = data(deleteJson("/api/assets/" + assetId + "/images/"
                + third, admin, Map.of("assetVersion", 8, "mediaVersion", 3, "reason", "清空")));
        assertEquals(9, integer(empty.get("assetVersion")));
        assertEquals("PLACEHOLDER", empty.get("imageState"));
        assertNull(empty.get("primaryMediaId"));
        assertEquals(0, readyCount());
    }

    @Test
    @SuppressWarnings("unchecked")
    void readAclHidesProjectAssetUntilMemberAndContentServes() throws Exception {
        String admin = token(login("admin", "admin123"));
        String member = token(login("20260001", "20260001"));
        long projectAssetId = ((Number) data(post("/api/assets", admin, "asset-proj-media",
                assetBody(categoryId, "SN-MEDIA-PROJ", 88.00, 1L))).get("id")).longValue();
        Map<String, Object> uploaded = data(uploadTo(admin, projectAssetId, "proj-upload",
                imageBytes(301), "proj.png", 1, 10));
        Long mediaId = number(((Map<String, Object>) uploaded.get("media")).get("mediaId"));

        ResponseEntity<Map> hidden = get("/api/assets/" + projectAssetId + "/images", member);
        assertEquals(HttpStatus.NOT_FOUND, hidden.getStatusCode());
        assertEquals("ASSET_MEDIA_NOT_FOUND", hidden.getBody().get("reason"));
        assertEquals(HttpStatus.NOT_FOUND,
                getBytes("/api/media/" + mediaId + "/content", member).getStatusCode());

        jdbc.update("INSERT INTO lab_project_member(project_id,user_id,project_role) VALUES(1,2,'MEMBER')");

        List<Map<String, Object>> images = dataList(
                get("/api/assets/" + projectAssetId + "/images", member));
        assertEquals(1, images.size());

        ResponseEntity<byte[]> content = getBytes("/api/media/" + mediaId + "/content", member);
        assertEquals(HttpStatus.OK, content.getStatusCode());
        assertTrue(content.getHeaders().getContentType().isCompatibleWith(MediaType.IMAGE_PNG));
    }

    @Test
    @SuppressWarnings("unchecked")
    void evidenceMediaCannotBeDeletedOrReplaced() throws Exception {
        String admin = token(login("admin", "admin123"));
        Long mediaId = number(((Map<String, Object>) data(upload(admin, "evidence-1",
                imageBytes(401), "evidence.png", 1, 10)).get("media")).get("mediaId"));

        data(post("/api/asset-maintenances", admin, "mnt-evidence-1", Map.of(
                "assetId", assetId, "type", "INSPECTION",
                "problemDescription", "带证据巡检", "assetVersion", 2,
                "mediaIds", List.of(mediaId))));

        assertReason(deleteJson("/api/assets/" + assetId + "/images/" + mediaId, admin,
                        Map.of("assetVersion", 3, "mediaVersion", 1, "reason", "删除证据")),
                HttpStatus.CONFLICT, "ASSET_MEDIA_EVIDENCE_PROTECTED");
        assertReason(replace(admin, "evidence-replace", mediaId, imageBytes(402),
                        "new.png", 3, 1),
                HttpStatus.CONFLICT, "ASSET_MEDIA_EVIDENCE_PROTECTED");
    }

    private long createCategory(String admin, String code, String name) {
        return ((Number) data(post("/api/asset-categories", admin, "cat-" + code,
                Map.of("code", code, "name", name, "sortOrder", 10))).get("id")).longValue();
    }

    private Map<String, Object> assetBody(long categoryId, String serialNo, double price, Long projectId) {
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
        if (projectId != null) {
            body.put("projectId", projectId);
        }
        return body;
    }

    private ResponseEntity<Map> upload(String token, String key, byte[] bytes, String filename,
                                       int assetVersion, int sortOrder) {
        return uploadTo(token, assetId, key, bytes, filename, assetVersion, sortOrder);
    }

    private ResponseEntity<Map> uploadTo(String token, long targetAssetId, String key, byte[] bytes,
                                         String filename, int assetVersion, int sortOrder) {
        return multipart("/api/assets/" + targetAssetId + "/images", token, key, bytes, filename,
                Map.of("assetVersion", assetVersion, "sortOrder", sortOrder));
    }

    private ResponseEntity<Map> replace(String token, String key, Long mediaId, byte[] bytes, String filename,
                                        int assetVersion, int mediaVersion) {
        return multipart("/api/assets/" + assetId + "/images/" + mediaId + "/replacement",
                token, key, bytes, filename,
                Map.of("assetVersion", assetVersion, "mediaVersion", mediaVersion));
    }

    private ResponseEntity<Map> multipart(String path, String token, String key, byte[] bytes, String filename,
                                          Map<String, Integer> fields) {
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        ByteArrayResource resource = new ByteArrayResource(bytes) {
            @Override public String getFilename() { return filename; }
        };
        HttpHeaders fileHeaders = new HttpHeaders();
        fileHeaders.setContentType(MediaType.IMAGE_PNG);
        body.add("file", new HttpEntity<>(resource, fileHeaders));
        fields.forEach((name, value) -> body.add(name, value.toString()));
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.set("Idempotency-Key", key);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        return rest.exchange(path, HttpMethod.POST, new HttpEntity<>(body, headers), Map.class);
    }

    private ResponseEntity<Map> putJson(String path, String token, Map<String, Object> body) {
        return rest.exchange(path, HttpMethod.PUT, jsonEntity(token, body), Map.class);
    }

    private ResponseEntity<Map> deleteJson(String path, String token, Map<String, Object> body) {
        return rest.exchange(path, HttpMethod.DELETE, jsonEntity(token, body), Map.class);
    }

    private ResponseEntity<Map> get(String path, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return rest.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), Map.class);
    }

    private ResponseEntity<byte[]> getBytes(String path, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return rest.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), byte[].class);
    }

    private HttpEntity<Map<String, Object>> jsonEntity(String token, Map<String, Object> body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(body, headers);
    }

    private ResponseEntity<Map> post(String path, String token, String key, Map<String, Object> body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);
        return rest.exchange(path, HttpMethod.POST, new HttpEntity<>(body, headers), Map.class);
    }

    private Map<Long, Map<String, Object>> index(List<Map<String, Object>> images) {
        Map<Long, Map<String, Object>> indexed = new HashMap<>();
        for (Map<String, Object> image : images) indexed.put(number(image.get("mediaId")), image);
        return indexed;
    }

    private byte[] imageBytes(int seed) throws Exception {
        BufferedImage image = new BufferedImage(3, 2, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, new Color(seed % 255, (seed * 3) % 255, (seed * 7) % 255, 255).getRGB());
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, "png", output));
        return output.toByteArray();
    }

    private void clearMediaFiles() throws Exception {
        for (String directory : List.of("staging", "original", "display")) {
            Path path = MEDIA_ROOT.resolve(directory);
            Files.createDirectories(path);
            try (var files = Files.list(path)) {
                for (Path file : files.filter(Files::isRegularFile).toList()) Files.delete(file);
            }
        }
    }

    private void assertFileCounts(int expected) throws Exception {
        assertEquals(expected, fileCount(MEDIA_ROOT.resolve("original")));
        assertEquals(expected, fileCount(MEDIA_ROOT.resolve("display")));
        assertEquals(0, fileCount(MEDIA_ROOT.resolve("staging")));
    }

    private long fileCount(Path path) throws Exception {
        try (var files = Files.list(path)) { return files.filter(Files::isRegularFile).count(); }
    }

    private int readyCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM lab_media_object WHERE status='READY'", Integer.class);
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

    @SuppressWarnings("unchecked")
    private Map<String, Object> data(ResponseEntity<Map> response) {
        assertEquals(HttpStatus.OK, response.getStatusCode(), String.valueOf(response.getBody()));
        return (Map<String, Object>) response.getBody().get("data");
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> dataList(ResponseEntity<Map> response) {
        assertEquals(HttpStatus.OK, response.getStatusCode(), String.valueOf(response.getBody()));
        return (List<Map<String, Object>>) response.getBody().get("data");
    }

    private void assertReason(ResponseEntity<Map> response, HttpStatus status, String reason) {
        assertEquals(status, response.getStatusCode(), String.valueOf(response.getBody()));
        assertEquals(reason, response.getBody().get("reason"));
    }

    private Long number(Object value) { return ((Number) value).longValue(); }
    private int integer(Object value) { return ((Number) value).intValue(); }
}
