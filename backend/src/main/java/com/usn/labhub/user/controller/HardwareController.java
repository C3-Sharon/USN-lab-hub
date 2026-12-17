package com.usn.labhub.user.controller;

import com.usn.labhub.user.common.result.Result;
import com.usn.labhub.user.domain.dto.hardware.HardwareLinkCreateDTO;
import com.usn.labhub.user.domain.dto.hardware.HardwareProductCreateDTO;
import com.usn.labhub.user.domain.dto.hardware.HardwareProductUpdateDTO;
import com.usn.labhub.user.domain.dto.hardware.HardwareVersionCreateDTO;
import com.usn.labhub.user.domain.vo.hardware.HardwareLinkVO;
import com.usn.labhub.user.domain.vo.hardware.HardwareProductVO;
import com.usn.labhub.user.domain.vo.hardware.HardwareVersionVO;
import com.usn.labhub.user.service.HardwareService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/projects/{projectId}")
@Tag(name = "硬件产品与版本", description = "项目内硬件产品、版本和选用关联")
public class HardwareController {

    private final HardwareService service;

    public HardwareController(HardwareService service) {
        this.service = service;
    }

    @GetMapping("/hardware-products")
    @Operation(summary = "产品列表")
    public Result<List<HardwareProductVO>> products(@PathVariable Long projectId) {
        return Result.success(service.listProducts(projectId));
    }

