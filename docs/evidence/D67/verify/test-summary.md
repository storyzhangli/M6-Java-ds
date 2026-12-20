# D67 终轮测试汇总（现算自 surefire XML 与 mvn 日志）

> 生成时刻=2026-12-20 13:11　口径：`target/surefire-reports/*.xml` 逐件 `testcase` 计数；
> 与 `logs/D67/mvn-10-full-boot.txt` 的 summary 行互检。数字未经手工转录。

## 一、终轮总量（boot 全开：`D67_BOOT_RUN=true`）

| 项 | 值 | 取证 |
|---|---|---|
| 命令 | `mvn -o test`（工作目录 `D67/D67_AW_RABB`） | 日志头 |
| 结果 | BUILD SUCCESS，exit=0 | `mvn-10-full-boot.txt` |
| 总例数 | 520 | surefire summary 行 |
| 失败 | 0 | 同上 |
| 错误 | 0 | 同上 |
| 跳过 | 1 | 同上 |
| 测试类数 | 44 | 逐类 `-- in` 行计数 |
| 总耗时 | 01:42 min | 日志 `Total time` |

## 二、与前代基线的可加性对账（禁把不同口径混用）

| 轮次 | 环境 | 例数 | 失败 | 错误 | 跳过 | 说明 |
|---|---|---|---|---|---|---|
| `mvn-02` 基线 | boot 关（`D67_BOOT_RUN` 缺位） | 427 | 2 | 1 | 56 | 迁移后骨架原样，红项为 G1／G2（缺 freeze 清单）＋G8a（代次集断言含 D64） |
| `mvn-05` route 非 boot | boot 关 | 82 | 0 | 0 | 0 | 本代新增 8 类（RT-1/2/3/4/5/6/7/M） |
| `mvn-08` RT-B | boot 开 | 10 | 0 | 0 | 0 | 本代新增 1 类 |
| `mvn-10` 终轮 | boot 开 | 520 | 0 | 0 | 1 | 见下式 |

可加性核验：`427（基线）＋92（本代 9 类）＋1（ToolErrorSemanticsTest 因第 10 枚工具增臂）＝520` ✅ 逐类差分现算得出，非估。

新增类逐类例数：RT-1＝10、RT-2＝25、RT-3＝8、RT-4＝10、RT-5＝8、RT-6＝6、RT-7＝7、RT-M＝8、RT-B＝10（合计 92）。
被改既有类例数变化：`E 族｜错误语义跨面矩阵` 17 → 18（+1 臂，DEC-10 乙 第 10 枚工具入错误矩阵）。

## 三、唯一跳过项（如实登记，不得当通过）

`McpGenerationHygieneTest.previousModuleIsUntouched`（V5-G/H 族，G8b）——
该臂 `assumeTrue(D62 目录存在)`，而本仓骨架来自 `M5-Java-ds\D63` 迁移，仓内无 D62 目录，
故本臂为 **NOT RUN**（测试自身注释即写明"禁当通过"）。前代零删除证据另见
`docs/evidence/D67/verify/hygiene.md` 的工作树对账。

## 四、本代判据覆盖矩阵（当日交付物 ↔ 测试族 ↔ 证据件）

| 任务书判据 | 取证测试 | 证据件 |
|---|---|---|
| 路由表在册可用（五轨×闸×裁决×置信×绑定） | RT-1（10）、RT-M（8） | `contracts/route-table.md` §一/三/四/六 |
| ≥20 条意图样例测路由 | RT-2（24 参数化＋1 名册自证） | `fixtures/intent-samples.md` |
| 低置信度时澄清 | RT-3（8） | `contracts/route-table.md` §二、`verify/misclassification.md` §二 |
| 未授权分支被拦截 | RT-4（10）、RT-M（8） | `contracts/route-table.md` §四 |
| 误分类清单 | RT-6（6） | `verify/misclassification.md` |
| 判分确定性与可复现 | RT-5（8） | `architecture/route-graph.md` 节点契约列 |
| 台账表与写读面（DEC-08 乙） | RT-7（7）、RT-B（10） | `db/ddl-route-decision.md`、`db/boot-route-decision.md` |
| 第 10 枚工具与口径联动（DEC-10 乙） | RT-M、V5-G 族、M 族、E 族、N 族、B/D 族 | `freeze/freeze-manifest.json` |
| 原生接口回归（既有纪律） | N 族（25）、Z 族（18）、X 族（23） | 本件 §二 |

## 五、分包与分类明细（终轮 44 类，逐件取自 surefire XML 现算）

### 5.1 分包合计（`com.zl.d67.` 下）

