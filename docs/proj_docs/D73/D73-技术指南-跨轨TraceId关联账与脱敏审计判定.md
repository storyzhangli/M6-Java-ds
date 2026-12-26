# D73 技术指南｜跨轨 TraceId 关联账、脱敏行为探针与安全审计册（子模块 `D73_AW_WSAO`）

- 适用：`M6-Java-ds/D73` 起的工作流可观测与安全判定面复用；后续代际迁移时以本件为操作入口
- 技术基线（本轮 `mvn -o -B dependency:list` 现测）：JDK 21／Spring Boot `3.5.16`／Spring AI `1.1.8`／MCP Java SDK `0.18.3`／MyBatis-Plus `3.5.17`／MySQL（`two_` 表面）／Maven `3.9.16`
- 阅读顺序：§1 是什么 → §2 为什么这么切 → §3 原理 → §4 核心实现 → §5 执行流程 → §6 配置与门控 → §7 验证方法 → §8 风险与坑（在册死路）→ §9 迁移清单

## 1. 是什么

本代交付一套**只读判定件**，把"工作流实例是否可观测、是否安全"变成可机读结论，共四件能力：

| 能力 | 承载件 | 输出形制 |
|---|---|---|
| 跨轨关联账 | `WorkflowObservationLedger` | 十键判定串（`Map<String,String>`，值形如 `OK`／`BLOCK(1)／WARN(1)`）＋机读码命中＋形态分栏＋汇总串 |
| 可观测样例 | `ObservationSample` | `12` 列 `13` 竖线的 Markdown 明细表＋桶索引表＋判定行 |
| 事件／状态轨迹 | `EventStateTrace` | `8` 列 `9` 竖线的 hop 表＋`graph TD` 迁移图＋异常 hop 清单 |
| 安全审计册 | `SecurityAuditCase`／`SecurityAuditCaseBook` | 逐用例三态判定表（成立／漂移／未执行）＋六轴覆盖表 |

**它不是什么**：不是新的日志框架、不是分布式追踪实现（无 `spanId`／`traceflags`，非 W3C `traceparent` 合规形制）、不是脱敏规则的第二权威（脱敏权威仍是 `com.zl.d73.logging.LogMaskingUtils`，本代只调用不复刻）。

## 2. 为什么这么切（设计依据）

1. **字段已存在，缺的是判定**。扫描实测：`10` 张 `two_` 表里 `6` 张带 `trace_id`，`WorkflowRunRecorder`／`WorkflowStateRecorder` 已拒空透传，`uk_two_route_decision_trace` 已在册。再加列既需授权又无信息增量，因此本代把增量放在"同轴跨轨能否对账"。
2. **两张关键表天然没有 `trace_id`**（`two_ticket_draft`／`two_workflow_recovery`），故关联轴必须分三态而非二态：`DIRECT`（本表自带）／`BRIDGE`（经桥接键二跳）／`UNTRACKED`（无轴）。`ObservTrack` 逐轨声明，判定时不允许临时猜。
3. **判定必须能与缺陷区分**。所以每个结论同时给三样：机读码（`WF_OBS_*`）、判定串（含严重度计数）、属主键（哪个 TraceId／哪条轨）。OT 族的 `18` 例即逐枚断言这三元组且要求命中恰为 `1`。
4. **审计册必须能自证不空转**。因此用例册内置 `5` 枚"反例自检"（期望取契约、实算取故意变异集），它们被判"漂移"是预期结果——若整册全绿反而说明册子失效。

## 3. 原理

### 3.1 三态关联轴与二跳解析

```
        TraceId 桶分组（WorkflowObservationLedger#resolve → 上游 group 循环）
记录 r ──┬─ r.traceId 非空 ────────────────────────────────► 直接入该 TraceId 桶
         └─ r.traceId 为空 且 轨为 BRIDGE 且 runId 非空
                └─ runToTrace.get(runId) 命中 ─────────────► 并入宿主 Run 的桶
                                        未命中 ─────────────► UNRESOLVED（"（二跳未解析）"）桶
```

