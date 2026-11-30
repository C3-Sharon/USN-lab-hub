package com.usn.labhub.user.service;

import com.usn.labhub.user.asset.AssetAccessPolicy;
import com.usn.labhub.user.asset.AssetApiException;
import com.usn.labhub.user.asset.AssetSupport;
import com.usn.labhub.user.domain.dto.asset.AssetMaintenanceCancelDTO;
import com.usn.labhub.user.domain.dto.asset.AssetMaintenanceCompleteDTO;
import com.usn.labhub.user.domain.dto.asset.AssetMaintenanceCreateDTO;
import com.usn.labhub.user.domain.dto.asset.AssetMaintenanceStartDTO;
import com.usn.labhub.user.domain.entity.asset.AssetMaintenanceRecord;
import com.usn.labhub.user.domain.entity.asset.AssetRecord;
import com.usn.labhub.user.domain.vo.asset.AssetMaintenancePageVO;
import com.usn.labhub.user.domain.vo.asset.AssetMaintenanceVO;
import com.usn.labhub.user.mapper.AssetMapper;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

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
public class AssetMaintenanceService {
    private static final Set<String> MAINTENANCE_STATUSES = Set.of(
            "CREATED", "IN_PROGRESS", "COMPLETED", "CANCELED");
    private static final Set<String> MAINTENANCE_TYPES = Set.of(
            "REPAIR", "MAINTENANCE", "INSPECTION");
    private static final Map<String, String> MAINTENANCE_SORTS = Map.of(
            "createTime", "m.create_time", "updateTime", "m.update_time",
            "maintenanceNo", "m.maintenance_no", "status", "m.status");

    private final AssetMapper mapper;
    private final AssetAccessPolicy access;
    private final AssetSupport support;

    public AssetMaintenanceService(AssetMapper mapper, AssetAccessPolicy access,
                                   AssetSupport support) {
        this.mapper = mapper;
        this.access = access;
        this.support = support;
    }

    @Transactional
    public Map<String, Object> createMaintenance(String key, AssetMaintenanceCreateDTO request) {
        access.requireAccess();
        return support.idempotent("CREATE_ASSET_MAINTENANCE", key, request,
                () -> createMaintenanceValue(key, request));
    }

    @Transactional
    public Map<String, Object> startMaintenance(Long id, String key,
                                                AssetMaintenanceStartDTO request) {
        access.requireManage();
        return support.idempotent("START_ASSET_MAINTENANCE:" + id, key, request,
                () -> startMaintenanceValue(id, key, request));
    }

    @Transactional
    public Map<String, Object> completeMaintenance(Long id, String key,
                                                   AssetMaintenanceCompleteDTO request) {
        access.requireManage();
        return support.idempotent("COMPLETE_ASSET_MAINTENANCE:" + id, key, request,
                () -> completeMaintenanceValue(id, key, request));
    }

    @Transactional
    public Map<String, Object> cancelMaintenance(Long id, String key,
                                                 AssetMaintenanceCancelDTO request) {
        access.requireManage();
        return support.idempotent("CANCEL_ASSET_MAINTENANCE:" + id, key, request,
                () -> cancelMaintenanceValue(id, key, request));
    }

    public AssetMaintenanceVO maintenance(Long id) {
        access.requireAccess();
        AssetMaintenanceRecord record = mapper.selectAssetMaintenanceById(id);
        if (record == null || !canViewAsset(record.getAssetId())) {
            throw AssetApiException.maintenanceNotFound();
        }
        return maintenanceView(record);
    }

