package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.CustomerInfo;
import com.bank.creditquota.enums.DataRealm;
import com.bank.creditquota.enums.QuotaOpMode;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 统一选额度解析器（Stage A-2）：
 * 统一替换预检（PreflightCheckService）与占用（UnifiedCreditServiceImpl）中的两处私有选额度逻辑。
 * <ul>
 *     <li>入参必填 opMode 与 realm；</li>
 *     <li>当 uqms.sim.enabled=false 时，拒绝任何 realm=SIM 请求；</li>
 *     <li>仅 NEW_OCCUPY 限制 ACTIVE 状态；RISK_REDUCE / PASSIVE_BOOK / QUERY 允许命中 FROZEN / EXPIRED；</li>
 *     <li>带 quotaId 时严格校验存在性、客户一致性与数据域一致性；</li>
 *     <li>按 customerId + productCode 匹配时按 data_realm + currency + 现行有效批复 PRODUCT 过滤：
 *         0 条报 UQMS-B002（不泄漏其他 quotaId），>1 条报 UQMS-B003（额度不明确，请指定 quotaId）；
 *         严禁 list.get(0) 或兜底落到 GROUP；</li>
 *     <li>祖先链强制同 realm，且禁止个人客户作为集团祖先额度。</li>
 * </ul>
 */
@Service
public class QuotaResolver {

    private final CreditQuotaMapper creditQuotaMapper;
    private final CustomerInfoMapper customerInfoMapper;
    private boolean simEnabled;

    @Autowired
    public QuotaResolver(CreditQuotaMapper creditQuotaMapper,
                         @Autowired(required = false) CustomerInfoMapper customerInfoMapper,
                         @Value("${uqms.sim.enabled:false}") boolean simEnabled) {
        this.creditQuotaMapper = creditQuotaMapper;
        this.customerInfoMapper = customerInfoMapper;
        this.simEnabled = simEnabled;
    }

    public boolean isSimEnabled() {
        return simEnabled;
    }

    public void setSimEnabled(boolean simEnabled) {
        this.simEnabled = simEnabled;
    }

