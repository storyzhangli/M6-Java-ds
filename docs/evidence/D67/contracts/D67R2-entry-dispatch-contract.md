# D67-R2 入口派发契约件（受控投影面）

迭代=`D67-R2`　HEAD=`7ae2ead`（零 commit／零 push）　口径来源＝本轮源码现读（`RouteEntryDispatcher.java` 436 行／`RouteEntryConfiguration.java` 156 行／`EquipmentChatService.java` 336 行）

本件是**接口契约登记**，不是设计说明：每条形制都在 R2 测试里有对应断言位（右列），改其一即红。

## 1. `RouteEntryDispatcher.Outcome`（8 枚，封闭）

| 值 | 语义 | 执行体次数 | 台账入账 | 调用方（入口）处置 | 断言位 |
| --- | --- | --- | --- | --- | --- |
| `DISPATCHED` | 判定放行且非自身分支，已转调既有执行入口 | 1 | 是 | 返 16 参 `mode=routed` 响应 | `RE-1-01/03/04`／`RE-E-02/03` |
| `OWN_BRANCH` | 命中调用入口自身分支，或 `dispatchForeign=false` | 0 | 是 | 返 `null` → 走既有主链 | `RE-E-01` |
| `CLARIFY` | 低置信／并列，落既有澄清轨 | 0 | 是 | 返 `null` → 走既有主链 | `RE-E-09` |
| `UNSUPPORTED` | 不在册能力面（P1-⑤ 受控出口） | 0 | 是 | 抛既有 4001 通道 `RetrievalException` | `RE-E-08`／`RE-B-6` |
| `DENIED` | 权限预判拒绝（身份基线在册时） | 0 | 是 | 抛 4001，`errorCode`＝在册 `TOOL_DENIED_*` | `RE-E-04/05` |
| `ADVISORY_DENIED` | 同上结论，但平台未启身份体系（`AccessGuard` bean 缺席） | 0 | **是** | 返 `null` → 主链自带闸再判一次 | `RE-E-07`／`RE-B-4` |
| `EXECUTOR_ABSENT` | 该分支无登记执行入口 | 0 | 是 | 返 `null` + `WARN` 日志 | `RE-4-02` |
| `EXECUTOR_FAILED` | 执行入口抛异常 | 1 | 是 | 抛 4001，`reasonCode=RT_ENTRY_EXECUTOR_FAILED:异常简名` | `RE-4-01` |

- `Outcome#mustRefuse()`＝`DENIED ∪ UNSUPPORTED ∪ EXECUTOR_FAILED`（三枚受控拒答族）。
- 枚数与名序由 `RE-6-06` 钉死（枚数＝8 且三枚属受控拒绝）；`RouteBranch`／`RouteGate`／`WorkflowFailureCode` 等结论轴枚数由 `RE-S-03` 复述在册值，锚表由 `RE-S-04/05` 钉住（R2 **零扩枚、零新增规则**）（R2 **零扩枚**）。

## 2. `EntryResult`（`record`，6 组件）

```java
public record EntryResult(Outcome outcome, RouteDecision decision, String payload,
                          String reasonCode, int executorCalls, String traceId) { }
```

| 不变量 | 建立位置 | 断言位 |
| --- | --- | --- |
| `outcome`／`decision` 非空 | 紧凑构造器（`RouteEntryDispatcher.java:176-177`，构造即校验，R2 无独立负向用例，登记遗留 L-3） | 间接由全部 `RE-*` 臂成立 |
| `executorCalls ∈ {0,1}`（越界抛 `IllegalStateException("RT_ENTRY_CALLS_ARITHMETIC: …")`） | 紧凑构造器 | `RE-6-01` |
| `payload` 仅 `DISPATCHED` 非空 | 派发分支 | `RE-1-01`／`RE-4-01`／`RE-B-5/7` |
| `fallsBackToCaller()`＝`OWN_BRANCH ∪ CLARIFY ∪ EXECUTOR_ABSENT ∪ ADVISORY_DENIED` | 方法体 | `RouteEntryDispatcherTest.java:85/221/279/378` |
| `traceId` 由调用方提供（本件不生成） | `routeAtEntry` 形参 | `RE-E-12`（真表 `trace_id` 形制 `WFS-`＋32 位十六进制） |

## 3. 出口原因码常量（入口侧，**不入库**）

| 常量 | 值 | 出现处 |
| --- | --- | --- |
| `REASON_UNSUPPORTED` | `RT_ENTRY_UNSUPPORTED_CAPABILITY` | `UNSUPPORTED` 出口的 `reasonCode`／`RetrievalException.errorCode` |
| `REASON_EXECUTOR_ABSENT` | `RT_ENTRY_EXECUTOR_ABSENT` | 无执行体臂 |
| `REASON_EXECUTOR_FAILED` | `RT_ENTRY_EXECUTOR_FAILED` | 执行体抛异常臂（带 `:异常简名` 后缀） |
| `REASON_OWN_BRANCH` | `RT_ENTRY_OWN_BRANCH` | 自身分支臂（`route()` 内部） |
| `REASON_JOURNAL_FAILED` | `RT_ENTRY_JOURNAL_FAILED` | 台账写失败（写失败不改判，另由 `journalFailureCount()` 计数） |

