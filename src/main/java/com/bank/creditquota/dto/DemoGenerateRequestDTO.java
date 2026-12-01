package com.bank.creditquota.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 演示数据造数参数。
 * 演示数据一律走真实占额/释放 HTTP 接口生成，保证与生产链路一致。
 */
@Data
public class DemoGenerateRequestDTO {

    /** 业务笔数（一次造多少笔业务，1~300） */
    private Integer eventCount = 40;

    /** 回溯天数：流水时间散落在最近 N 天，供趋势类报表演示 */
    private Integer days = 14;

    /** 释放（还款）比例 0~1，默认 35% 的业务会在之后部分或全额释放 */
    private BigDecimal releaseRatio = new BigDecimal("0.35");

    /** 参与造数的业务系统编码，为空则使用全部内置系统 */
    private List<String> businessSystems;

    /** 指定额度 ID；为空则按 quotaCount 自动挑选可用额度 */
    private List<Long> quotaIds;

    /** 自动挑选的额度数量 */
    private Integer quotaCount = 4;

    /** 随机种子，便于复现同一批数据 */
    private Long seed;

    /**
     * 要造数的接口动作，默认全部。
     * 可选：OCCUPY / RELEASE / PRE_OCCUPY / CANCEL_PRE_OCCUPY / FREEZE / UNFREEZE
     *      / ADJUST / DISABLE / ENABLE / DISTRIBUTE
     */
    private List<String> actions;
}
