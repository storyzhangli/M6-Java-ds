# D66 交付物配套｜测试与质量报告（终轮现扫件）

生成时刻=2026-12-19 20:23:07　唯一权威轮次＝`logs/D66/mvn-51-terminal-final.txt`（boot 全开：`D66_BOOT_RUN=true` ＋ 用户级环境变量注入凭据，凭据值不入本件）。

## 1. 终轮总量（surefire 汇总行原值）

| 口径 | 值 |
|---|---|
| 测试类（`-- in` 行现扫） | 35 个 |
| 执行例数（逐类相加＝汇总行） | 427 |
| 失败 | 0 |
| 错误 | 0 |
| 跳过 | 1 |
| 构建结果 | `BUILD SUCCESS`（`EXIT=0`） |

口径说明：`Tests run` 是 surefire **执行例数**（参数化按实际展开计），不等于测试方法数，也不等于 `@Test` 注解数；§3 的配额对账用「方法数」口径，两者分列不混用。

## 2. 逐类执行明细（现取终轮日志）

| 测试族（surefire DisplayName） | 执行 | 失败 | 错误 | 跳过 | 判定 |
|---|---:|---:|---:|---:|---|
| V5-G/H 族｜代次卫生与行尾口径 | 9 | 0 | 0 | 1 | PASS（含 NOT RUN 臂） |
| V5-H 族｜身份表名权威与凭据卫生 | 7 | 0 | 0 | 0 | PASS |
| D66 M 族｜MCP server 面扩至只读八枚（S03–S07） | 16 | 0 | 0 | 0 | PASS |
| D66 Z 族｜MCP 工具面零第二套逻辑（S21–S25，源码静态扫） | 18 | 0 | 0 | 0 | PASS |
| D66 B/D 族｜真容器真传输 MCP 调用流程（S26–S33，交付物②） | 24 | 0 | 0 | 0 | PASS |
| V5-B/G 族｜未声明能力面确定性拒绝（DEC-07 甲行为矩阵） | 42 | 0 | 0 | 0 | PASS |
| V5-G 族｜MCP v5 冻结基线守卫（清单复算＋常量对账） | 13 | 0 | 0 | 0 | PASS |
| C 族｜写面正向与 MCP 面零写暴露（S49–S55，DEC-09 乙） | 7 | 0 | 0 | 0 | PASS |
| E 族｜错误语义跨面矩阵（S16–S20） | 17 | 0 | 0 | 0 | PASS |
| X 族｜两面结果形制与逐字段对照（S08–S15） | 23 | 0 | 0 | 0 | PASS |
| N 族｜原生 Tool Calling 基线（S01，9 枚挂载面；含 S34 同名双投） | 25 | 0 | 0 | 0 | PASS |
| WF-2｜节点契约表四要素与权威单点（S84–S92，9 例） | 9 | 0 | 0 | 0 | PASS |
| ML-B 族｜two_mainline_step 真库：装配、写读同形、唯一键、列宽、四轨互检与清理归零 | 10 | 0 | 0 | 0 | PASS |
| ML-2/3/4/5 主链步序与六臂 | 19 | 0 | 0 | 0 | PASS |
| ML-D 确定性 ＋ ML-S 敏感面 | 12 | 0 | 0 | 0 | PASS |
| ML-10 生产入口改接保真 | 10 | 0 | 0 | 0 | PASS |
| ML-7 族｜零第二套拓扑、零反向耦合、码名封闭、形制与敏感面 | 7 | 0 | 0 | 0 | PASS |
| ML-9 两面账形状与写入闸门 | 7 | 0 | 0 | 0 | PASS |
| ML-12 族｜工具域缺席时的降级形制：可装配、不谎记、账不丢 | 4 | 0 | 0 | 0 | PASS |
| ML-8 族｜结果轴 9 值可达性、裁决优先律、码集互斥与表外必抛 | 8 | 0 | 0 | 0 | PASS |
| ML-1 四轴与装配结构 | 10 | 0 | 0 | 0 | PASS |
| ML-11 族｜第 9 枚只读工具的五面对账与端口语义 | 12 | 0 | 0 | 0 | PASS |
| WF-3b｜三枚状态枚举的封闭映射与权威同源（S102–S104，3 例） | 3 | 0 | 0 | 0 | PASS |
| WF-B 族｜two_workflow_run 真库：装配、写入、业务轴回读、唯一键与清理归零 | 5 | 0 | 0 | 0 | PASS |
| WF-4｜轨迹映射件、只追加纪律与本代件编码自检（S105–S110，6 例） | 6 | 0 | 0 | 0 | PASS |
| SM-B 族｜two_workflow_state 真库：装配、CAS 真并发、重复事件、列宽与清理归零 | 8 | 0 | 0 | 0 | PASS |
| SM-4 族｜WS- 事件键形态、轴校验与内存版重复事件语义 | 8 | 0 | 0 | 0 | PASS |
| SM-6 族｜列名白名单、摘要敏感闸与本代件形制 | 8 | 0 | 0 | 0 | PASS |
| SM-5 族｜同版本竞争、判负不变、重读重试与无丢失更新 | 6 | 0 | 0 | 0 | PASS |
| SM-3 族｜非法迁移、终态再推进、步序回退与节点非相邻的拒绝语义 | 14 | 0 | 0 | 0 | PASS |
| SM-2 族｜20 条合法边的正向推进与双列互检 | 10 | 0 | 0 | 0 | PASS |
| SM-7 族｜WorkflowStatePO 16 字段 ↔ two_workflow_state 16 列逐列对账 | 5 | 0 | 0 | 0 | PASS |
| SM-1 族｜8×8 迁移矩阵、20 条合法边与图↔表双轨互检 | 12 | 0 | 0 | 0 | PASS |
| WF-1｜工作流拓扑闭合与图↔转移表双轨（S60–S83，24 例） | 24 | 0 | 0 | 0 | PASS |
| WF-3a｜引擎链路不变量 I1–I4（S93–S101，9 例） | 9 | 0 | 0 | 0 | PASS |

