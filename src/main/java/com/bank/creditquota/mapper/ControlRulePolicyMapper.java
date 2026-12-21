package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.ControlRulePolicy;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 强弱控规则分级策略 Mapper（t_control_rule_policy）。
 */
@Mapper
public interface ControlRulePolicyMapper {

    List<ControlRulePolicy> selectAll(@Param("category") String category,
                                      @Param("controlLevel") String controlLevel);

    ControlRulePolicy selectByCode(@Param("ruleCode") String ruleCode);

    int updatePolicy(ControlRulePolicy policy);
}
