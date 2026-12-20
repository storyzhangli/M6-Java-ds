# D67-R2 验证矩阵（命令、结果、口径与六项验收映射）

生成时刻=2026-12-20 23:50:40（`Get-Date` 现取）　迭代=`D67-R2 暴露路由接管真实入口`
仓库=`E:\AI\project\AI-Learning-two-lp\M6-Java-ds`　HEAD（未动）=`7ae2ead`　执行子模块=`D67/D67_AW_RABB`

## 1. 统计口径声明

- **测试类数**：取 `target/surefire-reports/*.txt` 文件数（每个测试类一份报告），非源码 `class` 计数。
- **用例数**：取 surefire 报告首行 `Tests run:` 的现值求和，与 Maven 汇总行互检（本件两者同值 598）。
- **`@Test` 注解数**：正则 `^\s+@Test\s*$` 逐枚现数；`@TestPropertySource`／`@TestInstance`／`@TestConfiguration` 不计（`RouteEntryBootTest` 的裸 token `@Test` 命中 11，扣除三枚类级注解后为 8，与 surefire 同值）。
- **行数/字节/BOM/CRLF**：`[IO.File]::ReadAllBytes/ReadAllLines` 现算；该线前代同类件为 UTF-8 无 BOM＋LF，本代新件与之对齐（实测 crlf=0、bom=no 逐件成立）。
- **三态**：只允许 `PASS`（已执行且通过，附命令）／`FAIL`（已执行失败，附实际错误）／`NOT RUN`（未执行）。

## 2. 实际执行命令与结果

| # | 命令（均在 `D67/D67_AW_RABB` 目录，Shell=PowerShell 7.6.4） | 结果 | 三态 |
| --- | --- | --- | --- |
| 1 | `mvn -o compile`（主源码三件改动后） | `BUILD SUCCESS`，`EXIT=0` | PASS |
| 2 | `mvn -o test -Dtest=RouteEntryDispatcherTest,RouteEntryIdentityTest,RouteEntryStructureTest,RouteEntryIntegrationTest` | `Tests run: 70, Failures: 0, Errors: 0, Skipped: 0` | PASS |
| 3 | `mvn -o test-compile`（boot 臂首编） | 2 处符号错（`MainlineFixture.MemoryStepRepository.rows` 跨包不可访；`com.zl.d67.tool.service` 包名错） | FAIL（已修） |
| 4 | `D67_BOOT_RUN=true; mvn -o test -Dtest=RouteEntryBootTest` | `Tests run: 8, Failures: 3, Errors: 0`（见 §5 偏差 D1/D2/D3） | FAIL（已修） |
| 5 | 同命令复跑 | `Tests run: 8, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 17.76 s` | PASS |
| 6 | `D67_BOOT_RUN=true; mvn -o test`（全量回归，日志 `logs/D67/D67R2-run-1-full.log`，224933 B） | `Tests run: 598, Failures: 0, Errors: 0, Skipped: 1`　`BUILD SUCCESS`　`EXIT=0` | PASS |
| 7 | `git diff --name-only`／`git status --porcelain`（跑测后复验） | 见 §4 | PASS |

## 3. R2 计数矩阵（现算）

| 件 | 类型 | 字节 | 行 | `@Test` | surefire |
| --- | --- | --- | --- | --- | --- |
| `RouteEntryDispatcher.java` | 主源码 | 23679 | 436 | — | — |
| `RouteEntryConfiguration.java` | 主源码 | 9286 | 156 | — | — |
| `EquipmentChatService.java` | 主源码（改） | 19113 | 336 | — | — |
| `RouteEntrySupport.java` | 测试支撑（非测试类） | 9565 | 228 | 0 | — |
| `RouteEntryDispatcherTest.java` | 测试类 | 31122 | 532 | 29 | 29 |
| `RouteEntryIdentityTest.java` | 测试类 | 12453 | 238 | 13 | 13 |
| `RouteEntryIntegrationTest.java` | 测试类 | 21733 | 381 | 14 | 14 |
| `RouteEntryStructureTest.java` | 测试类 | 14470 | 289 | 14 | 14 |
| `RouteEntryBootTest.java` | 测试类 | 23980 | 437 | 8 | 8 |
| **合计** | **5 测试类＋1 支撑类＋3 主源码** | — | — | **78** | **78** |

