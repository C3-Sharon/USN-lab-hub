package com.usn.labhub.user.controller;

import com.usn.labhub.user.common.auth.RequireRoles;
import com.usn.labhub.user.common.result.Result;
import com.usn.labhub.user.domain.dto.asset.AssetMediaDeleteDTO;
import com.usn.labhub.user.domain.dto.asset.AssetMediaOrderDTO;
import com.usn.labhub.user.domain.dto.asset.AssetMediaVersionDTO;
import com.usn.labhub.user.domain.vo.component.MediaObjectVO;
import com.usn.labhub.user.service.AssetMediaService;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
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
@RequestMapping("/api")
@RequireRoles({"SYSTEM_ADMIN", "STOCK_KEEPER", "TEACHER", "MEMBER"})
public class AssetMediaController {
    private final AssetMediaService service;

    public AssetMediaController(AssetMediaService service) {
        this.service = service;
    }

    @GetMapping("/assets/{assetId}/images")
    public Result<List<MediaObjectVO>> images(@PathVariable Long assetId) {
        return Result.success(service.images(assetId));
    }

    @PostMapping(value = "/assets/{assetId}/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<Map<String, Object>> upload(
            @PathVariable Long assetId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestPart("file") MultipartFile file,
            @RequestParam Integer assetVersion,
            @RequestParam Integer sortOrder) {
        return Result.success(service.upload(assetId, idempotencyKey, file, assetVersion, sortOrder));
    }

    @PostMapping(value = "/assets/{assetId}/images/{mediaId}/replacement",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<Map<String, Object>> replace(
            @PathVariable Long assetId,
            @PathVariable Long mediaId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestPart("file") MultipartFile file,
            @RequestParam Integer assetVersion,
            @RequestParam Integer mediaVersion) {
        return Result.success(service.replace(assetId, mediaId, idempotencyKey,
                file, assetVersion, mediaVersion));
    }

    @PutMapping("/assets/{assetId}/images/{mediaId}/primary")
    public Result<Map<String, Object>> primary(@PathVariable Long assetId,
                                               @PathVariable Long mediaId,
                                               @Valid @RequestBody AssetMediaVersionDTO request) {
        return Result.success(service.setPrimary(assetId, mediaId, request));
    }

    @PutMapping("/assets/{assetId}/images/order")
    public Result<Map<String, Object>> order(@PathVariable Long assetId,
                                             @Valid @RequestBody AssetMediaOrderDTO request) {
        return Result.success(service.reorder(assetId, request));
    }

    @DeleteMapping("/assets/{assetId}/images/{mediaId}")
    public Result<Map<String, Object>> delete(@PathVariable Long assetId,
                                              @PathVariable Long mediaId,
                                              @Valid @RequestBody AssetMediaDeleteDTO request) {
        return Result.success(service.delete(assetId, mediaId, request));
    }
}
