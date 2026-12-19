# D66 裁决落点自证（16 项 DEC → 实装 → 证据）

生成时刻=2026-12-19　裁决原文＝`docs/temp_docs/D66/D66-项目迭代任务书Prompt-确定性主流程实现.md` §14（L167-L184）　用户回复形式＝逐项「甲／乙」＋追加「按照所给裁决项执行」

统计口径：本件只登记「裁决 → 落点 → 证据」三者的对应关系，数字一律取终轮 `logs/D66/mvn-51-terminal-final.txt` 与 `verify/change-surface.md`（现扫件），未实测项显式写「无法确认」或 `NOT RUN`。

## 1. 逐项落点

| DEC | 裁决 | 含义（甲＝任务书推荐位） | 本代落点（件／位置） | 证据锚点 | 偏离与说明 |
|---|---|---|---|---|---|
| **01** | 甲 | 复用 `WorkflowEngine.run`＋固定 decider，拓扑单源 | `WorkflowMainline` 不自建循环，按 `WorkflowContracts.all()`／`WorkflowDefinition.TRANSITIONS` 单源取拓扑；`WorkflowEngine.run` 静态且步上限恒 8 | `contracts/node-contracts.md`、`architecture/workflow-graph.md`（15 边现算）、ML-7 零第二套拓扑闸 | 无偏离 |
| **02** | 甲 | 阶段轴 5 值（四主题阶段＋`GOVERNANCE`） | `MainlinePhase` 5 值折叠 8 节点：`INPUT_VALIDATE`←AUTHZ、`INTENT_CLASSIFY`←CLASSIFY、`EVIDENCE_RETRIEVAL`←{CONTEXT_LOAD,RETRIEVE}、`ANSWER_GENERATION`←{RISK_GATE,EMIT}、`GOVERNANCE`←{APPROVAL,AUDIT}；构造期 `assertTotalMapping` 自检 | `contracts/state-table.md` §阶段轴、ML-1 | 无偏离 |
| **03** | 甲 | 主链只依赖接口，真件封装在适配器位，单测全用桩 | `MainlineDependencies`＝record 20 组件（协作者注入面）；`MainlineFixture` 桩件 0 个 `@Test`；ML-1…ML-11 全部零库零模型可跑 | `verify/test-report.md` §3（非 boot 89 例） | 无偏离 |
| **04** | **乙** | 改造 `chatLocked` 走主链 | `EquipmentChatService` 协作者由 7 位降为 2 位，`chatLocked` 内零业务判定，澄清文案外提至 `WorkflowClarificationText` | ML-10 族 10 例、`verify/change-surface.md` §2（该件 diff）、e2e／history 回归在终轮同轮通过 | 扩权限：本代因此必须回归入口面（终轮 427 例含 e2e 族） |
| **05** | **乙** | 扩 `WorkflowFailureCode` 2 枚 | `WorkflowFailureCode` 16→18（`INTENT_CLASSIFY_FAILED` seq17／`MODEL_TIMEOUT` seq18）；`WorkflowContracts` 的 CLASSIFY／EMIT 失败集各补枚、`AUTHZ` 补 `TOOL_ARGS_INVALID`；净新增 `MainlineReasonCode`（2 值） | `contracts/state-table.md` §码族、ML-8 码集互斥闸、`WorkflowContractsTest` 在册数联动 | 击穿面已消解：WF-1／WF-3a／WF-B 族随扩枚改判后终轮全绿；库面 `error_code`＝VARCHAR(48) 无 CHECK ⇒ 零 DDL（ML-B-5 实测） |
| **06** | **乙** | 新建 `two_mainline_step` 步骤台账表 | `resources/db/schema-two-mainline-step.sql`（14 列，已执行）＋`MainlineStepPO`／`MainlineStepRepository`／`MybatisMainlineStepRepository`／`mapper/MainlineStepMapper`（零自定义 SQL） | `db/ddl-mainline-step.md`（建表前后对账）、`db/boot-mainline-step.md`、`verify/residue-after-terminal-boot.md` | 与 DEC-01 任务书甲位「零 DDL」相反，按用户乙位执行；表数 57→58 已登记 |
| **07** | 甲 | boot 臂真容器起＋只读节点真跑、写侧用桩、零库面残留 | `WorkflowMainlineBootTest` 10 例（`D66_BOOT_RUN=true` 门控），夹具行一律 `two-fixture-` 前缀且 `@AfterEach` 归零；终轮后探针同值 0 | `mvn-31…36-mlb.txt`（四轮纠偏）、`mvn-51` 终轮、`residue-after-terminal-boot.md` | 写面张力已按「新表与状态轴只写合成行并当代清理」消解，不违背甲位的「零残留」本旨 |
| **08** | 甲 | 敏感面实质读法（零凭据明文／零 prompt 原文，sha256 豁免） | 台账 14 列只存长度与码名不存原文（`input_chars` 等）；出参 `MainlineStepView` 组件名禁出现引用标记；凭据全程经用户级环境变量注入，值不入任何证据件 | ML-S 敏感臂（`WorkflowMainlineDeterminismTest` 内）、ML-11-12、`verify/change-surface.md` 生成时刻行 | 无偏离 |
| **09** | 甲 | 时序图用 `graph TD`＋表格承载消息序 | `architecture/sequence-diagram.md`（80 行／8546B，TRANSITIONS 现算行走 vs `CHAIN_*` 常量对账＝不一致 0 条），仅用 `graph TD`、节点文本英文半角双引号、无 HTML 标签 | 交付物④本体、ML-7 拓扑一致性闸 | 无偏离 |
| **10** | **乙** | 迁移伪影全部回改 | 通配 import 展开、FQN 还原、`@author D66` 补齐、缩进还原，涉及既有件（`workflow/state/`、`workflow/run/`、`knowledge/`、`rerank/`、`access/`、`e2e/` 等） | `verify/change-surface.md` §2（45 件修改清单逐件 `git diff --numstat`） | 改动面由「净新增」扩至既有件，复核成本已用 §2 表格承担；零删除、零改名自证见 §4 |
| **11** | 甲 | freeze 清单现算，不复用 D65 | `docs/temp_docs/D66/D66FreezeManifest.java` 现算 → `freeze/freeze-manifest.json`（fileCount=15／exposedTools=8，六轴逐件） | `mvn-47-freeze.txt`（M16＋V5-G 13 例全绿）、基线红项②③消解 | 清单口径由 7 枚改判为 8 枚 exposedTools（随 DEC-13 乙 扩枚），属裁决间连带，非偏离 |
| **12** | 甲 | 3 枚基线红项本代全部处置 | G8a 代次判据改 `[D64,D65,D66]`；freeze 两枚以现算清单重锚 | `mvn-01-baseline.txt`（2F/1E 原值）→ `mvn-51`（0F/0E） | 无偏离；hygiene 族内另有 1 skip 为跨仓 `assumeTrue`（NOT RUN，未计入通过） |
| **13** | **乙** | 新增只读工具 `query_workflow_mainline` | main 5 件（`tool/port/MainlineQueryPort`＋`tool/port/model/` 3 件＋`tool/adapter/CatalogMainlineQueryAdapter`）＋`schema/query_workflow_mainline.schema.json`；catalog v8→v9（9 枚）、matrix v8→v9（9 rows）、`EXPOSED_TOOLS` 7→8 | `mvn-41…46-tool9*.txt`、ML-11 族 12 例、`contracts/node-contracts.md` 工具面对账 | **序数偏离已登记**：任务书写「第 8 枚」，实测在册 D65 终态已是 8 枚，故本枚为第 **9** 枚目录工具、MCP 暴露第 8 枚；另 `ToolAssemblyConfiguration` executors 8→9、6 个测试件口径联动 |
| **14** | **乙** | 主链每步推进状态轴（授权写 `two_workflow_state`） | `WorkflowMainline` 每步调 `WorkflowStateMachine` 联动；结果轴以审计轴为上限；受控拒答落 `SUCCEEDED`＋`error_code` | ML-B-7（状态轴笔数＝链长＋1）、ML-2 各臂、`residue-after-terminal-boot.md`（终轮后 0 行） | 与 DEC-07 甲位的「零库面写入」通过「只写 `two-fixture-` 合成行＋当代清理」并存；实测逼出结论：状态轴只认 `WFS-`＋32 位十六进制 runId，非该形态整链跳过 |
| **15** | 甲 | 零 commit／push／stash／删除 | HEAD 仍＝`e0b7a83`（`master`）；工作树 `M`=45／`??`=12 条（目录级）／其它状态位=0 | `verify/change-surface.md` §4 | 无偏离 |
| **16** | **乙** | 授权清理 `two_ticket_approval` 41 枚 `two-fixture-` 遗留行 | `docs/temp_docs/D66/D66ResidueClean.java` 执行：前态 41/41/0 → 影响 41 → 后态 0/0/0，其余 8 表逐值一致 | `db/residue-cleanup.md`、`verify/residue-after-terminal-boot.md` | 仅删数据行、未删任何文件；模块内 6 件 jsonl 与 PG `d66_vector_store` 仍按任务书「不动只登记」 |