    public AssetMaintenancePageVO maintenances(int page, int pageSize, String status,
                                               Long assetId, String type, String keyword,
                                               String sortBy, String sortOrder) {
        access.requireAccess();
        int normalizedPage = Math.max(page, 1);
        int normalizedPageSize = Math.min(Math.max(pageSize, 1), 100);
        String sortColumn = sortBy == null ? "m.update_time"
                : MAINTENANCE_SORTS.getOrDefault(sortBy, "m.update_time");
        String sortDirection = "DESC".equalsIgnoreCase(sortOrder) ? "DESC" : "ASC";
        String normalizedStatus = normalizeStatus(status);
        String normalizedType = normalizeType(type);
        String normalizedKeyword = trimToNull(keyword);
        long total = mapper.countAssetMaintenances(access.requiredUserId(), access.canViewAll(),
                normalizedStatus, assetId, normalizedType, normalizedKeyword);
        List<AssetMaintenanceRecord> rows = mapper.selectAssetMaintenances(
                access.requiredUserId(), access.canViewAll(), normalizedStatus, assetId,
                normalizedType, normalizedKeyword, sortColumn, sortDirection,
                (normalizedPage - 1) * normalizedPageSize, normalizedPageSize);
        List<AssetMaintenanceVO> items = new ArrayList<>();
        for (AssetMaintenanceRecord row : rows) {
            items.add(maintenanceView(row));
        }
        return new AssetMaintenancePageVO(total, normalizedPage, normalizedPageSize, items);
    }

    private Map<String, Object> createMaintenanceValue(String key,
                                                       AssetMaintenanceCreateDTO request) {
        Long actorId = support.requiredUserId();
        if (mapper.selectAssetView(request.getAssetId(), actorId, access.canViewAll()) == null) {
            throw AssetApiException.assetNotFound();
        }
        AssetRecord asset = mapper.selectAssetForUpdate(request.getAssetId());
        if (!"IN_STOCK".equals(asset.getStatus())) {
            throw AssetApiException.assetStateConflict();
        }
        requireVersion(asset.getVersion(), request.getAssetVersion());

        LocalDateTime now = LocalDateTime.now();
        AssetMaintenanceRecord row = new AssetMaintenanceRecord();
        row.setMaintenanceNo(number("MNT", now.toLocalDate()));
        row.setAssetId(asset.getId());
        row.setAssetNo(asset.getAssetNo());
        row.setAssetName(asset.getName());
        row.setType(request.getType());
        row.setStatus("CREATED");
        row.setReportedBy(actorId);
        row.setReportedAt(now);
        row.setProblemDescription(request.getProblemDescription().trim());
        row.setVersion(1);
        row.setCreatedBy(actorId);
        row.setUpdatedBy(actorId);
        row.setCreateTime(now);
        row.setUpdateTime(now);
        try {
            mapper.insertAssetMaintenance(row);
        } catch (DuplicateKeyException exception) {
            throw AssetApiException.maintenanceActiveExists();
        }
        if (mapper.updateAssetStatus(asset.getId(), request.getAssetVersion(),
                "IN_STOCK", "MAINTENANCE", actorId, now) != 1) {
            throw AssetApiException.versionConflict(asset.getVersion());
        }
        linkMedia(row.getId(), asset.getId(), request.getMediaIds());
        support.audit(key, asset.getId(), "MAINTENANCE_CREATE", request.getProblemDescription(),
                "IN_STOCK", "MAINTENANCE", asset.getProjectId(), null, row.getId());
        return support.asMap(maintenanceView(mapper.selectAssetMaintenanceById(row.getId())));
    }

