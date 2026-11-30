package com.usn.labhub.user.controller;

import com.usn.labhub.user.common.auth.RequireRoles;
import com.usn.labhub.user.common.result.Result;
import com.usn.labhub.user.domain.dto.asset.AssetLoanCancelDTO;
import com.usn.labhub.user.domain.dto.asset.AssetLoanConfirmReturnDTO;
import com.usn.labhub.user.domain.dto.asset.AssetLoanCreateDTO;
import com.usn.labhub.user.domain.dto.asset.AssetLoanHandoverDTO;
import com.usn.labhub.user.domain.dto.asset.AssetLoanReturnRequestDTO;
import com.usn.labhub.user.domain.vo.asset.AssetLoanPageVO;
import com.usn.labhub.user.domain.vo.asset.AssetLoanVO;
import com.usn.labhub.user.service.AssetLoanService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.Map;

@RestController
@RequestMapping("/api/asset-loans")
@RequireRoles({"SYSTEM_ADMIN", "STOCK_KEEPER", "TEACHER", "MEMBER"})
public class AssetLoanController {
    private final AssetLoanService service;

    public AssetLoanController(AssetLoanService service) {
        this.service = service;
    }

    @PostMapping
    public Result<Map<String, Object>> createLoan(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AssetLoanCreateDTO request) {
        return Result.success(service.createLoan(idempotencyKey, request));
    }

    @GetMapping
    public Result<AssetLoanPageVO> loans(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long assetId,
            @RequestParam(required = false) Long borrowerUserId,
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) Boolean overdue,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
                    LocalDateTime dueAtFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
                    LocalDateTime dueAtTo,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortOrder) {
        return Result.success(service.loans(page, pageSize, status, assetId, borrowerUserId,
                projectId, overdue, dueAtFrom, dueAtTo, keyword, sortBy, sortOrder));
    }

    @GetMapping("/{loanId}")
    public Result<AssetLoanVO> loan(@PathVariable Long loanId) {
        return Result.success(service.loan(loanId));
    }

    @PostMapping("/{loanId}/cancel")
    public Result<Map<String, Object>> cancelLoan(
            @PathVariable Long loanId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AssetLoanCancelDTO request) {
        return Result.success(service.cancelLoan(loanId, idempotencyKey, request));
    }

    @PostMapping("/{loanId}/confirm-handover")
    public Result<Map<String, Object>> confirmHandover(
            @PathVariable Long loanId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AssetLoanHandoverDTO request) {
        return Result.success(service.confirmHandover(loanId, idempotencyKey, request));
    }

    @PostMapping("/{loanId}/request-return")
    public Result<Map<String, Object>> requestReturn(
            @PathVariable Long loanId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AssetLoanReturnRequestDTO request) {
        return Result.success(service.requestReturn(loanId, idempotencyKey, request));
    }

    @PostMapping("/{loanId}/confirm-return")
    public Result<Map<String, Object>> confirmReturn(
            @PathVariable Long loanId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AssetLoanConfirmReturnDTO request) {
        return Result.success(service.confirmReturn(loanId, idempotencyKey, request));
    }
}
