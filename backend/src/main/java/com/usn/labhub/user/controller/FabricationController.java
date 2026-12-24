package com.usn.labhub.user.controller;

import com.usn.labhub.user.common.result.Result;
import com.usn.labhub.user.domain.dto.fabrication.BomCreateDTO;
import com.usn.labhub.user.domain.dto.fabrication.FabricationBatchCreateDTO;
import com.usn.labhub.user.domain.dto.fabrication.FabricationOrderCreateDTO;
import com.usn.labhub.user.domain.dto.fabrication.FabricationRuleUpsertDTO;
import com.usn.labhub.user.domain.vo.fabrication.FabricationBatchVO;
import com.usn.labhub.user.domain.vo.fabrication.FabricationOrderVO;
import com.usn.labhub.user.domain.vo.fabrication.HardwareBomVO;
import com.usn.labhub.user.domain.vo.fabrication.HardwareFabricationRuleVO;
import com.usn.labhub.user.service.FabricationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/projects/{projectId}/hardware-products/{productId}/versions/{versionId}")
@Tag(name = "BOM 与打板", description = "硬件版本 BOM 快照、打板单、序列化规则与裸板批次")
public class FabricationController {

    private final FabricationService service;

    public FabricationController(FabricationService service) {
        this.service = service;
    }

    @GetMapping("/boms")
    @Operation(summary = "BOM 列表")
    public Result<List<HardwareBomVO>> boms(@PathVariable Long projectId,
                                            @PathVariable Long productId,
                                            @PathVariable Long versionId) {
        return Result.success(service.listBoms(projectId, productId, versionId));
    }

    @PostMapping("/boms")
    @Operation(summary = "创建 BOM 快照")
    public ResponseEntity<Result<Map<String, Object>>> createBom(
            @PathVariable Long projectId,
            @PathVariable Long productId,
            @PathVariable Long versionId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody BomCreateDTO request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.success(service.createBom(
                        projectId, productId, versionId, request, idempotencyKey)));
    }

    @GetMapping("/boms/{bomId}")
    @Operation(summary = "BOM 详情")
    public Result<HardwareBomVO> bom(@PathVariable Long projectId,
                                     @PathVariable Long productId,
                                     @PathVariable Long versionId,
                                     @PathVariable Long bomId) {
        return Result.success(service.getBom(projectId, productId, versionId, bomId));
    }

    @PostMapping("/boms/{bomId}/publish")
    @Operation(summary = "发布 BOM")
    public Result<Map<String, Object>> publishBom(
            @PathVariable Long projectId,
            @PathVariable Long productId,
            @PathVariable Long versionId,
            @PathVariable Long bomId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        return Result.success(service.publishBom(
                projectId, productId, versionId, bomId, idempotencyKey, ifMatch));
    }

    @GetMapping("/fabrication-orders")
    @Operation(summary = "打板单列表")
    public Result<List<FabricationOrderVO>> orders(@PathVariable Long projectId,
                                                   @PathVariable Long productId,
                                                   @PathVariable Long versionId) {
        return Result.success(service.listOrders(projectId, productId, versionId));
    }

    @PostMapping("/fabrication-orders")
    @Operation(summary = "创建打板单")
    public ResponseEntity<Result<Map<String, Object>>> createOrder(
            @PathVariable Long projectId,
            @PathVariable Long productId,
            @PathVariable Long versionId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody FabricationOrderCreateDTO request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.success(service.createOrder(
                        projectId, productId, versionId, request, idempotencyKey)));
    }

    @GetMapping("/fabrication-orders/{orderId}")
    @Operation(summary = "打板单详情")
    public Result<FabricationOrderVO> order(@PathVariable Long projectId,
                                            @PathVariable Long productId,
                                            @PathVariable Long versionId,
                                            @PathVariable Long orderId) {
        return Result.success(service.getOrder(projectId, productId, versionId, orderId));
    }

    @PostMapping("/fabrication-orders/{orderId}/confirm")
    @Operation(summary = "确认打板单")
    public Result<Map<String, Object>> confirmOrder(
            @PathVariable Long projectId,
            @PathVariable Long productId,
            @PathVariable Long versionId,
            @PathVariable Long orderId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        return Result.success(service.confirmOrder(
                projectId, productId, versionId, orderId, idempotencyKey, ifMatch));
    }

    @PostMapping("/fabrication-orders/{orderId}/cancel")
    @Operation(summary = "取消打板单")
    public Result<Map<String, Object>> cancelOrder(
            @PathVariable Long projectId,
            @PathVariable Long productId,
            @PathVariable Long versionId,
            @PathVariable Long orderId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        return Result.success(service.cancelOrder(
                projectId, productId, versionId, orderId, idempotencyKey, ifMatch));
    }

    @GetMapping("/serial-rule")
    @Operation(summary = "序列化规则")
    public Result<HardwareFabricationRuleVO> rule(@PathVariable Long projectId,
                                                  @PathVariable Long productId,
                                                  @PathVariable Long versionId) {
        return Result.success(service.getRule(projectId, productId, versionId));
    }

    @PutMapping("/serial-rule")
    @Operation(summary = "创建或更新序列化规则")
    public ResponseEntity<Result<Map<String, Object>>> putRule(
            @PathVariable Long projectId,
            @PathVariable Long productId,
            @PathVariable Long versionId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = "If-None-Match", required = false) String ifNoneMatch,
            @RequestHeader(value = "If-Match", required = false) String ifMatch,
            @Valid @RequestBody FabricationRuleUpsertDTO request) {
        Map<String, Object> rule = service.upsertRule(
                projectId, productId, versionId, request, idempotencyKey,
                ifNoneMatch, ifMatch);
        boolean created = ((Number) rule.get("version")).longValue() == 0L;
        return ResponseEntity.status(created ? HttpStatus.CREATED : HttpStatus.OK)
                .body(Result.success(rule));
    }

    @GetMapping("/fabrication-orders/{orderId}/batches")
    @Operation(summary = "裸板批次列表")
    public Result<List<FabricationBatchVO>> batches(@PathVariable Long projectId,
                                                    @PathVariable Long productId,
                                                    @PathVariable Long versionId,
                                                    @PathVariable Long orderId) {
        return Result.success(service.listBatches(projectId, productId, versionId, orderId));
    }

    @PostMapping("/fabrication-orders/{orderId}/batches")
    @Operation(summary = "登记裸板批次")
    public ResponseEntity<Result<Map<String, Object>>> createBatch(
            @PathVariable Long projectId,
            @PathVariable Long productId,
            @PathVariable Long versionId,
            @PathVariable Long orderId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody FabricationBatchCreateDTO request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.success(service.createBatch(
                        projectId, productId, versionId, orderId, request, idempotencyKey)));
    }

    @GetMapping("/fabrication-orders/{orderId}/batches/{batchId}")
    @Operation(summary = "裸板批次详情")
    public Result<FabricationBatchVO> batch(@PathVariable Long projectId,
                                            @PathVariable Long productId,
                                            @PathVariable Long versionId,
                                            @PathVariable Long orderId,
                                            @PathVariable Long batchId) {
        return Result.success(service.getBatch(
                projectId, productId, versionId, orderId, batchId));
    }
}