## 2. 八枚「乙」的净效果

乙位共 8 项（04／05／06／10／13／14／16 ＋ 05 连带），把本代从「净新增并行实现」改为「入口改造＋枚举扩枚＋新建 1 表＋状态轴联动＋目录工具扩枚＋遗留数据清理」：

1. 改动面从 0 件既有件扩至 **45 件修改／35 件新增**（口径＝`git status --porcelain -uall` ＋ 逐件字节行数实测，见 `verify/change-surface.md` §1／§2）。
2. 回归面被迫同轮覆盖：入口 e2e／history 族、WF 状态族、M／Z／B/D 工具与 MCP 族全部纳入终轮（终轮 35 类／427 例）。
3. 库面出现两项不可逆动作（建表、DELETE 41 行），均有前后对账证据件且终轮后残留归零。

## 3. 裁决之外的实测新增（非计划内，须你知晓）

1. **工具域可选化**：DEC-04 乙 的入口改接使主链在装配期硬依赖工具域三件，而 `app.tool.enabled` 在 `application.yml` L465 默认 `false`（实测值）⇒ 默认配置整机启动失败（`mvn-48` 暴露 1F/2E）。处置＝三件改 `ObjectProvider` 可空＋N5／N8 缺席分支＋新增 ML-12 族 4 例钉形制；**未改配置默认值、未放宽测试形状**（详见 `verify/change-surface.md` §6）。
2. **引用轴假绿纠偏**：早期夹具写 `[1]` 而生产标记实为 `\[S(\d{1,3})]`，会静默绕过「有命中必须有引用」不变量 ⇒ 6 处统一改 `[S1]` 后重跑。
3. **判据自身失真 7 处**：ML-7／ML-8／ML-11 首跑的红项经逐条核对全为**我的判据写错**（CRLF 口径、节点→阶段折叠表误当后继表、家族前缀简写、中性 stage 下码需成对、`ANSWERED` 与 stage 同名系刻意对齐、矩阵文案被自己的闸命中、main 侧码集扫描目录漏了 `tool/port/model`），均改判据并保代码，未反向迁就。
