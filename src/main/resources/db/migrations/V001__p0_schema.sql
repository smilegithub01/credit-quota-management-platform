-- =============================================================================
-- V001__p0_schema.sql
-- Batch 1 · PR-1A: P0 数据库迁移基座（先库后码方案 A，幂等可重复执行）
-- 适用版本: MySQL 5.7+ / MySQL 8.0+ (InnoDB, utf8mb4)
-- 约束:
--   1. spring.sql.init.mode 保持 never，由运维/发布流程显式执行本脚本
--   2. 严禁执行 src/main/resources/db/migration_to_optimized_schema.sql
--   3. 金额统一单位为「元」，统一精度 DECIMAL(20,2)
--   4. 外键列严格对齐 t_credit_quota.quota_id BIGINT (有符号)
--   5. JSON / 快照列统一使用 TEXT，兼容 MySQL 5.7 / 8.0
--   6. 所有 t_credit_quota 新增列均可空或带保守默认值，不删改任何旧列
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 幂等 DDL 辅助存储过程（脚本末尾自动 DROP，不污染目标库）
-- -----------------------------------------------------------------------------
DELIMITER $$

DROP PROCEDURE IF EXISTS _v001_add_column_if_not_exists $$
CREATE PROCEDURE _v001_add_column_if_not_exists(
    IN p_table VARCHAR(64),
    IN p_column VARCHAR(64),
    IN p_definition TEXT
)
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = p_table
          AND COLUMN_NAME = p_column
    ) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD COLUMN `', p_column, '` ', p_definition);
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END $$

DROP PROCEDURE IF EXISTS _v001_add_index_if_not_exists $$
CREATE PROCEDURE _v001_add_index_if_not_exists(
    IN p_table VARCHAR(64),
    IN p_index VARCHAR(64),
    IN p_is_unique TINYINT(1),
    IN p_cols VARCHAR(255)
)
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.STATISTICS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = p_table
          AND INDEX_NAME = p_index
    ) THEN
        IF p_is_unique = 1 THEN
            SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD UNIQUE KEY `', p_index, '` (', p_cols, ')');
        ELSE
            SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD INDEX `', p_index, '` (', p_cols, ')');
        END IF;
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END $$

DELIMITER ;

-- =============================================================================
-- 一、扩展 t_credit_quota 字段（不删改任何旧列，全部可空或带保守默认值）
-- =============================================================================

-- 1.1 批复 / 节点标识
CALL _v001_add_column_if_not_exists('t_credit_quota', 'approval_id', 'BIGINT NULL COMMENT ''授信批复ID''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'approval_no', 'VARCHAR(64) NULL COMMENT ''授信批复编号''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'node_code', 'VARCHAR(64) NULL COMMENT ''额度节点编码(可空，非空时全局唯一)''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'product_code', 'VARCHAR(50) NULL COMMENT ''业务产品编码''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'risk_category', 'VARCHAR(32) NULL COMMENT ''风险分类(GENERAL/LOW_RISK/SPECIAL等)''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'revolving_type', 'VARCHAR(32) NOT NULL DEFAULT ''REVOLVING'' COMMENT ''循环类型(REVOLVING/NON_REVOLVING)''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'mitigant_mode', 'VARCHAR(32) NOT NULL DEFAULT ''NONE'' COMMENT ''缓释模式(NONE/DEAL_SPECIFIC/POOL_ALLOCATED)''');

-- 1.2 限额比例
CALL _v001_add_column_if_not_exists('t_credit_quota', 'exposure_limit_amt', 'DECIMAL(20,2) NULL COMMENT ''敞口限额(元)''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'low_risk_limit_amt', 'DECIMAL(20,2) NULL COMMENT ''低风险限额(元)''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'ccf_rate', 'DECIMAL(8,6) NOT NULL DEFAULT 1.000000 COMMENT ''信用转换系数CCF(0-1)''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'min_margin_ratio', 'DECIMAL(8,6) NOT NULL DEFAULT 0.000000 COMMENT ''最低保证金比例(0-1)''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'margin_check_scope', 'VARCHAR(32) NOT NULL DEFAULT ''SINGLE'' COMMENT ''保证金校验口径(SINGLE/POOL)''');

