package com.bank.creditquota.service;

import com.bank.creditquota.entity.ApprovalNode;
import com.bank.creditquota.entity.ApprovalProcess;
import com.bank.creditquota.entity.CreditApplication;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.mapper.ApprovalNodeMapper;
import com.bank.creditquota.mapper.ApprovalProcessMapper;
import com.bank.creditquota.mapper.CreditApplicationMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.service.impl.UnifiedCreditServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 审批闭环测试：
 * 1) 完成中间节点 → 推进到下一节点
 * 2) 末节点通过 → 流程完成 + 按业务类型触发额度创建
 * 3) 任一节点拒绝 → 流程终止
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ApprovalClosedLoopTest {

    @Mock private ApprovalNodeMapper approvalNodeMapper;
    @Mock private ApprovalProcessMapper approvalProcessMapper;
    @Mock private CreditApplicationMapper creditApplicationMapper;
    @Mock private CreditQuotaMapper creditQuotaMapper;

    @InjectMocks
    private UnifiedCreditServiceImpl service;

    private ApprovalProcess process(String businessType, String businessId) {
        ApprovalProcess p = new ApprovalProcess();
        p.setProcessId("P1");
        p.setBusinessType(businessType);
        p.setBusinessId(businessId);
        p.setProcessStatus("RUNNING");
        p.setCurrentNode("经办复核");
        return p;
    }

    private ApprovalNode node(long id, String name, String status) {
        ApprovalNode n = new ApprovalNode();
        n.setNodeId(id);
        n.setProcessId("P1");
        n.setNodeName(name);
        n.setNodeStatus(status);
        n.setAssigneeName("审批人" + id);
        return n;
    }

    private ApprovalNode decision(String result) {
        ApprovalNode input = new ApprovalNode();
        input.setApproveResult(result);
        input.setApproveOpinion("同意");
        return input;
    }

    @Test
    void completeMiddleNode_advancesToNextNode() {
        ApprovalNode n1 = node(1L, "经办复核", "RUNNING");
        ApprovalNode n2 = node(2L, "风控审批", "PENDING");
        when(approvalNodeMapper.selectById(1L)).thenReturn(n1);
        when(approvalNodeMapper.selectByProcessId("P1")).thenReturn(List.of(n1, n2));
        when(approvalProcessMapper.selectById("P1")).thenReturn(process("QUOTA_ADJUST", "1"));

        service.completeApprovalNode(1L, decision("APPROVED"));

        ArgumentCaptor<ApprovalProcess> pc = ArgumentCaptor.forClass(ApprovalProcess.class);
        verify(approvalProcessMapper).updateById(pc.capture());
        assertEquals("RUNNING", pc.getValue().getProcessStatus());
        assertEquals("风控审批", pc.getValue().getCurrentNode());

        ArgumentCaptor<ApprovalNode> nc = ArgumentCaptor.forClass(ApprovalNode.class);
        verify(approvalNodeMapper, atLeastOnce()).updateById(nc.capture());
        boolean nextStarted = nc.getAllValues().stream()
            .anyMatch(n -> n.getNodeId().equals(2L) && "RUNNING".equals(n.getNodeStatus()));
        assertTrue(nextStarted, "下一节点应被置为 RUNNING");
    }

    @Test
    void completeLastNode_approved_completesProcessAndCreatesQuota() {
        ApprovalNode n1 = node(1L, "有权审批人", "RUNNING");
        when(approvalNodeMapper.selectById(1L)).thenReturn(n1);
        when(approvalNodeMapper.selectByProcessId("P1")).thenReturn(List.of(n1));
        when(approvalProcessMapper.selectById("P1")).thenReturn(process("QUOTA_CREATE", "APP1"));

        CreditApplication app = new CreditApplication();
        app.setApplicationId("APP1");
        app.setCustomerId("C1");
        app.setApplicationAmount(new BigDecimal("1000000"));
        app.setCurrency("CNY");
        app.setTermMonths(12);
        app.setStatus("APPROVING");
        when(creditApplicationMapper.selectById("APP1")).thenReturn(app);

        service.completeApprovalNode(1L, decision("APPROVED"));

        ArgumentCaptor<ApprovalProcess> pc = ArgumentCaptor.forClass(ApprovalProcess.class);
        verify(approvalProcessMapper).updateById(pc.capture());
        assertEquals("COMPLETED", pc.getValue().getProcessStatus());
        assertNotNull(pc.getValue().getEndTime());

        ArgumentCaptor<CreditQuota> qc = ArgumentCaptor.forClass(CreditQuota.class);
        verify(creditQuotaMapper).insert(qc.capture());
        assertEquals("C1", qc.getValue().getCustomerId());
        assertEquals(new BigDecimal("1000000"), qc.getValue().getTotalQuota());
        assertEquals("ACTIVE", qc.getValue().getQuotaStatus());

        verify(creditApplicationMapper).updateById(argThat(a -> "APPROVED".equals(a.getStatus())));
    }

    @Test
    void rejectAtAnyNode_terminatesProcess() {
        ApprovalNode n1 = node(1L, "经办复核", "RUNNING");
        ApprovalNode n2 = node(2L, "风控审批", "PENDING");
        when(approvalNodeMapper.selectById(1L)).thenReturn(n1);
        when(approvalNodeMapper.selectByProcessId("P1")).thenReturn(List.of(n1, n2));
        when(approvalProcessMapper.selectById("P1")).thenReturn(process("QUOTA_CREATE", "APP1"));

        CreditApplication app = new CreditApplication();
        app.setApplicationId("APP1");
        app.setStatus("APPROVING");
        when(creditApplicationMapper.selectById("APP1")).thenReturn(app);

        service.completeApprovalNode(1L, decision("REJECTED"));

        ArgumentCaptor<ApprovalProcess> pc = ArgumentCaptor.forClass(ApprovalProcess.class);
        verify(approvalProcessMapper).updateById(pc.capture());
        assertEquals("REJECTED", pc.getValue().getProcessStatus());
        verify(creditQuotaMapper, never()).insert(any());
        verify(creditApplicationMapper).updateById(argThat(a -> "REJECTED".equals(a.getStatus())));
    }
}
