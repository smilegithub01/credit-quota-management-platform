package com.bank.creditquota.controller;

import com.bank.creditquota.common.ApiResponse;
import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.dto.fx.FxRevalAuditTxnDTO;
import com.bank.creditquota.dto.fx.FxRevalExposureItem;
import com.bank.creditquota.dto.fx.FxRevalResult;
import com.bank.creditquota.entity.CreditLedgerTxn;
import com.bank.creditquota.entity.CreditOccupancy;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.GroupRelationship;
import com.bank.creditquota.entity.RiskWarning;
import com.bank.creditquota.enums.DataRealm;
import com.bank.creditquota.enums.FxRevalDimension;
import com.bank.creditquota.enums.LedgerTxnType;
import com.bank.creditquota.enums.LockSource;
import com.bank.creditquota.mapper.CreditLedgerTxnMapper;
import com.bank.creditquota.mapper.CreditOccupancyMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.GroupRelationshipMapper;
import com.bank.creditquota.mapper.RiskWarningMapper;
import com.bank.creditquota.service.FxRevalService;
import com.bank.creditquota.service.LedgerSupport;
import com.bank.creditquota.service.LockBucketService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 手动三维汇率重算控制器（对接 PR-6 前端 POST /api/v1/quotas/fx-recalculate）。
 * 复用 PR-3 FxRevalService + PR-2 LockBucketService + t_credit_ledger_txn（只追加 FX_REVAL 流水）。
 */
@RestController
@RequestMapping("/api/v1/quotas")
public class FxRevalController {

    private static final String FX_LOCK_REF_PREFIX = "FX_REVAL_";

    private final FxRevalService fxRevalService;
    private final LockBucketService lockBucketService;
    private final CreditQuotaMapper creditQuotaMapper;
    private final CreditOccupancyMapper creditOccupancyMapper;
    private final CreditLedgerTxnMapper creditLedgerTxnMapper;
    private final GroupRelationshipMapper groupRelationshipMapper;
    private final RiskWarningMapper riskWarningMapper;

    @Autowired
    public FxRevalController(FxRevalService fxRevalService,
                             LockBucketService lockBucketService,
                             CreditQuotaMapper creditQuotaMapper,
                             @Autowired(required = false) CreditOccupancyMapper creditOccupancyMapper,
                             @Autowired(required = false) CreditLedgerTxnMapper creditLedgerTxnMapper,
                             @Autowired(required = false) GroupRelationshipMapper groupRelationshipMapper,
                             @Autowired(required = false) RiskWarningMapper riskWarningMapper) {
        this.fxRevalService = fxRevalService;
        this.lockBucketService = lockBucketService;
        this.creditQuotaMapper = creditQuotaMapper;
        this.creditOccupancyMapper = creditOccupancyMapper;
        this.creditLedgerTxnMapper = creditLedgerTxnMapper;
        this.groupRelationshipMapper = groupRelationshipMapper;
        this.riskWarningMapper = riskWarningMapper;
    }

    /** 兼容旧 6 参构造 */
    public FxRevalController(FxRevalService fxRevalService,
                             LockBucketService lockBucketService,
                             CreditQuotaMapper creditQuotaMapper,
                             CreditOccupancyMapper creditOccupancyMapper,
                             CreditLedgerTxnMapper creditLedgerTxnMapper,
                             GroupRelationshipMapper groupRelationshipMapper) {
        this(fxRevalService, lockBucketService, creditQuotaMapper, creditOccupancyMapper,
                creditLedgerTxnMapper, groupRelationshipMapper, null);
    }