- `runToTrace` 只由 **RUN 轨**记录构建。由此产生一条在册依赖链：`RUN` 轨缺失时，所有 `BRIDGE` 记录必然落入未解析桶，`BRIDGE_RESOLUTION` 连带判红。OT 族把这条链显式固化为断言（`RUN_TRACK_MISSING` 单点变异同时抬升 `BRIDGE_UNRESOLVED`），防后人误改。
- 未解析桶只出 `BRIDGE_UNRESOLVED` 一条判定，**不再跑属主／绑定／覆盖三类判定**（`WorkflowObservationLedger#judge` 的 `continue` 分支）。原因：该桶天然没有 RUN／STEP 轨，照跑会把"未解析"放大成一片红，掩盖真因。

### 3.2 TraceId 形态守卫（构造期即拒收）

`ObservRecord.shapeOf(String)` 按三条在册正则归类，顺序敏感：

| 形态 | 正则（`ObservRecord` 常量） | 语义 |
|---|---|---|
| `HEX32` | `^[0-9a-f]{32}$`（`TRACE_HEX32`） | 本代 `TraceIdFilter` 自生（去横线 UUID） |
| `PREFIXED` | `^[A-Z][A-Z0-9_]{1,10}-[0-9a-fA-Z]{8,64}$`（`TRACE_PREFIXED`） | 上游透传的带前缀安全形制 |
| `LOOSE` | `^[A-Za-z0-9][A-Za-z0-9_-]{0,63}$`（`TRACE_SAFE_LOOSE`） | 外部系统短关联号 |
| `FOREIGN` | 以上皆不中 | 含空白／控制符／非法字符，**构造期抛 `WF_OBS_REJECT_*`** |

与 W3C `traceparent` 的差异：规范形如 `00-<base16(16B)>-<base16(8B)>-<flags>`，本代只保证 32 位十六进制这一段可归类，**不声称符合 W3C 分布式追踪**（`TraceIdFilter` 类注释亦明示未启用 Micrometer Tracing）。

### 3.3 十字键与严重度分层

`WorkflowObservationLedger.VERDICT_KEYS`（声明序固定，禁增删而不改文档）：

| 键 | 关联机读码（`WorkflowObservationLedger#codesOf`） | 语义 |
|---|---|---|
| `CROSS_TRACK_OWNER` | `WF_OBS_TENANT_SPLIT`／`WF_OBS_USER_SPLIT`／`WF_OBS_USER_COLUMN_FOREIGN` | 同 TraceId 的租户／用户唯一，用户轴不得落在无 `user_id` 列的轨 |
| `RUN_BINDING` | `WF_OBS_RUN_UNBOUND`／`WF_OBS_RUN_TRACK_MISSING`／`WF_OBS_TRACE_MULTI_RUN` | run 引用必须有 RUN 轨宿主 |
| `BRIDGE_RESOLUTION` | `WF_OBS_BRIDGE_UNRESOLVED` | 二跳是否解析成功 |
| `STEP_SEQUENCE` | `WF_OBS_STEP_SEQ_GAP`／`WF_OBS_STEP_SEQ_LAG`／`WF_OBS_STEP_SEQ_BEHIND` | 序号自 `1` 连续、状态轨不超前 |
| `ROUND_CAP` | `WF_OBS_ROUND_OVER_CAP` | `attempt_no` 不得越过 `LoopGuard.CHAIN_REDRIVE_CAP + 1 = 2` |
| `DURATION_AXIS` | `WF_OBS_ZERO_DURATION` | 耗时轴为 `0` 记事实（时钟未注入信号） |
| `IDENTITY_TRUST` | `WF_OBS_IDENTITY_UNTRUSTED` | 身份必须来自服务端可信凭据 |
| `MASKING` | `WF_OBS_SUMMARY_UNMASKED` | 带失败码必须已过脱敏口 |
| `TRACE_COVERAGE` | `WF_OBS_COVERAGE_PARTIAL` | 终态实例至少 RUN＋STEP＋STATE 三轨 |
| `TRACE_FORM` | 无（纯分栏） | 值形如 `OK(hex=61,prefix=0,loose=0)` |

`ObservFinding.Code` 共 `16` 枚，严重度分布固定为 **阻断 `10`／告警 `4`／事实（INFO）`2`**；OS 结构闸以源码现读枚数断言该分布，改枚数不改文档即判红。

### 3.4 脱敏探针：复用在册口，不做第二权威

`MaskingProbe` 的取样全部经 `LogMaskingUtils`＋`AccessLogProperties`，因此它测的是**在册行为**而非本代规则。在册开箱值（现读 `AccessLogProperties`）：

