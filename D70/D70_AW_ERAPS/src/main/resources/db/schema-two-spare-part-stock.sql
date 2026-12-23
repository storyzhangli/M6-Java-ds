-- D49 备件库存表（two 线入库版规格件；执行态：R2.1/A2 授权已于 ai_db 建成，0900_ai_ci，0 行）
-- 命名合规（R2.2/D-12/D-17）：two_ 前缀、无代际号；索引名同样无代际。
-- 安全：仅 CREATE TABLE IF NOT EXISTS；无 DROP；不改任何历史表；无历史数据 DELETE（D-13②）。
-- COLLATE 依据（实测）：knowledge_document = utf8mb4_0900_ai_ci（列级核查，
--   docs/evidence/D49/scan/db-table-probe.md）；历史 d41-d44_table_extract 为 general_ci，
--   若本表建 general_ci 与 knowledge_document 归因 join 触发 1267（P0-3）。
-- 语义（D-15/KP2 四态分离）：
--   stock_quantity NULL＝无源（未知），与 0（确实无货）严格区分；
--   data_as_of＝库存观测/盘点时点（需求①「库存更新时间」唯一合法载体，投影进视图 stockUpdatedAt）；
--   updated_at＝行写入时间，仅审计，禁投影进任何工具视图；
--   availability 列值与数量派生冲突时以数量真值为准（D-08 裁决权在派生侧）。
-- 夹具（D-13④）：part_code 统一 two-fixture- 前缀，清理按前缀，用后 count 对账归零。
-- 建表后对账（只读）：
--   SELECT table_name, table_collation FROM information_schema.tables
--    WHERE table_schema='ai_db' AND table_name='two_spare_part_stock';

CREATE TABLE IF NOT EXISTS `two_spare_part_stock` (
    `id`             BIGINT       NOT NULL AUTO_INCREMENT,
    `part_code`      VARCHAR(64)  NOT NULL COMMENT '备件编码；无源场景禁造码（夹具用 two-fixture- 前缀）',
    `part_name`      VARCHAR(300) NULL COMMENT '备件名称',
    `device_model`   VARCHAR(64)  NULL COMMENT '设备型号，入参回显用',
    `stock_quantity` BIGINT       NULL COMMENT '库存数量；NULL=无源(未知)，与 0(确实无货) 严格区分',
    `stock_unit`     VARCHAR(16)  NULL COMMENT '单位原值；禁默认单位、禁换算',
    `availability`   VARCHAR(16)  NOT NULL COMMENT 'IN_STOCK/OUT_OF_STOCK/UNKNOWN；异常与无面禁写成 OUT_OF_STOCK',
    `data_as_of`     DATETIME(6)  NULL COMMENT '库存观测/盘点时点（需求①的库存更新时间唯一合法载体）',
    `updated_at`     DATETIME(6)  NOT NULL
                     COMMENT '行写入时间，仅审计，禁投影进工具视图（D-15）',
    `source_ref`     VARCHAR(128) NULL COMMENT 'docId#tableId#row 或 two-fixture-*（文档锚，归因入口）',
    `tenant_id`      VARCHAR(64)  NULL COMMENT '与 knowledge_document 同名列，复用 requireDocumentVisible 三键（D-14）',
    `dept_id`        VARCHAR(64)  NULL,
    `device_id`      VARCHAR(64)  NULL,
    `record_hash`    CHAR(64)     NULL COMMENT '行内容指纹，用于漂移检测',
    `created_at`     DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_two_spare_part_code` (`part_code`),
    KEY `idx_two_spare_avail` (`availability`, `data_as_of`),
    KEY `idx_two_spare_tenant` (`tenant_id`, `dept_id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci
  COMMENT = 'D49 备件库存只读查询（two 线，测试/夹具用途）';