    /**
     * 按维度（APPROVAL / CUSTOMER / GROUP）执行手动汇率重算：
     * - 写入只追加 FX_REVAL 账本流水
     * - 超占节点自动挂 FX_REVAL_BREACH 锁桶
     * - 敞口回落节点自动摘 FX_REVAL_BREACH 锁桶
     */
    @PostMapping("/fx-recalculate")
    public ResponseEntity<ApiResponse<FxRevalResult>> recalculateFx(@RequestBody Map<String, Object> body) {
        if (body == null) {
            throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                    UqmsErrorCode.B001.getCode() + ": 请求体不能为空");
        }
        String dimRaw = stringVal(body, "dimension");
        String targetId = stringVal(body, "targetId");
        if (dimRaw == null) {
            throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                    UqmsErrorCode.B001.getCode() + ": dimension 不能为空（APPROVAL / CUSTOMER / GROUP）");
        }
        FxRevalDimension dimension;
        try {
            dimension = FxRevalDimension.valueOf(dimRaw.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                    UqmsErrorCode.B001.getCode() + ": 非法 dimension=" + dimRaw + "，仅支持 APPROVAL / CUSTOMER / GROUP");
        }
        if (targetId == null) {
            throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                    UqmsErrorCode.B001.getCode() + ": targetId 不能为空");
        }

        LocalDate rateDate = parseDate(stringVal(body, "rateDate"));
        String operator = stringVal(body, "operator");
        if (operator == null) {
            operator = "MANUAL_FX_REVAL";
        }

        List<FxRevalExposureItem> candidates = loadCandidates(dimension, targetId);
        FxRevalResult result = fxRevalService.orchestrateManualReval(dimension, targetId, rateDate, candidates);

        // 1. 写入只追加 FX_REVAL 账本流水
        if (creditLedgerTxnMapper != null && result.getAuditTxns() != null) {
            for (FxRevalAuditTxnDTO audit : result.getAuditTxns()) {
                CreditLedgerTxn txn = new CreditLedgerTxn();
                txn.setTxnNo(LedgerSupport.newTxnNo());
                txn.setQuotaId(audit.getQuotaId());
                txn.setOccupancyId(audit.getOccupancyId());
                txn.setCustomerId(audit.getCustomerId());
                txn.setSourceSystem("FX_REVAL");
                txn.setIdempotencyKey(txn.getTxnNo());
                txn.setBusinessRefNo(FX_LOCK_REF_PREFIX + dimension.name() + "_" + targetId);
                txn.setTxnType(LedgerTxnType.FX_REVAL.name());
                txn.setOrigCurrency(audit.getOrigCurrency());
                txn.setDeltaNominal(audit.getDeltaNominal());
                txn.setDeltaMitigant(audit.getDeltaMitigant());
                txn.setDeltaExposure(audit.getDeltaExposure());
                txn.setOldFxRate(audit.getOldFxRate());
                txn.setNewFxRate(audit.getNewFxRate());
                txn.setEventVersion(0L);
                txn.setOperator(operator);
                txn.setRemark(audit.getRemark());
                txn.setCreatedTime(LocalDateTime.now());
                creditLedgerTxnMapper.insert(txn);
            }
        }

        // 2. 三档容差处理：第一档仅 WARN、第二档挂 FX_REVAL_BREACH + cure_deadline(T+5)、第三档硬锁 ALL_OUTFLOW
        String lockRef = FX_LOCK_REF_PREFIX + dimension.name() + "_" + targetId;
        if (riskWarningMapper != null && result.getWarnQuotaIds() != null) {
            for (Long quotaId : result.getWarnQuotaIds()) {
                CreditQuota q = creditQuotaMapper.selectById(quotaId);
                RiskWarning warning = new RiskWarning();
                warning.setCustomerId(q != null ? q.getCustomerId() : null);
                warning.setWarningType("FX_REVAL_WARN");
                warning.setWarningCode("UQMS-FX-WARN-" + quotaId);
                warning.setWarningTitle("汇率重估轻微超限预警");
                warning.setWarningContent("quotaId=" + quotaId + " 汇率重估敞口超限处于 <=2% 且 <=50万 容差内，仅记账告警");
                warning.setRiskLevel("MEDIUM");
                warning.setWarningStatus("PENDING");
                warning.setWarningDate(LocalDateTime.now());
                warning.setCreatedBy(operator);
                warning.setCreatedTime(LocalDateTime.now());
                warning.setUpdatedTime(LocalDateTime.now());
                riskWarningMapper.insert(warning);
            }
        }
        if (result.getCureQuotaIds() != null) {
            for (Long quotaId : result.getCureQuotaIds()) {
                LocalDate deadline = result.getQuotaCureDeadlineMap() != null
                        ? result.getQuotaCureDeadlineMap().get(quotaId)
                        : FxRevalService.addBusinessDays(rateDate, 5);
                lockBucketService.lock(quotaId, LockSource.FX_REVAL_BREACH, lockRef,
                        "NEW_OCCUPY", "汇率重估敞口超限(2%-5%)，宽限期截止 " + deadline, operator, deadline);
            }
        }
        if (result.getHardLockQuotaIds() != null) {
            for (Long quotaId : result.getHardLockQuotaIds()) {
                lockBucketService.lock(quotaId, LockSource.FX_REVAL_BREACH, lockRef,
                        "ALL_OUTFLOW", "汇率重估敞口超限(>5%或限额无效)，执行硬锁", operator);
            }
        }
        // 兼容仅填充 breachQuotaIds 未填充三档字段的旧调用/mock
        boolean noTierLists = result.getWarnQuotaIds() == null
                && result.getCureQuotaIds() == null
                && result.getHardLockQuotaIds() == null;
        if (noTierLists && result.getBreachQuotaIds() != null) {
            for (Long quotaId : result.getBreachQuotaIds()) {
                lockBucketService.lock(quotaId, LockSource.FX_REVAL_BREACH, lockRef,
                        "NEW_OCCUPY", "汇率重估导致折算敞口超限", operator);
            }
        }

        // 3. 回落摘 FX_REVAL_BREACH 锁桶
        if (result.getUnlockCandidateQuotaIds() != null) {
            for (Long quotaId : result.getUnlockCandidateQuotaIds()) {
                lockBucketService.unlock(quotaId, LockSource.FX_REVAL_BREACH, lockRef,
                        operator, "汇率重估后敞口回落至限额内");
            }
        }

        // 4. 同步重算祖先集团敞口
        recalculateAncestorGroupExposure(result.getQuotaDeltaExposureMap());

        return ResponseEntity.ok(ApiResponse.ok(result));
    }

    private List<FxRevalExposureItem> loadCandidates(FxRevalDimension dimension, String targetId) {
        List<CreditQuota> quotas = switch (dimension) {
            case CUSTOMER -> safeList(creditQuotaMapper.selectByCustomerId(targetId));
            case APPROVAL -> safeList(creditQuotaMapper.selectAll()).stream()
                    .filter(q -> q.getApprovalId() != null && targetId.equals(String.valueOf(q.getApprovalId())))
                    .toList();
            case GROUP -> loadGroupQuotas(targetId);
        };

        Map<Long, Boolean> activeFxLockMap = new LinkedHashMap<>();
        List<FxRevalExposureItem> items = new ArrayList<>();
        for (CreditQuota quota : quotas) {
            if (quota == null || quota.getQuotaId() == null) {
                continue;
            }
            // 按 QuotaResolver realm=STORY 过滤，严禁混入 SIM 数据
            String realm = quota.getDataRealm();
            if (realm != null && !realm.isBlank() && !DataRealm.STORY.name().equalsIgnoreCase(realm.trim())) {
                continue;
            }
            boolean hasFxLock = activeFxLockMap.computeIfAbsent(quota.getQuotaId(), id -> {
                var locks = lockBucketService.listActiveLocks(id);
                return locks != null && locks.stream()
                        .anyMatch(l -> LockSource.FX_REVAL_BREACH.name().equalsIgnoreCase(l.getLockSource()));
            });

            if (creditOccupancyMapper != null) {
                List<CreditOccupancy> occupancies = creditOccupancyMapper.selectByQuotaIdAndStatus(quota.getQuotaId(), "CONFIRMED");
                if (occupancies != null && !occupancies.isEmpty()) {
                    for (CreditOccupancy occ : occupancies) {
                        FxRevalExposureItem item = new FxRevalExposureItem();
                        item.setQuotaId(quota.getQuotaId());
                        item.setOccupancyId(occ.getOccupancyId());
                        item.setApprovalId(quota.getApprovalId());
                        item.setCustomerId(quota.getCustomerId());
                        item.setGroupId(dimension == FxRevalDimension.GROUP ? targetId : null);
                        item.setCurrency(occ.getOrigCurrency());
                        item.setOrigAmt(occ.getOrigAmt());
                        item.setOldFxRate(occ.getFxRate());
                        item.setCcfRate(occ.getCcfRate() != null ? occ.getCcfRate() : BigDecimal.ONE);
                        item.setCurrentMitigantNetCny(occ.getMitigantDeductedAmt());
                        item.setQuotaLimitAmt(LedgerSupport.effectiveExposureLimit(quota));
                        item.setCurrentQuotaExposureOccupied(LedgerSupport.nz(quota.getExposureOccupied()));
                        item.setHasActiveFxRevalLock(hasFxLock);
                        items.add(item);
                    }
                }
            }
        }
        return items;
    }

    private List<CreditQuota> loadGroupQuotas(String groupId) {
        if (groupRelationshipMapper == null) {
            return List.of();
        }
        List<CreditQuota> result = new ArrayList<>(safeList(creditQuotaMapper.selectByCustomerId(groupId)));
        List<GroupRelationship> rels = groupRelationshipMapper.selectByParentCustomerId(groupId);
        if (rels != null) {
            for (GroupRelationship rel : rels) {
                if (rel.getChildCustomerId() != null) {
                    result.addAll(safeList(creditQuotaMapper.selectByCustomerId(rel.getChildCustomerId())));
                }
            }
        }
        return result;
    }

    /** 沿 parent_quota_id 链条同步重算祖先集团敞口 */
    private void recalculateAncestorGroupExposure(Map<Long, BigDecimal> quotaDeltaExposureMap) {
        if (quotaDeltaExposureMap == null || quotaDeltaExposureMap.isEmpty()) {
            return;
        }
        Map<Long, BigDecimal> ancestorDeltas = new LinkedHashMap<>();
        for (Map.Entry<Long, BigDecimal> entry : quotaDeltaExposureMap.entrySet()) {
            BigDecimal delta = entry.getValue();
            if (delta == null || delta.compareTo(BigDecimal.ZERO) == 0) {
                continue;
            }
            CreditQuota current = creditQuotaMapper.selectById(entry.getKey());
            int guard = 0;
            while (current != null && current.getParentQuotaId() != null && guard++ < 10) {
                CreditQuota parent = creditQuotaMapper.selectById(current.getParentQuotaId());
                if (parent == null || parent.getQuotaId() == null) {
                    break;
                }
                ancestorDeltas.merge(parent.getQuotaId(), delta, BigDecimal::add);
                current = parent;
            }
        }
        for (Map.Entry<Long, BigDecimal> entry : ancestorDeltas.entrySet()) {
            CreditQuota ancestor = creditQuotaMapper.selectById(entry.getKey());
            if (ancestor == null) {
                continue;
            }
            LedgerSupport.ensureLedgerInitialized(ancestor);
            BigDecimal nextConfExp = LedgerSupport.nz(ancestor.getConfirmedExposure()).add(entry.getValue()).max(BigDecimal.ZERO);
            ancestor.setConfirmedExposure(nextConfExp);
            LedgerSupport.refreshDerivedFields(ancestor);
            ancestor.setUpdatedTime(LocalDateTime.now());
            creditQuotaMapper.updateByIdWithVersion(ancestor);
        }
    }

    private List<CreditQuota> safeList(List<CreditQuota> list) {
        return list == null ? List.of() : list;
    }

    private String stringVal(Map<String, Object> map, String key) {
        Object v = map.get(key);
        if (v == null) {
            return null;
        }
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? null : s;
    }

    private LocalDate parseDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return LocalDate.now();
        }
        try {
            return LocalDate.parse(raw.trim());
        } catch (Exception e) {
            throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                    UqmsErrorCode.B001.getCode() + ": rateDate 格式需为 YYYY-MM-DD");
        }
    }
}
