# D67 代次卫生与零越界对账　生成时刻=2026-12-20 13:13:23

> 全部数字由 PowerShell／git 现算，脚本留档 `docs/temp_docs/D67/D67HygienePack.ps1`（不删）。口径逐条标注。

## 一、本轮落件面（git status 现算，DEC-15 甲 零 commit）
- 修改件 M = 16；未跟踪 ?? = 10；删除 D = 0；工作树变更行合计 = 26
- git commit / push / stash / rm / checkout 执行次数 = 0；本轮全部落件可整体回滚（代价见任务书 §14 甲）。

## 二、本代新建件换行/编码/BOM（对齐前代同目录件：LF／UTF-8 无 BOM）
| # | 件（相对仓根） | 类属 | 行数 | 字节 | CRLF | BOM |
|---|---|---|---|---|---|---|
| 1 | D67\D67_AW_RABB\src\main\java\com\zl\d67\workflow\route\IntentRouter.java | main·路由层 | 86 | 3966 | 0 | 无 |
| 2 | D67\D67_AW_RABB\src\main\java\com\zl\d67\workflow\route\IntentScorer.java | main·路由层 | 113 | 5259 | 0 | 无 |
| 3 | D67\D67_AW_RABB\src\main\java\com\zl\d67\workflow\route\MybatisRouteDecisionRepository.java | main·路由层 | 225 | 11755 | 0 | 无 |
| 4 | D67\D67_AW_RABB\src\main\java\com\zl\d67\workflow\route\RouteAnchors.java | main·路由层 | 164 | 8864 | 0 | 无 |
| 5 | D67\D67_AW_RABB\src\main\java\com\zl\d67\workflow\route\RouteAuthorization.java | main·路由层 | 65 | 3131 | 0 | 无 |
| 6 | D67\D67_AW_RABB\src\main\java\com\zl\d67\workflow\route\RouteBranch.java | main·路由层 | 86 | 4001 | 0 | 无 |
| 7 | D67\D67_AW_RABB\src\main\java\com\zl\d67\workflow\route\RouteCatalogBindings.java | main·路由层 | 97 | 4034 | 0 | 无 |
| 8 | D67\D67_AW_RABB\src\main\java\com\zl\d67\workflow\route\RouteConfidence.java | main·路由层 | 59 | 2463 | 0 | 无 |
| 9 | D67\D67_AW_RABB\src\main\java\com\zl\d67\workflow\route\RouteConfiguration.java | main·路由层 | 71 | 3638 | 0 | 无 |
| 10 | D67\D67_AW_RABB\src\main\java\com\zl\d67\workflow\route\RouteDecision.java | main·路由层 | 97 | 5021 | 0 | 无 |
| 11 | D67\D67_AW_RABB\src\main\java\com\zl\d67\workflow\route\RouteDecisionJournal.java | main·路由层 | 95 | 4423 | 0 | 无 |
| 12 | D67\D67_AW_RABB\src\main\java\com\zl\d67\workflow\route\RouteDecisionPO.java | main·路由层 | 94 | 4036 | 0 | 无 |
| 13 | D67\D67_AW_RABB\src\main\java\com\zl\d67\workflow\route\RouteDecisionRepository.java | main·路由层 | 54 | 2763 | 0 | 无 |
| 14 | D67\D67_AW_RABB\src\main\java\com\zl\d67\workflow\route\RouteGate.java | main·路由层 | 70 | 3170 | 0 | 无 |
| 15 | D67\D67_AW_RABB\src\main\java\com\zl\d67\workflow\route\RoutePrincipal.java | main·路由层 | 64 | 3650 | 0 | 无 |
| 16 | D67\D67_AW_RABB\src\main\java\com\zl\d67\workflow\route\RouteRequest.java | main·路由层 | 61 | 3162 | 0 | 无 |
| 17 | D67\D67_AW_RABB\src\main\java\com\zl\d67\workflow\route\RouteSignals.java | main·路由层 | 55 | 2640 | 0 | 无 |
| 18 | D67\D67_AW_RABB\src\test\java\com\zl\d67\workflow\route\IntentSampleRoutingTest.java | 测试件 | 115 | 6179 | 0 | 无 |
| 19 | D67\D67_AW_RABB\src\test\java\com\zl\d67\workflow\route\RouteDecisionBootTest.java | 测试件 | 534 | 30509 | 0 | 无 |
| 20 | D67\D67_AW_RABB\src\test\java\com\zl\d67\workflow\route\RouteDeterminismTest.java | 测试件 | 190 | 10986 | 0 | 无 |
| 21 | D67\D67_AW_RABB\src\test\java\com\zl\d67\workflow\route\RouteFixture.java | 测试件 | 353 | 21179 | 0 | 无 |
| 22 | D67\D67_AW_RABB\src\test\java\com\zl\d67\workflow\route\RouteHygieneTest.java | 测试件 | 258 | 13983 | 0 | 无 |
| 23 | D67\D67_AW_RABB\src\test\java\com\zl\d67\workflow\route\RouteLowConfidenceTest.java | 测试件 | 166 | 10159 | 0 | 无 |
| 24 | D67\D67_AW_RABB\src\test\java\com\zl\d67\workflow\route\RouteMainlineParityTest.java | 测试件 | 262 | 15327 | 0 | 无 |
| 25 | D67\D67_AW_RABB\src\test\java\com\zl\d67\workflow\route\RouteMisclassificationTest.java | 测试件 | 152 | 8017 | 0 | 无 |
| 26 | D67\D67_AW_RABB\src\test\java\com\zl\d67\workflow\route\RouteStructureTest.java | 测试件 | 374 | 24030 | 0 | 无 |
| 27 | D67\D67_AW_RABB\src\test\java\com\zl\d67\workflow\route\RouteUnauthorizedTest.java | 测试件 | 180 | 10595 | 0 | 无 |
| 28 | D67\D67_AW_RABB\src\main\java\com\zl\d67\tool\adapter\CatalogRouteDecisionAdapter.java | main·工具面 | 175 | 8891 | 0 | 无 |
| 29 | D67\D67_AW_RABB\src\main\java\com\zl\d67\tool\port\RouteDecisionQueryPort.java | main·工具面 | 38 | 2030 | 0 | 无 |
| 30 | D67\D67_AW_RABB\src\main\java\com\zl\d67\tool\port\model\RouteDecisionQueryArgs.java | main·工具面 | 22 | 1389 | 0 | 无 |
| 31 | D67\D67_AW_RABB\src\main\java\com\zl\d67\tool\port\model\RouteDecisionView.java | main·工具面 | 91 | 5207 | 0 | 无 |
| 32 | D67\D67_AW_RABB\src\main\resources\db\schema-two-route-decision.sql | DDL | 65 | 6335 | 0 | 无 |
- 合计 32 件（main·路由层 17／main·工具面 4／测试件 10／DDL 1）＝4531 行／250792 字节。
- 换行或 BOM 不合规件数 = 0（期望 0）。

