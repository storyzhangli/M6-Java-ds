# D64-01｜Workflow 与 Agent 的边界设计——代次迭代全量记录

仓库=`E:\AI\project\AI-Learning-two-lp\M6-Java-ds`　模块=`D64\D64_AW_BD`　包根=`com.zl.d64`
基线 HEAD=`8432cbd D64 项目基础骨架`（2026-12-17 15:05:18；`git ls-tree -r HEAD` 跟踪 **510 件**，其中 `D64/D64_AW_BD/` 下 **507 件**）　骨架来源=`M5-Java-ds\D63` 迁移
本代状态=**已结项待用户验收，零 commit**

## 0. 结论先行

1. **本代的实质产出不是"又写了一个流程"，而是把"流程"与"智能体"的分界用代码钉死**：路径由静态闭合表决定（15 条边／42 个转移键），模型只被允许在**节点内部**产生结论，不允许决定下一步去向。判定依据在 `WorkflowDefinition.EDGES`／`TRANSITIONS`，越表即引擎抛 `WF_INVARIANT_*`，不是"建议"而是"不可达"。
2. **8 节点、4 枚新枚举、18 件新码、56 例新测试、终轮 256 例全绿（1 例 NOT RUN）**：数字口径见 §7，全部来自 mvn 日志与 `javap`／`git` 现算。
3. **N5 风险判断节点已按 DEC-09 乙 以只读工具 `assess_request_risk` 扩到 MCP 面（第 7 枚）**，且**零第二套判定逻辑**——工具只做 `ToolCatalog#isWriteAdmitted:177` 与 `ToolDefinitionSpec` 字段的转调投影，视图 `advisoryOnly` 由 record 构造器锁死 `true`。
4. **轨迹面真库落地**：`two_workflow_run` 已在 `ai_db` 建表（15 列、`uk_two_workflow_run_id`、只追加、零凭据列），boot 轮完成写入→回读→唯一键拒绝→清理归零的闭环。
5. **一处必须外显的纠偏**：台账记账轴不能取 `RunResult.finalVerdict()`（AUDIT 步恒 ANSWER，会把越权拒绝洗成放行）。本代为此给 `RunResult` 增加了业务轴四件套，并在真库臂 B2 做双向断言。

## 1. 授权范围与不做事项

| 类别 | 授权 | 本代实际 |
|---|---|---|
| 数据库 DDL | DEC-11 乙：仅新建 `two_workflow_run` 一张表 | 仅该表；其它 6 枚 `two_` 表前后行数一致 |
| 合成数据 | `two-fixture-` 前缀＋当代清理归零 | 全部行带该前缀，收尾 DELETE 归零（4 行） |
| 依赖 | 禁改坐标／版本 | `pom.xml` 仅 surefire 属性名与 `pdfbox.fontcache` 路径（D61→D64） |
| Git | DEC-14 甲：零 commit／push／stash／删除 | 工作树保持 13 tracked＋106 untracked |
| 临时件 | 一律不删，交用户处置 | `docs\temp_docs\D64\` 全部保留（含改前 `.bak` 与 4 件本轮脚本） |
| 公共契约 | 禁改 | 未改既有枚举／错误码／表前缀／Bean 名；新枚举为净新增封闭集 |

**未做（明确不做）**：不引入 Agent 式自主规划；不给 `two_workflow_run` 建外键或跨表约束；不删前代遗留的 41 枚 `two_ticket_approval` 夹具行；不把 N5 扩面降级为"只出蓝图"（用户已选落码形态）。

## 2. 扫描发现（迁移基线）

- 结项时 `D64\D64_AW_BD\` 目录实测（排除 `target\`，`-Depth 14`）：**538 件** ＝ `src\main\java` 474／`src\test\java` 19／`src\main\resources` 33／`src\test\resources` 6／`pom.xml` 1／前代账本 `docs\temp_docs\D6x\*.jsonl` 5（随骨架迁入，mvn 未向其写入，`.gitignore` 已排除）。
- 迁移分类器终值：`507 迁入 / 31 改动 / 457 源码 / 19 差异件`。19 件迁移差异**不回改**（DEC-13 乙），差异清单与 `.diff` 见 `docs\temp_docs\D64\migrate-diff\`。
- `src` 全树搜 `workflow`／`WorkflowNode` 命中 **0** → 本代为**净新增包**，无历史实现可复用，也无命名冲突。
- 基线 `mvn -o test`（mvn-01）= `198 例／3F／1E／32skip`，四枚红项定位为"迁移期证据资产缺位／判据代际不适配"，非业务缺陷（处置见 §7.2）。
- `EquipmentChatService#chatLocked:87-112` 的真实顺序（逐行现读）：L88 历史读取 → L90 `extract` → L91 `assess` → L93 candidate → L95 `resolveEnabledRoleTemplate` → **L98 `prepare`（含写）** → L102 澄清分流 → L112 检索开关。这是"8 节点、CLASSIFY 前置"结论的唯一依据。
- 写侧事实：`RoleConversationService#prepare` 注释 L56＋实现 L66 证明其**含写**（会话绑定＋PENDING 用户消息落库）→ 该节点 `replaySafe=false` 且本代不设幂等键；`ToolCallLedger#write:29` 为追加式台账 → AUDIT 同样不可重放，每 run 恰一次且必须最后一步。
- `requireOwnedSession:283` 对"会话不存在"与"非本人归属"抛同一串 → 本代不假装能区分，该失败并入选 `ARGS_INVALID` 而非 `DENIED`（口径已在契约表外显）。
- 主 `application.yml` 与 D63 同尺寸同行数（33523B），故 yml 行号锚可沿用；**其余件必须现读**，本代所有枚举枚数均以 `javap -cp target\classes` 现扫为准（覆盖此前任何记忆值）。

