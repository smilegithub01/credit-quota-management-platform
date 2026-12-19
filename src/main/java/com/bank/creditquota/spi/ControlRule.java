package com.bank.creditquota.spi;

/**
 * 可插拔授信管控规则 SPI 接口。
 * 轻量插件只需实现 {@link #ruleId()} 与 {@link #evaluate(ExposureContext)}，
 * 预留与释放钩子提供默认空实现，按需覆写。
 */
public interface ControlRule {

    /**
     * 规则唯一标识。
     */
    String ruleId();

    /**
     * 执行顺序，数值越小越先执行。
     */
    default int order() {
        return 100;
    }

    /**
     * 评估单笔敞口是否满足本规则约束（无副作用）。
     */
    ControlRuleResult evaluate(ExposureContext context);

    /**
     * 可选的预占/预留副作用钩子，默认空实现。
     */
    default void reserve(ExposureContext context) {
        // default no-op for read-only/lightweight plugins
    }

    /**
     * 可选的释放/回滚副作用钩子，默认空实现。
     */
    default void release(ExposureContext context) {
        // default no-op for read-only/lightweight plugins
    }
}