- 全量：**598 例（49 个测试类）**；R1 基线 **520 例（44 个测试类）**；差值 **78=78** 逐类相加一致，无失踪用例。
- `Skipped: 1` 与 R1 同值：既有跨仓臂（不在本轮授权面）继续 `NOT RUN`。
- `mvn -o test` 全量耗时与 R1 同数量级（日志首行时间戳与汇总行核对，无新增慢臂）。

## 4. 工作区改动面复验（跑完检查，规范 §4.3）

```
 M D67/D67_AW_RABB/src/main/java/com/zl/d67/equipment/EquipmentChatService.java
?? D67/D67_AW_RABB/src/main/java/com/zl/d67/workflow/route/entry/     （2 件）
?? D67/D67_AW_RABB/src/test/java/com/zl/d67/workflow/route/entry/     （6 件）
?? docs/evidence/D67/db/boot-route-entry-r2.md
```

- 授权面命中：主源码 1 改＋2 新，测试 6 新，证据 1 新 ⇒ **零未授权源码改动**。
- `docs/temp_docs/D67/`（含 `D67R2-git-baseline.txt`、`D67R2-test-sideeffect-diff.txt`、`D67R2-run-*.log` 等）为 gitignore 面，不入 `status`，**未删除任何前代临时件**。
- **零 commit／零 push／零分支改动**（`git rev-parse --short HEAD` 仍 `7ae2ead`）。
- **零 DDL、零越界 DML**：本轮唯一库面写入是 `two_route_decision` 的 `trace_id LIKE 'two-fixture-d67r2b-%'` 谓词行，`@AfterAll` 删 4 行→残留 0，并对 `two_mainline_step`／`two_workflow_state`／`two_ticket_draft`／`two_auth_principal` 四表做前后行数同值核对（见 `db/boot-route-entry-r2.md`）。

### 4.1 测试副作用与恢复（规范 §4.3 强制项）

全量回归使 **13 件 R1 证据件被同名测试重写**（`docs/evidence/D67/db/*.md` 4 件、`demo/frames/*.json` 9 件）；
`git diff --stat`＝**66 增 66 删**，逐行比对差异仅为「生成时刻／逐帧时间戳」，内容值逐行同值（这本身是主链确定性的旁证）。
处置：差异全文归档 `docs/temp_docs/D67/D67R2-test-sideeffect-diff.txt`（27856 B），随后
`git checkout -- docs/evidence/D67` 恢复至 R1 归档版本，复扫 `git status` 已无该 13 件——**R1 正式证据件保持原状，R2 证据另件不覆盖**。

## 5. 六项验收映射（逐条给证据位）

| 验收项 | 落点 | 证据 | 三态 |
| --- | --- | --- | --- |
| **P0-① 路由接入真实入口**：一次真实请求经过 `IntentRouter` 再进对应业务分支 | `EquipmentChatService#chatLocked` 于历史读取与 `mainline.run` 之间调 `RouteEntryDispatcher#routeAtEntry` | `RE-E-01/02/03`（真入口 bean，主链步账 `ledgerNodes()` 在跨分支臂为 0 行）、`RE-S-06`（源码位序：`routeAtEntry` 早于唯一一处 `mainline.run`）、`RE-B-2`（容器 bean 字段同实例） | PASS |
| **P0-② 接入可信身份**：`RoutePrincipal` 由服务端 `AuthContext` 构建，不得用户或模型自报 | `RouteEntryDispatcher#trustedPrincipal` ← `AuthContextHolder.snapshot()` → `RoutePrincipal.of(...)` | `RE-I-01..13`（含自报 `userId/role/tenantId` 三形制路径全部无效、无上下文落 `present=false`、话语自称管理员不改写角色）＋`RE-E-06`（伪造身份整链零执行体）＋`RE-B-3`（容器无 `AccessGuard` 时 `present=false`） | PASS |
| **P0-③ 真实分支派发**：四支分别调用已有业务执行入口 | `RouteCatalogBindings.toolsOf(branch)` 单源 → `ToolInvokeService#invoke` | `RE-3-*`（四支各调一次在册工具）、`RE-E-02/03`（KQ/TQ/TD 各自计数为 1、他支为 0）、`RE-B-1`（容器登记四枚执行体）、`RE-B-5/7`（真 `ToolInvokeService` 被调并回投受控投影行） | PASS |
| **P0-④ 权限前后双重验证**：预判拒绝时执行体调用数为 0；工具层仍保留原权限闸 | `EntryResult.executorCalls` 恒 ∈{0,1}；闸不替代 | `RE-2-*`／`RE-E-04/05`（`TOOL_DENIED_ROLE`／`TOOL_DENIED_CONTEXT` 两臂 `calls=0`＋主链零推进）、`RE-5-*`（台账入账与执行体计数并行）、`RE-B-7`（真工具层回 `status=DENIED reason=TOOL_DENIED_CONTEXT`，即入口放行≠工具放行） | PASS |
| **P1-⑤ UNSUPPORTED 受控出口** | `Outcome.UNSUPPORTED`＋`REASON_UNSUPPORTED`＋`UNSUPPORTED_GUIDANCE` | `RE-4-*`（判据三条件）、`RE-E-08`（出口文案含「在册能力面」而非模糊问句）、`RE-E-09`（在册并列歧义仍落澄清轨，未被误判）、`RE-B-6` | PASS |
| **P1-⑥ 入口集成测试**：四业务分支＋低置信＋未授权＋伪造身份 | `RouteEntryIntegrationTest`（14 例）＋`RouteEntryBootTest`（8 例） | 四分支＝`RE-E-01/02/03`；低置信＝`RE-E-09`（并列落澄清）＋`RE-6-*`（`NO_ANCHOR_HIT`/`ANCHOR_TIE` 面）；未授权＝`RE-E-05`；伪造身份＝`RE-E-06` | PASS |

