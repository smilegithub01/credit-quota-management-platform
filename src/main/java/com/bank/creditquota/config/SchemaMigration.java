package com.bank.creditquota.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 幂等建表迁移：生产环境 spring.sql.init.mode=never，新增业务表由本类在启动时补齐。
 * 所有语句均为 CREATE TABLE IF NOT EXISTS，可重复执行。
 */
@Component
@Order(1)
public class SchemaMigration implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SchemaMigration.class);

    private final JdbcTemplate jdbcTemplate;

    public SchemaMigration(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        String[] ddls = {
            // 押品/担保物台账
            "CREATE TABLE IF NOT EXISTS t_guarantee_collateral (" +
                "collateral_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '押品ID'," +
                "collateral_no VARCHAR(64) NOT NULL COMMENT '押品编号'," +
                "customer_id VARCHAR(64) NOT NULL COMMENT '客户ID'," +
                "quota_id BIGINT NULL COMMENT '关联额度ID'," +
                "collateral_type VARCHAR(50) NOT NULL COMMENT '押品类型'," +
                "collateral_name VARCHAR(200) NOT NULL COMMENT '押品名称'," +
                "ownership_no VARCHAR(120) COMMENT '权证/单证编号'," +
                "owner_name VARCHAR(200) COMMENT '所有权人'," +
                "currency VARCHAR(10) DEFAULT 'CNY' COMMENT '币种'," +
                "appraised_value DECIMAL(18,2) NOT NULL COMMENT '评估价值'," +
                "mortgage_rate DECIMAL(5,2) NOT NULL COMMENT '抵押率(%)'," +
                "guaranteed_amount DECIMAL(18,2) DEFAULT 0 COMMENT '担保债权本金'," +
                "valuation_date DATE COMMENT '评估基准日'," +
                "appraiser VARCHAR(120) COMMENT '评估机构'," +
                "register_status VARCHAR(30) DEFAULT 'UNREGISTERED' COMMENT '登记状态'," +
                "register_date DATE COMMENT '登记日期'," +
                "insurance_expire_date DATE COMMENT '保险到期日'," +
                "revaluation_due_date DATE COMMENT '下次重估日'," +
                "status VARCHAR(20) DEFAULT 'VALID' COMMENT '状态 VALID/EXPIRED/RELEASED'," +
                "remark VARCHAR(500) COMMENT '备注'," +
                "created_by VARCHAR(64) COMMENT '创建人'," +
                "created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                "updated_by VARCHAR(64) COMMENT '更新人'," +
                "updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP," +
                "UNIQUE KEY uk_collateral_no (collateral_no)," +
                "INDEX idx_guarantee_customer (customer_id)," +
                "INDEX idx_guarantee_status (status)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='押品/担保物台账'",

            // 贷后检查
            "CREATE TABLE IF NOT EXISTS t_postloan_inspection (" +
                "inspection_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '检查ID'," +
                "inspection_no VARCHAR(64) NOT NULL COMMENT '检查编号'," +
                "customer_id VARCHAR(64) NOT NULL COMMENT '客户ID'," +
                "quota_id BIGINT NULL COMMENT '关联额度ID'," +
                "inspection_type VARCHAR(30) NOT NULL DEFAULT 'REGULAR' COMMENT 'FIRST/REGULAR/SPECIAL'," +
                "inspection_method VARCHAR(30) DEFAULT 'OFFSITE' COMMENT 'ONSITE/OFFSITE'," +
                "planned_date DATE COMMENT '计划检查日'," +
                "actual_date DATE COMMENT '实际检查日'," +
                "inspector VARCHAR(100) COMMENT '检查人'," +
                "status VARCHAR(20) DEFAULT 'PLANNED' COMMENT 'PLANNED/COMPLETED'," +
                "conclusion VARCHAR(30) COMMENT 'NORMAL/ATTENTION/RISK'," +
                "risk_signals VARCHAR(1000) COMMENT '风险信号'," +
                "rectification VARCHAR(1000) COMMENT '整改要求'," +
                "next_inspection_date DATE COMMENT '下次检查日'," +
                "remark VARCHAR(500) COMMENT '备注'," +
                "created_by VARCHAR(64) COMMENT '创建人'," +
                "created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                "updated_by VARCHAR(64) COMMENT '更新人'," +
                "updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP," +
                "UNIQUE KEY uk_inspection_no (inspection_no)," +
                "INDEX idx_inspection_customer (customer_id)," +
                "INDEX idx_inspection_status (status, planned_date)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='贷后检查记录'",

            // 五级分类
            "CREATE TABLE IF NOT EXISTS t_loan_classification (" +
                "classification_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '分类ID'," +
                "customer_id VARCHAR(64) NOT NULL COMMENT '客户ID'," +
                "quota_id BIGINT NULL COMMENT '关联额度ID'," +
                "classification_date DATE NOT NULL COMMENT '分类日期'," +
                "five_level VARCHAR(20) NOT NULL COMMENT 'NORMAL/WATCH/SUBSTANDARD/DOUBTFUL/LOSS'," +
                "overdue_days INT DEFAULT 0 COMMENT '逾期天数'," +
                "exposure_amount DECIMAL(18,2) NOT NULL COMMENT '风险暴露金额'," +
                "provision_rate DECIMAL(5,2) COMMENT '拨备率(%)'," +
                "provision_amount DECIMAL(18,2) COMMENT '应计提拨备'," +
                "classifier VARCHAR(100) COMMENT '分类人'," +
                "status VARCHAR(20) DEFAULT 'DRAFT' COMMENT 'DRAFT/CONFIRMED'," +
                "remark VARCHAR(500) COMMENT '备注'," +
                "created_by VARCHAR(64) COMMENT '创建人'," +
                "created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                "updated_by VARCHAR(64) COMMENT '更新人'," +
                "updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP," +
                "INDEX idx_classification_customer (customer_id)," +
                "INDEX idx_classification_date (classification_date)," +
                "INDEX idx_classification_level (five_level)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='贷款五级分类'",

            // 逾期台账
            "CREATE TABLE IF NOT EXISTS t_overdue_record (" +
                "overdue_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '逾期ID'," +
                "customer_id VARCHAR(64) NOT NULL COMMENT '客户ID'," +
                "quota_id BIGINT NULL COMMENT '关联额度ID'," +
                "loan_no VARCHAR(64) COMMENT '借据号'," +
                "overdue_principal DECIMAL(18,2) NOT NULL COMMENT '逾期本金'," +
                "overdue_interest DECIMAL(18,2) DEFAULT 0 COMMENT '逾期利息'," +
                "recovered_amount DECIMAL(18,2) DEFAULT 0 COMMENT '已收回金额'," +
                "currency VARCHAR(10) DEFAULT 'CNY' COMMENT '币种'," +
                "overdue_start_date DATE NOT NULL COMMENT '逾期起始日'," +
                "overdue_days INT DEFAULT 0 COMMENT '逾期天数'," +
                "collection_status VARCHAR(30) DEFAULT 'PENDING' COMMENT '催收状态'," +
                "collection_method VARCHAR(30) COMMENT '最近催收方式'," +
                "collector VARCHAR(100) COMMENT '催收人'," +
                "last_collection_time DATETIME COMMENT '最近催收时间'," +
                "collection_note VARCHAR(1000) COMMENT '催收记录摘要'," +
                "status VARCHAR(20) DEFAULT 'OPEN' COMMENT 'OPEN/CLOSED'," +
                "created_by VARCHAR(64) COMMENT '创建人'," +
                "created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                "updated_by VARCHAR(64) COMMENT '更新人'," +
                "updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP," +
                "INDEX idx_overdue_customer (customer_id)," +
                "INDEX idx_overdue_status (status, collection_status)," +
                "INDEX idx_overdue_days (overdue_days)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='逾期台账'",

            // 催收记录
            "CREATE TABLE IF NOT EXISTS t_collection_record (" +
                "collection_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '催收记录ID'," +
                "overdue_id BIGINT NOT NULL COMMENT '逾期ID'," +
                "collection_time DATETIME NOT NULL COMMENT '催收时间'," +
                "collection_method VARCHAR(30) COMMENT '催收方式'," +
                "collector VARCHAR(100) COMMENT '催收人'," +
                "contact_person VARCHAR(100) COMMENT '联系人'," +
                "result VARCHAR(30) COMMENT '催收结果'," +
                "promise_date DATE COMMENT '承诺还款日'," +
                "note VARCHAR(1000) COMMENT '备注'," +
                "created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                "INDEX idx_collection_overdue (overdue_id)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='催收记录'",

            // 额度年审
            "CREATE TABLE IF NOT EXISTS t_quota_annual_review (" +
                "review_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '年审ID'," +
                "review_no VARCHAR(64) NOT NULL COMMENT '年审编号'," +
                "customer_id VARCHAR(64) NOT NULL COMMENT '客户ID'," +
                "quota_id BIGINT NOT NULL COMMENT '额度ID'," +
                "review_year INT NOT NULL COMMENT '年审年度'," +
                "current_total_quota DECIMAL(18,2) COMMENT '当前额度'," +
                "proposed_quota DECIMAL(18,2) COMMENT '建议额度'," +
                "approved_quota DECIMAL(18,2) COMMENT '核定额度'," +
                "review_conclusion VARCHAR(30) COMMENT 'MAINTAIN/INCREASE/DECREASE/EXIT'," +
                "basis VARCHAR(1000) COMMENT '年审依据'," +
                "status VARCHAR(20) DEFAULT 'DRAFT' COMMENT 'DRAFT/SUBMITTED/APPROVED/REJECTED'," +
                "reviewer VARCHAR(100) COMMENT '年审人'," +
                "review_date DATE COMMENT '年审日期'," +
                "approve_opinion VARCHAR(500) COMMENT '审批意见'," +
                "created_by VARCHAR(64) COMMENT '创建人'," +
                "created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                "updated_by VARCHAR(64) COMMENT '更新人'," +
                "updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP," +
                "UNIQUE KEY uk_review_quota_year (quota_id, review_year)," +
                "INDEX idx_review_customer (customer_id)," +
                "INDEX idx_review_status (status)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='额度年审'"
        };
        int created = 0;
        for (String ddl : ddls) {
            try {
                jdbcTemplate.execute(ddl);
                created++;
            } catch (Exception e) {
                log.warn("建表跳过（可能已存在或权限不足）: {}", e.getMessage());
            }
        }
        log.info("贷后管理相关表结构检查完成，共处理 {} 条 DDL", created);
    }
}
