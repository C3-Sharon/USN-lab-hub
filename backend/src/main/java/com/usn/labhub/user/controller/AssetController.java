package com.usn.labhub.user.controller;

import com.usn.labhub.user.common.auth.RequireRoles;
import com.usn.labhub.user.common.result.Result;
import com.usn.labhub.user.domain.dto.asset.AssetCategoryCreateDTO;
import com.usn.labhub.user.domain.dto.asset.AssetCategoryStatusDTO;
import com.usn.labhub.user.domain.dto.asset.AssetCategoryUpdateDTO;
import com.usn.labhub.user.domain.dto.asset.AssetCreateDTO;
import com.usn.labhub.user.domain.dto.asset.AssetFromInventoryDTO;
import com.usn.labhub.user.domain.dto.asset.AssetMarkLostDTO;
import com.usn.labhub.user.domain.dto.asset.AssetRecoverDTO;
import com.usn.labhub.user.domain.dto.asset.AssetRetireDTO;
import com.usn.labhub.user.domain.dto.asset.AssetUpdateDTO;
import com.usn.labhub.user.domain.vo.asset.AssetCategoryVO;
import com.usn.labhub.user.domain.vo.asset.AssetPageVO;
import com.usn.labhub.user.domain.vo.asset.AssetVO;
import com.usn.labhub.user.service.AssetService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
@RequireRoles({"SYSTEM_ADMIN", "STOCK_KEEPER", "TEACHER", "MEMBER"})
public class AssetController {
    private final AssetService service;

    public AssetController(AssetService service) {
        this.service = service;
    }

    @PostMapping("/asset-categories")
    public Result<Map<String, Object>> createCategory(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AssetCategoryCreateDTO request) {
        return Result.success(service.createCategory(idempotencyKey, request));
    }

    @GetMapping("/asset-categories")
    public Result<List<AssetCategoryVO>> categories() {
        return Result.success(service.categories());
    }

    @PutMapping("/asset-categories/{id}")
    public Result<Map<String, Object>> updateCategory(
            @PathVariable Long id,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AssetCategoryUpdateDTO request) {
        return Result.success(service.updateCategory(id, idempotencyKey, request));
    }

    @PostMapping("/asset-categories/{id}/deactivate")
    public Result<Map<String, Object>> deactivateCategory(
            @PathVariable Long id,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AssetCategoryStatusDTO request) {
        return Result.success(service.deactivateCategory(id, idempotencyKey, request));
    }

    @PostMapping("/asset-categories/{id}/restore")
    public Result<Map<String, Object>> restoreCategory(
            @PathVariable Long id,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AssetCategoryStatusDTO request) {
        return Result.success(service.restoreCategory(id, idempotencyKey, request));
    }

    @PostMapping("/assets")
    public Result<Map<String, Object>> createAsset(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AssetCreateDTO request) {
        return Result.success(service.createAsset(idempotencyKey, request));
    }

    @PostMapping("/assets/from-inventory")
    public Result<Map<String, Object>> fromInventory(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AssetFromInventoryDTO request) {
        return Result.success(service.fromInventory(idempotencyKey, request));
    }

    @GetMapping("/assets")
    public Result<AssetPageVO> assets(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) Long responsibleUserId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortOrder) {
        return Result.success(service.assets(page, pageSize, categoryId, status, projectId,
                responsibleUserId, keyword, sortBy, sortOrder));
    }

    @GetMapping("/assets/{id}")
    public Result<AssetVO> asset(@PathVariable Long id) {
        return Result.success(service.asset(id));
    }

    @PutMapping("/assets/{id}")
    public Result<Map<String, Object>> updateAsset(
            @PathVariable Long id,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AssetUpdateDTO request) {
        return Result.success(service.updateAsset(id, idempotencyKey, request));
    }

    @PostMapping("/assets/{id}/retire")
    public Result<Map<String, Object>> retire(
            @PathVariable Long id,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AssetRetireDTO request) {
        return Result.success(service.retire(id, idempotencyKey, request));
    }

    @PostMapping("/assets/{id}/mark-lost")
    public Result<Map<String, Object>> markLost(
            @PathVariable Long id,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AssetMarkLostDTO request) {
        return Result.success(service.markLost(id, idempotencyKey, request));
    }

    @PostMapping("/assets/{id}/recover")
    public Result<Map<String, Object>> recover(
            @PathVariable Long id,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AssetRecoverDTO request) {
        return Result.success(service.recover(id, idempotencyKey, request));
    }
}
