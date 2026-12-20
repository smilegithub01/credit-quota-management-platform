package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.dto.fx.FxRevalAuditTxnDTO;
import com.bank.creditquota.dto.fx.FxRevalExposureItem;
import com.bank.creditquota.dto.fx.FxRevalResult;
import com.bank.creditquota.entity.FxRate;
import com.bank.creditquota.enums.FxRevalDimension;
import com.bank.creditquota.enums.LedgerTxnType;
import com.bank.creditquota.enums.LockSource;
import com.bank.creditquota.mapper.FxRateMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * t_fx_rate 当日固定牌价维护与三维（APPROVAL / CUSTOMER / GROUP）手动汇率重算编排服务。
 */
@Service
@RequiredArgsConstructor
public class FxRevalService {

    private static final String BASE_CURRENCY = "CNY";
    private static final BigDecimal ZERO_AMT = new BigDecimal("0.00");
    private static final BigDecimal ONE_RATE = new BigDecimal("1.000000");
    public static final String TIER_WARN_ONLY = "WARN_ONLY";
    public static final String TIER_CURE_REQUIRED = "CURE_REQUIRED";
    public static final String TIER_HARD_LOCK = "HARD_LOCK";
    private static final BigDecimal WARN_ABS_LIMIT_CNY = new BigDecimal("500000.00");
    private static final BigDecimal WARN_RATIO_LIMIT = new BigDecimal("0.02");
    private static final BigDecimal CURE_RATIO_LIMIT = new BigDecimal("0.05");
    private static final int CURE_BUSINESS_DAYS = 5;

    private final FxRateMapper fxRateMapper;

    /**
     * 维护当日固定外汇牌价（同一天同一币种幂等覆盖更新）。
     */
    public FxRate upsertDailyRate(String currency, LocalDate rateDate, BigDecimal rate, String source, String operator) {
        if (currency == null || currency.isBlank()) {
            throw new BusinessException(400, "UQMS-B001: 币种不能为空");
        }
        if (rate == null || rate.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(400, "UQMS-B001: 牌价必须大于 0");
        }
        String normalizedCurrency = currency.trim().toUpperCase();
        LocalDate effectiveDate = rateDate == null ? LocalDate.now() : rateDate;

        FxRate record = new FxRate();
        record.setCurrency(normalizedCurrency);
        record.setTargetCurrency(BASE_CURRENCY);
        record.setRateDate(effectiveDate);
        record.setFxRate(rate.setScale(6, RoundingMode.HALF_UP));
        record.setRateSource((source == null || source.isBlank()) ? "MANUAL" : source.trim().toUpperCase());
        record.setCreatedBy(operator);
        record.setUpdatedBy(operator);
        fxRateMapper.upsertByCurrencyAndDate(record);
        return record;
    }

    /**
     * 查询指定 (currency, rateDate) 的当日有效牌价；CNY 恒返 1.000000。
     * 若当日无记录则回退取该币种最新一条有效牌价；仍缺失则抛 UQMS-B016。
     */
    public BigDecimal getEffectiveRate(String currency, LocalDate rateDate) {
        if (currency == null || currency.isBlank() || BASE_CURRENCY.equalsIgnoreCase(currency.trim())) {
            return ONE_RATE;
        }
        String normalizedCurrency = currency.trim().toUpperCase();
        LocalDate effectiveDate = rateDate == null ? LocalDate.now() : rateDate;

        FxRate daily = fxRateMapper.selectByCurrencyAndDate(normalizedCurrency, effectiveDate);
        if (daily == null) {
            daily = fxRateMapper.selectLatestByCurrency(normalizedCurrency);
        }
        if (daily == null || daily.getFxRate() == null || daily.getFxRate().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(422, "UQMS-B016: 币种 " + normalizedCurrency + " 未配置有效牌价");
        }
        return daily.getFxRate().setScale(6, RoundingMode.HALF_UP);
    }

