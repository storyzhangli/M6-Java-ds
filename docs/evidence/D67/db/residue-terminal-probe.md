# D67 终轮库面残留对账　生成时刻=2026-12-20 13:09:32
# 口径：只读 COUNT(*) 实测；合成数据谓词＝tenant_id LIKE 'two-fixture-%'

| 表名 | 全表行数 | 本代合成残留(two-fixture-) | 判读 |
|---|---|---|---|
| two_auth_principal | 0 | 0 | 零残留 |
| two_mainline_step | 0 | 0 | 零残留 |
| two_route_decision | 0 | 0 | 零残留 |
| two_spare_part_stock | 0 | 0 | 零残留 |
| two_ticket_approval | 0 | 0 | 零残留 |
| two_ticket_draft | 0 | 0 | 零残留 |
| two_vector_chunk_index | 8 | 无 tenant_id 列(N/A) | 零残留 |
| two_vector_index_task | 3 | 无 tenant_id 列(N/A) | 零残留 |
| two_workflow_run | 0 | 0 | 零残留 |
| two_workflow_state | 0 | 0 | 零残留 |

本代合成数据残留合计 = 0 行（期望 0）
two_ 表枚数 = 10（D67 建表前实测 9 枚，本代 +1 ⇒ 10 枚；无其它表增删）
