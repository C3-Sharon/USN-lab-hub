package com.usn.labhub.user.service;

import com.usn.labhub.user.common.utils.UserContext;
import com.usn.labhub.user.domain.dto.fabrication.BomCreateDTO;
import com.usn.labhub.user.domain.dto.fabrication.BomLineCreateDTO;
import com.usn.labhub.user.domain.entity.fabrication.HardwareBomLineRecord;
import com.usn.labhub.user.domain.entity.fabrication.HardwareBomRecord;
import com.usn.labhub.user.domain.entity.hardware.HardwareProductRecord;
import com.usn.labhub.user.domain.entity.hardware.HardwareProjectContext;
import com.usn.labhub.user.domain.entity.hardware.HardwareVersionRecord;
import com.usn.labhub.user.domain.vo.fabrication.HardwareBomLineVO;
import com.usn.labhub.user.domain.vo.fabrication.HardwareBomVO;
import com.usn.labhub.user.fabrication.FabricationApiException;
import com.usn.labhub.user.fabrication.FabricationStateMachine;
import com.usn.labhub.user.hardware.HardwareAccessPolicy;
import com.usn.labhub.user.hardware.HardwareStateMachine;
import com.usn.labhub.user.hardware.HardwareSupport;
import com.usn.labhub.user.mapper.FabricationMapper;
import com.usn.labhub.user.mapper.HardwareMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class FabricationService {

    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{1,40}$");
    private static final Set<String> READ_ONLY_PROJECT_STATUSES =
            Set.of("PAUSED", "COMPLETED", "ARCHIVED");

    private final HardwareMapper hardwareMapper;
    private final FabricationMapper fabricationMapper;
    private final HardwareAccessPolicy accessPolicy;
    private final HardwareSupport support;

    public FabricationService(HardwareMapper hardwareMapper, FabricationMapper fabricationMapper,
                              HardwareAccessPolicy accessPolicy, HardwareSupport support) {
        this.hardwareMapper = hardwareMapper;
        this.fabricationMapper = fabricationMapper;
        this.accessPolicy = accessPolicy;
        this.support = support;
    }

    public List<HardwareBomVO> listBoms(Long projectId, Long productId, Long versionId) {
        requireReadContext(projectId);
        requireVersionChain(projectId, productId, versionId, false);
        return fabricationMapper.selectBomsByVersion(versionId).stream()
                .map(bom -> toBomVO(bom, projectId))
                .toList();
    }

    public HardwareBomVO getBom(Long projectId, Long productId, Long versionId, Long bomId) {
        requireReadContext(projectId);
        requireVersionChain(projectId, productId, versionId, false);
        HardwareBomRecord bom = fabricationMapper.selectBomById(bomId);
        if (bom == null || !versionId.equals(bom.getHardwareVersionId())) {
            throw FabricationApiException.notFound();
        }
        return toBomVO(bom, projectId);
    }

    @Transactional
    public Map<String, Object> createBom(Long projectId, Long productId, Long versionId,
                                         BomCreateDTO request, String idempotencyKey) {
        requireManageContext(projectId);
        return support.idempotent("W51_CREATE_BOM", idempotencyKey, request, () -> {
            Long actorId = requiredUserId();
            requireVersionChain(projectId, productId, versionId, true);

            List<BomLineCreateDTO> lines = validateLines(request);
            LocalDateTime now = LocalDateTime.now();
            HardwareBomRecord bom = new HardwareBomRecord();
            bom.setHardwareVersionId(versionId);
            bom.setBomVersion(request.getBomVersion().trim());
            bom.setNormalizedBomVersion(normalizeCode(request.getBomVersion()));
            bom.setStatus(FabricationStateMachine.BOM_DRAFT);
            bom.setVersion(0L);
            bom.setCreatedBy(actorId);
            bom.setUpdatedBy(actorId);
            bom.setCreateTime(now);
            bom.setUpdateTime(now);
            try {
                fabricationMapper.insertBom(bom);
            } catch (DuplicateKeyException exception) {
                throw FabricationApiException.duplicate();
            }

            for (BomLineCreateDTO line : lines) {
                HardwareBomLineRecord record = new HardwareBomLineRecord();
                record.setBomId(bom.getId());
                record.setComponentId(line.getComponentId());
                record.setQuantity(line.getQuantity());
                record.setUnit(line.getUnit().trim());
                record.setDesignators(trimToNull(line.getDesignators()));
                record.setNote(trimToNull(line.getNote()));
                record.setCreateTime(now);
                record.setUpdateTime(now);
                fabricationMapper.insertBomLine(record);
            }
            return toBomVO(bom, projectId);
        });
    }

    @Transactional
    public Map<String, Object> publishBom(Long projectId, Long productId, Long versionId,
                                          Long bomId, String idempotencyKey, String ifMatch) {
        requirePrivilegedContext(projectId);
        return support.idempotent("W51_PUBLISH_BOM", idempotencyKey,
                Map.of("bomId", bomId), () -> {
                    Long actorId = requiredUserId();
                    requireVersionChain(projectId, productId, versionId, true);
                    HardwareBomRecord bom = fabricationMapper.selectBomForUpdate(bomId);
                    if (bom == null || !versionId.equals(bom.getHardwareVersionId())) {
                        throw FabricationApiException.notFound();
                    }
                    support.requireIfMatch(ifMatch, bom.getVersion());
                    if (!FabricationStateMachine.BOM_DRAFT.equals(bom.getStatus())) {
                        throw FabricationApiException.immutable();
                    }
                    int updated = fabricationMapper.updateBomStatus(
                            bomId, bom.getVersion(),
                            FabricationStateMachine.BOM_DRAFT, FabricationStateMachine.BOM_PUBLISHED,
                            actorId, LocalDateTime.now());
                    if (updated != 1) {
                        throw FabricationApiException.staleVersion();
                    }
                    return toBomVO(fabricationMapper.selectBomById(bomId), projectId);
                });
    }

    private List<BomLineCreateDTO> validateLines(BomCreateDTO request) {
        List<BomLineCreateDTO> lines = request.getLines();
        if (lines == null || lines.isEmpty() || lines.size() > 500) {
            throw FabricationApiException.invalidParameter("BOM 行数须在 1..500");
        }
        Set<Long> componentIds = new HashSet<>();
        Set<String> designatorKeys = new HashSet<>();
        List<BomLineCreateDTO> result = new ArrayList<>();
        for (BomLineCreateDTO line : lines) {
            if (line == null) {
                throw FabricationApiException.invalidParameter("BOM 行不能为空");
            }
            Long componentId = line.getComponentId();
            if (componentId == null || componentId <= 0) {
                throw FabricationApiException.invalidParameter("componentId 非法");
            }
            if (line.getQuantity() == null
                    || line.getQuantity().compareTo(BigDecimal.ZERO) <= 0) {
                throw FabricationApiException.invalidParameter("每板用量必须大于 0");
            }
            String unit = trimToNull(line.getUnit());
            if (unit == null) {
                throw FabricationApiException.invalidParameter("单位不能为空");
            }
            if (!componentIds.add(componentId)) {
                throw FabricationApiException.invalidParameter("同一 BOM 每种元器件仅一行");
            }
            String baseUnit = fabricationMapper.selectComponentBaseUnit(componentId);
            String componentStatus = fabricationMapper.selectComponentStatus(componentId);
            if (baseUnit == null || !"ACTIVE".equals(componentStatus)) {
                throw FabricationApiException.invalidParameter("元器件不存在或未启用");
            }
            if (!unit.equals(baseUnit)) {
                throw FabricationApiException.invalidParameter("单位与目录基准单位不一致");
            }
            String designators = trimToNull(line.getDesignators());
            if (designators != null) {
                String[] tokens = designators.split(",");
                for (String token : tokens) {
                    String trimmed = token.trim();
                    if (trimmed.isEmpty()) {
                        throw FabricationApiException.invalidParameter("位号不能为空");
                    }
                    if (!designatorKeys.add(trimmed.toLowerCase())) {
                        throw FabricationApiException.invalidParameter("位号重复");
                    }
                }
            }
            result.add(line);
        }
        return result;
    }

    private HardwareProjectContext requireReadContext(Long projectId) {
        HardwareProjectContext context =
                hardwareMapper.selectProjectContext(projectId, requiredUserId());
        if (context == null || context.getProjectStatus() == null
                || !accessPolicy.canRead(context)) {
            throw FabricationApiException.notFound();
        }
        return context;
    }

    private HardwareProjectContext requireManageContext(Long projectId) {
        HardwareProjectContext context = requireReadContext(projectId);
        if (!accessPolicy.canManage(context)) {
            throw FabricationApiException.forbidden();
        }
        assertWritable(context);
        return context;
    }

    private HardwareProjectContext requirePrivilegedContext(Long projectId) {
        HardwareProjectContext context = requireReadContext(projectId);
        if (!accessPolicy.canPrivileged(context)) {
            throw FabricationApiException.forbidden();
        }
        assertWritable(context);
        return context;
    }

    private void assertWritable(HardwareProjectContext context) {
        if (READ_ONLY_PROJECT_STATUSES.contains(context.getProjectStatus())) {
            throw FabricationApiException.immutable();
        }
    }

    private HardwareVersionRecord requireVersionChain(Long projectId, Long productId,
                                                      Long versionId, boolean forWrite) {
        HardwareProductRecord product = hardwareMapper.selectProductById(productId);
        if (product == null || !projectId.equals(product.getProjectId())) {
            throw FabricationApiException.notFound();
        }
        HardwareVersionRecord version = forWrite
                ? hardwareMapper.selectVersionForUpdate(versionId)
                : hardwareMapper.selectVersionById(versionId);
        if (version == null || !productId.equals(version.getProductId())) {
            throw FabricationApiException.notFound();
        }
        boolean linked = fabricationMapper.isVersionLinkedToProject(projectId, versionId);
        if (forWrite && !linked) {
            throw FabricationApiException.versionUnavailable();
        }
        if (!forWrite && !linked) {
            throw FabricationApiException.notFound();
        }
        if (forWrite) {
            if (HardwareStateMachine.PRODUCT_ARCHIVED.equals(product.getStatus())) {
                throw FabricationApiException.immutable();
            }
            if (!HardwareStateMachine.VERSION_PUBLISHED.equals(version.getStatus())) {
                throw FabricationApiException.versionUnavailable();
            }
        }
        return version;
    }

    private HardwareBomVO toBomVO(HardwareBomRecord bom, Long projectId) {
        HardwareBomVO vo = new HardwareBomVO();
        vo.setId(bom.getId());
        vo.setProjectId(projectId);
        vo.setHardwareVersionId(bom.getHardwareVersionId());
        vo.setBomVersion(bom.getBomVersion());
        vo.setStatus(bom.getStatus());
        vo.setVersion(bom.getVersion());
        vo.setLines(fabricationMapper.selectBomLinesByBom(bom.getId()).stream()
                .map(this::toLineVO)
                .toList());
        return vo;
    }

    private HardwareBomLineVO toLineVO(HardwareBomLineRecord line) {
        HardwareBomLineVO vo = new HardwareBomLineVO();
        vo.setComponentId(line.getComponentId());
        vo.setQuantity(line.getQuantity());
        vo.setUnit(line.getUnit());
        vo.setDesignators(line.getDesignators());
        vo.setNote(line.getNote());
        return vo;
    }

    private Long requiredUserId() {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw FabricationApiException.forbidden();
        }
        return userId;
    }

    private String normalizeCode(String value) {
        String trimmed = value.trim();
        if (!CODE_PATTERN.matcher(trimmed).matches()) {
            throw FabricationApiException.invalidParameter("编号仅允许字母、数字和 ._-");
        }
        return trimmed.toLowerCase();
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }
}
