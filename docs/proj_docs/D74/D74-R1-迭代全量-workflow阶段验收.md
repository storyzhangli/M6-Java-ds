# D74-R1 项目迭代全量 · Workflow 阶段验收

日期：2026-12-27　线：two（M6-Java-ds）　模块：`D74\D74_AW_SA`（包根 `com.zl.d74`）
基线锚：HEAD `ef735a2`（master，porcelain=0 起轮）　终态：未 commit（交用户验收）　终态 porcelain=7（全白名单）

## 0. 任务四要素

主题「Workflow 阶段验收」；主项目增量=演示六步链（问设备故障→检索证据→查询设备/工单→创建草稿→人工审批→完成/驳回）；测试与质量=七场景回归（正常/无证据/越权/工具失败/超时/重复执行/审批拒绝）并核对状态；当日交付物=**Workflow v6 里程碑、演示脚本、架构与评估报告**。骨架纯迁移自 D73_AW_WSAO（前提在册）。裁决=全部走推荐；预算=质量优先。

## 1. 架构判定（推荐案）

**「三轨缝合之上的阶段验收层」**：零侵入新增 `com.zl.d74.workflow.acceptance` 旁路投影包——验收服务编排主线（`WorkflowMainlineService`）+ 工具轨 + 草稿审批轨，把运行期证据投影到六阶段合同；门控默认关（matchIfMissing=false + pom/surefire 桥），主线/恢复/观测语义零改动。

## 2. 主码增量（七件，`src\main\java\com\zl\d74\workflow\acceptance\`）

DemoStage（六阶段枚举，fromStage 对主线八阶段全射）｜AcceptanceScenario（七场景枚举）｜AcceptanceVerdict（PASS/BLOCKED/NOT_APPLICABLE）｜StageEvidence（record+构造闸：负数计数拒、NOT_APPLICABLE 强制计数归零）｜AcceptanceRunReport（12 字段快照+renderMachineLine 机读行/renderReadable 单行）｜WorkflowStageAcceptanceService（编排核心+纯函数推导层：blockedReasonOf/outcomeCodeOf/resolveDraftStatus/finalDraftStatus，可脱 Spring 单测）｜AcceptanceConfiguration（装配开关+ObjectProvider 缺件降级）。

本窗服务侧五处修正：decisionOf 在册字面量（APPROVED/REJECTED）、query_ticket 单键 deviceIdentifier（schema v10 oneOf 恰一）、expectOutcome TOOL_FAILURE/TIMEOUT=ANSWERED（draftTrack=false 自洽）、S6 对账场景扩至七场景全量、AC-U05 副作用轴口径。

## 3. 测试族（十件，run-08：57 run/0F/0E/1 skip；run-09 守卫回归 52/0F/0E/2 skip）

| 类 | 用例带 | 要点 |
| --- | --- | --- |
| StageAcceptanceFixture | 基座 | 真主线+桩端口+InMemory 仓储；**runIdOf(tag)=WFS-+sha256 前 32 hex**（形制闸实证）；决策键=runId+":"+decision 确定性；approvalRows()=生效+non-effective 两态 |
| StageAcceptanceContractTest | AC-C01..18 | 枚举宽度/投影全射/四态同构对账（120 组）/构造闸/推导规则/机读行 JSON 合法+零原文/键册/泄漏扫描（剥注释）；AC-C14 本窗改写=主 yml 禁预置 workflow 键段+matchIfMissing=false 双尺 |
| HappyPathAcceptanceTest | AC-H01..09 | 全链 PASS/DR-OK/SUCCESS 四轴一致+H08 状态轴反证臂（不合形制 runId=stateRows 0） |
| NoEvidenceAcceptanceTest | AC-N01..05 | BLOCKED(RETRIEVAL_EMPTY)/S3..S6 未触达/零写 |
| UnauthorizedAcceptanceTest | AC-U01..05 | 跨租户=NOT_FOUND 语义/批准零漂移/缺身份 DENIED/副作用轴恒零（在册 DENIED 臂链路 SUCCEEDED 不改） |
| ToolFailureAcceptanceTest | AC-F01..06 | BLOCKED(TOOL_EXECUTION_FAILED)/ANSWERED/S4 零写/设备未知与租户不匹双原因臂/S2 前置阻断优先 |
| TimeoutAcceptanceTest | AC-T01..04 | BLOCKED(TOOL_TIMEOUT)/预算 3000ms 实测（注入睡 3200ms）/未越预算不误判 |
| DuplicateExecutionAcceptanceTest | AC-D01..04 | 同键 REPLAY 零漂移/异键 ALREADY_DECIDED 仅 non-effective 留痕/终态不可逆（生效行零漂移） |
| ApprovalRejectedAcceptanceTest | AC-R01..05 | REJECTED+意见落库/终态不翻转/缺意见 ARGS_INVALID/重放同码 |
| AcceptanceBootTest | AC-B01 | 裸 @SpringBootTest+@ActiveProfiles("tool")+三垫块（PgvectorShim，沿 D67/S147 先例禁自造扫描根）→全 app 容器验收六件套成环（mvn-boot-02 1/1） |
| DemoSixStageWalkthroughTest | AC-D01 | 七场景叙事序各跑一遍+机读行落 jsonl（门控 D74_ACCEPTANCE_DEMO，mvn-demo-01 2/2） |