## 3. 架构：本代新增的三层

```mermaid
graph TD
    A["workflow.model（4 枚封闭枚举）"] --> B["workflow.contract（8 节点四要素契约表）"]
    B --> C["workflow.WorkflowDefinition（EDGES + TRANSITIONS）"]
    C --> D["workflow.WorkflowEngine（纯函数推进器）"]
    D --> E["workflow.run（RunResult 到 two_workflow_run 的只追加轨迹面）"]
    D --> F["workflow.risk（N5 风险建议视图）"]
    F --> G["tool.port.RequestRiskPort"]
    G --> H["tool.adapter.CatalogRiskAdvisoryAdapter（转调 ToolCatalog，零复制判据）"]
    H --> I["mcp.CatalogMcpToolSpecFactory（第 7 枚只读暴露）"]
```

分层纪律：**上层不知道下层的技术栈**。`workflow.model` 不 import 任何 Spring／JDBC；`workflow.contract` 只用 `Class<?>` 编译期引用既有类型（既有类改名或消失→编译失败，而非运行到某分支才炸）；`workflow.run` 是引擎结果的**观测副本**，不是判定权威（判定权威仍是 21 列工具台账）。

## 4. 八节点工作流（DEC-02 乙 终态）

| 位次 | 节点 | 权威位点（唯一判定出处） | 输出类型 | 可重放 | 幂等键 |
|---|---|---|---|---|---|
| 1 | AUTHZ 鉴权 | `AccessGuard#require` | `AuthContext` | 是 | — |
| 2 | CLASSIFY 问题分类 | `EquipmentCandidateExtractor#extract` | `EquipmentTicketCandidate` | 是 | — |
| 3 | CONTEXT_LOAD 上下文装载 | `RoleConversationService#prepare` | `PreparedConversation` | **否（含写）** | 无（本代不设） |
| 4 | RETRIEVE 证据检索 | `EvidenceAssessmentService#assess` | `EvidenceAssessment` | 是 | — |
| 5 | RISK_GATE 风险判断 | `ToolCatalog#get` | `ToolDefinitionSpec` | 是 | — |
| 6 | EMIT 回答／工单草稿 | `GenerationService#generate` | `RagResponse` | 是 | `draftId` |
| 7 | APPROVAL 审批（人工） | `TicketApprovalService#approve` | `TicketApprovalResult` | 是 | `tenantId`＋`draftId`＋`idempotencyKey` |
| 8 | AUDIT 审计落账 | `ToolCallLedger#write` | `boolean` | **否（追加）** | 无 |

逐节点的合法阶段集、失败码集、可重试失败类型与机制串，见交付物②`docs\evidence\D64\contracts\node-contracts.md`（由 `WorkflowContracts.all()` 现算，非手写）。

**四条链路不变量**（WF-3a 钉死）：I1 无重入（节点至多访问一次）；I2 必收口（末节点恒 AUDIT）；I3 步序与位次同轴；I4 阶段／失败码必须落在该节点契约的集合内（越集即抛，不降级为日志）。

## 5. 状态枚举的封闭映射（DEC-03 甲 终态）

| 枚举 | 值数 | 与既有枚举的关系 |
|---|---|---|
| `WorkflowNode` | 8 | 本代净新增（骨架轴，非状态） |
| `WorkflowVerdict` | 6（ANSWER／CLARIFY／REFUSE／CONFLICT／DENIED／DEFER_TO_HUMAN） | 路由轴；其中 **4 枚要求零模型调用**（CLARIFY、REFUSE、CONFLICT、DENIED） |
| `WorkflowStage` | **18** | ＝`RagStatus` 7 ＋ `ToolStatus` 7 ＋ `TicketDraftStatus` 4 的**逐值映射并集，零新增状态词**；`authorityType()`／`authorityConstant()` 为映射单源 |
| `WorkflowFailureCode` | **16** | 三源 8／4／4，`seq()` 1..16 连续，`code()==name()` 与权威码逐字同 |

