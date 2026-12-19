# D66 改动面自证（现扫件）

生成时刻=2026-12-19 20:23:07　生成件=`docs/temp_docs/D66/D66EvidencePack.ps1`　权威基线＝HEAD `e0b7a83`（`master`）

统计口径：字节＝`ReadAllBytes` 实长；行数＝按 LF 计的物理行（末行无换行不计空行）；CR／BOM 逐件实测；git 侧＝`status --porcelain -uall` ＋ `diff --numstat` 原值，未加工。

## 1. 新增件（本代净新增，未跟踪状态，逐件实测）

| # | 件（相对模块根） | 字节 | 行数 | CR | BOM | 角色 |
|---|---|---:|---:|---:|---|---|
| 1 | `D66/D66_AW_IODMP/src/main/java/com/zl/d66/tool/adapter/CatalogMainlineQueryAdapter.java` | 9687 | 201 | 0 | 否 | 第 9 枚工具适配器（DEC-13 乙） |
| 2 | `D66/D66_AW_IODMP/src/main/java/com/zl/d66/tool/port/MainlineQueryPort.java` | 1961 | 37 | 0 | 否 | 第 9 枚工具端口（DEC-13 乙） |
| 3 | `D66/D66_AW_IODMP/src/main/java/com/zl/d66/tool/port/model/MainlineQueryArgs.java` | 1292 | 20 | 0 | 否 | 第 9 枚工具出参件（DEC-13 乙） |
| 4 | `D66/D66_AW_IODMP/src/main/java/com/zl/d66/tool/port/model/MainlineQueryView.java` | 2822 | 57 | 0 | 否 | 第 9 枚工具出参件（DEC-13 乙） |
| 5 | `D66/D66_AW_IODMP/src/main/java/com/zl/d66/tool/port/model/MainlineStepView.java` | 1860 | 34 | 0 | 否 | 第 9 枚工具出参件（DEC-13 乙） |
| 6 | `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/mainline/MainlineClock.java` | 2604 | 68 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 7 | `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/mainline/MainlineConfig.java` | 3982 | 73 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 8 | `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/mainline/MainlineConfiguration.java` | 7868 | 128 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 9 | `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/mainline/MainlineDependencies.java` | 11894 | 180 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 10 | `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/mainline/MainlineOutcome.java` | 8168 | 168 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 11 | `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/mainline/MainlinePhase.java` | 9023 | 211 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 12 | `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/mainline/MainlineRequest.java` | 7684 | 136 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 13 | `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/mainline/MainlineResult.java` | 7614 | 209 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 14 | `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/mainline/MainlineState.java` | 12029 | 378 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 15 | `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/mainline/MainlineStepPO.java` | 4540 | 104 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 16 | `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/mainline/MainlineStepRecord.java` | 2884 | 59 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 17 | `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/mainline/MainlineStepRepository.java` | 2310 | 47 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 18 | `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/mainline/MybatisMainlineStepRepository.java` | 7062 | 150 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 19 | `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/mainline/WorkflowClarificationText.java` | 6267 | 115 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 20 | `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/mainline/WorkflowMainline.java` | 57353 | 1042 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 21 | `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/mainline/mapper/MainlineStepMapper.java` | 1315 | 25 | 0 | 否 | 行侧账 mapper（零自定义 SQL） |
| 22 | `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/model/MainlineReasonCode.java` | 3476 | 61 | 0 | 否 | 主链专用码族（DEC-03 乙 净新增） |
| 23 | `D66/D66_AW_IODMP/src/main/resources/db/schema-two-mainline-step.sql` | 5473 | 60 | 0 | 否 | 新表 DDL（DEC-06 乙，已执行并对账） |
| 24 | `D66/D66_AW_IODMP/src/main/resources/tool-catalog/schema/query_workflow_mainline.schema.json` | 1901 | 32 | 0 | 否 | 第 9 枚工具入参 schema（DEC-13 乙） |
| 25 | `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/mainline/MainlineFixture.java` | 25813 | 611 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 26 | `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/mainline/WorkflowMainlineBootTest.java` | 45274 | 789 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 27 | `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/mainline/WorkflowMainlineChainTest.java` | 26026 | 454 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 28 | `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/mainline/WorkflowMainlineDeterminismTest.java` | 17202 | 312 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 29 | `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/mainline/WorkflowMainlineEntryTest.java` | 17545 | 304 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 30 | `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/mainline/WorkflowMainlineHygieneTest.java` | 19373 | 377 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 31 | `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/mainline/WorkflowMainlineLedgerTest.java` | 17435 | 350 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 32 | `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/mainline/WorkflowMainlineNoToolDomainTest.java` | 9605 | 158 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 33 | `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/mainline/WorkflowMainlineParityTest.java` | 19286 | 308 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 34 | `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/mainline/WorkflowMainlineStructureTest.java` | 17140 | 289 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| 35 | `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/mainline/WorkflowMainlineToolFaceTest.java` | 26658 | 487 | 0 | 否 | 主链件（DEC-04 乙／05 乙／14 乙） |
| **合计（35 件）** |  | **422426** | **8034** | **0** | **0** |  |

