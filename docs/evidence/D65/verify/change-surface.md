# D65 改动面自证（现扫件）

生成时刻=2026-12-18 15:47:41　生成件=`docs/temp_docs/D65/D65ChangeSurface.ps1`

统计口径：字节＝`ReadAllBytes` 实长；行数＝按 LF 计的物理行（末行无换行不计空行）；CR／BOM 逐件实测。git 侧＝`status --porcelain` ＋ `diff --numstat` 原值，未加工。

## 1. 新增件（本代净新增，未跟踪状态）

| # | 件（相对模块根） | 字节 | 行数 | CR | BOM | 角色 |
|---|---|---|---|---|---|---|
| 1 | `src\main\java\com\zl\d65\workflow\state\MybatisWorkflowStateRepository.java` | 7633 | 147 | 0 | 否 | R4 DB 乐观锁 CAS 实装 |
| 2 | `src\main\java\com\zl\d65\workflow\state\mapper\TwoWorkflowStateMapper.java` | 1317 | 26 | 0 | 否 | MyBatis-Plus mapper（零声明方法） |
| 3 | `src\main\java\com\zl\d65\workflow\state\WorkflowRunState.java` | 6003 | 145 | 0 | 否 | R1 执行状态轴（8 值封闭枚举） |
| 4 | `src\main\java\com\zl\d65\workflow\state\WorkflowStateEventPolicy.java` | 12511 | 255 | 0 | 否 | R8 事件键族＋R5/R6 敏感闸 |
| 5 | `src\main\java\com\zl\d65\workflow\state\WorkflowStateMachine.java` | 9388 | 161 | 0 | 否 | R1/R8 open／apply／drive 三入口 |
| 6 | `src\main\java\com\zl\d65\workflow\state\WorkflowStatePO.java` | 4599 | 93 | 0 | 否 | 库面对象（16 字段） |
| 7 | `src\main\java\com\zl\d65\workflow\state\WorkflowStateRecorder.java` | 15142 | 269 | 0 | 否 | R2/R9 推进件（双列互检、节点闸） |
| 8 | `src\main\java\com\zl\d65\workflow\state\WorkflowStateRepository.java` | 2007 | 44 | 0 | 否 | 仓储接口（无 delete） |
| 9 | `src\main\java\com\zl\d65\workflow\state\WorkflowStateTransitions.java` | 12681 | 257 | 0 | 否 | R7 合法迁移表（唯一权威源＋图派生） |
| 10 | `src\main\resources\db\schema-two-workflow-state.sql` | 5074 | 56 | 0 | 否 | DEC-01 唯一新表 DDL |
| 11 | `src\test\java\com\zl\d65\workflow\state\WorkflowStateBootTest.java` | 29571 | 564 | 0 | 否 | SM-B 真库臂（8 例，boot 门控） |
| 12 | `src\test\java\com\zl\d65\workflow\state\WorkflowStateEventPolicyTest.java` | 9887 | 169 | 0 | 否 | SM-4 键形态与重复事件（8 例） |
| 13 | `src\test\java\com\zl\d65\workflow\state\WorkflowStateHygieneTest.java` | 15550 | 287 | 0 | 否 | SM-6 列白名单／敏感闸／形制（8 例） |
| 14 | `src\test\java\com\zl\d65\workflow\state\WorkflowStateMachineConcurrencyTest.java` | 16925 | 368 | 0 | 否 | SM-5 同版本竞争／无丢失更新（6 例） |
| 15 | `src\test\java\com\zl\d65\workflow\state\WorkflowStateMachineIllegalTest.java` | 16275 | 291 | 0 | 否 | SM-3 非法／终态／回退／相邻（14 例） |
| 16 | `src\test\java\com\zl\d65\workflow\state\WorkflowStateMachineLegalTest.java` | 14992 | 256 | 0 | 否 | SM-2 合法边正向（10 例） |
| 17 | `src\test\java\com\zl\d65\workflow\state\WorkflowStatePoColumnTest.java` | 9317 | 201 | 0 | 否 | SM-7 16 字段↔16 列对账（5 例） |
| 18 | `src\test\java\com\zl\d65\workflow\state\WorkflowStateTransitionsTest.java` | 11300 | 231 | 0 | 否 | SM-1 矩阵／边数／双轨互检（12 例） |
| **合计（18 件）** |  | **200172** | **3820** | **0** | **0** |  |