| 清单／参数 | 枚数或取值 |
|---|---|
| `sensitiveHeaders` | `7`（`authorization`／`proxy-authorization`／`cookie`／`set-cookie`／`x-api-key`／`x-auth-token`／`x-access-token`） |
| `sensitiveFields` | `15`（含 `password`／`token`／`secret`／`apikey`／`api-key`／`idcard`／`bankcard`… ） |
| `sensitiveExactFields` | `6`（`message`／`prompt`／`completion`／`content`／`reasoningcontent`／`reasoning_content`） |
| `maskText` | `*****` |
| `maxPayloadLength` | `2048`；超限标记 `...<truncated,originLength=N>`（`MaskingProbe.TRUNCATE_MARK`） |
| 非法 JSON 正文 | `<unparseable body, length=N>`（不回显原文） |
| `requestIdHeader`／`traceIdHeader` | `X-Request-Id`／`X-Trace-Id`，`requestIdMaxLength=64` |
| `excludePaths` | `/error`／`favicon.ico` |

**在册行为边界（OM 族已固化为断言，非缺陷但必须知道）**：`sanitizeHeaders` 只按头侧 `7` 枚清单匹配，因此裸头名 `apikey`／`api-key`／`password`／`token` **不会被掩码**；同样内容放进 JSON 正文才会命中字段侧 `15`＋精确 `6`。头侧与字段侧是两套清单，不共用。

### 3.5 审计册三态与"反例自检"

`SecurityAuditCase.Verdict.of(expectation, actual)` 由期望与实算**逐字比对**现算：任一侧为空串即 `NOT_RUN`，两侧同值即 `OK`，否则 `DRIFT`。

- 因此"未执行"用例**只能让实算侧留空**。`SecurityAuditCase.notRun(...)` 早期把原因同时填进两侧，被构造期比对判成 `HELD` 而抛 `WF_OBS_REJECT_VERDICT_MISMATCH`——这是本代修出的真设计缺陷，成因已写入类注释。
- 六轴封闭集（`SecurityAuditCase.Axis`）：`CORRELATION`（跨请求关联）／`MASKING`（日志脱敏）／`ROUNDS`（执行轮数）／`DATA_PERMISSION`（数据权限）／`TRACE_AXIS`（关联轴形制）／`STATE_DURATION`（状态与耗时轴）。用例号形制受 `^A\d{2}$` 约束。
- 本代册面：`23` 枚（产品用例 `18`＋反例自检 `5`＋未执行 `1`），终态判定成立 `17`／漂移 `5`／未执行 `1`，六轴覆盖 `6/6`。

## 4. 核心实现

### 4.1 主件清单（`com.zl.d73.workflow.observ`，10 件）

| 件 | 公开面要点 |
|---|---|
| `ObservTraceAxis` | `DIRECT`／`BRIDGE`／`UNTRACKED` |
| `ObservTrack` | 九轨封闭册；访问子 `table()`／`traceAxis()`／`bridgeKey()`／`durationBearing()`／`sequenceBearing()`／`stepNameSource()`／`statusAxis()`／`carriesUserColumn()`／`durationSource()`／`sequenceSource()`；静态 `directTracks()`／`bridgeTracks()`／`tableIndex()` |
| `ObservRecord` | `record`（13 分量）＋紧凑构造器守卫；常量 `NO_DURATION=-1`／`NO_SEQUENCE=-1`／`NO_FAILURE=""`／`NO_ID=""`；三枚形态正则；`shapeOf`／`traceShape`／`failed`／`hasDuration`／`hasSequence` |
| `ObservFinding` | `record`＋`Code`（`16` 枚，机读码前缀 `WF_OBS_`）＋`Severity`（`BLOCK`／`WARN`／`INFO`） |
| `WorkflowObservationLedger` | `of(List<ObservRecord>)`／`empty()`；`findings()`／`findings(Severity)`／`verdicts()`／`codeHits()`／`shapeHits()`／`consistent()`／`summary()`／`codesOf(String)`（静态）／`recordsOf(...)`／`tracksOf(...)`；常量 `UNRESOLVED`／`CHAIN_ATTEMPT_BOUND`／`VERDICT_KEYS` |
| `ObservationSample` | `of(traceId, ledger)`；`COLUMNS`（`12` 列）；`indexRow()`／`renderBlock(title)`／`renderVerdicts()`／`tracksCovered()`／`blockFindings()` |
| `EventStateTrace` | `Hop`（`8` 分量：`seq`／`eventKind`／`stepName`／`fromState`／`toState`／`elapsedMillis`／`verdictCode`／`failureCode`）；`of(...)`／`fromLedger(...)`；`anomalies()`／`warnings()`／`closed()`／`totalElapsedMillis()`／`renderTable()`／`renderMermaid()` |
| `MaskingProbe` | `onDefaults()`／`on(AccessLogProperties)`；`probeHeaders`／`probeQuery`／`probeJsonBody`／`probeRequestId`／`probeTruncate`／`probeJsonLine`／`probeUnparseable`；`probes()`／`failed()`／`allHeld()`／`renderTable()`／`listSizes()`／`maskText()` |
| `SecurityAuditCase` | `record`＋`Axis`（`6`）＋`Verdict`（`3`）；`of(...)`／`notRun(...)`／`carriesRawSecret(secret)`／`toRow()` |
| `SecurityAuditCaseBook` | `register`／`registerAll`／`cases`／`size`／`verdictCounts`／`axisCounts`／`drifted`／`notRun`／`allHeld`／`summary`／`renderTable`／`renderAxisTable` |