枚数口径：main java **22** 件＋test java **11** 件＋resources **2** 件＝**35 件**；CR 总命中＝0、BOM 枚数＝0（线级 §6.5：自建件 LF＋UTF-8 无 BOM）。

## 2. 修改件（既有跟踪件，共 45 件）

| 件（相对仓库根） | +行 | −行 | 改动性质 | 授权来源 |
|---|---:|---:|---|---|
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/access/AccessConfiguration.java` | 0 | 1 | 迁移伪影回改（同包 import 与代次 token） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/e2e/E2eScenarioRunner.java` | 0 | 1 | 迁移伪影回改（同包 import 与代次 token） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/equipment/EquipmentChatService.java` | 141 | 187 | 生产入口改接主链：协作者 7→2，chatLocked 内零业务判定，澄清文案外提 | DEC-04 乙 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/knowledge/chunking/DocumentChunker.java` | 1 | 0 | 迁移伪影回改（同包 import 与代次 token） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/knowledge/table/TableRecordService.java` | 5 | 0 | 迁移伪影回改（同包 import 与代次 token） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/mcp/CatalogMcpToolSpecFactory.java` | 5 | 5 | EXPOSED_TOOLS 7→8＋两处 javadoc 口径 | DEC-13 乙 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/model/NonRetryableModelException.java` | 1 | 0 | 迁移伪影回改（同包 import 与代次 token） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/rerank/LocalLexicalReranker.java` | 0 | 3 | 迁移伪影回改（同包 import 与代次 token） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/rerank/RerankController.java` | 0 | 4 | 迁移伪影回改（同包 import 与代次 token） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/service/DeepSeekAiChatService.java` | 4 | 0 | 迁移伪影回改（同包 import 与代次 token） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/tool/config/ToolAssemblyConfiguration.java` | 51 | 1 | 新增 mainlineQueryPort bean＋executors 8→9＋双面执行器 | DEC-13 乙 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/WorkflowEngine.java` | 0 | 1 | 迁移伪影回改或口径联动 | DEC-10 乙／12 甲 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/contract/WorkflowContracts.java` | 11 | 2 | AUTHZ 失败集补 1 枚＋CLASSIFY／EMIT 补码＋EMIT 改码（同段注释说明） | DEC-03 乙＋05 乙 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/model/WorkflowFailureCode.java` | 25 | 7 | 16→18 扩枚（INTENT_CLASSIFY_FAILED seq17／MODEL_TIMEOUT seq18）＋封闭枚举自检 | DEC-03 乙 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/run/TwoWorkflowRunPO.java` | 0 | 1 | 迁移伪影回改（同包冗余 import／javadoc 代次归因／author 位） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/state/MybatisWorkflowStateRepository.java` | 1 | 1 | 迁移伪影回改（同包冗余 import／javadoc 代次归因／author 位） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/state/WorkflowRunState.java` | 2 | 4 | 迁移伪影回改（同包冗余 import／javadoc 代次归因／author 位） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/state/WorkflowStateEventPolicy.java` | 1 | 1 | 迁移伪影回改（同包冗余 import／javadoc 代次归因／author 位） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/state/WorkflowStateMachine.java` | 3 | 3 | 迁移伪影回改（同包冗余 import／javadoc 代次归因／author 位） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/state/WorkflowStatePO.java` | 1 | 2 | 迁移伪影回改（同包冗余 import／javadoc 代次归因／author 位） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/state/WorkflowStateRecorder.java` | 1 | 3 | 迁移伪影回改（同包冗余 import／javadoc 代次归因／author 位） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/state/WorkflowStateRepository.java` | 1 | 4 | 迁移伪影回改（同包冗余 import／javadoc 代次归因／author 位） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/state/WorkflowStateTransitions.java` | 1 | 1 | 迁移伪影回改（同包冗余 import／javadoc 代次归因／author 位） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/main/java/com/zl/d66/workflow/state/mapper/TwoWorkflowStateMapper.java` | 1 | 1 | 迁移伪影回改（同包冗余 import／javadoc 代次归因／author 位） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/main/resources/tool-catalog/permission-side-effect-matrix.json` | 30 | 3 | v8→v9：第 9 行（租户轴＋跨租户处置在册） | DEC-13 乙 |
| `D66/D66_AW_IODMP/src/main/resources/tool-catalog/tool-catalog.json` | 21 | 2 | v8→v9：第 9 枚条目＋notes v9 段（ConvertFrom-Json 自证） | DEC-13 乙 |
| `D66/D66_AW_IODMP/src/test/java/com/zl/d66/mcp/McpGenerationHygieneTest.java` | 10 | 4 | G8a 代次集判据改 [D64,D65,D66]；前代代号残留文案改判 | DEC-12 甲 |
| `D66/D66_AW_IODMP/src/test/java/com/zl/d66/mcp/McpSurfaceExpansionTest.java` | 9 | 8 | 工具扩枚的连带口径改判（枚数／名集／入参夹具） | DEC-13 乙 |
| `D66/D66_AW_IODMP/src/test/java/com/zl/d66/mcp/McpTransportCallFlowTest.java` | 17 | 9 | 工具扩枚的连带口径改判（枚数／名集／入参夹具） | DEC-13 乙 |
| `D66/D66_AW_IODMP/src/test/java/com/zl/d66/mcp/McpV5WriteFaceBootTest.java` | 5 | 4 | 工具扩枚的连带口径改判（枚数／名集／入参夹具） | DEC-13 乙 |
| `D66/D66_AW_IODMP/src/test/java/com/zl/d66/mcp/ToolErrorSemanticsTest.java` | 3 | 3 | 工具扩枚的连带口径改判（枚数／名集／入参夹具） | DEC-13 乙 |
| `D66/D66_AW_IODMP/src/test/java/com/zl/d66/tool/ToolSurfaceFixture.java` | 8 | 1 | 工具扩枚的连带口径改判（枚数／名集／入参夹具） | DEC-13 乙 |
| `D66/D66_AW_IODMP/src/test/java/com/zl/d66/tool/callback/NativeToolCallingRegressionTest.java` | 15 | 14 | 工具扩枚的连带口径改判（枚数／名集／入参夹具） | DEC-13 乙 |
| `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/WorkflowDefinitionTest.java` | 1 | 1 | 迁移伪影回改（同包冗余 import／javadoc 代次归因／author 位） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/contract/WorkflowContractsTest.java` | 2 | 2 | AUTHZ 失败集补 1 枚＋CLASSIFY／EMIT 补码＋EMIT 改码（同段注释说明） | DEC-03 乙＋05 乙 |
| `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/model/WorkflowStateEnumTest.java` | 13 | 7 | 迁移伪影回改（同包冗余 import／javadoc 代次归因／author 位） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/run/WorkflowRunBootTest.java` | 2 | 2 | 迁移伪影回改（同包冗余 import／javadoc 代次归因／author 位） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/state/WorkflowStateBootTest.java` | 16 | 4 | 迁移伪影回改（同包冗余 import／javadoc 代次归因／author 位） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/state/WorkflowStateEventPolicyTest.java` | 2 | 1 | 迁移伪影回改（同包冗余 import／javadoc 代次归因／author 位） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/state/WorkflowStateHygieneTest.java` | 2 | 2 | 迁移伪影回改（同包冗余 import／javadoc 代次归因／author 位） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/state/WorkflowStateMachineConcurrencyTest.java` | 6 | 2 | 迁移伪影回改（同包冗余 import／javadoc 代次归因／author 位） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/state/WorkflowStateMachineIllegalTest.java` | 1 | 1 | 迁移伪影回改（同包冗余 import／javadoc 代次归因／author 位） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/state/WorkflowStateMachineLegalTest.java` | 1 | 1 | 迁移伪影回改（同包冗余 import／javadoc 代次归因／author 位） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/state/WorkflowStatePoColumnTest.java` | 8 | 2 | 迁移伪影回改（同包冗余 import／javadoc 代次归因／author 位） | DEC-10 乙 |
| `D66/D66_AW_IODMP/src/test/java/com/zl/d66/workflow/state/WorkflowStateTransitionsTest.java` | 6 | 2 | 迁移伪影回改（同包冗余 import／javadoc 代次归因／author 位） | DEC-10 乙 |
| **合计（45 件）** | **434** | **308** |  |  |