    /**
     * 校验模拟通道开关：当 uqms.sim.enabled=false 时拒绝任何 realm=SIM 请求。
     */
    public void assertRealmAllowed(DataRealm realm) {
        if (realm == null) {
            throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                    UqmsErrorCode.B001.getCode() + ": realm 为必填项");
        }
        if (realm == DataRealm.SIM && !simEnabled) {
            throw new BusinessException(403,
                    UqmsErrorCode.B003.getCode() + ": 当前环境未开启模拟通道（uqms.sim.enabled=false），拒绝 realm=SIM 请求");
        }
    }

    /**
     * 核心统一选额度入口。
     *
     * @param opMode      必填，操作模式
     * @param realm       必填，数据域（STORY / SIM）
     * @param quotaId     可选，指定额度ID
     * @param customerId  客户编号（未传 quotaId 时必填；传 quotaId 时若提供则严格校验一致性）
     * @param productCode 产品编码或额度类型（未传 quotaId 时必填）
     * @param currency    币种（可选；为空时不按币种过滤，非空时严格匹配）
     * @return 命中的唯一额度节点（已完成祖先链同 realm 与个人不可作集团祖先校验）
     */
    public CreditQuota resolve(QuotaOpMode opMode,
                               DataRealm realm,
                               Long quotaId,
                               String customerId,
                               String productCode,
                               String currency) {
        if (opMode == null || realm == null) {
            throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                    UqmsErrorCode.B001.getCode() + ": opMode 与 realm 为必填项");
        }
        assertRealmAllowed(realm);

        CreditQuota target;
        if (quotaId != null) {
            target = resolveByQuotaId(quotaId, customerId, realm);
        } else {
            target = resolveByCustomerAndProduct(opMode, realm, customerId, productCode, currency);
        }

        // 祖先链一致性校验（强制同 realm + 禁止个人客户作集团祖先）
        validateAncestorChain(target, realm);
        return target;
    }

    private CreditQuota resolveByQuotaId(Long quotaId, String customerId, DataRealm realm) {
        CreditQuota found = creditQuotaMapper.selectById(quotaId);
        if (found == null) {
            throw new BusinessException(UqmsErrorCode.B002.getHttpStatus(),
                    UqmsErrorCode.B002.getCode() + ": 授信额度记录不存在");
        }
        if (customerId != null && !customerId.isBlank()
                && !customerId.trim().equals(found.getCustomerId())) {
            throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                    UqmsErrorCode.B001.getCode() + ": 指定额度与客户编号不一致");
        }
        DataRealm foundRealm = effectiveRealm(found);
        if (foundRealm != realm) {
            throw new BusinessException(UqmsErrorCode.B002.getHttpStatus(),
                    UqmsErrorCode.B002.getCode() + ": 未找到属于当前数据域(" + realm + ")的授信额度记录");
        }
        return found;
    }

    private CreditQuota resolveByCustomerAndProduct(QuotaOpMode opMode,
                                                    DataRealm realm,
                                                    String customerId,
                                                    String productCode,
                                                    String currency) {
        if (customerId == null || customerId.isBlank()) {
            throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                    UqmsErrorCode.B001.getCode() + ": 未指定 quotaId 时 customerId 为必填项");
        }
        if (productCode == null || productCode.isBlank()) {
            throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                    UqmsErrorCode.B001.getCode() + ": 未指定 quotaId 时 productCode 为必填项");
        }

        String trimmedCustomerId = customerId.trim();
        String trimmedProduct = productCode.trim();
        List<CreditQuota> all = creditQuotaMapper.selectByCustomerId(trimmedCustomerId);
        if (all == null || all.isEmpty()) {
            throw new BusinessException(UqmsErrorCode.B002.getHttpStatus(),
                    UqmsErrorCode.B002.getCode() + ": 未找到该客户/产品对应的授信额度记录");
        }

        // 1. 按 data_realm + 产品编码 + 排除 GROUP 兜底过滤
        List<CreditQuota> candidates = all.stream()
                .filter(q -> q != null)
                .filter(q -> effectiveRealm(q) == realm)
                .filter(q -> !"GROUP".equalsIgnoreCase(q.getQuotaLevel()))
                .filter(q -> matchesProduct(q, trimmedProduct))
                .collect(Collectors.toList());

        // 2. 按币种过滤（请求指定币种时严格匹配；记录币种为空视为 CNY）
        if (currency != null && !currency.isBlank()) {
            String targetCurrency = currency.trim().toUpperCase();
            candidates = candidates.stream()
                    .filter(q -> targetCurrency.equals(effectiveCurrency(q)))
                    .collect(Collectors.toList());
        }

        // 3. 按 opMode 过滤状态：仅 NEW_OCCUPY 限 ACTIVE；RISK_REDUCE / PASSIVE_BOOK / QUERY 允许 FROZEN / EXPIRED
        if (opMode == QuotaOpMode.NEW_OCCUPY) {
            candidates = candidates.stream()
                    .filter(q -> "ACTIVE".equalsIgnoreCase(q.getQuotaStatus()))
                    .collect(Collectors.toList());
        }

        if (candidates.isEmpty()) {
            // 严禁兜底 list.get(0) 或落到 GROUP，也不泄漏其他 quotaId
            throw new BusinessException(UqmsErrorCode.B002.getHttpStatus(),
                    UqmsErrorCode.B002.getCode() + ": 未找到该客户/产品对应的授信额度记录");
        }

        // 4. 若同时存在 PRODUCT 与非 PRODUCT 层级，优先现行有效 PRODUCT 层级
        List<CreditQuota> productLevel = candidates.stream()
                .filter(q -> "PRODUCT".equalsIgnoreCase(q.getQuotaLevel()))
                .collect(Collectors.toList());
        if (!productLevel.isEmpty()) {
            candidates = productLevel;
        }

        if (candidates.size() > 1) {
            throw new BusinessException(UqmsErrorCode.B003.getHttpStatus(),
                    UqmsErrorCode.B003.getCode() + ": 额度不明确，请指定 quotaId");
        }

        return candidates.get(0);
    }

    /**
     * 校验祖先链：强制同 realm；禁止个人客户作为集团祖先节点。
     */
    public void validateAncestorChain(CreditQuota quota, DataRealm expectedRealm) {
        if (quota == null || quota.getParentQuotaId() == null) {
            return;
        }
        Set<Long> visited = new HashSet<>();
        if (quota.getQuotaId() != null) {
            visited.add(quota.getQuotaId());
        }
        Long parentId = quota.getParentQuotaId();
        while (parentId != null && visited.add(parentId)) {
            CreditQuota parent = creditQuotaMapper.selectById(parentId);
            if (parent == null) {
                throw new BusinessException(UqmsErrorCode.B003.getHttpStatus(),
                        UqmsErrorCode.B003.getCode() + ": 数据错误 - 上级父额度(" + parentId + ")不存在");
            }
            DataRealm parentRealm = effectiveRealm(parent);
            if (parentRealm != expectedRealm) {
                throw new BusinessException(UqmsErrorCode.B003.getHttpStatus(),
                        UqmsErrorCode.B003.getCode() + ": 数据错误 - 跨数据域父子关系(子=" + expectedRealm
                                + ", 父=" + parentRealm + ")");
            }
            if (isIndividualCustomer(parent.getCustomerId())) {
                throw new BusinessException(UqmsErrorCode.B003.getHttpStatus(),
                        UqmsErrorCode.B003.getCode() + ": 数据错误 - 个人客户不可作为集团祖先额度");
            }
            parentId = parent.getParentQuotaId();
        }
    }

    /**
     * 推断额度节点有效数据域：优先取 dataRealm 字段；V003 回填前按 DEMO_ 前缀兜底识别 SIM。
     */
    public static DataRealm effectiveRealm(CreditQuota quota) {
        if (quota == null) {
            return DataRealm.STORY;
        }
        if (quota.getDataRealm() != null && !quota.getDataRealm().isBlank()) {
            return DataRealm.fromStringOrDefault(quota.getDataRealm());
        }
        String quotaType = quota.getQuotaType();
        String nodeCode = quota.getNodeCode();
        if ((quotaType != null && quotaType.toUpperCase().startsWith("DEMO_"))
                || (nodeCode != null && nodeCode.toUpperCase().startsWith("DEMO_"))) {
            return DataRealm.SIM;
        }
        return DataRealm.STORY;
    }

    private boolean matchesProduct(CreditQuota q, String targetProduct) {
        return (q.getProductCode() != null && targetProduct.equalsIgnoreCase(q.getProductCode().trim()))
                || (q.getQuotaType() != null && targetProduct.equalsIgnoreCase(q.getQuotaType().trim()));
    }

    private String effectiveCurrency(CreditQuota q) {
        if (q.getCurrency() == null || q.getCurrency().isBlank()) {
            return "CNY";
        }
        return q.getCurrency().trim().toUpperCase();
    }

    private boolean isIndividualCustomer(String customerId) {
        if (customerInfoMapper == null || customerId == null || customerId.isBlank()) {
            return false;
        }
        CustomerInfo info = customerInfoMapper.selectById(customerId);
        if (info == null || info.getCustomerType() == null) {
            return false;
        }
        String type = info.getCustomerType().trim().toUpperCase();
        return "PERSONAL".equals(type)
                || "INDIVIDUAL".equals(type)
                || "3".equals(type)
                || "个人".equals(type)
                || "自然人".equals(type);
    }

    /**
     * 收集经由同 realm 校验的祖先节点列表（供调用方复用）。
     */
    public List<CreditQuota> collectValidatedAncestors(CreditQuota quota, DataRealm realm) {
        List<CreditQuota> ancestors = new ArrayList<>();
        if (quota == null || quota.getParentQuotaId() == null) {
            return ancestors;
        }
        validateAncestorChain(quota, realm);
        Set<Long> visited = new HashSet<>();
        if (quota.getQuotaId() != null) {
            visited.add(quota.getQuotaId());
        }
        Long parentId = quota.getParentQuotaId();
        while (parentId != null && visited.add(parentId)) {
            CreditQuota parent = creditQuotaMapper.selectById(parentId);
            if (parent == null) {
                break;
            }
            ancestors.add(parent);
            parentId = parent.getParentQuotaId();
        }
        return ancestors;
    }
}
