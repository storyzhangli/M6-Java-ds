# D65 交付物③｜工作流状态机单测报告（现算件）

生成时刻=2026-12-18 15:36:12　口径＝逐类正则计数 `@Test`＋`@ParameterizedTest`（两者各计 1 例方法），与任务书 §4 配额对账；**方法数≠执行次数**：参数化方法运行时按枚举值展开，实执行数以 surefire 日志 `Tests run:` 为准（见末节）。

| 测试类 | `@Test` | `@ParameterizedTest` | 文件行数 | 关注面 |
|---|---|---|---|---|
| `WorkflowStateBootTest.java` | 8 | 0 | 564 | 真库：装配、N=8 CAS、重复建行、列宽、清理归零 |
| `WorkflowStateEventPolicyTest.java` | 8 | 0 | 169 | `WS-` 键形态、六轴校验、内存版重复事件语义 |
| `WorkflowStateHygieneTest.java` | 8 | 0 | 287 | 列名白名单、摘要敏感闸、DDL 语句面、本代件形制 |
| `WorkflowStateMachineConcurrencyTest.java` | 6 | 0 | 368 | 同版本竞争、判负不变、重读重试、十轮无丢失更新 |
| `WorkflowStateMachineIllegalTest.java` | 14 | 0 | 291 | 非法迁移／终态再推进／步序回退／节点非相邻／同键不同载荷 |
| `WorkflowStateMachineLegalTest.java` | 10 | 0 | 256 | 20 条合法边正向推进＋`current_node` 与 `step_seq` 双列互检 |
| `WorkflowStatePoColumnTest.java` | 5 | 0 | 201 | PO 16 字段 ↔ 16 列逐列对账 |
| `WorkflowStateTransitionsTest.java` | 12 | 0 | 231 | 8×8 矩阵／20 边／终态行恒空／图↔表双轨互检 |
| **合计（8 件）** | **71** | **0** |  |  |

口径汇总：本目录 8 件，方法总数＝71（`@Test` 71＋`@ParameterizedTest` 0）；其中 boot 件 WorkflowStateBootTest＝8 枚，非 boot 七件＝63 枚。参数化方法为 0 时，方法数与执行例数同值（本代 SM 族未用参数化，故 63＋8＝71）。本段数字全部由本件现扫得出。

## 逐类 DisplayName（现扫描，作判据索引）

### WorkflowStateBootTest.java
- SM-B 族｜two_workflow_state 真库：装配、CAS 真并发、重复事件、列宽与清理归零
- SM-B-1 建表在册：表存在、16 列全 NOT NULL、索引集与 collation 与 DDL 同值
- SM-B-2 建行并逐列回读：16 列取值与 PO 完全一致（R1/R4 的库面证据）
- SM-B-3 真库并发：8 线程抢同 version ⇒ 恰 1 生效，库面 version 只 +1
- SM-B-4 判负后重读再推进成功（两步 CAS，库面 version 连续）
- SM-B-5 重复事件与重复建行：同键重放零变化；同 run_id 二次 insert 撞唯一键
- SM-B-6 写面约束在库面成立：非 CREATED 建行被应用层拒且零行落库
- SM-B-7 摘要列宽真库核验：入列恒 ≤512 且为前缀截断，FAILED 带 error_code
- SM-B-8 读面语义：租户计数只含本代行，不存在键返空集（空结果≠失败）

### WorkflowStateEventPolicyTest.java
- SM-4 族｜WS- 事件键形态、轴校验与内存版重复事件语义
- SM-4-1 键形态＝WS- + 32 hex，长度 35 ≤ 列宽 64，且常量口径现算
- SM-4-2 同轴必同键（可重放），任一轴变化必换键（可分辨）
- SM-4-3 轴缺失即拒建键（租户／runId／节点各一臂，_IDENTITY_BLANK）
- SM-4-4 轴值含分隔符 | 即拒（防不同元组拼出同一串）
- SM-4-5 越界即抛不静默截断（_EVENT_OVERFLOW）
- SM-4-6 形态非法即拒（错前缀／短主体／大写 hex 一律 _EVENT_BLANK）
- SM-4-7 重复事件返回 reused 且零副作用（version／step_seq／updated_at 全部不变）
- SM-4-8 同键不同载荷＝篡改信号，抛 _EVENT_CONFLICT 且行保持不变

