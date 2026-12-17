# D64 裁决登记、连带面台账与差异回写

生成时刻=2026-12-17 16:58　仓库=`M6-Java-ds`　基线 HEAD=`8432cbd D64 项目基础骨架`

本件是三份登记的合一：**用户裁决如何落地**、**为落地必须撞哪些在册件**、**实装与任务书叙述哪里不同轴**。目的只有一个——验收时不需要翻聊天记录就能核对"授权 ↔ 改动 ↔ 证据"三向闭环。

## 1. 十四项裁决的执行情况

| 裁决 | 用户选项 | 落地形态 | 证据位置 | 判定 |
|---|---|---|---|---|
| DEC-01 | 甲 | 工作流为**受控 DAG＋纯函数引擎**，节点动作由外部 `NodeDecider` 注入；引擎不持仓储、不自动落账 | `WorkflowEngine#run:148`、`WorkflowRunRepository` javadoc、WF-3a 9 例 | PASS |
| DEC-02 | 乙 | **8 节点**（鉴权→分类→上下文装载→证据检索→风险判断→回答/草稿→审批→审计），非任务书 §4 的 6 节点 | `WorkflowNode`（8 枚）、`architecture\workflow-graph.md` | PASS（差异见 §3-1） |
| DEC-03 | 甲 | 状态枚举采**封闭映射**（零新增状态词），枚名实为 `WorkflowVerdict`（非 `WorkflowState`） | `contracts\state-enum-draft.md`、WF-3b 3 例 | PASS（差异见 §3-2） |
| DEC-04 | 甲 | 本代只出设计与只读扩面，不引入新写侧业务 | 本代写侧仅 `two_workflow_run`（观测台账） | PASS |
| DEC-05 | 甲 | 拒绝轨一律直落 AUDIT，不进业务读 | `TRANSITIONS` 表 DENIED 列全 AUDIT；WF-1 S77–S83 | PASS |
| DEC-06 | 甲 | 基线红项按"补资产"处置，freeze 清单在全源码落定后现算 | `freeze\freeze-manifest.json`（15 件／7 工具）、mvn-14→mvn-15 | PASS |
| DEC-07 | 甲 | 在册行为矩阵不改语义，只做枚数／名单连带（本件 §2 全量登记） | `git diff -U0` hunk 清单 | PASS（张力见 §2） |
| DEC-08 | 乙 | D61 残留键改名（env 占位符与路径）在本代一并做 | `application.yml` 4 hunk／6 键、`pom.xml` 2 hunk | PASS |
| DEC-09 | 乙 | N5 风险判断以只读工具 `assess_request_risk` 扩到 MCP 面（第 7 枚），转调判定、零复制 | `tool\port\RequestRiskPort`＋`CatalogRiskAdvisoryAdapter`、M 族 16 例、B/D 帧 `42-call-assess_request_risk.json` | PASS |
| DEC-10 | 甲 | 真容器／真库 boot 轮实跑（`D64_BOOT_RUN=true`） | mvn-13（36 例）、mvn-15（终轮 256 例） | PASS |
| DEC-11 | 乙 | 新建 `two_workflow_run` 一张表＋`two-fixture-` 合成数据＋当代清理归零 | `db\ddl-workflow-run.md`、`db\boot-workflow-run.md`、`db\residue-after-boot.md` | PASS |
| DEC-12 | 乙 | 轨迹面采"只追加"类型约束（接口无 update/delete），清理谓词留在验证件 | `WorkflowRunRepository` 接口面、`WorkflowRunRecorderTest.S107` | PASS |
| DEC-13 | 乙 | 文档两件＋证据分区归档，不产 Word/PPT/HTML | `docs\proj_docs\D64\*`、`docs\evidence\D64\**` | PASS |
| DEC-14 | 甲 | 零 commit／零 push／零删除；临时件全部保留 | `change-surface.md`（无 staged 项）、本目录未清 | PASS |

## 2. 授权张力与连带面台账（DEC-07 甲 × DEC-08 乙／DEC-09 乙）

**冲突事实**：DEC-07 甲 要求"在册件的行为矩阵不扩不改"，而 DEC-09 乙 的 MCP 扩面与 DEC-08 乙 的改名**必然**触碰在册件——工具枚数从 6 变 7、身份表路径键改名，写侧发现即红。

**处置原则**（本代执行口径）：只允许三类连带改动——① 枚数／名单常量随实装同步；② 判据白名单补入本代净新增文件名；③ 断言的名单集合增第 7 枚名。**不放宽任何判据强度、不删除任何断言、不把红项改绿**。全部改动逐 hunk 登记如下（`git diff --numstat` 现算，合计 **13 件／+215／−58**）。

