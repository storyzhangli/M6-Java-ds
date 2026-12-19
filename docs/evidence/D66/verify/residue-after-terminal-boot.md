# D66 终轮后库面残留核验（现探针件）

生成时刻=2026-12-19 20:23:07　探针＝`docs/temp_docs/D66/D66SqlProbe.java`（只读，内置非 SELECT 拒执行闸）　SQL 册＝`docs/temp_docs/D66/residue-terminal.sql`（17 条，逐条一行）　原始输出副本＝`db/residue-terminal-probe.md`

探针时刻在 `logs/D66/mvn-51-terminal-final.txt`（boot 全开、427 例全绿）**之后**；连接目标 `jdbc:mysql://127.0.0.1:3306/ai_db`，产品 `MySQL 9.7.0-commercial`；凭据经用户级环境变量注入，值不入本件。

## 1. 逐项结果（探针原值）

| 探针项 | 实值 | 判定 |
|---|---|---|
| `tables_total` | `58` | 既有面：表总数 58（D65 终态 57，增量＝本代新建 1 枚） |
| `two_tables_count` | `9` | 既有面：two_ 前缀 9 枚（D65 终态 8） |
| `two_tables_list` | `two_auth_principal,two_mainline_step,two_spare_part_stock,two_ticket_approval,two_ticket_draft,two_vector_chunk_index,tw…` | 既有面基线值（本轮零改） |
| `two_mainline_step_rows` | `0` | PASS＝本代行侧账零残留 |
| `two_mainline_step_fixture` | `0` | PASS＝夹具谓词零命中 |
| `two_workflow_state_rows` | `0` | PASS（D65 表亦零残留） |
| `two_workflow_state_fixture` | `0` | PASS |
| `two_workflow_run_rows` | `0` | PASS（D64 表亦零残留） |
| `two_workflow_run_fixture` | `0` | PASS |
| `two_ticket_approval_rows` | `0` | PASS＝DEC-16 乙 清理后保持归零 |
| `two_auth_principal_rows` | `0` | 既有面基线值（本轮零改） |
| `two_ticket_draft_rows` | `0` | 既有面基线值（本轮零改） |
| `two_spare_part_stock_rows` | `0` | 既有面基线值（本轮零改） |
| `two_vector_chunk_index_rows` | `8` | 既有业务行未触碰（与建表前同值） |
| `two_vector_index_task_rows` | `3` | 既有业务行未触碰（与建表前同值） |
| `mainline_step_columns` | `14` | PASS＝与 DDL 声明序 14 列同值 |
| `mainline_step_indexes` | `5` | PASS＝PRIMARY＋uk＋3 枚二级索引 |

## 2. 结论

- **PASS**：本代全部写面（`two_mainline_step` 行侧账、状态轴联动、`two-fixture-` 合成夹具）在 boot 族收尾清理后归零，终轮后复探针同值 0；既有 `two_` 表逐项与前态一致（`two_vector_chunk_index`＝8、`two_vector_index_task`＝3 为在册业务数据，未触碰）。
- 表结构与 `db/ddl-mainline-step.md` 建表时实测完全一致（14 列／5 枚索引名），终轮未发生 DDL 漂移；`two_ticket_approval` 保持 0 行（41 枚遗留行清理见 `db/residue-cleanup.md`）。
- 本探针只读：首次提交把多条语句写成跨行单语句时，`D66SqlProbe` 直接抛「拒绝非只读语句」——该闸有效性顺带取得证据。
- **NOT RUN**：PG 向量面残留核验（本代主链零 PG 写面，无可残留对象）；PG 侧数据仅作只读盘点，见 `docs/temp_docs/D66/db-pg-phase1.md`／`db-pg-phase2.md`。