枚数口径：main java 9（含 `mapper` 子包 1 件）＋ DDL 1 ＋ test java 8 ＝ **18 件**；CR 总命中＝0、BOM 枚数＝0（线级 §6.5 LF＋UTF-8 无 BOM）。

## 2. 修改件（既有跟踪件，DEC-11/12 甲 授权面）

| 件 | +行 | −行 | 改动性质 | 授权来源 |
|---|---|---|---|---|
| `D65/D65_AW_SMALT/src/main/java/com/zl/d65/workflow/contract/WorkflowContracts.java` | 1 | 1 | 注释错名 D65_AW_BD → D65_AW_SMALT（1 处，零代码语义变更） | DEC-11 甲 |
| `D65/D65_AW_SMALT/src/test/java/com/zl/d65/mcp/McpGenerationHygieneTest.java` | 18 | 6 | G8a 判据改为「在册代际集＝[D64, D65]」＋文案 19 件 → 41 件 | DEC-12 甲 |
| `D65/D65_AW_SMALT/src/test/java/com/zl/d65/mcp/McpSurfaceExpansionTest.java` | 3 | 3 | 夹具设备号 DEV-- → DEV-D65-（3 处） | DEC-11 甲 |
| `D65/D65_AW_SMALT/src/test/java/com/zl/d65/mcp/ToolErrorSemanticsTest.java` | 2 | 2 | 同上（2 处） | DEC-11 甲 |
| `D65/D65_AW_SMALT/src/test/java/com/zl/d65/mcp/ToolSurfaceParityTest.java` | 5 | 5 | 同上（5 处） | DEC-11 甲 |
| `D65/D65_AW_SMALT/src/test/java/com/zl/d65/tool/ToolSurfaceFixture.java` | 7 | 7 | 同上（9 处，夹具常量与断言同源同改） | DEC-11 甲 |
| `D65/D65_AW_SMALT/src/test/java/com/zl/d65/tool/callback/NativeToolCallingRegressionTest.java` | 5 | 5 | 同上（5 处） | DEC-11 甲 |
| **合计（7 件）** | **41** | **29** |  |  |

说明：DEV-- 类改动为**纯字面量替换**且夹具常量与断言同源，故 +行＝−行；G8a 件 +18/−6 的差额全部是新增判据行与注释行——原断言 `assertEquals(List.of(), copies, …)` 保留不变，另增「在册代际集＝[D64, D65]」判定，未删除任何既有断言（可 `git diff` 复核）。

## 3. 落盘目录件数（现扫）

- `docs/proj_docs/D65`＝**2 件／35782 字节**（两件技术文档（本轮交付物））
- `docs/evidence/D65`＝**67 件／78823 字节**（证据件（架构／契约／库面／验证／冻结／演示帧））
- `docs/temp_docs/D65`＝**61 件／336472 字节**（任务书／扫描件／临时脚本与原始输出（用户自决处置，禁自动删））
- `logs/D65`＝**9 件／491501 字节**（mvn 各轮原始日志）

## 4. 未触碰面自证

- git `status --porcelain` 全仓共 13 条，其中 `M`＝7 件、`??`＝6 条；其它状态位（`D`／`R`／`A`）＝0 条 ⇒ **零删除、零改名、零暂存**。
- 前代目录零改动：`git status --porcelain -- D64`＝0 条。
- 另一仓 `M5-Java-ds` 工作区：0 条改动（本轮零写入）。
- HEAD 仍＝`e5577926d9f072d98a4e3db06ded599112048d5d`（`master`）⇒ **零 commit／零 push／零 stash**（DEC-15 甲）。
- `pom.xml` 命中改动＝0 条；`application*.yml` 命中＝0 条 ⇒ 零依赖、零配置面变更（DEC-13/14 甲）。

## 5. 库面改动（唯一授权项）

- 新建 `ai_db.two_workflow_state`：16 列／PRIMARY＋uk＋3 枚二级索引（索引行 6）／`utf8mb4_0900_ai_ci`，建表前后对账见 `db/ddl-workflow-state.md`；终轮后 `COUNT(*)`＝0（清理归零）见 `verify/residue-after-terminal-boot.md`。
- 既有表零改动：表总数 56→57（增量＝本代 1 枚），`two_` 前缀 7→8 枚；`two_ticket_approval` 恒 41 行（前代遗留，DEC-16 甲 不动）、`two_auth_principal` `COUNT(*)` 恒 0。