### WorkflowStateHygieneTest.java
- SM-6 族｜列名白名单、摘要敏感闸与本代件形制
- SM-6-1 列名白名单：恰 16 列、无越名单列、无凭据／Prompt 列
- SM-6-2 DDL 只有一条 CREATE TABLE IF NOT EXISTS，零 DROP/ALTER/TRUNCATE/DML
- SM-6-3 去注释后的 DDL 不引用任何既有表、零外键（DEC-02 甲＋DEC-05 甲）
- SM-6-4 摘要拒收凭据字面（Bearer／password／api-key 等，_SUMMARY_SENSITIVE）
- SM-6-5 摘要拒收裸 hex 凭据摘要，但放行 WS-／DR- 带前缀标识（实质读法）
- SM-6-6 摘要拒收 Prompt 片段标记（R6：状态表禁存 Prompt 原文）
- SM-6-7 摘要截断留痕：宽松面截到 512，严格面抛 _SUMMARY_OVERFLOW
- SM-6-8 形制闸：mapper 零声明方法、接口零 delete、实现零原生 SQL，本代新件 LF/无 BOM

### WorkflowStateMachineConcurrencyTest.java
- SM-5 族｜同版本竞争、判负不变、重读重试与无丢失更新
- SM-5-1 八线程抢同一 version ⇒ 恰 1 例生效、7 例判负
- SM-5-2 判负方不得改写行：落库行恒等于唯一胜方提案
- SM-5-3 判负后重读版本可重试成功（且不产生二次推进）
- SM-5-4 同事件键并发：一次生效＋四次 reused，绝不二次推进
- SM-5-5 合法与非法混跑：非法臂全按码被拒且不污染行
- SM-5-6 十轮竞争无丢失更新：最终 version 增量＝轮数

### WorkflowStateMachineIllegalTest.java
- SM-3 族｜非法迁移、终态再推进、步序回退与节点非相邻的拒绝语义
- SM-3-1 CREATED→SUCCEEDED 被拒（判据 1：未跑节点即收口＝伪造执行历史）
- SM-3-2 CREATED→WAITING_INPUT／WAITING_APPROVAL 均被拒（还没执行就挂起）
- SM-3-3 CREATED 自环被拒（重放入队不是状态迁移，由幂等键承担）
- SM-3-4 WAITING_INPUT→WAITING_APPROVAL 被拒（不得跳过执行直接出草稿）
- SM-3-5 两枚等待态自环被拒（表内无此边；重复挂起由事件键判 reused）
- SM-3-6 终态 4 行 × 8 列＝32 格全部抛 _TERMINAL_OUTGOING
- SM-3-7 已收口的行不能被状态机再推进（含同事件键的“复活”尝试）
- SM-3-8 步序回退被拒（手改 PO 的 step_seq 即 _STEP_BACKWARD）
- SM-3-9 RUNNING 自环但节点不动＝伪造进度，被拒（DEC-09 甲 的反向半臂）
- SM-3-10 SUCCEEDED 不落 AUDIT 被拒（非相邻节点上的“成功”即拒绝洗白）
- SM-3-11 WAITING_APPROVAL 只许落 EMIT／APPROVAL（闸 2）
- SM-3-12 WAITING_INPUT 不可能发生在 AUDIT（等待补充与收口矛盾）
- SM-3-13 进入 FAILED 不带 error_code 被拒（R5；_FAILURE_BLANK）
- SM-3-14 版本不符与 null 入参各自给码（_VERSION_BLANK／_NULL，不混成一个信号）

### WorkflowStateMachineLegalTest.java
- SM-2 族｜20 条合法边的正向推进与双列互检
- SM-2-1 建行产生 CREATED／step_seq=1／version=0，且空串占位符不写 NA
- SM-2-2 主轨八步跑通：CREATED → 6 次 RUNNING 自环 → SUCCEEDED 落在 AUDIT
- SM-2-3 澄清支轨：RUNNING → WAITING_INPUT → RUNNING 合法回跑
- SM-2-4 审批支轨：RUNNING → WAITING_APPROVAL（EMIT）→ SUCCEEDED（AUDIT）
- SM-2-5 审批驳回回跑：WAITING_APPROVAL → RUNNING（APPROVAL 节点）
- SM-2-6 取消边：四枚非终态均可 →CANCELLED
- SM-2-7 超时边：四枚非终态均可 →EXPIRED
- SM-2-8 失败边：四枚非终态 →FAILED 且 error_code 与摘要同时落列
- SM-2-9 RUNNING 自环沿 D64 EDGES 前进（DEC-09 甲 的正向半臂）
- SM-2-10 每次生效推进 step_seq／version 各 +1，且 Outcome 的 reused 与 reason 自洽

### WorkflowStatePoColumnTest.java
- SM-7 族｜WorkflowStatePO 16 字段 ↔ two_workflow_state 16 列逐列对账
- SM-7-1 PO 实例字段恰 16 枚（排除 static/合成字段，含 @TableId）
- SM-7-2 驼峰→下划线映射后与 DDL 列集合完全相等（两侧都无孤儿）
- SM-7-3 DDL 表名／主键／无 @Version：装配面自证
- SM-7-4 无凭据列、无 Prompt 列、无自由文本超宽列（R6/DEC-08 的 PO 侧）
- SM-7-5 列宽与常量同值：64/32/48/512 四档现算核对

