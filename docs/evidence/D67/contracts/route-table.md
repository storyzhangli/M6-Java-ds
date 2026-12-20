# 交付物①｜路由表（分支×闸×裁决×置信×绑定工具×台账列轴）

> D67「路由与业务分支」当日交付物 1/3　生成时刻=2026-12-20 13:08:58
>
> 全部数字由 `D67Deliverables` 现算自 `target/classes` 字节码与 `RouteFixture` 名册，未经人手转录；与 `RT-1`～`RT-M` 测试族同一入口，测试全绿等价于本件为真。

## 一、五轨主表（现算自 `RouteBranch`／`RouteAnchors`／`RouteCatalogBindings`／`RouteFixture.SAMPLES`）

| # | 分支码 | 中文轨名 | 闸位 | 拒绝因码（既有枚举） | 放行裁决 | 可执行体 | 绑定工具（在册名） | 词锚枚数 | 事实轴（加权） | 样例命中数 |
|---|---|---|---|---|---|---|---|---|---|---|
| 1 | KNOWLEDGE_QA | 知识问答 | CONTEXT | TOOL_DENIED_CONTEXT | ANSWER | 有 | search_fault_manual | 14 | SYMPTOM×2、FAULT_CODE×2 | 5 |
| 2 | DEVICE_STATUS | 设备状态 | SCOPE | TOOL_DENIED_SCOPE | ANSWER | 有 | get_device_status | 13 | STATE×2 | 4 |
| 3 | TICKET_QUERY | 工单查询 | ROLE | TOOL_DENIED_ROLE | ANSWER | 有 | query_ticket、get_ticket_detail | 11 | 无 | 5 |
| 4 | TICKET_DRAFT | 工单草稿 | WRITE | TOOL_SIDE_EFFECT_FORBIDDEN | DEFER_TO_HUMAN | 有 | create_ticket_draft | 12 | DEVICE_TYPE×1、FAULT_CODE×1 | 5 |
| 5 | CLARIFY | 澄清兜底 | NONE | —（无拒绝码） | CLARIFY | 无（结构上零执行体） | —（空集，在册非漏配） | 0 | 无 | 5 |

- 统计口径：样例行数＝实判分支计数（非期望分支计数），二者在 §二 的 24/24 对账里已证相同；五轨合计=24 条。
- `CLARIFY` 的词锚枚数实测为 0——兜底轨无锚是「低置信零执行体」的第二重结构保证（`RT-1-02` 钉此条）；四枚业务分支的锚集合计 50 枚。
- 全表词锚合计 =50 枚（DEC-06 乙：本代不复制设备名与现象词，只保意图动词锚；事实轴一律取 `EquipmentFacts` 的只读投影，零新词表）。

## 二、置信档位与理由码（整数阈值，禁浮点——DEC-04 甲）

| 档位 | 判据 | 常量现值 | 是否必须澄清 | 样例实测条数 |
|---|---|---|---|---|
| HIGH | topScore≥4 且 margin≥2 | TOP_MEDIUM=2、MARGIN_MEDIUM=1、TOP_HIGH=4、MARGIN_HIGH=2 | 否 | 10 |
| MEDIUM | topScore≥2 且 margin≥1（未达 HIGH） | TOP_MEDIUM=2、MARGIN_MEDIUM=1、TOP_HIGH=4、MARGIN_HIGH=2 | 否 | 9 |
| LOW | 两条件均未达 ⇒ 必落 CLARIFY | TOP_MEDIUM=2、MARGIN_MEDIUM=1、TOP_HIGH=4、MARGIN_HIGH=2 | 是 | 5 |

三枚澄清理由码（`IntentRouter` 在册常量，实测命中数现算）：

| 理由码 | 触发条件 | 实测命中样例 |
|---|---|---|
| NO_ANCHOR_HIT | 四轨词锚与事实轴全部零命中 | S17 |
| LOW_MARGIN | 有命中但 top/margin 双不达 MEDIUM 线 | S24 |
| ANCHOR_TIE | 最高分并列（margin=0）或分数不达线 | S18、S20、S21 |

## 三、决策顺序与不变量（结构事实，非运行期约定）

固定三段，**先判置信、再判权限**（RT-3-09／RT-4 族取证）：

1. 打分（`IntentScorer`：词锚按「是否出现」计分，同词重复只算一枚；并列按 `BUSINESS_BRANCHES` 声明序取先者）
2. 置信（`RouteConfidence`：LOW ⇒ 直接落 `CLARIFY`，权限轴不再参与）
3. 权限（`RouteAuthorization`：按闸位取身份投影；`IntentRouter` 不注入任何执行体端口）

现算的码轴集合：

- 放行裁决去重集 = [ANSWER, DEFER_TO_HUMAN, CLARIFY]（REFUSE／CONFLICT 属主链出口，本代零用）。
- 拒绝因码集 = [TOOL_DENIED_CONTEXT, TOOL_DENIED_SCOPE, TOOL_DENIED_ROLE, TOOL_SIDE_EFFECT_FORBIDDEN]（4 枚，全部为既有 `WorkflowFailureCode`；本代枚举长度 18 值，**零扩枚**）。
- 裁决枚举长度 = 6 值，**零扩枚**。
- 决策不变量 6 条（`RouteDecision` 构造期自检）：低置信不落业务轨／拒绝必带在册码／非拒绝不得带码／派发等价于「业务轨∧非拒绝」／兜底轨裁决恒 CLARIFY／理由集非空当且仅当落兜底或拒绝轨。

## 四、闸 × 身份实测矩阵（每条都是真调用，非推定）

