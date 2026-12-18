# D65 建表探针（DEC-01 甲／DEC-02 甲）　生成时刻=2026-12-18 15:09:52
# 驱动=java.sql.DriverManager　URL主机=127.0.0.1:3306/ai_db（口令不入日志）
# DDL 源件=schema-two-workflow-state.sql（5074 字节）

== 连接 ==
数据库产品 = MySQL 9.7.0-commercial
驱动版本   = mysql-connector-j-9.7.0 (Revision: 0aade1f13bcc98faf7dda5c02e782481eb291f62)
schema     = ai_db
autocommit = true

== 前态快照 ==
two_workflow_state 是否存在 = false
  前态  two_auth_principal 行数=0
  前态  two_spare_part_stock 行数=0
  前态  two_ticket_approval 行数=41
  前态  two_ticket_draft 行数=0
  前态  two_vector_chunk_index 行数=8
  前态  two_vector_index_task 行数=3
  前态  two_workflow_run 行数=0

== DDL 语句区核验 ==
分号个数 = 1（必须恰 1，否则本探针拒绝执行）
执行结果 = executeUpdate 返回 0（建表语句恒 0，非错误）

== 后态快照 ==
two_workflow_state 是否存在 = true
  后态  two_auth_principal 行数=0
  后态  two_spare_part_stock 行数=0
  后态  two_ticket_approval 行数=41
  后态  two_ticket_draft 行数=0
  后态  two_vector_chunk_index 行数=8
  后态  two_vector_index_task 行数=3
  后态  two_workflow_run 行数=0
  后态  two_workflow_state 行数=0

== 既有表零改动对账（DEC-02 甲） ==
  新增表 = [two_workflow_state]（必须恰为 [two_workflow_state] 或空集）
  既有表行数漂移枚数 = 0（必须为 0）

== SHOW CREATE TABLE two_workflow_state ==
  CREATE TABLE `two_workflow_state` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `run_id` varchar(64) NOT NULL COMMENT 'WFS- + 32 hex；与 two_workflow_run.run_id 同轴不同表（台账＝历史，本表＝当前位）',
  `tenant_id` varchar(64) NOT NULL COMMENT '服务端 AuthContext，禁自报；夹具行以 two-fixture- 打头',
  `user_id` varchar(64) NOT NULL COMMENT '同上',
  `session_id` varchar(64) NOT NULL DEFAULT '' COMMENT '会话关联，真名对齐 chat_session.session_id；无会话写空串（禁「无」/NA）',
  `draft_id` varchar(64) NOT NULL DEFAULT '' COMMENT '工单草稿关联，形态 ^DR-[0-9a-f]{32}$ 或空串；禁名称相似的列替代（DEC-04 甲）',
  `state` varchar(32) NOT NULL COMMENT 'WorkflowRunState 枚举名（8 值封闭，第三轴，与 verdict/stage 正交）',
  `current_node` varchar(32) NOT NULL COMMENT 'WorkflowNode 枚举名（8 值封闭）；与 step_seq 双列互检',
  `step_seq` int NOT NULL COMMENT '步序号，>=1 且严格递增；自环靠它区分「推进」与「重放」（DEC-09 甲）',
  `version` int NOT NULL COMMENT '乐观锁，初值 0，每次 CAS +1；判定形制复用 claimForProcessing 先例（DEC-05 甲）',
  `last_event_key` varchar(64) NOT NULL COMMENT '幂等事件键 WS- + sha256 前 32；同键同载荷即 reused（DEC-06 甲）',
  `error_code` varchar(48) NOT NULL DEFAULT '' COMMENT 'WorkflowFailureCode 枚举名；无失败写空串；进入 FAILED 必须非空（R5）',
  `error_summary` varchar(512) NOT NULL DEFAULT '' COMMENT '脱敏＋截断的错误摘要（DEC-07 甲，上限对齐 COMMENT_MAX_LENGTH 先例）；禁 Prompt 原文（R6）',
  `trace_id` varchar(64) NOT NULL COMMENT '与工具台账 21 列 trace_id 同轴，供图↔台账↔状态三轨互检',
  `started_at` datetime(6) NOT NULL COMMENT '建行时刻（调用方时钟，入参注入，可重放）',
  `updated_at` datetime(6) NOT NULL COMMENT '末次推进时刻；本表允许改写——这是与只追加的 two_workflow_run 的关键区别（DEC-01 甲）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_two_workflow_state_run` (`run_id`),
  KEY `idx_two_workflow_state_tenant` (`tenant_id`,`state`),
  KEY `idx_two_workflow_state_session` (`session_id`),
  KEY `idx_two_workflow_state_event` (`last_event_key`)
  ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci

== 列形制实测（information_schema） ==
   1 id                 bigint         NULL=NO  DEFAULT=null
   2 run_id             varchar(64)    NULL=NO  DEFAULT=null
   3 tenant_id          varchar(64)    NULL=NO  DEFAULT=null
   4 user_id            varchar(64)    NULL=NO  DEFAULT=null
   5 session_id         varchar(64)    NULL=NO  DEFAULT=
   6 draft_id           varchar(64)    NULL=NO  DEFAULT=
   7 state              varchar(32)    NULL=NO  DEFAULT=null
   8 current_node       varchar(32)    NULL=NO  DEFAULT=null
   9 step_seq           int            NULL=NO  DEFAULT=null
  10 version            int            NULL=NO  DEFAULT=null
  11 last_event_key     varchar(64)    NULL=NO  DEFAULT=null
  12 error_code         varchar(48)    NULL=NO  DEFAULT=
  13 error_summary      varchar(512)   NULL=NO  DEFAULT=
  14 trace_id           varchar(64)    NULL=NO  DEFAULT=null
  15 started_at         datetime(6)    NULL=NO  DEFAULT=null
  16 updated_at         datetime(6)    NULL=NO  DEFAULT=null
列数 = 16（DDL 声明 16 列；PO 声明 16 字段）
  索引行 1：idx_two_workflow_state_event -> last_event_key UNIQUE=false
  索引行 2：idx_two_workflow_state_session -> session_id UNIQUE=false
  索引行 3：idx_two_workflow_state_tenant -> tenant_id UNIQUE=false
  索引行 4：idx_two_workflow_state_tenant -> state UNIQUE=false
  索引行 5：PRIMARY -> id UNIQUE=true
  索引行 6：uk_two_workflow_state_run -> run_id UNIQUE=true
索引行数 = 6（PRIMARY 1 + uk 1 + 二级 3 列行，含复合键的第二列行）
  COLLATE = utf8mb4_0900_ai_ci（须 utf8mb4_0900_ai_ci，对齐 D51/F12 实测基准）
