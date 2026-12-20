package com.bank.creditquota.service;

import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.entity.CreditNodeLock;
import com.bank.creditquota.entity.CreditQuota;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 锁桶与额度状态解耦策略（阶段 B1-3）：
 * <ul>
 *     <li>仅 {@link OpKind#NEW_OCCUPY} 受活跃锁桶（NEW_OCCUPY / ALL_OUTFLOW / ALL）、
 *         FROZEN / EXPIRED / OVER_LIMIT 状态以及 {@code expire_date < today} 拦截。</li>
 *     <li>{@link OpKind#REPAY}、{@link OpKind#MARGIN_SETTLE}、{@link OpKind#ADD_MITIGANT}、
 *         {@link OpKind#SAME_DAY_RENEWAL}、{@link OpKind#PASSIVE_BOOK} 允许正常入账/压降风险，
 *         避免额度被冻结或到期后出现无法还款、无法结清保证金、无法补缓释的死锁。</li>
 * </ul>
 */
public final class LockPolicy {

    public enum OpKind {
        /** 新增占用（预占 / 确认实占 / 直接实占） */
        NEW_OCCUPY,
        /** 还款 / 释放 */
        REPAY,
        /** 保证金 / 特定化缓释抵扣结清（等额减名义与缓释、敞口零波动） */
        MARGIN_SETTLE,
        /** 补充低风险缓释品 */
        ADD_MITIGANT,
        /** 净敞口不升同日续作 */
        SAME_DAY_RENEWAL,
        /** 被动入账（法透、司法扣划、保函垫款等既成敞口补录） */
        PASSIVE_BOOK
    }

    private static final String LOCK_STATUS_ACTIVE = "ACTIVE";
    private static final Set<String> NEW_OCCUPY_BLOCKING_SCOPES = Set.of("NEW_OCCUPY", "ALL_OUTFLOW", "ALL");

    private LockPolicy() {
    }

    /**
     * 校验某操作在当前额度状态、锁桶与到期日下是否允许执行。
     *
     * @return {@code null} 表示允许；非 {@code null} 表示被拦截，内容以标准错误码开头。
     */
    public static String checkAllowed(CreditQuota quota,
                                      List<CreditNodeLock> activeLocks,
                                      OpKind opKind,
                                      LocalDate today) {
        if (opKind == null || opKind != OpKind.NEW_OCCUPY) {
            // 非新增占用（还款、保证金结清、补缓释、净敞口不升续作、被动入账）始终允许入账
            return null;
        }
        if (quota == null) {
            return UqmsErrorCode.B002.getCode() + ": " + UqmsErrorCode.B002.getMessage();
        }

        // 1. 活跃锁桶检查（仅拦截作用域命中 NEW_OCCUPY / ALL_OUTFLOW / ALL 的活跃锁）
        if (activeLocks != null) {
            for (CreditNodeLock lock : activeLocks) {
                if (lock == null) {
                    continue;
                }
                String lockStatus = lock.getLockStatus();
                if (lockStatus != null && !LOCK_STATUS_ACTIVE.equalsIgnoreCase(lockStatus.trim())) {
                    continue;
                }
                String scope = normalizeScope(lock.getLockScope());
                if (NEW_OCCUPY_BLOCKING_SCOPES.contains(scope)) {
                    String src = lock.getLockSource() != null ? lock.getLockSource() : "UNKNOWN";
                    return UqmsErrorCode.B007.getCode() + ": 额度存在活跃锁桶[" + src + "/" + scope + "]，暂停新增占用";
                }
            }
        }

        // 2. 额度状态检查（解耦 FROZEN 与锁桶：无活跃锁桶时 FROZEN 同样阻断新增占用）
        String status = quota.getQuotaStatus() != null ? quota.getQuotaStatus().trim().toUpperCase(Locale.ROOT) : "";
        if ("FROZEN".equals(status)) {
            return UqmsErrorCode.B007.getCode() + ": 额度已冻结（FROZEN），暂停新增占用";
        }
        if ("EXPIRED".equals(status)) {
            return UqmsErrorCode.B006.getCode() + ": 额度已过期（EXPIRED），暂停新增占用";
        }
        if ("OVER_LIMIT".equals(status)) {
            return UqmsErrorCode.B007.getCode() + ": 额度已超限（OVER_LIMIT），暂停新增占用";
        }
        if (!"ACTIVE".equals(status)) {
            return UqmsErrorCode.B003.getCode() + ": 额度未激活（status=" + status + "）";
        }

        // 3. 到期日检查：expire_date < today 时拦截新增占用
        LocalDate effectiveToday = today != null ? today : LocalDate.now();
        if (quota.getExpireDate() != null && quota.getExpireDate().toLocalDate().isBefore(effectiveToday)) {
            return UqmsErrorCode.B006.getCode() + ": 额度已过期（expireDate="
                    + quota.getExpireDate().toLocalDate() + "），暂停新增占用";
        }

        return null;
    }

    /**
     * 判断新增占用是否被拦截。
     */
    public static boolean isNewOccupyBlocked(CreditQuota quota,
                                             List<CreditNodeLock> activeLocks,
                                             LocalDate today) {
        return checkAllowed(quota, activeLocks, OpKind.NEW_OCCUPY, today) != null;
    }

    /**
     * 规范化锁作用域；历史空值默认视为 NEW_OCCUPY。
     */
    public static String normalizeScope(String lockScope) {
        if (lockScope == null || lockScope.isBlank()) {
            return "NEW_OCCUPY";
        }
        return lockScope.trim().toUpperCase(Locale.ROOT);
    }
}