## 三、迁移带入的台账件零触及（DEC-16 甲）
- 口径更正（重要）：这些 jsonl **不在 git 索引内**——`git ls-files *.jsonl` 现算 = 0 件，`.gitignore:82` 规则 `D*/D*/docs/temp_docs/` 命中。
  故 DEC-16 甲 的"不动"只能以**文件 mtime＋字节数**取证，不能以 git diff 取证；D66 §16 的"4 件在册"口径须按此重读（现测：本模块内迁移带入 7 件）。

| jsonl 件（模块 temp_docs 内相对路径） | 字节 | mtime | 本轮是否写入 |
|---|---|---|---|
| D61\tool-exec-record.jsonl | 39802 | 2026-12-15 15:35:32 | 未触及 |
| D62\tool-exec-record.jsonl | 17630 | 2026-12-14 12:32:20 | 未触及 |
| D62\tool-ledger.jsonl | 25599 | 2026-12-15 11:46:27 | 未触及 |
| D63\tool-exec-record.jsonl | 45417 | 2026-12-16 16:25:27 | 未触及 |
| D64\tool-exec-record.jsonl | 18404 | 2026-12-17 16:50:25 | 未触及 |
| D65\tool-exec-record.jsonl | 18408 | 2026-12-18 15:34:35 | 未触及 |
| D66\tool-exec-record.jsonl | 19229 | 2026-12-19 20:11:44 | 未触及 |
| D67\boot\tool-exec-record.jsonl | 6498 | 2026-12-20 13:05:12 | 本代新建（预期） |
| D67\boot\tool-ledger.jsonl | 10102 | 2026-12-20 13:05:12 | 本代新建（预期） |
| D67\tool-exec-record.jsonl | 20049 | 2026-12-20 13:05:02 | 本代新建（预期） |

