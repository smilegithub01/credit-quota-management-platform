package com.bank.creditquota.common;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 统一授信额度管控平台（UQMS）标准错误码定义。
 * 覆盖业务错误码 UQMS-B001~UQMS-B024 及系统错误码 UQMS-S003。
 */
public enum UqmsErrorCode {

    B001("UQMS-B001", 400, "Bad Request - 请求参数不合法", "参数校验不通过或必填项缺失"),
    B002("UQMS-B002", 404, "Not Found - 目标资源不存在", "授信额度记录不存在"),
    B003("UQMS-B003", 409, "Conflict - 当前状态不允许操作", "额度状态不允许当前操作"),
    B004("UQMS-B004", 409, "Conflict - 可用额度不足", "可用额度不足，无法完成占用或预占"),
    B005("UQMS-B005", 409, "Conflict - 上级额度池可用额度不足", "上级额度池（客户/集团）可用额度不足"),
    B006("UQMS-B006", 409, "Conflict - 额度不在有效期内", "额度已超过有效期或尚未生效"),
    B007("UQMS-B007", 423, "Locked - 额度已冻结锁定", "额度已被冻结/锁定，暂停用信"),
    B008("UQMS-B008", 409, "Conflict - 司法冻结不可解锁", "额度存在司法冻结，禁止人工解锁"),
    B009("UQMS-B009", 409, "Conflict - 释放/归还金额超限", "释放或归还金额超过当前已占或已预占金额"),
    B010("UQMS-B010", 409, "Conflict - 重复提交", "幂等键已存在或交易重复提交"),
    B011("UQMS-B011", 409, "Conflict - 预占记录无效", "预占记录不存在或已失效，无法确认实占"),
    B012("UQMS-B012", 422, "Unprocessable Entity - 非循环额度规则限制", "非循环额度还款后不允许恢复可用额度"),
    B013("UQMS-B013", 422, "Unprocessable Entity - 产品规则缺失", "产品额度规则未配置或已停用"),
    B014("UQMS-B014", 409, "Conflict - 缓释担保覆盖不足", "押品或缓释担保覆盖率不足，触发风控拦截"),
    B015("UQMS-B015", 422, "Unprocessable Entity - 缓释模式配置冲突", "缓释模式配置冲突或池化抵质押物余额不足"),
    B016("UQMS-B016", 422, "Unprocessable Entity - 汇率缺失", "交易币种未配置有效汇率，无法折算人民币敞口"),
    B017("UQMS-B017", 409, "Conflict - 汇率重估敞口超限", "汇率重估导致折算敞口超限，触发重估冻结"),
    B018("UQMS-B018", 409, "Conflict - 准入分类不匹配", "风险分类或敞口口径不符合当前业务准入要求"),
    B019("UQMS-B019", 409, "Conflict - 集中度管控超限", "集中度管控超限（国别/行业/关联方）"),
    B020("UQMS-B020", 409, "Conflict - 非低风险缓释品拒绝", "非低风险缓释品禁止冲减授信敞口"),
    B021("UQMS-B021", 409, "Conflict - 缓释挂载模式互斥冲突", "同一额度节点禁止混用 PER_CONTRACT 与 POOL_NETTING 缓释模式"),
    B022("UQMS-B022", 409, "Conflict - 缓释分摊超额", "缓释分摊累计超过净值上限"),
    B023("UQMS-B023", 409, "Conflict - 管控规则或账本不变量拦截", "预检规则链命中硬拦截或账本不变量校验失败"),
    B024("UQMS-B024", 409, "Conflict - 乐观锁版本冲突", "并发更新冲突，请刷新后重试"),
    S003("UQMS-S003", 503, "Service Unavailable - 分布式锁超时", "分布式锁获取超时，系统繁忙请稍后重试");

    private static final Map<String, UqmsErrorCode> BY_CODE = Arrays.stream(values())
            .collect(Collectors.toUnmodifiableMap(UqmsErrorCode::getCode, Function.identity()));

    private final String code;
    private final int httpStatus;
    private final String httpSemantic;
    private final String message;

    UqmsErrorCode(String code, int httpStatus, String httpSemantic, String message) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.httpSemantic = httpSemantic;
        this.message = message;
    }

    public String getCode() {
        return code;
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    public String getHttpSemantic() {
        return httpSemantic;
    }

    public String getMessage() {
        return message;
    }

    public static Optional<UqmsErrorCode> fromCode(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(BY_CODE.get(code));
    }
}
