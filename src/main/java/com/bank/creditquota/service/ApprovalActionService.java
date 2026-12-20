package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.dto.ApprovalActionRequest;
import com.bank.creditquota.entity.ApprovalAction;
import com.bank.creditquota.entity.CreditApprovalCp;
import com.bank.creditquota.entity.CreditNodeLock;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.enums.ApprovalActionStatus;
import com.bank.creditquota.enums.LockSource;
import com.bank.creditquota.mapper.ApprovalActionMapper;
import com.bank.creditquota.mapper.CreditApprovalCpMapper;
import com.bank.creditquota.mapper.CreditNodeLockMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * 双人复核（Maker-Checker）引擎服务。
 * <p>
 * 核心风控约束：
 * - 双重防自审：应用层强校验 {@code requested_by != confirmed_by}，Mapper SQL 层同时附加 CAS 与非同账号条件。
 * - Checker 角色强校验：复核人必须具备 APPROVER / RISK / ADMIN 之一，严禁普通经办（OPERATOR）或只读（VIEWER）复核。
 * - 并发乐观锁：{@code expected_version} 版本比对 + 状态 CAS 流转，冲突返回 UQMS-B024。
 * - 司法冻结红线：对 {@code JUDICIAL} 锁源的解锁请求直接按 {@code UQMS-B008} 拒绝。
 */
@Service
public class ApprovalActionService {

    private static final Logger log = LoggerFactory.getLogger(ApprovalActionService.class);

    public static final Set<String> CHECKER_ROLES = Set.of("APPROVER", "RISK", "ADMIN");
    public static final String TARGET_CP = "CP";
    public static final String TARGET_LOCK = "LOCK";
    public static final String TARGET_QUOTA = "QUOTA";

    public static final String ACTION_WAIVE = "WAIVE";
    public static final String ACTION_SATISFY = "SATISFY";
    public static final String ACTION_UNLOCK = "UNLOCK";

    private final ApprovalActionMapper actionMapper;
    private final CreditApprovalCpMapper cpMapper;
    private final CreditNodeLockMapper nodeLockMapper;
    private final LockBucketService lockBucketService;
    private final CreditQuotaMapper creditQuotaMapper;
    private final TransactionTemplate transactionTemplate;

