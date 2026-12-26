package com.usn.labhub.user.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.usn.labhub.user.common.utils.UserContext;
import com.usn.labhub.user.domain.dto.fabrication.BomCreateDTO;
import com.usn.labhub.user.domain.dto.fabrication.BomLineCreateDTO;
import com.usn.labhub.user.domain.dto.fabrication.FabricationBatchCreateDTO;
import com.usn.labhub.user.domain.dto.fabrication.FabricationOrderCreateDTO;
import com.usn.labhub.user.domain.dto.fabrication.FabricationRuleUpsertDTO;
import com.usn.labhub.user.domain.entity.fabrication.FabricationBatchRecord;
import com.usn.labhub.user.domain.entity.fabrication.HardwareBomLineRecord;
import com.usn.labhub.user.domain.entity.fabrication.HardwareBomRecord;
import com.usn.labhub.user.domain.entity.fabrication.FabricationOrderRecord;
import com.usn.labhub.user.domain.entity.fabrication.FabricationSerialRecord;
import com.usn.labhub.user.domain.entity.fabrication.HardwareFabricationRuleRecord;
import com.usn.labhub.user.domain.entity.hardware.HardwareProductRecord;
import com.usn.labhub.user.domain.entity.hardware.HardwareProjectContext;
import com.usn.labhub.user.domain.entity.hardware.HardwareVersionRecord;
import com.usn.labhub.user.domain.vo.fabrication.FabricationBatchVO;
import com.usn.labhub.user.domain.vo.fabrication.FabricationOrderVO;
import com.usn.labhub.user.domain.vo.fabrication.HardwareBomLineVO;
import com.usn.labhub.user.domain.vo.fabrication.HardwareBomVO;
import com.usn.labhub.user.domain.vo.fabrication.HardwareFabricationRuleVO;
import com.usn.labhub.user.domain.vo.hardware.HardwareAttachmentVO;
import com.usn.labhub.user.fabrication.FabricationApiException;
import com.usn.labhub.user.fabrication.FabricationStateMachine;
import com.usn.labhub.user.hardware.HardwareAccessPolicy;
import com.usn.labhub.user.hardware.HardwareStateMachine;
import com.usn.labhub.user.hardware.HardwareSupport;
import com.usn.labhub.user.mapper.FabricationMapper;
import com.usn.labhub.user.mapper.HardwareMediaMapper;
import com.usn.labhub.user.mapper.HardwareMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.regex.Pattern;

@Service
public class FabricationService {

    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{1,40}$");
    private static final Pattern RULE_PREFIX_PATTERN = Pattern.compile("^[A-Z0-9-]{1,16}$");
    private static final DateTimeFormatter UTC_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'");
    private static final Set<String> READ_ONLY_PROJECT_STATUSES =
            Set.of("PAUSED", "COMPLETED", "ARCHIVED");

    private final HardwareMapper hardwareMapper;
    private final FabricationMapper fabricationMapper;
    private final HardwareMediaMapper mediaMapper;
    private final HardwareAccessPolicy accessPolicy;
    private final HardwareSupport support;
    private final ObjectMapper objectMapper;
    private final Environment environment;