### 4.2 关键片段一：形态守卫必须走静态口

```java
// ObservRecord（主件）——紧凑构造器体内字段尚未赋值，必须调静态口，否则 NPE
public static TraceShape shapeOf(String value) {
    if (value == null || value.isEmpty()) {
        return TraceShape.FOREIGN;
    }
    if (TRACE_HEX32.matcher(value).matches()) {
        return TraceShape.HEX32;
    }
    if (TRACE_PREFIXED.matcher(value).matches()) {
        return TraceShape.PREFIXED;
    }
    return TRACE_SAFE_LOOSE.matcher(value).matches() ? TraceShape.LOOSE : TraceShape.FOREIGN;
}
```

本代实测踩点：紧凑构造器内曾直接调实例方法 `traceShape()`，`this.traceId` 尚未赋值 → NPE（`ObservStructureTest` 首轮 `2` 枚错误即此因）。凡"构造期自校验"一律先赋局部变量再判，或抽静态口。

### 4.3 关键片段二：轨册声明即库面契约

```java
// ObservTrack（主件）——构造子为 8 枚：中文名／落点／关联轴形态／桥接列／耗时轴标志／序号轴标志／步骤名口径／状态轴权威枚举
RUN("运行台账", "two_workflow_run", ObservTraceAxis.DIRECT, "",
        true, false, "entry_node + \">\" + terminal_node（路径串 node_path）", "WorkflowVerdict / WorkflowStage"),
DRAFT("工单草稿", "two_ticket_draft", ObservTraceAxis.BRIDGE, "draft_id",
        false, false, "draft_id（业务键）", "status（在册 draft 面）"),
RECOVERY("恢复尝试", "two_workflow_recovery", ObservTraceAxis.BRIDGE, "run_id",
        false, true, "source_code ＋ failed_node", "disposition_code / closing_state（在册 failure 面）");

// user_id 列轴不入构造子：用静态 EnumSet 表达"现扫事实"，避免为一列改动九行常量
private static final java.util.Set<ObservTrack> USER_COLUMN_TRACKS = java.util.EnumSet.of(RUN, STATE);
public boolean carriesUserColumn() {
    return USER_COLUMN_TRACKS.contains(this);
}
```

耗时轴与序号轴的列名来源另以 `durationSource()`／`sequenceSource()` 两个 switch 口给出（`STATE` 返回 `started_at→updated_at（跨度）`，交付物必须注明它**不是单步耗时**；`RECOVERY` 返回空串，因 `decided_at` 是单点、`budget_remained_ms` 是预算余额而非耗时）。三处实测纠偏已固化在轨册注释里：`two_workflow_recovery` **无耗时轴**；`two_approval_resume_task` **双 run 轴**（`paused_run_id`／`resume_run_id`，无单一 `run_id` 列）；`two_ticket_approval` **同带** `trace_id` 与 `request_id`。

### 4.4 关键片段三：boot 臂记录一律回读重建