唯一 skip 的归属（`target/surefire-reports/TEST-com.zl.d66.mcp.McpGenerationHygieneTest.xml` 现读）：`previousModuleIsUntouched` ⇒ `Assumption failed: M6-Java-ds 内不存在 D62 模块（本仓骨架来自 M5-Java-ds\\D63 迁移）`——跨仓核验臂，按 `assumeTrue` 显式记 **NOT RUN**，不得计入通过。

## 3. 与任务书 §4 配额对账（本代新增族，方法数口径现扫）

| 族 | 测试件 | 在册配额 | 实扫方法数 | 判定 |
|---|---|---:|---:|---|
| ML-1 结构 | `WorkflowMainlineStructureTest.java` | 10 | 10（@Test 10＋@ParameterizedTest 0） | 一致 |
| ML-2…5 链臂 | `WorkflowMainlineChainTest.java` | 19 | 19（@Test 19＋@ParameterizedTest 0） | 一致 |
| ML-D/ML-S | `WorkflowMainlineDeterminismTest.java` | 12 | 12（@Test 12＋@ParameterizedTest 0） | 一致 |
| ML-9 两面账 | `WorkflowMainlineLedgerTest.java` | 7 | 7（@Test 7＋@ParameterizedTest 0） | 一致 |
| ML-10 入口 | `WorkflowMainlineEntryTest.java` | 10 | 10（@Test 10＋@ParameterizedTest 0） | 一致 |
| ML-7 卫生 | `WorkflowMainlineHygieneTest.java` | 7 | 7（@Test 7＋@ParameterizedTest 0） | 一致 |
| ML-8 对账 | `WorkflowMainlineParityTest.java` | 8 | 8（@Test 8＋@ParameterizedTest 0） | 一致 |
| ML-11 工具面 | `WorkflowMainlineToolFaceTest.java` | 12 | 12（@Test 12＋@ParameterizedTest 0） | 一致 |
| ML-12 降级 | `WorkflowMainlineNoToolDomainTest.java` | 4 | 4（@Test 4＋@ParameterizedTest 0） | 一致 |
| ML-B 真库 | `WorkflowMainlineBootTest.java` | 10 | 10（@Test 10＋@ParameterizedTest 0） | 一致 |
| **合计（10 件）** |  | **99** | **99** | 一致 |

补账口径：工装件 `MainlineFixture.java` 实扫 `@Test`＝0 枚（不计例，与在册设计一致）；本代 ML 族非 boot 89 例在终轮日志中分列于「ML-1 四轴与装配结构」「ML-2/3/4/5 主链步序与六臂」「ML-D/ML-S」「ML-9」「ML-10」「ML-7」「ML-8」「ML-11」「ML-12」九行，boot 10 例单列一行。

## 4. 执行轮次（原始日志均在 `logs/D66/`，未删）

