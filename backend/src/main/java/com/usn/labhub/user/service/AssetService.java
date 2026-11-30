package com.usn.labhub.user.service;

import com.usn.labhub.user.asset.AssetAccessPolicy;
import com.usn.labhub.user.asset.AssetApiException;
import com.usn.labhub.user.asset.AssetSupport;
import com.usn.labhub.user.domain.dto.asset.AssetCategoryCreateDTO;
import com.usn.labhub.user.domain.dto.asset.AssetCategoryStatusDTO;
import com.usn.labhub.user.domain.dto.asset.AssetCategoryUpdateDTO;
import com.usn.labhub.user.domain.dto.asset.AssetCreateDTO;
import com.usn.labhub.user.domain.dto.asset.AssetFromInventoryDTO;
import com.usn.labhub.user.domain.dto.asset.AssetMarkLostDTO;
import com.usn.labhub.user.domain.dto.asset.AssetRecoverDTO;
import com.usn.labhub.user.domain.dto.asset.AssetRetireDTO;
import com.usn.labhub.user.domain.dto.asset.AssetUpdateDTO;
import com.usn.labhub.user.domain.entity.asset.AssetCategoryRecord;
import com.usn.labhub.user.domain.entity.asset.AssetConversionCommandRecord;
import com.usn.labhub.user.domain.entity.asset.AssetLoanRecord;
import com.usn.labhub.user.domain.entity.asset.AssetRecord;
import com.usn.labhub.user.domain.entity.inventory.InventoryIssueBatchRecord;
import com.usn.labhub.user.domain.entity.procurement.InventoryBalanceRecord;
import com.usn.labhub.user.domain.entity.procurement.InventoryMovementRecord;
import com.usn.labhub.user.domain.vo.asset.AssetCategoryVO;
import com.usn.labhub.user.domain.vo.asset.AssetPageVO;
import com.usn.labhub.user.domain.vo.asset.AssetVO;
import com.usn.labhub.user.mapper.AssetMapper;
import com.usn.labhub.user.mapper.InventoryIssueMapper;
import com.usn.labhub.user.mapper.ProcurementMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class AssetService {
    private static final Set<String> CATEGORY_STATUSES = Set.of("ACTIVE", "INACTIVE");
    private static final Set<String> ASSET_STATUSES = Set.of(
            "IN_STOCK", "BORROWED", "MAINTENANCE", "RETIRED", "LOST");
    private static final Set<String> PURCHASE_SOURCES = Set.of(
            "PURCHASE", "DONATION", "TRANSFER", "SELF_BUILT", "OTHER");
    private static final Map<String, String> ASSET_SORTS = Map.of(
            "assetNo", "a.asset_no", "name", "a.name", "status", "a.status",
            "updateTime", "a.update_time", "purchaseDate", "a.purchase_date",
            "location", "a.location");

    private final AssetMapper mapper;
    private final ProcurementMapper procurementMapper;
    private final InventoryIssueMapper inventoryIssueMapper;
    private final AssetAccessPolicy access;
    private final AssetSupport support;

    public AssetService(AssetMapper mapper, ProcurementMapper procurementMapper,
                        InventoryIssueMapper inventoryIssueMapper,
                        AssetAccessPolicy access, AssetSupport support) {
        this.mapper = mapper;
        this.procurementMapper = procurementMapper;
        this.inventoryIssueMapper = inventoryIssueMapper;
        this.access = access;
        this.support = support;
    }

    @Transactional
    public Map<String, Object> createCategory(String key, AssetCategoryCreateDTO request) {
        access.requireManage();
        return support.idempotent("CREATE_ASSET_CATEGORY", key, request,
                () -> createCategoryValue(key, request));
    }

    public List<AssetCategoryVO> categories() {
        access.requireAccess();
        List<AssetCategoryVO> rows = mapper.selectCategories();
        Map<Long, AssetCategoryVO> byId = new LinkedHashMap<>();
        rows.forEach(row -> {
            row.setChildren(new ArrayList<>());
            byId.put(row.getId(), row);
        });
        List<AssetCategoryVO> roots = new ArrayList<>();
        for (AssetCategoryVO row : rows) {
            if (row.getParentId() == null || !byId.containsKey(row.getParentId())) {
                roots.add(row);
            } else {
                byId.get(row.getParentId()).getChildren().add(row);
            }
        }
        return roots;
    }

    @Transactional
    public Map<String, Object> updateCategory(Long id, String key, AssetCategoryUpdateDTO request) {
        access.requireManage();
        return support.idempotent("UPDATE_ASSET_CATEGORY:" + id, key, request, () -> {
            AssetCategoryRecord current = requiredCategoryForUpdate(id);
            requireVersion(current.getVersion(), request.getVersion());
            current.setName(requiredDisplay(request.getName()));
            current.setSortOrder(request.getSortOrder());
            current.setUpdatedBy(support.requiredUserId());
            current.setUpdateTime(LocalDateTime.now());
            try {
                if (mapper.updateCategory(current) != 1) {
                    throw versionConflictCategory(id);
                }
            } catch (DuplicateKeyException exception) {
                throw AssetApiException.categoryDuplicate("同级分类名称已存在");
            }
            return support.asMap(categoryView(id));
        });
    }

    @Transactional
    public Map<String, Object> deactivateCategory(Long id, String key, AssetCategoryStatusDTO request) {
        access.requireManage();
        return support.idempotent("DEACTIVATE_ASSET_CATEGORY:" + id, key, request,
                () -> changeCategoryStatus(id, key, request, "ACTIVE", "INACTIVE"));
    }

    @Transactional
    public Map<String, Object> restoreCategory(Long id, String key, AssetCategoryStatusDTO request) {
        access.requireManage();
        return support.idempotent("RESTORE_ASSET_CATEGORY:" + id, key, request,
                () -> changeCategoryStatus(id, key, request, "INACTIVE", "ACTIVE"));
    }

    @Transactional
    public Map<String, Object> createAsset(String key, AssetCreateDTO request) {
        access.requireManage();
        return support.idempotent("CREATE_ASSET", key, request,
                () -> createAssetValue(key, request));
    }

    @Transactional
    public Map<String, Object> fromInventory(String key, AssetFromInventoryDTO request) {
        access.requireManage();
        return support.idempotent("CONVERT_ASSET_FROM_INVENTORY", key, request,
                () -> convertFromInventoryValue(key, request));
    }

    public AssetVO asset(Long id) {
        access.requireAccess();
        AssetVO view = mapper.selectAssetView(id, access.requiredUserId(), access.canViewAll());
        if (view == null) {
            throw AssetApiException.assetNotFound();
        }
        return decorate(view);
    }

    @Transactional
    public Map<String, Object> updateAsset(Long id, String key, AssetUpdateDTO request) {
        access.requireManage();
        return support.idempotent("UPDATE_ASSET:" + id, key, request, () -> {
            AssetRecord current = mapper.selectAssetForUpdate(id);
            if (current == null) {
                throw AssetApiException.assetNotFound();
            }
            requireVersion(current.getVersion(), request.getVersion());
            validateReferences(request.getCategoryId(), request.getResponsibleUserId(),
                    request.getProjectId(), request.getPurchaseSource(), request.getPurchaseSourceNote(),
                    request.getPurchaseRequestId());
            String serialNo = trimToNull(request.getSerialNo());
            String normalized = normalizeSerial(serialNo);
            current.setName(request.getName().trim());
            current.setCategoryId(request.getCategoryId());
            current.setModel(trimToNull(request.getModel()));
            current.setSerialNo(serialNo);
            current.setNormalizedSerialNo(normalized);
            current.setLocation(request.getLocation().trim());
            current.setResponsibleUserId(request.getResponsibleUserId());
            current.setPurchaseSource(request.getPurchaseSource());
            current.setPurchaseSourceNote(trimToNull(request.getPurchaseSourceNote()));
            current.setPurchaseRequestId(request.getPurchaseRequestId());
            current.setPurchaseDate(request.getPurchaseDate());
            current.setPurchasePrice(request.getPurchasePrice());
            current.setProjectId(request.getProjectId());
            current.setNotes(trimToNull(request.getNotes()));
            current.setUpdatedBy(support.requiredUserId());
            current.setUpdateTime(LocalDateTime.now());
            try {
                if (mapper.updateAsset(current) != 1) {
                    throw versionConflictAsset(id);
                }
            } catch (DuplicateKeyException exception) {
                throw AssetApiException.serialDuplicate();
            }
            support.audit(UUID.randomUUID().toString(), id, "UPDATE", null,
                    current.getStatus(), current.getStatus(), current.getProjectId(), null, null);
            return support.asMap(asset(id));
        });
    }

    @Transactional
    public Map<String, Object> retire(Long id, String key, AssetRetireDTO request) {
        access.requireAdmin();
        return support.idempotent("RETIRE_ASSET:" + id, key, request, () -> {
            AssetRecord current = mapper.selectAssetForUpdate(id);
            if (current == null) {
                throw AssetApiException.assetNotFound();
            }
            requireVersion(current.getVersion(), request.getAssetVersion());
            if (!"IN_STOCK".equals(current.getStatus())) {
                throw AssetApiException.assetStateConflict();
            }
            LocalDateTime now = LocalDateTime.now();
            Long actorId = support.requiredUserId();
            if (mapper.updateAssetStatus(id, request.getAssetVersion(),
                    "IN_STOCK", "RETIRED", actorId, now) != 1) {
                throw versionConflictAsset(id);
            }
            support.audit(key, id, "RETIRE", request.getReason(),
                    "IN_STOCK", "RETIRED", current.getProjectId(), null, null);
            return support.asMap(asset(id));
        });
    }

    @Transactional
    public Map<String, Object> markLost(Long id, String key, AssetMarkLostDTO request) {
        access.requireAdmin();
        return support.idempotent("MARK_LOST_ASSET:" + id, key, request, () -> {
            AssetRecord current = mapper.selectAssetForUpdate(id);
            if (current == null) {
                throw AssetApiException.assetNotFound();
            }
            requireVersion(current.getVersion(), request.getAssetVersion());
            String beforeStatus = current.getStatus();
            LocalDateTime now = LocalDateTime.now();
            Long actorId = support.requiredUserId();
            Long loanId = null;
            if ("BORROWED".equals(beforeStatus)) {
                if (request.getLoanId() == null || request.getLoanVersion() == null) {
                    throw AssetApiException.invalid();
                }
                AssetLoanRecord loan = mapper.selectAssetLoanForUpdate(request.getLoanId());
                if (loan == null || !loan.getAssetId().equals(id)) {
                    throw AssetApiException.loanNotFound();
                }
                if (!loan.getVersion().equals(request.getLoanVersion())) {
                    throw versionConflictLoanAndAsset(id, request.getLoanId());
                }
                if (!"BORROWED".equals(loan.getStatus())) {
                    throw AssetApiException.loanInvalidTransition();
                }
                if (mapper.markAssetLoanLost(loan.getId(), request.getLoanVersion(),
                        actorId, now) != 1) {
                    throw versionConflictLoanAndAsset(id, request.getLoanId());
                }
                loanId = loan.getId();
            } else if (!"IN_STOCK".equals(beforeStatus)) {
                throw AssetApiException.assetStateConflict();
            }
            if (mapper.updateAssetStatus(id, request.getAssetVersion(),
                    beforeStatus, "LOST", actorId, now) != 1) {
                throw versionConflictAsset(id);
            }
            support.audit(key, id, "MARK_LOST", request.getReason(),
                    beforeStatus, "LOST", current.getProjectId(), loanId, null);
            return support.asMap(asset(id));
        });
    }

    @Transactional
    public Map<String, Object> recover(Long id, String key, AssetRecoverDTO request) {
        access.requireAdmin();
        return support.idempotent("RECOVER_ASSET:" + id, key, request, () -> {
            AssetRecord current = mapper.selectAssetForUpdate(id);
            if (current == null) {
                throw AssetApiException.assetNotFound();
            }
            requireVersion(current.getVersion(), request.getAssetVersion());
            if (!"LOST".equals(current.getStatus())) {
                throw AssetApiException.assetStateConflict();
            }
            LocalDateTime now = LocalDateTime.now();
            if (mapper.recoverAsset(id, request.getAssetVersion(), request.getDisposition(),
                    request.getLocation().trim(), request.getInspectionNote().trim(),
                    support.requiredUserId(), now) != 1) {
                throw versionConflictAsset(id);
            }
            support.audit(key, id, "RECOVER", request.getReason(),
                    "LOST", request.getDisposition(), current.getProjectId(), null, null);
            return support.asMap(asset(id));
        });
    }

    public AssetPageVO assets(int page, int pageSize, Long categoryId, String status,
                              Long projectId, Long responsibleUserId, String keyword,
                              String sortBy, String sortOrder) {
        access.requireAccess();
        int normalizedPage = Math.max(page, 1);
        int normalizedPageSize = Math.min(Math.max(pageSize, 1), 100);
        String sortColumn = sortBy == null ? "a.update_time" : ASSET_SORTS.getOrDefault(sortBy, "a.update_time");
        String sortDirection = "DESC".equalsIgnoreCase(sortOrder) ? "DESC" : "ASC";
        String normalizedStatus = normalizeStatus(status);
        String normalizedKeyword = trimToNull(keyword);
        long total = mapper.countAssets(access.requiredUserId(), access.canViewAll(),
                categoryId, normalizedStatus, projectId, responsibleUserId, normalizedKeyword);
        List<AssetVO> items = mapper.selectAssets(access.requiredUserId(), access.canViewAll(),
                categoryId, normalizedStatus, projectId, responsibleUserId, normalizedKeyword,
                sortColumn, sortDirection, (normalizedPage - 1) * normalizedPageSize, normalizedPageSize);
        items.forEach(this::decorate);
        return new AssetPageVO(total, normalizedPage, normalizedPageSize, items);
    }

    private Map<String, Object> createCategoryValue(String key, AssetCategoryCreateDTO request) {
        String code = request.getCode().trim().toUpperCase(Locale.ROOT);
        String name = requiredDisplay(request.getName());
        if (mapper.selectCategoryByCode(code) != null) {
            throw AssetApiException.categoryDuplicate("分类编码已存在");
        }
        AssetCategoryRecord parent = null;
        if (request.getParentId() != null) {
            parent = requiredCategoryForUpdate(request.getParentId());
            if (!"ACTIVE".equals(parent.getStatus())) {
                throw AssetApiException.categoryInvalid("父分类已停用");
            }
            if (parent.getParentId() != null) {
                throw AssetApiException.categoryInvalid("资产分类最多支持两级");
            }
        }
        LocalDateTime now = LocalDateTime.now();
        AssetCategoryRecord row = new AssetCategoryRecord();
        row.setCode(code);
        row.setName(name);
        row.setParentId(parent == null ? null : parent.getId());
        row.setStatus("ACTIVE");
        row.setSortOrder(request.getSortOrder());
        row.setVersion(1);
        row.setCreatedBy(support.requiredUserId());
        row.setUpdatedBy(row.getCreatedBy());
        row.setCreateTime(now);
        row.setUpdateTime(now);
        try {
            mapper.insertCategory(row);
        } catch (DuplicateKeyException exception) {
            if (mapper.selectCategoryByCode(code) != null) {
                throw AssetApiException.categoryDuplicate("分类编码已存在");
            }
            throw AssetApiException.categoryDuplicate("同级分类名称已存在");
        }
        return support.asMap(categoryView(row.getId()));
    }

    private Map<String, Object> changeCategoryStatus(Long id, String key,
                                                     AssetCategoryStatusDTO request,
                                                     String fromStatus, String toStatus) {
        AssetCategoryRecord current = requiredCategoryForUpdate(id);
        requireVersion(current.getVersion(), request.getVersion());
        if (!fromStatus.equals(current.getStatus())) {
            throw versionConflictCategory(id);
        }
        if ("INACTIVE".equals(toStatus) && mapper.countActiveAssetsByCategory(id) > 0) {
            throw AssetApiException.categoryInUse();
        }
        if ("ACTIVE".equals(toStatus) && current.getParentId() != null) {
            AssetCategoryRecord parent = mapper.selectCategoryForUpdate(current.getParentId());
            if (parent == null || !"ACTIVE".equals(parent.getStatus())) {
                throw AssetApiException.categoryInvalid("父分类已停用");
            }
        }
        if (mapper.updateCategoryStatus(id, request.getVersion(), fromStatus, toStatus,
                support.requiredUserId(), LocalDateTime.now()) != 1) {
            throw versionConflictCategory(id);
        }
        return support.asMap(categoryView(id));
    }

    private Map<String, Object> createAssetValue(String key, AssetCreateDTO request) {
        validateReferences(request.getCategoryId(), request.getResponsibleUserId(),
                request.getProjectId(), request.getPurchaseSource(), request.getPurchaseSourceNote(),
                request.getPurchaseRequestId());
        String serialNo = trimToNull(request.getSerialNo());
        String normalized = normalizeSerial(serialNo);
        LocalDateTime now = LocalDateTime.now();
        Long actorId = support.requiredUserId();
        AssetRecord row = new AssetRecord();
        row.setAssetNo("AST-PENDING-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12));
        row.setName(request.getName().trim());
        row.setCategoryId(request.getCategoryId());
        row.setModel(trimToNull(request.getModel()));
        row.setSerialNo(serialNo);
        row.setNormalizedSerialNo(normalized);
        row.setLocation(request.getLocation().trim());
        row.setStatus("IN_STOCK");
        row.setResponsibleUserId(request.getResponsibleUserId());
        row.setPurchaseSource(request.getPurchaseSource());
        row.setPurchaseSourceNote(trimToNull(request.getPurchaseSourceNote()));
        row.setPurchaseRequestId(request.getPurchaseRequestId());
        row.setPurchaseDate(request.getPurchaseDate());
        row.setPurchasePrice(request.getPurchasePrice());
        row.setProjectId(request.getProjectId());
        row.setNotes(trimToNull(request.getNotes()));
        row.setVersion(1);
        row.setCreatedBy(actorId);
        row.setUpdatedBy(actorId);
        row.setCreateTime(now);
        row.setUpdateTime(now);
        try {
            mapper.insertAsset(row);
        } catch (DuplicateKeyException exception) {
            throw AssetApiException.serialDuplicate();
        }
        String assetNo = "AST-%d-%06d".formatted(LocalDate.now().getYear(), row.getId());
        mapper.updateAssetNo(row.getId(), assetNo);
        support.audit(key, row.getId(), "CREATE", null, null, "IN_STOCK",
                row.getProjectId(), null, null);
        return support.asMap(asset(row.getId()));
    }

    private Map<String, Object> convertFromInventoryValue(String key,
                                                          AssetFromInventoryDTO request) {
        InventoryIssueBatchRecord batch = inventoryIssueMapper.selectBatch(request.getBatchId());
        if (batch == null || !"AVAILABLE".equals(batch.getStatus())) {
            throw AssetApiException.batchNotFound();
        }
        Long componentId = batch.getComponentId();
        String reason = request.getReason().trim();
        LocalDateTime dbNow = inventoryIssueMapper.selectCurrentTimestamp();

        List<InventoryBalanceRecord> balances =
                procurementMapper.selectInventoryBalancesForUpdate(List.of(componentId));
        if (balances.isEmpty()) {
            throw AssetApiException.inventoryReservedStockProtected();
        }
        InventoryBalanceRecord balance = balances.get(0);
        List<InventoryIssueBatchRecord> locked =
                inventoryIssueMapper.selectBatchesForUpdateByIds(List.of(batch.getId()));
        if (locked.isEmpty()) {
            throw AssetApiException.batchNotFound();
        }
        InventoryIssueBatchRecord lockedBatch = locked.get(0);

        BigDecimal one = BigDecimal.ONE;
        if (inventoryIssueMapper.writeOffBalance(componentId, one, dbNow) != 1
                || inventoryIssueMapper.writeOffBatch(batch.getId(), one) != 1) {
            throw AssetApiException.inventoryReservedStockProtected();
        }

        BigDecimal before = balance.getOnHandQuantity();
        BigDecimal after = before.subtract(one);

        InventoryMovementRecord movement = new InventoryMovementRecord();
        movement.setMovementNo(number("MOV", dbNow.toLocalDate()));
        movement.setMovementType("ASSET_CONVERSION_OUT");
        movement.setComponentId(componentId);
        movement.setBatchId(batch.getId());
        movement.setSourceType("ASSET_CONVERSION_COMMAND");
        movement.setSourceId(-1L);
        movement.setQuantityDelta(one.negate());
        movement.setBalanceBefore(before);
        movement.setBalanceAfter(after);
        movement.setUnit(lockedBatch.getUnit());
        movement.setUnitCost(lockedBatch.getUnitCost());
        movement.setReason(reason);
        movement.setOperatorId(support.requiredUserId());
        movement.setOccurredAt(dbNow);
        movement.setRequestId(key);
        procurementMapper.insertInventoryMovementTyped(movement);

        AssetConversionCommandRecord command = new AssetConversionCommandRecord();
        command.setCommandNo(number("CNV", dbNow.toLocalDate()));
        command.setComponentId(componentId);
        command.setBatchId(batch.getId());
        command.setQuantity(one);
        command.setUnit(lockedBatch.getUnit());
        command.setReason(reason);
        command.setOperatorId(support.requiredUserId());
        command.setOccurredAt(dbNow);
        command.setMovementId(movement.getId());
        command.setRequestId(key);
        command.setCreatedBy(support.requiredUserId());
        command.setCreateTime(dbNow);
        mapper.insertAssetConversionCommand(command);
        procurementMapper.updateInventoryMovementSourceId(movement.getId(), command.getId());

        Long orderId = mapper.selectProcurementOrderIdByBatch(batch.getId());
        String purchaseSource;
        String purchaseSourceNote;
        Long purchaseRequestId;
        LocalDate purchaseDate;
        BigDecimal purchasePrice;
        if (orderId != null) {
            purchaseSource = "PURCHASE";
            purchaseSourceNote = null;
            purchaseRequestId = orderId;
            purchaseDate = null;
            purchasePrice = lockedBatch.getUnitCost() == null ? null
                    : lockedBatch.getUnitCost().setScale(2, RoundingMode.HALF_UP);
        } else {
            purchaseSource = trimToNull(request.getPurchaseSource());
            if (purchaseSource == null) {
                throw AssetApiException.conversionSourceRequired();
            }
            purchaseSourceNote = trimToNull(request.getPurchaseSourceNote());
            purchaseRequestId = request.getPurchaseRequestId();
            purchaseDate = request.getPurchaseDate();
            purchasePrice = request.getPurchasePrice();
        }
        validateReferences(request.getCategoryId(), request.getResponsibleUserId(),
                request.getProjectId(), purchaseSource, purchaseSourceNote, purchaseRequestId);

        LocalDateTime now = LocalDateTime.now();
        Long actorId = support.requiredUserId();
        String serialNo = trimToNull(request.getSerialNo());
        AssetRecord row = new AssetRecord();
        row.setAssetNo("AST-PENDING-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12));
        row.setName(request.getName().trim());
        row.setCategoryId(request.getCategoryId());
        row.setModel(trimToNull(request.getModel()));
        row.setSerialNo(serialNo);
        row.setNormalizedSerialNo(normalizeSerial(serialNo));
        row.setLocation(request.getLocation().trim());
        row.setStatus("IN_STOCK");
        row.setResponsibleUserId(request.getResponsibleUserId());
        row.setPurchaseSource(purchaseSource);
        row.setPurchaseSourceNote(purchaseSourceNote);
        row.setPurchaseRequestId(purchaseRequestId);
        row.setPurchaseDate(purchaseDate);
        row.setPurchasePrice(purchasePrice);
        row.setProjectId(request.getProjectId());
        row.setSourceInventoryBatchId(batch.getId());
        row.setSourceMovementId(movement.getId());
        row.setNotes(trimToNull(request.getNotes()));
        row.setVersion(1);
        row.setCreatedBy(actorId);
        row.setUpdatedBy(actorId);
        row.setCreateTime(now);
        row.setUpdateTime(now);
        try {
            mapper.insertAsset(row);
        } catch (DuplicateKeyException exception) {
            throw AssetApiException.serialDuplicate();
        }
        String assetNo = "AST-%d-%06d".formatted(LocalDate.now().getYear(), row.getId());
        mapper.updateAssetNo(row.getId(), assetNo);
        support.audit(key, row.getId(), "CREATE", reason, null, "IN_STOCK",
                row.getProjectId(), null, null);
        return support.asMap(asset(row.getId()));
    }

    private void validateReferences(Long categoryId, Long responsibleUserId, Long projectId,
                                    String purchaseSource, String purchaseSourceNote,
                                    Long purchaseRequestId) {
        AssetCategoryRecord category = mapper.selectCategoryById(categoryId);
        if (category == null || !"ACTIVE".equals(category.getStatus())) {
            throw AssetApiException.categoryInvalid("资产分类不存在或未启用");
        }
        if (mapper.countUserById(responsibleUserId) == 0) {
            throw AssetApiException.userInvalid();
        }
        if (projectId != null && mapper.countProjectById(projectId) == 0) {
            throw AssetApiException.projectInvalid();
        }
        if (!PURCHASE_SOURCES.contains(purchaseSource)) {
            throw AssetApiException.invalid();
        }
        if (!"PURCHASE".equals(purchaseSource)) {
            if (!StringUtils.hasText(purchaseSourceNote) || purchaseSourceNote.trim().length() < 1
                    || purchaseSourceNote.trim().length() > 500) {
                throw AssetApiException.invalid();
            }
        }
        if (purchaseRequestId != null && !"PURCHASE".equals(purchaseSource)) {
            throw AssetApiException.purchaseReferenceInvalid();
        }
    }

    private String normalizeSerial(String serialNo) {
        if (serialNo == null) {
            return null;
        }
        String normalized = serialNo.trim().toUpperCase(Locale.ROOT).replaceAll("\\s+", " ");
        return normalized.isEmpty() ? null : normalized;
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private String requiredDisplay(String value) {
        if (!StringUtils.hasText(value) || value.trim().length() < 2) {
            throw AssetApiException.invalid();
        }
        return value.trim();
    }

    private String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        if (!ASSET_STATUSES.contains(status)) {
            throw AssetApiException.invalid();
        }
        return status;
    }

    private void requireVersion(Integer current, Integer requested) {
        if (!current.equals(requested)) {
            throw AssetApiException.versionConflict(current);
        }
    }

    private AssetCategoryRecord requiredCategoryForUpdate(Long id) {
        AssetCategoryRecord current = mapper.selectCategoryForUpdate(id);
        if (current == null) {
            throw AssetApiException.categoryNotFound();
        }
        return current;
    }

    private AssetCategoryVO categoryView(Long id) {
        AssetCategoryRecord record = mapper.selectCategoryById(id);
        AssetCategoryVO view = new AssetCategoryVO();
        view.setId(record.getId());
        view.setCode(record.getCode());
        view.setName(record.getName());
        view.setParentId(record.getParentId());
        view.setStatus(record.getStatus());
        view.setSortOrder(record.getSortOrder());
        view.setVersion(record.getVersion());
        view.setCreateTime(record.getCreateTime());
        view.setUpdateTime(record.getUpdateTime());
        return view;
    }

    private AssetApiException versionConflictCategory(Long id) {
        AssetCategoryRecord current = mapper.selectCategoryById(id);
        return AssetApiException.versionConflict(current == null ? null : current.getVersion());
    }

    private AssetApiException versionConflictAsset(Long id) {
        AssetRecord current = mapper.selectAssetById(id);
        return AssetApiException.versionConflict(current == null ? null : current.getVersion());
    }

    private AssetApiException versionConflictLoanAndAsset(Long assetId, Long loanId) {
        AssetLoanRecord loan = mapper.selectAssetLoanById(loanId);
        AssetRecord asset = mapper.selectAssetById(assetId);
        Map<String, Object> versions = new LinkedHashMap<>();
        versions.put("loanVersion", loan == null ? null : loan.getVersion());
        versions.put("assetVersion", asset == null ? null : asset.getVersion());
        return AssetApiException.versionConflict(versions);
    }

    private AssetVO decorate(AssetVO view) {
        view.setAvailability(availability(view.getStatus()));
        view.setMediaIds(new ArrayList<>());
        view.setImageState(view.getPrimaryMediaId() == null ? "PLACEHOLDER" : "READY");
        view.setPlaceholderKey(placeholderKey(view));
        if (!access.canViewCost()) {
            view.setPurchaseSource(null);
            view.setPurchaseSourceNote(null);
            view.setPurchaseRequestId(null);
            view.setPurchaseDate(null);
            view.setPurchasePrice(null);
        }
        return view;
    }

    private String availability(String status) {
        return switch (status) {
            case "IN_STOCK" -> "AVAILABLE";
            default -> status;
        };
    }

    private String placeholderKey(AssetVO view) {
        String categoryCode = view.getCategoryCode() == null ? "ASSET" : view.getCategoryCode();
        char first = 'A';
        if (view.getAssetNo() != null) {
            for (char ch : view.getAssetNo().toCharArray()) {
                if (Character.isLetterOrDigit(ch)) {
                    first = Character.toUpperCase(ch);
                    break;
                }
            }
        }
        return "asset:" + categoryCode + ":" + first;
    }

    private String number(String prefix, LocalDate date) {
        String day = date.format(DateTimeFormatter.BASIC_ISO_DATE);
        int suffix = Math.floorMod(UUID.randomUUID().hashCode(), 1_000_000);
        return prefix + "-" + day + "-" + String.format(Locale.ROOT, "%06d", suffix);
    }
}