终态与非终态（交付物③现算值）：`WorkflowStage.terminal()` 为 true 的有 **14 枚**，为 false 的恰 **4 枚**——`ANSWERED`、`CLARIFY_REQUIRED`、`TOOL_OK`、`PENDING_APPROVAL`，即"可继续"态；其余（含 `APPROVED`／`REJECTED`／`EXPIRED` 与各失败态）为终态。**不得凭直觉把"回答完成"当终态**：`ANSWERED` 之后仍可能进入草稿与审批。

## 6. MCP 只读面扩至 7 枚（DEC-09 乙 终态）

- 暴露集：`search_fault_manual`、`get_device_status`、`query_ticket`、`get_ticket_detail`、`query_spare_part`、`get_spare_part_stock`、**`assess_request_risk`**。
- 三处 description 逐字一致（159 字，上限 200）——工具目录、schema 件、工厂投影同一文案源。
- 判定原语只转调 `ToolCatalog#isWriteAdmitted:177` 与 `ToolDefinitionSpec` 字段，**不复制任何阈值**；`RiskAssessView.advisoryOnly` 由 record 构造器强制 true，调用方无法伪造"可执行"语义。
- 守卫生效：`V5-G8`（工具面 11 件零业务／零数据访问 import）＋`McpSurfaceNoSecondLogicTest` 双守；写面 `create_ticket_draft` 在 MCP 结构不可达（G2 断言）。
- 帧级证据：`demo\frames\03-tools-list.json`（7 枚名集）、`42-call-assess_request_risk.json`（真传输调用）、`43-schema-sha-assess_request_risk.json`（schema 哈希）、`51-mcp-list-under-write-gates.json`（写闸开启时 MCP 面仍 7 枚只读）。

## 7. 验证结果（严格四分）

### 7.1 命令与终轮

```powershell
# PowerShell 7；必须在子模块目录执行 mvn
$env:JAVA_HOME='D:\SoftwareInstall\JDK\JDK21'
$env:MAVEN_OPTS='-Dfile.encoding=UTF-8 -Dsun.stdout.encoding=UTF-8 -Dsun.stderr.encoding=UTF-8'
$env:D64_BOOT_RUN='true'
$env:MYSQL_PASSWORD=[Environment]::GetEnvironmentVariable('MYSQL_PASSWORD','User')
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' -o test
```

**PASS**：`Tests run: 256, Failures: 0, Errors: 0, Skipped: 1`，BUILD SUCCESS（`logs\D64\mvn-15-fullreg-boot.txt`）。
**NOT RUN**：1 例＝`McpGenerationHygieneTest` G8b（M6 新仓内无前代模块源码，`assumeTrue` 门控，不得读作通过）。
**FAIL**：0。**BLOCKED**：0。
本代净新增 56 例（WF-1 24／WF-2 9／WF-3a 9／WF-3b 3／WF-4 6／WF-B 5），测试类净新增 6 件。

### 7.2 基线四枚红项的收敛

| 红项（mvn-01） | 分类 | 处置 | 终轮 |
|---|---|---|---|
| `mainTreeResidueIsWhitelisted:68` | 判据代际不适配 | G1 白名单补本代净新增件 | PASS |
| `previousModuleIsUntouched:244` | 迁移期资产缺位 | 拆 G8a 恒执行＋G8b NOT RUN | PASS＋NOT RUN |
| `manifestMatchesSources:73` | 缺 freeze 清单 | 全源码落定后 Java 现算 | PASS |
| `exposedToolNamesAreSingleSourced:147` | 同上 | 清单现取 7 枚，三源等值 | PASS |

### 7.3 真库与真容器

- 建表：`ddl-workflow-run.md` 记录前后两态（7 张 `two_` 表，除新增表外行数逐一相等）。
- WF-B 真库臂：B1–B5 **全 PASS**（`boot-workflow-run.md`），含 `DuplicateKeyException` 与"业务轴 DENIED／收口轴 ANSWER"的双向断言。
- 在册 boot 三族：B/D 24 例＋C 7 例＋WF-B 5 例＝36 例全 PASS（mvn-13）。

### 7.4 代码规模口径

