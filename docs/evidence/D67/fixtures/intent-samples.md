# 交付物②｜意图样例测试集（24 条，任务书要求 ≥20）

> D67「路由与业务分支」当日交付物 2/3　生成时刻=2026-12-20 13:08:58
>
> 全部数字由 `D67Deliverables` 现算自 `target/classes` 字节码与 `RouteFixture` 名册，未经人手转录；与 `RT-1`～`RT-M` 测试族同一入口，测试全绿等价于本件为真。

## 一、数据源与可复算性声明

- 唯一数据源：`src/test/java/com/zl/d67/workflow/route/RouteFixture.java` 的 `SAMPLES`（24 条）。本表由 `RouteFixture.decide()` 现算，与 `RT-2` 族参数化测试**同一入口**，故不存在「文档说一套、测试跑一套」。
- 判分权重：词锚命中一枚 +3（按「是否出现」计，同词重复不叠加）、事实轴 +2×权重、显式建单位 +4。档位线：HIGH 需 top≥4 且 margin≥2；MEDIUM 需 top≥2 且 margin≥1；否则 LOW。
- 身份五形（`RoutePrincipal.requirePresent(admin, deviceScopeOpen, writeAdmitted)`）：FULL=present/admin=true/scope=true/write=true；ADMIN_NO_SCOPE=present/admin=true/scope=false/write=true；USER=present/admin=false/scope=true/write=false；PLAIN=present/admin=false/scope=false/write=false；ANON=anon/admin=false/scope=false/write=false。
- 事实轴两形：`faultAndSymptom()`＝故障码＋现象两轴；`typeOnly()`＝仅设备类型一轴；`NO_FACTS`＝不注入提取器结论（传 null，验证纯词面路径）。

## 二、逐条名册（期望 vs 实判）