## 6. 偏差与未证面申报（禁把 NOT RUN 写成通过）

- **D1（已修）**：`re2_06` 首跑失败——断言把台账「无失败」槽期望写成字面 `"NONE"`，实为在册常量
  `MybatisRouteDecisionRepository.NO_FAILURE = ""`。属**测试期望值错**，非产品缺陷；修正为引用常量后 PASS。
- **D2（已修）**：`RE-E-07` 首跑报 `RetrievalException`——原设计在无 `AuthContext` 下让主链继续跑，
  实测主链 N1 自身即要求身份而受控拒答（R1 在册行为）。修正为「有普通用户身份＋身份基线关闭」形状，
  验证降级臂真实回落主链。**结论：`ADVISORY_DENIED` 不等于放行，也不等于主链可用**。
- **D3（已修）**：`RE-B` 首跑 3 失败——① 单例 bean 的累计计数不能按绝对值断言（改增量口径）；
  ② 臂间数据依赖（B-7 读 B-5 的行）在 JUnit 无序下不成立（B-7 改为自带派发）；
  ③ 断言入口出口码落库不成立（见 D4）。
- **D4（形制边界，非缺陷）**：`two_route_decision.failure_code` 的取值权威是 `WorkflowFailureCode`
  封闭枚举（18 枚），`RT_ENTRY_UNSUPPORTED_CAPABILITY`／`RT_ENTRY_EXECUTOR_ABSENT`／`RT_ENTRY_EXECUTOR_FAILED`
  三枚入口码**不在册**；零 DDL＋零扩枚的授权面内，入口出口码只由 `EntryResult.reasonCode()` 与服务日志承载，
  库面侧仍为路由原判（`RE-B-6` 实测 `branch=CLARIFY, failure=''`）。详见 `adr/ADR-D67R2-02`。
- **D5（NOT RUN）**：容器形状 `app.access.enabled=false` 下真工具面一律 `TOOL_DENIED_CONTEXT`，
  故 RE-B 只证「入口把请求交给真 `ToolInvokeService` 且工具闸独立生效」，
  **未证「工具真返回业务行」**。后者需 `app.access.enabled=true` ＋ `two_auth_principal` 在册主体，
  属越出本轮授权面（需新增身份数据写入）的 D68 事项。
- **D6（范围）**：本轮只接管**设备对话入口**（REST `POST /api/v1/equipment/chat`）；
  通用 `ChatController → KnowledgeChatOrchestrator` 入口未接管，`routeAtEntry` 未接入。
- **D7（形制后果，待裁决）**：`UNSUPPORTED` 判据不含新锚词，故在册歧义清单中「词面覆盖缺口型」样本
  （如「开一单吧」「机器现在如何」）在冷会话＋事实轴已评且为零时会走不支持出口，
  而非 R1 的澄清出口。收紧或接受属用户裁决面（详见 `D67R2-技术指南` §7）。
