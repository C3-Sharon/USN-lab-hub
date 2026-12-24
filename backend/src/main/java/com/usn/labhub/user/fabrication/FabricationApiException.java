package com.usn.labhub.user.fabrication;

import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public class FabricationApiException extends RuntimeException {
    private final HttpStatus status;
    private final String reason;

    private FabricationApiException(HttpStatus status, String reason, String message) {
        super(message);
        this.status = status;
        this.reason = reason;
    }

    public static FabricationApiException invalidParameter(String message) {
        return new FabricationApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", message);
    }

    public static FabricationApiException forbidden() {
        return new FabricationApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "无 BOM 或打板操作权限");
    }

    public static FabricationApiException notFound() {
        return new FabricationApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "对象不存在或不可见");
    }

    public static FabricationApiException duplicate() {
        return new FabricationApiException(HttpStatus.CONFLICT, "DUPLICATE", "编号或关联已存在");
    }

    public static FabricationApiException serialConflict() {
        return new FabricationApiException(HttpStatus.CONFLICT, "SERIAL_CONFLICT", "序列号已占用");
    }

    public static FabricationApiException immutable() {
        return new FabricationApiException(HttpStatus.CONFLICT, "IMMUTABLE", "当前状态不允许此操作");
    }

    public static FabricationApiException versionUnavailable() {
        return new FabricationApiException(HttpStatus.CONFLICT, "VERSION_UNAVAILABLE",
                "版本未关联、未发布或已废弃");
    }

    public static FabricationApiException staleVersion() {
        return new FabricationApiException(HttpStatus.CONFLICT, "STALE_VERSION",
                "数据已被更新，请刷新后重试");
    }

    public static FabricationApiException keyReused() {
        return new FabricationApiException(HttpStatus.CONFLICT, "KEY_REUSED",
                "幂等键已用于不同请求");
    }

    public static FabricationApiException quantityExceeded() {
        return new FabricationApiException(HttpStatus.CONFLICT, "QUANTITY_EXCEEDED",
                "超过单据余量");
    }

    public static FabricationApiException transactionFailed() {
        return new FabricationApiException(HttpStatus.INTERNAL_SERVER_ERROR,
                "FABRICATION_TRANSACTION_FAILED", "打板批次事务异常");
    }
}
