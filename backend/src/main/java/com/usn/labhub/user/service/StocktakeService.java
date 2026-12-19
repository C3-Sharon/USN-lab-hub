package com.usn.labhub.user.service;

import com.usn.labhub.user.domain.dto.inventory.StocktakeCreateDTO;
import com.usn.labhub.user.domain.dto.inventory.StocktakeLineCreateDTO;
import com.usn.labhub.user.domain.dto.inventory.StocktakeReviewDTO;
import com.usn.labhub.user.domain.dto.inventory.StocktakeSubmitDTO;
import com.usn.labhub.user.domain.dto.inventory.StocktakeSubmitLineDTO;
import com.usn.labhub.user.domain.entity.inventory.InventoryIssueBatchRecord;
import com.usn.labhub.user.domain.entity.inventory.StocktakeLineRecord;
import com.usn.labhub.user.domain.entity.inventory.StocktakeRecord;
import com.usn.labhub.user.domain.entity.procurement.InventoryBalanceRecord;
import com.usn.labhub.user.domain.entity.procurement.InventoryMovementRecord;
import com.usn.labhub.user.domain.vo.inventory.StocktakeDetailVO;
import com.usn.labhub.user.domain.vo.inventory.StocktakeHeaderVO;
import com.usn.labhub.user.domain.vo.inventory.StocktakeLineVO;
import com.usn.labhub.user.domain.vo.inventory.StocktakePageVO;
import com.usn.labhub.user.inventory.StocktakeAccessPolicy;
import com.usn.labhub.user.inventory.StocktakeApiException;
import com.usn.labhub.user.inventory.StocktakeSupport;
import com.usn.labhub.user.mapper.InventoryIssueMapper;
import com.usn.labhub.user.mapper.ProcurementMapper;
import com.usn.labhub.user.mapper.StocktakeMapper;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class StocktakeService {
    private static final Set<String> STATUSES = Set.of(
            "DRAFT", "PENDING_REVIEW", "POSTED", "REJECTED");

    private final StocktakeMapper mapper;
    private final InventoryIssueMapper inventoryIssueMapper;
    private final ProcurementMapper procurementMapper;
    private final StocktakeAccessPolicy access;
    private final StocktakeSupport support;
    private final Environment environment;

    public StocktakeService(StocktakeMapper mapper, InventoryIssueMapper inventoryIssueMapper,
                            ProcurementMapper procurementMapper, StocktakeAccessPolicy access,
                            StocktakeSupport support, Environment environment) {
        this.mapper = mapper;
        this.inventoryIssueMapper = inventoryIssueMapper;
        this.procurementMapper = procurementMapper;
        this.access = access;
        this.support = support;
        this.environment = environment;
    }

    @Transactional
    public Map<String, Object> create(String idempotencyKey, StocktakeCreateDTO request) {
        access.requireCreate();
        return support.idempotent("POST:/api/inventory-stocktakes", idempotencyKey, request,
                () -> createValue(request));
    }

    public StocktakePageVO list(int page, int pageSize, String status) {
        access.requireList();
        if (page < 1 || pageSize < 1 || pageSize > 100) {
            throw StocktakeApiException.invalidParameter("分页参数非法");
        }
        if (status != null && !STATUSES.contains(status)) {
            throw StocktakeApiException.invalidParameter("状态值非法");
        }
        long total = mapper.countStocktakes(status);
        int offset = (page - 1) * pageSize;
        List<StocktakeHeaderVO> items = mapper.selectStocktakeHeaders(status, offset, pageSize)
                .stream().map(this::toHeader).toList();
        return new StocktakePageVO(total, page, pageSize, items);
    }

    public StocktakeDetailVO detail(Long id) {
        access.requireDetail();
        StocktakeRecord header = mapper.selectStocktake(id);
        if (header == null) {
            throw StocktakeApiException.notFound();
        }
        return toDetail(header, mapper.selectStocktakeLines(id));
    }

    @Transactional
    public Map<String, Object> submit(String idempotencyKey, String ifMatch, Long id,
                                      StocktakeSubmitDTO request) {
        return support.idempotent("POST:/api/inventory-stocktakes/" + id + "/submit",
                idempotencyKey, request, () -> submitValue(id, ifMatch, request));
    }

    @Transactional
    public Map<String, Object> approve(String idempotencyKey, String ifMatch, Long id,
                                       StocktakeReviewDTO request) {
        return support.idempotent("POST:/api/inventory-stocktakes/" + id + "/approve",
                idempotencyKey, request, () -> approveValue(id, ifMatch, request));
    }

    @Transactional
    public Map<String, Object> reject(String idempotencyKey, String ifMatch, Long id,
                                      StocktakeReviewDTO request) {
        return support.idempotent("POST:/api/inventory-stocktakes/" + id + "/reject",
                idempotencyKey, request, () -> rejectValue(id, ifMatch, request));
    }

    private StocktakeDetailVO createValue(StocktakeCreateDTO request) {
        List<Long> batchIds = createBatchIds(request);
        List<InventoryIssueBatchRecord> batches =
                inventoryIssueMapper.selectBatchesForUpdateByIds(batchIds);
        if (batches.size() != batchIds.size()) {
            throw StocktakeApiException.batchNotFound();
        }
        Map<Long, InventoryIssueBatchRecord> batchById = batches.stream()
                .collect(Collectors.toMap(InventoryIssueBatchRecord::getId, Function.identity()));

        StocktakeRecord header = new StocktakeRecord();
        header.setCounterId(access.userId());
        header.setStatus("DRAFT");
        header.setVersion(0L);
        mapper.insertStocktake(header);

        List<StocktakeLineRecord> inserted = new ArrayList<>();
        for (Long batchId : batchIds) {
            StocktakeLineRecord line = new StocktakeLineRecord();
            line.setStocktakeId(header.getId());
            line.setBatchId(batchId);
            line.setBookQuantity(batchById.get(batchId).getCurrentQuantity());
            line.setBookMovementId(mapper.selectLastMovementId(batchId));
            mapper.insertStocktakeLine(line);
            inserted.add(line);
        }
        return toDetail(mapper.selectStocktake(header.getId()), inserted);
    }

    private StocktakeDetailVO submitValue(Long id, String ifMatch, StocktakeSubmitDTO request) {
        StocktakeRecord header = mapper.selectStocktakeForUpdate(id);
        if (header == null) {
            throw StocktakeApiException.notFound();
        }
        access.requireSubmit(header);
        support.requireIfMatch(ifMatch, header.getVersion());

        List<StocktakeLineRecord> existing = mapper.selectStocktakeLines(id);
        Map<Long, StocktakeLineRecord> existingByBatch = existing.stream()
                .collect(Collectors.toMap(StocktakeLineRecord::getBatchId, Function.identity()));
        List<StocktakeSubmitLineDTO> lines = request.lines();
        if (lines == null || lines.isEmpty()) {
            throw StocktakeApiException.invalidParameter("盘点行不能为空");
        }
        Set<Long> submittedIds = new HashSet<>();
        for (StocktakeSubmitLineDTO line : lines) {
            if (line == null || line.batchId() == null || line.batchId() <= 0) {
                throw StocktakeApiException.invalidParameter("批次 ID 非法");
            }
            if (!submittedIds.add(line.batchId())) {
                throw StocktakeApiException.invalidParameter("批次重复");
            }
        }
        if (!submittedIds.equals(existingByBatch.keySet())) {
            throw StocktakeApiException.invalidParameter("批次集合必须与建单相同");
        }

        LocalDateTime now = LocalDateTime.now();
        for (StocktakeSubmitLineDTO line : lines) {
            StocktakeLineRecord current = existingByBatch.get(line.batchId());
            BigDecimal actual = line.actualQuantity();
            if (actual == null || actual.compareTo(BigDecimal.ZERO) < 0 || actual.scale() > 3) {
                throw StocktakeApiException.invalidParameter("实盘数量非法");
            }
            BigDecimal delta = actual.subtract(current.getBookQuantity());
            String reason = normalizeReason(line.reason());
            if (delta.compareTo(BigDecimal.ZERO) != 0 && reason == null) {
                throw StocktakeApiException.invalidParameter("非零差必须填写原因");
            }
            current.setActualQuantity(actual);
            current.setDeltaQuantity(delta);
            current.setReason(reason);
            mapper.updateStocktakeLine(current);
        }

        long nextVersion = header.getVersion() + 1;
        if (mapper.submitStocktake(id, header.getVersion(), nextVersion, now) != 1) {
            throw StocktakeApiException.concurrentConflict();
        }
        header.setStatus("PENDING_REVIEW");
        header.setVersion(nextVersion);
        header.setSubmittedAt(now);
        return toDetail(header, existing);
    }

    private StocktakeDetailVO approveValue(Long id, String ifMatch, StocktakeReviewDTO request) {
        StocktakeRecord header = mapper.selectStocktakeForUpdate(id);
        if (header == null) {
            throw StocktakeApiException.notFound();
        }
        access.requireReview(header);
        support.requireIfMatch(ifMatch, header.getVersion());
        requirePendingReview(header);
        String reviewNote = normalizeReviewNote(request == null ? null : request.reviewNote(), false);

        List<StocktakeLineRecord> lines = mapper.selectStocktakeLinesForUpdate(id);
        if (lines.isEmpty()) {
            throw StocktakeApiException.stateConflict();
        }
        List<Long> batchIds = lines.stream()
                .map(StocktakeLineRecord::getBatchId)
                .distinct().sorted().toList();
        List<InventoryIssueBatchRecord> batchFacts = inventoryIssueMapper.selectBatchesByIds(batchIds);
        if (batchFacts.size() != batchIds.size()) {
            throw StocktakeApiException.batchNotFound();
        }
        List<InventoryIssueBatchRecord> orderedFacts = batchFacts.stream()
                .sorted(Comparator.comparing(InventoryIssueBatchRecord::getComponentId)
                        .thenComparing(InventoryIssueBatchRecord::getId))
                .toList();
        List<Long> componentIds = orderedFacts.stream()
                .map(InventoryIssueBatchRecord::getComponentId)
                .distinct().toList();
        List<InventoryBalanceRecord> balances =
                procurementMapper.selectInventoryBalancesForUpdate(componentIds);
        if (balances.size() != componentIds.size()) {
            throw StocktakeApiException.transactionFailed();
        }
        Map<Long, BigDecimal> runningOnHand = new HashMap<>();
        for (InventoryBalanceRecord balance : balances) {
            runningOnHand.put(balance.getComponentId(), balance.getOnHandQuantity());
        }

        List<InventoryIssueBatchRecord> lockedBatches =
                inventoryIssueMapper.selectBatchesForUpdateByIdsOrdered(batchIds);
        if (lockedBatches.size() != batchIds.size()) {
            throw StocktakeApiException.batchNotFound();
        }
        Map<Long, InventoryIssueBatchRecord> batchById = lockedBatches.stream()
                .collect(Collectors.toMap(InventoryIssueBatchRecord::getId, Function.identity()));

        LocalDateTime now = LocalDateTime.now();
        boolean firstMovement = true;
        for (StocktakeLineRecord line : lines) {
            InventoryIssueBatchRecord batch = batchById.get(line.getBatchId());
            if (batch == null) {
                throw StocktakeApiException.batchNotFound();
            }
            BigDecimal actual = line.getActualQuantity();
            if (actual == null || actual.signum() < 0 || actual.scale() > 3) {
                throw StocktakeApiException.invalidParameter("实盘数量非法");
            }
            if (batch.getReservedQuantity() != null
                    && actual.compareTo(batch.getReservedQuantity()) < 0) {
                throw StocktakeApiException.insufficientStock();
            }
            if (batch.getCurrentQuantity() == null
                    || batch.getCurrentQuantity().compareTo(line.getBookQuantity()) != 0
                    || !Objects.equals(mapper.selectLastMovementId(line.getBatchId()),
                    line.getBookMovementId())) {
                throw StocktakeApiException.bookChanged();
            }

            BigDecimal delta = actual.subtract(line.getBookQuantity());
            if (delta.signum() == 0) {
                continue;
            }
            BigDecimal before = runningOnHand.get(batch.getComponentId());
            BigDecimal after = before.add(delta).setScale(3, RoundingMode.UNNECESSARY);
            if (mapper.adjustBatchCurrent(batch.getId(), delta) != 1) {
                throw StocktakeApiException.insufficientStock();
            }
            if (mapper.adjustOnHand(batch.getComponentId(), delta, now) != 1) {
                throw StocktakeApiException.transactionFailed();
            }

            InventoryMovementRecord movement = new InventoryMovementRecord();
            movement.setMovementNo("STK-" + header.getId() + "-" + line.getId());
            movement.setMovementType("STOCKTAKE_ADJUSTMENT");
            movement.setComponentId(batch.getComponentId());
            movement.setBatchId(batch.getId());
            movement.setSourceType("STOCKTAKE");
            movement.setSourceId(header.getId());
            movement.setQuantityDelta(delta);
            movement.setBalanceBefore(before);
            movement.setBalanceAfter(after);
            movement.setUnit(batch.getUnit());
            movement.setUnitCost(batch.getUnitCost());
            movement.setReason(line.getReason());
            movement.setOperatorId(access.userId());
            movement.setOccurredAt(now);
            movement.setRequestId(movement.getMovementNo());
            procurementMapper.insertInventoryMovementTyped(movement);
            runningOnHand.put(batch.getComponentId(), after);
            if (firstMovement) {
                firstMovement = false;
                failIfConfigured("AFTER_FIRST_MOVEMENT");
            }
        }

        long nextVersion = header.getVersion() + 1;
        if (mapper.reviewStocktake(id, header.getVersion(), nextVersion, "POSTED",
                access.userId(), reviewNote, now) != 1) {
            throw StocktakeApiException.concurrentConflict();
        }
        header.setStatus("POSTED");
        header.setVersion(nextVersion);
        header.setReviewerId(access.userId());
        header.setReviewNote(reviewNote);
        header.setReviewedAt(now);
        return toDetail(header, lines);
    }

    private StocktakeDetailVO rejectValue(Long id, String ifMatch, StocktakeReviewDTO request) {
        StocktakeRecord header = mapper.selectStocktakeForUpdate(id);
        if (header == null) {
            throw StocktakeApiException.notFound();
        }
        access.requireReview(header);
        support.requireIfMatch(ifMatch, header.getVersion());
        requirePendingReview(header);
        String reviewNote = normalizeReviewNote(request == null ? null : request.reviewNote(), true);

        List<StocktakeLineRecord> lines = mapper.selectStocktakeLines(id);
        long nextVersion = header.getVersion() + 1;
        if (mapper.reviewStocktake(id, header.getVersion(), nextVersion, "REJECTED",
                access.userId(), reviewNote, LocalDateTime.now()) != 1) {
            throw StocktakeApiException.concurrentConflict();
        }
        header.setStatus("REJECTED");
        header.setVersion(nextVersion);
        header.setReviewerId(access.userId());
        header.setReviewNote(reviewNote);
        header.setReviewedAt(LocalDateTime.now());
        return toDetail(header, lines);
    }

    private void requirePendingReview(StocktakeRecord header) {
        if (!"PENDING_REVIEW".equals(header.getStatus())) {
            throw StocktakeApiException.stateConflict();
        }
    }

    private String normalizeReviewNote(String value, boolean required) {
        String trimmed = value == null ? null : value.trim();
        if (trimmed == null || trimmed.isEmpty()) {
            if (required) {
                throw StocktakeApiException.invalidParameter("驳回必须填写复核意见");
            }
            return null;
        }
        if (trimmed.length() > 500) {
            throw StocktakeApiException.invalidParameter("复核意见过长");
        }
        return trimmed;
    }

    private void failIfConfigured(String point) {
        String configured = environment.getProperty("usnhub.stocktake.test-fault-point");
        if (Arrays.asList(environment.getActiveProfiles()).contains("test")
                && point.equals(configured)) {
            throw StocktakeApiException.transactionFailed();
        }
    }

    private List<Long> createBatchIds(StocktakeCreateDTO request) {
        List<StocktakeLineCreateDTO> lines = request.lines();
        if (lines == null || lines.isEmpty()) {
            throw StocktakeApiException.invalidParameter("盘点行不能为空");
        }
        Set<Long> seen = new HashSet<>();
        List<Long> batchIds = new ArrayList<>();
        for (StocktakeLineCreateDTO line : lines) {
            if (line == null || line.batchId() == null || line.batchId() <= 0) {
                throw StocktakeApiException.invalidParameter("批次 ID 非法");
            }
            if (!seen.add(line.batchId())) {
                throw StocktakeApiException.invalidParameter("批次重复");
            }
            batchIds.add(line.batchId());
        }
        batchIds.sort(Long::compareTo);
        return batchIds;
    }

    private String normalizeReason(String reason) {
        if (reason == null) {
            return null;
        }
        String trimmed = reason.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > 500) {
            throw StocktakeApiException.invalidParameter("原因过长");
        }
        return trimmed;
    }

    private StocktakeHeaderVO toHeader(StocktakeRecord header) {
        return new StocktakeHeaderVO(header.getId(), header.getStatus(), header.getVersion(),
                header.getCounterId(), header.getReviewerId(), header.getReviewNote(),
                header.getSubmittedAt(), header.getReviewedAt(), header.getCreateTime());
    }

    private StocktakeDetailVO toDetail(StocktakeRecord header, List<StocktakeLineRecord> lines) {
        return new StocktakeDetailVO(header.getId(), header.getStatus(), header.getVersion(),
                header.getCounterId(), header.getReviewerId(), header.getReviewNote(),
                header.getSubmittedAt(), header.getReviewedAt(), header.getCreateTime(),
                lines.stream().map(this::toLine).toList());
    }

    private StocktakeLineVO toLine(StocktakeLineRecord line) {
        return new StocktakeLineVO(line.getBatchId(), line.getBookQuantity(),
                line.getActualQuantity(), line.getDeltaQuantity(), line.getReason());
    }
}