```java
// ObBootTest（测试件）——判定用的 ObservRecord 一律由库面 SELECT 值重建，禁复用写入时的内存串
try (PreparedStatement ps = c.prepareStatement(
        "SELECT run_id, tenant_id, user_id, entry_node, terminal_node, node_count, final_stage,"
                + " failure_code,"
                + " TIMESTAMPDIFF(MICROSECOND, started_at, finished_at) / 1000 AS ms"
                + " FROM `two_workflow_run` WHERE trace_id = ? AND tenant_id = ?")) {
    ...
    out.add(new ObservRecord(ObservTrack.RUN, trace, ObservTraceAxis.DIRECT,
            rs.getString(1), rs.getString(2), rs.getString(3),
            rs.getString(4) + ">" + rs.getString(5), Math.max(0L, rs.getLong(9)),
            ObservRecord.NO_SEQUENCE, rs.getString(7), nullToEmpty(rs.getString(8)), true, true));
}
```

这样做的唯一目的：把 MySQL 侧的字符集、列宽、`DATETIME(6)` 差值口径纳入射程。内存臂证不了这一层。

### 4.5 数据流转

```mermaid
graph TD
    A["库表与台账（10 张 two_ 表＋tool-exec-record.jsonl）"] --> B["ObservRecord（13 分量观测记录，构造期守卫）"]
    B --> C["WorkflowObservationLedger（二跳解析、分桶、十类判定）"]
    C --> D["verdicts 十键串"]
    C --> E["codeHits 机读码命中"]
    C --> F["shapeHits 形态分栏"]
    D --> G["ObservationSample（当日件①可观测样例）"]
    C --> H["EventStateTrace（当日件②事件与状态轨迹）"]
    F --> G
    I["MaskingProbe（在册 LogMaskingUtils 取样）"] --> J["SecurityAuditCaseBook（当日件③安全审计册）"]
    D --> J
    E --> J
    G --> K["docs/evidence/D73 三件留痕"]
    H --> K
    J --> K
    C --> L["ObBootTest（门控真库臂，回读重建后判定）"]
    A --> L
    L --> K
```

## 5. 执行流程（六族测试的真实推进顺序）

1. **造样**：`ObservFixtures.traceA()`（`13` 条／`7` 轨，无缺陷锚点）与 `traceB()`（`16` 条／`9` 轨，含 `1` 条在册 INFO：恢复实例第 `6` 跳 `0 ms`）。
2. **结构闸**（OS，`12` 例）：先扫源码文本再断言语义——轨册封闭性、枚数、敏感清单、禁令集；扫描前必须剥块注释／行注释／字符串字面量（单趟字符扫描，非正则）。
3. **跨轨关联**（OT，`18` 例）：对 `mutants()` 的 `16` 枚单点变异逐枚断言三元组；耦合关系（`RUN_UNBOUND` ⇒ 连带 `TRACE_MULTI_RUN`；`RUN_TRACK_MISSING` ⇒ 连带 `BRIDGE_UNRESOLVED`）以显式断言固化。
4. **脱敏行为**（OM，`14` 例）：经 `MaskingProbe` 对在册口取样，含"截断必须喂合法 JSON"这一形制约束（非法 JSON 会永走 `unparseable` 短串，截断路径不可达）。
5. **审计册**（OA，`14` 例）：逐用例三态、六轴覆盖、反例自检必须出现漂移、未执行必须给原因。
6. **交付物**（OD，`14` 例）：三件渲染形制断言（列数／竖线数／Mermaid 节点与连线数／未知 TraceId 禁产空样例）＋写盘回读自证＋二次渲染与盘上逐行相等（幂等）。
7. **真库臂**（OB，`8` 例，需 `D73_BOOT_RUN=true`）：列面三方对账 → 夹具写库 → 回读重建建账 → 十键断言 → uk 承载 → 摘要落地 → 按租户清理并对账行数。

## 6. 配置与门控