    @PostMapping("/hardware-products")
    @Operation(summary = "创建产品")
    public ResponseEntity<Result<Map<String, Object>>> createProduct(
            @PathVariable Long projectId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody HardwareProductCreateDTO request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.success(service.createProduct(projectId, request, idempotencyKey)));
    }

    @GetMapping("/hardware-products/{productId}")
    @Operation(summary = "产品详情")
    public Result<HardwareProductVO> product(@PathVariable Long projectId,
                                             @PathVariable Long productId) {
        return Result.success(service.getProduct(projectId, productId));
    }

    @PatchMapping("/hardware-products/{productId}")
    @Operation(summary = "修改产品")
    public Result<Map<String, Object>> updateProduct(
            @PathVariable Long projectId,
            @PathVariable Long productId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = "If-Match", required = false) String ifMatch,
            @Valid @RequestBody HardwareProductUpdateDTO request) {
        return Result.success(service.updateProduct(projectId, productId, request,
                idempotencyKey, ifMatch));
    }

    @PostMapping("/hardware-products/{productId}/archive")
    @Operation(summary = "归档产品")
    public Result<Map<String, Object>> archiveProduct(
            @PathVariable Long projectId,
            @PathVariable Long productId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        return Result.success(service.archiveProduct(projectId, productId, idempotencyKey, ifMatch));
    }

    @GetMapping("/hardware-products/{productId}/versions")
    @Operation(summary = "版本列表")
    public Result<List<HardwareVersionVO>> versions(@PathVariable Long projectId,
                                                    @PathVariable Long productId) {
        return Result.success(service.listVersions(projectId, productId));
    }

    @PostMapping("/hardware-products/{productId}/versions")
    @Operation(summary = "创建版本草稿")
    public ResponseEntity<Result<Map<String, Object>>> createVersion(
            @PathVariable Long projectId,
            @PathVariable Long productId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody HardwareVersionCreateDTO request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.success(service.createVersion(projectId, productId, request,
                        idempotencyKey)));
    }

    @GetMapping("/hardware-products/{productId}/versions/{versionId}")
    @Operation(summary = "版本详情")
    public Result<HardwareVersionVO> version(@PathVariable Long projectId,
                                             @PathVariable Long productId,
                                             @PathVariable Long versionId) {
        return Result.success(service.getVersion(projectId, productId, versionId));
    }

    @PostMapping("/hardware-products/{productId}/versions/{versionId}/publish")
    @Operation(summary = "发布版本")
    public Result<Map<String, Object>> publish(@PathVariable Long projectId,
                                               @PathVariable Long productId,
                                               @PathVariable Long versionId,
                                               @RequestHeader("Idempotency-Key") String idempotencyKey,
                                               @RequestHeader(value = "If-Match", required = false)
                                               String ifMatch) {
        return Result.success(service.publishVersion(projectId, productId, versionId,
                idempotencyKey, ifMatch));
    }

    @PostMapping("/hardware-products/{productId}/versions/{versionId}/deprecate")
    @Operation(summary = "废弃版本")
    public Result<Map<String, Object>> deprecate(@PathVariable Long projectId,
                                                 @PathVariable Long productId,
                                                 @PathVariable Long versionId,
                                                 @RequestHeader("Idempotency-Key") String idempotencyKey,
                                                 @RequestHeader(value = "If-Match", required = false)
                                                 String ifMatch) {
        return Result.success(service.deprecateVersion(projectId, productId, versionId,
                idempotencyKey, ifMatch));
    }

    @GetMapping("/hardware-versions")
    @Operation(summary = "项目选用列表")
    public Result<List<HardwareLinkVO>> links(@PathVariable Long projectId) {
        return Result.success(service.listLinks(projectId));
    }

    @PostMapping("/hardware-versions")
    @Operation(summary = "选用硬件版本")
    public ResponseEntity<Result<Map<String, Object>>> createLink(
            @PathVariable Long projectId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody HardwareLinkCreateDTO request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.success(service.createLink(projectId, request, idempotencyKey)));
    }

    @PostMapping(value = "/hardware-products/{productId}/images",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "上传产品图片")
    public Result<Map<String, Object>> uploadImage(@PathVariable Long projectId,
                                                   @PathVariable Long productId,
                                                   @RequestHeader("Idempotency-Key") String idempotencyKey,
                                                   @RequestHeader(value = "If-Match", required = false)
                                                   String ifMatch,
                                                   @RequestPart("file") MultipartFile file) {
        return Result.success(service.uploadProductImage(projectId, productId, file,
                idempotencyKey, ifMatch));
    }

    @DeleteMapping("/hardware-products/{productId}/images/{mediaId}")
    @Operation(summary = "删除产品图片")
    public Result<Map<String, Object>> deleteImage(@PathVariable Long projectId,
                                                   @PathVariable Long productId,
                                                   @PathVariable Long mediaId,
                                                   @RequestHeader("Idempotency-Key") String idempotencyKey,
                                                   @RequestHeader(value = "If-Match", required = false)
                                                   String ifMatch) {
        return Result.success(service.deleteProductImage(projectId, productId, mediaId,
                idempotencyKey, ifMatch));
    }

    @GetMapping("/hardware-products/{productId}/images/{mediaId}")
    @Operation(summary = "读取产品图片")
    public ResponseEntity<InputStreamResource> imageContent(@PathVariable Long projectId,
                                                            @PathVariable Long productId,
                                                            @PathVariable Long mediaId) {
        HardwareService.HardwareContent content =
                service.getProductImageContent(projectId, productId, mediaId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(content.contentType()))
                .body(new InputStreamResource(content.input()));
    }

    @PostMapping(value = "/hardware-products/{productId}/versions/{versionId}/attachments",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "上传版本附件")
    public Result<Map<String, Object>> uploadAttachment(@PathVariable Long projectId,
                                                        @PathVariable Long productId,
                                                        @PathVariable Long versionId,
                                                        @RequestHeader("Idempotency-Key")
                                                        String idempotencyKey,
                                                        @RequestHeader(value = "If-Match",
                                                                required = false) String ifMatch,
                                                        @RequestPart("file") MultipartFile file,
                                                        @RequestParam String kind) {
        return Result.success(service.uploadVersionAttachment(
                projectId, productId, versionId, file, kind, idempotencyKey, ifMatch));
    }

    @DeleteMapping("/hardware-products/{productId}/versions/{versionId}/attachments/{mediaId}")
    @Operation(summary = "删除版本附件")
    public Result<Map<String, Object>> deleteAttachment(@PathVariable Long projectId,
                                                        @PathVariable Long productId,
                                                        @PathVariable Long versionId,
                                                        @PathVariable Long mediaId,
                                                        @RequestHeader("Idempotency-Key")
                                                        String idempotencyKey,
                                                        @RequestHeader(value = "If-Match",
                                                                required = false) String ifMatch) {
        return Result.success(service.deleteVersionAttachment(
                projectId, productId, versionId, mediaId, idempotencyKey, ifMatch));
    }

    @GetMapping("/hardware-products/{productId}/versions/{versionId}/attachments/{mediaId}")
    @Operation(summary = "下载版本附件")
    public ResponseEntity<InputStreamResource> attachmentContent(
            @PathVariable Long projectId,
            @PathVariable Long productId,
            @PathVariable Long versionId,
            @PathVariable Long mediaId) {
        HardwareService.HardwareAttachmentContent content =
                service.getVersionAttachmentContent(projectId, productId, versionId, mediaId);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header("Content-Disposition",
                        ContentDisposition.attachment().filename(content.fileName()).build().toString())
                .body(new InputStreamResource(content.input()));
    }
}
