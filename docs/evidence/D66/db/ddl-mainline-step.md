# D66 建表探针（DEC-06 乙）　生成时刻=2026-12-19 19:18:23
# 驱动=java.sql.DriverManager　URL主机=127.0.0.1:3306/ai_db（口令不入日志）
# DDL 源件=schema-two-mainline-step.sql（5473 字节）
# 目标表=two_mainline_step　授权口径：只建表，禁任何数据写入与既有表改动

== 连接 ==
数据库产品 = MySQL 9.7.0-commercial
驱动版本   = mysql-connector-j-9.7.0 (Revision: 0aade1f13bcc98faf7dda5c02e782481eb291f62)
schema     = ai_db
autocommit = true

== 前态快照（全部 two_ 表行数） ==
two_mainline_step 是否存在 = false
  前态  two_auth_principal 行数=0
  前态  two_spare_part_stock 行数=0
  前态  two_ticket_approval 行数=41
  前态  two_ticket_draft 行数=0
  前态  two_vector_chunk_index 行数=8
  前态  two_vector_index_task 行数=3
  前态  two_workflow_run 行数=0
  前态  two_workflow_state 行数=0
  前态 two_ 表枚数 = 8

== DDL 语句区三道硬闸 ==
闸① 分号个数 = 1（必须恰 1，否则拒绝执行）
闸② 禁词命中枚数 = 0（必须 0）
闸③ 起首 = CREATE TABLE IF NOT EXISTS `two_mainline_step` ( → 合格
执行结果 = executeUpdate 返回 0（建表语句恒 0，非错误）

== 后态快照与既有表零改动对账（DEC-06 乙） ==
  后态  two_auth_principal 行数=0（前态 0）
  后态  two_mainline_step 行数=0（前态 无表）
  后态  two_spare_part_stock 行数=0（前态 0）
  后态  two_ticket_approval 行数=41（前态 41）
  后态  two_ticket_draft 行数=0（前态 0）
  后态  two_vector_chunk_index 行数=8（前态 8）
  后态  two_vector_index_task 行数=3（前态 3）
  后态  two_workflow_run 行数=0（前态 0）
  后态  two_workflow_state 行数=0（前态 0）
  新增表 = [two_mainline_step]（必须为 [two_mainline_step] 或空集）
  既有表行数漂移枚数 = 0（必须为 0）

== 三口径分列（表存在／有数据／可查询，DEC-06 乙 验收口径） ==
口径① 表存在 = true（information_schema.TABLES 命中）
口径② 有数据 = false（COUNT(*)=0；建表后恒 0，本探针禁写入，数据面由 boot 族写入并当代清理）
口径③ 可查询 = 未知列查询须被拒 ⇒ 见下
  未知列查询被拒，SQLState=42S22，errno=1054，message=Unknown column 'not_a_column' in 'field list'
  14 列投影查询成功，返回行数=0，列数=8

== SHOW CREATE TABLE two_mainline_step ==
  CREATE TABLE `two_mainline_step` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `run_id` varchar(64) NOT NULL COMMENT '与 two_workflow_run.run_id／two_workflow_state.run_id 同轴（DEC-14 乙 联动键）',
  `tenant_id` varchar(64) NOT NULL COMMENT '服务端 AuthContext，禁自报；夹具行以 two-fixture- 打头',
  `session_id` varchar(64) NOT NULL DEFAULT '' COMMENT '会话关联，真名对齐 chat_session.session_id；无会话写空串（禁「无」/NA）',
  `trace_id` varchar(64) NOT NULL COMMENT '与工具台账 21 列 trace_id 同轴，供图↔台账↔状态↔步骤四轨互检',
  `step_seq` int NOT NULL COMMENT '步序号，>=1 且严格递增，值取 WorkflowEngine Step.index()+1（单源，禁主链自计数）',
  `node_code` varchar(32) NOT NULL COMMENT 'WorkflowNode 枚举名（8 值封闭，拓扑轴）',
  `phase_code` varchar(32) NOT NULL COMMENT 'MainlinePhase 枚举名（5 值封闭，本代第四轴；由节点折叠单源派生）',
  `stage_code` varchar(32) NOT NULL COMMENT 'WorkflowStage 枚举名（18 值封闭，对外结论轴）',
  `verdict_code` varchar(32) NOT NULL COMMENT 'WorkflowVerdict 枚举名（6 值封闭，裁决轴）',
  `failure_code` varchar(48) NOT NULL DEFAULT '' COMMENT 'WorkflowFailureCode 枚举名（D66 起 18 值）；无失败写空串，禁「无」/NA（沿用 WorkflowRunRecorder.NO_FAILURE 口径）',
  `input_chars` int NOT NULL DEFAULT '0' COMMENT '本步消费的过境文本字符数（长度事实，零原文；R6 落地面）',
  `started_at` datetime(6) NOT NULL COMMENT '本步开始时刻（MainlineClock 注入，禁组件内取系统时钟）',
  `finished_at` datetime(6) NOT NULL COMMENT '本步结束时刻；本表只追加，建行后不得改写（与可推进的 two_workflow_state 的关键区别）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_two_mainline_step_run_seq` (`run_id`,`step_seq`),
  KEY `idx_two_mainline_step_tenant` (`tenant_id`,`phase_code`),
  KEY `idx_two_mainline_step_session` (`session_id`),
  KEY `idx_two_mainline_step_trace` (`trace_id`)
  ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci

== 库面↔DDL↔PO 三向核对（库面侧实测） ==
   1 id               bigint         NULL=NO  KEY=PRI DEFAULT=null
   2 run_id           varchar(64)    NULL=NO  KEY=MUL DEFAULT=null
   3 tenant_id        varchar(64)    NULL=NO  KEY=MUL DEFAULT=null
   4 session_id       varchar(64)    NULL=NO  KEY=MUL DEFAULT=
   5 trace_id         varchar(64)    NULL=NO  KEY=MUL DEFAULT=null
   6 step_seq         int            NULL=NO  KEY=    DEFAULT=null
   7 node_code        varchar(32)    NULL=NO  KEY=    DEFAULT=null
   8 phase_code       varchar(32)    NULL=NO  KEY=    DEFAULT=null
   9 stage_code       varchar(32)    NULL=NO  KEY=    DEFAULT=null
  10 verdict_code     varchar(32)    NULL=NO  KEY=    DEFAULT=null
  11 failure_code     varchar(48)    NULL=NO  KEY=    DEFAULT=
  12 input_chars      int            NULL=NO  KEY=    DEFAULT=0
  13 started_at       datetime(6)    NULL=NO  KEY=    DEFAULT=null
  14 finished_at      datetime(6)    NULL=NO  KEY=    DEFAULT=null
列数 = 14（DDL 声明 14 列／PO 声明 14 字段）
列名与声明序逐列一致 = true　库面列=[id, run_id, tenant_id, session_id, trace_id, step_seq, node_code, phase_code, stage_code, verdict_code, failure_code, input_chars, started_at, finished_at]
  索引行 1：idx_two_mainline_step_session -> session_id UNIQUE=false
  索引行 2：idx_two_mainline_step_tenant -> tenant_id UNIQUE=false
  索引行 3：idx_two_mainline_step_tenant -> phase_code UNIQUE=false
  索引行 4：idx_two_mainline_step_trace -> trace_id UNIQUE=false
  索引行 5：PRIMARY -> id UNIQUE=true
  索引行 6：uk_two_mainline_step_run_seq -> run_id UNIQUE=true
  索引行 7：uk_two_mainline_step_run_seq -> step_seq UNIQUE=true
索引枚数 = 5，清单 = [idx_two_mainline_step_session, idx_two_mainline_step_tenant, idx_two_mainline_step_trace, PRIMARY, uk_two_mainline_step_run_seq]（预期 PRIMARY＋uk_two_mainline_step_run_seq＋3 枚 idx_）
  COLLATE = utf8mb4_0900_ai_ci（须 utf8mb4_0900_ai_ci，对齐扫描件 §6 与 D64/D65 实测基准）
  枚举列宽度实测 = varchar(32)（须容纳 D66 起 18 值失败码与 8 值节点名 ⇒ 扩枚零 DDL 的库面依据）
  枚举列宽度实测 = varchar(48)（须容纳 D66 起 18 值失败码与 8 值节点名 ⇒ 扩枚零 DDL 的库面依据）
