# D65 交付物①｜工作流执行状态机图（现算件）

生成时刻=2026-12-18 15:36:12　生成件=`docs/temp_docs/D65/D65StateDeliverables.java`　数据源=`WorkflowStateTransitions` 字节码现读（非手写转述）

统计口径：矩阵格数＝`MATRIX_CELLS`＝64（＝状态轴宽度 8 的平方）；合法边数＝对全部 64 格逐格调 `isLegal` 现算；开口行数＝`OPEN_ROWS`＝4；本件声明边数＝`LEGAL_EDGES`＝20。`assertClosed()` 已执行且未抛。

## 1. 状态轴（8 值封闭）

| seq | 枚举名 | `code()` | 终态 | 出边数 | 语义 |
|---|---|---|---|---|---|
| 1 | `CREATED` | `CREATED` | 否 | 4 | 状态行已建，尚未推进任何节点 |
| 2 | `RUNNING` | `RUNNING` | 否 | 7 | 正在 current_node 上执行 |
| 3 | `WAITING_INPUT` | `WAITING_INPUT` | 否 | 4 | 等待用户补充输入 |
| 4 | `WAITING_APPROVAL` | `WAITING_APPROVAL` | 否 | 5 | 已出草稿，等待审批 |
| 5 | `SUCCEEDED` | `SUCCEEDED` | 是 | 0 | AUDIT 步完成，正常收口 |
| 6 | `FAILED` | `FAILED` | 是 | 0 | 节点失败，携带 error_code |
| 7 | `CANCELLED` | `CANCELLED` | 是 | 0 | 调用方主动取消 |
| 8 | `EXPIRED` | `EXPIRED` | 是 | 0 | 执行超时或审批窗口失效 |

合计出边＝20（与声明值 20 同值）；非终态 4 枚、终态 4 枚；入口态＝`CREATED`（`seq`＝1）。

## 2. 8×8 邻接矩阵（行＝起点，列＝终点；✓＝合法，·＝非法）

列头别名（现算自 `mermaidIds()`）：S1＝CREATED、S2＝RUNNING、S3＝WAITING_INPUT、S4＝WAITING_APPROVAL、S5＝SUCCEEDED、S6＝FAILED、S7＝CANCELLED、S8＝EXPIRED。

| 起点＼终点 | S1 | S2 | S3 | S4 | S5 | S6 | S7 | S8 | 出边 |
|---|---|---|---|---|---|---|---|---|---|
| **S1 CREATED** | · | ✓ | · | · | · | ✓ | ✓ | ✓ | 4 |
| **S2 RUNNING** | · | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | 7 |
| **S3 WAITING_INPUT** | · | ✓ | · | · | · | ✓ | ✓ | ✓ | 4 |
| **S4 WAITING_APPROVAL** | · | ✓ | · | · | ✓ | ✓ | ✓ | ✓ | 5 |
| **S5 SUCCEEDED** | · | · | · | · | · | · | · | · | 0 |
| **S6 FAILED** | · | · | · | · | · | · | · | · | 0 |
| **S7 CANCELLED** | · | · | · | · | · | · | · | · | 0 |
| **S8 EXPIRED** | · | · | · | · | · | · | · | · | 0 |

矩阵读法：4 枚终态行恒全 `·`（出边恒空＝「终态不再推进」的结构保证）；唯一自环＝`S2 RUNNING → S2 RUNNING`；`S1 CREATED` 无自返边（重复建行由 `uk_two_workflow_state_run` 在库面拦，见 `db/boot-workflow-state.md` SM-B-5）。

## 3. 合法边清单（20 条，逐条现算）

1. `CREATED` → `RUNNING`
2. `CREATED` → `FAILED`
3. `CREATED` → `CANCELLED`
4. `CREATED` → `EXPIRED`
5. `RUNNING` → `RUNNING`
6. `RUNNING` → `WAITING_INPUT`
7. `RUNNING` → `WAITING_APPROVAL`
8. `RUNNING` → `SUCCEEDED`
9. `RUNNING` → `FAILED`
10. `RUNNING` → `CANCELLED`
11. `RUNNING` → `EXPIRED`
12. `WAITING_INPUT` → `RUNNING`
13. `WAITING_INPUT` → `FAILED`
14. `WAITING_INPUT` → `CANCELLED`
15. `WAITING_INPUT` → `EXPIRED`
16. `WAITING_APPROVAL` → `RUNNING`
17. `WAITING_APPROVAL` → `SUCCEEDED`
18. `WAITING_APPROVAL` → `FAILED`
19. `WAITING_APPROVAL` → `CANCELLED`
20. `WAITING_APPROVAL` → `EXPIRED`

## 4. Mermaid 图（`graph TD`，节点 id 取 `mermaidIds()` 别名 `S<seq>`）

```mermaid
graph TD
    S1["CREATED 状态行已建，尚未推进任何节点"]
    S2["RUNNING 正在 current_node 上执行"]
    S3["WAITING_INPUT 等待用户补充输入"]
    S4["WAITING_APPROVAL 已出草稿，等待审批"]
    S5["SUCCEEDED AUDIT 步完成，正常收口"]
    S6["FAILED 节点失败，携带 error_code"]
    S7["CANCELLED 调用方主动取消"]
    S8["EXPIRED 执行超时或审批窗口失效"]
    S1 --> S2
    S1 --> S6
    S1 --> S7
    S1 --> S8
    S2 --> S2
    S2 --> S3
    S2 --> S4
    S2 --> S5
    S2 --> S6
    S2 --> S7
    S2 --> S8
    S3 --> S2
    S3 --> S6
    S3 --> S7
    S3 --> S8
    S4 --> S2
    S4 --> S5
    S4 --> S6
    S4 --> S7
    S4 --> S8

```

别名映射（现算）：CREATED＝S1、RUNNING＝S2、WAITING_INPUT＝S3、WAITING_APPROVAL＝S4、SUCCEEDED＝S5、FAILED＝S6、CANCELLED＝S7、EXPIRED＝S8。

## 5. 与另两轴的边界（本代不动、不得混用）

| 轴 | 载体 | 取值面（现算） | 本代关系 |
|---|---|---|---|
| 执行状态轴（本代新增） | `WorkflowRunState`＋表 `two_workflow_state` | 8 值封闭 | 权威单点＝`WorkflowStateTransitions.LEGAL` |
| 业务阶段轴（D64 遗产） | `WorkflowStage` | 18 值（本代零改） | 正交 |
| 业务结论轴（D64 遗产） | `WorkflowVerdict` | 6 值（本代零改） | 正交 |
| 节点图（D64 遗产） | `WorkflowDefinition` | 8 节点／15 边（`EDGES` 现算） | 本代用 `current_node` 与之互检（SM-3 节点相邻闸） |
| 台账（D64 遗产） | `two_workflow_run` | 只追加、一次写 | 本代表为「当前位」，允许改写 `updated_at` |

## 6. 本件自证

- `WorkflowStateTransitions.assertClosed()`：执行未抛 ⇒ 无孤立态、无空出边开口态（终态除外）。
- 终态 4 行的出边集现算均为空集：SUCCEEDED=0、FAILED=0、CANCELLED=0、EXPIRED=0。
- 自环唯一存在处＝`RUNNING → RUNNING`（DEC-09 甲），由 `step_seq` 严格递增与 `current_node` 相邻闸共同限幅。