-- 1.3 三时间轴
CALL _v001_add_column_if_not_exists('t_credit_quota', 'single_biz_max_maturity', 'DATE NULL COMMENT ''单笔业务最晚到期日''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'max_tenor_days', 'INT NULL COMMENT ''单笔业务最长周期(天)''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'quota_clean_up_date', 'DATE NULL COMMENT ''额度清理截止日''');

-- 1.4 四元账本列（元，DECIMAL(20,2)）
CALL _v001_add_column_if_not_exists('t_credit_quota', 'pre_occupied_nominal', 'DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT ''预占名义金额(元)''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'confirmed_nominal', 'DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT ''实占名义金额(元)''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'nominal_occupied', 'DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT ''名义总占用(元)''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'mitigant_deducted', 'DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT ''已扣减缓释金额(元)''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'excess_mitigant_amt', 'DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT ''超额缓释金额(元)''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'pre_occupied_exposure', 'DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT ''预占敞口金额(元)''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'confirmed_exposure', 'DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT ''实占敞口金额(元)''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'exposure_occupied', 'DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT ''敞口总占用(元)''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'over_limit_amt', 'DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT ''敞口超限金额(元)''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'nominal_over_limit_amt', 'DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT ''名义超限金额(元)''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'available_exposure', 'DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT ''可用敞口额度(元)''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'cumulative_drawn_nominal', 'DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT ''累计提用名义金额(元，NON_REVOLVING还款不恢复)''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'cumulative_drawn_exposure', 'DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT ''累计提用敞口金额(元，NON_REVOLVING还款不恢复)''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'pool_mitigant_net_cny', 'DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT ''池缓释净值折人民币(元)''');

-- 1.5 并发 / 版本
CALL _v001_add_column_if_not_exists('t_credit_quota', 'last_event_version', 'BIGINT NOT NULL DEFAULT 0 COMMENT ''最新入站事件版本号''');
CALL _v001_add_column_if_not_exists('t_credit_quota', 'version', 'INT NOT NULL DEFAULT 0 COMMENT ''乐观锁版本号''');

-- 1.6 索引（node_code 唯一索引允许多个 NULL）
CALL _v001_add_index_if_not_exists('t_credit_quota', 'uk_quota_node_code', 1, '`node_code`');
CALL _v001_add_index_if_not_exists('t_credit_quota', 'idx_quota_approval_id', 0, '`approval_id`');
CALL _v001_add_index_if_not_exists('t_credit_quota', 'idx_quota_approval_no', 0, '`approval_no`');
CALL _v001_add_index_if_not_exists('t_credit_quota', 'idx_quota_product_code', 0, '`product_code`');

-- 清理临时辅助存储过程
DROP PROCEDURE IF EXISTS _v001_add_column_if_not_exists;
DROP PROCEDURE IF EXISTS _v001_add_index_if_not_exists;

-- =============================================================================
-- 二、新建核心 t_ 表（12 张）
-- =============================================================================