**契约边界**：以上五值**不在** `WorkflowFailureCode`（18 枚封闭枚举）内，故 `two_route_decision.failure_code`
列禁止承载它们——`MybatisRouteDecisionRepository.java:82/199` 的在册闸（白名单＝`WorkflowFailureCode` 枚举名 ∪ 空串）会以 `RT_LEDGER_REJECT_CODE_OFF_AXIS` 拒写。
入口出口码的权威落点是 `EntryResult.reasonCode()` ＋ 服务日志 ＋ HTTP 4001 通道的 `errorCode`。
（申报项 `D67R2-verify-matrix.md` §6-D4，取舍理由见 `adr/ADR-D67R2-02`。）

## 4. 受控投影行（派发结果对外唯一形态）

```
route-dispatch tool=<在册工具名> status=<ToolExecutionResult.status> reason=<reasonCode，可空> items=<totalCount>
```

- 前缀常量 `RouteEntryConfiguration.PAYLOAD_PREFIX = "route-dispatch "`；装配只取 `RouteCatalogBindings.toolsOf(branch)` 的**首枚**在册工具（单源，禁另写映射表）。
- 请求体定形：`new ToolInvocationRequest(tool, catalog.catalogVersion(), args, false)`——`dryRun` 恒 `false`，目录版本随装配现取（`ToolCatalog.catalogVersion()` 现值 `v10`）。
- `args` 只直填在册必填 `search_fault_manual.query`＝本轮原文；**其余必填缺位一律不在入口补齐**（由执行体自报，如草稿支 4 枚必填缺失的正确表现是执行体被调一次并回 `TOOL_ARGS_INVALID`）。
- 投影行只带工具名／状态／原因码／计数四段（`RE-B-5/7` 实测 `items=0` 亦只报计数）；命中行正文与凭据的外泄闸仍在工具层（R1 的 R6 纪律），**R2 未新增该侧断言，登记为遗留 L-2**。派发件对主链零引用由 `RE-S-11` 证（接管不改链），卫生闸由 `RE-S-10` 证。

## 5. 分支→执行入口绑定表（R2 现读，四支）

| 分支 | 在册工具（首枚） | 在册必填 | 派发前置闸（路由层） | 工具层闸（保留不替代） |
| --- | --- | --- | --- | --- |
| `KNOWLEDGE_QA` | `search_fault_manual` | `query` | `CONTEXT`＋`SCOPE` | 目录 `required`／角色／写面闸＋`PermissionScope` |
| `DEVICE_STATUS` | `get_device_status` | 无（`allowed`: `deviceId`/`deviceModel`/`faultCode`） | `SCOPE` | 同上（本支为入口自身分支，默认交回主链） |
| `TICKET_QUERY` | `query_ticket` | 无 | `ROLE`（非管理员→`TOOL_DENIED_ROLE`） | `requireAdmin`（非管理员零端口调用） |
| `TICKET_DRAFT` | `create_ticket_draft` | `deviceIdentifier`/`faultCode`/`faultOccurredAt`/`symptomSummary` | `WRITE`（`writeAdmitted` 为假→`TOOL_SIDE_EFFECT_FORBIDDEN`） | `R4_WRITE_SCOPED`＋`app.tool.allow-write`＋自报 `userId`/`tenantId` 属 `forbiddenFields` |

## 6. 可信身份投影链（P0-② 的唯一通路）

```
HTTP 头 → AuthContextFilter → AuthContextHolder(ThreadLocal)
        → RouteEntryDispatcher#trustedPrincipal()   ← 本轮唯一读取点
        → RoutePrincipal.of(AuthContext, writeAdmitted)
        → RouteRequest(message, previousMessages, draftRequested, principal)
```

- 三条形制路径全部不可达：① 话语自称（「我是 admin」）；② `ChatRequest.variables` 塞 `userId`/`role`/`tenantId`；③ 模型生成的工具入参同名字段（`ToolCallContext` 由服务端 `AuthContextHolder`＋`AccessPolicyService` 现建，工具入参无该形参位）。
- 无上下文 ⇒ `RoutePrincipal.anonymous()`（`present=false`）；紧凑构造器保证 `!present && (admin || deviceScopeOpen)` 抛 `RT_PRINCIPAL_INCOHERENT`（禁"匿名却带特权"的形制）。
- `principal == null` 直接 `RT_REQUEST_PRINCIPAL_ABSENT`（R1 在册契约，R2 复用未改）。
- 断言位：`RE-I-01..13`（尤其 `RE-I-04/05/06/07/08` 四条自报路径）、`RE-E-06`、`RE-B-3`。

## 7. `mode` 轴扩展与既有契约的关系

| 面 | R1 | R2 | 变化性质 |
| --- | --- | --- | --- |
| `EquipmentChatResponse` 组件数 | 16 | 16 | **零改动** |
| `mode` 取值 | `rag`／`rules` | 追加 `routed` | 新增枚举值位（R1 `ML-10-02` 轴断言在全量 598 例中继续 PASS） |
| `clarificationRequired`／`citations`／`knownFacts`／`candidateExtraction` | 主链结论 | 派发臂固定 `false`／`[]`／`[]`／`null` | 留空表，禁伪造（`RE-E-02`） |
| REST 路径与状态码族 | `POST /api/v1/equipment/chat`，4001 受控通道 | 同 | 零改动；受控出口复用 `RetrievalException(ResultCode.PARAM_INVALID, 文案, reasonCode)` |