| 分支（代表样例） | FULL(管理·有范围·可写) | ADMIN_NO_SCOPE | USER(普通·有范围·不可写) | PLAIN | ANON |
|---|---|---|---|---|---|
| KNOWLEDGE_QA（S01） | 派发／ANSWER | 派发／ANSWER | 派发／ANSWER | 派发／ANSWER | 拦／DENIED／TOOL_DENIED_CONTEXT |
| DEVICE_STATUS（S05） | 派发／ANSWER | 拦／DENIED／TOOL_DENIED_SCOPE | 派发／ANSWER | 拦／DENIED／TOOL_DENIED_SCOPE | 拦／DENIED／TOOL_DENIED_CONTEXT |
| TICKET_QUERY（S09） | 派发／ANSWER | 派发／ANSWER | 拦／DENIED／TOOL_DENIED_ROLE | 拦／DENIED／TOOL_DENIED_ROLE | 拦／DENIED／TOOL_DENIED_CONTEXT |
| TICKET_DRAFT（S13） | 派发／DEFER_TO_HUMAN | 派发／DEFER_TO_HUMAN | 拦／DENIED／TOOL_SIDE_EFFECT_FORBIDDEN | 拦／DENIED／TOOL_SIDE_EFFECT_FORBIDDEN | 拦／DENIED／TOOL_DENIED_CONTEXT |
| CLARIFY（S17） | 拦／CLARIFY | 拦／CLARIFY | 拦／CLARIFY | 拦／CLARIFY | 拦／CLARIFY |

- 代表样例的选取规则：该分支在 `SAMPLES` 名册里的首条（可复算，禁手挑有利样例）。
- `RouteGate.requiresIdentity()` 现算：[NONE=false, CONTEXT=true, SCOPE=true, ROLE=true, WRITE=true]（`NONE` 是唯一免身份档，对应兜底轨）。

## 五、判定台账 `two_route_decision` 列轴（14 列，DEC-08 乙）

| # | 列名 | 类型 | 空否 | 默认 | 语义 |
|---|---|---|---|---|---|
| 1 | id | BIGINT | NO | — | 自增主键，仅物理序 |
| 2 | decision_id | VARCHAR(64) | NO | — | 行标识，RTD-＋32 位十六进制（与 WFS- 前缀互斥） |
| 3 | trace_id | VARCHAR(64) | NO | — | 与工具台账／步序台账同轴，一次请求一条判定（唯一键） |
| 4 | tenant_id | VARCHAR(64) | NO | — | 服务端身份租户，禁自报 |
| 5 | session_id | VARCHAR(64) | NO | 空串'' | 会话关联，无会话写空串 |
| 6 | branch_code | VARCHAR(32) | NO | — | RouteBranch 枚举名（5 值封闭） |
| 7 | confidence_code | VARCHAR(16) | NO | — | RouteConfidence 枚举名（3 值封闭，可由分值反推） |
| 8 | verdict_code | VARCHAR(32) | NO | — | WorkflowVerdict 枚举名（既有 6 值，零扩枚） |
| 9 | failure_code | VARCHAR(48) | NO | 空串'' | 拒绝因码（既有 18 值），无失败写空串 |
| 10 | top_score | INT | NO | 0 | 主名分支累计分（整数） |
| 11 | margin | INT | NO | 0 | 对次名领先枚数；与档位可互算 |
| 12 | anchor_count | INT | NO | 0 | 命中意图动词锚枚数（去重，不落锚词） |
| 13 | input_chars | INT | NO | 0 | 本轮文本字符数（R6 落地面，零原文） |
| 14 | decided_at | DATETIME(6) | NO | — | 判定时刻（调用方时钟注入，只追加不改写） |

写侧语义（与 D66 主链步序表刻意不同，理由在册）：

- 同 `trace_id` 重复判定：八列全等 ⇒ 返回 0（幂等，不产生第二行）；任一列不等 ⇒ 抛冲突，禁覆盖。
- 无失败写空串 `''`（禁「无」／NA）；无会话写空串。
- **不落任何文本**：原文、命中锚词、理由文本均不入库，只落 `anchor_count`／`input_chars` 两个整数事实（R6）。
- `dispatched` 刻意不是库列，而是出参派生值（业务分支 ∧ 非拒绝），避免同一事实两处权威。
- 库面实测（见 `evidence/D67/db/ddl-route-decision.md`）：14 列、5 索引（PRIMARY＋2 唯一键＋2 二级）、collation `utf8mb4_0900_ai_ci`、建表后 0 行。

## 六、与既有四面的同轴结论（`RT-M` 族 8 例逐条取证）

| 面 | 在册值（现算） | 本代动作 | 结论 |
|---|---|---|---|
| 工具目录 | 10 枚（catalogVersion=v10） | 新增第 10 枚只读 `query_route_decision` | 目录／矩阵／MCP 三处同步升枚 |
| MCP 暴露 | 9 枚 | 写面唯一枚不在暴露面 | 10−1=9 关系式成立 |
| 失败码枚举 | 18 值 | 零扩枚（5 档闸全部映射到既有码） | 台账列宽实测可容最长码 |
| 裁决枚举 | 6 值 | 零扩枚 | 五轨放行裁决只占 3 枚 |
| 主链 | 六枚链长常量 7/2/3/5/6/8、场景白名单 2 枚、依赖 20 位、契约 8 行 | 零改动 | 路由层在主链**之前**，不并入节点轴 |
| 状态机（D65） | `WFS-` 前缀判定式 | 路由行标识用 `RTD-` | 两轴互斥：`RUN_ID_PATTERN` 不认 `RTD-`（RT-M-05） |
| 步序台账（D66） | `two_mainline_step` 14 列 | 本表新增 7 列、去掉 7 列 | 差异逐项有意（RT-M-06），共用 7 列同轴 |

生成于 2026-12-20 13:08:58　现算器：`docs/temp_docs/D67/D67Deliverables.java`
