package com.usn.labhub.user.hardware;

import lombok.Getter;
import org.springframework.http.HttpStatus;

import java.util.LinkedHashMap;
import java.util.Map;

@Getter
public class HardwareApiException extends RuntimeException {
    private final HttpStatus status;
    private final String reason;
    private final Map<String, Object> data;

    private HardwareApiException(HttpStatus status, String reason, String message) {
        this(status, reason, message, null);
    }

    private HardwareApiException(HttpStatus status, String reason, String message,
                                 Map<String, Object> data) {
        super(message);
        this.status = status;
        this.reason = reason;
        this.data = data;
    }

    public static HardwareApiException invalidParameter(String message) {
        return new HardwareApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", message);
    }

    public static HardwareApiException operationDenied() {
        return new HardwareApiException(HttpStatus.FORBIDDEN, "HARDWARE_OPERATION_DENIED",
                "无硬件产品管理权限");
    }

    public static HardwareApiException notFound() {
        return new HardwareApiException(HttpStatus.NOT_FOUND, "HARDWARE_NOT_FOUND",
                "硬件产品或版本不存在或不可见");
    }

    public static HardwareApiException duplicate() {
        return new HardwareApiException(HttpStatus.CONFLICT, "DUPLICATE", "编号或关联已存在");
    }

    public static HardwareApiException immutable() {
        return new HardwareApiException(HttpStatus.CONFLICT, "IMMUTABLE", "当前状态不允许此操作");
    }

    public static HardwareApiException versionUnavailable() {
        return new HardwareApiException(HttpStatus.CONFLICT, "VERSION_UNAVAILABLE",
                "版本未发布或已废弃，不可关联");
    }

    public static HardwareApiException staleVersion() {
        return new HardwareApiException(HttpStatus.CONFLICT, "STALE_VERSION",
                "数据已被更新，请刷新后重试");
    }

    public static HardwareApiException keyReused() {
        return new HardwareApiException(HttpStatus.CONFLICT, "KEY_REUSED",
                "幂等键已用于不同请求");
    }

    public static HardwareApiException mediaNotFound() {
        return new HardwareApiException(HttpStatus.NOT_FOUND, "MEDIA_NOT_FOUND",
                "媒体不存在或不可见");
    }

    public static HardwareApiException mediaLimitExceeded() {
        return new HardwareApiException(HttpStatus.PAYLOAD_TOO_LARGE, "MEDIA_LIMIT_EXCEEDED",
                "媒体数量或大小超限");
    }

    public static HardwareApiException mediaTypeUnsupported() {
        return new HardwareApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "MEDIA_TYPE_UNSUPPORTED",
                "媒体类型不支持");
    }

    public static HardwareApiException mediaStorageFailed() {
        return new HardwareApiException(HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_STORAGE_FAILED",
                "媒体存储或校验失败");
    }
}
