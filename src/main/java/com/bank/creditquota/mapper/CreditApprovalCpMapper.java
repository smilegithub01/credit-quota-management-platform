package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.CreditApprovalCp;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 授信批复前置条件 Mapper（t_credit_approval_cp）。
 */
@Mapper
public interface CreditApprovalCpMapper {

    CreditApprovalCp selectById(@Param("cpId") Long cpId);

    /**
     * 查询适用于指定批复与额度节点的全部前置条件（包含 quota_id IS NULL 的批复级与 quota_id = #{quotaId} 的单笔级）。
     */
    List<CreditApprovalCp> selectApplicableCps(@Param("approvalId") Long approvalId,
                                               @Param("quotaId") Long quotaId);

    /**
     * 查询仅绑定在指定额度节点上的前置条件。
     */
    List<CreditApprovalCp> selectByQuotaId(@Param("quotaId") Long quotaId);

    /**
     * 更新前置条件状态（SATISFIED / WAIVED / FAILED），记录核销人与佐证材料索引。
     */
    int updateStatus(@Param("cpId") Long cpId,
                     @Param("cpStatus") String cpStatus,
                     @Param("satisfiedBy") String satisfiedBy,
                     @Param("evidenceRef") String evidenceRef,
                     @Param("updatedBy") String updatedBy);
}