| 包 | 类数 | 例数 | 本代关系 |
|---|---|---|---|
| `mcp` | 10 | 177 | 联动改 4 类枚数断言；E 族 17→18 |
| `tool.callback` | 1 | 25 | 联动改 7 处枚数断言 |
| `workflow` | 2 | 33 | 零改动 |
| `workflow.contract` | 1 | 9 | 零改动 |
| `workflow.mainline` | 10 | 99 | 联动改 1 类（ToolFace）＋入口插层 |
| `workflow.model` | 1 | 3 | 零改动 |
| `workflow.route` | 9 | **92** | **本代净新增**（含 boot 族 10） |
| `workflow.run` | 2 | 11 | 零改动 |
| `workflow.state` | 8 | 71 | 零改动 |
| 合计 | **44** | **520** | 520 = 177+25+33+9+99+3+92+11+71（现算自证） |

### 5.2 逐类例数

| 测试类 | 包 | 例数 |
|---|---|---|
| `McpGenerationHygieneTest` | mcp | 9 |
| `McpIdentityTableNameAuthorityTest` | mcp | 7 |
| `McpSurfaceExpansionTest` | mcp | 16 |
| `McpSurfaceNoSecondLogicTest` | mcp | 18 |
| `McpTransportCallFlowTest` | mcp | 24 |
| `McpUndeclaredCapabilityTest` | mcp | 42 |
| `McpV5FreezeGuardTest` | mcp | 13 |
| `McpV5WriteFaceBootTest` | mcp | 7 |
| `ToolErrorSemanticsTest` | mcp | 18 |
| `ToolSurfaceParityTest` | mcp | 23 |
| `NativeToolCallingRegressionTest` | tool.callback | 25 |
| `WorkflowDefinitionTest` | workflow | 24 |
| `WorkflowEngineTest` | workflow | 9 |
| `WorkflowContractsTest` | workflow.contract | 9 |
| `WorkflowMainlineBootTest` | workflow.mainline | 10 |
| `WorkflowMainlineChainTest` | workflow.mainline | 19 |
| `WorkflowMainlineDeterminismTest` | workflow.mainline | 12 |
| `WorkflowMainlineEntryTest` | workflow.mainline | 10 |
| `WorkflowMainlineHygieneTest` | workflow.mainline | 7 |
| `WorkflowMainlineLedgerTest` | workflow.mainline | 7 |
| `WorkflowMainlineNoToolDomainTest` | workflow.mainline | 4 |
| `WorkflowMainlineParityTest` | workflow.mainline | 8 |
| `WorkflowMainlineStructureTest` | workflow.mainline | 10 |
| `WorkflowMainlineToolFaceTest` | workflow.mainline | 12 |
| `WorkflowStateEnumTest` | workflow.model | 3 |
| `IntentSampleRoutingTest` | workflow.route | 25 |
| `RouteDecisionBootTest` | workflow.route | 10 |
| `RouteDeterminismTest` | workflow.route | 8 |
| `RouteHygieneTest` | workflow.route | 7 |
| `RouteLowConfidenceTest` | workflow.route | 8 |
| `RouteMainlineParityTest` | workflow.route | 8 |
| `RouteMisclassificationTest` | workflow.route | 6 |
| `RouteStructureTest` | workflow.route | 10 |
| `RouteUnauthorizedTest` | workflow.route | 10 |
| `WorkflowRunBootTest` | workflow.run | 5 |
| `WorkflowRunRecorderTest` | workflow.run | 6 |
| `WorkflowStateBootTest` | workflow.state | 8 |
| `WorkflowStateEventPolicyTest` | workflow.state | 8 |
| `WorkflowStateHygieneTest` | workflow.state | 8 |
| `WorkflowStateMachineConcurrencyTest` | workflow.state | 6 |
| `WorkflowStateMachineIllegalTest` | workflow.state | 14 |
| `WorkflowStateMachineLegalTest` | workflow.state | 10 |
| `WorkflowStatePoColumnTest` | workflow.state | 5 |
| `WorkflowStateTransitionsTest` | workflow.state | 12 |

（本节由 `target/surefire-reports/TEST-*.xml` 逐件求和生成，脚本输出留档
`docs/temp_docs/D67/_class_table.md`；原手写分族表因口径与 XML 不符已弃用。）

## 六、终轮覆盖性核验（防"改完没跑"）

- 口径：以 `logs/D67/mvn-10-full-boot.txt` 的 mtime（2026-12-20 13:05:49）为界，现扫 `D67/D67_AW_RABB/src` 全树文件 mtime。
- 结果：**终轮之后 src 树零改动件**（命中 0）⇒ 终轮 520／0F／0E／1skip 即最终源码状态的实测结论，不存在"改完未跑"的窗口。
- 该时点之后仅重生证据与文档件（`route-table／intent-samples／misclassification／route-graph／freeze-manifest／hygiene／test-summary` 与 `docs/proj_docs/D67` 两件），不影响判定。
- 重生后复跑：`mvn-11-freeze-regen.txt`＝V5-G 13 例＋RT-1 10 例，0F 0E，exit 0（清单文案修正的连带验证）。
