package com.bank.creditquota.service;

import com.bank.creditquota.common.UqmsErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 直接占用（direct occupyQuota）闸门（阶段 C-2）。
 * <ul>
 *     <li>配置开关 {@code uqms.core-adapter.direct-occupy-enabled} 默认 {@code false}：
 *         生产环境禁用直接 {@code occupyQuota}，强制经由核心预占/确认两阶段协议。</li>
 *     <li>即使开启，也仅允许演练台使用且必须同时满足 {@code uqms.sim.enabled=true}。</li>
 * </ul>
 */
@Component
public class DirectOccupyGuard {

    private final boolean directOccupyEnabled;
    private final boolean simEnabled;

    public DirectOccupyGuard(
            @Value("${uqms.core-adapter.direct-occupy-enabled:false}") boolean directOccupyEnabled,
            @Value("${uqms.sim.enabled:false}") boolean simEnabled) {
        this.directOccupyEnabled = directOccupyEnabled;
        this.simEnabled = simEnabled;
    }

    /**
     * 校验直接 occupyQuota 是否放行。
     *
     * @param isSimChannel 是否为演练台模拟通道
     * @throws IllegalStateException 不允许时抛出携带 UQMS-B003 的异常
     */
    public void assertAllowed(boolean isSimChannel) {
        if (!directOccupyEnabled) {
            throw new IllegalStateException(UqmsErrorCode.B003.getCode()
                    + ": 生产环境已禁用直接 occupyQuota（uqms.core-adapter.direct-occupy-enabled=false），请走预占/确认两阶段协议");
        }
        if (!isSimChannel || !simEnabled) {
            throw new IllegalStateException(UqmsErrorCode.B003.getCode()
                    + ": 直接 occupyQuota 仅允许演练台且需开启 uqms.sim.enabled=true");
        }
    }

    public boolean isAllowed(boolean isSimChannel) {
        return directOccupyEnabled && isSimChannel && simEnabled;
    }

    public boolean isDirectOccupyEnabled() {
        return directOccupyEnabled;
    }

    public boolean isSimEnabled() {
        return simEnabled;
    }
}
