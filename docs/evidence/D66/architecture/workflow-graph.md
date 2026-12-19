# D66 交付物①｜Workflow 主链图（节点轴×阶段轴，现算件）

生成时刻=2026-12-19 20:00:55　生成件=`docs/temp_docs/D66/D66Deliverables.java`　数据源＝`WorkflowDefinition`／`MainlinePhase`／`WorkflowContracts` 字节码现读　代次=`M6-Java-ds/D66`｜模块=`D66_AW_IODMP`｜包根=`com.zl.d66`

## 1. 三条轴的取值面（全部现算，禁转录历史数字）

| 轴 | 载体 | 取值面（现算） | 本代关系 |
|---|---|---|---|
| 节点轴（D64 遗产） | `WorkflowNode`＋`WorkflowDefinition` | 8 节点／15 边 | 主链按其行走，本代零改图结构 |
| 主链阶段轴（本代新增） | `MainlinePhase` | 5 值（`WIDTH`＝5） | 8 节点折叠为 5 阶段 |
| 业务阶段轴（D64 遗产） | `WorkflowStage` | 18 值（本代零改） | 逐步观测值 |
| 业务结论轴（D64 遗产） | `WorkflowVerdict` | 6 值（本代零改） | 逐步观测值 |
| 主链结果轴（本代新增） | `MainlineOutcome` | 9 值 | 由三轴派生，不落库 |
| 执行状态轴（D65 遗产） | `WorkflowRunState`＋表 `two_workflow_state` | 8 值／20 合法边 | DEC-14 乙：主链逐步联动（见交付物③ §4） |

## 2. 节点→阶段折叠表（现读 `MainlinePhase.foldTable()`）

| 阶段（seq） | `code()` | 语义 | 折叠节点（现读 `nodes(phase)`） | 节点序合计 |
|---|---|---|---|---|
| `INPUT_VALIDATE`（1） | `INPUT_VALIDATE` | 输入校验 | `AUTHZ`(1) | 1 |
| `INTENT_CLASSIFY`（2） | `INTENT_CLASSIFY` | 意图分类 | `CLASSIFY`(2) | 1 |
| `EVIDENCE_RETRIEVAL`（3） | `EVIDENCE_RETRIEVAL` | 证据检索 | `CONTEXT_LOAD`(3)／`RETRIEVE`(4) | 2 |
| `ANSWER_GENERATION`（4） | `ANSWER_GENERATION` | 答案生成 | `RISK_GATE`(5)／`EMIT`(6) | 2 |
| `GOVERNANCE`（5） | `GOVERNANCE` | 治理尾段 | `APPROVAL`(7)／`AUDIT`(8) | 2 |

折叠闭合自证：`assertTotalMapping()` 现调返回＝`OK`；各阶段节点数相加＝8，节点枚举枚数＝8，两轴同值（全覆盖且无重）。折叠为**单值**（一节点只属一阶段），故链上阶段序必单调——`isMonotonic` 即该不变量的在册判据。

## 3. Mermaid 主链图（`graph TD`，节点 id 用枚举名）

```mermaid
graph TD
    AUTHZ["1 鉴权｜INPUT_VALIDATE"]
    CLASSIFY["2 问题分类｜INTENT_CLASSIFY"]
    CONTEXT_LOAD["3 上下文装载｜EVIDENCE_RETRIEVAL"]
    RETRIEVE["4 证据检索｜EVIDENCE_RETRIEVAL"]
    RISK_GATE["5 风险判断｜ANSWER_GENERATION"]
    EMIT["6 回答或工单草稿｜ANSWER_GENERATION"]
    APPROVAL["7 审批｜GOVERNANCE"]
    AUDIT["8 审计落账｜GOVERNANCE"]
    AUTHZ --> CLASSIFY
    AUTHZ --> AUDIT
    CLASSIFY --> CONTEXT_LOAD
    CLASSIFY --> AUDIT
    CONTEXT_LOAD --> RETRIEVE
    CONTEXT_LOAD --> EMIT
    CONTEXT_LOAD --> AUDIT
    RETRIEVE --> RISK_GATE
    RETRIEVE --> EMIT
    RETRIEVE --> AUDIT
    RISK_GATE --> EMIT
    RISK_GATE --> AUDIT
    EMIT --> APPROVAL
    EMIT --> AUDIT
    APPROVAL --> AUDIT
```

读法：上表边集＝`WorkflowDefinition.EDGES` 现算的 15 条，**不是**本代新造；本代的增量是「阶段」注记（方括号内末段），它给出「确定性主流程」的五段骨架。

## 4. 主链六形制（现读 `WorkflowMainline` 在册步数常量）

| 链形制 | 步数（现读常量） | 常量名 |
|---|---|---|
| 全通过（有证据轨） | 7 | `CHAIN_HAPPY` |
| 越权拒答 | 2 | `CHAIN_DENIED` |
| 分类失败 | 3 | `CHAIN_CLASSIFY_FAILED` |
| 补参数澄清 | 5 | `CHAIN_CLARIFY` |
| 零命中 | 6 | `CHAIN_NO_EVIDENCE` |
| 工单草稿 | 8 | `CHAIN_DRAFT` |

口径：步数＝`MainlineResult.steps()` 长度（含收口 AUDIT 步），由 `WorkflowMainlineStructureTest` 逐链断言钉死；引擎侧步上限恒 `MainlineConfig.maxSteps` 默认 10（`WorkflowEngine` 另有一道 8 步硬闸，见交付物④ §3）。

## 5. 对外可见面（本代 16 项裁决的落点）

| 面 | 枚数（现算） | 依据 |
|---|---|---|
| 主链件（`workflow/mainline`，main 侧） | 16 | DEC-04 乙／05 乙／14 乙 |
| 行侧账表 | 1 枚（`two_mainline_step`，14 列） | DEC-06 乙 |
| 目录工具 | 9 枚（本代 +1：`query_workflow_mainline`） | DEC-13 乙 |
| 在册失败码 | 18 枚（本代 +2） | DEC-03 乙 |
| 主链专用码族 | 2 枚（本代净新增） | DEC-03 乙 |