读法：`+行`／`−行` 取 `git diff --numstat` 原值（未合并 add/add、未忽略空白）；本表与 §1 口径互斥（同一件不会同时出现两处）。改动性质是按路径与实测 diff 内容归类的结论，逐件差异用 `git diff -- <件>` 复核。

## 3. 落盘目录件数（现扫）

- `docs\proj_docs\D66`＝**2 件／26377 字节**
- `docs\evidence\D66`＝**74 件／130285 字节**
- `docs\temp_docs\D66`＝**125 件／769384 字节**
- `logs\D66`＝**54 件／1579245 字节**

## 4. 未触碰面自证

- git `status --porcelain -uall` 全仓共 210 条：`M`＝45 件、`??`＝165 条、其它状态位（`D`／`R`／`A`）＝**0 条** ⇒ 零删除、零改名、零暂存。
- 前代目录零改动：`git status --porcelain -uall -- D65 D64`＝**0 条**。
- 另一仓 `M5-Java-ds` 工作区改动＝0 条（本轮零写入）。
- HEAD 仍＝`e0b7a836d5936c1390a935123cb03ed581841c6c`（`master`）⇒ **零 commit／零 push／零 stash**（DEC-15 甲）。
- `pom.xml` 命中改动＝0 条；`application*.yml` 命中＝0 条 ⇒ 零依赖变更、零配置面变更（含 `app.tool.enabled` 默认值未被改，见 §6）。