- 迁移带入且**未触及** = 7 件，mtime 最大值 = 2026-12-19 20:11:44（早于本轮起点）。
- 本代新建 = 3 件，全部落在 `D67_AW_RABB\docs\temp_docs\D67\` 本代目录内（默认台账 1 枚＋RT-B boot 重定向 2 枚），未写他代目录。
- 跨代目录 git status 命中：D66 = 0／D65 = 0／D64 = 0（期望 0／0／0）。
- PostgreSQL：本轮零连接、零语句（DEC-16 甲），pgvector 侧不在本代范围。

## 四、freeze 清单与第 10 枚工具口径联动
- 清单件 `docs/evidence/D67/freeze/freeze-manifest.json`（现读键轴）：artifact="D67 MCP v5 freeze manifest"／module=D67/D67_AW_RABB／package=com.zl.d67.mcp／fileCount=15／protocol={endpoint=/api/v1/mcp, protocolVersion=2025-06-18, serverName=d67-equipment-status-server, transport=STREAMABLE, mcpJavaSdk=0.18.3, springAi=1.1.8, springBoot=3.5.16}／exposedTools=9 枚名集（清单内为**名集数组**，非计数）／catalogTools=10／catalogVersion=v10／matrixRows=10／capabilityKeys={resource:false,prompt:false,completion:false,tool:true}。
- 清单键轴现算 16 枚：`artifact, generatedAt, generator, module, package, fileCount, files, protocol, exposedTools, catalogTools, catalogVersion, matrixRows, capabilityKeys, gates, d67Note, routeAxisNote`；**无 `matrixVersion` 键**（V5-G 族未消费，本代不新增）。
- 清单重生成一次并已登记：首轮生成的 `dependencyChangeThisGeneration` 文案写「79 件真实差异内无 pom」，与 v2 扫描件 #76（`pom.xml` +2／−1）矛盾 ⇒ 复核后改为本轮实测口径（代号字面量差异，依赖 groupId／artifactId／version 行现测 0 差异），重跑 `McpV5FreezeGuardTest`＝13 例 0F 0E（日志 `logs/D67/mvn-11-freeze-regen.txt`）。
- 消费闸：`McpV5FreezeGuardTest`（V5-G 族 13 例）终轮全绿 ⇒ 清单指纹与源码现状一致（日志 `logs/D67/mvn-10-full-boot.txt`）。
- 联动改动件：`mcp\CatalogMcpToolSpecFactory.java`（EXPOSED_TOOLS 8→9）、`tool\config\ToolAssemblyConfiguration.java`（executor 9→10）、`tool-catalog.json`（v9→v10）、`permission-side-effect-matrix.json`（v9→v10、9→10 行）。
- 既有测试枚数断言同步件（DEC-13 甲：只修造成红项或错误指代的件，批量回改被否）：`McpSurfaceExpansionTest`／`McpTransportCallFlowTest`／`McpV5WriteFaceBootTest`／`NativeToolCallingRegressionTest`／`WorkflowMainlineToolFaceTest`／`ToolSurfaceFixture`／`ToolErrorSemanticsTest`／`McpGenerationHygieneTest`／`WorkflowMainlineBootTest`。

## 五、未越界声明与唯一 NOT RUN
- 未改 `pom.xml`、未增删依赖、未升级版本；未改公共契约既有语义（`WorkflowFailureCode` 18 值／`WorkflowVerdict` 6 值零扩枚，RT-1 取证）。
- MySQL 侧仅 DEC-08 乙 授权新建 `ai_db.two_route_decision`（14 列 5 索引），本代零 DML 写入 ⇒ 终态残留实测 0 行（`db/residue-terminal-probe.md`）。
- 终轮唯一 skip：`McpGenerationHygieneTest.previousModuleIsUntouched`（G8b 跨仓臂，`assumeTrue(D62 目录存在)`，本仓无 D62）＝ **NOT RUN，非通过**；该臂为既有测试自限，非本代引入。