- main 净新增 **18 件 Java**（＋2 件资源：DDL、schema）；test 净新增 **6 件 Java**。
- tracked 改动 **13 件／+215／−58**（`git diff --numstat` 现算）；untracked **106 件**（源码区 26＋docs 65＋logs 15）。
- main 编译最新 **474 源文件 BUILD SUCCESS**（456 基线＋18 本代）。
- 形制：本代全部新件 **CR=0、无 BOM、UTF-8**（`WorkflowRunRecorderTest.S110` 自检）。

## 8. 配置面

| 键 | 位置 | 本代取值 | 说明 |
|---|---|---|---|
| `D64_BOOT_RUN` | surefire systemProperty（`pom.xml:258`） | 默认未开 | 真容器／真库臂总门控 |
| `D64_E2E_RUN`／`D64_E2E_DRILL` | 同上 | 由 `d64.e2e.*` 驱动 | DEC-08 乙 改名项 |
| `pdfbox.fontcache` | `pom.xml:267` | `../docs/temp_docs/D64/pdfbox-cache` | 路径实体化修正 |
| `app.vector.sync-retry.enabled` | `application.yml:227` | `${D64_SYNC_RETRY_ENABLED:false}` | 默认关＝零行为差异 |
| `app.vector.fault-injection.*` | `application.yml:232-234` | `${D64_FAULT_INJECTION_*:false/0/0}` | 默认关 |
| `app.rerank.ledger-path` | `application.yml:439` | `docs/temp_docs/D64/rerank-ledger.jsonl` | 改名项 |
| `app.tool.exec-record-path` | `application.yml:505` | `docs/temp_docs/D64/tool-exec-record.jsonl` | 改名项 |
| 工具目录版本 | `tool-catalog.json:2`／matrix | **v8**（8 条目／8 rows／33 testCases） | DEC-09 乙 随行 |
| MCP 端点 | `McpServerTransportConfiguration.MCP_ENDPOINT` | `/api/v1/mcp`（装配件内恰一处） | 冻结面 |
| 身份上下文键 | `McpAuthContextBridge.CTX_KEY` | `d64.auth.context` | 冻结面，无 `d6[12]` 残留 |

## 9. 交付物与证据索引

| 交付物 | 路径 | 口径 |
|---|---|---|
| ① 工作流图 | `docs\evidence\D64\architecture\workflow-graph.md` | Mermaid（`graph TD`）＋双轨互检＋出边表＋42 键转移表＋2 条实测路径 |
| ② 节点契约 | `docs\evidence\D64\contracts\node-contracts.md` | 8 节点 × 四要素（输入／输出／失败态／可重复条件），现算 |
| ③ 状态枚举草案 | `docs\evidence\D64\contracts\state-enum-draft.md` | 4 枚枚举逐值（code／authority／terminal／seq） |
| 冻结清单 | `docs\evidence\D64\freeze\freeze-manifest.json` | 15 件六轴指纹＋7 枚工具名＋protocol／capability／gates |
| 数据库证据 | `docs\evidence\D64\db\{ddl-workflow-run,boot-workflow-run,residue-after-boot}.md` | 建表前后对账、真库臂逐帧、残留归零 |
| 演示帧 | `docs\evidence\D64\demo\frames\*`（57 件＋`_index.txt`） | 真容器真传输 MCP 全流程帧留痕 |
| 测试报告 | `docs\evidence\D64\verify\test-report.md` | 256 例逐类表、mvn-01→15 台账、数据对账 |
| 裁决与连带面 | `docs\evidence\D64\verify\adjudication.md` | 14 项裁决落地、13 件 hunk 级登记、8 项差异回写、5 项待裁决 |
| 改动面 | `docs\evidence\D64\verify\change-surface.md` | `git diff --numstat`＋untracked 全量（现算） |

## 10. 风险与已知边界

1. **本代工作流引擎是"可执行的设计件"，尚未接管主干链路**：`EquipmentChatService#chatLocked` 仍是既有编排，本代只做**契约投影**（权威位点逐一对应）。真正切换属下一议题，需单独授权。
2. **CONTEXT_LOAD 与 AUDIT 不可重放且无幂等键**：任何"失败就地重试"的实现都会多落一行（PENDING 消息／台账）。合法重跑方式只有一种——新建一次 run。
3. **`two_workflow_run` 是观测副本**，判定权威仍是工具台账；两者若不同轴，以台账为准（本代用 trace_id 同轴便于互校）。
4. **EMIT 回答轨不保证逐字重放**（含一次受控模型调用），其重跑等价性只断言终态轴一致；写轨才用 `draftId` 天然幂等键。
5. **41 枚前代遗留夹具行仍在 `two_ticket_approval`**（本代未越界清理），待用户裁决。
6. **未 commit**：全部改动以工作树形态交付，验收由用户执行。
