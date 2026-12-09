package com.usn.labhub.user.asset;

import lombok.Getter;
import org.springframework.http.HttpStatus;

import java.util.LinkedHashMap;
import java.util.Map;

@Getter
public class AssetApiException extends RuntimeException {
    private final HttpStatus status;
    private final String reason;
    private final Map<String, Object> data;

    private AssetApiException(HttpStatus status, String reason, String message) {
        this(status, reason, message, null);
    }

    private AssetApiException(HttpStatus status, String reason, String message,
                              Map<String, Object> data) {
        super(message);
        this.status = status;
        this.reason = reason;
        this.data = data;
    }

    public static AssetApiException invalid() {
        return new AssetApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", "参数错误");
    }

    public static AssetApiException operationDenied() {
        return new AssetApiException(HttpStatus.FORBIDDEN, "ASSET_OPERATION_DENIED", "无资产维护权限");
    }

    public static AssetApiException categoryNotFound() {
        return new AssetApiException(HttpStatus.NOT_FOUND, "ASSET_CATEGORY_NOT_FOUND", "资产分类不存在或不可见");
    }

    public static AssetApiException assetNotFound() {
        return new AssetApiException(HttpStatus.NOT_FOUND, "ASSET_NOT_FOUND", "资产不存在或不可见");
    }

    public static AssetApiException categoryInvalid(String message) {
        return new AssetApiException(HttpStatus.BAD_REQUEST, "ASSET_CATEGORY_INVALID", message);
    }

    public static AssetApiException categoryDuplicate(String message) {
        return new AssetApiException(HttpStatus.CONFLICT, "ASSET_CATEGORY_INVALID", message);
    }

    public static AssetApiException categoryInUse() {
        return new AssetApiException(HttpStatus.CONFLICT, "ASSET_CATEGORY_INVALID", "分类仍被在用资产引用");
    }

    public static AssetApiException serialInvalid() {
        return new AssetApiException(HttpStatus.BAD_REQUEST, "ASSET_SERIAL_NO_INVALID", "资产序列号非法");
    }

    public static AssetApiException serialDuplicate() {
        return new AssetApiException(HttpStatus.CONFLICT, "ASSET_SERIAL_NO_DUPLICATE", "资产序列号已存在");
    }

