package com.bank.creditquota.config;

import com.bank.creditquota.common.ApiResponse;
import com.bank.creditquota.dto.PreflightCheckResponseDTO;
import com.bank.creditquota.dto.QuotaResponseDTO;
import com.bank.creditquota.entity.SysParamConfig;
import com.bank.creditquota.entity.SysRole;
import com.bank.creditquota.entity.SysUser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import java.lang.reflect.Type;
import java.util.Map;
import java.util.Set;

/** 使用 MVC 已绑定的对象，不重复读取请求流。只允许记录指定业务字段的值。 */
@ControllerAdvice
public class WriteAuditAdvice extends RequestBodyAdviceAdapter implements ResponseBodyAdvice<Object> {
    private static final ObjectMapper JSON = new ObjectMapper().registerModule(new JavaTimeModule());
    private static final Set<String> RESULT_FIELDS = Set.of(
            "success", "quotaId", "actionId", "approvalId", "processId", "eventId", "reservationNo",
            "occupiedEvents", "releasedEvents", "failedEvents", "deletedEvents", "rolledBackQuotas",
            "occupyAmount", "releaseAmount", "rolledBackAmount", "deletedDemoQuotas");
    private static final Set<String> VALUES = Set.of(
            "eventId", "customerId", "parentCustomerId", "childCustomerId", "quotaId", "quotaIds",
            "quotaType", "quotaLevel", "quotaStatus", "parentQuotaId", "quotaCount", "eventCount", "days",
            "businessSystems", "releaseRatio", "origCurrency", "fxRate", "ccfRate", "errorCode", "snapshotNo",
            "effectiveDate", "expireDate", "allowPreOccupy", "maxSingleRatio", "defaultTermMonths",
            "applicableLevels", "revolving", "guaranteeRequired", "eventType", "operationType",
            "actions", "action", "actionType", "actionId", "confirm", "approvalId", "approvalNo",
            "applicationId", "processId", "businessSystem", "businessType", "businessRefNo", "referenceId",
            "productType", "productCode", "currency", "realm", "amount", "totalQuota", "frozenQuota",
            "transactionAmount", "nominalAmount", "exposureAmount", "marginAmount", "adjustAmount",
            "reservationNo", "breakId", "warningId", "expectedStatus", "warningStatus",
            "status", "enabled", "userId", "roleId", "roleIds",
            "roleCode", "paramId", "operation", "type", "decision", "success", "code", "id");
    private static final Set<String> CONTAINERS = Set.of("body", "query", "payload", "data", "items",
            "quotas", "nodes", "details", "members", "commands");

    static final class Summary {
        private final StringBuilder text;

        Summary(String operation) {
            text = new StringBuilder(operation);
        }

        void append(String key, Object value) {
            try {
                visit(key, JSON.valueToTree(value), 0);
            } catch (IllegalArgumentException e) {
                text.append(" [摘要不可用]");
            }
        }

        private void visit(String key, JsonNode value, int depth) {
            if (value == null || value.isNull() || depth > 6 || text.length() > 3900) return;
            if (value.isArray() && (CONTAINERS.contains(key) || VALUES.contains(key))) {
                for (JsonNode item : value) {
                    if (text.length() > 3900) break;
                    visit(key, item, depth + 1);
                }
            } else if (value.isObject() && CONTAINERS.contains(key)) {
                value.fields().forEachRemaining(f -> visit(f.getKey(), f.getValue(), depth + 1));
            } else if ((VALUES.contains(key) || RESULT_FIELDS.contains(key)) && value.isValueNode()) {
                text.append(' ').append(key).append('=').append(OperationLogInterceptor.clean(value, 96));
            } else if (key.matches("[a-zA-Z][a-zA-Z0-9_]{0,39}")) {
                text.append(' ').append(key).append("=[隐藏]");
            }
        }

        @Override
        public String toString() {
            return text.length() > 3900 ? text + " [已截断]" : text.toString();
        }
    }

    private Summary current() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        return attrs == null ? null : (Summary) attrs.getAttribute(OperationLogInterceptor.SUMMARY,
                RequestAttributes.SCOPE_REQUEST);
    }

    @Override
    public boolean supports(MethodParameter parameter, Type type, Class<? extends HttpMessageConverter<?>> converter) {
        return current() != null;
    }

    @Override
    public Object afterBodyRead(Object body, HttpInputMessage input, MethodParameter parameter,
                                Type type, Class<? extends HttpMessageConverter<?>> converter) {
        current().append("body", body);
        return body;
    }

    @Override
    public boolean supports(MethodParameter parameter, Class<? extends HttpMessageConverter<?>> converter) {
        return current() != null;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter parameter, MediaType mediaType,
                                  Class<? extends HttpMessageConverter<?>> converter, ServerHttpRequest request,
                                  ServerHttpResponse response) {
        Summary summary = current();
        Object data = body;
        if (body instanceof ApiResponse<?> api) {
            summary.append("code", api.getCode());
            data = api.getData();
        }
        if (data instanceof QuotaResponseDTO quota) {
            summary.append("success", quota.isSuccess());
            summary.append("quotaId", quota.getQuotaId());
        } else if (data instanceof PreflightCheckResponseDTO check) {
            summary.append("quotaId", check.getQuotaId());
            summary.append("decision", check.getDecision());
            summary.append("errorCode", check.getErrorCode());
            summary.append("snapshotNo", check.getSnapshotNo());
        } else if (data instanceof SysUser user) {
            summary.append("userId", user.getUserId());
        } else if (data instanceof SysRole role) {
            summary.append("roleId", role.getRoleId());
        } else if (data instanceof SysParamConfig param) {
            summary.append("paramId", param.getParamId());
        } else if (data instanceof Map<?, ?> result) {
            for (String key : RESULT_FIELDS) {
                if (result.containsKey(key)) summary.append(key, result.get(key));
            }
        }
        return body;
    }
}