| # | 文件 | hunk（旧→新） | 连带原因 | 是否改行为 |
|---|---|---|---|---|
| 1 | `D64/D64_AW_BD/pom.xml` | `@@ -258,2 +258,2`、`@@ -267 +267` | DEC-08 乙：`D61_E2E_RUN`／`D61_E2E_DRILL` 属性名与 `pdfbox.fontcache` 路径改指 D64 | 否（零依赖坐标／零版本变更，仅 surefire 属性名与路径） |
| 2 | `mcp\CatalogMcpToolSpecFactory.java` | `@@ -37`、`@@ -66`、`@@ -77 +77,3` | DEC-09 乙：`EXPOSED_TOOLS` 6→7 枚（新增 `assess_request_risk`）＋ javadoc v8 口径 | 是（暴露面扩 1 枚，属授权动作） |
| 3 | `tool\config\ToolAssemblyConfiguration.java` | `@@ -23,0 +24,3`、`@@ -199,0 +203,15`、`@@ -211,0 +230`、`@@ -230 +249,3`、`@@ -332,0 +354,23` | DEC-09 乙：新增 `requestRiskPort` Bean、`toolInvokeService` 形参、执行器映射第 8 键、`requestRiskExecutor` | 是（新增装配位，未改既有 Bean 语义） |
| 4 | `resources\application.yml` | `@@ -227`、`@@ -232,3`、`@@ -439`、`@@ -505` | DEC-08 乙：`D61_*` env 占位符改 `D64_*`（sync-retry／fault-injection 三键）＋ rerank 账本与 exec-record 路径改指 D64 | 否（默认值一律不变，仍 false/0） |
| 5 | `tool-catalog\tool-catalog.json` | `@@ -2`、`@@ -20`、`@@ -157,0 +158,19` | v8 版本位＋第 8 条目（`assess_request_risk`，R1／NONE／CATALOG_DERIVED） | 是（目录新增只读条目） |
| 6 | `tool-catalog\permission-side-effect-matrix.json` | `@@ -2,2`、`@@ -190,0 +191,26`、`@@ -225 +251,2` | v8＋第 8 row＋测试用例 T-P33（33 例口径） | 是（矩阵随行） |
| 7 | `mcp\McpGenerationHygieneTest.java` | `@@ -29 +29,14`、`@@ -31,2`、`@@ -239,0 +253,17`、`@@ -241 +271,25`、`@@ -244 +298,3` | 基线红项处置：G1 白名单补本代净新增件；G8 拆为 G8a 恒执行＋G8b `assumeTrue` 记 NOT RUN | 判据未放宽（拆臂使"未验证"如实显形） |
| 8 | `mcp\McpSurfaceExpansionTest.java` | `@@ -23`、`@@ -32`、`@@ -54`、`@@ -59`、`@@ -292` | specs／second 枚数 6→7 | 否 |
| 9 | `mcp\McpTransportCallFlowTest.java` | `@@ -194,2`、`@@ -668`、`@@ -671,2`、`@@ -677,4 +677,6`、`@@ -801`、`@@ -847` | tools/list 名集增第 7 枚；S42 臂名与名单同步；两处 `6`→`7` | 否 |
| 10 | `mcp\McpV5WriteFaceBootTest.java` | `@@ -58`、`@@ -238`、`@@ -245,2` | 写面口径 6→7（MCP 面只读枚数） | 否 |
| 11 | `mcp\ToolErrorSemanticsTest.java` | `@@ -61`、`@@ -65 +65,3` | `@ValueSource` 追加第 7 名 | 否 |
| 12 | `tool\ToolSurfaceFixture.java` | `@@ -157 +157,5` | `argsFor` 补第 8 case（新工具入参形制） | 否 |
| 13 | `tool\callback\NativeToolCallingRegressionTest.java` | 10 处 hunk（`@@ -27,2`／`@@ -34`／`@@ -56`／`@@ -58`／`@@ -60`／`@@ -323`／`@@ -325`／`@@-358,2`／`@@ -381`／`@@ -411,2`） | 9 处 `assertEquals(7,`→`8` ＋ 类 DisplayName／javadoc 同步（原生面挂载枚数 7→8） | 否 |

**刻意未改的语义位**（避免把"计数 6/7/8"一律机械替换成假同轴）：`McpTransportCallFlowTest` L250／L278（帧键数）、`ToolErrorSemanticsTest:236`、`ToolSurfaceParityTest:85/312/321`、`NativeToolCallingRegressionTest:175`、`ToolSurfaceParityTest:188`、`McpSurfaceNoSecondLogicTest:310`——这些 6 指**帧键数或豁免集大小**，与工具枚数无关。若后续要求"全部统一为 7"，即属第二套口径，须另授。

