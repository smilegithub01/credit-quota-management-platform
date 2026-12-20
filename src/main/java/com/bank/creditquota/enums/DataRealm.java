package com.bank.creditquota.enums;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.common.UqmsErrorCode;

/**
 * 额度数据域枚举（Stage A-2）：隔离真实故事线数据（STORY）与演练模拟数据（SIM）。
 */
public enum DataRealm {
    /** 真实故事线/生产业务域 */
    STORY,
    /** 演练模拟域 */
    SIM;

    /**
     * 解析数据域参数；为空或空白时默认返回 STORY。
     * 非法值抛出 UQMS-B001。
     */
    public static DataRealm fromStringOrDefault(String raw) {
        if (raw == null || raw.isBlank()) {
            return STORY;
        }
        String normalized = raw.trim().toUpperCase();
        for (DataRealm r : values()) {
            if (r.name().equals(normalized)) {
                return r;
            }
        }
        throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                UqmsErrorCode.B001.getCode() + ": 非法 data_realm 参数: " + raw);
    }
}
