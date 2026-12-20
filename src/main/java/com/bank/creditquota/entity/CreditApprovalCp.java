package com.bank.creditquota.entity;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 授信批复前置条件实体（对齐 V001 t_credit_approval_cp）。
 */
public class CreditApprovalCp {

    private Long cpId;
    private Long approvalId;
    private Long quotaId;
    private String cpCode;
    private String cpCategory;
    private String cpDesc;
    private Integer isHardBlock;
    private String cpStatus;
    private LocalDate dueDate;
    private String satisfiedBy;
    private LocalDateTime satisfiedTime;
    private String evidenceRef;
    private String createdBy;
    private LocalDateTime createdTime;
    private String updatedBy;
    private LocalDateTime updatedTime;

    public boolean isSatisfiedOrWaived() {
        return "SATISFIED".equalsIgnoreCase(cpStatus) || "WAIVED".equalsIgnoreCase(cpStatus);
    }

    public boolean isHardBlockEnabled() {
        return isHardBlock == null || isHardBlock == 1;
    }

    public boolean isApprovalLevel() {
        return quotaId == null;
    }

    public Long getCpId() {
        return cpId;
    }

    public void setCpId(Long cpId) {
        this.cpId = cpId;
    }

    public Long getApprovalId() {
        return approvalId;
    }

    public void setApprovalId(Long approvalId) {
        this.approvalId = approvalId;
    }

    public Long getQuotaId() {
        return quotaId;
    }

    public void setQuotaId(Long quotaId) {
        this.quotaId = quotaId;
    }

    public String getCpCode() {
        return cpCode;
    }

    public void setCpCode(String cpCode) {
        this.cpCode = cpCode;
    }

    public String getCpCategory() {
        return cpCategory;
    }

    public void setCpCategory(String cpCategory) {
        this.cpCategory = cpCategory;
    }

    public String getCpDesc() {
        return cpDesc;
    }

    public void setCpDesc(String cpDesc) {
        this.cpDesc = cpDesc;
    }

    public Integer getIsHardBlock() {
        return isHardBlock;
    }

    public void setIsHardBlock(Integer isHardBlock) {
        this.isHardBlock = isHardBlock;
    }

    public String getCpStatus() {
        return cpStatus;
    }

    public void setCpStatus(String cpStatus) {
        this.cpStatus = cpStatus;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public void setDueDate(LocalDate dueDate) {
        this.dueDate = dueDate;
    }

    public String getSatisfiedBy() {
        return satisfiedBy;
    }

    public void setSatisfiedBy(String satisfiedBy) {
        this.satisfiedBy = satisfiedBy;
    }

    public LocalDateTime getSatisfiedTime() {
        return satisfiedTime;
    }

    public void setSatisfiedTime(LocalDateTime satisfiedTime) {
        this.satisfiedTime = satisfiedTime;
    }

    public String getEvidenceRef() {
        return evidenceRef;
    }

    public void setEvidenceRef(String evidenceRef) {
        this.evidenceRef = evidenceRef;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(String createdBy) {
        this.createdBy = createdBy;
    }

    public LocalDateTime getCreatedTime() {
        return createdTime;
    }

    public void setCreatedTime(LocalDateTime createdTime) {
        this.createdTime = createdTime;
    }

    public String getUpdatedBy() {
        return updatedBy;
    }

    public void setUpdatedBy(String updatedBy) {
        this.updatedBy = updatedBy;
    }

    public LocalDateTime getUpdatedTime() {
        return updatedTime;
    }

    public void setUpdatedTime(LocalDateTime updatedTime) {
        this.updatedTime = updatedTime;
    }
}