    /**
     * 按三个维度（APPROVAL / CUSTOMER / GROUP）执行手动汇率重算编排：
     * 1. 只读扫描目标维度下 fx_rate != 最新牌价 的外币记录（CNY 或汇率未变直接跳过，确保连点幂等）；
     * 2. 计算每笔 delta_nominal、delta_mitigant、delta_exposure 及受影响的去重 quotaId / mitigantId 升序集合；
     * 3. 判定重算后是否被动超占（三档容差分级）并生成 FX_REVAL 审计流水 DTO。
     */
    public FxRevalResult orchestrateManualReval(FxRevalDimension dimension,
                                                String targetId,
                                                LocalDate rateDate,
                                                List<FxRevalExposureItem> candidateItems) {
        if (dimension == null) {
            throw new BusinessException(400, "UQMS-B001: 重算维度不能为空");
        }
        if (targetId == null || targetId.isBlank()) {
            throw new BusinessException(400, "UQMS-B001: 目标维度标识 targetId 不能为空");
        }
        LocalDate effectiveDate = rateDate == null ? LocalDate.now() : rateDate;
        List<FxRevalExposureItem> items = candidateItems == null ? List.of() : candidateItems;

        Set<Long> affectedQuotaIds = new TreeSet<>();
        Set<Long> affectedMitigantIds = new TreeSet<>();
        Map<Long, BigDecimal> quotaDeltaExposureMap = new LinkedHashMap<>();
        Map<Long, QuotaLimitSnapshot> quotaSnapshotMap = new LinkedHashMap<>();
        List<FxRevalAuditTxnDTO> auditTxns = new ArrayList<>();

        int scannedCount = 0;
        int changedCount = 0;
        int skippedCount = 0;

        for (FxRevalExposureItem item : items) {
            if (item == null || !matchesDimension(item, dimension, targetId)) {
                continue;
            }
            scannedCount++;

            String occCurrency = normalizeCurrency(item.getCurrency());
            boolean occIsFx = !BASE_CURRENCY.equals(occCurrency);
            String mitCurrency = item.getMitigantCurrency() == null ? null : normalizeCurrency(item.getMitigantCurrency());
            boolean mitIsFx = mitCurrency != null && !BASE_CURRENCY.equals(mitCurrency) && item.getMitigantOrigNetAmt() != null;

            // CNY 占用且无外币缓释直接跳过
            if (!occIsFx && !mitIsFx) {
                skippedCount++;
                continue;
            }

            BigDecimal oldOccRate = normalizeRate(item.getOldFxRate());
            BigDecimal newOccRate = occIsFx ? getEffectiveRate(occCurrency, effectiveDate) : ONE_RATE;
            boolean occRateChanged = occIsFx && oldOccRate.compareTo(newOccRate) != 0;

            BigDecimal oldMitRate = mitIsFx ? normalizeRate(item.getOldMitigantFxRate()) : ONE_RATE;
            BigDecimal newMitRate = mitIsFx ? getEffectiveRate(mitCurrency, effectiveDate) : ONE_RATE;
            boolean mitRateChanged = mitIsFx && oldMitRate.compareTo(newMitRate) != 0;

            // 汇率未变化直接跳过，确保连点幂等
            if (!occRateChanged && !mitRateChanged) {
                skippedCount++;
                continue;
            }

            changedCount++;

            BigDecimal origAmt = item.getOrigAmt() == null ? ZERO_AMT : item.getOrigAmt();
            BigDecimal ccfRate = item.getCcfRate() == null ? BigDecimal.ONE : item.getCcfRate();

            BigDecimal oldNominal = origAmt.multiply(oldOccRate).setScale(2, RoundingMode.HALF_UP);
            BigDecimal newNominal = origAmt.multiply(newOccRate).setScale(2, RoundingMode.HALF_UP);
            BigDecimal deltaNominal = newNominal.subtract(oldNominal).setScale(2, RoundingMode.HALF_UP);

            BigDecimal oldMitigant;
            BigDecimal newMitigant;
            if (mitIsFx) {
                oldMitigant = item.getMitigantOrigNetAmt().multiply(oldMitRate).setScale(2, RoundingMode.HALF_UP);
                newMitigant = item.getMitigantOrigNetAmt().multiply(newMitRate).setScale(2, RoundingMode.HALF_UP);
            } else {
                oldMitigant = item.getCurrentMitigantNetCny() == null ? ZERO_AMT : item.getCurrentMitigantNetCny().setScale(2, RoundingMode.HALF_UP);
                newMitigant = oldMitigant;
            }
            BigDecimal deltaMitigant = newMitigant.subtract(oldMitigant).setScale(2, RoundingMode.HALF_UP);

            BigDecimal oldExposure = oldNominal.subtract(oldMitigant).max(ZERO_AMT)
                    .multiply(ccfRate).setScale(2, RoundingMode.HALF_UP);
            BigDecimal newExposure = newNominal.subtract(newMitigant).max(ZERO_AMT)
                    .multiply(ccfRate).setScale(2, RoundingMode.HALF_UP);
            BigDecimal deltaExposure = newExposure.subtract(oldExposure).setScale(2, RoundingMode.HALF_UP);

            if (item.getQuotaId() != null) {
                affectedQuotaIds.add(item.getQuotaId());
                quotaDeltaExposureMap.merge(item.getQuotaId(), deltaExposure, BigDecimal::add);
                quotaSnapshotMap.putIfAbsent(item.getQuotaId(),
                        new QuotaLimitSnapshot(item.getQuotaLimitAmt(), item.getCurrentQuotaExposureOccupied(), item.isHasActiveFxRevalLock()));
            }
            if (item.getMitigantId() != null) {
                affectedMitigantIds.add(item.getMitigantId());
            }

            FxRevalAuditTxnDTO txn = new FxRevalAuditTxnDTO();
            txn.setTxnType(LedgerTxnType.FX_REVAL);
            txn.setQuotaId(item.getQuotaId());
            txn.setOccupancyId(item.getOccupancyId());
            txn.setMitigantId(item.getMitigantId());
            txn.setCustomerId(item.getCustomerId());
            txn.setOrigCurrency(occCurrency);
            txn.setOldFxRate(oldOccRate);
            txn.setNewFxRate(newOccRate);
            txn.setDeltaNominal(deltaNominal);
            txn.setDeltaMitigant(deltaMitigant);
            txn.setDeltaExposure(deltaExposure);
            txn.setBeforeExposure(oldExposure);
            txn.setAfterExposure(newExposure);
            txn.setRemark("维度=" + dimension.name() + ", 目标=" + targetId + ", 牌价日期=" + effectiveDate);
            auditTxns.add(txn);
        }

        // 判定三档容差分级（比例分母取 limit_amt，判空/0）与可摘锁节点
        Set<Long> breachQuotaIds = new TreeSet<>();
        Set<Long> warnQuotaIds = new TreeSet<>();
        Set<Long> cureQuotaIds = new TreeSet<>();
        Set<Long> hardLockQuotaIds = new TreeSet<>();
        Map<Long, String> quotaTierMap = new LinkedHashMap<>();
        Map<Long, LocalDate> quotaCureDeadlineMap = new LinkedHashMap<>();
        Set<Long> unlockCandidateQuotaIds = new TreeSet<>();

        for (Map.Entry<Long, BigDecimal> entry : quotaDeltaExposureMap.entrySet()) {
            Long quotaId = entry.getKey();
            BigDecimal totalDelta = entry.getValue().setScale(2, RoundingMode.HALF_UP);
            QuotaLimitSnapshot snap = quotaSnapshotMap.get(quotaId);
            if (snap == null || snap.currentOccupied == null) {
                continue;
            }
            BigDecimal projectedExposure = snap.currentOccupied.add(totalDelta).max(ZERO_AMT).setScale(2, RoundingMode.HALF_UP);
            // 分母判空/0：若限额缺失或<=0 且投影敞口>0，直接按第三档硬锁处理
            if (snap.limitAmt == null || snap.limitAmt.compareTo(BigDecimal.ZERO) <= 0) {
                if (projectedExposure.compareTo(ZERO_AMT) > 0) {
                    hardLockQuotaIds.add(quotaId);
                    breachQuotaIds.add(quotaId);
                    quotaTierMap.put(quotaId, TIER_HARD_LOCK);
                }
                continue;
            }
            if (projectedExposure.compareTo(snap.limitAmt) > 0) {
                BigDecimal overAmt = projectedExposure.subtract(snap.limitAmt).setScale(2, RoundingMode.HALF_UP);
                BigDecimal ratio = overAmt.divide(snap.limitAmt, 6, RoundingMode.HALF_UP);
                if (ratio.compareTo(WARN_RATIO_LIMIT) <= 0 && overAmt.compareTo(WARN_ABS_LIMIT_CNY) <= 0) {
                    // 第一档：<=2% 且 <=50万 -> 仅记账 + WARN（breachQuotaIds 兼容保留，Controller 按三档分流不挂锁）
                    warnQuotaIds.add(quotaId);
                    breachQuotaIds.add(quotaId);
                    quotaTierMap.put(quotaId, TIER_WARN_ONLY);
                } else if (ratio.compareTo(CURE_RATIO_LIMIT) <= 0) {
                    // 第二档：(2%, 5%] -> 挂 FX_REVAL_BREACH 并写 cure_deadline（T+5 工作日）
                    cureQuotaIds.add(quotaId);
                    breachQuotaIds.add(quotaId);
                    quotaTierMap.put(quotaId, TIER_CURE_REQUIRED);
                    quotaCureDeadlineMap.put(quotaId, addBusinessDays(effectiveDate, CURE_BUSINESS_DAYS));
                } else {
                    // 第三档：>5% -> 硬锁（ALL_OUTFLOW）
                    hardLockQuotaIds.add(quotaId);
                    breachQuotaIds.add(quotaId);
                    quotaTierMap.put(quotaId, TIER_HARD_LOCK);
                }
            } else if (snap.hasActiveFxRevalLock) {
                unlockCandidateQuotaIds.add(quotaId);
            }
        }

        FxRevalResult result = new FxRevalResult();
        result.setDimension(dimension);
        result.setTargetId(targetId);
        result.setRateDate(effectiveDate);
        result.setScannedCount(scannedCount);
        result.setChangedCount(changedCount);
        result.setSkippedCount(skippedCount);
        result.setIdempotentNoOp(changedCount == 0);
        result.setAffectedQuotaIds(new ArrayList<>(affectedQuotaIds));
        result.setAffectedMitigantIds(new ArrayList<>(affectedMitigantIds));
        result.setBreachQuotaIds(new ArrayList<>(breachQuotaIds));
        result.setWarnQuotaIds(new ArrayList<>(warnQuotaIds));
        result.setCureQuotaIds(new ArrayList<>(cureQuotaIds));
        result.setHardLockQuotaIds(new ArrayList<>(hardLockQuotaIds));
        result.setQuotaTierMap(quotaTierMap);
        result.setQuotaCureDeadlineMap(quotaCureDeadlineMap);
        result.setUnlockCandidateQuotaIds(new ArrayList<>(unlockCandidateQuotaIds));
        result.setQuotaDeltaExposureMap(quotaDeltaExposureMap);
        result.setLockSource(LockSource.FX_REVAL_BREACH);
        result.setAuditTxns(auditTxns);
        return result;
    }