**降级退路**：若用户不接受上述连带面，退回形态＝撤销 #2／#3／#5／#6 与 #8–#13，把 N5 扩面只保留设计蓝图（`contracts\state-enum-draft.md` §4 与本报告 §1 DEC-09 行改写为"蓝图未落码"），其余交付物不受影响。

## 3. 实测与任务书叙述的差异（须回写项）

| # | 任务书／扫描件口径 | 实测口径 | 依据 | 处置 |
|---|---|---|---|---|
| 1 | §4 工作流"6 节点：鉴权→分类→检索→风险→回答/工单→审批" | **8 节点**（增 CONTEXT_LOAD 与 AUDIT） | DEC-02 乙 ＋ `EquipmentChatService#chatLocked:87-112` 实读 | 已按 8 节点实装；任务书追加 §16 差异登记（本件即证据） |
| 2 | DEC-03 原述枚举名 `WorkflowState` | 实为 **`WorkflowVerdict`**（结论轴）＋ `WorkflowStage`（阶段轴） | 拆双轴才能同时表达"链路阶段"与"路由结论" | `WorkflowNode`／`WorkflowVerdict` javadoc 已注记；不恢复 `WorkflowState` 名 |
| 3 | 顺序：分类在上下文装载之后 | **CLASSIFY 前置于 CONTEXT_LOAD**（L90 extract → L98 prepare） | `chatLocked` 逐行现读 | `EDGES` 按实测序；差异写进 `WorkflowNode` javadoc |
| 4 | 台账按 `RunResult.finalVerdict()` 记账 | 必须按**业务轴**（最后一个非 AUDIT 步） | AUDIT 步恒 ANSWER，按收口轴会把越权拒绝记成放行 | `RunResult` 增 `businessStep/businessVerdict/businessStage/businessFailureCode`；WF-B B2 真库双向断言 |
| 5 | 别名表 15 枚 | 实测 **16 枚**（`WorkflowFailureCode`） | `javap -cp target\classes` 现扫 | 文档一律用 16；`ToolOutcome.OutcomeView` 不存在（真实为 `ToolExecutionResult` 等 4 件），契约表改用 `Class<?>` 编译期引用 |
| 6 | 图↔表互检按节点名比对 | `mermaid()` 输出的是 **`Q<position>` 别名 id** | `WorkflowDefinition#mermaid:260-274` | 生成器加 id→枚举名还原后比对，互检 PASS（15↔15） |
| 7 | 冻结清单行数可用 PS `Split("`n").Count` | Java `text.split("\n").length` 对 LF 结尾件**少 1** | `McpV5FreezeGuardTest:104` 判据 | 清单改由 Java 现算（`D64FreezeManifest.java`） |
| 8 | 索引集可按 SQL `ORDER BY INDEX_NAME` 断言 | MySQL 列排序规则把 `PRIMARY` 排到 `idx_*` 之后 | mvn-11 B4 实测红 | 断言改 Java 侧 `Collections.sort`（mvn-12 PASS） |

## 4. 待用户裁决事项

| # | 事项 | 现状 | 可选处置 | 推荐 |
|---|---|---|---|---|
| 1 | `two_ticket_approval` 内 41 枚 `two-fixture-` 前缀遗留行（前代产生） | 本代未增未删（前后同为 41） | A 保持不动；B 授权按前缀 DELETE 清理 | **A**——超出 DEC-11 乙"仅新建那一张表＋当代清理"的授权边界 |
| 2 | `D64_AW_BD\docs\temp_docs\{D61,D62,D63}\*.jsonl` 四件（随骨架迁入的前代账本副本） | 未改动、未删除，`.gitignore` 已排除 | A 保留；B 迁至 `docs\temp_docs\` 归档；C 授权删除 | **A**——历史证据，且用户明令"不要自动删除" |
| 3 | `M6-Java-ds` 全代次**未 commit**（13 tracked＋106 untracked） | 本窗口 git 只读 | A 交用户自行 commit；B 授权时代次命名 | **A**——DEC-14 甲 零 commit |
| 4 | `idempotency_key` 列位是否在下一代替 `two_workflow_run` 增列 | 本代表"不可重放节点如实登记"，未建键 | A 下一代议题；B 本代加列（属 DDL 变更） | **A**——本代 DDL 授权已用尽 |
| 5 | 是否把本代新建件补入 `McpGenerationHygieneTest` G3 touched 清单 | 现由 `WorkflowRunRecorderTest.S110` 自建 LF／BOM／DDL 纪律臂覆盖 | A 维持现状；B 补入 G3 | **A**——两处判据重复即双权威 |
