package com.usn.labhub.user.service;

import com.usn.labhub.user.domain.dto.inventory.StocktakeCreateDTO;
import com.usn.labhub.user.domain.dto.inventory.StocktakeLineCreateDTO;
import com.usn.labhub.user.domain.dto.inventory.StocktakeSubmitDTO;
import com.usn.labhub.user.domain.dto.inventory.StocktakeSubmitLineDTO;
import com.usn.labhub.user.domain.entity.inventory.InventoryIssueBatchRecord;
import com.usn.labhub.user.domain.entity.inventory.StocktakeLineRecord;
import com.usn.labhub.user.domain.entity.inventory.StocktakeRecord;
import com.usn.labhub.user.domain.vo.inventory.StocktakeDetailVO;
import com.usn.labhub.user.domain.vo.inventory.StocktakeHeaderVO;
import com.usn.labhub.user.domain.vo.inventory.StocktakeLineVO;
import com.usn.labhub.user.domain.vo.inventory.StocktakePageVO;
import com.usn.labhub.user.inventory.StocktakeAccessPolicy;
import com.usn.labhub.user.inventory.StocktakeApiException;
import com.usn.labhub.user.inventory.StocktakeSupport;
import com.usn.labhub.user.mapper.InventoryIssueMapper;
import com.usn.labhub.user.mapper.StocktakeMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class StocktakeService {
    private static final Set<String> STATUSES = Set.of(
            "DRAFT", "PENDING_REVIEW", "POSTED", "REJECTED");

    private final StocktakeMapper mapper;
    private final InventoryIssueMapper inventoryIssueMapper;
    private final StocktakeAccessPolicy access;
    private final StocktakeSupport support;

    public StocktakeService(StocktakeMapper mapper, InventoryIssueMapper inventoryIssueMapper,
                            StocktakeAccessPolicy access, StocktakeSupport support) {
        this.mapper = mapper;
        this.inventoryIssueMapper = inventoryIssueMapper;
        this.access = access;
        this.support = support;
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
