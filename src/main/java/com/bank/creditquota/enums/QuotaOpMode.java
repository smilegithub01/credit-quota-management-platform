package com.bank.creditquota.enums;

/**
 * 选额度操作模式（Stage A-2）。
 * 严禁将所有操作硬编码为仅 ACTIVE：
 * - NEW_OCCUPY：仅允许命中 ACTIVE 额度
 * - RISK_REDUCE / PASSIVE_BOOK / QUERY：必须允许命中 FROZEN / EXPIRED（避免锁死后还款/补缓释误报 UQMS-B002）
 */
public enum QuotaOpMode {
    /** 主动新增占用/预占 */
    NEW_OCCUPY,
    /** 风险压降（还款、释放、保证金划扣、取消预占、补缓释等） */
    RISK_REDUCE,
    /** 被动入账（垫款转换、利息资本化、司法扣划等） */
    PASSIVE_BOOK,
    /** 只读查询/状态变更前置定位 */
    QUERY
}