## 4. 首轮炸四类根因（教训 S 系候选）

①decisionOf 字面量面≠直觉词（APPROVE≠APPROVED）；②query_ticket v10 oneOf 双键同传反而 ARGS_INVALID；③**runId 形制静默拒**——主线 state() 以 `^WFS-[0-9a-f]{32}$` 判联动，夹具非 hex tag 导致状态轴恒 0 假红（教训：夹具标识必须走生产同形制生成器，形制反证必须成臂）；④期望自相矛盾两处（TOOL_FAILURE 期望 APPROVAL_PENDING vs draftTrack=false；U05「SUCCEEDED=成功」误读在册语义）——修期望先回读主链在册判定，禁止为绿改生产语义。

## 5. 跨代守卫修复（**既有红/既有缺口本代代偿申报**，非本代功能改动）

全量 mvn-full-01：1149 run/3F+1E/145 skip，四类红分属三守卫：
1. `McpGenerationHygieneTest` L306 白名单 stale 缺 D73（D73 已随 ef735a2 tracked，前代收口漏更）→ 白名单补 D73+文案修正；
2. `McpV5FreezeGuardTest` 双红：`docs\evidence\D74\freeze\freeze-manifest.json` **从未在册**（git log --all 无记录=既有缺口）→ 本代按守卫 schema 补生成（15 件×六轴 sha256/bytes/lines/cr/bom+exposedTools 九名；lines 口径=split("\n") 去尾空段对齐 .NET ReadAllLines）；
3. `ExecutionStructureTest.mainConfigLeavesSwitchAbsent`：本代 yml 预置 `app.workflow.acceptance.enabled: false` 键段真冲突（前代「缺键即关」契约）→ 删键段改注释登记（L520-526），权威关断单点=AcceptanceConfiguration 注解；契约 AC-C14 同步改写双尺。
修复后 mvn-run-09（52 例）+ **mvn-full-02：1149 run/0F/0E/145 skip 全绿**（与 full-01 同尺）。

## 6. 交付物对账

| 需求 | 交付件 | 状态 |
| --- | --- | --- |
| Workflow v6 里程碑 | `docs\proj_docs\D74\workflow-acceptance-milestone-v6.md`（含 v6 新立口径申报） | 已落 |
| 演示脚本 | `docs\proj_docs\D74\stage-acceptance-demo.md`（人读）+ evidence\demo\stage-acceptance-demo.jsonl（机读 7 行）+ temp_docs 工作稿 | 已落 |
| 架构与评估报告 | 本件 §1/§7 + 技术指南件 `D74-R1-技术指南-workflow阶段验收.md` | 已落 |
| 七场景回归+状态核对 | 测试族 §3 + 状态核对总表（demo §4）+ run-08/boot-02/demo-01/full-02 日志 | 全绿 |

## 7. 评估与已知边界

**做对了**：纯加法旁路（1149 跨代零破坏）；门默认关（零开销出厂）；期望全部从权威件（真映射表/主链语义/生产形制）导出而非臆测；四类红全部定性有据（git 史证据）再修。
**边界/NOT RUN**：真 pgvector/真模型/真浏览器链路（沿全仓惯例）；`app.workflow.acceptance.enabled=true` 开闸态长跑 soak（本代仅契约级验证）；query_ticket 工单详情投影=无单时 null 态覆盖为主（有单态由前代审批族在册覆盖）。
**下代候选（D75）**：装配位议题（two 线与 one 线共列）、DISABLED 真臂、验收层开闸 soak、temp_docs→evidence 的哈希台账常态化、v6 里程碑与 one 线 D59 装配层的跨线对账单。

## 8. 现场终态

HEAD `ef735a2` 未动；porcelain=7：3 M（yml/pom/hygiene）+2 ??（acceptance 主/测包）+2 ??（evidence/proj_docs D74 目录）——全白名单；temp_docs\D74（含 db 取证与 demo 工作稿）**未删除**，交用户裁决；logs\D74 15 件 mvn 日志在册；DB 面本代验收臂全 InMemory 零真库写入。