-- 1. 授信批复主表
CREATE TABLE IF NOT EXISTS t_credit_approval (
    approval_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '授信批复ID',
    approval_no VARCHAR(64) NOT NULL COMMENT '授信批复编号',
    customer_id VARCHAR(64) NOT NULL COMMENT '客户ID',
    application_id VARCHAR(64) NULL COMMENT '关联授信申请ID',
    approval_type VARCHAR(32) NOT NULL DEFAULT 'NEW' COMMENT '批复类型(NEW/RENEWAL/ADJUSTMENT/TEMP)',
    currency VARCHAR(10) NOT NULL DEFAULT 'CNY' COMMENT '批复币种',
    total_nominal_limit DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '批复名义总额度(元)',
    total_exposure_limit DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '批复敞口总额度(元)',
    low_risk_limit DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '批复低风险总额度(元)',
    effective_date DATE NOT NULL COMMENT '额度生效日',
    expire_date DATE NOT NULL COMMENT '额度到期日',
    single_biz_max_maturity DATE NULL COMMENT '单笔业务最晚到期日',
    quota_clean_up_date DATE NULL COMMENT '额度清理截止日',
    approval_status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE' COMMENT '批复状态(DRAFT/ACTIVE/FROZEN/EXPIRED/CANCELLED/REPLACED)',
    parent_approval_id BIGINT NULL COMMENT '原批复ID(续授信/变更前)',
    approval_snapshot_json TEXT NULL COMMENT '批复要素快照(TEXT兼容MySQL5.7/8.0)',
    approved_by VARCHAR(64) NULL COMMENT '审批人',
    approved_time TIMESTAMP NULL COMMENT '审批通过时间',
    remark VARCHAR(500) NULL COMMENT '备注',
    version INT NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    created_by VARCHAR(64) NULL COMMENT '创建人',
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_by VARCHAR(64) NULL COMMENT '更新人',
    updated_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    UNIQUE KEY uk_approval_no (approval_no),
    INDEX idx_approval_customer (customer_id),
    INDEX idx_approval_status (approval_status),
    INDEX idx_approval_expire (expire_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='授信批复主表';

-- 2. 授信批复前置条件(CP)表
CREATE TABLE IF NOT EXISTS t_credit_approval_cp (
    cp_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '前置条件ID',
    approval_id BIGINT NOT NULL COMMENT '授信批复ID',
    quota_id BIGINT NULL COMMENT '适用额度节点ID(对齐t_credit_quota.quota_id，空表示整笔批复)',
    cp_code VARCHAR(64) NOT NULL COMMENT '条件编码',
    cp_category VARCHAR(32) NOT NULL DEFAULT 'PRE_DISBURSEMENT' COMMENT '条件类别(PRE_DISBURSEMENT/POST_DISBURSEMENT/CONTINUOUS)',
    cp_desc VARCHAR(1000) NOT NULL COMMENT '条件描述',
    is_hard_block TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否硬阻断(1是/0否)',
    cp_status VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT '状态(PENDING/SATISFIED/WAIVED/FAILED)',
    due_date DATE NULL COMMENT '履行截止日',
    satisfied_by VARCHAR(64) NULL COMMENT '核销人',
    satisfied_time TIMESTAMP NULL COMMENT '核销时间',
    evidence_ref VARCHAR(255) NULL COMMENT '佐证材料索引',
    created_by VARCHAR(64) NULL COMMENT '创建人',
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_by VARCHAR(64) NULL COMMENT '更新人',
    updated_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    UNIQUE KEY uk_approval_cp_code (approval_id, cp_code),
    INDEX idx_cp_quota_id (quota_id),
    INDEX idx_cp_status (cp_status),
    CONSTRAINT fk_approval_cp_approval FOREIGN KEY (approval_id) REFERENCES t_credit_approval (approval_id),
    CONSTRAINT fk_approval_cp_quota FOREIGN KEY (quota_id) REFERENCES t_credit_quota (quota_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='授信批复前置条件表';

-- 3. 授信批复交叉管控/混用规则表
CREATE TABLE IF NOT EXISTS t_credit_approval_cross_rule (
    rule_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '交叉规则ID',
    approval_id BIGINT NOT NULL COMMENT '授信批复ID',
    rule_code VARCHAR(64) NOT NULL COMMENT '规则编码',
    rule_type VARCHAR(32) NOT NULL COMMENT '规则类型(SHARED_CAP/MUTUAL_EXCLUDE/RATIO_CAP/SUB_LIMIT_SUM/DIRECTIONAL_BORROW)',
    primary_quota_id BIGINT NULL COMMENT '主额度节点ID(对齐t_credit_quota.quota_id)',
    secondary_quota_id BIGINT NULL COMMENT '关联额度节点ID(对齐t_credit_quota.quota_id)',
    cap_amount DECIMAL(20,2) NULL COMMENT '联合上限金额(元)',
    cap_ratio DECIMAL(8,6) NULL COMMENT '比例上限(0-1)',
    rule_expr_json TEXT NULL COMMENT '规则参数明细(TEXT兼容MySQL5.7/8.0)',
    rule_status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态(ACTIVE/INACTIVE)',
    remark VARCHAR(500) NULL COMMENT '备注',
    created_by VARCHAR(64) NULL COMMENT '创建人',
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_by VARCHAR(64) NULL COMMENT '更新人',
    updated_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    UNIQUE KEY uk_approval_cross_rule (approval_id, rule_code),
    INDEX idx_cross_primary_quota (primary_quota_id),
    INDEX idx_cross_secondary_quota (secondary_quota_id),
    CONSTRAINT fk_cross_rule_approval FOREIGN KEY (approval_id) REFERENCES t_credit_approval (approval_id),
    CONSTRAINT fk_cross_rule_primary_quota FOREIGN KEY (primary_quota_id) REFERENCES t_credit_quota (quota_id),
    CONSTRAINT fk_cross_rule_secondary_quota FOREIGN KEY (secondary_quota_id) REFERENCES t_credit_quota (quota_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='授信批复交叉管控规则表';

-- 4. 逐笔授信占用台账表（含原币、续借链路及未来组合限额扩展字段）
CREATE TABLE IF NOT EXISTS t_credit_occupancy (
    occupancy_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '占用记录ID',
    occupancy_no VARCHAR(64) NOT NULL COMMENT '占用流水号',
    quota_id BIGINT NOT NULL COMMENT '额度节点ID(对齐t_credit_quota.quota_id)',
    approval_id BIGINT NULL COMMENT '授信批复ID',
    customer_id VARCHAR(64) NOT NULL COMMENT '客户ID',
    business_system VARCHAR(64) NOT NULL COMMENT '来源业务系统编码',
    business_ref_no VARCHAR(100) NOT NULL COMMENT '业务参考号(合同/借据/申请单号)',
    product_code VARCHAR(50) NULL COMMENT '业务产品编码',
    occupancy_status VARCHAR(32) NOT NULL COMMENT '占用状态(PRE_OCCUPIED/CONFIRMED/PARTIAL_RELEASED/RELEASED/EXPIRED/CANCELLED)',
    revolving_type VARCHAR(32) NOT NULL DEFAULT 'REVOLVING' COMMENT '循环类型(REVOLVING/NON_REVOLVING)',
    orig_currency VARCHAR(10) NOT NULL DEFAULT 'CNY' COMMENT '原币币种',
    orig_amt DECIMAL(20,2) NOT NULL COMMENT '原币金额(元)',
    fx_rate DECIMAL(18,6) NOT NULL DEFAULT 1.000000 COMMENT '折人民币汇率',
    cny_nominal_amt DECIMAL(20,2) NOT NULL COMMENT '折人民币名义金额(元)',
    mitigant_deducted_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '已扣减缓释金额(元)',
    ccf_rate DECIMAL(8,6) NOT NULL DEFAULT 1.000000 COMMENT '适用CCF(0-1)',
    exposure_amt DECIMAL(20,2) NOT NULL COMMENT '敞口占用金额(元)',
    released_nominal_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '累计已释放名义金额(元)',
    released_exposure_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '累计已释放敞口金额(元)',
    value_date DATE NULL COMMENT '起息/生效日',
    maturity_date DATE NULL COMMENT '业务到期日',
    pre_occupy_expire_at DATETIME NULL COMMENT '预占超时失效时间',
    renewal_from_id BIGINT NULL COMMENT '借新还旧/展期来源占用ID',
    renewal_to_id BIGINT NULL COMMENT '借新还旧/展期去向占用ID',
    country_code VARCHAR(16) NULL COMMENT '国别代码(ISO-3166，组合限额扩展)',
    industry_code VARCHAR(32) NULL COMMENT '行业代码(组合限额扩展)',
    is_related_party TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否关联方交易(1是/0否，组合限额扩展)',
    dimension_tags_json TEXT NULL COMMENT '未来组合限额扩展维度标签(TEXT兼容MySQL5.7/8.0)',
    last_event_version BIGINT NOT NULL DEFAULT 0 COMMENT '最新入站事件版本号',
    version INT NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    created_by VARCHAR(64) NULL COMMENT '创建人',
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_by VARCHAR(64) NULL COMMENT '更新人',
    updated_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    UNIQUE KEY uk_occupancy_no (occupancy_no),
    UNIQUE KEY uk_occ_biz_ref (business_system, business_ref_no),
    INDEX idx_occ_quota_status (quota_id, occupancy_status),
    INDEX idx_occ_customer (customer_id),
    INDEX idx_occ_pre_expire (occupancy_status, pre_occupy_expire_at),
    INDEX idx_occ_renewal_from (renewal_from_id),
    INDEX idx_occ_renewal_to (renewal_to_id),
    INDEX idx_occ_country_industry (country_code, industry_code),
    CONSTRAINT fk_occupancy_quota FOREIGN KEY (quota_id) REFERENCES t_credit_quota (quota_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='逐笔授信占用台账表';

-- 5. 额度节点锁表
CREATE TABLE IF NOT EXISTS t_credit_node_lock (
    lock_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '节点锁ID',
    quota_id BIGINT NOT NULL COMMENT '额度节点ID(对齐t_credit_quota.quota_id)',
    lock_source VARCHAR(32) NOT NULL COMMENT '锁源(FX_REVAL_BREACH/COLLATERAL_BREACH/EWS_HARD/MANUAL_RISK/JUDICIAL/APPROVAL_CANCEL/LIMIT_REDUCTION_LOCK)',
    lock_scope VARCHAR(32) NOT NULL DEFAULT 'NEW_OCCUPY' COMMENT '锁定范围(NEW_OCCUPY/PRE_TO_CONFIRM/ALL_OUTFLOW)',
    lock_status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态(ACTIVE/RELEASED)',
    source_ref_no VARCHAR(100) NULL COMMENT '触发源业务/事件参考号',
    lock_reason VARCHAR(500) NOT NULL COMMENT '锁定原因',
    locked_by VARCHAR(64) NULL COMMENT '加锁人/系统',
    locked_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '加锁时间',
    unlocked_by VARCHAR(64) NULL COMMENT '解锁人/系统',
    unlocked_time TIMESTAMP NULL COMMENT '解锁时间',
    unlock_reason VARCHAR(500) NULL COMMENT '解锁原因',
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    INDEX idx_node_lock_quota_status (quota_id, lock_status),
    INDEX idx_node_lock_source (lock_source, lock_status),
    INDEX idx_node_lock_ref (source_ref_no),
    CONSTRAINT fk_node_lock_quota FOREIGN KEY (quota_id) REFERENCES t_credit_quota (quota_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='额度节点锁表';

-- 6. 缓释品台账表
CREATE TABLE IF NOT EXISTS t_mitigant_ledger (
    mitigant_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '缓释品ID',
    mitigant_no VARCHAR(64) NOT NULL COMMENT '缓释品编号',
    customer_id VARCHAR(64) NOT NULL COMMENT '客户ID',
    quota_id BIGINT NULL COMMENT '绑定额度节点ID(对齐t_credit_quota.quota_id，池化时可为空)',
    mitigant_type VARCHAR(32) NOT NULL COMMENT '缓释类型(CASH_MARGIN/DEPOSIT_PLEDGE/BANK_GUARANTEE/GOV_BOND/COLLATERAL/OTHER)',
    pool_mode VARCHAR(32) NOT NULL DEFAULT 'DEAL_SPECIFIC' COMMENT '模式(DEAL_SPECIFIC/POOL_ALLOCATED)',
    orig_currency VARCHAR(10) NOT NULL DEFAULT 'CNY' COMMENT '原币币种',
    orig_face_amt DECIMAL(20,2) NOT NULL COMMENT '原币面值(元)',
    haircut_rate DECIMAL(8,6) NOT NULL DEFAULT 0.000000 COMMENT '折扣率(0-1)',
    fx_rate DECIMAL(18,6) NOT NULL DEFAULT 1.000000 COMMENT '折人民币汇率',
    net_cny_amt DECIMAL(20,2) NOT NULL COMMENT '折人民币净值(元)',
    allocated_cny_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '已分配金额(元)',
    available_cny_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '可分配余额(元)',
    maturity_date DATE NULL COMMENT '到期日',
    valuation_date DATE NULL COMMENT '估值日期',
    mitigant_status VARCHAR(20) NOT NULL DEFAULT 'VALID' COMMENT '状态(VALID/FROZEN/EXPIRED/RELEASED)',
    external_ref_no VARCHAR(100) NULL COMMENT '外部押品/保证金账户参考号',
    remark VARCHAR(500) NULL COMMENT '备注',
    version INT NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    created_by VARCHAR(64) NULL COMMENT '创建人',
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_by VARCHAR(64) NULL COMMENT '更新人',
    updated_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    UNIQUE KEY uk_mitigant_no (mitigant_no),
    INDEX idx_mitigant_customer (customer_id),
    INDEX idx_mitigant_quota (quota_id),
    INDEX idx_mitigant_status (mitigant_status),
    CONSTRAINT fk_mitigant_quota FOREIGN KEY (quota_id) REFERENCES t_credit_quota (quota_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='缓释品台账表';

-- 7. 缓释品分配明细表
CREATE TABLE IF NOT EXISTS t_mitigant_allocation (
    allocation_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '分配记录ID',
    mitigant_id BIGINT NOT NULL COMMENT '缓释品ID',
    quota_id BIGINT NOT NULL COMMENT '目标额度节点ID(对齐t_credit_quota.quota_id)',
    occupancy_id BIGINT NULL COMMENT '关联逐笔占用ID',
    allocated_cny_amt DECIMAL(20,2) NOT NULL COMMENT '分配金额折人民币(元)',
    released_cny_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '已释放金额折人民币(元)',
    allocation_status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态(ACTIVE/RELEASED)',
    effective_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '生效时间',
    released_time TIMESTAMP NULL COMMENT '释放时间',
    remark VARCHAR(500) NULL COMMENT '备注',
    created_by VARCHAR(64) NULL COMMENT '创建人',
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_by VARCHAR(64) NULL COMMENT '更新人',
    updated_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    INDEX idx_alloc_mitigant (mitigant_id, allocation_status),
    INDEX idx_alloc_quota (quota_id, allocation_status),
    INDEX idx_alloc_occupancy (occupancy_id),
    CONSTRAINT fk_alloc_mitigant FOREIGN KEY (mitigant_id) REFERENCES t_mitigant_ledger (mitigant_id),
    CONSTRAINT fk_alloc_quota FOREIGN KEY (quota_id) REFERENCES t_credit_quota (quota_id),
    CONSTRAINT fk_alloc_occupancy FOREIGN KEY (occupancy_id) REFERENCES t_credit_occupancy (occupancy_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='缓释品分配明细表';

-- 8. 严格只追加不可变账本流水表（与可被 Demo 删改的 t_quota_usage_detail 隔离）
CREATE TABLE IF NOT EXISTS t_credit_ledger_txn (
    txn_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '账本流水ID',
    txn_no VARCHAR(64) NOT NULL COMMENT '全局唯一流水号',
    quota_id BIGINT NOT NULL COMMENT '额度节点ID(对齐t_credit_quota.quota_id)',
    occupancy_id BIGINT NULL COMMENT '关联逐笔占用ID',
    customer_id VARCHAR(64) NOT NULL COMMENT '客户ID',
    source_system VARCHAR(64) NOT NULL COMMENT '来源业务系统编码',
    idempotency_key VARCHAR(128) NOT NULL COMMENT '幂等键',
    business_ref_no VARCHAR(100) NULL COMMENT '业务参考号',
    txn_type VARCHAR(32) NOT NULL COMMENT '流水类型(PRE_OCCUPY/CONFIRM/RELEASE/REPAY/EXPIRE_RELEASE/FX_REVAL/MITIGANT_ALLOC/MITIGANT_RELEASE/LIMIT_ADJUST/LOCK/UNLOCK)',
    orig_currency VARCHAR(10) NOT NULL DEFAULT 'CNY' COMMENT '原币币种',
    delta_nominal DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '名义占用变化量(元，增为正减为负)',
    delta_mitigant DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '缓释扣减变化量(元，增为正减为负)',
    delta_exposure DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '敞口占用变化量(元，增为正减为负)',
    old_fx_rate DECIMAL(18,6) NULL COMMENT '重估前汇率',
    new_fx_rate DECIMAL(18,6) NULL COMMENT '重估后汇率',
    before_snapshot_json TEXT NULL COMMENT '变更前四元账本快照(TEXT兼容MySQL5.7/8.0)',
    after_snapshot_json TEXT NULL COMMENT '变更后四元账本快照(TEXT兼容MySQL5.7/8.0)',
    event_version BIGINT NOT NULL DEFAULT 0 COMMENT '入站事件版本号',
    operator VARCHAR(64) NULL COMMENT '操作人/系统',
    remark VARCHAR(500) NULL COMMENT '备注',
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '记账时间(只追加不可修改)',
    UNIQUE KEY uk_ledger_txn_no (txn_no),
    UNIQUE KEY uk_ledger_idem (source_system, idempotency_key),
    INDEX idx_ledger_quota_time (quota_id, created_time),
    INDEX idx_ledger_occupancy (occupancy_id),
    INDEX idx_ledger_biz_ref (business_ref_no, txn_type),
    INDEX idx_ledger_customer_time (customer_id, created_time),
    CONSTRAINT fk_ledger_quota FOREIGN KEY (quota_id) REFERENCES t_credit_quota (quota_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='严格只追加不可变额度账本流水表';

-- 9. 当日固定牌价表
CREATE TABLE IF NOT EXISTS t_fx_rate (
    rate_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '汇率ID',
    currency VARCHAR(10) NOT NULL COMMENT '外币币种(ISO-4217)',
    target_currency VARCHAR(10) NOT NULL DEFAULT 'CNY' COMMENT '目标币种(固定CNY)',
    rate_date DATE NOT NULL COMMENT '牌价日期',
    fx_rate DECIMAL(18,6) NOT NULL COMMENT '折人民币牌价(1外币=fx_rate元)',
    rate_source VARCHAR(64) NOT NULL DEFAULT 'MANUAL' COMMENT '牌价来源(CFETS/PBOC/MANUAL等)',
    created_by VARCHAR(64) NULL COMMENT '创建人',
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_by VARCHAR(64) NULL COMMENT '更新人',
    updated_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    UNIQUE KEY uk_fx_currency_date (currency, rate_date),
    INDEX idx_fx_rate_date (rate_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='当日固定外汇牌价表';

-- 10. 入站集成消息幂等日志表
CREATE TABLE IF NOT EXISTS t_integration_message_log (
    msg_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '消息日志ID',
    source_system VARCHAR(64) NOT NULL COMMENT '来源系统编码',
    event_id VARCHAR(128) NOT NULL COMMENT '外部事件ID',
    event_type VARCHAR(64) NOT NULL COMMENT '事件类型',
    sync_version BIGINT NOT NULL DEFAULT 0 COMMENT '事件同步版本号',
    business_ref_no VARCHAR(100) NULL COMMENT '业务参考号',
    request_digest VARCHAR(128) NULL COMMENT '请求摘要(SHA-256)',
    payload_json TEXT NULL COMMENT '原始报文载荷(TEXT兼容MySQL5.7/8.0)',
    process_status VARCHAR(20) NOT NULL DEFAULT 'RECEIVED' COMMENT '处理状态(RECEIVED/PROCESSED/IGNORED_STALE/FAILED)',
    error_message VARCHAR(1000) NULL COMMENT '失败原因',
    response_json TEXT NULL COMMENT '幂等重放响应体(TEXT兼容MySQL5.7/8.0)',
    received_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '接收时间',
    processed_time TIMESTAMP NULL COMMENT '处理完成时间',
    UNIQUE KEY uk_msg_source_event (source_system, event_id),
    INDEX idx_msg_biz_ref (business_ref_no),
    INDEX idx_msg_status_time (process_status, received_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='入站集成消息幂等日志表';

-- 11. 借新还旧 / 展期映射表
CREATE TABLE IF NOT EXISTS t_credit_renewal_mapping (
    mapping_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '映射ID',
    old_occupancy_id BIGINT NOT NULL COMMENT '原占用记录ID',
    new_occupancy_id BIGINT NOT NULL COMMENT '新占用记录ID',
    quota_id BIGINT NOT NULL COMMENT '额度节点ID(对齐t_credit_quota.quota_id)',
    renewal_type VARCHAR(32) NOT NULL DEFAULT 'REFINANCE' COMMENT '续借类型(REFINANCE/EXTENSION/RESTRUCTURE)',
    carried_nominal_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '承接名义金额(元)',
    carried_exposure_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '承接敞口金额(元)',
    mapping_status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态(ACTIVE/REVERSED)',
    effective_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '生效时间',
    remark VARCHAR(500) NULL COMMENT '备注',
    created_by VARCHAR(64) NULL COMMENT '创建人',
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    UNIQUE KEY uk_renewal_pair (old_occupancy_id, new_occupancy_id),
    INDEX idx_renewal_quota (quota_id),
    INDEX idx_renewal_new_occ (new_occupancy_id),
    CONSTRAINT fk_renewal_old_occ FOREIGN KEY (old_occupancy_id) REFERENCES t_credit_occupancy (occupancy_id),
    CONSTRAINT fk_renewal_new_occ FOREIGN KEY (new_occupancy_id) REFERENCES t_credit_occupancy (occupancy_id),
    CONSTRAINT fk_renewal_quota FOREIGN KEY (quota_id) REFERENCES t_credit_quota (quota_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='借新还旧与展期映射表';

-- 12. 预检试算快照表
CREATE TABLE IF NOT EXISTS t_precheck_snapshot (
    snapshot_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '快照ID',
    snapshot_no VARCHAR(64) NOT NULL COMMENT '快照编号',
    customer_id VARCHAR(64) NOT NULL COMMENT '客户ID',
    quota_id BIGINT NULL COMMENT '目标额度节点ID(对齐t_credit_quota.quota_id)',
    product_code VARCHAR(50) NULL COMMENT '业务产品编码',
    orig_currency VARCHAR(10) NOT NULL DEFAULT 'CNY' COMMENT '原币币种',
    orig_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '试算原币金额(元)',
    fx_rate DECIMAL(18,6) NOT NULL DEFAULT 1.000000 COMMENT '试算汇率',
    cny_nominal_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '试算折人民币名义金额(元)',
    cny_exposure_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '试算折人民币敞口金额(元)',
    check_decision VARCHAR(20) NOT NULL COMMENT '预检结论(PASS/WARN/REJECT)',
    request_json TEXT NULL COMMENT '预检入参快照(TEXT兼容MySQL5.7/8.0)',
    result_json TEXT NULL COMMENT '预检结果与规则命中快照(TEXT兼容MySQL5.7/8.0)',
    expires_at DATETIME NULL COMMENT '快照过期时间',
    created_by VARCHAR(64) NULL COMMENT '试算人',
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    UNIQUE KEY uk_precheck_snapshot_no (snapshot_no),
    INDEX idx_precheck_customer_time (customer_id, created_time),
    INDEX idx_precheck_quota (quota_id),
    CONSTRAINT fk_precheck_quota FOREIGN KEY (quota_id) REFERENCES t_credit_quota (quota_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='预检试算快照表';
