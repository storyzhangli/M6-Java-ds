# D67 建表探针（DEC-08 乙）　生成时刻=2026-12-20 12:49:29
# 驱动=java.sql.DriverManager　URL主机=127.0.0.1:3306/ai_db（口令不入日志）
# DDL 源件=schema-two-route-decision.sql（6335 字节）
# 目标表=two_route_decision　授权口径：只建表，禁任何数据写入与既有表改动

== 连接 ==
数据库产品 = MySQL 9.7.0-commercial
驱动版本   = mysql-connector-j-9.7.0 (Revision: 0aade1f13bcc98faf7dda5c02e782481eb291f62)
schema     = ai_db
autocommit = true

== 前态快照（全部 two_ 表行数，COUNT(*) 实测口径） ==
two_route_decision 是否存在 = false
  前态  two_auth_principal 行数=0
  前态  two_mainline_step 行数=0
  前态  two_spare_part_stock 行数=0
  前态  two_ticket_approval 行数=0
  前态  two_ticket_draft 行数=0
  前态  two_vector_chunk_index 行数=8
  前态  two_vector_index_task 行数=3
  前态  two_workflow_run 行数=0
  前态  two_workflow_state 行数=0
  前态 two_ 表枚数 = 9

== DDL 语句区三道硬闸 ==
闸① 分号个数 = 1（必须恰 1，否则拒绝执行）
闸② 禁词命中枚数 = 0（必须 0）
闸③ 起首 = CREATE TABLE IF NOT EXISTS `two_route_decision`  → 合格
执行结果 = executeUpdate 返回 0（建表语句恒 0，非错误）

== 后态快照与既有表零改动对账 ==
  后态  two_auth_principal 行数=0（前态 0）
  后态  two_mainline_step 行数=0（前态 0）
  后态  two_route_decision 行数=0（前态 无表）
  后态  two_spare_part_stock 行数=0（前态 0）
  后态  two_ticket_approval 行数=0（前态 0）
  后态  two_ticket_draft 行数=0（前态 0）
  后态  two_vector_chunk_index 行数=8（前态 8）
  后态  two_vector_index_task 行数=3（前态 3）
  后态  two_workflow_run 行数=0（前态 0）
  后态  two_workflow_state 行数=0（前态 0）
  新增表 = [two_route_decision]（必须为 [two_route_decision] 或空集）
  既有表行数漂移枚数 = 0（必须为 0）

== 三口径分列（表存在／有数据／可查询，DEC-08 乙 验收口径） ==
口径① 表存在 = true（information_schema.TABLES 命中）
口径② 有数据 = false（COUNT(*)=0；建表后恒 0，本探针禁写入）
口径③ 可查询 = 未知列查询须被拒 ⇒ 见下
  未知列查询被拒，SQLState=42S22，errno=1054，message=Unknown column 'not_a_column' in 'field list'
  10 列投影查询成功，返回行数=0，列数=10

