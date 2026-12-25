package com.usn.labhub.user.service;

import com.usn.labhub.user.common.utils.UserContext;
import com.usn.labhub.user.domain.dto.hardware.HardwareLinkCreateDTO;
import com.usn.labhub.user.domain.dto.hardware.HardwareProductCreateDTO;
import com.usn.labhub.user.domain.dto.hardware.HardwareProductUpdateDTO;
import com.usn.labhub.user.domain.dto.hardware.HardwareVersionCreateDTO;
import com.usn.labhub.user.domain.entity.component.MediaObjectRecord;
import com.usn.labhub.user.domain.entity.hardware.HardwareProductRecord;
import com.usn.labhub.user.domain.entity.hardware.HardwareProjectContext;
import com.usn.labhub.user.domain.entity.hardware.HardwareProjectVersionRecord;
import com.usn.labhub.user.domain.entity.hardware.HardwareVersionRecord;
import com.usn.labhub.user.domain.vo.component.MediaObjectVO;
import com.usn.labhub.user.domain.vo.hardware.HardwareLinkVO;
import com.usn.labhub.user.domain.vo.hardware.HardwareProductVO;
import com.usn.labhub.user.domain.vo.hardware.HardwareVersionVO;
import com.usn.labhub.user.hardware.HardwareAccessPolicy;
import com.usn.labhub.user.hardware.HardwareApiException;
import com.usn.labhub.user.hardware.HardwareStateMachine;
import com.usn.labhub.user.hardware.HardwareSupport;
import com.usn.labhub.user.mapper.HardwareMapper;
import com.usn.labhub.user.mapper.HardwareMediaMapper;
import com.usn.labhub.user.media.CommittedMedia;
import com.usn.labhub.user.media.MediaStorageException;
import com.usn.labhub.user.media.MediaStoragePort;
import com.usn.labhub.user.media.MediaUploadDescriptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class HardwareService {

    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{1,40}$");
    private static final Set<String> READ_ONLY_PROJECT_STATUSES =
            Set.of("PAUSED", "COMPLETED", "ARCHIVED");
    private static final long IMAGE_MAX_BYTES = 5L * 1024 * 1024;
    private static final long ATTACHMENT_MAX_BYTES = 20L * 1024 * 1024;
    private static final Map<String, String> ATTACHMENT_KINDS = Map.of(
            "SCHEMATIC", "application/pdf",
            "PCB", "application/pdf",
            "FIRMWARE", "application/octet-stream",
            "PLACEMENT", "text/csv",
            "IMAGE", "image/jpeg",
            "GERBER", "application/octet-stream",
            "STENCIL", "application/octet-stream");

    private final HardwareMapper mapper;
    private final HardwareAccessPolicy accessPolicy;
    private final HardwareMediaMapper mediaMapper;
    private final MediaStoragePort storage;
    private final HardwareSupport support;

    public HardwareService(HardwareMapper mapper, HardwareAccessPolicy accessPolicy,
                           HardwareMediaMapper mediaMapper, MediaStoragePort storage,
                           HardwareSupport support) {
        this.mapper = mapper;
        this.accessPolicy = accessPolicy;
        this.mediaMapper = mediaMapper;
        this.storage = storage;
        this.support = support;
    }

    public List<HardwareProductVO> listProducts(Long projectId) {
        requireReadContext(projectId);
        return mapper.selectProductsByProject(projectId).stream()
                .map(this::toProductVO)
                .toList();
    }

    @Transactional
    public Map<String, Object> createProduct(Long projectId, HardwareProductCreateDTO request,
                                             String idempotencyKey) {
        requireManageContext(projectId);
        return support.idempotent("HW_CREATE_PRODUCT", idempotencyKey, request, () -> {
            Long actorId = requiredUserId();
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
        });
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
    public Map<String, Object> updateProduct(Long projectId, Long productId,
                                             HardwareProductUpdateDTO request,
                                             String idempotencyKey, String ifMatch) {
        requireManageContext(projectId);
        return support.idempotent("HW_UPDATE_PRODUCT", idempotencyKey, request, () -> {
            Long actorId = requiredUserId();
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
            support.requireIfMatch(ifMatch, product.getVersion());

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
        });
    }

    @Transactional
    public Map<String, Object> archiveProduct(Long projectId, Long productId,
                                              String idempotencyKey, String ifMatch) {
        requirePrivilegedContext(projectId);
        return support.idempotent("HW_ARCHIVE_PRODUCT", idempotencyKey,
                Map.of("productId", productId), () -> {
                    Long actorId = requiredUserId();
                    HardwareProductRecord product = mapper.selectProductForUpdate(productId);
                    if (product == null || !projectId.equals(product.getProjectId())) {
                        throw HardwareApiException.notFound();
                    }
                    if (!HardwareStateMachine.PRODUCT_ACTIVE.equals(product.getStatus())) {
                        throw HardwareApiException.immutable();
                    }
                    support.requireIfMatch(ifMatch, product.getVersion());
                    int updated = mapper.updateProductStatus(
                            productId, product.getVersion(),
                            HardwareStateMachine.PRODUCT_ACTIVE, HardwareStateMachine.PRODUCT_ARCHIVED,
                            actorId, LocalDateTime.now());
                    if (updated != 1) {
                        throw HardwareApiException.staleVersion();
                    }
                    return toProductVO(mapper.selectProductById(productId));
                });
    }

    public List<HardwareVersionVO> listVersions(Long projectId, Long productId) {
        requireReadContext(projectId);
        requireProductInProject(projectId, productId);
        return mapper.selectVersionsByProduct(productId).stream()
                .map(this::toVersionVO)
                .toList();
    }

    @Transactional
    public Map<String, Object> createVersion(Long projectId, Long productId,
                                             HardwareVersionCreateDTO request,
                                             String idempotencyKey) {
        requireManageContext(projectId);
        return support.idempotent("HW_CREATE_VERSION", idempotencyKey, request, () -> {
            Long actorId = requiredUserId();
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
        });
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
    public Map<String, Object> publishVersion(Long projectId, Long productId, Long versionId,
                                              String idempotencyKey, String ifMatch) {
        requirePrivilegedContext(projectId);
        return support.idempotent("HW_PUBLISH_VERSION", idempotencyKey,
                Map.of("versionId", versionId), () -> {
                    Long actorId = requiredUserId();
                    HardwareVersionRecord version =
                            lockVersionInProject(projectId, productId, versionId);
                    support.requireIfMatch(ifMatch, version.getVersion());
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
                });
    }

    @Transactional
    public Map<String, Object> deprecateVersion(Long projectId, Long productId, Long versionId,
                                                String idempotencyKey, String ifMatch) {
        requirePrivilegedContext(projectId);
        return support.idempotent("HW_DEPRECATE_VERSION", idempotencyKey,
                Map.of("versionId", versionId), () -> {
                    Long actorId = requiredUserId();
                    HardwareVersionRecord version =
                            lockVersionInProject(projectId, productId, versionId);
                    support.requireIfMatch(ifMatch, version.getVersion());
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
                });
    }

    public List<HardwareLinkVO> listLinks(Long projectId) {
        requireReadContext(projectId);
        return mapper.selectLinksByProject(projectId);
    }

    @Transactional
    public Map<String, Object> createLink(Long projectId, HardwareLinkCreateDTO request,
                                          String idempotencyKey) {
        requirePrivilegedContext(projectId);
        return support.idempotent("HW_CREATE_LINK", idempotencyKey, request, () -> {
            Long actorId = requiredUserId();
            HardwareVersionRecord version =
                    mapper.selectVersionForUpdate(request.getHardwareVersionId());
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
        });
    }

    @Transactional
    public Map<String, Object> uploadProductImage(Long projectId, Long productId,
                                                  MultipartFile file, String idempotencyKey,
                                                  String ifMatch) {
        requireManageContext(projectId);
        byte[] bytes = readBytes(file);
        Map<String, Object> digestRequest = Map.of(
                "filename", file.getOriginalFilename(),
                "sha256", support.sha256(bytes));
        return support.idempotent("HW_UPLOAD_IMAGE", idempotencyKey, digestRequest, () -> {
            Long actorId = requiredUserId();
            HardwareProductRecord product = mapper.selectProductForUpdate(productId);
            if (product == null || !projectId.equals(product.getProjectId())) {
                throw HardwareApiException.notFound();
            }
            if (HardwareStateMachine.PRODUCT_ARCHIVED.equals(product.getStatus())) {
                throw HardwareApiException.immutable();
            }
            support.requireIfMatch(ifMatch, product.getVersion());
            long readyCount = mediaMapper.countReadyImages(productId);
            if (readyCount >= 5) {
                throw HardwareApiException.mediaLimitExceeded();
            }

            PreparedMedia prepared = prepareImage(file);
            boolean retained = false;
            try {
                MediaObjectRecord media = newMedia("HARDWARE_PRODUCT", productId,
                        readyCount == 0 ? "PRIMARY" : "GALLERY", (int) readyCount, null, prepared);
                try {
                    mediaMapper.insertMedia(media);
                } catch (DuplicateKeyException exception) {
                    throw HardwareApiException.duplicate();
                }
                touchProduct(productId, product.getVersion(), actorId);
                retained = true;
                return toProductVO(mapper.selectProductById(productId));
            } finally {
                if (!retained) {
                    storage.rollbackNewObject(prepared.committed());
                }
            }
        });
    }

    @Transactional
    public Map<String, Object> deleteProductImage(Long projectId, Long productId, Long mediaId,
                                                  String idempotencyKey, String ifMatch) {
        requireManageContext(projectId);
        return support.idempotent("HW_DELETE_IMAGE", idempotencyKey,
                Map.of("mediaId", mediaId), () -> {
                    Long actorId = requiredUserId();
                    HardwareProductRecord product = mapper.selectProductForUpdate(productId);
                    if (product == null || !projectId.equals(product.getProjectId())) {
                        throw HardwareApiException.notFound();
                    }
                    if (HardwareStateMachine.PRODUCT_ARCHIVED.equals(product.getStatus())) {
                        throw HardwareApiException.immutable();
                    }
                    support.requireIfMatch(ifMatch, product.getVersion());

                    MediaObjectRecord target = mediaMapper.selectReadyMediaForUpdate(mediaId);
                    if (target == null || !"HARDWARE_PRODUCT".equals(target.getOwnerType())
                            || !productId.equals(target.getOwnerId())) {
                        throw HardwareApiException.mediaNotFound();
                    }
                    if (mediaMapper.markDeleted(mediaId, target.getVersion(), actorId,
                            LocalDateTime.now()) != 1) {
                        throw HardwareApiException.staleVersion();
                    }
                    if ("PRIMARY".equals(target.getRole())) {
                        MediaObjectRecord next = mediaMapper.selectFirstReadyImageForUpdate(productId);
                        if (next != null
                                && mediaMapper.promotePrimary(next.getId(), next.getVersion()) != 1) {
                            throw HardwareApiException.staleVersion();
                        }
                    }
                    touchProduct(productId, product.getVersion(), actorId);
                    return toProductVO(mapper.selectProductById(productId));
                });
    }

    public HardwareContent getProductImageContent(Long projectId, Long productId, Long mediaId) {
        requireReadContext(projectId);
        requireProductInProject(projectId, productId);
        MediaObjectRecord media = mediaMapper.selectReadyImage(productId, mediaId);
        if (media == null) {
            throw HardwareApiException.mediaNotFound();
        }
        try {
            return new HardwareContent(storage.open(media.getDisplayObjectKey()), media.getContentType());
        } catch (MediaStorageException exception) {
            throw HardwareApiException.mediaStorageFailed();
        }
    }

    @Transactional
    public Map<String, Object> uploadVersionAttachment(Long projectId, Long productId, Long versionId,
                                                       MultipartFile file, String kind,
                                                       String idempotencyKey, String ifMatch) {
        requireManageContext(projectId);
        String normalizedKind = trimToNull(kind);
        if (normalizedKind == null || !ATTACHMENT_KINDS.containsKey(normalizedKind)) {
            throw HardwareApiException.invalidParameter("版本附件 kind 非法");
        }
        byte[] bytes = readBytes(file);
        if ("GERBER".equals(normalizedKind) || "STENCIL".equals(normalizedKind)) {
            validateGerber(file, bytes);
        }
        Map<String, Object> digestRequest = Map.of(
                "kind", normalizedKind,
                "filename", file.getOriginalFilename(),
                "sha256", support.sha256(bytes));
        return support.idempotent("HW_UPLOAD_ATTACHMENT", idempotencyKey, digestRequest, () -> {
            Long actorId = requiredUserId();
            HardwareVersionRecord version = lockVersionInProject(projectId, productId, versionId);
            support.requireIfMatch(ifMatch, version.getVersion());
            if (!HardwareStateMachine.VERSION_DRAFT.equals(version.getStatus())) {
                throw HardwareApiException.immutable();
            }

            PreparedMedia prepared;
            if ("IMAGE".equals(normalizedKind)) {
                prepared = prepareImage(file);
            } else if ("GERBER".equals(normalizedKind) || "STENCIL".equals(normalizedKind)) {
                prepared = prepareGerber(file);
            } else {
                prepared = prepareAttachment(file, normalizedKind);
            }
            boolean retained = false;
            try {
                MediaObjectRecord media = newMedia("HARDWARE_VERSION", versionId,
                        "GALLERY", 0, normalizedKind, prepared);
                try {
                    mediaMapper.insertMedia(media);
                } catch (DuplicateKeyException exception) {
                    throw HardwareApiException.duplicate();
                }
                touchVersion(versionId, version.getVersion(), actorId);
                retained = true;
                return toVersionVO(mapper.selectVersionById(versionId));
            } finally {
                if (!retained) {
                    storage.rollbackNewObject(prepared.committed());
                }
            }
        });
    }

    @Transactional
    public Map<String, Object> deleteVersionAttachment(Long projectId, Long productId, Long versionId,
                                                       Long mediaId, String idempotencyKey,
                                                       String ifMatch) {
        requireManageContext(projectId);
        return support.idempotent("HW_DELETE_ATTACHMENT", idempotencyKey,
                Map.of("mediaId", mediaId), () -> {
                    Long actorId = requiredUserId();
                    HardwareVersionRecord version =
                            lockVersionInProject(projectId, productId, versionId);
                    support.requireIfMatch(ifMatch, version.getVersion());
                    if (!HardwareStateMachine.VERSION_DRAFT.equals(version.getStatus())) {
                        throw HardwareApiException.immutable();
                    }
                    MediaObjectRecord target = mediaMapper.selectReadyMediaForUpdate(mediaId);
                    if (target == null || !"HARDWARE_VERSION".equals(target.getOwnerType())
                            || !versionId.equals(target.getOwnerId())) {
                        throw HardwareApiException.mediaNotFound();
                    }
                    if (mediaMapper.markDeleted(mediaId, target.getVersion(), actorId,
                            LocalDateTime.now()) != 1) {
                        throw HardwareApiException.staleVersion();
                    }
                    touchVersion(versionId, version.getVersion(), actorId);
                    return toVersionVO(mapper.selectVersionById(versionId));
                });
    }

    public HardwareAttachmentContent getVersionAttachmentContent(Long projectId, Long productId,
                                                                 Long versionId, Long mediaId) {
        requireReadContext(projectId);
        requireProductInProject(projectId, productId);
        HardwareVersionRecord version = mapper.selectVersionById(versionId);
        if (version == null || !productId.equals(version.getProductId())) {
            throw HardwareApiException.notFound();
        }
        MediaObjectRecord media = mediaMapper.selectReadyAttachment(versionId, mediaId);
        if (media == null) {
            throw HardwareApiException.mediaNotFound();
        }
        try {
            return new HardwareAttachmentContent(storage.open(media.getDisplayObjectKey()),
                    media.getContentType(), media.getOriginalFileName());
        } catch (MediaStorageException exception) {
            throw HardwareApiException.mediaStorageFailed();
        }
    }

    private void touchProduct(Long productId, Long expectedVersion, Long actorId) {
        if (mapper.updateProductFields(productId, expectedVersion, null, null, null, null, null,
                actorId, LocalDateTime.now()) != 1) {
            throw HardwareApiException.staleVersion();
        }
    }

    private void touchVersion(Long versionId, Long expectedVersion, Long actorId) {
        if (mapper.touchVersion(versionId, expectedVersion, actorId, LocalDateTime.now()) != 1) {
            throw HardwareApiException.staleVersion();
        }
    }

    private MediaObjectRecord newMedia(String ownerType, Long ownerId, String role, int sortOrder,
                                       String kind, PreparedMedia prepared) {
        CommittedMedia committed = prepared.committed();
        MediaObjectRecord media = new MediaObjectRecord();
        media.setOwnerType(ownerType);
        media.setOwnerId(ownerId);
        media.setRole(role);
        media.setStatus("READY");
        media.setOriginalFileName(prepared.originalFilename());
        media.setContentType(committed.contentType());
        media.setSizeBytes(committed.sizeBytes());
        media.setWidth(committed.width());
        media.setHeight(committed.height());
        media.setSha256(committed.sha256());
        media.setOriginalObjectKey(committed.originalObjectKey());
        media.setDisplayObjectKey(committed.displayObjectKey());
        media.setKind(kind);
        media.setSortOrder(sortOrder);
        media.setReadyDedupSlot(1);
        media.setReadyPrimarySlot("PRIMARY".equals(role) ? 1 : null);
        media.setVersion(1);
        media.setUploadedBy(requiredUserId());
        media.setUploadedAt(LocalDateTime.now());
        return media;
    }

    private PreparedMedia prepareImage(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw HardwareApiException.mediaTypeUnsupported();
        }
        try {
            var staged = storage.stage(file.getInputStream(), IMAGE_MAX_BYTES);
            CommittedMedia committed = storage.commit(staged,
                    new MediaUploadDescriptor(file.getOriginalFilename(), file.getContentType()));
            return new PreparedMedia(file.getOriginalFilename().trim(), committed);
        } catch (MediaStorageException exception) {
            throw mapStorageException(exception);
        } catch (IOException exception) {
            throw HardwareApiException.mediaStorageFailed();
        }
    }

    private byte[] readBytes(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw HardwareApiException.mediaTypeUnsupported();
        }
        try {
            return file.getBytes();
        } catch (IOException exception) {
            throw HardwareApiException.mediaStorageFailed();
        }
    }

    private PreparedMedia prepareAttachment(MultipartFile file, String kind) {
        if (file == null || file.isEmpty()) {
            throw HardwareApiException.mediaTypeUnsupported();
        }
        try {
            var staged = storage.stage(file.getInputStream(), ATTACHMENT_MAX_BYTES);
            CommittedMedia committed = storage.commitRaw(staged,
                    new MediaUploadDescriptor(file.getOriginalFilename(), file.getContentType()));
            return new PreparedMedia(file.getOriginalFilename().trim(), committed);
        } catch (MediaStorageException exception) {
            throw mapStorageException(exception);
        } catch (IOException exception) {
            throw HardwareApiException.mediaStorageFailed();
        }
    }

    private PreparedMedia prepareGerber(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw HardwareApiException.mediaTypeUnsupported();
        }
        try {
            var staged = storage.stage(file.getInputStream(), ATTACHMENT_MAX_BYTES);
            CommittedMedia committed = storage.commitRaw(staged,
                    new MediaUploadDescriptor(file.getOriginalFilename(), "application/octet-stream"));
            return new PreparedMedia(file.getOriginalFilename().trim(), committed);
        } catch (MediaStorageException exception) {
            throw mapStorageException(exception);
        } catch (IOException exception) {
            throw HardwareApiException.mediaStorageFailed();
        }
    }

    private void validateGerber(MultipartFile file, byte[] bytes) {
        String filename = file.getOriginalFilename();
        if (filename == null || !filename.toLowerCase().endsWith(".gbr")) {
            throw HardwareApiException.mediaTypeUnsupported();
        }
        for (byte value : bytes) {
            if (value < 0) {
                throw HardwareApiException.mediaTypeUnsupported();
            }
        }
        String content = new String(bytes, StandardCharsets.US_ASCII).trim();
        boolean hasEndMarker = content.endsWith("M02") || content.endsWith("M30")
                || content.endsWith("M02*") || content.endsWith("M30*");
        if (content.isEmpty() || !hasEndMarker) {
            throw HardwareApiException.mediaTypeUnsupported();
        }
    }

    private HardwareApiException mapStorageException(MediaStorageException exception) {
        return switch (exception.getReason()) {
            case TOO_LARGE -> HardwareApiException.mediaLimitExceeded();
            case TYPE_UNSUPPORTED, DECODE_FAILED -> HardwareApiException.mediaTypeUnsupported();
            default -> HardwareApiException.mediaStorageFailed();
        };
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
        vo.setImages(mediaMapper.selectReadyImages(product.getId()));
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
        vo.setAttachments(mediaMapper.selectReadyAttachments(version.getId()));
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

    public record HardwareContent(InputStream input, String contentType) {
    }

    public record HardwareAttachmentContent(InputStream input, String contentType,
                                            String fileName) {
    }

    private record PreparedMedia(String originalFilename, CommittedMedia committed) {
    }
}
