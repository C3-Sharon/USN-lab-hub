package com.usn.labhub.user.controller;

import com.usn.labhub.user.common.result.Result;
import com.usn.labhub.user.domain.dto.inventory.StocktakeCreateDTO;
import com.usn.labhub.user.domain.dto.inventory.StocktakeReviewDTO;
import com.usn.labhub.user.domain.dto.inventory.StocktakeSubmitDTO;
import com.usn.labhub.user.domain.vo.inventory.StocktakeDetailVO;
import com.usn.labhub.user.domain.vo.inventory.StocktakePageVO;
import com.usn.labhub.user.service.StocktakeService;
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
@RequestMapping("/api/inventory-stocktakes")
public class StocktakeController {
    private final StocktakeService service;

    public StocktakeController(StocktakeService service) {
        this.service = service;
    }

    @PostMapping
    public Result<Map<String, Object>> create(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody StocktakeCreateDTO request) {
        return Result.success(service.create(idempotencyKey, request));
    }

    @GetMapping
    public Result<StocktakePageVO> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String status) {
        return Result.success(service.list(page, pageSize, status));
    }

    @GetMapping("/{id}")
    public Result<StocktakeDetailVO> detail(@PathVariable Long id) {
        return Result.success(service.detail(id));
    }

    @PostMapping("/{id}/submit")
    public Result<Map<String, Object>> submit(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = "If-Match", required = false) String ifMatch,
            @PathVariable Long id,
            @RequestBody StocktakeSubmitDTO request) {
        return Result.success(service.submit(idempotencyKey, ifMatch, id, request));
    }

    @PostMapping("/{id}/approve")
    public Result<Map<String, Object>> approve(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = "If-Match", required = false) String ifMatch,
            @PathVariable Long id,
            @RequestBody(required = false) StocktakeReviewDTO request) {
        return Result.success(service.approve(idempotencyKey, ifMatch, id, request));
    }

    @PostMapping("/{id}/reject")
    public Result<Map<String, Object>> reject(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = "If-Match", required = false) String ifMatch,
            @PathVariable Long id,
            @RequestBody(required = false) StocktakeReviewDTO request) {
        return Result.success(service.reject(idempotencyKey, ifMatch, id, request));
    }
}
