package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.ApprovalAction;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 双人复核（Maker-Checker）动作 Mapper（t_approval_action）。
 */
@Mapper
public interface ApprovalActionMapper {

    int insert(ApprovalAction record);

    ApprovalAction selectById(@Param("actionId") Long actionId);

    List<ApprovalAction> selectList(@Param("status") String status,
                                    @Param("targetType") String targetType,
                                    @Param("targetId") Long targetId);

    /**
     * 原子复核流转（CAS + 数据库层防自审）：
     * 仅当当前状态等于 expectedStatus 且 requested_by != confirmedBy 时更新成功。
     */
    int decideAction(@Param("actionId") Long actionId,
                     @Param("expectedStatus") String expectedStatus,
                     @Param("newStatus") String newStatus,
                     @Param("confirmedBy") String confirmedBy,
                     @Param("afterState") String afterState,
                     @Param("reason") String reason);

    /**
     * 发起人撤销 PENDING 状态的复核单。
     */
    int cancelAction(@Param("actionId") Long actionId,
                     @Param("requestedBy") String requestedBy,
                     @Param("reason") String reason);
}