    public FabricationService(HardwareMapper hardwareMapper, FabricationMapper fabricationMapper,
                              HardwareMediaMapper mediaMapper, HardwareAccessPolicy accessPolicy,
                              HardwareSupport support, ObjectMapper objectMapper,
                              Environment environment) {
        this.hardwareMapper = hardwareMapper;
        this.fabricationMapper = fabricationMapper;
        this.mediaMapper = mediaMapper;
        this.accessPolicy = accessPolicy;
        this.support = support;
        this.objectMapper = objectMapper;
        this.environment = environment;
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

    public List<FabricationOrderVO> listOrders(Long projectId, Long productId, Long versionId) {
        requireReadContext(projectId);
        requireVersionChain(projectId, productId, versionId, false);
        return fabricationMapper.selectOrdersByVersion(versionId).stream()
                .map(order -> toOrderVO(order, projectId))
                .toList();
    }

    public FabricationOrderVO getOrder(Long projectId, Long productId, Long versionId,
                                       Long orderId) {
        requireReadContext(projectId);
        requireVersionChain(projectId, productId, versionId, false);
        FabricationOrderRecord order = fabricationMapper.selectOrderById(orderId);
        if (order == null || !versionId.equals(order.getHardwareVersionId())) {
            throw FabricationApiException.notFound();
        }
        return toOrderVO(order, projectId);
    }

    @Transactional
    public Map<String, Object> createOrder(Long projectId, Long productId, Long versionId,
                                           FabricationOrderCreateDTO request,
                                           String idempotencyKey) {
        requireManageContext(projectId);
        return support.idempotent("W51_CREATE_ORDER", idempotencyKey, request, () -> {
            Long actorId = requiredUserId();
            requireVersionChain(projectId, productId, versionId, true);

            HardwareBomRecord bom = fabricationMapper.selectBomById(request.getBomId());
            if (bom == null || !versionId.equals(bom.getHardwareVersionId())
                    || !FabricationStateMachine.BOM_PUBLISHED.equals(bom.getStatus())) {
                throw FabricationApiException.versionUnavailable();
            }
            Integer quantity = request.getQuantity();
            if (quantity == null || quantity < 1 || quantity > 10000) {
                throw FabricationApiException.invalidParameter("数量须在 1..10000");
            }
            String supplier = trimToNull(request.getSupplier());
            if (supplier == null) {
                throw FabricationApiException.invalidParameter("供应商不能为空");
            }
            String orderNo = request.getOrderNo().trim();
            String normalizedOrderNo = normalizeCode(orderNo);
            LocalDateTime fabricatedAt = parseFabricatedAt(request.getFabricatedAt());
            List<Long> attachmentIds = validateAttachments(versionId, request.getAttachmentIds());

            LocalDateTime now = LocalDateTime.now();
            FabricationOrderRecord order = new FabricationOrderRecord();
            order.setProjectId(projectId);
            order.setHardwareVersionId(versionId);
            order.setBomId(request.getBomId());
            order.setOrderNo(orderNo);
            order.setNormalizedOrderNo(normalizedOrderNo);
            order.setFabricatedAt(fabricatedAt);
            order.setSupplier(supplier);
            order.setQuantity(quantity);
            order.setProducedQuantity(0);
            order.setAttachmentIdsJson(writeListJson(attachmentIds));
            order.setStatus(FabricationStateMachine.ORDER_DRAFT);
            order.setVersion(0L);
            order.setCreatedBy(actorId);
            order.setUpdatedBy(actorId);
            order.setCreateTime(now);
            order.setUpdateTime(now);
            try {
                fabricationMapper.insertOrder(order);
            } catch (DuplicateKeyException exception) {
                throw FabricationApiException.duplicate();
            }
            return toOrderVO(order, projectId);
        });
    }

    @Transactional
    public Map<String, Object> confirmOrder(Long projectId, Long productId, Long versionId,
                                            Long orderId, String idempotencyKey, String ifMatch) {
        return transitionOrder(projectId, productId, versionId, orderId, idempotencyKey, ifMatch,
                FabricationStateMachine.ORDER_ORDERED);
    }

    @Transactional
    public Map<String, Object> cancelOrder(Long projectId, Long productId, Long versionId,
                                           Long orderId, String idempotencyKey, String ifMatch) {
        return transitionOrder(projectId, productId, versionId, orderId, idempotencyKey, ifMatch,
                FabricationStateMachine.ORDER_CANCELLED);
    }

    private Map<String, Object> transitionOrder(Long projectId, Long productId, Long versionId,
                                                Long orderId, String idempotencyKey, String ifMatch,
                                                String toStatus) {
        requirePrivilegedContext(projectId);
        return support.idempotent("W51_TRANSITION_ORDER_" + toStatus, idempotencyKey,
                Map.of("orderId", orderId), () -> {
                    Long actorId = requiredUserId();
                    requireVersionChain(projectId, productId, versionId, true);
                    FabricationOrderRecord order = fabricationMapper.selectOrderForUpdate(orderId);
                    if (order == null || !versionId.equals(order.getHardwareVersionId())) {
                        throw FabricationApiException.notFound();
                    }
                    support.requireIfMatch(ifMatch, order.getVersion());
                    if (!FabricationStateMachine.ORDER_DRAFT.equals(order.getStatus())) {
                        throw FabricationApiException.immutable();
                    }
                    int updated = fabricationMapper.updateOrderStatus(
                            orderId, order.getVersion(),
                            FabricationStateMachine.ORDER_DRAFT, toStatus,
                            actorId, LocalDateTime.now());
                    if (updated != 1) {
                        throw FabricationApiException.staleVersion();
                    }
                    return toOrderVO(fabricationMapper.selectOrderById(orderId), projectId);
                });
    }

    public HardwareFabricationRuleVO getRule(Long projectId, Long productId, Long versionId) {
        requireReadContext(projectId);
        requireVersionChain(projectId, productId, versionId, false);
        HardwareFabricationRuleRecord rule =
                fabricationMapper.selectRuleByVersion(versionId);
        return rule == null ? null : toRuleVO(rule, projectId);
    }

    @Transactional
    public Map<String, Object> upsertRule(Long projectId, Long productId, Long versionId,
                                          FabricationRuleUpsertDTO request,
                                          String idempotencyKey, String ifNoneMatch,
                                          String ifMatch) {
        requirePrivilegedContext(projectId);
        String normalizedNoneMatch = ifNoneMatch == null ? "" : ifNoneMatch.trim();
        String normalizedIfMatch = ifMatch == null ? "" : ifMatch.trim();
        Map<String, Object> condition = Map.of(
                "request", request, "ifNoneMatch", normalizedNoneMatch,
                "ifMatch", normalizedIfMatch);
        return support.idempotent("W51_UPSERT_RULE", idempotencyKey, condition, () -> {
            Long actorId = requiredUserId();
            requireVersionChain(projectId, productId, versionId, true);

            String prefix = trimToNull(request.getPrefix());
            if (prefix == null || !RULE_PREFIX_PATTERN.matcher(prefix).matches()) {
                throw FabricationApiException.invalidParameter(
                        "prefix 仅允许 1..16 位大写字母、数字或短横线");
            }
            Integer digits = request.getDigits();
            if (digits == null || digits < 1 || digits > 9) {
                throw FabricationApiException.invalidParameter("digits 须在 1..9");
            }
            String mode = trimToNull(request.getMode());
            if (!FabricationStateMachine.RULE_RANGE.equals(mode)
                    && !FabricationStateMachine.RULE_LIST.equals(mode)) {
                throw FabricationApiException.invalidParameter("mode 仅支持 RANGE 或 LIST");
            }

            LocalDateTime now = LocalDateTime.now();
            HardwareFabricationRuleRecord rule =
                    fabricationMapper.selectRuleByVersionForUpdate(versionId);
            if (rule == null) {
                if (!"*".equals(normalizedNoneMatch)) {
                    throw FabricationApiException.invalidParameter(
                            "首次创建规则需 If-None-Match: *");
                }
                HardwareFabricationRuleRecord created = new HardwareFabricationRuleRecord();
                created.setHardwareVersionId(versionId);
                created.setPrefix(prefix);
                created.setDigits(digits);
                created.setMode(mode);
                created.setLocked(false);
                created.setVersion(0L);
                created.setCreatedBy(actorId);
                created.setUpdatedBy(actorId);
                created.setCreateTime(now);
                created.setUpdateTime(now);
                try {
                    fabricationMapper.insertRule(created);
                } catch (DuplicateKeyException exception) {
                    throw FabricationApiException.staleVersion();
                }
                return toRuleVO(fabricationMapper.selectRuleByVersion(versionId), projectId);
            }

            support.requireIfMatch(ifMatch, rule.getVersion());
            if (Boolean.TRUE.equals(rule.getLocked())) {
                throw FabricationApiException.immutable();
            }
            int updated = fabricationMapper.updateRule(
                    rule.getId(), rule.getVersion(), prefix, digits, mode, actorId, now);
            if (updated != 1) {
                throw FabricationApiException.staleVersion();
            }
            return toRuleVO(fabricationMapper.selectRuleById(rule.getId()), projectId);
        });
    }

    public List<FabricationBatchVO> listBatches(Long projectId, Long productId, Long versionId,
                                                Long orderId) {
        requireReadContext(projectId);
        requireVersionChain(projectId, productId, versionId, false);
        FabricationOrderRecord order = fabricationMapper.selectOrderById(orderId);
        if (order == null || !versionId.equals(order.getHardwareVersionId())) {
            throw FabricationApiException.notFound();
        }
        return fabricationMapper.selectBatchesByOrder(orderId).stream()
                .map(batch -> toBatchVO(batch, projectId))
                .toList();
    }

    public FabricationBatchVO getBatch(Long projectId, Long productId, Long versionId,
                                       Long orderId, Long batchId) {
        requireReadContext(projectId);
        requireVersionChain(projectId, productId, versionId, false);
        FabricationOrderRecord order = fabricationMapper.selectOrderById(orderId);
        if (order == null || !versionId.equals(order.getHardwareVersionId())) {
            throw FabricationApiException.notFound();
        }
        FabricationBatchRecord batch = fabricationMapper.selectBatchById(batchId);
        if (batch == null || !orderId.equals(batch.getFabricationOrderId())) {
            throw FabricationApiException.notFound();
        }
        return toBatchVO(batch, projectId);
    }

    @Transactional
    public Map<String, Object> createBatch(Long projectId, Long productId, Long versionId,
                                           Long orderId, FabricationBatchCreateDTO request,
                                           String idempotencyKey) {
        requirePrivilegedContext(projectId);
        return support.idempotent("W51_CREATE_BATCH", idempotencyKey, request, () -> {
            Long actorId = requiredUserId();
            requireVersionChain(projectId, productId, versionId, true);

            FabricationOrderRecord order = fabricationMapper.selectOrderForUpdate(orderId);
            if (order == null || !versionId.equals(order.getHardwareVersionId())
                    || !projectId.equals(order.getProjectId())) {
                throw FabricationApiException.notFound();
            }
            if (!FabricationStateMachine.ORDER_ORDERED.equals(order.getStatus())) {
                throw FabricationApiException.immutable();
            }

            HardwareFabricationRuleRecord rule =
                    fabricationMapper.selectRuleByVersionForUpdate(versionId);
            if (rule == null) {
                throw FabricationApiException.versionUnavailable();
            }
            if (request.getRuleVersion() == null
                    || request.getRuleVersion().longValue() != rule.getVersion().longValue()) {
                throw FabricationApiException.staleVersion();
            }

            String batchNo = request.getBatchNo().trim();
            String normalizedBatchNo = normalizeCode(batchNo);
            Integer quantity = request.getQuantity();
            if (quantity == null || quantity < 1 || quantity > 10000) {
                throw FabricationApiException.invalidParameter("quantity 须在 1..10000");
            }

            List<Integer> numbers = generateNumbers(rule, request, quantity);
            Integer start = FabricationStateMachine.RULE_RANGE.equals(rule.getMode())
                    ? request.getStart() : null;
            int produced = order.getProducedQuantity() == null ? 0 : order.getProducedQuantity();
            if ((long) produced + quantity > order.getQuantity()) {
                throw FabricationApiException.quantityExceeded();
            }
            int newProduced = produced + quantity;
            String toStatus = newProduced == order.getQuantity()
                    ? FabricationStateMachine.ORDER_COMPLETED
                    : FabricationStateMachine.ORDER_ORDERED;

            LocalDateTime now = LocalDateTime.now();
            FabricationBatchRecord batch = new FabricationBatchRecord();
            batch.setProjectId(projectId);
            batch.setHardwareVersionId(versionId);
            batch.setFabricationOrderId(orderId);
            batch.setRuleId(rule.getId());
            batch.setBatchNo(batchNo);
            batch.setNormalizedBatchNo(normalizedBatchNo);
            batch.setQuantity(quantity);
            batch.setStart(start);
            batch.setNumbersJson(FabricationStateMachine.RULE_LIST.equals(rule.getMode())
                    ? writeIntListJson(numbers) : null);
            batch.setStatus(FabricationStateMachine.BATCH_RECORDED);
            batch.setVersion(0L);
            batch.setCreatedBy(actorId);
            batch.setUpdatedBy(actorId);
            batch.setCreateTime(now);
            batch.setUpdateTime(now);
            try {
                fabricationMapper.insertBatch(batch);
            } catch (DuplicateKeyException exception) {
                throw FabricationApiException.duplicate();
            }

            try {
                for (Integer number : numbers) {
                    FabricationSerialRecord serial = new FabricationSerialRecord();
                    serial.setBatchId(batch.getId());
                    serial.setHardwareVersionId(versionId);
                    serial.setSerial(serialValue(rule.getPrefix(), rule.getDigits(), number));
                    serial.setSerialNumber(number);
                    serial.setCreatedBy(actorId);
                    serial.setCreateTime(now);
                    fabricationMapper.insertSerial(serial);
                }
            } catch (DuplicateKeyException exception) {
                throw FabricationApiException.serialConflict();
            }
            failIfConfigured("AFTER_FIRST_SERIAL");

            int updated = fabricationMapper.updateOrderProduced(
                    orderId, order.getVersion(), newProduced, toStatus, actorId, now);
            if (updated != 1) {
                throw FabricationApiException.staleVersion();
            }
            if (Boolean.FALSE.equals(rule.getLocked())) {
                int locked = fabricationMapper.lockRule(rule.getId(), rule.getVersion(),
                        actorId, now);
                if (locked != 1) {
                    throw FabricationApiException.staleVersion();
                }
            }
            return toBatchVO(fabricationMapper.selectBatchById(batch.getId()), projectId);
        });
    }

    private List<Integer> generateNumbers(HardwareFabricationRuleRecord rule,
                                          FabricationBatchCreateDTO request, int quantity) {
        long max = 1;
        for (int i = 0; i < rule.getDigits(); i++) {
            max *= 10;
        }
        max -= 1;
        if (FabricationStateMachine.RULE_RANGE.equals(rule.getMode())) {
            if (request.getStart() == null
                    || (request.getNumbers() != null && !request.getNumbers().isEmpty())) {
                throw FabricationApiException.invalidParameter("RANGE 仅传 start");
            }
            List<Integer> result = new ArrayList<>();
            for (int i = 0; i < quantity; i++) {
                int number = request.getStart() + i;
                if (number < 1 || number > max) {
                    throw FabricationApiException.invalidParameter("序列号超出位数范围");
                }
                result.add(number);
            }
            return result;
        }

        if (request.getStart() != null) {
            throw FabricationApiException.invalidParameter("LIST 不传 start");
        }
        List<Integer> numbers = request.getNumbers();
        if (numbers == null || numbers.size() != quantity) {
            throw FabricationApiException.invalidParameter("LIST 长度须等于 quantity");
        }
        Set<Integer> seen = new HashSet<>();
        for (Integer number : numbers) {
            if (number == null || number < 1 || number > max || !seen.add(number)) {
                throw FabricationApiException.invalidParameter("LIST 序号非法或重复");
            }
        }
        return new ArrayList<>(numbers);
    }

    private String serialValue(String prefix, int digits, int number) {
        return prefix + String.format("%0" + digits + "d", number);
    }

    private void failIfConfigured(String point) {
        String configured = environment.getProperty("usnhub.fabrication.test-fault-point");
        if (Arrays.asList(environment.getActiveProfiles()).contains("test")
                && point.equals(configured)) {
            throw FabricationApiException.transactionFailed();
        }
    }

    private HardwareFabricationRuleVO toRuleVO(HardwareFabricationRuleRecord rule,
                                               Long projectId) {
        HardwareFabricationRuleVO vo = new HardwareFabricationRuleVO();
        vo.setId(rule.getId());
        vo.setProjectId(projectId);
        vo.setHardwareVersionId(rule.getHardwareVersionId());
        vo.setPrefix(rule.getPrefix());
        vo.setDigits(rule.getDigits());
        vo.setMode(rule.getMode());
        vo.setLocked(rule.getLocked());
        vo.setVersion(rule.getVersion());
        return vo;
    }

    private FabricationBatchVO toBatchVO(FabricationBatchRecord batch, Long projectId) {
        FabricationBatchVO vo = new FabricationBatchVO();
        vo.setId(batch.getId());
        vo.setProjectId(projectId);
        vo.setHardwareVersionId(batch.getHardwareVersionId());
        vo.setVersion(batch.getVersion());
        vo.setBatchNo(batch.getBatchNo());
        vo.setQuantity(batch.getQuantity());
        vo.setStart(batch.getStart());
        vo.setNumbers(parseIntListJson(batch.getNumbersJson()));
        vo.setOrderId(batch.getFabricationOrderId());
        vo.setRuleId(batch.getRuleId());
        vo.setSerials(fabricationMapper.selectSerialsByBatch(batch.getId()).stream()
                .map(FabricationSerialRecord::getSerial)
                .toList());
        vo.setStatus(batch.getStatus());
        return vo;
    }

    private String writeIntListJson(List<Integer> numbers) {
        try {
            return objectMapper.writeValueAsString(numbers);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot serialize number list", exception);
        }
    }

    private List<Integer> parseIntListJson(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(value, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot parse number list", exception);
        }
    }

    private List<Long> validateAttachments(Long versionId, List<Long> attachmentIds) {
        if (attachmentIds == null || attachmentIds.isEmpty()) {
            return List.of();
        }
        Set<Long> readyIds = mediaMapper.selectReadyAttachments(versionId).stream()
                .map(HardwareAttachmentVO::getMediaId)
                .collect(Collectors.toSet());
        LinkedHashSet<Long> deduped = new LinkedHashSet<>();
        for (Long mediaId : attachmentIds) {
            if (mediaId == null || !readyIds.contains(mediaId)) {
                throw FabricationApiException.invalidParameter("附件不存在或不可用");
            }
            deduped.add(mediaId);
        }
        return new ArrayList<>(deduped);
    }

    private LocalDateTime parseFabricatedAt(String value) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty()) {
            throw FabricationApiException.invalidParameter("打板时间不能为空");
        }
        try {
            OffsetDateTime offset = OffsetDateTime.parse(trimmed);
            Instant instant = offset.toInstant();
            if (instant.isAfter(Instant.now())) {
                throw FabricationApiException.invalidParameter("打板时间不能晚于当前时间");
            }
            return instant.atZone(ZoneOffset.UTC).toLocalDateTime();
        } catch (DateTimeParseException exception) {
            throw FabricationApiException.invalidParameter("打板时间格式错误");
        }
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

    private FabricationOrderVO toOrderVO(FabricationOrderRecord order, Long projectId) {
        FabricationOrderVO vo = new FabricationOrderVO();
        vo.setId(order.getId());
        vo.setProjectId(projectId);
        vo.setHardwareVersionId(order.getHardwareVersionId());
        vo.setBomId(order.getBomId());
        vo.setOrderNo(order.getOrderNo());
        vo.setFabricatedAt(formatUtc(order.getFabricatedAt()));
        vo.setSupplier(order.getSupplier());
        vo.setQuantity(order.getQuantity());
        vo.setProducedQuantity(order.getProducedQuantity());
        vo.setStatus(order.getStatus());
        vo.setVersion(order.getVersion());
        vo.setAttachmentIds(parseListJson(order.getAttachmentIdsJson()));
        return vo;
    }

    private String formatUtc(LocalDateTime value) {
        return value == null ? null : value.format(UTC_FORMATTER);
    }

    private String writeListJson(List<Long> ids) {
        try {
            return objectMapper.writeValueAsString(ids);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot serialize id list", exception);
        }
    }

    private List<Long> parseListJson(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(value, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot parse id list", exception);
        }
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