| 轮次 | 日志件 | 范围 | surefire 原值 | 备注 |
|---|---|---|---|---|
| mvn-01 | `mvn-01-baseline.txt` | 代际基线（boot 关） | 327 例／2F／1E／46skip | 3 枚在册红项（G8a＋freeze 两枚） |
| mvn-18…26 | `mvn-18-ml.txt … mvn-26-ml.txt` | ML 非 boot 族迭代 | 最差一次 8F／7E | 全部为 main 侧设计或测试口径问题，逐条实测纠偏 |
| mvn-27 | `mvn-27-ml.txt` | ML 非 boot 族 | 58／58 PASS | B4／B5 判定型 |
| mvn-28 | `mvn-28-full.txt` | 全量（boot 关） | 385 例／2F／1E／46skip | 385−327＝58 ⇒ B1~B5 与 ML 族零回归 |
| mvn-29 | `mvn-29-hygiene.txt` | 仅 hygiene | 9 例／0F／2skip | G8a 改判据后转绿 |
| mvn-31…36 | `mvn-31-mlb.txt … mvn-36-mlb.txt` | ML-B boot 族四轮纠偏 | 末轮 10／10 PASS | 容器形状与 runId 形态闸均由实测逼出 |
| mvn-37…40 | `mvn-37/38/39/40-ml78.txt` | ML-7／ML-8 新族 | 38＝5F 明细 → 40＝15／15 PASS | 判据本身失真，按实测改判据而非改代码 |
| mvn-41…43 | `mvn-41/42/43-tool9-*.txt` | DEC-13 乙 第 9 枚工具落件 | 43＝90 例／1F | 唯一红项＝装配注释出现前代代号触发残留闸 |
| mvn-44…46 | `mvn-44/45/46-tool9-face.txt` | ML-11 新族 | 46＝12／12 PASS | 判据文案与在册表述冲突两处已纠 |
| mvn-47 | `mvn-47-freeze.txt` | freeze 守卫＋M 族 | 29 例／0F／0E | 红项②③消解（清单现算重锚） |
| mvn-48 | `mvn-48-terminal-full-boot.txt` | 全量（boot 开）首轮 | 412 例／1F／2E | 暴露工具域硬依赖造成的默认配置启动回归（见 change-surface §6） |
| mvn-49 | `mvn-49-ml12-and-boot.txt` | ML 族＋WF-B＋SM-B（boot 开） | 112 例／2F | ML-7 码集范围与 ML-12 runId 形态两处口径缺陷 |
| mvn-50 | `mvn-50-ml7-11-12.txt` | ML-7／ML-11／ML-12 | 23／23 PASS | — |
| mvn-51 | `mvn-51-terminal-final.txt` | **权威终轮**（boot 全开） | **427 例／0F／0E／1skip** | 1skip＝跨仓 NOT RUN 臂 |

## 5. 四分判定汇总

| 判定 | 项 | 依据 |
|---|---|---|
| PASS | 终轮 35 个测试类／427 例中 426 例通过 | `mvn-51` 逐类行＋汇总行 |
| FAIL | 0 项 | 终轮 `Failures: 0`／`Errors: 0`（历轮 FAIL 见 §4，均已消解） |
| NOT RUN | ① 1 例跨仓核验臂（见 §2 末）；② PG 向量面终轮残留核验（本代主链零 PG 写面） | `assumeTrue` 显式；任务书 §8 |
| BLOCKED | 0 项 | 无因权限／环境无法执行的任务书必做项 |

## 6. 需求点 → 在册测试映射（正向与负向同权）

| 需求点 | 覆盖臂 | 断言要点 | 族 |
|---|---|---|---|
| 固定输入验证步骤顺序 | 六形制节点序逐值复现；双 run 各 7 行 | 步序 1 起、阶段单调、四轨同轴 | ML-2／ML-B-9 |
| 分类失败 | 意图不可用臂 | 链长 3、`INTENT_CLASSIFY_FAILED`（seq17）、结果轴 `REFUSED_CLASSIFICATION_INVALID` | ML-2／ML-8 |
| 空检索 | 零命中臂 | 链长 6、`TOOL_DATA_UNAVAILABLE`、HTTP 200＋固定话术 | ML-2／ML-10 |
| 模型超时 | 预算闸臂（`stepDeadlineMillis=5`） | `MODEL_TIMEOUT`（seq18）、`REFUSED_GENERATION_TIMEOUT` | ML-2／ML-D |
| 越权 | 场景白名单／身份缺失臂 | 链长 2、状态轴 `SUCCEEDED`＋`error_code`、身份列 `UNATTRIBUTED` | ML-2／ML-B-8 |
| 状态轴联动与合法迁移 | 逐步推进臂 | 笔数＝链长＋1、`WAITING_*` 原地步跳过计数 | ML-B-7／ML-2 |
| 重复事件与并发更新 | CAS 判负、同键重放、`uk run_seq` | 首步 insert 非 CAS 动作仍 1 笔；重复落账被库面拦 | ML-9／ML-B |
| 跨租户读链 | 第 9 枚工具越权臂 | `AUTH_FORBIDDEN`→`TOOL_DENIED_SCOPE`，与「不存在」不同型 | ML-11-10 |
| 工具域未部署 | 缺席降级臂 4 例 | 仍可装配、零 `catalogLookup`、行侧账与状态轴不丢 | ML-12 |
| 敏感面 R6 | 台账行零原文＋出参组件名禁标记 | 14 列逐词面核验；`MainlineStepView` 组件数 8 | ML-S／ML-7／ML-11-12 |
| 冻结面不漂移 | 清单六轴复算＋常量三源一致 | mcp 包 15 件逐件 sha／bytes／lines／cr／bom；`exposedTools`＝8 | V5-G 13 例 |