    public static AssetApiException versionConflict(Integer version) {
        return new AssetApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT", "数据已被更新，请刷新后重试",
                Map.of("currentVersion", version));
    }

    public static AssetApiException versionConflict(Map<String, Object> versions) {
        return new AssetApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT", "数据已被更新，请刷新后重试",
                versions);
    }

    public static AssetApiException idempotencyReused() {
        return new AssetApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "幂等键已用于不同请求");
    }

    public static AssetApiException projectInvalid() {
        return new AssetApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", "关联项目不存在");
    }

    public static AssetApiException assetTransactionFailed() {
        return new AssetApiException(HttpStatus.INTERNAL_SERVER_ERROR,
                "ASSET_TRANSACTION_FAILED", "归还失败，资产状态未变化");
    }

    public static AssetApiException userInvalid() {
        return new AssetApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", "责任人不存在");
    }

    public static AssetApiException purchaseReferenceInvalid() {
        return new AssetApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER",
                "仅采购来源为 PURCHASE 时可关联采购单");
    }

    public static AssetApiException batchNotFound() {
        return new AssetApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER",
                "库存批次不存在或不可用");
    }

    public static AssetApiException inventoryReservedStockProtected() {
        return new AssetApiException(HttpStatus.CONFLICT,
                "ASSET_INVENTORY_RESERVED_STOCK_PROTECTED", "库存可用量不足或已被预占");
    }

    public static AssetApiException conversionSourceRequired() {
        return new AssetApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER",
                "来源批次无法追溯采购单，请指定资产来源");
    }

    public static AssetApiException loanNotFound() {
        return new AssetApiException(HttpStatus.NOT_FOUND, "ASSET_LOAN_NOT_FOUND", "借用记录不存在或不可见");
    }

    public static AssetApiException loanActiveExists() {
        return new AssetApiException(HttpStatus.CONFLICT, "ASSET_LOAN_ACTIVE_EXISTS",
                "该资产已存在进行中借用");
    }

    public static AssetApiException loanInvalidTransition() {
        return new AssetApiException(HttpStatus.CONFLICT, "ASSET_LOAN_INVALID_TRANSITION",
                "借用状态不允许此操作");
    }

    public static AssetApiException assetStateConflict() {
        return new AssetApiException(HttpStatus.CONFLICT, "ASSET_STATE_CONFLICT", "资产状态不允许此操作");
    }

    public static AssetApiException dueAtInvalid() {
        return new AssetApiException(HttpStatus.BAD_REQUEST, "ASSET_DUE_AT_INVALID",
                "预计归还时间必须晚于当前时间");
    }

    public static AssetApiException returnConditionRequired() {
        return new AssetApiException(HttpStatus.BAD_REQUEST, "ASSET_RETURN_CONDITION_REQUIRED",
                "损坏或缺件归还必须填写说明");
    }

    public static AssetApiException maintenanceNotFound() {
        return new AssetApiException(HttpStatus.NOT_FOUND, "ASSET_MAINTENANCE_NOT_FOUND",
                "维护记录不存在或不可见");
    }

    public static AssetApiException maintenanceActiveExists() {
        return new AssetApiException(HttpStatus.CONFLICT, "ASSET_MAINTENANCE_ACTIVE_EXISTS",
                "该资产已存在进行中维护");
    }

    public static AssetApiException maintenanceInvalidTransition() {
        return new AssetApiException(HttpStatus.CONFLICT, "ASSET_MAINTENANCE_INVALID_TRANSITION",
                "维护状态不允许此操作");
    }

    public static AssetApiException maintenanceDenied() {
        return new AssetApiException(HttpStatus.FORBIDDEN, "ASSET_MAINTENANCE_DENIED",
                "无维护处理权限");
    }

    public static AssetApiException retireDenied() {
        return new AssetApiException(HttpStatus.FORBIDDEN, "ASSET_RETIRE_DENIED",
                "无退役或遗失处理权限");
    }

    public static AssetApiException maintenanceResultRequired() {
        return new AssetApiException(HttpStatus.BAD_REQUEST, "ASSET_MAINTENANCE_RESULT_REQUIRED",
                "维护完成必须填写结果与去向");
    }

    public static AssetApiException maintenanceDispositionInvalid() {
        return new AssetApiException(HttpStatus.BAD_REQUEST, "ASSET_MAINTENANCE_DISPOSITION_INVALID",
                "维护完成去向非法");
    }

    public static AssetApiException mediaNotFound() {
        return new AssetApiException(HttpStatus.NOT_FOUND, "ASSET_MEDIA_NOT_FOUND",
                "资产图片不存在或不可见");
    }

    public static AssetApiException mediaLimitExceeded() {
        return new AssetApiException(HttpStatus.CONFLICT, "ASSET_MEDIA_LIMIT_EXCEEDED",
                "资产图库最多 5 张图片");
    }

    public static AssetApiException mediaDuplicateReady() {
        return new AssetApiException(HttpStatus.CONFLICT, "ASSET_MEDIA_DUPLICATE",
                "相同内容图片已存在");
    }

    public static AssetApiException mediaEvidenceProtected() {
        return new AssetApiException(HttpStatus.CONFLICT, "ASSET_MEDIA_EVIDENCE_PROTECTED",
                "该图片已被借还或维护证据引用，不可删除或替换");
    }

    public static AssetApiException mediaTooLarge() {
        return new AssetApiException(HttpStatus.BAD_REQUEST, "ASSET_MEDIA_TOO_LARGE",
                "图片超出大小限制");
    }

    public static AssetApiException mediaTypeUnsupported() {
        return new AssetApiException(HttpStatus.BAD_REQUEST, "ASSET_MEDIA_TYPE_UNSUPPORTED",
                "图片格式不支持");
    }

    public static AssetApiException mediaDecodeFailed() {
        return new AssetApiException(HttpStatus.BAD_REQUEST, "ASSET_MEDIA_DECODE_FAILED",
                "图片解析失败");
    }

    public static AssetApiException mediaProcessingFailed() {
        return new AssetApiException(HttpStatus.INTERNAL_SERVER_ERROR, "ASSET_MEDIA_PROCESSING_FAILED",
                "图片处理失败");
    }

    public static AssetApiException mediaStorageFailed() {
        return new AssetApiException(HttpStatus.INTERNAL_SERVER_ERROR, "ASSET_MEDIA_STORAGE_FAILED",
                "图片存储失败");
    }
}