== SHOW CREATE TABLE two_route_decision ==
  CREATE TABLE `two_route_decision` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `decision_id` varchar(64) NOT NULL COMMENT '行标识，形如 RTD-＋32 位十六进制（与 MainlineRequest.newRunId 同族形制，禁业务语义编码）',
  `trace_id` varchar(64) NOT NULL COMMENT '与工具台账 21 列 trace_id／two_mainline_step.trace_id 同轴；本表唯一键，一次请求一条判定',
  `tenant_id` varchar(64) NOT NULL COMMENT '服务端 AuthContext，禁自报；夹具行以 two-fixture- 打头',
  `session_id` varchar(64) NOT NULL DEFAULT '' COMMENT '会话关联，真名对齐 chat_session.session_id；无会话写空串（禁「无」/NA）',
  `branch_code` varchar(32) NOT NULL COMMENT 'RouteBranch 枚举名（5 值封闭：四枚业务分支＋CLARIFY 兜底）',
  `confidence_code` varchar(16) NOT NULL COMMENT 'RouteConfidence 枚举名（3 值封闭：HIGH／MEDIUM／LOW，整数档位非浮点分）',
  `verdict_code` varchar(32) NOT NULL COMMENT 'WorkflowVerdict 枚举名（6 值封闭，在册零扩枚）',
  `failure_code` varchar(48) NOT NULL DEFAULT '' COMMENT 'WorkflowFailureCode 枚举名（18 值，本代零扩枚）；无失败写空串，禁「无」/NA',
  `top_score` int NOT NULL DEFAULT '0' COMMENT '主名分支累计分（整数，锚点权重×命中枚数＋事实轴加权，禁浮点）',
  `margin` int NOT NULL DEFAULT '0' COMMENT '主名对次名领先枚数；档位判据的两个输入之一，与 confidence_code 可互算自证',
  `anchor_count` int NOT NULL DEFAULT '0' COMMENT '命中的意图动词锚枚数（去重后计数，不落锚词本身）',
  `input_chars` int NOT NULL DEFAULT '0' COMMENT '本轮文本字符数（长度事实，零原文；R6 落地面）',
  `decided_at` datetime(6) NOT NULL COMMENT '判定时刻（调用方时钟注入，禁组件内取系统时钟）；本表只追加，建行后不得改写',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_two_route_decision_id` (`decision_id`),
  UNIQUE KEY `uk_two_route_decision_trace` (`trace_id`),
  KEY `idx_two_route_decision_tenant` (`tenant_id`,`branch_code`),
  KEY `idx_two_route_decision_session` (`session_id`)
  ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci

== 库面↔DDL↔PO 三向核对（库面侧实测） ==
   1 id               bigint         NULL=NO  KEY=PRI DEFAULT=null
   2 decision_id      varchar(64)    NULL=NO  KEY=UNI DEFAULT=null
   3 trace_id         varchar(64)    NULL=NO  KEY=UNI DEFAULT=null
   4 tenant_id        varchar(64)    NULL=NO  KEY=MUL DEFAULT=null
   5 session_id       varchar(64)    NULL=NO  KEY=MUL DEFAULT=
   6 branch_code      varchar(32)    NULL=NO  KEY=    DEFAULT=null
   7 confidence_code  varchar(16)    NULL=NO  KEY=    DEFAULT=null
   8 verdict_code     varchar(32)    NULL=NO  KEY=    DEFAULT=null
   9 failure_code     varchar(48)    NULL=NO  KEY=    DEFAULT=
  10 top_score        int            NULL=NO  KEY=    DEFAULT=0
  11 margin           int            NULL=NO  KEY=    DEFAULT=0
  12 anchor_count     int            NULL=NO  KEY=    DEFAULT=0
  13 input_chars      int            NULL=NO  KEY=    DEFAULT=0
  14 decided_at       datetime(6)    NULL=NO  KEY=    DEFAULT=null
列数 = 14（DDL 声明 14 列／PO 声明 14 字段）
列名与声明序逐列一致 = true　库面列=[id, decision_id, trace_id, tenant_id, session_id, branch_code, confidence_code, verdict_code, failure_code, top_score, margin, anchor_count, input_chars, decided_at]
  索引行 1：idx_two_route_decision_session -> session_id UNIQUE=false
  索引行 2：idx_two_route_decision_tenant -> tenant_id UNIQUE=false
  索引行 3：idx_two_route_decision_tenant -> branch_code UNIQUE=false
  索引行 4：PRIMARY -> id UNIQUE=true
  索引行 5：uk_two_route_decision_id -> decision_id UNIQUE=true
  索引行 6：uk_two_route_decision_trace -> trace_id UNIQUE=true
索引枚数 = 5，清单 = [idx_two_route_decision_session, idx_two_route_decision_tenant, PRIMARY, uk_two_route_decision_id, uk_two_route_decision_trace]（预期 PRIMARY＋2 枚 uk_two_route_＋2 枚 idx_route_）
  COLLATE = utf8mb4_0900_ai_ci（须 utf8mb4_0900_ai_ci，对齐 D64/D65/D66 表实测基准）
  枚举列宽度实测 = branch_code varchar(32)（须容纳 5 值分支／3 值档位／6 值裁决／18 值失败码 ⇒ 零扩枚的库面依据）
  枚举列宽度实测 = confidence_code varchar(16)（须容纳 5 值分支／3 值档位／6 值裁决／18 值失败码 ⇒ 零扩枚的库面依据）
  枚举列宽度实测 = verdict_code varchar(32)（须容纳 5 值分支／3 值档位／6 值裁决／18 值失败码 ⇒ 零扩枚的库面依据）
  枚举列宽度实测 = failure_code varchar(48)（须容纳 5 值分支／3 值档位／6 值裁决／18 值失败码 ⇒ 零扩枚的库面依据）
