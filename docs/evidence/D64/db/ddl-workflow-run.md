# D64 建表探针（DEC-11 乙）　生成时刻=2026-12-17 16:37:09
# 驱动=java.sql.DriverManager　URL主机=127.0.0.1:3306/ai_db（口令不入日志）
# DDL 源件=schema-two-workflow-run.sql（3989 字节）

== 连接 ==
数据库产品 = MySQL 9.7.0-commercial
驱动版本   = mysql-connector-j-9.7.0 (Revision: 0aade1f13bcc98faf7dda5c02e782481eb291f62)
schema     = ai_db
autocommit = true

== 前态快照 ==
two_workflow_run 是否存在 = false
前态：two_ 前缀表 6 枚 -> two_auth_principal, two_spare_part_stock, two_ticket_approval, two_ticket_draft, two_vector_chunk_index, two_vector_index_task
  前态  two_auth_principal 行数=0
  前态  two_spare_part_stock 行数=0
  前态  two_ticket_approval 行数=41
  前态  two_ticket_draft 行数=0
  前态  two_vector_chunk_index 行数=8
  前态  two_vector_index_task 行数=3

== DDL 语句区核验 ==
分号个数 = 1（必须恰 1，否则本探针拒绝执行）
执行结果 = executeUpdate 返回 0（建表语句恒 0，非错误）

== 后态快照 ==
two_workflow_run 是否存在 = true
后态：two_ 前缀表 7 枚 -> two_auth_principal, two_spare_part_stock, two_ticket_approval, two_ticket_draft, two_vector_chunk_index, two_vector_index_task, two_workflow_run
  后态  two_auth_principal 行数=0
  后态  two_spare_part_stock 行数=0
  后态  two_ticket_approval 行数=41
  后态  two_ticket_draft 行数=0
  后态  two_vector_chunk_index 行数=8
  后态  two_vector_index_task 行数=3
  后态  two_workflow_run 行数=0

== SHOW CREATE TABLE two_workflow_run ==
  CREATE TABLE `two_workflow_run` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `run_id` varchar(64) NOT NULL COMMENT 'WFR- + 32 hex；调用方生成，夹具行带 two-fixture- 前缀',
  `tenant_id` varchar(64) NOT NULL COMMENT '服务端 AuthContext，禁自报',
  `user_id` varchar(64) NOT NULL COMMENT '同上',
  `entry_node` varchar(32) NOT NULL COMMENT '恒 AUTHZ（WorkflowDefinition.ENTRY）；显式存一列供反向核验',
  `terminal_node` varchar(32) NOT NULL COMMENT '恒 AUDIT；I2「审计必须收口」的库面证据',
  `node_path` varchar(256) NOT NULL COMMENT '节点序串，> 连接，与引擎 RunResult.path() 逐字等值',
  `node_count` int NOT NULL COMMENT '步数；必须等于 node_path 的分段数（测试互检）',
  `verdict` varchar(32) NOT NULL COMMENT 'WorkflowVerdict 枚举名（六值封闭）',
  `final_stage` varchar(48) NOT NULL COMMENT 'WorkflowStage 枚举名（18 值封闭，映射三源枚举）',
  `failure_code` varchar(48) NOT NULL COMMENT 'WorkflowFailureCode 枚举名；无失败写空串（对齐 approval.comment 空串合法纪律，禁写「无」/NA）',
  `audited` tinyint(1) NOT NULL COMMENT '1=AUDIT 步已落账；引擎返回 true 才允许写 1',
  `trace_id` varchar(64) NOT NULL COMMENT '与工具台账 21 列 trace_id 同轴，供图↔台账双轨互检',
  `started_at` datetime(6) NOT NULL COMMENT '首步时刻（调用方时钟，入参注入，可重放）',
  `finished_at` datetime(6) NOT NULL COMMENT '末步时刻；只追加，禁回填',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_two_workflow_run_id` (`run_id`),
  KEY `idx_two_workflow_run_tenant` (`tenant_id`,`finished_at`),
  KEY `idx_two_workflow_run_trace` (`trace_id`)
  ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci

== 列形制实测（information_schema） ==
   1 id                 bigint         NULL=NO
   2 run_id             varchar(64)    NULL=NO
   3 tenant_id          varchar(64)    NULL=NO
   4 user_id            varchar(64)    NULL=NO
   5 entry_node         varchar(32)    NULL=NO
   6 terminal_node      varchar(32)    NULL=NO
   7 node_path          varchar(256)   NULL=NO
   8 node_count         int            NULL=NO
   9 verdict            varchar(32)    NULL=NO
  10 final_stage        varchar(48)    NULL=NO
  11 failure_code       varchar(48)    NULL=NO
  12 audited            tinyint(1)     NULL=NO
  13 trace_id           varchar(64)    NULL=NO
  14 started_at         datetime(6)    NULL=NO
  15 finished_at        datetime(6)    NULL=NO
列数 = 15（DDL 声明 15 列）
  索引 idx_two_workflow_run_tenant -> tenant_id UNIQUE=false
  索引 idx_two_workflow_run_tenant -> finished_at UNIQUE=false
  索引 idx_two_workflow_run_trace -> trace_id UNIQUE=false
  索引 PRIMARY -> id UNIQUE=true
  索引 uk_two_workflow_run_id -> run_id UNIQUE=true
  COLLATE = utf8mb4_0900_ai_ci（须 utf8mb4_0900_ai_ci，对齐 D51/F12 实测基准）
