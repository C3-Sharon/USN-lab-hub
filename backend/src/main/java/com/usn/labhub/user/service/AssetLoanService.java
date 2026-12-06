package com.usn.labhub.user.service;

import com.usn.labhub.user.asset.AssetAccessPolicy;
import com.usn.labhub.user.asset.AssetApiException;
import com.usn.labhub.user.asset.AssetSupport;
import com.usn.labhub.user.domain.dto.asset.AssetLoanCancelDTO;
import com.usn.labhub.user.domain.dto.asset.AssetLoanConfirmReturnDTO;
import com.usn.labhub.user.domain.dto.asset.AssetLoanCreateDTO;
import com.usn.labhub.user.domain.dto.asset.AssetLoanHandoverDTO;
import com.usn.labhub.user.domain.dto.asset.AssetLoanReturnRequestDTO;
import com.usn.labhub.user.domain.entity.asset.AssetLoanRecord;
import com.usn.labhub.user.domain.entity.asset.AssetMaintenanceRecord;
import com.usn.labhub.user.domain.entity.asset.AssetRecord;
import com.usn.labhub.user.domain.vo.asset.AssetLoanPageVO;
import com.usn.labhub.user.domain.vo.asset.AssetLoanVO;
import com.usn.labhub.user.domain.vo.asset.AssetVO;
import com.usn.labhub.user.mapper.AssetMapper;
import org.springframework.beans.BeanUtils;
import org.springframework.core.env.Environment;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class AssetLoanService {
    private static final Set<String> LOAN_STATUSES = Set.of(
            "REQUESTED", "BORROWED", "RETURN_REQUESTED", "RETURNED", "CANCELED", "LOST");
    private static final Set<String> RETURN_CONDITIONS = Set.of("NORMAL", "DAMAGED", "MISSING_PARTS");
    private static final Map<String, String> LOAN_SORTS = Map.of(
            "createTime", "l.create_time", "updateTime", "l.update_time",
            "dueAt", "l.due_at", "loanNo", "l.loan_no", "status", "l.status");

    private final AssetMapper mapper;
    private final AssetAccessPolicy access;
    private final AssetSupport support;
    private final Environment environment;

    public AssetLoanService(AssetMapper mapper, AssetAccessPolicy access, AssetSupport support,
                            Environment environment) {
        this.mapper = mapper;
        this.access = access;
        this.support = support;
        this.environment = environment;
    }

    @Transactional
    public Map<String, Object> createLoan(String key, AssetLoanCreateDTO request) {
        access.requireAccess();
        return support.idempotent("CREATE_ASSET_LOAN", key, request,
                () -> createLoanValue(key, request));
    }

    @Transactional
    public Map<String, Object> cancelLoan(Long loanId, String key, AssetLoanCancelDTO request) {
        access.requireAccess();
        return support.idempotent("CANCEL_ASSET_LOAN:" + loanId, key, request,
                () -> cancelLoanValue(loanId, key, request));
    }

    @Transactional
    public Map<String, Object> confirmHandover(Long loanId, String key,
                                               AssetLoanHandoverDTO request) {
        access.requireManage();
        return support.idempotent("HANDOVER_ASSET_LOAN:" + loanId, key, request,
                () -> confirmHandoverValue(loanId, key, request));
    }

    @Transactional
    public Map<String, Object> requestReturn(Long loanId, String key,
                                             AssetLoanReturnRequestDTO request) {
        access.requireAccess();
        return support.idempotent("REQUEST_RETURN_ASSET_LOAN:" + loanId, key, request,
                () -> requestReturnValue(loanId, key, request));
    }

    @Transactional
    public Map<String, Object> confirmReturn(Long loanId, String key,
                                             AssetLoanConfirmReturnDTO request) {
        access.requireManage();
        return support.idempotent("CONFIRM_RETURN_ASSET_LOAN:" + loanId, key, request,
                () -> confirmReturnValue(loanId, key, request));
    }

    public AssetLoanVO loan(Long loanId) {
        access.requireAccess();
        AssetLoanRecord record = mapper.selectAssetLoanById(loanId);
        if (record == null || !canViewLoan(record)) {
            throw AssetApiException.loanNotFound();
        }
        return loanView(record);
    }

    public AssetLoanPageVO loans(int page, int pageSize, String status, Long assetId,
                                 Long borrowerUserId, Long projectId, Boolean overdue,
                                 LocalDateTime dueAtFrom, LocalDateTime dueAtTo,
                                 String keyword, String sortBy, String sortOrder) {
        access.requireAccess();
        int normalizedPage = Math.max(page, 1);
        int normalizedPageSize = Math.min(Math.max(pageSize, 1), 100);
        String sortColumn = sortBy == null ? "l.update_time"
                : LOAN_SORTS.getOrDefault(sortBy, "l.update_time");
        String sortDirection = "DESC".equalsIgnoreCase(sortOrder) ? "DESC" : "ASC";
        String normalizedStatus = normalizeStatus(status);
        String normalizedKeyword = trimToNull(keyword);
        LocalDateTime now = mapper.selectCurrentTimestamp();
        long total = mapper.countAssetLoans(access.requiredUserId(), access.canViewAll(),
                normalizedStatus, assetId, borrowerUserId, projectId, overdue,
                dueAtFrom, dueAtTo, normalizedKeyword, now);
        List<AssetLoanRecord> rows = mapper.selectAssetLoans(access.requiredUserId(),
                access.canViewAll(), normalizedStatus, assetId, borrowerUserId, projectId,
                overdue, dueAtFrom, dueAtTo, normalizedKeyword, now,
                sortColumn, sortDirection, (normalizedPage - 1) * normalizedPageSize,
                normalizedPageSize);
        List<AssetLoanVO> items = new ArrayList<>();
        for (AssetLoanRecord row : rows) {
            items.add(loanView(row));
        }
        return new AssetLoanPageVO(total, normalizedPage, normalizedPageSize, items);
    }

    private Map<String, Object> createLoanValue(String key, AssetLoanCreateDTO request) {
        Long actorId = support.requiredUserId();
        AssetVO visible = mapper.selectAssetView(request.getAssetId(), actorId, access.canViewAll());
        if (visible == null) {
            throw AssetApiException.assetNotFound();
        }
        AssetRecord asset = mapper.selectAssetForUpdate(request.getAssetId());
        if (!"IN_STOCK".equals(asset.getStatus())) {
            throw AssetApiException.assetStateConflict();
        }
        LocalDateTime dbNow = mapper.selectCurrentTimestamp();
        if (!request.getDueAt().isAfter(dbNow)) {
            throw AssetApiException.dueAtInvalid();
        }

        Long borrowerUserId = resolveBorrower(actorId, request.getBorrowerUserId());
        String borrowerName = requiredUsername(borrowerUserId);
        validateProject(request.getProjectId(), asset.getProjectId());
        String projectName = request.getProjectId() == null ? null
                : mapper.selectProjectNameById(request.getProjectId());
        if (request.getProjectId() != null && projectName == null) {
            throw AssetApiException.projectInvalid();
        }

        AssetLoanRecord row = new AssetLoanRecord();
        row.setLoanNo(number("LOAN", dbNow.toLocalDate()));
        row.setAssetId(asset.getId());
        row.setAssetNo(asset.getAssetNo());
        row.setAssetName(asset.getName());
        row.setBorrowerUserId(borrowerUserId);
        row.setBorrowerName(borrowerName);
        row.setProjectId(request.getProjectId());
        row.setProjectName(projectName);
        row.setPurpose(request.getPurpose().trim());
        row.setDueAt(request.getDueAt());
        row.setStatus("REQUESTED");
        row.setVersion(1);
        row.setCreatedBy(actorId);
        row.setUpdatedBy(actorId);
        row.setCreateTime(dbNow);
        row.setUpdateTime(dbNow);
        try {
            mapper.insertAssetLoan(row);
        } catch (DuplicateKeyException exception) {
            throw AssetApiException.loanActiveExists();
        }
        support.audit(key, asset.getId(), "LOAN_CREATE", request.getPurpose(),
                asset.getStatus(), asset.getStatus(), request.getProjectId(), row.getId(), null);
        return support.asMap(loanView(mapper.selectAssetLoanById(row.getId())));
    }

    private Map<String, Object> cancelLoanValue(Long loanId, String key,
                                                AssetLoanCancelDTO request) {
        Long actorId = support.requiredUserId();
        AssetLoanRecord loan = requiredLoanForUpdate(loanId);
        if (!canCancel(actorId, loan)) {
            throw AssetApiException.operationDenied();
        }
        requireVersion(loan.getVersion(), request.getLoanVersion());
        if (!"REQUESTED".equals(loan.getStatus())) {
            throw AssetApiException.loanInvalidTransition();
        }
        LocalDateTime now = LocalDateTime.now();
        if (mapper.cancelAssetLoan(loanId, request.getLoanVersion(), request.getReason().trim(),
                actorId, now, actorId, now) != 1) {
            throw versionConflictLoan(loanId);
        }
        AssetRecord asset = mapper.selectAssetById(loan.getAssetId());
        support.audit(key, loan.getAssetId(), "LOAN_CANCEL", request.getReason(),
                asset.getStatus(), asset.getStatus(), loan.getProjectId(), loanId, null);
        return support.asMap(loanView(mapper.selectAssetLoanById(loanId)));
    }

    private Map<String, Object> confirmHandoverValue(Long loanId, String key,
                                                     AssetLoanHandoverDTO request) {
        AssetLoanRecord probe = mapper.selectAssetLoanById(loanId);
        if (probe == null) {
            throw AssetApiException.loanNotFound();
        }
        AssetRecord asset = mapper.selectAssetForUpdate(probe.getAssetId());
        AssetLoanRecord loan = mapper.selectAssetLoanForUpdate(loanId);
        if (loan == null) {
            throw AssetApiException.loanNotFound();
        }
        if (!loan.getVersion().equals(request.getLoanVersion())
                || !asset.getVersion().equals(request.getAssetVersion())) {
            throw versionConflictLoan(loanId, asset.getId());
        }
        if (!"REQUESTED".equals(loan.getStatus()) || !"IN_STOCK".equals(asset.getStatus())) {
            throw AssetApiException.assetStateConflict();
        }
        LocalDateTime now = LocalDateTime.now();
        if (mapper.updateAssetStatus(asset.getId(), request.getAssetVersion(),
                "IN_STOCK", "BORROWED", support.requiredUserId(), now) != 1) {
            throw versionConflictLoan(loanId, asset.getId());
        }
        if (mapper.handoverAssetLoan(loanId, request.getLoanVersion(),
                request.getCondition().trim(), support.requiredUserId(), now,
                support.requiredUserId(), now) != 1) {
            throw versionConflictLoan(loanId, asset.getId());
        }
        linkMedia(loanId, asset.getId(), request.getMediaIds(), "HANDOVER");
        support.audit(key, asset.getId(), "LOAN_HANDOVER", request.getCondition(),
                "IN_STOCK", "BORROWED", loan.getProjectId(), loanId, null);
        return handoverResult(loanId, asset.getId());
    }

    private Map<String, Object> requestReturnValue(Long loanId, String key,
                                                   AssetLoanReturnRequestDTO request) {
        Long actorId = support.requiredUserId();
        AssetLoanRecord loan = requiredLoanForUpdate(loanId);
        if (!canRequestReturn(actorId, loan)) {
            throw AssetApiException.operationDenied();
        }
        requireVersion(loan.getVersion(), request.getLoanVersion());
        if (!"BORROWED".equals(loan.getStatus())) {
            throw AssetApiException.loanInvalidTransition();
        }
        if (!RETURN_CONDITIONS.contains(request.getCondition())) {
            throw AssetApiException.invalid();
        }
        String note = trimToNull(request.getNote());
        if (!"NORMAL".equals(request.getCondition()) && (note == null || note.length() < 2)) {
            throw AssetApiException.returnConditionRequired();
        }
        LocalDateTime now = LocalDateTime.now();
        if (mapper.requestReturnAssetLoan(loanId, request.getLoanVersion(),
                request.getCondition(), note, now, actorId, now) != 1) {
            throw versionConflictLoan(loanId);
        }
        linkMedia(loanId, loan.getAssetId(), request.getMediaIds(), "RETURN");
        AssetRecord asset = mapper.selectAssetById(loan.getAssetId());
        support.audit(key, loan.getAssetId(), "LOAN_RETURN_REQUEST", request.getCondition(),
                asset.getStatus(), asset.getStatus(), loan.getProjectId(), loanId, null);
        return support.asMap(loanView(mapper.selectAssetLoanById(loanId)));
    }

    private Map<String, Object> confirmReturnValue(Long loanId, String key,
                                                   AssetLoanConfirmReturnDTO request) {
        AssetLoanRecord probe = mapper.selectAssetLoanById(loanId);
        if (probe == null) {
            throw AssetApiException.loanNotFound();
        }
        AssetRecord asset = mapper.selectAssetForUpdate(probe.getAssetId());
        AssetLoanRecord loan = mapper.selectAssetLoanForUpdate(loanId);
        if (loan == null) {
            throw AssetApiException.loanNotFound();
        }
        if (!loan.getVersion().equals(request.getLoanVersion())
                || !asset.getVersion().equals(request.getAssetVersion())) {
            throw versionConflictLoan(loanId, asset.getId());
        }
        if (!"RETURN_REQUESTED".equals(loan.getStatus())) {
            throw AssetApiException.loanInvalidTransition();
        }
        if (!"BORROWED".equals(asset.getStatus())) {
            throw AssetApiException.assetStateConflict();
        }
        String acceptedCondition = request.getAcceptedCondition();
        String acceptedNote = trimToNull(request.getAcceptedNote());
        if (!"NORMAL".equals(acceptedCondition) && acceptedNote == null) {
            throw AssetApiException.returnConditionRequired();
        }
        if ("NORMAL".equals(acceptedCondition)
                && !acceptedCondition.equals(loan.getReturnReportCondition()) && acceptedNote == null) {
            throw AssetApiException.returnConditionRequired();
        }

        String targetStatus = "NORMAL".equals(acceptedCondition) ? "IN_STOCK" : "MAINTENANCE";
        LocalDateTime now = LocalDateTime.now();
        Long actorId = support.requiredUserId();
        if (mapper.updateAssetStatus(asset.getId(), request.getAssetVersion(),
                "BORROWED", targetStatus, actorId, now) != 1) {
            throw versionConflictLoan(loanId, asset.getId());
        }
        if (mapper.confirmReturnAssetLoan(loanId, request.getLoanVersion(),
                acceptedCondition, acceptedNote, actorId, now, actorId, now) != 1) {
            throw versionConflictLoan(loanId, asset.getId());
        }
        Long maintenanceId = null;
        if (!"NORMAL".equals(acceptedCondition)) {
            maintenanceId = createMaintenanceFromReturn(asset, loan, acceptedCondition,
                    acceptedNote, actorId, now);
            failIfConfigured("AFTER_MAINTENANCE_CREATED", null);
        }
        linkMedia(loanId, asset.getId(), request.getMediaIds(), "RETURN");
        support.audit(key, asset.getId(),
                "NORMAL".equals(acceptedCondition) ? "LOAN_RETURN" : "LOAN_RETURN_DAMAGED",
                acceptedCondition, "BORROWED", targetStatus,
                loan.getProjectId(), loanId, maintenanceId);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("loanId", loanId);
        result.put("loanNo", loan.getLoanNo());
        result.put("loanStatus", "RETURNED");
        result.put("loanVersion", loan.getVersion() + 1);
        result.put("assetId", asset.getId());
        result.put("assetStatus", targetStatus);
        result.put("assetVersion", asset.getVersion() + 1);
        if (maintenanceId != null) {
            result.put("maintenanceId", maintenanceId);
        }
        result.put("overdue", loan.getDueAt() != null && now.isAfter(loan.getDueAt()));
        return result;
    }

    private void failIfConfigured(String point, String requestedPoint) {
        String configured = environment.getProperty("usnhub.asset.test-fault-point");
        if (Arrays.asList(environment.getActiveProfiles()).contains("test")
                && (point.equals(configured) || point.equals(requestedPoint))) {
            throw AssetApiException.assetTransactionFailed();
        }
    }

    private Long createMaintenanceFromReturn(AssetRecord asset, AssetLoanRecord loan,
                                             String acceptedCondition, String acceptedNote,
                                             Long actorId, LocalDateTime now) {
        String problem = "归还验收异常(" + acceptedCondition + ")"
                + (acceptedNote == null ? "" : "：" + acceptedNote);
        if (problem.length() < 2) {
            problem = "归还验收异常";
        }
        AssetMaintenanceRecord maintenance = new AssetMaintenanceRecord();
        maintenance.setMaintenanceNo(number("MNT", now.toLocalDate()));
        maintenance.setAssetId(asset.getId());
        maintenance.setAssetNo(asset.getAssetNo());
        maintenance.setAssetName(asset.getName());
        maintenance.setType("REPAIR");
        maintenance.setStatus("CREATED");
        maintenance.setReportedBy(actorId);
        maintenance.setReportedAt(now);
        maintenance.setProblemDescription(problem);
        maintenance.setSourceLoanId(loan.getId());
        maintenance.setVersion(1);
        maintenance.setCreatedBy(actorId);
        maintenance.setUpdatedBy(actorId);
        maintenance.setCreateTime(now);
        maintenance.setUpdateTime(now);
        mapper.insertAssetMaintenance(maintenance);
        return maintenance.getId();
    }

    private Map<String, Object> handoverResult(Long loanId, Long assetId) {
        AssetLoanRecord loan = mapper.selectAssetLoanById(loanId);
        AssetRecord asset = mapper.selectAssetById(assetId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("loanId", loanId);
        result.put("loanNo", loan.getLoanNo());
        result.put("loanStatus", loan.getStatus());
        result.put("loanVersion", loan.getVersion());
        result.put("assetId", assetId);
        result.put("assetStatus", asset.getStatus());
        result.put("assetVersion", asset.getVersion());
        result.put("overdue", deriveOverdue(loan.getStatus(), loan.getDueAt(),
                mapper.selectCurrentTimestamp()));
        return result;
    }

    private void linkMedia(Long loanId, Long assetId, List<Long> mediaIds, String role) {
        List<Long> ids = mediaIds == null ? List.of() : mediaIds;
        if (ids.isEmpty()) {
            return;
        }
        if (ids.size() > 5) {
            throw AssetApiException.invalid();
        }
        if (mapper.countReadyAssetMedia(assetId, ids) != ids.size()) {
            throw AssetApiException.invalid();
        }
        for (Long mediaId : ids) {
            mapper.insertAssetLoanMedia(loanId, mediaId, role);
        }
    }

    private AssetLoanRecord requiredLoanForUpdate(Long loanId) {
        AssetLoanRecord loan = mapper.selectAssetLoanForUpdate(loanId);
        if (loan == null || !canViewLoan(loan)) {
            throw AssetApiException.loanNotFound();
        }
        return loan;
    }

    private boolean canViewLoan(AssetLoanRecord loan) {
        if (access.canViewAll()) {
            return true;
        }
        Long actorId = support.requiredUserId();
        if (loan.getBorrowerUserId().equals(actorId)) {
            return true;
        }
        if (loan.getProjectId() == null) {
            return true;
        }
        return mapper.countProjectMember(loan.getProjectId(), actorId) > 0;
    }

    private boolean canCancel(Long actorId, AssetLoanRecord loan) {
        return loan.getBorrowerUserId().equals(actorId) || access.isAdmin();
    }

    private boolean canRequestReturn(Long actorId, AssetLoanRecord loan) {
        return access.canManage() || loan.getBorrowerUserId().equals(actorId);
    }

    private Long resolveBorrower(Long actorId, Long requestedBorrower) {
        if (requestedBorrower == null) {
            return actorId;
        }
        if (!requestedBorrower.equals(actorId) && !access.isAdmin()) {
            throw AssetApiException.operationDenied();
        }
        return requestedBorrower;
    }

    private String requiredUsername(Long userId) {
        String username = mapper.selectUsernameById(userId);
        if (!StringUtils.hasText(username)) {
            throw AssetApiException.userInvalid();
        }
        return username;
    }

    private void validateProject(Long projectId, Long assetProjectId) {
        if (projectId == null) {
            return;
        }
        if (mapper.countProjectById(projectId) == 0) {
            throw AssetApiException.projectInvalid();
        }
        if (assetProjectId != null && !assetProjectId.equals(projectId)) {
            throw AssetApiException.projectInvalid();
        }
    }

    private AssetLoanVO loanView(AssetLoanRecord record) {
        AssetLoanVO vo = new AssetLoanVO();
        BeanUtils.copyProperties(record, vo);
        LocalDateTime now = mapper.selectCurrentTimestamp();
        boolean overdue = deriveOverdue(record.getStatus(), record.getDueAt(), now);
        vo.setOverdue(overdue);
        vo.setOverdueDurationMinutes(overdue
                ? Math.max(0, Duration.between(record.getDueAt(), now).toMinutes()) : null);
        vo.setHandoverMediaIds(mapper.selectLoanMediaIds(record.getId(), "HANDOVER"));
        vo.setReturnMediaIds(mapper.selectLoanMediaIds(record.getId(), "RETURN"));
        return vo;
    }

    private boolean deriveOverdue(String status, LocalDateTime dueAt, LocalDateTime now) {
        return ("BORROWED".equals(status) || "RETURN_REQUESTED".equals(status))
                && dueAt != null && now.isAfter(dueAt);
    }

    private void requireVersion(Integer current, Integer requested) {
        if (!current.equals(requested)) {
            throw AssetApiException.versionConflict(current);
        }
    }

    private AssetApiException versionConflictLoan(Long loanId) {
        AssetLoanRecord current = mapper.selectAssetLoanById(loanId);
        return AssetApiException.versionConflict(
                current == null ? null : current.getVersion());
    }

    private AssetApiException versionConflictLoan(Long loanId, Long assetId) {
        AssetLoanRecord loan = mapper.selectAssetLoanById(loanId);
        AssetRecord asset = mapper.selectAssetById(assetId);
        Map<String, Object> versions = new LinkedHashMap<>();
        versions.put("loanVersion", loan == null ? null : loan.getVersion());
        versions.put("assetVersion", asset == null ? null : asset.getVersion());
        return AssetApiException.versionConflict(versions);
    }

    private String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        if (!LOAN_STATUSES.contains(status)) {
            throw AssetApiException.invalid();
        }
        return status;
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