| 项 | 值／位置 | 说明 |
|---|---|---|
| 门控变量 | `D73_BOOT_RUN=true` | 未设置时 `ObBootTest` 整类不执行（`@EnabledIfEnvironmentVariable` 的 `matches` 按正则解释） |
| 批次标识 | `D73_BATCH_ID='D73-<阶段>-<名>'` | 本代已用 `D73-F3-observ`；终轮约定 `D73-F5-final` 连跑两轮；空值时证据件写 `UNKNOWN` |
| 注解段形制 | `@SpringBootTest(properties = {...})`＋`@ActiveProfiles("tool")`＋`@TestInstance(PER_CLASS)`＋`@TestMethodOrder(OrderAnnotation)`＋`@Import(BootTestFixture.class)` | 与在册 `workflow/regress/RegressBootTest.java` 同形制，便于横向比对 |
| 关键属性 | `app.tool.enabled=true`、`spring.ai.mcp.server.enabled=false`、`app.ai.mode=mock`、`app.access.enabled=false`、`logging.level.root=WARN`、`app.tool.ledger-path`／`app.tool.exec-record-path` 指向 `docs/temp_docs/D73/boot/` | 台账与执行记录落临时件目录，禁污染证据目录 |
| 上下文桩 | 三枚 `@Bean @Primary` Mockito 桩（`SimilarityRetrievalService`／`VectorReconciliationService`／`DocumentVectorIndexService`） | 本机无 PG 实例，桩的作用域仅是把容器撑起来；OB 族不调用桩的任何方法 |
| 口令 | 只从 `HKCU:\Environment` 的 `MYSQL_PASSWORD` 读入进程环境 | 禁写入任何文件、日志、证据件 |
| 夹具命名 | 租户 `two-fixture-` 打头（本代 `two-fixture-d73-observ`）、链号确定性派生 | 清理谓词只用租户／链号，禁按表全清 |

## 7. 验证方法（判据 ↔ 证据映射）

| 主题要求 | 判据落点 | 证据件 | 结果 |
|---|---|---|---|
| 每个流程实例记录 TraceId／步骤名／耗时／状态／安全审计字段 | 五轴逐记录可追溯＋未知键必抛 | `observability-sample.md`＋OS／OB-2 | PASS |
| 跨请求关联检查 | 十键中 `CROSS_TRACK_OWNER`／`RUN_BINDING`／`BRIDGE_RESOLUTION` 的逐枚变异三元组 | `event-state-trace.md`＋OT 族 | PASS |
| 日志脱敏检查 | 头／Query／正文／截断／单行化／非法体／requestId 七类取样 | `security-audit-cases.md` 的探针表＋OM 族 | PASS |
| 执行轮数检查 | `attempt_no` 对上界 `2` 的越界拦截＋库面 uk 实测 | OB-6 帧 | PASS |
| 数据权限检查 | 身份来源轴＋跨租户必判红＋在册偏差登记 | `security-audit-cases.md`＋OA／OB-4 | PASS |
| 全量无红且可复现 | 同批次两遍汇总行逐字相同 | `logs/D73/D73-run-16-f5-full-a.log`／`-17-…-b.log`＋`verify/test-report.md` | `1059/0/0/1` |

单族复现（PowerShell 7，在模块根）：

```powershell
$env:D73_BATCH_ID = 'D73-F3-observ'
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' -o -B test '-Dtest=ObservCorrelationTest' 2>&1 | Out-File -LiteralPath 'logs\D73\D73-run-6c-ot.log' -Encoding utf8
# 真库臂
$env:MYSQL_PASSWORD = (Get-ItemProperty -LiteralPath 'HKCU:\Environment' -Name MYSQL_PASSWORD).MYSQL_PASSWORD
$env:D73_BOOT_RUN = 'true'
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' -o -B test '-Dtest=ObBootTest' 2>&1 | Out-File -LiteralPath 'logs\D73\D73-run-15-ob.log' -Encoding utf8
```

## 8. 注意事项与在册死路（复用本代件前必读）

