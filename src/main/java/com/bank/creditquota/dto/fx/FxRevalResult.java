package com.bank.creditquota.dto.fx;

import com.bank.creditquota.enums.FxRevalDimension;
import com.bank.creditquota.enums.LockSource;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 三维手动汇率重算编排结果 DTO。
 */
@Data
public class FxRevalResult {
    private FxRevalDimension dimension;
    private String targetId;
    private LocalDate rateDate;
    private int scannedCount;
    private int changedCount;
    private int skippedCount;
    /** 无任何记录需要重估时为 true（幂等无操作） */
    private boolean idempotentNoOp;
    /** 受影响的去重 quotaId 升序集合 */
    private List<Long> affectedQuotaIds;
    /** 受影响的去重 mitigantId 升序集合 */
    private List<Long> affectedMitigantIds;
    /** 重算后被动超占、需要挂 FX_REVAL_BREACH 锁的 quotaId 升序集合 */
    private List<Long> breachQuotaIds;
    /** 原有 FX_REVAL_BREACH 锁且重算后回到限额以内、可摘锁的 quotaId 升序集合 */
    private List<Long> unlockCandidateQuotaIds;
    /** 每个受影响 quotaId 汇总后的敞口变化量 */
    private Map<Long, BigDecimal> quotaDeltaExposureMap;
    /** 触发锁动作类型 */
    private LockSource lockSource = LockSource.FX_REVAL_BREACH;
    /** 生成的 FX_REVAL 审计流水列表 */
    private List<FxRevalAuditTxnDTO> auditTxns;
}