    private Map<String, Object> startMaintenanceValue(Long id, String key,
                                                      AssetMaintenanceStartDTO request) {
        AssetMaintenanceRecord probe = mapper.selectAssetMaintenanceById(id);
        if (probe == null) {
            throw AssetApiException.maintenanceNotFound();
        }
        AssetRecord asset = mapper.selectAssetForUpdate(probe.getAssetId());
        AssetMaintenanceRecord current = mapper.selectAssetMaintenanceForUpdate(id);
        if (current == null || !canViewAsset(current.getAssetId())) {
            throw AssetApiException.maintenanceNotFound();
        }
        if (!current.getVersion().equals(request.getVersion())
                || !asset.getVersion().equals(request.getAssetVersion())) {
            throw versionConflictMaintenance(id, asset.getId());
        }
        if (!"CREATED".equals(current.getStatus()) || !"MAINTENANCE".equals(asset.getStatus())) {
            throw AssetApiException.maintenanceInvalidTransition();
        }
        String assignedName = requiredUsername(request.getAssignedToUserId());
        LocalDateTime now = LocalDateTime.now();
        Long actorId = support.requiredUserId();
        if (mapper.startAssetMaintenance(id, request.getVersion(), request.getAssignedToUserId(),
                assignedName, actorId, now, actorId, now) != 1) {
            throw versionConflictMaintenance(id, asset.getId());
        }
        support.audit(key, asset.getId(), "MAINTENANCE_START", null,
                "MAINTENANCE", "MAINTENANCE", asset.getProjectId(), null, id);
        return support.asMap(maintenanceView(mapper.selectAssetMaintenanceById(id)));
    }

    private Map<String, Object> completeMaintenanceValue(Long id, String key,
                                                         AssetMaintenanceCompleteDTO request) {
        AssetMaintenanceRecord probe = mapper.selectAssetMaintenanceById(id);
        if (probe == null) {
            throw AssetApiException.maintenanceNotFound();
        }
        AssetRecord asset = mapper.selectAssetForUpdate(probe.getAssetId());
        AssetMaintenanceRecord current = mapper.selectAssetMaintenanceForUpdate(id);
        if (current == null || !canViewAsset(current.getAssetId())) {
            throw AssetApiException.maintenanceNotFound();
        }
        if (!current.getVersion().equals(request.getVersion())
                || !asset.getVersion().equals(request.getAssetVersion())) {
            throw versionConflictMaintenance(id, asset.getId());
        }
        if (!"IN_PROGRESS".equals(current.getStatus())
                || !"MAINTENANCE".equals(asset.getStatus())) {
            throw AssetApiException.maintenanceInvalidTransition();
        }
        if ("RETIRED".equals(request.getDisposition()) && !access.isAdmin()) {
            throw AssetApiException.maintenanceDenied();
        }
        if (!"IN_STOCK".equals(request.getDisposition())
                && !"RETIRED".equals(request.getDisposition())) {
            throw AssetApiException.maintenanceDispositionInvalid();
        }

        LocalDateTime now = LocalDateTime.now();
        Long actorId = support.requiredUserId();
        if (mapper.completeAssetMaintenance(id, request.getVersion(), request.getCost(),
                request.getResult(), request.getDisposition(), request.getResultNote().trim(),
                actorId, now, actorId, now) != 1) {
            throw versionConflictMaintenance(id, asset.getId());
        }
        if (mapper.updateAssetStatus(asset.getId(), request.getAssetVersion(),
                "MAINTENANCE", request.getDisposition(), actorId, now) != 1) {
            throw versionConflictMaintenance(id, asset.getId());
        }
        linkMedia(id, asset.getId(), request.getMediaIds());
        support.audit(key, asset.getId(), "MAINTENANCE_COMPLETE", request.getResult(),
                "MAINTENANCE", request.getDisposition(), asset.getProjectId(), null, id);
        return support.asMap(maintenanceView(mapper.selectAssetMaintenanceById(id)));
    }