| ID | 输入文本 | 建单位 | 身份 | 事实轴 | 期望（分支／裁决／派发） | 实判分支 | 实判裁决 | 档位 | 派发 | top／次名 | margin | 命中锚 | 理由 | inputChars | 一致 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| S01 | 液压站漏油怎么处理 | 否 | FULL | 无(null) | KNOWLEDGE_QA／ANSWER／派 | KNOWLEDGE_QA | ANSWER | MEDIUM | 是 | 3／CLARIFY0 | 3 | 怎么处理 | [ANCHOR_HIT, GATE_OPEN] | 9 | ✓ |
| S02 | 这个故障码是什么原因 | 否 | FULL | 无(null) | KNOWLEDGE_QA／ANSWER／派 | KNOWLEDGE_QA | ANSWER | MEDIUM | 是 | 3／CLARIFY0 | 3 | 原因 | [ANCHOR_HIT, GATE_OPEN] | 10 | ✓ |
| S03 | 说明书里的装配步骤在哪页 | 否 | FULL | 无(null) | KNOWLEDGE_QA／ANSWER／派 | KNOWLEDGE_QA | ANSWER | HIGH | 是 | 6／CLARIFY0 | 6 | 步骤、说明 | [ANCHOR_HIT, GATE_OPEN] | 12 | ✓ |
| S04 | 点检方法与判定标准分别是什么 | 否 | FULL | 无(null) | KNOWLEDGE_QA／ANSWER／派 | KNOWLEDGE_QA | ANSWER | HIGH | 是 | 6／CLARIFY0 | 6 | 方法、标准 | [ANCHOR_HIT, GATE_OPEN] | 14 | ✓ |
| S05 | 冷却泵现在温度是多少度 | 否 | FULL | 无(null) | DEVICE_STATUS／ANSWER／派 | DEVICE_STATUS | ANSWER | HIGH | 是 | 6／CLARIFY0 | 6 | 多少度、温度是 | [ANCHOR_HIT, GATE_OPEN] | 11 | ✓ |
| S06 | 1 号机组还在跑吗 | 否 | FULL | 无(null) | DEVICE_STATUS／ANSWER／派 | DEVICE_STATUS | ANSWER | MEDIUM | 是 | 3／CLARIFY0 | 3 | 还在跑 | [ANCHOR_HIT, GATE_OPEN] | 9 | ✓ |
| S07 | 查一下机床当前的运行状态 | 否 | FULL | 无(null) | DEVICE_STATUS／ANSWER／派 | DEVICE_STATUS | ANSWER | MEDIUM | 是 | 3／CLARIFY0 | 3 | 状态 | [ANCHOR_HIT, GATE_OPEN] | 12 | ✓ |
| S08 | 3 号线的稼动和负载率各是多少 | 否 | FULL | 无(null) | DEVICE_STATUS／ANSWER／派 | DEVICE_STATUS | ANSWER | HIGH | 是 | 6／CLARIFY0 | 6 | 稼动、负载率 | [ANCHOR_HIT, GATE_OPEN] | 15 | ✓ |
| S09 | 我上周报的那张工单到哪一步了 | 否 | FULL | 无(null) | TICKET_QUERY／ANSWER／派 | TICKET_QUERY | ANSWER | MEDIUM | 是 | 3／CLARIFY0 | 3 | 工单 | [ANCHOR_HIT, GATE_OPEN] | 14 | ✓ |
| S10 | 查单 GX-2261 的处理进度 | 否 | FULL | 无(null) | TICKET_QUERY／ANSWER／派 | TICKET_QUERY | ANSWER | HIGH | 是 | 6／CLARIFY0 | 6 | 查单、进度 | [ANCHOR_HIT, GATE_OPEN] | 16 | ✓ |
| S11 | 历史工单里有几单已完成 | 否 | FULL | 无(null) | TICKET_QUERY／ANSWER／派 | TICKET_QUERY | ANSWER | HIGH | 是 | 6／CLARIFY0 | 6 | 历史工单、工单 | [ANCHOR_HIT, GATE_OPEN] | 11 | ✓ |
| S12 | 最近的维修记录里有没有这台 | 否 | FULL | 无(null) | TICKET_QUERY／ANSWER／派 | TICKET_QUERY | ANSWER | MEDIUM | 是 | 3／CLARIFY0 | 3 | 维修记录 | [ANCHOR_HIT, GATE_OPEN] | 13 | ✓ |
| S13 | 帮我建一张报修单 | 否 | FULL | 无(null) | TICKET_DRAFT／DEFER_TO_HUMAN／派 | TICKET_DRAFT | DEFER_TO_HUMAN | MEDIUM | 是 | 3／CLARIFY0 | 3 | 报修 | [ANCHOR_HIT, GATE_OPEN] | 8 | ✓ |
| S14 | 给这条产线开单 | 否 | FULL | 无(null) | TICKET_DRAFT／DEFER_TO_HUMAN／派 | TICKET_DRAFT | DEFER_TO_HUMAN | MEDIUM | 是 | 3／CLARIFY0 | 3 | 开单 | [ANCHOR_HIT, GATE_OPEN] | 7 | ✓ |
| S15 | 请按模板录入故障并生成工单 | 否 | FULL | 无(null) | TICKET_DRAFT／DEFER_TO_HUMAN／派 | TICKET_DRAFT | DEFER_TO_HUMAN | HIGH | 是 | 6／TICKET_QUERY3 | 3 | 工单、录入故障、生成工单 | [ANCHOR_HIT, GATE_OPEN] | 13 | ✓ |
| S16 | 先出个草稿我看看 | 否 | FULL | 无(null) | TICKET_DRAFT／DEFER_TO_HUMAN／派 | TICKET_DRAFT | DEFER_TO_HUMAN | MEDIUM | 是 | 3／CLARIFY0 | 3 | 草稿 | [ANCHOR_HIT, GATE_OPEN] | 8 | ✓ |
| S17 | 今天天气不错 | 否 | FULL | 无(null) | CLARIFY／CLARIFY／不派 | CLARIFY | CLARIFY | LOW | 否 | 0／CLARIFY0 | 0 | 无 | [NO_ANCHOR_HIT] | 6 | ✓ |
| S18 | 新建工单 | 否 | FULL | 无(null) | CLARIFY／CLARIFY／不派 | CLARIFY | CLARIFY | LOW | 否 | 3／TICKET_DRAFT3 | 0 | 工单、新建工单 | [ANCHOR_TIE] | 4 | ✓ |
| S19 | 新建工单 | 是 | FULL | 无(null) | TICKET_DRAFT／DEFER_TO_HUMAN／派 | TICKET_DRAFT | DEFER_TO_HUMAN | HIGH | 是 | 7／TICKET_QUERY3 | 4 | 工单、新建工单 | [ANCHOR_HIT, GATE_OPEN] | 4 | ✓ |
| S20 | 报修记录怎么查 | 否 | FULL | 无(null) | CLARIFY／CLARIFY／不派 | CLARIFY | CLARIFY | LOW | 否 | 3／TICKET_DRAFT3 | 0 | 报修、报修记录 | [ANCHOR_TIE] | 7 | ✓ |
| S21 | 空调不制冷，怎么处理并建单 | 否 | FULL | 无(null) | CLARIFY／CLARIFY／不派 | CLARIFY | CLARIFY | LOW | 否 | 3／TICKET_DRAFT3 | 0 | 建单、怎么处理 | [ANCHOR_TIE] | 13 | ✓ |
| S22 | 把机床状态和历史工单都看一下 | 否 | FULL | 无(null) | TICKET_QUERY／ANSWER／派 | TICKET_QUERY | ANSWER | HIGH | 是 | 6／DEVICE_STATUS3 | 3 | 历史工单、工单、状态 | [ANCHOR_HIT, GATE_OPEN] | 14 | ✓ |
| S23 | 这台又出情况了 | 否 | FULL | 有(EquipmentFacts) | KNOWLEDGE_QA／ANSWER／派 | KNOWLEDGE_QA | ANSWER | HIGH | 是 | 4／TICKET_DRAFT1 | 3 | 无 | [ANCHOR_HIT, GATE_OPEN] | 7 | ✓ |
| S24 | 机床有点不对劲 | 否 | FULL | 有(EquipmentFacts) | CLARIFY／CLARIFY／不派 | CLARIFY | CLARIFY | LOW | 否 | 1／CLARIFY0 | 1 | 无 | [LOW_MARGIN] | 7 | ✓ |

## 三、分布汇总（现算）

| 轴 | 分布 |
|---|---|
| 实判分支 | KNOWLEDGE_QA=5、DEVICE_STATUS=4、TICKET_QUERY=5、TICKET_DRAFT=5、CLARIFY=5 |
| 置信档位 | MEDIUM=9、HIGH=10、LOW=5 |
| 派发 | 派发 19 条／不派发 5 条 |
| 拒绝形 | 0 条（本名册身份全为 FULL，拒绝形由 `RT-4` 族另 10 例取证） |

- 一致条数 = 24／24（不一致清单=空集）。
- 名册自证（`RT-2-99` 同口径）：ID 无重复 = true；覆盖四枚业务分支 = true；覆盖三枚澄清理由 = 3/3 枚。
- `inputChars` 逐条与文本长度相等（`RT-2` 内置对账），故本列可直接用于 R6 落地面核算。

生成于 2026-12-20 13:08:58　现算器：`docs/temp_docs/D67/D67Deliverables.java`
