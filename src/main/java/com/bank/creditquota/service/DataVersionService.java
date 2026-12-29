package com.bank.creditquota.service;

import com.bank.creditquota.entity.SysOperationLog;
import com.bank.creditquota.mapper.SysOperationLogMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 数据集版本与最近写入审计元信息只读服务（拿不到的字段一律返回 null，绝不编造）。
 */
@Service
public class DataVersionService {

    private static final Set<String> WRITE_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE", "SQL");

    private final SysOperationLogMapper sysOperationLogMapper;

    @Value("${uqms.data.version:v2026.12.22-baseline}")
    private String dataVersion = "v2026.12.22-baseline";

    @Value("${uqms.data.generated-at:}")
    private String generatedAt = "";

    @Value("${app.demo-write.enabled:false}")
    private boolean demoWriteEnabled = false;

    @Autowired
    public DataVersionService(@Autowired(required = false) SysOperationLogMapper sysOperationLogMapper) {
        this.sysOperationLogMapper = sysOperationLogMapper;
    }

    public Map<String, Object> getMetadata() {
        SysOperationLog lastWrite = findLatestWriteLog();

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("dataVersion", blankToNull(dataVersion));
        meta.put("generatedAt", blankToNull(generatedAt));
        meta.put("formulaVersion", QuotaBalanceCalculator.FORMULA_VERSION);
        meta.put("demoWriteEnabled", demoWriteEnabled);
        meta.put("lastWriteAuditTime", lastWrite != null && lastWrite.getCreatedTime() != null
                ? lastWrite.getCreatedTime().toString()
                : null);
        meta.put("lastWriteAuditSource", lastWrite != null ? blankToNull(lastWrite.getPath()) : null);
        meta.put("lastWriteAuditOrigin", lastWrite != null ? blankToNull(lastWrite.getSource()) : null);
        meta.put("lastWriteAuditStatus", lastWrite != null ? lastWrite.getStatusCode() : null);
        meta.put("lastWriteAuditOperator", lastWrite != null ? blankToNull(lastWrite.getOperator()) : null);
        meta.put("lastWriteAuditMethod", lastWrite != null ? blankToNull(lastWrite.getMethod()) : null);
        return meta;
    }

    private SysOperationLog findLatestWriteLog() {
        if (sysOperationLogMapper == null) {
            return null;
        }
        try {
            List<SysOperationLog> recent = sysOperationLogMapper.selectPage(0, 20);
            if (recent == null) {
                return null;
            }
            for (SysOperationLog entry : recent) {
                if (entry == null || entry.getMethod() == null) {
                    continue;
                }
                if (WRITE_METHODS.contains(entry.getMethod().trim().toUpperCase())) {
                    return entry;
                }
            }
            return null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
