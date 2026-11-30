package com.usn.labhub.user.service;

import com.usn.labhub.user.asset.AssetAccessPolicy;
import com.usn.labhub.user.asset.AssetApiException;
import com.usn.labhub.user.asset.AssetSupport;
import com.usn.labhub.user.domain.dto.asset.AssetMediaDeleteDTO;
import com.usn.labhub.user.domain.dto.asset.AssetMediaOrderDTO;
import com.usn.labhub.user.domain.dto.asset.AssetMediaOrderItemDTO;
import com.usn.labhub.user.domain.dto.asset.AssetMediaVersionDTO;
import com.usn.labhub.user.domain.entity.asset.AssetRecord;
import com.usn.labhub.user.domain.entity.component.MediaObjectRecord;
import com.usn.labhub.user.domain.vo.component.MediaObjectVO;
import com.usn.labhub.user.mapper.AssetMapper;
import com.usn.labhub.user.mapper.AssetMediaMapper;
import com.usn.labhub.user.media.CommittedMedia;
import com.usn.labhub.user.media.MediaStorageException;
import com.usn.labhub.user.media.MediaStoragePort;
import com.usn.labhub.user.media.MediaUploadDescriptor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class AssetMediaService {
    private final AssetMapper assetMapper;
    private final AssetMediaMapper mediaMapper;
    private final AssetSupport support;
    private final AssetAccessPolicy access;
    private final MediaStoragePort storage;
    private final TransactionTemplate transactions;

    public AssetMediaService(AssetMapper assetMapper, AssetMediaMapper mediaMapper, AssetSupport support,
                             AssetAccessPolicy access, MediaStoragePort storage,
                             TransactionTemplate transactions) {
        this.assetMapper = assetMapper;
        this.mediaMapper = mediaMapper;
        this.support = support;
        this.access = access;
        this.storage = storage;
        this.transactions = transactions;
    }

    public List<MediaObjectVO> images(Long assetId) {
        requireVisibleAsset(assetId);
        return mediaMapper.selectReadyByAsset(assetId);
    }

    public MediaObjectVO metadata(Long mediaId) {
        MediaObjectRecord media = requireVisibleMedia(mediaId);
        MediaObjectVO view = mediaMapper.selectReadyMediaView(media.getId());
        if (view == null) {
            throw AssetApiException.mediaNotFound();
        }
        return view;
    }

    public MediaContent content(Long mediaId) {
        MediaObjectRecord media = requireVisibleMedia(mediaId);
        try {
            return new MediaContent(storage.open(media.getDisplayObjectKey()), media.getContentType());
        } catch (MediaStorageException exception) {
            throw AssetApiException.mediaStorageFailed();
        }
    }

    public Map<String, Object> upload(Long assetId, String key, MultipartFile file,
                                      Integer assetVersion, Integer sortOrder) {
        access.requireManage();
        validateMutation(assetId, assetVersion, sortOrder);
        PreparedMedia prepared = prepare(file);
        boolean[] retained = {false};
        try {
            Map<String, Object> result = transactions.execute(status -> support.idempotent(
                    "UPLOAD_ASSET_MEDIA:" + assetId, key,
                    mutationDigest(assetVersion, null, sortOrder, prepared),
                    () -> createUpload(assetId, assetVersion, sortOrder, prepared, key, retained)));
            rollbackUnlessRetained(prepared, retained[0]);
            return result;
        } catch (RuntimeException exception) {
            storage.rollbackNewObject(prepared.committed());
            throw exception;
        }
    }

    public Map<String, Object> replace(Long assetId, Long mediaId, String key, MultipartFile file,
                                       Integer assetVersion, Integer mediaVersion) {
        access.requireManage();
        validateMutation(assetId, assetVersion, 0);
        if (mediaId == null || mediaVersion == null || mediaVersion < 1) {
            throw AssetApiException.invalid();
        }
        PreparedMedia prepared = prepare(file);
        boolean[] retained = {false};
        try {
            Map<String, Object> result = transactions.execute(status -> support.idempotent(
                    "REPLACE_ASSET_MEDIA:" + assetId + ":" + mediaId, key,
                    mutationDigest(assetVersion, mediaVersion, null, prepared),
                    () -> replaceReady(assetId, mediaId, assetVersion, mediaVersion,
                            prepared, key, retained)));
            rollbackUnlessRetained(prepared, retained[0]);
            return result;
        } catch (RuntimeException exception) {
            storage.rollbackNewObject(prepared.committed());
            throw exception;
        }
    }

    public Map<String, Object> setPrimary(Long assetId, Long mediaId, AssetMediaVersionDTO request) {
        access.requireManage();
        if (assetId == null || mediaId == null || request == null) {
            throw AssetApiException.invalid();
        }
        return transactions.execute(status -> {
            AssetRecord asset = requireWritableAssetForUpdate(assetId, request.assetVersion());
            MediaObjectRecord target = mediaMapper.selectReadyMediaForUpdate(mediaId);
            requireOwnedVersion(target, assetId, request.mediaVersion());
            if ("PRIMARY".equals(target.getRole()) && mediaId.equals(asset.getPrimaryMediaId())) {
                return imageState(asset);
            }
            MediaObjectRecord current = mediaMapper.selectPrimaryForUpdate(assetId);
            if (current != null && mediaMapper.updateMediaRole(
                    current.getId(), current.getVersion(), "GALLERY", null) != 1) {
                throw AssetApiException.versionConflict(current.getVersion());
            }
            if (mediaMapper.updateMediaRole(target.getId(), target.getVersion(), "PRIMARY", 1) != 1) {
                throw AssetApiException.versionConflict(target.getVersion());
            }
            updateAssetMediaState(asset, target.getId());
            support.audit(UUID.randomUUID().toString(), assetId, "MEDIA_SET_PRIMARY", null,
                    asset.getStatus(), asset.getStatus(), asset.getProjectId(), null, null);
            return imageState(asset);
        });
    }

    public Map<String, Object> reorder(Long assetId, AssetMediaOrderDTO request) {
        access.requireManage();
        if (assetId == null || request == null) {
            throw AssetApiException.invalid();
        }
        return transactions.execute(status -> {
            AssetRecord asset = requireWritableAssetForUpdate(assetId, request.assetVersion());
            List<MediaObjectRecord> ready = mediaMapper.selectReadyRecordsForUpdate(assetId);
            Map<Long, AssetMediaOrderItemDTO> requested = new HashMap<>();
            for (AssetMediaOrderItemDTO item : request.items()) {
                if (requested.put(item.mediaId(), item) != null) {
                    throw AssetApiException.invalid();
                }
            }
            Set<Long> readyIds = new HashSet<>();
            for (MediaObjectRecord media : ready) {
                readyIds.add(media.getId());
            }
            if (requested.size() != ready.size() || !requested.keySet().equals(readyIds)) {
                throw AssetApiException.invalid();
            }
            for (MediaObjectRecord media : ready) {
                AssetMediaOrderItemDTO item = requested.get(media.getId());
                if (!item.mediaVersion().equals(media.getVersion())) {
                    throw AssetApiException.versionConflict(media.getVersion());
                }
            }
            for (MediaObjectRecord media : ready) {
                AssetMediaOrderItemDTO item = requested.get(media.getId());
                if (!item.sortOrder().equals(media.getSortOrder())
                        && mediaMapper.updateMediaSortOrder(media.getId(), media.getVersion(),
                        item.sortOrder()) != 1) {
                    throw AssetApiException.versionConflict(media.getVersion());
                }
            }
            updateAssetMediaState(asset, asset.getPrimaryMediaId());
            support.audit(UUID.randomUUID().toString(), assetId, "MEDIA_REORDER", null,
                    asset.getStatus(), asset.getStatus(), asset.getProjectId(), null, null);
            return imageState(asset);
        });
    }

    public Map<String, Object> delete(Long assetId, Long mediaId, AssetMediaDeleteDTO request) {
        access.requireManage();
        if (assetId == null || mediaId == null || request == null) {
            throw AssetApiException.invalid();
        }
        return transactions.execute(status -> {
            AssetRecord asset = requireWritableAssetForUpdate(assetId, request.assetVersion());
            MediaObjectRecord target = mediaMapper.selectReadyMediaForUpdate(mediaId);
            requireOwnedVersion(target, assetId, request.mediaVersion());
            requireNotEvidence(mediaId);
            LocalDateTime now = LocalDateTime.now();
            if (mediaMapper.markDeleted(mediaId, target.getVersion(),
                    support.requiredUserId(), now) != 1) {
                throw AssetApiException.versionConflict(target.getVersion());
            }
            Long primaryMediaId = asset.getPrimaryMediaId();
            if (mediaId.equals(primaryMediaId)) {
                MediaObjectRecord next = mediaMapper.selectFirstReadyForUpdate(assetId);
                primaryMediaId = next == null ? null : next.getId();
                if (next != null && mediaMapper.updateMediaRole(
                        next.getId(), next.getVersion(), "PRIMARY", 1) != 1) {
                    throw AssetApiException.versionConflict(next.getVersion());
                }
            }
            updateAssetMediaState(asset, primaryMediaId);
            support.audit(UUID.randomUUID().toString(), assetId, "MEDIA_DELETE", request.reason(),
                    asset.getStatus(), asset.getStatus(), asset.getProjectId(), null, null);
            return imageState(asset);
        });
    }

    private Map<String, Object> createUpload(Long assetId, Integer assetVersion, Integer sortOrder,
                                             PreparedMedia prepared, String requestId,
                                             boolean[] retained) {
        AssetRecord asset = requireWritableAssetForUpdate(assetId, assetVersion);
        MediaObjectRecord duplicate = mediaMapper.selectReadyBySha(
                assetId, prepared.committed().sha256(), null);
        if (duplicate != null) {
            return uploadResponse(asset, mediaMapper.selectReadyMediaView(duplicate.getId()));
        }
        long readyCount = mediaMapper.countReadyByAsset(assetId);
        if (readyCount >= 5) {
            throw AssetApiException.mediaLimitExceeded();
        }
        boolean primary = readyCount == 0;
        MediaObjectRecord row = newMedia(assetId, primary ? "PRIMARY" : "GALLERY",
                sortOrder, prepared);
        mediaMapper.insertMedia(row);
        Long primaryMediaId = primary ? row.getId() : asset.getPrimaryMediaId();
        updateAssetMediaState(asset, primaryMediaId);
        support.audit(requestId, assetId, "MEDIA_UPLOAD", null,
                asset.getStatus(), asset.getStatus(), asset.getProjectId(), null, null);
        retained[0] = true;
        return uploadResponse(asset, mediaMapper.selectReadyMediaView(row.getId()));
    }

    private Map<String, Object> replaceReady(Long assetId, Long mediaId, Integer assetVersion,
                                             Integer mediaVersion, PreparedMedia prepared,
                                             String requestId, boolean[] retained) {
        AssetRecord asset = requireWritableAssetForUpdate(assetId, assetVersion);
        MediaObjectRecord old = mediaMapper.selectReadyMediaForUpdate(mediaId);
        requireOwnedVersion(old, assetId, mediaVersion);
        requireNotEvidence(mediaId);
        if (old.getSha256().equals(prepared.committed().sha256())) {
            return imageState(asset);
        }
        if (mediaMapper.selectReadyBySha(assetId, prepared.committed().sha256(), mediaId) != null) {
            throw AssetApiException.mediaDuplicateReady();
        }
        LocalDateTime now = LocalDateTime.now();
        if (mediaMapper.markDeleted(mediaId, mediaVersion,
                support.requiredUserId(), now) != 1) {
            throw AssetApiException.versionConflict(old.getVersion());
        }
        MediaObjectRecord replacement = newMedia(assetId, old.getRole(), old.getSortOrder(), prepared);
        mediaMapper.insertMedia(replacement);
        Long primaryMediaId = "PRIMARY".equals(old.getRole()) ? replacement.getId()
                : asset.getPrimaryMediaId();
        updateAssetMediaState(asset, primaryMediaId);
        support.audit(requestId, assetId, "MEDIA_REPLACE", null,
                asset.getStatus(), asset.getStatus(), asset.getProjectId(), null, null);
        retained[0] = true;
        return imageState(asset);
    }

    private void requireNotEvidence(Long mediaId) {
        if (mediaMapper.countLoanMediaRefs(mediaId) > 0
                || mediaMapper.countMaintenanceMediaRefs(mediaId) > 0) {
            throw AssetApiException.mediaEvidenceProtected();
        }
    }

    private void requireOwnedVersion(MediaObjectRecord media, Long assetId, Integer expectedVersion) {
        if (media == null || !assetId.equals(media.getOwnerId())) {
            throw AssetApiException.mediaNotFound();
        }
        if (!expectedVersion.equals(media.getVersion())) {
            throw AssetApiException.versionConflict(media.getVersion());
        }
    }

    private AssetRecord requireWritableAssetForUpdate(Long assetId, Integer expectedVersion) {
        AssetRecord asset = assetMapper.selectAssetForUpdate(assetId);
        if (asset == null) {
            throw AssetApiException.assetNotFound();
        }
        if (!expectedVersion.equals(asset.getVersion())) {
            throw AssetApiException.versionConflict(asset.getVersion());
        }
        return asset;
    }

    private MediaObjectRecord requireVisibleMedia(Long mediaId) {
        MediaObjectRecord media = mediaId == null ? null : mediaMapper.selectReadyMedia(mediaId);
        if (media == null) {
            throw AssetApiException.mediaNotFound();
        }
        requireVisibleAsset(media.getOwnerId());
        return media;
    }

    private void requireVisibleAsset(Long assetId) {
        if (assetId == null) {
            throw AssetApiException.mediaNotFound();
        }
        if (access.canViewAll()) {
            return;
        }
        AssetRecord asset = assetMapper.selectAssetById(assetId);
        if (asset == null) {
            throw AssetApiException.mediaNotFound();
        }
        if (asset.getProjectId() != null
                && assetMapper.countProjectMember(asset.getProjectId(), access.requiredUserId()) == 0) {
            throw AssetApiException.mediaNotFound();
        }
    }

    private void updateAssetMediaState(AssetRecord asset, Long primaryMediaId) {
        if (mediaMapper.updateAssetMediaState(asset.getId(), asset.getVersion(), primaryMediaId,
                support.requiredUserId(), LocalDateTime.now()) != 1) {
            throw AssetApiException.versionConflict(asset.getVersion());
        }
        asset.setVersion(asset.getVersion() + 1);
        asset.setPrimaryMediaId(primaryMediaId);
    }

    private MediaObjectRecord newMedia(Long assetId, String role, Integer sortOrder,
                                       PreparedMedia prepared) {
        CommittedMedia file = prepared.committed();
        MediaObjectRecord row = new MediaObjectRecord();
        row.setOwnerType("ASSET");
        row.setOwnerId(assetId);
        row.setRole(role);
        row.setStatus("READY");
        row.setOriginalFileName(prepared.originalFilename());
        row.setContentType(file.contentType());
        row.setSizeBytes(file.sizeBytes());
        row.setWidth(file.width());
        row.setHeight(file.height());
        row.setSha256(file.sha256());
        row.setOriginalObjectKey(file.originalObjectKey());
        row.setDisplayObjectKey(file.displayObjectKey());
        row.setSortOrder(sortOrder);
        row.setReadyDedupSlot(1);
        row.setReadyPrimarySlot("PRIMARY".equals(role) ? 1 : null);
        row.setVersion(1);
        row.setUploadedBy(support.requiredUserId());
        row.setUploadedAt(LocalDateTime.now());
        return row;
    }

    private PreparedMedia prepare(MultipartFile file) {
        if (file == null || file.getOriginalFilename() == null) {
            throw AssetApiException.invalid();
        }
        try {
            var staged = storage.stage(file.getInputStream());
            CommittedMedia committed = storage.commit(staged,
                    new MediaUploadDescriptor(file.getOriginalFilename(), file.getContentType()));
            return new PreparedMedia(file.getOriginalFilename().trim(), committed);
        } catch (MediaStorageException exception) {
            throw mapStorageException(exception);
        } catch (IOException exception) {
            throw AssetApiException.mediaStorageFailed();
        }
    }

    private AssetApiException mapStorageException(MediaStorageException exception) {
        return switch (exception.getReason()) {
            case TOO_LARGE -> AssetApiException.mediaTooLarge();
            case TYPE_UNSUPPORTED -> AssetApiException.mediaTypeUnsupported();
            case DECODE_FAILED -> AssetApiException.mediaDecodeFailed();
            case PROCESSING_FAILED -> AssetApiException.mediaProcessingFailed();
            default -> AssetApiException.mediaStorageFailed();
        };
    }

    private void validateMutation(Long assetId, Integer assetVersion, Integer sortOrder) {
        if (assetId == null || assetVersion == null || assetVersion < 1
                || sortOrder == null || sortOrder < 0 || sortOrder > 9999) {
            throw AssetApiException.invalid();
        }
    }

    private Map<String, Object> mutationDigest(Integer assetVersion, Integer mediaVersion,
                                                Integer sortOrder, PreparedMedia prepared) {
        Map<String, Object> digest = new LinkedHashMap<>();
        digest.put("assetVersion", assetVersion);
        digest.put("mediaVersion", mediaVersion);
        digest.put("sortOrder", sortOrder);
        digest.put("originalFilename", prepared.originalFilename());
        digest.put("contentType", prepared.committed().contentType());
        digest.put("sha256", prepared.committed().sha256());
        return digest;
    }

    private Map<String, Object> uploadResponse(AssetRecord asset, MediaObjectVO media) {
        Map<String, Object> response = imageState(asset);
        response.put("media", media);
        return response;
    }

    private Map<String, Object> imageState(AssetRecord asset) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("assetId", asset.getId());
        response.put("assetVersion", asset.getVersion());
        List<MediaObjectVO> images = mediaMapper.selectReadyByAsset(asset.getId());
        response.put("imageState", images.isEmpty() ? "PLACEHOLDER" : "READY");
        response.put("primaryMediaId", asset.getPrimaryMediaId());
        response.put("images", images);
        return response;
    }

    private void rollbackUnlessRetained(PreparedMedia prepared, boolean retained) {
        if (!retained) {
            storage.rollbackNewObject(prepared.committed());
        }
    }

    public record MediaContent(InputStream input, String contentType) { }

    private record PreparedMedia(String originalFilename, CommittedMedia committed) { }
}
