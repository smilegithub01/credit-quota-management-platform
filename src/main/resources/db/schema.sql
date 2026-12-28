-- 统一授信系统数据库表设计 (MySQL)

-- 创建数据库
CREATE DATABASE IF NOT EXISTS credit_quota_db CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE credit_quota_db;

-- 1. 客户信息表
CREATE TABLE t_customer_info (
    customer_id VARCHAR(64) NOT NULL COMMENT '客户ID',
    customer_name VARCHAR(200) NOT NULL COMMENT '客户名称',
    customer_type ENUM('ENTERPRISE', 'INDIVIDUAL', 'FINANCIAL', 'GOVERNMENT') NOT NULL COMMENT '客户类型',
    customer_level VARCHAR(20) DEFAULT 'A' COMMENT '客户等级',
    business_license_no VARCHAR(30) COMMENT '营业执照号',
    organization_code VARCHAR(20) COMMENT '组织机构代码',
    tax_register_no VARCHAR(30) COMMENT '税务登记号',
    registered_capital DECIMAL(18,2) COMMENT '注册资本',
    registered_date DATE COMMENT '注册日期',
    legal_representative VARCHAR(100) COMMENT '法定代表人',
    business_scope TEXT COMMENT '经营范围',
    industry_type VARCHAR(50) COMMENT '所属行业',
    province VARCHAR(50) COMMENT '所在省份',
    city VARCHAR(50) COMMENT '所在城市',
    address VARCHAR(500) COMMENT '详细地址',
    phone VARCHAR(50) COMMENT '联系电话',
    status ENUM('NORMAL', 'FROZEN', 'CANCELLED') DEFAULT 'NORMAL' COMMENT '客户状态',
    created_by VARCHAR(64) COMMENT '创建人',
    created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_by VARCHAR(64) COMMENT '更新人',
    updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (customer_id),
    INDEX idx_customer_name (customer_name),
    INDEX idx_customer_type (customer_type),
    INDEX idx_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='客户信息表';

-- 2. 集团客户关系表
CREATE TABLE t_group_relationship (
    id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键ID',
    parent_customer_id VARCHAR(64) NOT NULL COMMENT '父客户ID',
    child_customer_id VARCHAR(64) NOT NULL COMMENT '子客户ID',
    relationship_type ENUM('CONTROL', 'INFLUENCE', 'AFFILIATE') NOT NULL COMMENT '关系类型',
    control_ratio DECIMAL(5,2) COMMENT '控制比例(%)',
    relationship_desc VARCHAR(500) COMMENT '关系描述',
    effective_date DATE NOT NULL COMMENT '生效日期',
    expire_date DATE COMMENT '失效日期',
    status ENUM('ACTIVE', 'INACTIVE') DEFAULT 'ACTIVE' COMMENT '关系状态',
    created_by VARCHAR(64) COMMENT '创建人',
    created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_by VARCHAR(64) COMMENT '更新人',
    updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    UNIQUE KEY uk_parent_child (parent_customer_id, child_customer_id),
    INDEX idx_parent_customer (parent_customer_id),
    INDEX idx_child_customer (child_customer_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='集团客户关系表';

-- 3. 客户关联方表
CREATE TABLE t_customer_affiliate (
    id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键ID',
    customer_id VARCHAR(64) NOT NULL COMMENT '客户ID',
    affiliate_type ENUM('SHAREHOLDER', 'CONTROLLER', 'GUARANTOR', 'RELATED_PERSON') NOT NULL COMMENT '关联方类型',
    affiliate_id VARCHAR(64) COMMENT '关联方客户ID',
    affiliate_name VARCHAR(200) NOT NULL COMMENT '关联方名称',
    affiliate_identity VARCHAR(100) COMMENT '关联方身份(如股东、担保人等)',
    relationship_desc VARCHAR(500) COMMENT '关系描述',
    relationship_ratio DECIMAL(5,2) COMMENT '关联比例(%)',
    status ENUM('ACTIVE', 'INACTIVE') DEFAULT 'ACTIVE' COMMENT '状态',
    created_by VARCHAR(64) COMMENT '创建人',
    created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_by VARCHAR(64) COMMENT '更新人',
    updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    INDEX idx_customer_id (customer_id),
    INDEX idx_affiliate_id (affiliate_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='客户关联方表';

-- 4. 授信申请表
CREATE TABLE t_credit_application (
    application_id VARCHAR(64) NOT NULL COMMENT '申请ID',
    customer_id VARCHAR(64) NOT NULL COMMENT '客户ID',
    application_type ENUM('NEW', 'RENEWAL', 'ADJUSTMENT') NOT NULL COMMENT '申请类型',
    application_amount DECIMAL(18,2) NOT NULL COMMENT '申请金额',
    currency VARCHAR(10) DEFAULT 'CNY' COMMENT '币种',
    application_purpose VARCHAR(500) COMMENT '申请用途',
    guarantee_method VARCHAR(100) COMMENT '担保方式',
    term_months INT COMMENT '期限(月)',
    application_date DATE NOT NULL COMMENT '申请日期',
    applicant VARCHAR(100) COMMENT '申请人',
    department VARCHAR(100) COMMENT '申请部门',
    status ENUM('DRAFT', 'SUBMITTED', 'IN_REVIEW', 'APPROVED', 'REJECTED', 'CANCELLED') DEFAULT 'SUBMITTED' COMMENT '申请状态',
    current_approver VARCHAR(64) COMMENT '当前审批人',
    current_approve_node VARCHAR(100) COMMENT '当前审批节点',
    approve_result ENUM('PENDING', 'APPROVED', 'REJECTED') DEFAULT 'PENDING' COMMENT '审批结果',
    approve_advice TEXT COMMENT '审批意见',
    approve_date TIMESTAMP NULL COMMENT '审批完成日期',
    created_by VARCHAR(64) COMMENT '创建人',
    created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_by VARCHAR(64) COMMENT '更新人',
    updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (application_id),
    INDEX idx_customer_id (customer_id),
    INDEX idx_status (status),
    INDEX idx_application_date (application_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='授信申请表';

-- 5. 授信额度表
CREATE TABLE t_credit_quota (
    quota_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '额度ID',
    customer_id VARCHAR(64) NOT NULL COMMENT '客户ID',
    quota_type VARCHAR(50) NOT NULL COMMENT '额度类型',
    quota_subtype VARCHAR(50) COMMENT '额度子类型',
    total_quota DECIMAL(18,2) NOT NULL COMMENT '总额度',
    used_quota DECIMAL(18,2) DEFAULT 0.00 COMMENT '已用额度',
    available_quota DECIMAL(18,2) GENERATED ALWAYS AS (total_quota - used_quota) STORED COMMENT '可用额度',
    frozen_quota DECIMAL(18,2) DEFAULT 0.00 COMMENT '冻结额度',
    currency VARCHAR(10) DEFAULT 'CNY' COMMENT '币种',
    quota_level ENUM('GROUP', 'CUSTOMER', 'PRODUCT') DEFAULT 'CUSTOMER' COMMENT '额度层级',
    parent_quota_id BIGINT COMMENT '父额度ID(用于集团额度分解)',
    effective_date DATE NOT NULL COMMENT '生效日期',
    expire_date DATE NOT NULL COMMENT '到期日期',
    quota_status ENUM('ACTIVE', 'INACTIVE', 'FROZEN', 'EXPIRED') DEFAULT 'ACTIVE' COMMENT '额度状态',
    data_realm VARCHAR(16) NOT NULL DEFAULT 'STORY' COMMENT '数据域(STORY:正式基准故事线/SIM:演练与演示数据)',
    guarantee_info TEXT COMMENT '担保信息',
    risk_control_measures TEXT COMMENT '风险控制措施',
    quota_manager VARCHAR(64) COMMENT '额度管理员',
    created_by VARCHAR(64) COMMENT '创建人',
    created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_by VARCHAR(64) COMMENT '更新人',
    updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    -- Batch 1 / PR-1A 扩展字段：批复/节点标识
    approval_id BIGINT NULL COMMENT '授信批复ID',
    approval_no VARCHAR(64) NULL COMMENT '授信批复编号',
    node_code VARCHAR(64) NULL COMMENT '额度节点编码(可空，非空时全局唯一)',
    product_code VARCHAR(50) NULL COMMENT '业务产品编码',
    risk_category VARCHAR(32) NULL COMMENT '风险分类(GENERAL/LOW_RISK/SPECIAL等)',
    revolving_type VARCHAR(32) NOT NULL DEFAULT 'REVOLVING' COMMENT '循环类型(REVOLVING/NON_REVOLVING)',
    mitigant_mode VARCHAR(32) NOT NULL DEFAULT 'NONE' COMMENT '缓释模式(NONE/DEAL_SPECIFIC/POOL_ALLOCATED)',
    -- 限额比例
    exposure_limit_amt DECIMAL(20,2) NULL COMMENT '敞口限额(元)',
    low_risk_limit_amt DECIMAL(20,2) NULL COMMENT '低风险限额(元)',
    ccf_rate DECIMAL(8,6) NOT NULL DEFAULT 1.000000 COMMENT '信用转换系数CCF(0-1)',
    min_margin_ratio DECIMAL(8,6) NOT NULL DEFAULT 0.000000 COMMENT '最低保证金比例(0-1)',
    margin_check_scope VARCHAR(32) NOT NULL DEFAULT 'SINGLE' COMMENT '保证金校验口径(SINGLE/POOL)',
    -- 三时间轴
    single_biz_max_maturity DATE NULL COMMENT '单笔业务最晚到期日',
    max_tenor_days INT NULL COMMENT '单笔业务最长周期(天)',
    quota_clean_up_date DATE NULL COMMENT '额度清理截止日',
    -- 四元账本列（元，DECIMAL(20,2)）
    pre_occupied_nominal DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '预占名义金额(元)',
    confirmed_nominal DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '实占名义金额(元)',
    nominal_occupied DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '名义总占用(元)',
    mitigant_deducted DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '已扣减缓释金额(元)',
    excess_mitigant_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '超额缓释金额(元)',
    pre_occupied_exposure DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '预占敞口金额(元)',
    confirmed_exposure DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '实占敞口金额(元)',
    exposure_occupied DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '敞口总占用(元)',
    over_limit_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '敞口超限金额(元)',
    nominal_over_limit_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '名义超限金额(元)',
    available_exposure DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '可用敞口额度(元)',
    cumulative_drawn_nominal DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '累计提用名义金额(元，NON_REVOLVING还款不恢复)',
    cumulative_drawn_exposure DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '累计提用敞口金额(元，NON_REVOLVING还款不恢复)',
    pool_mitigant_net_cny DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '池缓释净值折人民币(元)',
    -- Stage B2-1 / V007: 临时额度
    temp_limit_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '临时额度金额(元)',
    temp_expire_date DATE NULL COMMENT '临时额度到期日',
    temp_status VARCHAR(16) NOT NULL DEFAULT 'NONE' COMMENT '临时额度状态(NONE/ACTIVE/EXPIRED/CANCELLED)',
    -- 并发/版本
    last_event_version BIGINT NOT NULL DEFAULT 0 COMMENT '最新入站事件版本号',
    version INT NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    INDEX idx_customer_id (customer_id),
    INDEX idx_quota_type (quota_type),
    INDEX idx_quota_status (quota_status),
    INDEX idx_expire_date (expire_date),
    UNIQUE KEY uk_customer_quota_type (customer_id, quota_type),
    UNIQUE KEY uk_quota_node_code (node_code),
    INDEX idx_quota_approval_id (approval_id),
    INDEX idx_quota_approval_no (approval_no),
    INDEX idx_quota_product_code (product_code),
    INDEX idx_quota_data_realm (data_realm),
    INDEX idx_quota_customer_realm (customer_id, data_realm),
    INDEX idx_quota_temp_expire (temp_status, temp_expire_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='授信额度表';

-- 6. 用信申请表
CREATE TABLE t_usage_application (
    usage_id VARCHAR(64) NOT NULL COMMENT '用信申请ID',
    application_id VARCHAR(64) COMMENT '授信申请ID',
    customer_id VARCHAR(64) NOT NULL COMMENT '客户ID',
    quota_id BIGINT NOT NULL COMMENT '额度ID',
    product_type VARCHAR(50) NOT NULL COMMENT '产品类型',
    usage_amount DECIMAL(18,2) NOT NULL COMMENT '用信金额',
    currency VARCHAR(10) DEFAULT 'CNY' COMMENT '币种',
    usage_term INT COMMENT '用信期限(天)',
    interest_rate DECIMAL(8,4) COMMENT '利率(%)',
    repayment_method VARCHAR(50) COMMENT '还款方式',
    guarantee_method VARCHAR(100) COMMENT '担保方式',
    fund_usage VARCHAR(500) COMMENT '资金用途',
    application_date DATE NOT NULL COMMENT '申请日期',
    status ENUM('DRAFT', 'SUBMITTED', 'IN_REVIEW', 'APPROVED', 'REJECTED', 'CANCELLED', 'EXECUTED') DEFAULT 'SUBMITTED' COMMENT '状态',
    contract_no VARCHAR(100) COMMENT '合同编号',
    loan_note_no VARCHAR(100) COMMENT '借据编号',
    disbursement_date DATE COMMENT '放款日期',
    maturity_date DATE COMMENT '到期日期',
    created_by VARCHAR(64) COMMENT '创建人',
    created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_by VARCHAR(64) COMMENT '更新人',
    updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (usage_id),
    INDEX idx_customer_id (customer_id),
    INDEX idx_quota_id (quota_id),
    INDEX idx_product_type (product_type),
    INDEX idx_status (status),
    INDEX idx_disbursement_date (disbursement_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用信申请表';

-- 7. 额度使用明细表
CREATE TABLE t_quota_usage_detail (
    detail_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '明细ID',
    quota_id BIGINT NOT NULL COMMENT '额度ID',
    customer_id VARCHAR(64) NOT NULL COMMENT '客户ID',
    usage_id VARCHAR(64) COMMENT '用信申请ID',
    transaction_type VARCHAR(32) NOT NULL COMMENT '交易类型(OCCUPY/RELEASE/PRE_OCCUPY/CANCEL_PRE_OCCUPY/FREEZE/UNFREEZE/ADJUST...)',
    transaction_amount DECIMAL(18,2) NOT NULL COMMENT '交易金额',
    before_balance DECIMAL(18,2) NOT NULL COMMENT '交易前余额',
    after_balance DECIMAL(18,2) NOT NULL COMMENT '交易后余额',
    business_type VARCHAR(50) COMMENT '业务类型',
    business_system VARCHAR(64) COMMENT '来源业务系统编码',
    business_ref_no VARCHAR(100) COMMENT '业务参考号',
    operator VARCHAR(64) COMMENT '操作员',
    transaction_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '交易时间',
    remark TEXT COMMENT '备注',
    created_by VARCHAR(64) COMMENT '创建人',
    created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_by VARCHAR(64) COMMENT '更新人',
    updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    INDEX idx_quota_id (quota_id),
    INDEX idx_customer_id (customer_id),
    INDEX idx_usage_id (usage_id),
    INDEX idx_transaction_time (transaction_time),
    INDEX idx_transaction_type (transaction_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='额度使用明细表';

-- 8. 风险监控指标表
CREATE TABLE t_risk_monitoring_index (
    index_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '指标ID',
    customer_id VARCHAR(64) NOT NULL COMMENT '客户ID',
    index_type VARCHAR(50) NOT NULL COMMENT '指标类型',
    index_code VARCHAR(50) NOT NULL COMMENT '指标代码',
    index_name VARCHAR(200) NOT NULL COMMENT '指标名称',
    index_value DECIMAL(18,4) COMMENT '指标值',
    index_unit VARCHAR(20) COMMENT '指标单位',
    threshold_value DECIMAL(18,4) COMMENT '阈值',
    compare_op VARCHAR(8) NOT NULL DEFAULT 'GT' COMMENT '触发超限/预警的比较方向(GT:指标值>阈值, LT:指标值<阈值)',
    risk_level ENUM('LOW', 'MEDIUM', 'HIGH', 'CRITICAL') COMMENT '风险等级',
    calc_date DATE NOT NULL COMMENT '计算日期',
    calc_method VARCHAR(200) COMMENT '计算方法',
    data_source VARCHAR(100) COMMENT '数据来源',
    created_by VARCHAR(64) COMMENT '创建人',
    created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    INDEX idx_customer_id (customer_id),
    INDEX idx_index_code (index_code),
    INDEX idx_calc_date (calc_date),
    INDEX idx_risk_level (risk_level)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='风险监控指标表';

-- 9. 风险预警表
CREATE TABLE t_risk_warning (
    warning_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '预警ID',
    customer_id VARCHAR(64) NOT NULL COMMENT '客户ID',
    warning_type VARCHAR(50) NOT NULL COMMENT '预警类型',
    warning_code VARCHAR(50) NOT NULL COMMENT '预警代码',
    warning_title VARCHAR(200) NOT NULL COMMENT '预警标题',
    warning_content TEXT NOT NULL COMMENT '预警内容',
    risk_level ENUM('LOW', 'MEDIUM', 'HIGH', 'CRITICAL') NOT NULL COMMENT '风险等级',
    warning_status ENUM('UNHANDLED', 'HANDLING', 'HANDLED', 'IGNORED') DEFAULT 'UNHANDLED' COMMENT '预警状态',
    handler VARCHAR(64) COMMENT '处理人',
    handle_time TIMESTAMP NULL COMMENT '处理时间',
    handle_result TEXT COMMENT '处理结果',
    warning_date TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '预警日期',
    resolve_date TIMESTAMP NULL COMMENT '解除日期',
    created_by VARCHAR(64) COMMENT '创建人',
    created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_by VARCHAR(64) COMMENT '更新人',
    updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    INDEX idx_customer_id (customer_id),
    INDEX idx_warning_type (warning_type),
    INDEX idx_risk_level (risk_level),
    INDEX idx_warning_status (warning_status),
    INDEX idx_warning_date (warning_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='风险预警表';

-- 10. 审批流程表
CREATE TABLE t_approval_process (
    process_id VARCHAR(64) NOT NULL COMMENT '流程ID',
    business_type VARCHAR(50) NOT NULL COMMENT '业务类型',
    business_id VARCHAR(64) NOT NULL COMMENT '业务ID',
    process_definition_id VARCHAR(100) NOT NULL COMMENT '流程定义ID',
    process_name VARCHAR(200) NOT NULL COMMENT '流程名称',
    current_node VARCHAR(100) COMMENT '当前节点',
    current_assignee VARCHAR(64) COMMENT '当前处理人',
    process_status ENUM('RUNNING', 'COMPLETED', 'TERMINATED') DEFAULT 'RUNNING' COMMENT '流程状态',
    priority ENUM('LOW', 'NORMAL', 'HIGH', 'URGENT') DEFAULT 'NORMAL' COMMENT '优先级',
    start_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '开始时间',
    end_time TIMESTAMP NULL COMMENT '结束时间',
    created_by VARCHAR(64) COMMENT '发起人',
    created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '发起时间',
    updated_by VARCHAR(64) COMMENT '更新人',
    updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (process_id),
    INDEX idx_business_id (business_id),
    INDEX idx_process_status (process_status),
    INDEX idx_current_assignee (current_assignee)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='审批流程表';

-- 11. 审批节点表
CREATE TABLE t_approval_node (
    node_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '节点ID',
    process_id VARCHAR(64) NOT NULL COMMENT '流程ID',
    node_name VARCHAR(100) NOT NULL COMMENT '节点名称',
    node_type VARCHAR(50) NOT NULL COMMENT '节点类型',
    assignee_type ENUM('USER', 'ROLE', 'DEPARTMENT') COMMENT '处理人类型',
    assignee_id VARCHAR(64) COMMENT '处理人ID',
    assignee_name VARCHAR(100) COMMENT '处理人姓名',
    node_status ENUM('PENDING', 'PROCESSING', 'COMPLETED', 'REJECTED') DEFAULT 'PENDING' COMMENT '节点状态',
    approve_result ENUM('PENDING', 'APPROVED', 'REJECTED', 'TRANSFERRED') DEFAULT 'PENDING' COMMENT '审批结果',
    approve_opinion TEXT COMMENT '审批意见',
    start_time TIMESTAMP NULL COMMENT '开始时间',
    end_time TIMESTAMP NULL COMMENT '结束时间',
    duration_minutes INT COMMENT '处理时长(分钟)',
    created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    INDEX idx_process_id (process_id),
    INDEX idx_assignee_id (assignee_id),
    INDEX idx_node_status (node_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='审批节点表';

-- 12. 系统参数配置表
CREATE TABLE t_sys_param_config (
    param_id VARCHAR(64) NOT NULL COMMENT '参数ID',
    param_group VARCHAR(50) NOT NULL COMMENT '参数组',
    param_code VARCHAR(50) NOT NULL COMMENT '参数代码',
    param_name VARCHAR(200) NOT NULL COMMENT '参数名称',
    param_value TEXT COMMENT '参数值',
    param_desc VARCHAR(500) COMMENT '参数描述',
    data_type ENUM('STRING', 'NUMBER', 'DATE', 'JSON') DEFAULT 'STRING' COMMENT '数据类型',
    status ENUM('ACTIVE', 'INACTIVE') DEFAULT 'ACTIVE' COMMENT '状态',
    sort_order INT DEFAULT 0 COMMENT '排序',
    created_by VARCHAR(64) COMMENT '创建人',
    created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_by VARCHAR(64) COMMENT '更新人',
    updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (param_id),
    UNIQUE KEY uk_param_code (param_code),
    INDEX idx_param_group (param_group),
    INDEX idx_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统参数配置表';

-- 初始化系统参数配置
INSERT INTO t_sys_param_config (param_id, param_group, param_code, param_name, param_value, param_desc, status) VALUES
('QUOTA_CALC_METHOD', 'RISK_CONTROL', 'quota_calculation_method', '额度测算方法', 'BASED_ON_ASSETS', '额度测算方法：基于资产、现金流等', 'ACTIVE'),
('WARN_THRESHOLD_LOW', 'RISK_CONTROL', 'warning_threshold_low', '低风险阈值', '0.6', '风险指标低于此值为低风险', 'ACTIVE'),
('WARN_THRESHOLD_MEDIUM', 'RISK_CONTROL', 'warning_threshold_medium', '中风险阈值', '0.75', '风险指标在此区间为中风险', 'ACTIVE'),
('WARN_THRESHOLD_HIGH', 'RISK_CONTROL', 'warning_threshold_high', '高风险阈值', '0.9', '风险指标高于此值为高风险', 'ACTIVE'),
('QUOTA_EXPIRY_ALERT_DAYS', 'RISK_CONTROL', 'quota_expiry_alert_days', '额度到期提醒天数', '30', '额度到期前多少天开始提醒', 'ACTIVE'),
('GROUP_QUOTA_RATIO_LIMIT', 'RISK_CONTROL', 'group_quota_ratio_limit', '集团额度分配比例限制', '0.8', '集团额度分配给子公司的最高比例', 'ACTIVE');

-- 初始化额度类型数据
INSERT INTO t_sys_param_config (param_id, param_group, param_code, param_name, param_value, param_desc, status) VALUES
('QUOTA_TYPE_1', 'QUOTA_CONFIG', 'CREDIT_LINE', '综合授信额度', '1', '综合授信额度类型', 'ACTIVE'),
('QUOTA_TYPE_2', 'QUOTA_CONFIG', 'WORKING_CAPITAL', '流动资金贷款额度', '2', '流动资金贷款专项额度', 'ACTIVE'),
('QUOTA_TYPE_3', 'QUOTA_CONFIG', 'FIXED_ASSET_LOAN', '固定资产贷款额度', '3', '固定资产贷款专项额度', 'ACTIVE'),
('QUOTA_TYPE_4', 'QUOTA_CONFIG', 'TRADE_FINANCE', '贸易融资额度', '4', '贸易融资专项额度', 'ACTIVE'),
('QUOTA_TYPE_5', 'QUOTA_CONFIG', 'GUARANTEE_QUOTA', '担保额度', '5', '基于抵押物的担保额度', 'ACTIVE');

-- 初始化客户等级数据
INSERT INTO t_sys_param_config (param_id, param_group, param_code, param_name, param_value, param_desc, status) VALUES
('CUST_LEVEL_S', 'CUSTOMER_CONFIG', 'CUSTOMER_LEVEL_S', 'S级客户', 'S', '战略级客户', 'ACTIVE'),
('CUST_LEVEL_A', 'CUSTOMER_CONFIG', 'CUSTOMER_LEVEL_A', 'A级客户', 'A', '优质客户', 'ACTIVE'),
('CUST_LEVEL_B', 'CUSTOMER_CONFIG', 'CUSTOMER_LEVEL_B', 'B级客户', 'B', '一般客户', 'ACTIVE'),
('CUST_LEVEL_C', 'CUSTOMER_CONFIG', 'CUSTOMER_LEVEL_C', 'C级客户', 'C', '关注客户', 'ACTIVE');
-- 兼容已存在的旧库：补齐 Mapper 需要的审计字段（字段已存在时报错会被 continue-on-error 忽略）
ALTER TABLE t_risk_warning ADD COLUMN updated_by VARCHAR(64) NULL COMMENT '更新人' AFTER created_time;
ALTER TABLE t_risk_warning ADD COLUMN updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间' AFTER updated_by;
ALTER TABLE t_quota_usage_detail ADD COLUMN created_by VARCHAR(64) NULL COMMENT '创建人';
ALTER TABLE t_quota_usage_detail ADD COLUMN created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间';
ALTER TABLE t_quota_usage_detail ADD COLUMN updated_by VARCHAR(64) NULL COMMENT '更新人';
ALTER TABLE t_quota_usage_detail ADD COLUMN updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间';

-- P0（报表支撑）：占用流水补「来源业务系统」维度，供"哪个业务系统占得最多"类报表使用
ALTER TABLE t_quota_usage_detail ADD COLUMN business_system VARCHAR(64) NULL COMMENT '来源业务系统编码' AFTER business_type;
ALTER TABLE t_quota_usage_detail ADD INDEX idx_business_system (business_system);
-- P1（全接口造数）：交易类型从 ENUM 扩为 VARCHAR，否则 PRE_OCCUPY / CANCEL_PRE_OCCUPY 等类型写入会被数据库拒绝
ALTER TABLE t_quota_usage_detail MODIFY COLUMN transaction_type VARCHAR(32) NOT NULL COMMENT '交易类型(OCCUPY/RELEASE/PRE_OCCUPY/CANCEL_PRE_OCCUPY/FREEZE/UNFREEZE/ADJUST...)';

-- ============ 演示数据（主键固定，重复执行会因主键冲突被 continue-on-error 跳过） ============

-- 客户信息
INSERT INTO t_customer_info (customer_id, customer_name, customer_type, customer_level, business_license_no, registered_capital, registered_date, legal_representative, industry_type, province, city, address, phone, status, created_by) VALUES
('CUST0001', '华东建设集团有限公司', 'ENTERPRISE', 'A', '91310000MA1FL00101', 500000000.00, '2005-03-18', '张建国', '建筑装饰', '上海市', '上海市', '浦东新区世纪大道100号', '021-58880001', 'NORMAL', 'admin'),
('CUST0002', '恒远科技股份有限公司', 'ENTERPRISE', 'S', '91440300MA5F00202', 800000000.00, '2010-07-09', '李明远', '信息技术', '广东省', '深圳市', '南山区科技园南区8栋', '0755-86660002', 'NORMAL', 'admin'),
('CUST0003', '中原能源投资有限公司', 'ENTERPRISE', 'B', '91410100MA4F00303', 300000000.00, '2008-11-25', '赵宏伟', '能源投资', '河南省', '郑州市', '郑东新区商务外环路12号', '0371-66880003', 'NORMAL', 'admin'),
('CUST0004', '杭州市民政局', 'GOVERNMENT', 'A', '11330100002400404', NULL, NULL, '陈志强', '公共管理', '浙江省', '杭州市', '解放东路18号', '0571-87000004', 'NORMAL', 'admin'),
('CUST0005', '汇通融资租赁有限公司', 'FINANCIAL', 'B', '91120100MA0F00505', 1000000000.00, '2012-05-16', '孙丽华', '融资租赁', '天津市', '天津市', '和平区南京路189号', '022-58000005', 'NORMAL', 'admin'),
('CUST0006', '王海燕', 'INDIVIDUAL', 'C', NULL, NULL, NULL, '王海燕', '个人经营', '江苏省', '南京市', '鼓楼区中山北路66号', '025-83000006', 'NORMAL', 'admin');

-- 授信额度
INSERT INTO t_credit_quota (quota_id, customer_id, quota_type, quota_subtype, total_quota, used_quota, frozen_quota, currency, quota_level, effective_date, expire_date, quota_status, guarantee_info, risk_control_measures, quota_manager, created_by) VALUES
(1, 'CUST0001', 'CREDIT_LINE', '综合授信', 80000000.00, 32000000.00, 2000000.00, 'CNY', 'CUSTOMER', '2026-01-01', '2026-12-31', 'ACTIVE', '房产抵押 + 集团担保', '单笔用信不超过总额度30%，按月监测', '李峰', 'admin'),
(2, 'CUST0002', 'CREDIT_LINE', '综合授信', 120000000.00, 45000000.00, 0.00, 'CNY', 'CUSTOMER', '2026-01-01', '2027-12-31', 'ACTIVE', '信用 + 股权质押', '季度财报复核，关注研发投入', '周敏', 'admin'),
(3, 'CUST0002', 'TRADE_FINANCE', '贸易融资', 30000000.00, 8000000.00, 1000000.00, 'CNY', 'PRODUCT', '2026-02-01', '2026-12-31', 'ACTIVE', '应收账款质押', '贸易背景真实性核查', '周敏', 'admin'),
(4, 'CUST0003', 'WORKING_CAPITAL', '流动资金', 50000000.00, 42000000.00, 0.00, 'CNY', 'CUSTOMER', '2026-01-15', '2026-12-31', 'ACTIVE', '土地厂房抵押', '资金用途受托支付', '吴强', 'admin'),
(5, 'CUST0004', 'CREDIT_LINE', '综合授信', 20000000.00, 5000000.00, 0.00, 'CNY', 'CUSTOMER', '2026-01-01', '2026-12-31', 'ACTIVE', '财政预算安排', '专款专用，按项目进度提款', '郑丽', 'admin'),
(6, 'CUST0005', 'GUARANTEE_QUOTA', '担保额度', 60000000.00, 18000000.00, 3000000.00, 'CNY', 'CUSTOMER', '2026-01-01', '2026-12-31', 'ACTIVE', '保证金 + 连带责任担保', '担保集中度不超过净资产30%', '冯涛', 'admin'),
(7, 'CUST0001', 'FIXED_ASSET_LOAN', '固定资产贷款', 40000000.00, 40000000.00, 0.00, 'CNY', 'PRODUCT', '2025-06-01', '2026-05-31', 'FROZEN', '在建工程抵押', '额度已用尽，暂停新增', '李峰', 'admin'),
(8, 'CUST0006', 'CREDIT_LINE', '个人经营贷', 1000000.00, 200000.00, 0.00, 'CNY', 'CUSTOMER', '2026-03-01', '2027-02-28', 'ACTIVE', '房产抵押', '按月还款监测', '何静', 'admin');

-- 风险监控指标
INSERT INTO t_risk_monitoring_index (index_id, customer_id, index_type, index_code, index_name, index_value, index_unit, threshold_value, compare_op, risk_level, calc_date, calc_method, data_source, created_by) VALUES
(1, 'CUST0001', 'CREDIT', 'DEBT_RATIO', '资产负债率', 68.5000, '%', 70.0000, 'GT', 'MEDIUM', '2026-11-25', '负债总额/资产总额', '2026年三季度财报', 'system'),
(2, 'CUST0002', 'CREDIT', 'CREDIT_SCORE', '内部信用评分', 82.0000, '分', 60.0000, 'LT', 'LOW', '2026-11-25', '评级模型计算', '征信系统', 'system'),
(3, 'CUST0002', 'OPERATION', 'CASH_FLOW_RATIO', '经营现金流覆盖率', 1.3500, '倍', 1.0000, 'LT', 'LOW', '2026-11-25', '经营现金净流量/到期债务', '2026年三季度财报', 'system'),
(4, 'CUST0003', 'OPERATION', 'NET_PROFIT_GROWTH', '净利润增长率', -18.6000, '%', 0.0000, 'LT', 'HIGH', '2026-11-25', '本期净利润/上年同期-1', '2026年三季度财报', 'system'),
(5, 'CUST0005', 'CONCENTRATION', 'GUARANTEE_RATIO', '担保集中度', 29.8000, '%', 30.0000, 'GT', 'MEDIUM', '2026-11-25', '担保余额/净资产', '监管报表', 'system'),
(6, 'CUST0004', 'CREDIT', 'QUOTA_USAGE_RATE', '额度使用率', 25.0000, '%', 80.0000, 'GT', 'LOW', '2026-11-25', '已用额度/总额度', '额度系统', 'system');

-- 风险预警
INSERT INTO t_risk_warning (warning_id, customer_id, warning_type, warning_code, warning_title, warning_content, risk_level, warning_status, handler, handle_time, handle_result, warning_date, created_by) VALUES
(1, 'CUST0003', 'FINANCIAL', 'WARN_FIN_001', '净利润连续下滑', '中原能源投资连续两个季度净利润同比下滑超过15%，需关注偿债能力变化。', 'HIGH', 'HANDLING', '吴强', NULL, NULL, '2026-11-20 09:30:00', 'system'),
(2, 'CUST0001', 'PLEDGE', 'WARN_PLG_002', '抵押物价值下降', '用于授信的房产抵押物评估价值较年初下降8%，覆盖率接近预警线。', 'MEDIUM', 'UNHANDLED', NULL, NULL, NULL, '2026-11-24 14:10:00', 'system'),
(3, 'CUST0006', 'OVERDUE', 'WARN_OVD_003', '还款日临近', '个人经营贷客户王海燕本期还款日临近，账户余额不足。', 'LOW', 'UNHANDLED', NULL, NULL, NULL, '2026-11-28 08:00:00', 'system'),
(4, 'CUST0005', 'CONCENTRATION', 'WARN_CON_004', '担保集中度接近阈值', '担保余额占净资产比例达到29.8%，接近30%监管阈值。', 'MEDIUM', 'HANDLED', '冯涛', '2026-11-26 16:40:00', '已要求客户压降担保余额并补充保证金。', '2026-11-22 10:05:00', 'system');

-- 审批流程
INSERT INTO t_approval_process (process_id, business_type, business_id, process_definition_id, process_name, current_node, current_assignee, process_status, priority, start_time, created_by) VALUES
('P202611001', 'QUOTA_ADJUST', 'Q1', 'PROC_QUOTA_ADJUST', '华东建设额度调整审批', '风控复核', '周敏', 'RUNNING', 'HIGH', '2026-11-25 10:20:00', '李峰'),
('P202611002', 'QUOTA_CREATE', 'Q2', 'PROC_QUOTA_CREATE', '恒远科技新增授信审批', '已完成', NULL, 'COMPLETED', 'NORMAL', '2026-11-18 09:00:00', '周敏'),
('P202611003', 'QUOTA_FREEZE', 'Q7', 'PROC_QUOTA_FREEZE', '华东建设固定资产贷款额度冻结', '部门负责人审批', '李峰', 'RUNNING', 'URGENT', '2026-11-27 15:30:00', '吴强');

-- 审批节点
INSERT INTO t_approval_node (node_id, process_id, node_name, node_type, assignee_type, assignee_id, assignee_name, node_status, approve_result, approve_opinion, start_time, end_time) VALUES
(1, 'P202611001', '客户经理初审', 'APPROVAL', 'USER', 'U001', '李峰', 'COMPLETED', 'APPROVED', '资料齐全，同意调整。', '2026-11-25 10:20:00', '2026-11-25 11:05:00'),
(2, 'P202611001', '风控复核', 'APPROVAL', 'USER', 'U002', '周敏', 'PROCESSING', 'PENDING', NULL, '2026-11-25 11:05:00', NULL),
(3, 'P202611002', '客户经理初审', 'APPROVAL', 'USER', 'U002', '周敏', 'COMPLETED', 'APPROVED', '客户资质良好，建议授信。', '2026-11-18 09:00:00', '2026-11-18 10:10:00'),
(4, 'P202611002', '部门负责人审批', 'APPROVAL', 'ROLE', 'R001', '吴强', 'COMPLETED', 'APPROVED', '同意新增综合授信1.2亿元。', '2026-11-18 10:10:00', '2026-11-19 09:30:00'),
(5, 'P202611003', '客户经理初审', 'APPROVAL', 'USER', 'U003', '吴强', 'COMPLETED', 'APPROVED', '额度已用尽，建议冻结。', '2026-11-27 15:30:00', '2026-11-27 16:00:00'),
(6, 'P202611003', '部门负责人审批', 'APPROVAL', 'USER', 'U001', '李峰', 'PROCESSING', 'PENDING', NULL, '2026-11-27 16:00:00', NULL);

-- ==================== 系统管理模块（新增） ====================

CREATE TABLE t_sys_user (
    user_id BIGINT AUTO_INCREMENT COMMENT '用户ID',
    username VARCHAR(64) NOT NULL COMMENT '用户名',
    password_hash VARCHAR(255) NOT NULL COMMENT '密码哈希(PBKDF2)',
    real_name VARCHAR(64) COMMENT '姓名',
    email VARCHAR(128) COMMENT '邮箱',
    phone VARCHAR(32) COMMENT '手机号',
    status ENUM('ACTIVE', 'DISABLED') DEFAULT 'ACTIVE' COMMENT '状态',
    last_login_time TIMESTAMP NULL COMMENT '最后登录时间',
    created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (user_id),
    UNIQUE KEY uk_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统用户表';

CREATE TABLE t_sys_role (
    role_id BIGINT AUTO_INCREMENT COMMENT '角色ID',
    role_code VARCHAR(32) NOT NULL COMMENT '角色编码',
    role_name VARCHAR(64) NOT NULL COMMENT '角色名称',
    description VARCHAR(255) COMMENT '描述',
    permissions VARCHAR(500) COMMENT '权限标识(逗号分隔)',
    status ENUM('ACTIVE', 'INACTIVE') DEFAULT 'ACTIVE' COMMENT '状态',
    created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (role_id),
    UNIQUE KEY uk_role_code (role_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统角色表';

CREATE TABLE t_sys_user_role (
    user_id BIGINT NOT NULL COMMENT '用户ID',
    role_id BIGINT NOT NULL COMMENT '角色ID',
    PRIMARY KEY (user_id, role_id),
    INDEX idx_role_id (role_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户角色关联表';

CREATE TABLE t_sys_operation_log (
    log_id BIGINT AUTO_INCREMENT COMMENT '日志ID',
    operator VARCHAR(64) COMMENT '操作人',
    method VARCHAR(10) COMMENT 'HTTP方法',
    path VARCHAR(255) COMMENT '请求路径',
    ip VARCHAR(64) COMMENT '来源IP',
    source VARCHAR(128) COMMENT '认证来源',
    change_summary TEXT COMMENT '请求操作及脱敏变更摘要',
    status_code INT COMMENT '响应状态码',
    duration_ms BIGINT COMMENT '耗时(毫秒)',
    created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
    PRIMARY KEY (log_id),
    INDEX idx_operator (operator),
    INDEX idx_created_time (created_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='操作日志表';

-- 幂等支撑：业务参考号+交易类型索引（已存在时报错会被 continue-on-error 忽略）
ALTER TABLE t_quota_usage_detail ADD INDEX idx_business_ref (business_ref_no, transaction_type);

-- ==================== 贷后管理模块（押品/检查/分类/逾期/年审） ====================

-- 17. 押品/担保物台账
CREATE TABLE IF NOT EXISTS t_guarantee_collateral (
    collateral_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '押品ID',
    collateral_no VARCHAR(64) NOT NULL COMMENT '押品编号',
    customer_id VARCHAR(64) NOT NULL COMMENT '客户ID',
    quota_id BIGINT NULL COMMENT '关联额度ID',
    collateral_type VARCHAR(50) NOT NULL COMMENT '押品类型 LAND_HOUSE/EQUIPMENT/VEHICLE/DEPOSIT/STOCK/RECEIVABLE/OTHER',
    collateral_name VARCHAR(200) NOT NULL COMMENT '押品名称',
    ownership_no VARCHAR(120) COMMENT '权证/单证编号',
    owner_name VARCHAR(200) COMMENT '所有权人',
    currency VARCHAR(10) DEFAULT 'CNY' COMMENT '币种',
    appraised_value DECIMAL(18,2) NOT NULL COMMENT '评估价值',
    mortgage_rate DECIMAL(5,2) NOT NULL COMMENT '抵押率(%)',
    guaranteed_amount DECIMAL(18,2) DEFAULT 0 COMMENT '担保债权本金',
    valuation_date DATE COMMENT '评估基准日',
    appraiser VARCHAR(120) COMMENT '评估机构',
    register_status VARCHAR(30) DEFAULT 'UNREGISTERED' COMMENT '登记状态 UNREGISTERED/REGISTERED/RELEASED',
    register_date DATE COMMENT '登记日期',
    insurance_expire_date DATE COMMENT '保险到期日',
    revaluation_due_date DATE COMMENT '下次重估日',
    status VARCHAR(20) DEFAULT 'VALID' COMMENT '状态 VALID/EXPIRED/RELEASED',
    remark VARCHAR(500) COMMENT '备注',
    created_by VARCHAR(64) COMMENT '创建人',
    created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_by VARCHAR(64) COMMENT '更新人',
    updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    UNIQUE KEY uk_collateral_no (collateral_no),
    INDEX idx_guarantee_customer (customer_id),
    INDEX idx_guarantee_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='押品/担保物台账';

-- 18. 贷后检查记录
CREATE TABLE IF NOT EXISTS t_postloan_inspection (
    inspection_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '检查ID',
    inspection_no VARCHAR(64) NOT NULL COMMENT '检查编号',
    customer_id VARCHAR(64) NOT NULL COMMENT '客户ID',
    quota_id BIGINT NULL COMMENT '关联额度ID',
    inspection_type VARCHAR(30) NOT NULL DEFAULT 'REGULAR' COMMENT '检查类型 FIRST/REGULAR/SPECIAL',
    inspection_method VARCHAR(30) DEFAULT 'OFFSITE' COMMENT '检查方式 ONSITE/OFFSITE',
    planned_date DATE COMMENT '计划检查日',
    actual_date DATE COMMENT '实际检查日',
    inspector VARCHAR(100) COMMENT '检查人',
    status VARCHAR(20) DEFAULT 'PLANNED' COMMENT '状态 PLANNED/COMPLETED',
    conclusion VARCHAR(30) COMMENT '检查结论 NORMAL/ATTENTION/RISK',
    risk_signals VARCHAR(1000) COMMENT '风险信号',
    rectification VARCHAR(1000) COMMENT '整改要求',
    next_inspection_date DATE COMMENT '下次检查日',
    remark VARCHAR(500) COMMENT '备注',
    created_by VARCHAR(64) COMMENT '创建人',
    created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_by VARCHAR(64) COMMENT '更新人',
    updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    UNIQUE KEY uk_inspection_no (inspection_no),
    INDEX idx_inspection_customer (customer_id),
    INDEX idx_inspection_status (status, planned_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='贷后检查记录';

-- 19. 贷款五级分类
CREATE TABLE IF NOT EXISTS t_loan_classification (
    classification_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '分类ID',
    customer_id VARCHAR(64) NOT NULL COMMENT '客户ID',
    quota_id BIGINT NULL COMMENT '关联额度ID',
    classification_date DATE NOT NULL COMMENT '分类日期',
    five_level VARCHAR(20) NOT NULL COMMENT '五级分类 NORMAL/WATCH/SUBSTANDARD/DOUBTFUL/LOSS',
    overdue_days INT DEFAULT 0 COMMENT '逾期天数',
    exposure_amount DECIMAL(18,2) NOT NULL COMMENT '风险暴露金额',
    provision_rate DECIMAL(5,2) COMMENT '拨备率(%)',
    provision_amount DECIMAL(18,2) COMMENT '应计提拨备',
    classifier VARCHAR(100) COMMENT '分类人',
    status VARCHAR(20) DEFAULT 'DRAFT' COMMENT '状态 DRAFT/CONFIRMED',
    remark VARCHAR(500) COMMENT '备注',
    created_by VARCHAR(64) COMMENT '创建人',
    created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_by VARCHAR(64) COMMENT '更新人',
    updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    INDEX idx_classification_customer (customer_id),
    INDEX idx_classification_date (classification_date),
    INDEX idx_classification_level (five_level)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='贷款五级分类';

-- 20. 逾期台账
CREATE TABLE IF NOT EXISTS t_overdue_record (
    overdue_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '逾期ID',
    customer_id VARCHAR(64) NOT NULL COMMENT '客户ID',
    quota_id BIGINT NULL COMMENT '关联额度ID',
    loan_no VARCHAR(64) COMMENT '借据号',
    overdue_principal DECIMAL(18,2) NOT NULL COMMENT '逾期本金',
    overdue_interest DECIMAL(18,2) DEFAULT 0 COMMENT '逾期利息',
    recovered_amount DECIMAL(18,2) DEFAULT 0 COMMENT '已收回金额',
    currency VARCHAR(10) DEFAULT 'CNY' COMMENT '币种',
    overdue_start_date DATE NOT NULL COMMENT '逾期起始日',
    overdue_days INT DEFAULT 0 COMMENT '逾期天数',
    collection_status VARCHAR(30) DEFAULT 'PENDING' COMMENT '催收状态 PENDING/CONTACTED/PROMISED/LEGAL/RECOVERED',
    collection_method VARCHAR(30) COMMENT '最近催收方式',
    collector VARCHAR(100) COMMENT '催收人',
    last_collection_time DATETIME COMMENT '最近催收时间',
    collection_note VARCHAR(1000) COMMENT '催收记录摘要',
    status VARCHAR(20) DEFAULT 'OPEN' COMMENT '状态 OPEN/CLOSED',
    created_by VARCHAR(64) COMMENT '创建人',
    created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_by VARCHAR(64) COMMENT '更新人',
    updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    INDEX idx_overdue_customer (customer_id),
    INDEX idx_overdue_status (status, collection_status),
    INDEX idx_overdue_days (overdue_days)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='逾期台账';

-- 21. 催收记录
CREATE TABLE IF NOT EXISTS t_collection_record (
    collection_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '催收记录ID',
    overdue_id BIGINT NOT NULL COMMENT '逾期ID',
    collection_time DATETIME NOT NULL COMMENT '催收时间',
    collection_method VARCHAR(30) COMMENT '催收方式 PHONE/VISIT/LETTER/SMS/LEGAL',
    collector VARCHAR(100) COMMENT '催收人',
    contact_person VARCHAR(100) COMMENT '联系人',
    result VARCHAR(30) COMMENT '催收结果 PROMISE/REFUSED/NO_ANSWER/PARTIAL/FULL',
    promise_date DATE COMMENT '承诺还款日',
    note VARCHAR(1000) COMMENT '备注',
    created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    INDEX idx_collection_overdue (overdue_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='催收记录';

-- 22. 额度年审
CREATE TABLE IF NOT EXISTS t_quota_annual_review (
    review_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '年审ID',
    review_no VARCHAR(64) NOT NULL COMMENT '年审编号',
    customer_id VARCHAR(64) NOT NULL COMMENT '客户ID',
    quota_id BIGINT NOT NULL COMMENT '额度ID',
    review_year INT NOT NULL COMMENT '年审年度',
    current_total_quota DECIMAL(18,2) COMMENT '当前额度',
    proposed_quota DECIMAL(18,2) COMMENT '建议额度',
    approved_quota DECIMAL(18,2) COMMENT '核定额度',
    review_conclusion VARCHAR(30) COMMENT '年审结论 MAINTAIN/INCREASE/DECREASE/EXIT',
    basis VARCHAR(1000) COMMENT '年审依据',
    status VARCHAR(20) DEFAULT 'DRAFT' COMMENT '状态 DRAFT/SUBMITTED/APPROVED/REJECTED',
    reviewer VARCHAR(100) COMMENT '年审人',
    review_date DATE COMMENT '年审日期',
    approve_opinion VARCHAR(500) COMMENT '审批意见',
    created_by VARCHAR(64) COMMENT '创建人',
    created_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_by VARCHAR(64) COMMENT '更新人',
    updated_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    UNIQUE KEY uk_review_quota_year (quota_id, review_year),
    INDEX idx_review_customer (customer_id),
    INDEX idx_review_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='额度年审';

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
    approval_status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE' COMMENT '批复状态(ACTIVE/SUPERSEDED/RUNOFF等，兼容历史DRAFT/FROZEN/EXPIRED/CANCELLED/REPLACED)',
    version_no INT NOT NULL DEFAULT 1 COMMENT '批复业务版本号(从1递增，区别于乐观锁version)',
    supersedes_approval_id BIGINT NULL COMMENT '所替代的旧批复ID(对齐 approval_id BIGINT)',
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
    INDEX idx_approval_supersedes (supersedes_approval_id),
    INDEX idx_approval_cust_status_ver (customer_id, approval_status, version_no),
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
    INDEX idx_cp_approval_cat_status (approval_id, cp_category, cp_status),
    INDEX idx_cp_quota_cat_status (quota_id, cp_category, cp_status),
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
    cure_deadline DATE NULL COMMENT '宽限期截止日(如FX_REVAL_BREACH超额T+5工作日，超期升级硬锁)',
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
    INDEX idx_node_lock_cure_deadline (lock_status, cure_deadline),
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

-- 13. Maker-Checker 双人复核动作表（Stage B1-1 / V006）
CREATE TABLE IF NOT EXISTS t_approval_action (
    action_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '复核动作ID',
    target_type VARCHAR(32) NOT NULL COMMENT '目标类型(CP/LOCK/QUOTA/TEMP_LIMIT/RECON/APPROVAL)',
    target_id VARCHAR(64) NOT NULL COMMENT '目标对象ID',
    action VARCHAR(32) NOT NULL COMMENT '动作类型(WAIVE/SATISFY/UNLOCK/TEMP_LIMIT_ADD/RECON_CLEAR/CUTOVER等)',
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '状态(PENDING/APPROVED/REJECTED/CANCELLED/EXPIRED)',
    expected_version INT NOT NULL DEFAULT 0 COMMENT '提交时目标对象乐观锁版本号',
    before_state TEXT NULL COMMENT '变更前状态快照(TEXT兼容MySQL5.7/8.0)',
    after_state TEXT NULL COMMENT '变更后状态快照(TEXT兼容MySQL5.7/8.0)',
    payload_json TEXT NULL COMMENT '动作参数载荷JSON(TEXT兼容MySQL5.7/8.0)',
    evidence_ref VARCHAR(255) NULL COMMENT '佐证材料引用/附件索引',
    reason VARCHAR(1000) NOT NULL COMMENT '申请/复核原因说明',
    requested_by VARCHAR(64) NOT NULL COMMENT '经办人(Maker)账号',
    confirmed_by VARCHAR(64) NULL COMMENT '复核人(Checker)账号(非空时严禁等于requested_by)',
    requested_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '提交时间',
    confirmed_time TIMESTAMP NULL COMMENT '复核完成时间',
    INDEX idx_aa_target_status (target_type, target_id, status),
    INDEX idx_aa_status_req_time (status, requested_time),
    INDEX idx_aa_requested_by (requested_by),
    INDEX idx_aa_confirmed_by (confirmed_by),
    -- 防自审数据库约束：MySQL >= 8.0.16 强制生效；confirmed_by IS NULL 时判定为 UNKNOWN 允许落库
    CONSTRAINT chk_approval_action_maker_checker CHECK (requested_by <> confirmed_by)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Maker-Checker双人复核动作表';

-- 14. 日终对账差异池表（Stage C-1 / V005）
CREATE TABLE IF NOT EXISTS t_recon_break (
    break_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '差异记录ID',
    file_date DATE NOT NULL COMMENT '对账文件营业日期',
    batch_no VARCHAR(64) NOT NULL COMMENT '对账批次号',
    quota_id BIGINT NULL COMMENT '关联额度节点ID(对齐 t_credit_quota.quota_id)',
    business_ref_no VARCHAR(100) NOT NULL COMMENT '业务参考号(对齐 t_credit_occupancy.business_ref_no)',
    system_confirmed_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '本系统实占已确认金额(元)',
    core_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '核心系统账面金额(元)',
    diff_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '差异金额(元，core_amt - system_confirmed_amt)',
    excluded_pre_occupied_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '剔除未入账预占金额(元)',
    break_status VARCHAR(20) NOT NULL DEFAULT 'OPEN' COMMENT '差异状态(OPEN/RESOLVED/IGNORED)',
    resolved_by VARCHAR(64) NULL COMMENT '处置/复核人账号',
    resolved_action_id BIGINT NULL COMMENT '关联Maker-Checker复核动作ID(对齐 t_approval_action.action_id)',
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    UNIQUE KEY uk_recon_file_batch_ref (file_date, batch_no, business_ref_no),
    INDEX idx_recon_status_date (break_status, file_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='日终对账差异池表';
