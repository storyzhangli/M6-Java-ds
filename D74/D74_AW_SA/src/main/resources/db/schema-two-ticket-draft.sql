-- ============================================================================
-- D51 工单草稿表（任务书 §7.4 草案全文对齐；建表已由用户 2026-12-04 授权，D-01 全批）
--
-- 安全边界（本文件必须逐条自证，禁靠注释声称）：
--   1. 仅 CREATE TABLE IF NOT EXISTS；无 DROP / TRUNCATE / ALTER；
--   2. 不触碰任何历史表（two_spare_part_stock / knowledge_* / prompt_* / vector_*）；
--   3. 无历史数据 DELETE；本文件执行完的库面差异 = 只多一张空表；
--   4. 表名遵守新规 ^two_[a-z0-9_]+$，不含代际号（禁 two_d51_ticket_draft）。
--
-- COLLATE 依据：对齐 knowledge_document 的列级实测 utf8mb4_0900_ai_ci
--   （P0 §6 库面探测：two_* 表列 collation 20/20 均为 0900_ai_ci，@@collation_server 同值）。
--   建成 general_ci 的后果是跨表 join 报 1267（Illegal mix of collations），
--   本表与 two_spare_part_stock（D50 已建）将来做设备-工单联合归因时必炸。
--
-- 三条设计注记（对应 ADR 第 4/5 节）：
--   注 1：uk_two_ticket_draft_key 是「同键不产生第二行」的<b>唯一正确性落点</b>。
--         应用层的先查后插只是便宜路径，禁把它当并发保护（§6.1）。
--   注 2：draft_id 由 idempotency_key 一一派生（同为 DR- + 32 hex），
--         故 uk_two_ticket_draft_id 逻辑冗余；保留=D-08 已批（外部以 draft_id 查询的
--         防御性约束）；代价=并发失败点可能落在任一列，测试断言须按 1062 报文里的
--         index 名区分（见 docs/evidence/D51/db/unique-key-violation-log.md）。
--   注 3：updated_at 的 ON UPDATE 与 D50 先例（schema-two-spare-part-stock.sql:26 无默认、
--         应用层赋值）不同，属 D-09 已批：本表禁 UPDATE（I3），ON UPDATE 永不触发，
--         保留仅为防御未来扩面。
-- ============================================================================

CREATE TABLE IF NOT EXISTS `two_ticket_draft` (
  `id`                  BIGINT       NOT NULL AUTO_INCREMENT,
  `draft_id`            VARCHAR(64)  NOT NULL COMMENT '对外标识，前缀 DR-；禁与 D48 候选前缀 CAND- 同形',
  `idempotency_key`     VARCHAR(64)  NOT NULL COMMENT '幂等键全文；写入后不可变，全轮禁 UPDATE 本列',
  `tenant_id`           VARCHAR(64)  NOT NULL COMMENT '服务端可信身份轴（AuthContextHolder）；禁来自请求体自报值',
  `actor_user_id`       VARCHAR(64)  NOT NULL COMMENT '同上',
  `device_identifier`   VARCHAR(128) NOT NULL COMMENT '业务键：设备标识；无源禁造码',
  `fault_code`          VARCHAR(64)  NOT NULL COMMENT '业务键：故障码；无源禁造',
  `fault_window_bucket` BIGINT       NOT NULL COMMENT 'floor(epochMillis / windowMillis)，与时区无关',
  `status`              VARCHAR(32)  NOT NULL COMMENT '恒 PENDING_APPROVAL；本轮无第二条流转路径',
  `symptom_summary`     VARCHAR(512) NOT NULL COMMENT '草稿正文，源自会话候选或用户明示；禁凭空补造',
  `source_ref`          VARCHAR(64)      NULL COMMENT '来源候选标识（CAND-…），可空；空值不得写成 无',
  `fault_occurred_at`   DATETIME(6)  NOT NULL COMMENT '业务时点＝桶函数唯一入参；禁服务器时钟回填',
  `created_at`          DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at`          DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_two_ticket_draft_key` (`idempotency_key`),
  UNIQUE KEY `uk_two_ticket_draft_id` (`draft_id`),
  KEY `idx_two_ticket_draft_actor` (`tenant_id`, `actor_user_id`, `fault_window_bucket`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
