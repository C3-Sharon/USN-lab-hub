package com.usn.labhub.user.controller;

import com.usn.labhub.user.common.auth.RequireRoles;
import com.usn.labhub.user.common.result.Result;
import com.usn.labhub.user.domain.dto.asset.AssetMaintenanceCancelDTO;
import com.usn.labhub.user.domain.dto.asset.AssetMaintenanceCompleteDTO;
import com.usn.labhub.user.domain.dto.asset.AssetMaintenanceCreateDTO;
import com.usn.labhub.user.domain.dto.asset.AssetMaintenanceStartDTO;
import com.usn.labhub.user.domain.vo.asset.AssetMaintenancePageVO;
import com.usn.labhub.user.domain.vo.asset.AssetMaintenanceVO;
import com.usn.labhub.user.service.AssetMaintenanceService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/asset-maintenances")
@RequireRoles({"SYSTEM_ADMIN", "STOCK_KEEPER", "TEACHER", "MEMBER"})
public class AssetMaintenanceController {
    private final AssetMaintenanceService service;

    public AssetMaintenanceController(AssetMaintenanceService service) {
        this.service = service;
    }

    @PostMapping
    public Result<Map<String, Object>> createMaintenance(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AssetMaintenanceCreateDTO request) {
        return Result.success(service.createMaintenance(idempotencyKey, request));
    }

    @GetMapping
    public Result<AssetMaintenancePageVO> maintenances(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long assetId,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortOrder) {
        return Result.success(service.maintenances(page, pageSize, status, assetId, type,
                keyword, sortBy, sortOrder));
    }

    @GetMapping("/{id}")
    public Result<AssetMaintenanceVO> maintenance(@PathVariable Long id) {
        return Result.success(service.maintenance(id));
    }

    @PostMapping("/{id}/start")
    public Result<Map<String, Object>> startMaintenance(
            @PathVariable Long id,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AssetMaintenanceStartDTO request) {
        return Result.success(service.startMaintenance(id, idempotencyKey, request));
    }

    @PostMapping("/{id}/complete")
    public Result<Map<String, Object>> completeMaintenance(
            @PathVariable Long id,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AssetMaintenanceCompleteDTO request) {
        return Result.success(service.completeMaintenance(id, idempotencyKey, request));
    }

    @PostMapping("/{id}/cancel")
    public Result<Map<String, Object>> cancelMaintenance(
            @PathVariable Long id,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AssetMaintenanceCancelDTO request) {
        return Result.success(service.cancelMaintenance(id, idempotencyKey, request));
    }
}