    @Autowired
    public ApprovalActionService(ApprovalActionMapper actionMapper,
                                 CreditApprovalCpMapper cpMapper,
                                 CreditNodeLockMapper nodeLockMapper,
                                 LockBucketService lockBucketService,
                                 @Autowired(required = false) CreditQuotaMapper creditQuotaMapper,
                                 @Autowired(required = false) TransactionTemplate transactionTemplate) {
        this.actionMapper = actionMapper;
        this.cpMapper = cpMapper;
        this.nodeLockMapper = nodeLockMapper;
        this.lockBucketService = lockBucketService;
        this.creditQuotaMapper = creditQuotaMapper;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * Maker 发起复核单。
     */
    public ApprovalAction submit(ApprovalActionRequest request, String requestedBy) {
        if (request == null || isBlank(request.getTargetType()) || request.getTargetId() == null || isBlank(request.getAction())) {
            throw new BusinessException(400, UqmsErrorCode.B001.getCode() + ": targetType、targetId、action 不能为空");
        }
        if (isBlank(requestedBy)) {
            throw new BusinessException(401, UqmsErrorCode.B001.getCode() + ": 发起人身份缺失");
        }

        String targetType = request.getTargetType().trim().toUpperCase();
        String actionName = request.getAction().trim().toUpperCase();
        String beforeState = resolveBeforeState(targetType, request.getTargetId(), actionName);

        ApprovalAction entity = new ApprovalAction();
        entity.setTargetType(targetType);
        entity.setTargetId(request.getTargetId());
        entity.setAction(actionName);
        entity.setStatus(ApprovalActionStatus.PENDING.name());
        entity.setExpectedVersion(request.getExpectedVersion());
        entity.setBeforeState(beforeState);
        entity.setPayloadJson(request.getPayloadJson());
        entity.setEvidenceRef(request.getEvidenceRef());
        entity.setReason(request.getReason());
        entity.setRequestedBy(requestedBy.trim());
        entity.setRequestedTime(LocalDateTime.now());

        actionMapper.insert(entity);
        log.info("Maker发起复核单: actionId={}, target={}:{}, action={}, requestedBy={}",
                entity.getActionId(), targetType, request.getTargetId(), actionName, requestedBy);
        return entity;
    }

    /**
     * Checker 复核通过并联动目标状态变更。
     */
    public ApprovalAction approve(Long actionId,
                                  String confirmedBy,
                                  Collection<String> checkerRoles,
                                  String comment) {
        return inTx(() -> {
            ApprovalAction action = requirePendingForReview(actionId, confirmedBy, checkerRoles);

            String afterState = executeApprovedMutation(action, confirmedBy, comment);

            int updated = actionMapper.decideAction(
                    action.getActionId(),
                    ApprovalActionStatus.PENDING.name(),
                    ApprovalActionStatus.APPROVED.name(),
                    confirmedBy.trim(),
                    afterState,
                    comment
            );
            if (updated == 0) {
                throw new BusinessException(409, UqmsErrorCode.B024.getCode() + ": 复核单状态已变更或并发冲突，请刷新后重试");
            }
            action.setStatus(ApprovalActionStatus.APPROVED.name());
            action.setConfirmedBy(confirmedBy.trim());
            action.setConfirmedTime(LocalDateTime.now());
            action.setAfterState(afterState);
            if (comment != null) {
                action.setReason(comment);
            }
            log.info("Checker复核通过: actionId={}, target={}:{}, action={}, confirmedBy={}",
                    action.getActionId(), action.getTargetType(), action.getTargetId(), action.getAction(), confirmedBy);
            return action;
        });
    }

    /**
     * Checker 复核驳回。
     */
    public ApprovalAction reject(Long actionId,
                                 String confirmedBy,
                                 Collection<String> checkerRoles,
                                 String reason) {
        return inTx(() -> {
            ApprovalAction action = requirePendingForReview(actionId, confirmedBy, checkerRoles);
            int updated = actionMapper.decideAction(
                    action.getActionId(),
                    ApprovalActionStatus.PENDING.name(),
                    ApprovalActionStatus.REJECTED.name(),
                    confirmedBy.trim(),
                    action.getBeforeState(),
                    reason
            );
            if (updated == 0) {
                throw new BusinessException(409, UqmsErrorCode.B024.getCode() + ": 复核单状态已变更或并发冲突，请刷新后重试");
            }
            action.setStatus(ApprovalActionStatus.REJECTED.name());
            action.setConfirmedBy(confirmedBy.trim());
            action.setConfirmedTime(LocalDateTime.now());
            if (reason != null) {
                action.setReason(reason);
            }
            return action;
        });
    }

    /**
     * Maker 撤销自己发起的 PENDING 复核单。
     */
    public ApprovalAction cancel(Long actionId, String operator, String reason) {
        if (actionId == null || isBlank(operator)) {
            throw new BusinessException(400, UqmsErrorCode.B001.getCode() + ": actionId 和操作人不能为空");
        }
        ApprovalAction action = actionMapper.selectById(actionId);
        if (action == null) {
            throw new BusinessException(404, UqmsErrorCode.B002.getCode() + ": 复核单不存在");
        }
        if (!ApprovalActionStatus.PENDING.name().equals(action.getStatus())) {
            throw new BusinessException(409, UqmsErrorCode.B003.getCode() + ": 仅 PENDING 状态复核单允许撤销");
        }
        if (!operator.trim().equalsIgnoreCase(action.getRequestedBy())) {
            throw new BusinessException(403, UqmsErrorCode.B003.getCode() + ": 仅发起人本人可撤销该复核单");
        }
        int updated = actionMapper.cancelAction(actionId, operator.trim(), reason);
        if (updated == 0) {
            throw new BusinessException(409, UqmsErrorCode.B024.getCode() + ": 撤销失败，复核单状态已变更");
        }
        action.setStatus(ApprovalActionStatus.CANCELLED.name());
        action.setConfirmedTime(LocalDateTime.now());
        if (reason != null) {
            action.setReason(reason);
        }
        return action;
    }

    public ApprovalAction getById(Long actionId) {
        ApprovalAction action = actionMapper.selectById(actionId);
        if (action == null) {
            throw new BusinessException(404, UqmsErrorCode.B002.getCode() + ": 复核单不存在");
        }
        return action;
    }

    public List<ApprovalAction> list(String status, String targetType, Long targetId) {
        return actionMapper.selectList(status, targetType, targetId);
    }

    private ApprovalAction requirePendingForReview(Long actionId,
                                                   String confirmedBy,
                                                   Collection<String> checkerRoles) {
        if (actionId == null || isBlank(confirmedBy)) {
            throw new BusinessException(400, UqmsErrorCode.B001.getCode() + ": actionId 和复核人不能为空");
        }
        ApprovalAction action = actionMapper.selectById(actionId);
        if (action == null) {
            throw new BusinessException(404, UqmsErrorCode.B002.getCode() + ": 复核单不存在");
        }
        if (!ApprovalActionStatus.PENDING.name().equals(action.getStatus())) {
            throw new BusinessException(409, UqmsErrorCode.B003.getCode() + ": 复核单已处于终态 " + action.getStatus());
        }
        if (action.getRequestedBy() != null && action.getRequestedBy().equalsIgnoreCase(confirmedBy.trim())) {
            throw new BusinessException(403, UqmsErrorCode.B003.getCode() + ": 禁止自审，发起人与复核人不能为同一账号");
        }
        if (!hasCheckerRole(checkerRoles)) {
            throw new BusinessException(403, UqmsErrorCode.B003.getCode() + ": 复核人无 Checker 角色权限（需要 APPROVER/RISK/ADMIN）");
        }
        return action;
    }

    private String resolveBeforeState(String targetType, Long targetId, String actionName) {
        if (TARGET_CP.equals(targetType)) {
            CreditApprovalCp cp = cpMapper.selectById(targetId);
            if (cp == null) {
                throw new BusinessException(404, UqmsErrorCode.B002.getCode() + ": 前置条件不存在 cpId=" + targetId);
            }
            return cp.getCpStatus();
        }
        if (TARGET_LOCK.equals(targetType)) {
            CreditNodeLock lock = nodeLockMapper.selectById(targetId);
            if (lock == null) {
                throw new BusinessException(404, UqmsErrorCode.B002.getCode() + ": 锁记录不存在 lockId=" + targetId);
            }
            if (ACTION_UNLOCK.equals(actionName) && LockSource.JUDICIAL.name().equalsIgnoreCase(lock.getLockSource())) {
                throw new BusinessException(409, UqmsErrorCode.B008.getCode() + ": " + UqmsErrorCode.B008.getMessage());
            }
            return lock.getLockSource() + ":" + lock.getLockStatus();
        }
        if (TARGET_QUOTA.equals(targetType) && creditQuotaMapper != null) {
            CreditQuota quota = creditQuotaMapper.selectById(targetId);
            if (quota == null) {
                throw new BusinessException(404, UqmsErrorCode.B002.getCode() + ": 额度节点不存在 quotaId=" + targetId);
            }
            return quota.getQuotaStatus() + ":v" + quota.getVersion();
        }
        return null;
    }

    private String executeApprovedMutation(ApprovalAction action, String confirmedBy, String comment) {
        String targetType = action.getTargetType();
        String act = action.getAction();

        if (TARGET_CP.equals(targetType) && (ACTION_WAIVE.equals(act) || ACTION_SATISFY.equals(act))) {
            CreditApprovalCp cp = cpMapper.selectById(action.getTargetId());
            if (cp == null) {
                throw new BusinessException(404, UqmsErrorCode.B002.getCode() + ": 前置条件不存在 cpId=" + action.getTargetId());
            }
            if (action.getBeforeState() != null && !action.getBeforeState().equalsIgnoreCase(cp.getCpStatus())) {
                throw new BusinessException(409, UqmsErrorCode.B024.getCode() + ": 前置条件状态已变化，请重新发起复核");
            }
            String newStatus = ACTION_WAIVE.equals(act) ? "WAIVED" : "SATISFIED";
            int updated = cpMapper.updateStatus(cp.getCpId(), newStatus, confirmedBy, action.getEvidenceRef(), confirmedBy);
            if (updated == 0) {
                throw new BusinessException(409, UqmsErrorCode.B024.getCode() + ": 更新前置条件状态失败");
            }
            return newStatus;
        }

        if (TARGET_LOCK.equals(targetType) && ACTION_UNLOCK.equals(act)) {
            CreditNodeLock lock = nodeLockMapper.selectById(action.getTargetId());
            if (lock == null) {
                throw new BusinessException(404, UqmsErrorCode.B002.getCode() + ": 锁记录不存在 lockId=" + action.getTargetId());
            }
            if (LockSource.JUDICIAL.name().equalsIgnoreCase(lock.getLockSource())) {
                throw new BusinessException(409, UqmsErrorCode.B008.getCode() + ": " + UqmsErrorCode.B008.getMessage());
            }
            verifyExpectedQuotaVersion(lock.getQuotaId(), action.getExpectedVersion());
            LockSource source = LockSource.valueOf(lock.getLockSource());
            String reason = !isBlank(comment) ? comment : action.getReason();
            boolean restored = lockBucketService.unlock(lock.getQuotaId(), source, lock.getSourceRefNo(), confirmedBy, reason);
            return lock.getLockSource() + ":RELEASED(restored=" + restored + ")";
        }

        if (TARGET_QUOTA.equals(targetType)) {
            verifyExpectedQuotaVersion(action.getTargetId(), action.getExpectedVersion());
        }

        return "APPROVED";
    }

    private void verifyExpectedQuotaVersion(Long quotaId, Integer expectedVersion) {
        if (expectedVersion == null || quotaId == null || creditQuotaMapper == null) {
            return;
        }
        CreditQuota quota = creditQuotaMapper.selectById(quotaId);
        if (quota == null) {
            throw new BusinessException(404, UqmsErrorCode.B002.getCode() + ": 额度节点不存在 quotaId=" + quotaId);
        }
        int currentVersion = quota.getVersion() != null ? quota.getVersion() : 0;
        if (currentVersion != expectedVersion) {
            throw new BusinessException(409, UqmsErrorCode.B024.getCode() + ": 乐观锁版本冲突，预期="
                    + expectedVersion + "，当前=" + currentVersion);
        }
    }

    static boolean hasCheckerRole(Collection<String> roles) {
        if (roles == null || roles.isEmpty()) {
            return false;
        }
        for (String role : roles) {
            if (role != null && CHECKER_ROLES.contains(role.trim().toUpperCase())) {
                return true;
            }
        }
        return false;
    }

    private boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private <T> T inTx(java.util.function.Supplier<T> supplier) {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> supplier.get());
        }
        return supplier.get();
    }
}