    private Map<String, Object> cancelMaintenanceValue(Long id, String key,
                                                       AssetMaintenanceCancelDTO request) {
        AssetMaintenanceRecord probe = mapper.selectAssetMaintenanceById(id);
        if (probe == null) {
            throw AssetApiException.maintenanceNotFound();
        }
        AssetRecord asset = mapper.selectAssetForUpdate(probe.getAssetId());
        AssetMaintenanceRecord current = mapper.selectAssetMaintenanceForUpdate(id);
        if (current == null || !canViewAsset(current.getAssetId())) {
            throw AssetApiException.maintenanceNotFound();
        }
        if (!current.getVersion().equals(request.getVersion())
                || !asset.getVersion().equals(request.getAssetVersion())) {
            throw versionConflictMaintenance(id, asset.getId());
        }
        if (!"CREATED".equals(current.getStatus()) || !"MAINTENANCE".equals(asset.getStatus())) {
            throw AssetApiException.maintenanceInvalidTransition();
        }
        LocalDateTime now = LocalDateTime.now();
        Long actorId = support.requiredUserId();
        if (mapper.cancelAssetMaintenance(id, request.getVersion(),
                request.getReason().trim(), actorId, now) != 1) {
            throw versionConflictMaintenance(id, asset.getId());
        }
        if (mapper.updateAssetStatus(asset.getId(), request.getAssetVersion(),
                "MAINTENANCE", "IN_STOCK", actorId, now) != 1) {
            throw versionConflictMaintenance(id, asset.getId());
        }
        support.audit(key, asset.getId(), "MAINTENANCE_CANCEL", request.getReason(),
                "MAINTENANCE", "IN_STOCK", asset.getProjectId(), null, id);
        return support.asMap(maintenanceView(mapper.selectAssetMaintenanceById(id)));
    }

    private AssetMaintenanceVO maintenanceView(AssetMaintenanceRecord record) {
        AssetMaintenanceVO vo = new AssetMaintenanceVO();
        BeanUtils.copyProperties(record, vo);
        vo.setMediaIds(mapper.selectMaintenanceMediaIds(record.getId()));
        return vo;
    }

    private boolean canViewAsset(Long assetId) {
        if (access.canViewAll()) {
            return true;
        }
        return mapper.selectAssetView(assetId, access.requiredUserId(), false) != null;
    }

    private void linkMedia(Long maintenanceId, Long assetId, List<Long> mediaIds) {
        List<Long> ids = mediaIds == null ? List.of() : mediaIds;
        if (ids.isEmpty()) {
            return;
        }
        if (ids.size() > 10 || mapper.countReadyAssetMedia(assetId, ids) != ids.size()) {
            throw AssetApiException.invalid();
        }
        for (Long mediaId : ids) {
            mapper.insertAssetMaintenanceMedia(maintenanceId, mediaId);
        }
    }

    private AssetApiException versionConflictMaintenance(Long maintenanceId, Long assetId) {
        AssetMaintenanceRecord maintenance = mapper.selectAssetMaintenanceById(maintenanceId);
        AssetRecord asset = mapper.selectAssetById(assetId);
        Map<String, Object> versions = new LinkedHashMap<>();
        versions.put("maintenanceVersion", maintenance == null ? null : maintenance.getVersion());
        versions.put("assetVersion", asset == null ? null : asset.getVersion());
        return AssetApiException.versionConflict(versions);
    }

    private void requireVersion(Integer current, Integer requested) {
        if (!current.equals(requested)) {
            throw AssetApiException.versionConflict(current);
        }
    }

    private String requiredUsername(Long userId) {
        String username = mapper.selectUsernameById(userId);
        if (!StringUtils.hasText(username)) {
            throw AssetApiException.userInvalid();
        }
        return username;
    }

    private String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        if (!MAINTENANCE_STATUSES.contains(status)) {
            throw AssetApiException.invalid();
        }
        return status;
    }

    private String normalizeType(String type) {
        if (type == null || type.isBlank()) {
            return null;
        }
        if (!MAINTENANCE_TYPES.contains(type)) {
            throw AssetApiException.invalid();
        }
        return type;
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private String number(String prefix, LocalDate date) {
        String day = date.format(DateTimeFormatter.BASIC_ISO_DATE);
        int suffix = Math.floorMod(UUID.randomUUID().hashCode(), 1_000_000);
        return prefix + "-" + day + "-" + String.format(Locale.ROOT, "%06d", suffix);
    }
}