### WorkflowStateTransitionsTest.java
- SM-1 族｜8×8 迁移矩阵、20 条合法边与图↔表双轨互检
- SM-1-1 全矩阵格数＝8×8＝64，且由枚举基数现算
- SM-1-2 合法边总数＝20，且＝表内值集求和（无双源）
- SM-1-3 终态 4 行出边恒空集，32 格全非法（含终态自环）
- SM-1-4 键数＝8 且终态键在册（空集≠缺键）；非终态 32 格中合法 20／非法 12
- SM-1-5 每行出边数逐行等于 §2.2 口径（CREATED 4／RUNNING 7／WAITING_INPUT 4／WAITING_APPROVAL 5）
- SM-1-6 唯一合法自环是 RUNNING→RUNNING（DEC-09 甲）
- SM-1-7 判据 1：CREATED→SUCCEEDED 非法（未跑节点即收口＝伪造执行历史）
- SM-1-8 无死态：每枚非终态沿表可达某终态
- SM-1-9 初始态无入边（建行走 Recorder.initial，不走迁移）
- SM-1-10 Mermaid 边数＝20 且是表的派生物（id↔枚举名互检）
- SM-1-11 Mermaid 语法闸：仅 graph TD、文本用英文半角双引号、零 HTML 标签
- SM-1-12 状态轴自证：seq 连续、code==name、开闭集各 4、of 严格解析、表体 assertClosed 通过

## 四轮执行记录（原文日志在 `logs/D65/`）

| 轮次 | 日志件 | 范围 | 结果（surefire 原值） |
|---|---|---|---|
| mvn-01 | `logs/D65/mvn-01-baseline.txt` | 代际基线（无本代件） | 256 例／2F／1E／38skip |
| mvn-02 | `logs/D65/mvn-02-sm-family.txt` | SM-1…SM-7 首轮 | 66 例／6F（全部为测试口径缺陷） |
| mvn-03 | `logs/D65/mvn-03-sm-family.txt` | SM-1…SM-7 次轮 | 63 例／1F（SM-5 一例） |
| mvn-04 | `logs/D65/mvn-04-sm-boot-arm.txt` | SM-B 首跑 | 8 例／1F（索引序口径） |
| mvn-05 | `logs/D65/mvn-05-sm-boot-arm.txt` | SM-B 复跑 | 8 例／0F／0E |
| mvn-07 | `logs/D65/mvn-07-terminal-full-boot.txt` | 全量（含 boot 轨）首轮 | 327 例／0F／0E／2skip |
| mvn-08 | `logs/D65/mvn-08-hygiene-with-frames.txt` | 仅 hygiene（帧已由 boot 轨生成后补验） | 9 例／0F／0E／**1skip** |
| mvn-09 | `logs/D65/mvn-09-terminal-final.txt` | **权威终轮**（PO 注释纠偏后全量重跑） | **327 例／0F／0E／1skip** |

执行序依赖说明：mvn-07 内 `V5-G/H` 先于 boot 族执行，彼时 `demo/frames` 目录尚未生成，故 G7 记 NOT RUN（2skip）；帧目录生成后由 mvn-08 单独补验，G7 转 PASS，剩余 1skip＝`G8b`（跨仓 `M5-Java-ds\D62` 目录在本仓不存在，`assumeTrue` 显式 NOT RUN，禁当通过）。终轮计数以 mvn-09 为唯一权威。

终轮 skip 逐类构成（口径＝surefire 逐类 `Skipped:` 行相加）：`V5-G/H` 2 例＝G7 帧目录未生成、G8b 跨仓 D62 目录不存在——两例均为 `assumeTrue` 显式 NOT RUN，禁当通过。其余各族 Skipped 均为 0。

## 与任务书 §4 配额对账

| 族 | 配额 | 实扫方法数 | 判定 |
|---|---|---|---|
| SM-1 WorkflowStateTransitionsTest | 12 | 12 | 一致 |
| SM-2 WorkflowStateMachineLegalTest | 10 | 10 | 一致 |
| SM-3 WorkflowStateMachineIllegalTest | 14 | 14 | 一致 |
| SM-4 WorkflowStateEventPolicyTest | 8 | 8 | 一致 |
| SM-5 WorkflowStateMachineConcurrencyTest | 6 | 6 | 一致 |
| SM-6 WorkflowStateHygieneTest | 8 | 8 | 一致 |
| SM-7 WorkflowStatePoColumnTest | 5 | 5 | 一致 |
| SM-B WorkflowStateBootTest | 8 | 8 | 一致 |

配额合计 71＝63（SM-1…SM-7 非 boot）＋8（SM-B boot），与终轮 `mvn-09` 的 `Tests run: 327`（＝基线 256＋本代 71）同轴；本件不转录未实测数字，执行数以 `logs/D65/mvn-09-terminal-final.txt` 的 surefire 逐类行与汇总行为唯一权威。