## 5. 库面改动（DEC-06 乙／16 乙 授权项）

- 新建 `ai_db.two_mainline_step`：14 列／`PRIMARY`＋`uk_two_mainline_step_run_seq`＋3 枚二级索引（索引名去重 5）／`utf8mb4_0900_ai_ci`，前后对账见 `db/ddl-mainline-step.md`；终轮后 `COUNT(*)`＝0 见 `verify/residue-after-terminal-boot.md`。
- 清理 `two_ticket_approval` 41 枚前代 `two-fixture-` 遗留行：前态 41/41/0 → 影响 41 → 后态 0/0/0，其余 8 表逐值一致，见 `db/residue-cleanup.md`。
- 表总数 57→58；`two_` 前缀 8→9 枚；既有表列面与索引零漂移。

## 6. 本代发现的启动面回归与处置（非计划内，boot 臂实测逼出）

终轮 boot 臂首跑（`logs/D66/mvn-48-terminal-full-boot.txt`，412 例／1F／2E）暴露：入口改接后主链把工具域三件（`ToolCatalog`／`WorkflowRiskAdvisory`／`ToolCallLedger`）作为装配期硬依赖，而 `app.tool.enabled` 在 `application.yml` L465 的实测默认值是 `false` ⇒ **默认配置下 `equipmentChatController → equipmentChatService → workflowMainline → mainlineDependencies` 整链 `NoSuchBeanDefinitionException`，服务无法启动**。D65 入口对工具域零依赖（实测其构造器 7 位全在非工具包），故这是本代引入的回归，不是环境噪声。

处置（三处，均在本代授权射程内）：① `MainlineDependencies` 取消 `catalog`／`riskAdvisory`／`ledger` 的 `requireNonNull`，`mandatorySize()` 由 `size()-3` 改 `size()-6`；② `MainlineConfiguration` 改经 `ObjectProvider` 单点解析并按 catalog 在位性构造投影，撤销 `workflowRiskAdvisory` bean；③ `WorkflowMainline` 的 N5／N8 增加「缺席」分支——N5 判「核验不适用」且**不记** `catalogLookup`，N8 跳过文件台账位但行侧账与状态轴照写，两条均 WARN 留痕。**未修改** `application.yml` 任何默认值，也未放宽 WF-B／SM-B 的 `app.tool.enabled=false` 测试形状（改代码而非改测试绕红）。新增 ML-12 族 4 例钉住该形制（`logs/D66/mvn-50-ml7-11-12.txt` 23/23）。

对外可见后果登记进任务书 §16：工具域关闭时设备对话仍可用，但风险档核验与文件台账不可用——这是把「未部署」与「越权」分开表达的必然结论。

## 7. 件数与包面（现扫）
- `src` 下 java 件合计 **543** 件（main＋test 现扫）；`com.zl.d66` 一级包 **23** 枚。
- 本代测试族（ML-1…ML-12 与 ML-B）逐类计数见 `verify/test-report.md` §3；冻结面（mcp 包 15 件六轴）见 `freeze/freeze-manifest.json`。
