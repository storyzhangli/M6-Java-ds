# D67-R2 决策记录（入口接管形制）

迭代=`D67-R2`　基线 HEAD=`7ae2ead`　判定依据＝R1 在册文档 L127／技术指南 §8 第 1 条（明文「本代未接管生产入口」）＋本轮实测引用面
本件是**取舍记录**，不是实现说明；每条含「选项—裁决—理由—后果—复盘点」，供 D68 与后续验收直接引用。

## ADR-R2-01｜接管落点选在 `EquipmentChatService#chatLocked`，不新建门面

| 项 | 内容 |
| --- | --- |
| 选项 甲 | 在 `chatLocked` 内、历史读取与 `mainline.run` 之间插一次 `routeAtEntry`（本轮采纳） |
| 选项 乙 | 新建 `RoutedChatFacade` 置于 Controller 与 Service 之间，由门面决定走路由还是走主链 |
| 选项 丙 | 只在 `WorkflowMainline` 内部加节点（链内路由） |
| 裁决 | **甲** |
| 理由 | ① 用户硬约束「不推翻当前实现」：乙要动 Controller 装配与既有测试 8 处构造点，丙要改 1044 行的在册主链且把路由结论塞进状态轴（`WorkflowVerdict` 六枚封闭，改即越权）；② 甲的插入位天然拿到 `previous`（同会话历史）与 `runId`，是台账与主链同轴的最小前提；③ `mainline.run` 在源码里只有一处调用点，可被 `RE-S-08` 钉住"先路由后主链"，比新增门面更可测 |
| 后果 | 入口新增 1 枚实例字段（协作者计数 3→4，仍在 `ML-10-01` 上限内）；`routeAtEntry` 返回 `null` 的四条形制必须逐字回落 R1 行为（`RE-E-01/07/09/10` 钉） |
| 复盘点 | 通用 chat 入口（`ChatController → KnowledgeChatOrchestrator`）未接管 ⇒ 登记边界 D6（`verify/D67R2-verify-matrix.md` §6）；若 D68 要接管第二枚入口，`ownBranch`／`dispatchForeign` 两个形参已是为此留的位，无需再改派发器 |

## ADR-R2-02｜UNSUPPORTED 判据只用在册信号，不扩枚举、不补锚、不新增阈值

| 项 | 内容 |
| --- | --- |
| 选项 甲 | 复用已在册信号组合判 UNSUPPORTED：零词面锚（`RouteSignals.isSilent()`）＋事实轴已评且为零＋文本非空白＋同会话历史也无在册锚（本轮采纳） |
| 选项 乙 | 给 `RouteBranch` 追加第 6 枚 `UNSUPPORTED`，或给 `WorkflowVerdict`／`WorkflowFailureCode` 扩枚 |
| 选项 丙 | 为覆盖缺口补锚词（把「开一单」「机器现在如何」等写进 `RouteAnchors`） |
| 裁决 | **甲**；乙、丙拒 |
| 理由 | ① 用户硬约束「不要继续增加新的路由规则」——丙正是新增规则；② 三族枚数由 R1 的 `RouteStructureTest` 与本轮 `RE-S-03` 双向钉死，乙必红且属公共契约变更（未授权）；③ 甲的四个判据全部来自已存在的事实位，不引入新阈值（`RE-S-04` 证锚表总数 50、四支枚数 KQ14/DS13/TQ11/TD12 逐字未变） |
| 关键实测 | `MainlineFixture.MSG_FULL`（"数控机床 型号：CK-6150 … 报警码 E-412 主轴过热 已停机"）**词面零锚**，但真提取器给出事实轴 ⇒ 若 `facts=null` 直接判不支持，会把在册设备话语误判成超范围（R1 样例 S23 正是靠事实轴抬到 HIGH）。故引入可选 `FactsProbe`，且**无投影位或投影抛错时 UNSUPPORTED 整体关闭**（"缺结论≠空结论"，`RE-3-03/04`） |
| 后果 | ① 台账 `failure_code` 只能记路由原判（`CLARIFY`＋空串），入口出口码 `RT_ENTRY_*` 五枚**不落库**（`MybatisRouteDecisionRepository.java:82/199` 的在册闸会拒），权威落点改为 `EntryResult.reasonCode()`＋日志＋HTTP 4001 `errorCode`——`RE-B-6` 实测成立；② 词面覆盖缺口型话语在冷会话下会以"不支持"而非"澄清"出口回出（D7，待用户裁决是否收紧） |
| 复盘点 | 真样本累积后（D68 若开台账读取），应统计「UNSUPPORTED 出口且主链其实可答」的误判率，再决定是否补锚——补锚属新增规则，须重新授权 |

