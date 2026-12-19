package com.usn.labhub.user.inventory;

import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public class StocktakeApiException extends RuntimeException {
    private final HttpStatus status;
    private final String reason;

    private StocktakeApiException(HttpStatus status, String reason, String message) {
        super(message);
        this.status = status;
        this.reason = reason;
    }

    public static StocktakeApiException invalidParameter(String message) {
        return new StocktakeApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", message);
    }

    public static StocktakeApiException operationDenied() {
        return new StocktakeApiException(HttpStatus.FORBIDDEN, "STOCKTAKE_OPERATION_DENIED",
                "无盘点操作权限");
    }

    public static StocktakeApiException selfReview() {
        return new StocktakeApiException(HttpStatus.FORBIDDEN, "STOCKTAKE_SELF_REVIEW",
                "禁止自审代签");
    }

    public static StocktakeApiException notFound() {
        return new StocktakeApiException(HttpStatus.NOT_FOUND, "STOCKTAKE_NOT_FOUND",
                "盘点单不存在或不可见");
    }

    public static StocktakeApiException batchNotFound() {
        return new StocktakeApiException(HttpStatus.NOT_FOUND, "INVENTORY_BATCH_NOT_FOUND",
                "库存批次不存在或不可见");
    }

    public static StocktakeApiException idempotencyKeyReused() {
        return new StocktakeApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED",
                "幂等键已用于不同请求");
    }

    public static StocktakeApiException versionConflict() {
        return new StocktakeApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT",
                "数据已被更新，请刷新后重试");
    }

    public static StocktakeApiException stateConflict() {
        return new StocktakeApiException(HttpStatus.CONFLICT, "STOCKTAKE_STATE_CONFLICT",
                "当前状态不允许此操作");
    }

    public static StocktakeApiException insufficientStock() {
        return new StocktakeApiException(HttpStatus.CONFLICT, "INVENTORY_INSUFFICIENT_STOCK",
                "实盘低于批次预占");
    }

    public static StocktakeApiException bookChanged() {
        return new StocktakeApiException(HttpStatus.CONFLICT, "STOCKTAKE_BOOK_CHANGED",
                "账面已变化，请驳回重盘");
    }

    public static StocktakeApiException concurrentConflict() {
        return new StocktakeApiException(HttpStatus.CONFLICT, "INVENTORY_CONCURRENT_CONFLICT",
                "并发更新冲突");
    }

    public static StocktakeApiException transactionFailed() {
        return new StocktakeApiException(HttpStatus.INTERNAL_SERVER_ERROR,
                "STOCKTAKE_TRANSACTION_FAILED", "盘点事务异常");
    }
}
