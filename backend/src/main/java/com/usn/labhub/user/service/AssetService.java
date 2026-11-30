package com.usn.labhub.user.service;

import com.usn.labhub.user.asset.AssetAccessPolicy;
import com.usn.labhub.user.asset.AssetApiException;
import com.usn.labhub.user.asset.AssetSupport;
import com.usn.labhub.user.domain.dto.asset.AssetCategoryCreateDTO;
import com.usn.labhub.user.domain.dto.asset.AssetCategoryStatusDTO;
import com.usn.labhub.user.domain.dto.asset.AssetCategoryUpdateDTO;
import com.usn.labhub.user.domain.dto.asset.AssetCreateDTO;
import com.usn.labhub.user.domain.dto.asset.AssetUpdateDTO;
import com.usn.labhub.user.domain.entity.asset.AssetCategoryRecord;
import com.usn.labhub.user.domain.entity.asset.AssetRecord;
import com.usn.labhub.user.domain.vo.asset.AssetCategoryVO;
import com.usn.labhub.user.domain.vo.asset.AssetPageVO;
import com.usn.labhub.user.domain.vo.asset.AssetVO;
import com.usn.labhub.user.mapper.AssetMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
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
    private final AssetAccessPolicy access;
    private final AssetSupport support;

    public AssetService(AssetMapper mapper, AssetAccessPolicy access, AssetSupport support) {
        this.mapper = mapper;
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
}