1. **`record` 紧凑构造器内不得调实例方法**——字段尚未赋值（§4.2）。
2. **枚举枚数、机读码、敏感清单必须现读源码**，不得凭记忆或旧文档：本代两次因此判错（敏感字段 `13`→实 `15`；阻断码 `9`→实 `10`）。
3. **断言渲染文本的标点必须与源码全／半角一致**：判定串分隔符是全角 `／`，`汇总串` 里是"记录 N 条／…"全角斜杠，`summary()` 的等号是半角 `=`。
4. **账本 API 值形制须现读**：`verdicts()` 是 `Map<String,String>` 而非计数对象；`codeHits()` 的键是 `ObservFinding.Code` 枚举；`codesOf(...)` 是**静态**方法返回该键声明的码列表（不是命中数）；对未知键调用会抛 `WF_OBS_REJECT_VERDICT_KEY`。
5. **截断类取样必须喂合法 JSON**，否则永走 `unparseable` 短串（探针形制缺陷，本代已修）。
6. **库面表集不等于本代建表文件表集**：真库另有前代向量表 `2` 张，任何"表集合全等"断言都要先界定射程（OB-1 采用"库面 ⊇ DDL 集合"）。
7. **裸 JDBC 抛 `java.sql.SQLException`**（唯一键冲突 `SQLState` 前缀 `23`），不是 Spring 的 `DataAccessException` 包装；只有经 `JdbcTemplate`／MyBatis 才会被翻译。
8. **表名解析要先排除注释行里的 `CREATE TABLE IF NOT EXISTS`**（在册 DDL 大量把约束写进头部注释），否则"零命中/表集合"类结论会错——本代 `scan-01` 的 `request_id` 误判即同类根因。
9. **清理谓词只用租户或链号，且必须前后对账行数**；测试副作用（写库）不是业务改动，不得留在库面。
10. **门控未开时禁写证据件**：`ObBootTest` 若在未开门环境被跳过，不得由人工补一份"看起来通过"的件。
11. **结构闸扫源码须单趟字符扫描**剥注释与字符串字面量，正则多趟会假命中（D72 已证，本代沿用）。
12. PowerShell 细节：`Set-Content -Encoding UTF8` 带 BOM（须用 `UTF8Encoding($false)`）；`Select-String -LiteralPath 目录 -Include` 静默返空且无 `-Recurse`；变量名大小写不敏感（脚本内累加量需 `sum*` 前缀避免撞名）；`New-Item` 无 `-LiteralPath` 参数。

## 9. 向 D74 迁移时的操作清单

1. 复制 `com.zl.d73.workflow.observ` 主件 10 件 → 改名包根；**轨册按新代库面重扫**（`information_schema` 现查，勿沿用本代列数）。
2. `McpGenerationHygieneTest` 的代际封闭集需**手工补回上一代目录名**——迁移脚本会把判据字面量里的代际号一并替换（本代 F1 红项根因，必现）。
3. `freeze-manifest` 必须以新代脚本重锚（`D73FreezeManifest.ps1` 为模板；注意 `Pick` 正则不要带前导冒号，否则三枚版本落 `UNKNOWN`）。
4. 测试报告脚本 `D73TestReport.ps1` 为模板：分组累加量用 `sum*`、批次串从"证据件正文自述＋日志两处目录"现扫、`New-Item` 用 `-Path`；报告件必含"当日件盘上回读"表（读字节流而非内存值）。
5. 当日三件的写盘落点固定 `docs/evidence/D74/{observability,trace,audit}/`，且由测试生成，禁手写。

## 10. 外部参考

- 《Logging :: Spring Boot Reference Documentation | Spring Boot 参考文档・日志》：[https://docs.spring.io/spring-boot/3.5/reference/features/logging.html](https://docs.spring.io/spring-boot/3.5/reference/features/logging.html)（官方文档；§3.4 的 MDC／pattern 相关背景）
- 《Tracing :: Spring Boot Reference Documentation | Spring Boot 参考文档・链路追踪》：[https://docs.spring.io/spring-boot/3.5/reference/actuator/tracing.html](https://docs.spring.io/spring-boot/3.5/reference/actuator/tracing.html)（官方文档；界定 §1"本代不是分布式追踪实现"的边界）
- 《Trace Context（W3C Recommendation）| 追踪上下文（W3C 正式推荐标准）》：[https://www.w3.org/TR/trace-context/](https://www.w3.org/TR/trace-context/)（技术标准；§3.2 形态守卫与其 `traceparent` 形制的差异依据）
- 《MySQL 8.4 Reference Manual :: The INFORMATION_SCHEMA COLUMNS Table | MySQL 8.4 参考手册・COLUMNS 表》：[https://dev.mysql.com/doc/refman/8.4/en/information-schema-columns-table.html](https://dev.mysql.com/doc/refman/8.4/en/information-schema-columns-table.html)（官方文档；OB-1／OB-2 列面对账视图）
- 《JUnit 5 User Guide | JUnit 5 用户指南》：[https://junit.org/junit5/docs/current/user-guide/](https://junit.org/junit5/docs/current/user-guide/)（官方文档；§6 门控注解语义，`matches` 为正则）
- 本仓内权威件（优先级高于本指南）：`E:\AI\project\AGENTS.md`、`E:\AI\project\AI-Learning-two-lp\AGENTS.md`、`docs/temp_docs/D73/D73-scan-01-骨架基线与既有面.md`、`docs/temp_docs/D73/D73-scan-02-任务书与裁决.md`
