package com.usn.labhub.user.hardware;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.usn.labhub.user.common.utils.UserContext;
import com.usn.labhub.user.domain.entity.experiment.IdempotencyRow;
import com.usn.labhub.user.mapper.HardwareMapper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

@Component
public class HardwareSupport {
    private final HardwareMapper mapper;
    private final ObjectMapper objectMapper;

    public HardwareSupport(HardwareMapper mapper, ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> idempotent(String operation, String key, Object request,
                                          Supplier<Object> action) {
        if (!StringUtils.hasText(key) || key.trim().length() < 8 || key.trim().length() > 128) {
            throw HardwareApiException.invalidParameter("Idempotency-Key 缺失或长度非法");
        }
        Long actorId = UserContext.getUserId();
        if (actorId == null) {
            throw HardwareApiException.operationDenied();
        }
        String normalizedKey = key.trim();
        String digest = digest(request);
        LocalDateTime now = LocalDateTime.now();
        if (mapper.claimIdempotency(actorId, operation, normalizedKey, digest, now) == 0) {
            IdempotencyRow existing = mapper.selectIdempotency(actorId, operation, normalizedKey);
            if (existing == null || !digest.equals(existing.getRequestDigest())) {
                throw HardwareApiException.keyReused();
            }
            if (!"COMPLETED".equals(existing.getStatus())) {
                throw HardwareApiException.keyReused();
            }
            Map<String, Object> replay = new LinkedHashMap<>(readMap(existing.getResponseJson()));
            replay.put("idempotentReplay", true);
            return replay;
        }
        Object result = action.get();
        Map<String, Object> resultMap = asMap(result);
        mapper.completeIdempotency(actorId, operation, normalizedKey, writeJson(result), now);
        return resultMap;
    }

    public Map<String, Object> asMap(Object value) {
        return objectMapper.convertValue(value, new TypeReference<>() { });
    }

    public void requireIfMatch(String header, long actualVersion) {
        if (!StringUtils.hasText(header)) {
            throw HardwareApiException.invalidParameter("缺少 If-Match 请求头");
        }
        String value = header.trim();
        if (value.length() < 2 || !value.startsWith("\"") || !value.endsWith("\"")) {
            throw HardwareApiException.invalidParameter("If-Match 格式错误");
        }
        long expected;
        try {
            expected = Long.parseLong(value.substring(1, value.length() - 1));
        } catch (NumberFormatException exception) {
            throw HardwareApiException.invalidParameter("If-Match 格式错误");
        }
        if (expected != actualVersion) {
            throw HardwareApiException.staleVersion();
        }
    }

    public String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    private String digest(Object value) {
        try {
            byte[] source = objectMapper.writeValueAsString(value).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(source));
        } catch (JsonProcessingException | NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Cannot create hardware digest", exception);
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot serialize hardware data", exception);
        }
    }

    private Map<String, Object> readMap(String value) {
        try {
            return objectMapper.readValue(value, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot read hardware data", exception);
        }
    }
}
