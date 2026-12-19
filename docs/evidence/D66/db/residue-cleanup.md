# D66 遗留行清理探针（DEC-16 乙）　生成时刻=2026-12-19 19:31:18
# 目标表=two_ticket_approval　谓词=tenant_id LIKE 'two-fixture-%'　动作=仅 DELETE（单语句、无级联）
# 依据：D66 扫描件实测该表 41 行全部为 two-fixture- 前缀（阶段 B 盘点＝two-fixture-d54 23 行＋two-fixture-d55 18 行），零生产行；本探针仍逐值复核谓词外行数，禁把"应当全是夹具行"当既成事实。

== 连接 ==
产品 = MySQL 9.7.0-commercial
schema = ai_db　autocommit = true

== 前态（三口径分列） ==
总行数 = 41
谓词命中（夹具行） = 41
谓词外（禁动） = 0

== 谓词自证（分组明细） ==
  two-fixture-d54 -> 23 行
  two-fixture-d55 -> 18 行
  夹具行时间跨度 = 2026-12-07 15:48:42.424919 ~ 2026-12-08 11:17:52.240299，枚数=41

执行结果 = DELETE 影响 41 行（前态命中 41，两者必须相等）

== 后态对账 ==
总行数 = 0（前态 41）
谓词命中 = 0（必须 0 ⇒ 归零）
谓词外 = 0（前态 0，必须逐值相等＝零误删）

== 同库其它 two_ 表零改动复核 ==
  two_auth_principal = 0（阶段 B 基线 0 一致
  two_spare_part_stock = 0（阶段 B 基线 0 一致
  two_ticket_draft = 0（阶段 B 基线 0 一致
  two_vector_chunk_index = 8（阶段 B 基线 8 一致
  two_vector_index_task = 3（阶段 B 基线 3 一致
  two_workflow_run = 0（阶段 B 基线 0 一致
  two_workflow_state = 0（阶段 B 基线 0 一致
  two_mainline_step = 0（阶段 B 基线 0 一致

结论：本轮清理只触 two_ticket_approval 的 41 枚夹具行，谓词外零改动，其它 two_ 表零改动。
