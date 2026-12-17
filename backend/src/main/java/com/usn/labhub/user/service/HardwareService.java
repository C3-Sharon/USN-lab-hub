package com.usn.labhub.user.service;

import com.usn.labhub.user.common.utils.UserContext;
import com.usn.labhub.user.domain.dto.hardware.HardwareLinkCreateDTO;
import com.usn.labhub.user.domain.dto.hardware.HardwareProductCreateDTO;
import com.usn.labhub.user.domain.dto.hardware.HardwareProductUpdateDTO;
import com.usn.labhub.user.domain.dto.hardware.HardwareVersionCreateDTO;
import com.usn.labhub.user.domain.entity.hardware.HardwareProductRecord;
import com.usn.labhub.user.domain.entity.hardware.HardwareProjectContext;
import com.usn.labhub.user.domain.entity.hardware.HardwareProjectVersionRecord;
import com.usn.labhub.user.domain.entity.hardware.HardwareVersionRecord;
import com.usn.labhub.user.domain.vo.hardware.HardwareLinkVO;
import com.usn.labhub.user.domain.vo.hardware.HardwareProductVO;
import com.usn.labhub.user.domain.vo.hardware.HardwareVersionVO;
import com.usn.labhub.user.hardware.HardwareAccessPolicy;
import com.usn.labhub.user.hardware.HardwareApiException;
import com.usn.labhub.user.hardware.HardwareStateMachine;
import com.usn.labhub.user.mapper.HardwareMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class HardwareService {

    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{1,40}$");
    private static final Set<String> READ_ONLY_PROJECT_STATUSES =
            Set.of("PAUSED", "COMPLETED", "ARCHIVED");

    private final HardwareMapper mapper;
    private final HardwareAccessPolicy accessPolicy;

    public HardwareService(HardwareMapper mapper, HardwareAccessPolicy accessPolicy) {
        this.mapper = mapper;
        this.accessPolicy = accessPolicy;
    }

    public List<HardwareProductVO> listProducts(Long projectId) {
        requireReadContext(projectId);
        return mapper.selectProductsByProject(projectId).stream()
                .map(this::toProductVO)
                .toList();
    }

    @Transactional
    public HardwareProductVO createProduct(Long projectId, HardwareProductCreateDTO request) {
        Long actorId = requiredUserId();
        requireManageContext(projectId);
        if (!mapper.isProjectMember(projectId, request.getOwnerId())) {
            throw HardwareApiException.invalidParameter("责任人不是项目成员");
        }

        LocalDateTime now = LocalDateTime.now();
        HardwareProductRecord product = new HardwareProductRecord();
        product.setProjectId(projectId);
        product.setCode(request.getCode().trim());
        product.setNormalizedCode(normalizeCode(request.getCode()));
        product.setName(request.getName().trim());
        product.setCategory(request.getCategory().trim());
        product.setOwnerId(request.getOwnerId());
        product.setTeamName(trimToNull(request.getTeamName()));
        product.setSummary(trimToNull(request.getSummary()));
        product.setStatus(HardwareStateMachine.PRODUCT_ACTIVE);
        product.setVersion(0L);
        product.setCreatedBy(actorId);
        product.setUpdatedBy(actorId);
        product.setCreateTime(now);
        product.setUpdateTime(now);

        try {
            mapper.insertProduct(product);
        } catch (DuplicateKeyException exception) {
            throw HardwareApiException.duplicate();
        }
        return toProductVO(product);
    }

    public HardwareProductVO getProduct(Long projectId, Long productId) {
        requireReadContext(projectId);
        HardwareProductRecord product = mapper.selectProductById(productId);
        if (product == null || !projectId.equals(product.getProjectId())) {
            throw HardwareApiException.notFound();
        }
        return toProductVO(product);
    }

    @Transactional
    public HardwareProductVO updateProduct(Long projectId, Long productId,
                                           HardwareProductUpdateDTO request) {
        Long actorId = requiredUserId();
        requireManageContext(projectId);
        HardwareProductRecord product = mapper.selectProductForUpdate(productId);
        if (product == null || !projectId.equals(product.getProjectId())) {
            throw HardwareApiException.notFound();
        }
        if (HardwareStateMachine.PRODUCT_ARCHIVED.equals(product.getStatus())) {
            throw HardwareApiException.immutable();
        }
        if (request.getOwnerId() != null
                && !mapper.isProjectMember(projectId, request.getOwnerId())) {
            throw HardwareApiException.invalidParameter("责任人不是项目成员");
        }

        int updated = mapper.updateProductFields(
                productId,
                product.getVersion(),
                trimToNull(request.getName()),
                trimToNull(request.getCategory()),
                request.getOwnerId(),
                trimToNull(request.getTeamName()),
                trimToNull(request.getSummary()),
                actorId,
                LocalDateTime.now());
        if (updated != 1) {
            throw HardwareApiException.staleVersion();
        }
        return toProductVO(mapper.selectProductById(productId));
    }

    @Transactional
    public HardwareProductVO archiveProduct(Long projectId, Long productId) {
        Long actorId = requiredUserId();
        requirePrivilegedContext(projectId);
        HardwareProductRecord product = mapper.selectProductForUpdate(productId);
        if (product == null || !projectId.equals(product.getProjectId())) {
            throw HardwareApiException.notFound();
        }
        if (!HardwareStateMachine.PRODUCT_ACTIVE.equals(product.getStatus())) {
            throw HardwareApiException.immutable();
        }
        int updated = mapper.updateProductStatus(
                productId, product.getVersion(),
                HardwareStateMachine.PRODUCT_ACTIVE, HardwareStateMachine.PRODUCT_ARCHIVED,
                actorId, LocalDateTime.now());
        if (updated != 1) {
            throw HardwareApiException.staleVersion();
        }
        return toProductVO(mapper.selectProductById(productId));
    }

    public List<HardwareVersionVO> listVersions(Long projectId, Long productId) {
        requireReadContext(projectId);
        requireProductInProject(projectId, productId);
        return mapper.selectVersionsByProduct(productId).stream()
                .map(this::toVersionVO)
                .toList();
    }

    @Transactional
    public HardwareVersionVO createVersion(Long projectId, Long productId,
                                           HardwareVersionCreateDTO request) {
        Long actorId = requiredUserId();
        requireManageContext(projectId);
        HardwareProductRecord product = mapper.selectProductForUpdate(productId);
        if (product == null || !projectId.equals(product.getProjectId())) {
            throw HardwareApiException.notFound();
        }
        if (HardwareStateMachine.PRODUCT_ARCHIVED.equals(product.getStatus())) {
            throw HardwareApiException.immutable();
        }

        LocalDateTime now = LocalDateTime.now();
        HardwareVersionRecord version = new HardwareVersionRecord();
        version.setProductId(productId);
        version.setVersionNo(request.getVersionNo().trim());
        version.setNormalizedVersionNo(normalizeCode(request.getVersionNo()));
        version.setCodename(trimToNull(request.getCodename()));
        version.setStatus(HardwareStateMachine.VERSION_DRAFT);
        version.setVersion(0L);
        version.setCreatedBy(actorId);
        version.setUpdatedBy(actorId);
        version.setCreateTime(now);
        version.setUpdateTime(now);

        try {
            mapper.insertVersion(version);
        } catch (DuplicateKeyException exception) {
            throw HardwareApiException.duplicate();
        }
        return toVersionVO(version);
    }

    public HardwareVersionVO getVersion(Long projectId, Long productId, Long versionId) {
        requireReadContext(projectId);
        requireProductInProject(projectId, productId);
        HardwareVersionRecord version = mapper.selectVersionById(versionId);
        if (version == null || !productId.equals(version.getProductId())) {
            throw HardwareApiException.notFound();
        }
        return toVersionVO(version);
    }

    @Transactional
    public HardwareVersionVO publishVersion(Long projectId, Long productId, Long versionId) {
        Long actorId = requiredUserId();
        requirePrivilegedContext(projectId);
        HardwareVersionRecord version = lockVersionInProject(projectId, productId, versionId);
        if (!HardwareStateMachine.VERSION_DRAFT.equals(version.getStatus())) {
            throw HardwareApiException.immutable();
        }
        int updated = mapper.updateVersionStatus(
                versionId, version.getVersion(),
                HardwareStateMachine.VERSION_DRAFT, HardwareStateMachine.VERSION_PUBLISHED,
                actorId, LocalDateTime.now());
        if (updated != 1) {
            throw HardwareApiException.staleVersion();
        }
        return toVersionVO(mapper.selectVersionById(versionId));
    }

    @Transactional
    public HardwareVersionVO deprecateVersion(Long projectId, Long productId, Long versionId) {
        Long actorId = requiredUserId();
        requirePrivilegedContext(projectId);
        HardwareVersionRecord version = lockVersionInProject(projectId, productId, versionId);
        if (!HardwareStateMachine.VERSION_PUBLISHED.equals(version.getStatus())) {
            throw HardwareApiException.immutable();
        }
        int updated = mapper.updateVersionStatus(
                versionId, version.getVersion(),
                HardwareStateMachine.VERSION_PUBLISHED, HardwareStateMachine.VERSION_DEPRECATED,
                actorId, LocalDateTime.now());
        if (updated != 1) {
            throw HardwareApiException.staleVersion();
        }
        return toVersionVO(mapper.selectVersionById(versionId));
    }

    public List<HardwareLinkVO> listLinks(Long projectId) {
        requireReadContext(projectId);
        return mapper.selectLinksByProject(projectId);
    }

    @Transactional
    public HardwareLinkVO createLink(Long projectId, HardwareLinkCreateDTO request) {
        Long actorId = requiredUserId();
        requirePrivilegedContext(projectId);
        HardwareVersionRecord version = mapper.selectVersionForUpdate(request.getHardwareVersionId());
        if (version == null) {
            throw HardwareApiException.versionUnavailable();
        }
        HardwareProductRecord product = mapper.selectProductById(version.getProductId());
        if (product == null || !projectId.equals(product.getProjectId())) {
            throw HardwareApiException.notFound();
        }
        if (!HardwareStateMachine.VERSION_PUBLISHED.equals(version.getStatus())) {
            throw HardwareApiException.versionUnavailable();
        }

        HardwareProjectVersionRecord link = new HardwareProjectVersionRecord();
        link.setProjectId(projectId);
        link.setHardwareVersionId(request.getHardwareVersionId());
        link.setCreatedBy(actorId);
        link.setCreateTime(LocalDateTime.now());
        try {
            mapper.insertLink(link);
        } catch (DuplicateKeyException exception) {
            throw HardwareApiException.duplicate();
        }
        return toLinkVO(link, version);
    }

    private HardwareProjectContext requireReadContext(Long projectId) {
        HardwareProjectContext context = mapper.selectProjectContext(projectId, requiredUserId());
        if (context == null || context.getProjectStatus() == null
                || !accessPolicy.canRead(context)) {
            throw HardwareApiException.notFound();
        }
        return context;
    }

    private HardwareProjectContext requireManageContext(Long projectId) {
        HardwareProjectContext context = requireReadContext(projectId);
        if (!accessPolicy.canManage(context)) {
            throw HardwareApiException.operationDenied();
        }
        assertWritable(context);
        return context;
    }

    private HardwareProjectContext requirePrivilegedContext(Long projectId) {
        HardwareProjectContext context = requireReadContext(projectId);
        if (!accessPolicy.canPrivileged(context)) {
            throw HardwareApiException.operationDenied();
        }
        assertWritable(context);
        return context;
    }

    private void assertWritable(HardwareProjectContext context) {
        if (READ_ONLY_PROJECT_STATUSES.contains(context.getProjectStatus())) {
            throw HardwareApiException.immutable();
        }
    }

    private void requireProductInProject(Long projectId, Long productId) {
        HardwareProductRecord product = mapper.selectProductById(productId);
        if (product == null || !projectId.equals(product.getProjectId())) {
            throw HardwareApiException.notFound();
        }
    }

    private HardwareVersionRecord lockVersionInProject(Long projectId, Long productId, Long versionId) {
        HardwareVersionRecord version = mapper.selectVersionForUpdate(versionId);
        if (version == null || !productId.equals(version.getProductId())) {
            throw HardwareApiException.notFound();
        }
        HardwareProductRecord product = mapper.selectProductById(productId);
        if (product == null || !projectId.equals(product.getProjectId())) {
            throw HardwareApiException.notFound();
        }
        if (HardwareStateMachine.PRODUCT_ARCHIVED.equals(product.getStatus())) {
            throw HardwareApiException.immutable();
        }
        return version;
    }

    private HardwareProductVO toProductVO(HardwareProductRecord product) {
        HardwareProductVO vo = new HardwareProductVO();
        vo.setId(product.getId());
        vo.setProjectId(product.getProjectId());
        vo.setCode(product.getCode());
        vo.setName(product.getName());
        vo.setCategory(product.getCategory());
        vo.setOwnerId(product.getOwnerId());
        vo.setTeamName(product.getTeamName());
        vo.setSummary(product.getSummary());
        vo.setStatus(product.getStatus());
        vo.setVersion(product.getVersion());
        return vo;
    }

    private HardwareVersionVO toVersionVO(HardwareVersionRecord version) {
        HardwareVersionVO vo = new HardwareVersionVO();
        vo.setId(version.getId());
        vo.setProductId(version.getProductId());
        vo.setVersionNo(version.getVersionNo());
        vo.setCodename(version.getCodename());
        vo.setStatus(version.getStatus());
        vo.setVersion(version.getVersion());
        return vo;
    }

    private HardwareLinkVO toLinkVO(HardwareProjectVersionRecord link,
                                    HardwareVersionRecord version) {
        HardwareLinkVO vo = new HardwareLinkVO();
        vo.setId(link.getId());
        vo.setProjectId(link.getProjectId());
        vo.setHardwareVersionId(link.getHardwareVersionId());
        vo.setVersionNo(version.getVersionNo());
        vo.setCodename(version.getCodename());
        vo.setStatus(version.getStatus());
        vo.setVersion(version.getVersion());
        return vo;
    }

    private Long requiredUserId() {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw HardwareApiException.operationDenied();
        }
        return userId;
    }

    private String normalizeCode(String value) {
        String trimmed = value.trim();
        if (!CODE_PATTERN.matcher(trimmed).matches()) {
            throw HardwareApiException.invalidParameter("编号或版本号仅允许字母、数字和 ._-");
        }
        return trimmed.toLowerCase();
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }
}