## ADR-R2-03｜身份基线缺席时 DENIED 降级为 `ADVISORY_DENIED`

| 项 | 内容 |
| --- | --- |
| 形制 | `identityRequired` 判据＝容器内 `AccessGuard` bean 在否（`RouteEntryConfiguration.java:96` 的 `accessGuardProvider.getIfAvailable() != null`） |
| 裁决 | 基线在册（生产形态）⇒ `DENIED` 真拦；基线缺席 ⇒ `ADVISORY_DENIED`：**结论仍入台账、执行体调用数仍为 0、由调用方回落主链再判一次** |
| 理由 | `app.access.enabled` 默认 `false` 且 `AccessConfiguration` 是 `@ConditionalOnProperty(true)` ⇒ 本地形态既无 `AccessGuard` 也无 `AuthContextFilter`，不存在可信身份源。若路由层在无身份源时仍硬拒，等于把路由层判成比平台授权基线更严的第二套闸，且会让"路由已接管"的本地演示与回归全部不可达 |
| 边界（必须说清） | `ADVISORY_DENIED` **不是放行**：派发器自身仍零执行体（`RE-2-05`），只是把拦截决定权交回主链既有闸；全量回归 `598` 例中生产形态（身份基线在册）的拒绝臂为 `RE-2-01..04`／`RE-E-04/05`／`RE-I-12` |
| 实测偏差 | 首版 `RE-E-07` 期望"无 `AuthContext` 时主链照跑"，实跑抛 `RetrievalException`——主链 N1 自身要求身份（R1 在册行为）。修正为"普通用户身份＋基线关闭"形状 ⇒ 结论：**降级面只保证本地形态可用，不保证无身份可用**（D2） |
| 待裁决 | 用户是否接受"P0-④ 拒绝时执行体 0 次"的表述范围包含该降级臂（本轮所有 DENIED 族形制下执行体计数均为 0，故技术上一致） |

## ADR-R2-04｜新件放 `workflow.route.entry` 子包，不入 route 包根

| 项 | 内容 |
| --- | --- |
| 触发事实 | R1 的 `RouteHygieneTest#rt7_01_file_count` 把 route 包根 `*.java` 文件集钉成「与在册 17 类逐字相同」，且列举**非递归**（子目录不可见） |
| 裁决 | 放子包 `entry`；另立 `RE-S-01` 钉 entry 件数＝2、`RE-S-02` 复述包根仍 17＋mapper 1 |
| 理由 | 包根塞新件必红＝R1 交付面被 R2 改写，违反"不推翻当前实现"；子包既守前代守卫，又为 R2 建立独立件数闸（后续加件必须同步改 `RE-S-01`，改动可见） |
| 后果 | 测试面同样落 `entry` 子包（6 件），`RouteFixture` 的在册名册（24 样例／6 歧义／5 澄清）零改动（`RE-S-14` 复算） |

## 时序（接管后的一次真实请求）

```mermaid
graph TD
    A["POST /api/v1/equipment/chat"] --> B["AuthContextFilter 写 ThreadLocal"]
    B --> C["EquipmentChatService#chat 分段锁"]
    C --> D["loadPreviousUserMessages 同会话历史"]
    D --> E["RouteEntryDispatcher#routeAtEntry"]
    E --> F["trustedPrincipal: AuthContextHolder -> RoutePrincipal"]
    F --> G["IntentRouter#route(RouteRequest, facts)"]
    G --> H["RouteDecisionJournal 追加判定行"]
    H --> I{"出口分派"}
    I -->|"DISPATCHED"| J["BranchExecutor -> ToolInvokeService#invoke(在册工具)"]
    J --> K["mode=routed 的 16 参响应"]
    I -->|"DENIED / UNSUPPORTED / EXECUTOR_FAILED"| L["RetrievalException 4001 受控出口"]
    I -->|"OWN_BRANCH / CLARIFY / EXECUTOR_ABSENT / ADVISORY_DENIED"| M["返回 null: WorkflowMainline#run 八节点主链"]
    M --> N["既有 16 参响应(mode=rag/rules)"]
```

**双重闸要点**：`I --> J` 之后仍要过工具层自己的闸（`RE-B-7` 实测真容器里返回
`status=DENIED reason=TOOL_DENIED_CONTEXT`）——路由放行≠工具放行，`mainline.run` 与工具链一行未改。