    /** 计算 T+N 工作日（跳过周六/周日） */
    public static LocalDate addBusinessDays(LocalDate startDate, int businessDays) {
        LocalDate date = startDate != null ? startDate : LocalDate.now();
        int added = 0;
        while (added < businessDays) {
            date = date.plusDays(1);
            switch (date.getDayOfWeek()) {
                case SATURDAY, SUNDAY -> { }
                default -> added++;
            }
        }
        return date;
    }

    private boolean matchesDimension(FxRevalExposureItem item, FxRevalDimension dimension, String targetId) {
        return switch (dimension) {
            case APPROVAL -> item.getApprovalId() != null && targetId.equals(String.valueOf(item.getApprovalId()));
            case CUSTOMER -> targetId.equals(item.getCustomerId());
            case GROUP -> targetId.equals(item.getGroupId());
        };
    }

    private String normalizeCurrency(String currency) {
        return (currency == null || currency.isBlank()) ? BASE_CURRENCY : currency.trim().toUpperCase();
    }

    private BigDecimal normalizeRate(BigDecimal rate) {
        return (rate == null || rate.compareTo(BigDecimal.ZERO) <= 0) ? ONE_RATE : rate.setScale(6, RoundingMode.HALF_UP);
    }

    private record QuotaLimitSnapshot(BigDecimal limitAmt, BigDecimal currentOccupied, boolean hasActiveFxRevalLock) {
    }
}
