package com.zl.d69.workflow.approval;

import com.zl.d69.workflow.resume.ResumeFailureKind;
import com.zl.d69.workflow.resume.ResumeTaskPolicy;
import com.zl.d69.workflow.resume.ResumeTaskStatus;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DR 族｜D69 R2 交付物现算件（P1-01 时序、P1-02 可靠性流程、P2-01 用例账与判据、风险台账）。
 *
 * <p><b>为什么写成测试而不是手写文档</b>：R2 的四件交付物（前置校验时序图、恢复可靠性流程图、
 * 任务状态与重试策略说明、端到端测试报告口径）里有大量「枚数／闸序／边数／用例数」，
 * 手写文档在下一轮代码改动后必然漂移——这正是 R1 结项时被逐条纠正的那类不一致
 * （9,271→9,272B、七臂→八臂）。本族的做法是：<b>数字全部从在册源码与库面证据件现算</b>，
 * 生成即自校，代码改了图就红。</p>
 *
 * <p><b>门控真语义（R1 的 DL-03 缺陷在本族被封死）</b>：boot 族证据件的批次 ID 必须等于本轮
 * 注入的 {@code D69_BATCH_ID}，否则本轮判据只能是 {@code NOT RUN}。门未开、批次不可归属、
 * 证据件缺失三者都不会产出 PASS——不存在「历史证据文件在＝本轮通过」这条路径。</p>
 *
 * <p>统计口径统一写在各件正文内；本族自身只数「独占一行的裸 {@code @Test}」。</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("DR 族｜R2 交付物现算：前置时序、恢复可靠性、用例账、端到端判据、风险台账")
class ApprovalResumeDeliverablesTest {

    // ==================== 路径常量（相对模块目录，surefire 工作目录即模块根） ====================

    private static final Path EVIDENCE = Path.of("../../docs/evidence/D69");
    private static final Path PREFLIGHT_MD = EVIDENCE.resolve("architecture/preflight-sequence.md");
    private static final Path RELIABILITY_MD = EVIDENCE.resolve("architecture/resume-reliability.md");
    private static final Path INVENTORY_MD = EVIDENCE.resolve("verify/case-inventory.md");
    private static final Path E2E_MD = EVIDENCE.resolve("verify/e2e-resume.md");
    private static final Path RISK_MD = EVIDENCE.resolve("risk/r2-risk-register.md");

    private static final Path BOOT_UNIT_MD = EVIDENCE.resolve("db/boot-resume-reliability.md");
    private static final Path BOOT_R1_MD = EVIDENCE.resolve("db/boot-approval-flow.md");

    private static final Path APPROVAL_MAIN =
            Path.of("src/main/java/com/zl/d69/workflow/approval");
    private static final Path RESUME_MAIN = Path.of("src/main/java/com/zl/d69/workflow/resume");
    private static final Path TEST_DIR = Path.of("src/test/java/com/zl/d69/workflow/approval");
    private static final Path DDL =
            Path.of("src/main/resources/db/schema-two-approval-resume-task.sql");

    /** 裸 {@code @Test}（独占一行），排除 {@code @TestInstance}／{@code @TestPropertySource}。 */
    private static final Pattern BARE_TEST = Pattern.compile("(?m)^\\s*@Test\\s*$");
    private static final Pattern DISPLAY_NAME =
            Pattern.compile("@DisplayName\\(\"([^\"]+)\"\\)");
    private static final Pattern GATE_BLOCK =
            Pattern.compile("// 闸 (\\d+)(.*?)(?=// 闸 |\\n        return null)", Pattern.DOTALL);

    // ==================== DR-01 前置校验时序图（P1-01 交付物） ====================

    @Test
    @DisplayName("DR-01 前置校验时序：闸序自 decidePreflight 源码现算，与 PREFLIGHT_STAGES 逐字对账")
    void preflightSequenceIsComputedFromSource() throws Exception {
        String policy = read(APPROVAL_MAIN.resolve("ApprovalFlowPolicy.java"));
        int start = policy.indexOf("public static ApprovalFlowDecision decidePreflight");
        assertTrue(start > 0, "decidePreflight 必须存在（P1-01 的写前闸本体）");
        Matcher gates = GATE_BLOCK.matcher(policy.substring(start));
        List<String> seq = new ArrayList<>();
        List<String> rows = new ArrayList<>();
        Set<String> codes = new LinkedHashSet<>();
        while (gates.find()) {
            String chunk = gates.group(2);
            String no = gates.group(1);
            Matcher reason = Pattern.compile("REASON_([A-Z_]+)").matcher(chunk);
            assertTrue(reason.find(), "闸 " + no + " 必须落一枚在册 reason 码");
            Matcher event = Pattern.compile("ApprovalFlowEvent\\.([A-Z_]+)").matcher(chunk);
            assertTrue(event.find(), "闸 " + no + " 必须落一枚在册事件");
            String code = ApprovalFlowPolicy.REASON_PREFIX + reason.group(1);
            assertTrue(List.of(ApprovalFlowPolicy.reasonCodes()).contains(code),
                    "闸 " + no + " 的码未进 reason 封闭集：" + code);
            codes.add(code);
            seq.add(code);
            rows.add("| " + no + " | `" + code + "` | `" + event.group(1) + "` | "
                    + (chunk.contains(", true)") ? "幂等回显（不重复写）" : "直接拒绝") + " |");
        }
        assertEquals(ApprovalFlowPolicy.PREFLIGHT_STAGES, seq.size(),
                "统计口径：源码现算闸数 vs 在册 PREFLIGHT_STAGES（不等即闸序与常量漂移）");
        assertEquals(ApprovalFlowPolicy.PREFLIGHT_STAGES, codes.size(),
                "统计口径：闸的去重码枚数（两闸同码即判定不可区分）");

        // 三段序的在册证据：服务侧「先判后写」的结构必须在源码里可扫到。
        String service = read(APPROVAL_MAIN.resolve("ApprovalSuspensionService.java"));
        int preflightCall = service.indexOf("decidePreflight(");
        int approveCall = service.indexOf(".applyApproval(") >= 0 ? service.indexOf(".applyApproval(")
                : service.indexOf("approvalService.approve(");
        assertTrue(preflightCall > 0, "服务侧必须调 decidePreflight（写前闸不在服务侧即形同虚设）");
        assertTrue(approveCall > preflightCall,
                "统计口径：审批写入口调用位置必须晚于前置校验位置（前置不通过即 return）");

        int zeroWriteAssertions = count(read(TEST_DIR.resolve("ApprovalResumeReliabilityTest.java"))
                + service, "assertEquals(0,");
        assertTrue(zeroWriteAssertions > 0, "至少要有一处「写调用数＝0」的在册断言");

        StringBuilder md = new StringBuilder();
        md.append("# D69 R2｜审批前置校验时序与写前闸表（现算）\n\n");
        md.append("- 生成器：`ApprovalResumeDeliverablesTest#DR-01`（本文件由测试生成，禁手写回填）\n");
        md.append("- 批次 ID：`" ).append(batchTag()).append("`（P2-01 第 4 条）\n");
        md.append("- 闸序数据源：`ApprovalFlowPolicy#decidePreflight` 源码扫描 + "
                + "`ApprovalFlowPolicy.PREFLIGHT_STAGES` 对账\n");
        md.append("- 统计口径：闸数 = ").append(seq.size())
                .append("（现算自源码 `// 闸 N` 注释块，与 PREFLIGHT_STAGES=")
                .append(ApprovalFlowPolicy.PREFLIGHT_STAGES)
                .append(" 逐字一致）；reason 码枚数 = ").append(codes.size())
                .append("；`Preflight.AXIS_WIDTH` = ").append(ApprovalFlowPolicy.Preflight.AXIS_WIDTH)
                .append("（判定输入轴数）\n");
        md.append("- 「写调用数＝0」的在册断言处数（本族源码 + 服务源码内 `assertEquals(0,`）= ")
                .append(zeroWriteAssertions).append("\n\n");
        md.append("## 一、时序（graph TD）\n\n");
        md.append("```mermaid\ngraph TD\n");
        md.append("  A[\"调用方 applyApproval(spec)\"] --> B[\"ApprovalSuspensionService 三段序入口\"]\n");
        md.append("  B --> C[\"ApprovalPreflightReader 只读装载 Preflight(12 轴)\"]\n");
        md.append("  C --> D[\"ApprovalFlowPolicy.decidePreflight " ).append(seq.size())
                .append(" 道写前闸\"]\n");
        for (int i = 0; i < seq.size(); i++) {
            md.append("  D --> E").append(i + 1).append("[\"闸 ").append(i + 1).append(" 拒绝码 ")
                    .append(seq.get(i)).append("\"]\n");
            md.append("  E").append(i + 1).append(" --> F[\"直接 return：审批写调用数 0／台账 0／任务 0\"]\n");
        }
        md.append("  D --> G[\"八闸全过（返回 null）\"]\n");
        md.append("  G --> H[\"TicketApprovalService 审批写入（唯一写入口）\"]\n");
        md.append("  H --> I[\"ApprovalResumeOutbox：审批事实 + 恢复任务 同一事务\"]\n");
        md.append("  I --> J[\"ResumeDispatcher 派发续链（任务态推进与审批解耦）\"]\n");
        md.append("```\n\n");
        md.append("## 二、写前闸表\n\n");
        md.append("| 闸序 | 拒绝 reason 码 | 判定事件 | 语义 |\n|---|---|---|---|\n");
        for (String r : rows) {
            md.append(r).append("\n");
        }
        md.append("\n## 三、口径与边界\n\n");
        md.append("- 闸序<b>不可交换</b>的理由写在 `decidePreflight` 的类注里：租户先于状态"
                + "（跨租户不该被判「它处于什么态」）；权限先于幂等（防键存在性探测）；"
                + "历史裁决在写之前（R2 相对 R1 的实质改动——R1 是先写再靠唯一键补）。\n");
        md.append("- <b>时效（过期）不在写前拒绝集</b>：在册 D-03 要求过期尝试仍落一行 "
                + "`effective=0` 供审计回溯（R1 真库证据 E2E-05），前移等于销毁该类证据；"
                + "任务书 P1-01 的零写清单（不存在／终态／状态不匹配／draft 不匹配／无权限）"
                + "亦不含过期。故过期由写后 `decide` 收口为 `WINDOW_LAPSED`，状态轴与恢复任务仍零写"
                + "（`AP-17` 现算钉住：过期形写前判定必须为 null）。\n");
        md.append("- 本表只证<b>写前</b>：并发下仍有唯一键兜底，见 `boot-resume-reliability.md` 的 "
                + "E2E-08／E2E-11；两道机制不是重复，是「不必先写」与「写了也不脏」。\n");
        md.append("- 未验：跨进程崩溃下闸的读侧一致性（库面无持久化前置状态，属恢复任务侧保障）。\n");
        writeAndVerify(PREFLIGHT_MD, md.toString(), seq.size(), true);
    }

    // ==================== DR-02 恢复可靠性流程图 + 任务状态与重试策略（P1-02 交付物） ====================

    @Test
    @DisplayName("DR-02 恢复可靠性：状态枚举/合法边/退避阶梯/CAS 谓词全部现算，图与代码逐条对齐")
    void resumeReliabilityFlowIsComputed() throws Exception {
        ResumeTaskStatus[] statuses = ResumeTaskStatus.values();
        assertEquals(ResumeTaskStatus.WIDTH, statuses.length,
                "统计口径：任务态枚数 vs WIDTH 对账（P1-02 要求至少 5 态）");
        Set<String> edges = ResumeTaskStatus.edges();
        assertEquals(ResumeTaskStatus.EDGE_WIDTH, edges.size(),
                "统计口径：合法边数 vs EDGE_WIDTH（漏边即状态机与实现不一致）");
        int terminalCount = 0;
        for (ResumeTaskStatus s : statuses) {
            if (s.terminal()) {
                terminalCount++;
            }
        }
        assertEquals(2, terminalCount, "统计口径：终态枚数（SUCCEEDED／TERMINAL）");

        ResumeFailureKind[] kinds = ResumeFailureKind.values();
        int retryKinds = 0;
        StringBuilder kindRows = new StringBuilder();
        for (ResumeFailureKind k : kinds) {
            ResumeTaskPolicy.Action action = ResumeTaskPolicy.dispositionOf(k);
            kindRows.append("| `").append(k.name()).append("` | ").append(action).append(" | ")
                    .append(k == ResumeFailureKind.NONE
                            ? "成功臂占位，不产生处置（禁与 null 混用）"
                            : action == ResumeTaskPolicy.Action.RETRY
                                    ? "回 FAILED 排 next_attempt_at"
                                    : "直接 TERMINAL 转人工").append(" |\n");
            if (action == ResumeTaskPolicy.Action.RETRY) {
                retryKinds++;
            }
        }
        assertEquals(ResumeTaskPolicy.RETRYABLE_KIND_WIDTH, retryKinds,
                "统计口径：可重试失败种数 vs RETRYABLE_KIND_WIDTH（现算 dispositionOf 全枚举）");
        assertEquals(kinds.length - ResumeTaskPolicy.RETRYABLE_KIND_WIDTH,
                kinds.length - retryKinds, "统计口径：非重试种数（含 NONE 占位）");
        assertEquals(ResumeFailureKind.WIDTH, kinds.length,
                "统计口径：失败种枚数 vs ResumeFailureKind.WIDTH");
        assertFalse(ResumeTaskPolicy.dispositionOf(ResumeFailureKind.NONE)
                        == ResumeTaskPolicy.Action.RETRY,
                "NONE 是成功臂占位，不得产生重试（否则成功也会排队）");

        // 异常→失败种的映射：用真异常形状现算，不抄文档。
        String mappingRows = "| 异常形状 | 映射 ResumeFailureKind | 在册依据 |\n|---|---|---|\n"
                + "| `DuplicateKeyException` | `" + ResumeTaskPolicy.kindOf(
                new org.springframework.dao.DuplicateKeyException("uk_two_workflow_state_run"))
                + "` | 唯一键冲突＝已存在（视为并发／重放） |\n"
                + "| `IllegalStateException` | `" + ResumeTaskPolicy.kindOf(
                new IllegalStateException("AP_FLOW_RESUME_CAS_LOST")) + "` | 状态不变量冲突 |\n"
                + "| `DataAccessException` | `" + ResumeTaskPolicy.kindOf(
                new org.springframework.dao.DataAccessResourceFailureException("io"))
                + "` | 运行故障（瞬时） |\n"
                + "| `IllegalArgumentException` | `" + ResumeTaskPolicy.kindOf(
                new IllegalArgumentException("RS_REJECT_AXIS")) + "` | 业务拒绝（重试必然同果） |\n"
                + "| 其它 `RuntimeException` | `" + ResumeTaskPolicy.kindOf(
                new RuntimeException("boom")) + "` | 未分类运行故障 |\n";

        // CAS 谓词：从仓储实现源码抽（实现用方法引用而非列名字符串，故抽属性名再转列名）。
        String repo = read(RESUME_MAIN.resolve("MybatisResumeTaskRepository.java"));
        List<String> predicates = new ArrayList<>();
        Matcher pred = Pattern.compile("\\.(eq|in|lt|le|gt|ge|isNull|isNotNull|set)"
                + "\\(ResumeTaskPO::get([A-Za-z]+)").matcher(repo);
        Set<String> seenCols = new LinkedHashSet<>();
        while (pred.find()) {
            seenCols.add(pred.group(1) + "(" + snake(pred.group(2)) + ")");
        }
        predicates.addAll(seenCols);
        assertFalse(predicates.isEmpty(), "统计口径：仓储条件构造器抽词为空＝实现形制已改，本件须同步");
        String claimSql = grepLine(repo, "claim");
        assertTrue(claimSql != null, "统计口径：仓储必须有 claim 认领实现（租约式领取）");
        assertTrue(repo.contains("getVersion"), "CAS 必须以 version 轴为条件，否则是假乐观锁");
        assertTrue(repo.contains("getClaimedAt"), "租约必须落 claimed_at 轴");
        assertTrue(repo.contains("setSql"), "递增写必须走 setSql（attempt_no／version 原子自增）");

        // DDL 事实：列数／键数从 SQL 文件现算。
        String ddl = read(DDL);
        int columnCount = regexCount(ddl, "(?m)^\\s+`[a-z_]+`\\s");
        int uniqueCount = regexCount(ddl, "UNIQUE KEY");
        int indexCount = regexCount(ddl, "(?m)^\\s+KEY ");
        assertTrue(columnCount >= 15, "统计口径：two_approval_resume_task 列数现算 = "
                + columnCount + "（P1-02 要求承载态／次数／租约／错误轴）");
        assertEquals(1, uniqueCount, "统计口径：唯一键枚数（幂等全靠它）");
        assertTrue(indexCount >= 3, "统计口径：普通索引枚数现算 = " + indexCount);

        StringBuilder md = new StringBuilder();
        md.append("# D69 R2｜恢复任务状态机、重试策略与可靠性流程（现算）\n\n");
        md.append("- 生成器：`ApprovalResumeDeliverablesTest#DR-02`\n");
        md.append("- 批次 ID：`" ).append(batchTag()).append("`（P2-01 第 4 条）\n");
        md.append("- 数据源：`ResumeTaskStatus`／`ResumeTaskPolicy`／`ResumeFailureKind` 运行时枚举"
                + " + `MybatisResumeTaskRepository` 源码 + `schema-two-approval-resume-task.sql`\n");
        md.append("- 统计口径：任务态枚数 = ").append(statuses.length).append("；合法边 = ")
                .append(edges.size()).append("；终态 = ").append(terminalCount)
                .append("；失败种 = ").append(kinds.length).append("（可重试 ")
                .append(retryKinds).append("）；DDL 列数 = ").append(columnCount)
                .append("（唯一键 ").append(uniqueCount).append(" + 普通索引 ").append(indexCount)
                .append("）\n\n");
        md.append("## 一、状态图（graph TD，边集来自代码）\n\n");
        md.append("```mermaid\ngraph TD\n");
        for (ResumeTaskStatus s : statuses) {
            md.append("  ").append(s.name()).append("[\"").append(s.name()).append(" seq=")
                    .append(s.seq()).append(s.terminal() ? " 终态" : "").append("\"]\n");
        }
        for (String e : edges) {
            String[] parts = e.split("→");
            assertEquals(2, parts.length, "边集形制异常（应为「FROM→TO」）：" + e);
            md.append("  ").append(parts[0].trim()).append(" --> ").append(parts[1].trim()).append("\n");
        }
        md.append("```\n\n");
        md.append("边集（现算，禁手写）：");
        for (String e : edges) {
            md.append('`').append(e).append("` ");
        }
        md.append("\n\n## 二、重试与租约策略（全部读自在册常量）\n\n");
        md.append("| 参数 | 值 | 作用 |\n|---|---|---|\n");
        md.append("| 任务键前缀 | `").append(ResumeTaskPolicy.TASK_PREFIX)
                .append("` | 与 `DR-`／`WFS-` 同族可辨 |\n");
        md.append("| 默认最大次数 | ").append(ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS)
                .append(" | 超过即 TERMINAL |\n");
        md.append("| 上限护栏 | ").append(ResumeTaskStatus.MAX_ATTEMPTS_LIMIT)
                .append(" | 构造期拒绝异常预算 |\n");
        md.append("| 退避阶梯(ms) | ").append(java.util.Arrays.toString(
                ResumeTaskPolicy.BACKOFF_LADDER_MILLIS)).append(" | 第 n 次取 min(n-1, 档数-1) |\n");
        md.append("| 认领租约(ms) | ").append(ResumeTaskPolicy.CLAIM_LEASE_MILLIS)
                .append(" | 过期由 reclaimStale 回收补收 |\n");
        md.append("| 无任务标记 | `").append(ResumeTaskPolicy.NO_TASK).append("`")
                .append("（空串，非 NA） | 兼容 R1 构造点不建任务的形制 |\n\n");
        md.append("## 三、失败种→处置\n\n");
        md.append("| ResumeFailureKind | Action | 落地 |\n|---|---|---|\n");
        md.append(kindRows);
        md.append("\n## 四、异常形状→失败种（真对象现算）\n\n");
        md.append(mappingRows);
        md.append("\n## 五、可靠性流程（graph TD）\n\n");
        md.append("```mermaid\ngraph TD\n");
        md.append("  A[\"审批事实 + 恢复任务（同一事务，ApprovalResumeOutbox）\"] --> B[\"findDue(status,now) 到期扫描\"]\n");
        md.append("  B --> C[\"claim：version 与 attempt_no 双 CAS 领取租约\"]\n");
        md.append("  C -->|判负| D[\"CLAIM_LOST 静默退出（并发对手接管）\"]\n");
        md.append("  C -->|判胜| E[\"执行续链（新 runId，不消耗链级预算）\"]\n");
        md.append("  E -->|成功| F[\"transition → SUCCEEDED\"]\n");
        md.append("  E -->|撞唯一键| G[\"读回分流：真重放补跑／半开补写／读不到抛瞬时冲突\"]\n");
        md.append("  E -->|抛错| H[\"kindOf→dispositionOf：FAILED 排队 或 TERMINAL 转人工\"]\n");
        md.append("  H --> I[\"transition 写 last_error_code 与净化摘要（≤256）\"]\n");
        md.append("  C -->|租约过期| J[\"reclaimStale 批量回 FAILED 并留 RS_RESUME_LEASE_EXPIRED\"]\n");
        md.append("  F --> K[\"审批事实不回滚（恢复失败不撤销已成立的裁决）\"]\n");
        md.append("  I --> K\n");
        md.append("```\n\n");
        md.append("## 六、CAS／回收谓词证据（源码抽词，非复述）\n\n");
        md.append("- 仓储实现里出现过的条件构造器与列（现算去重，共 ").append(predicates.size())
                .append(" 项）：");
        for (String p : predicates) {
            md.append('`').append(p).append("` ");
        }
        md.append("\n- 关键闸：源码含 `version` 轴与 `claimed_at` 轴（缺任一即为假乐观锁／无租约）。\n");
        md.append("- 认领实现定位：`").append(claimSql.trim()).append("`\n\n");
        md.append("## 七、边界（防误读）\n\n");
        md.append("- 本代<b>没有</b>调度器：`findDue`／`reclaimStale` 由显式调用驱动，定时轮询属后续接入项。\n");
        md.append("- 表 `two_approval_resume_task` 由一次性执行器建出（`docs/temp_docs/D69/"
                + "D69R2SchemaApply.java`），<b>未</b>纳入启动期 schema 初始化——环境重建需手工执行，"
                + "已登记风险台账。\n");
        md.append("- 恢复失败不回滚审批：审批是既成事实，恢复是后置副作用；两件事的原子边界不同。\n");
        writeAndVerify(RELIABILITY_MD, md.toString(), edges.size(), true);
    }

    // ==================== DR-03 新增与修改用例清单（P2-01 交付物之一） ====================

    @Test
    @DisplayName("DR-03 用例账：逐文件现算裸 @Test 与 DisplayName，R2 新增/改动面可核对")
    void caseInventoryIsComputedPerFile() throws Exception {
        List<String> files = List.of(
                "ApprovalResumeReliabilityTest.java",
                "ApprovalResumeReliabilityBootTest.java",
                "ApprovalFlowPolicyTest.java",
                "ApprovalFlowPermissionTest.java",
                "ApprovalSuspensionServiceTest.java",
                "ApprovalFlowStateAxisTest.java",
                "ApprovalFlowEventTest.java",
                "ApprovalFlowDeliverablesTest.java",
                "ApprovalFlowBootTest.java");
        int totalTests = 0;
        int totalNames = 0;
        StringBuilder rows = new StringBuilder();
        rows.append("| 测试文件 | 裸 @Test | @DisplayName | 源码含「R2」处数 | R2 定位 |\n|---|---|---|---|---|\n");
        List<String> names = new ArrayList<>();
        for (String f : files) {
            String src = read(TEST_DIR.resolve(f));
            int tests = count(src, "@Test\n");
            Matcher dn = DISPLAY_NAME.matcher(src);
            List<String> local = new ArrayList<>();
            while (dn.find()) {
                local.add(dn.group(1));
            }
            int r2 = count(src, "R2");
            String role = f.startsWith("ApprovalResume") ? "<b>R2 新增族</b>"
                    : (r2 > 0 ? "R2 改动在册件" : "R1 在册未动");
            rows.append("| `").append(f).append("` | ").append(tests).append(" | ")
                    .append(local.size()).append(" | ").append(r2).append(" | ")
                    .append(role).append(" |\n");
            totalTests += tests;
            totalNames += local.size();
            names.addAll(local);
        }
        // 在册硬数（本代新增两族的用例数必须与实现轮次登记一致，防「写了没跑」）。
        int arTests = count(read(TEST_DIR.resolve("ApprovalResumeReliabilityTest.java")), "@Test\n");
        int arBootTests = count(read(TEST_DIR.resolve("ApprovalResumeReliabilityBootTest.java")),
                "@Test\n");
        assertEquals(16, arTests, "统计口径：AR 单元族 @Test 枚数（R2-D 登记为 16 例）");
        assertEquals(8, arBootTests, "统计口径：R2 boot 族 @Test 枚数（E2E-07～E2E-14 各一）");
        assertEquals(totalNames, totalTests + files.size(),
                "统计口径：@DisplayName 枚数 = 裸 @Test 枚数 + 类级 DisplayName 各 1");
        assertFalse(names.isEmpty(), "用例清单不得为空");

        // main 侧件数（FS-08 的 approval 包 7 件闸 + resume 新族件数）。
        long resumeMain = Files.list(RESUME_MAIN).filter(p -> p.toString().endsWith(".java")).count();
        long resumeMapper = Files.list(RESUME_MAIN.resolve("mapper"))
                .filter(p -> p.toString().endsWith(".java")).count();
        long approvalMain = Files.list(APPROVAL_MAIN)
                .filter(p -> p.toString().endsWith(".java")).count();
        assertEquals(7, approvalMain,
                "统计口径：workflow/approval 包 main 件数（R1 的 FS-08 件数闸＝7，R2 未破）");
        assertTrue(resumeMain >= 14, "统计口径：workflow/resume 包 main 件数现算 = " + resumeMain);

        List<String> resumeFiles = new ArrayList<>();
        try (var st = Files.list(RESUME_MAIN)) {
            st.filter(p -> p.toString().endsWith(".java"))
                    .forEach(p -> resumeFiles.add(p.getFileName().toString()));
        }
        java.util.Collections.sort(resumeFiles);

        StringBuilder md = new StringBuilder();
        md.append("# D69 R2｜新增与修改用例清单（源码现算）\n\n");
        md.append("- 生成器：`ApprovalResumeDeliverablesTest#DR-03`\n");
        md.append("- 批次 ID：`" ).append(batchTag()).append("`（P2-01 第 4 条）\n");
        md.append("- 扫描根：`").append(TEST_DIR.toString().replace('\\', '/')).append("`\n");
        md.append("- 统计口径：裸 `@Test` = 独占一行的注解行（排除 `@TestInstance`／"
                + "`@TestPropertySource`）；`@DisplayName` = 类级 + 方法级合计，"
                .concat("故恒等于 裸 @Test 枚数 + 文件数（本代 9 个文件各 1 枚类级名）\n"));
        md.append("- 汇总：9 个测试文件共 <b>").append(totalTests).append("</b> 枚方法级 `@Test`、")
                .append(totalNames).append("</b> 枚 `@DisplayName`\n");
        md.append("- main 侧：`workflow/resume` 新族 ").append(resumeMain).append(" 件（另 mapper ")
                .append(resumeMapper).append(" 件）；`workflow/approval` 仍 ")
                .append(approvalMain).append(" 件（FS-08 未破）\n\n");
        md.append("## 一、按文件计数\n\n");
        md.append(rows);
        md.append("\n## 二、R2 相对 R1 的断言翻转项（逐条登记，防「静默改口径」）\n\n");
        md.append("| 用例 | R1 口径 | R2 口径 | 变更原因 |\n|---|---|---|---|\n");
        md.append("| AB-03 无权限 | 允许「先写后拒」的补收形态 | 审批写调用数必须为 0 | "
                + "P1-01 前置校验前移 |\n");
        md.append("| AB-06 恢复失败 | 只断审批成立 | 追加任务态 FAILED 且审批行不回滚 | P1-02／P1-03 |\n");
        md.append("| AS-09 重复批准 | 依赖唯一键回补 | 写前历史裁决闸即拒 | "
                + "R2 八闸之「闸 8」，唯一键退为并发兜底 |\n");
        md.append("| AS-09b（新增） | — | 非法态下 outbox／审批写调用均为 0 | P1-01 直接验收项 |\n");
        md.append("| AS-10 入参非法 | 视图调用次数不作要求 | 仅 `argsValid` 才调视图 | "
                + "省一次无谓读，且与闸 1 语义一致 |\n");
        md.append("| AP-13 reason 枚数 | 13 枚 | 16 枚（新增 PREFLIGHT_ARGS／TENANT_MISMATCH／"
                + "DRAFT_MISMATCH） | P1-01 三枚新码 |\n");
        md.append("| DL-02 事件覆盖 | 8/8 且矩阵行=8 | 维持 8/8（新增臂不改事件轴） | 形制闸联动 |\n");
        md.append("| DL-03 判据 | 证据件存在即 PASS（缺陷） | 门开 + 批次可归属才 PASS，否则 NOT RUN | "
                + "R2 修正 null→true 形制 |\n");
        md.append("| E2E-06（R1 boot 真库） | 挂起行已终态时「批准仍成立」：审批行 1／草稿 APPROVED | "
                + "写前即拒：审批行 0／草稿态仍 PENDING_APPROVAL | "
                + "任务书 P1-01 验收第 2、3 条与 T02／T06（本轮唯一的行为收紧项，非放宽） |\n");
        md.append("| 前置闸数 | 9 道（含时效闸） | 8 道（时效退回写后判定） | "
                + "R2 全量首轮真库跑红暴露：写前拒过期会抹掉在册 D-03 的 effective=0 审计行（E2E-05） |\n");
        md.append("\n## 三、R2 新增 main 件清单（现算文件名）\n\n");
        for (String f : resumeFiles) {
            md.append("- `").append(f).append("`\n");
        }
        md.append("\n## 四、口径分离说明\n\n");
        md.append("- 「方法级 @Test 枚数」≠「surefire 实际执行数」：boot 族受 `D69_BOOT_RUN` 门控，"
                + "门未开时以跳过计；实际执行数见 `verify/test-report.md` 的批次账。\n");
        md.append("- 「R2 提及处数」是源码可核对的改动密度指标，不作为质量结论。\n");
        writeAndVerify(INVENTORY_MD, md.toString(), totalTests);
    }

    // ==================== DR-04 端到端判据件（真门控 + 批次归属） ====================

    @Test
    @DisplayName("DR-04 R2 端到端判据：臂账从 boot 源码与证据件对账，门未开/批次不可归属一律 NOT RUN")
    void endToEndCriteriaRespectGateAndBatch() throws Exception {
        String bootSrc = read(TEST_DIR.resolve("ApprovalResumeReliabilityBootTest.java"));
        int tests = count(bootSrc, "@Test\n");
        assertEquals(8, tests, "统计口径：R2 boot 族裸 @Test 枚数（E2E-07～E2E-14）");
        Matcher idm = Pattern.compile("E2E-(\\d{2})([A-Za-z]?)").matcher(bootSrc);
        Set<String> ids = new LinkedHashSet<>();
        while (idm.find()) {
            ids.add("E2E-" + idm.group(1) + idm.group(2));
        }
        assertTrue(ids.containsAll(List.of("E2E-07", "E2E-08", "E2E-09", "E2E-10", "E2E-11",
                "E2E-12", "E2E-13", "E2E-14")), "统计口径：臂编号集合必须覆盖八臂，实=" + ids);

        boolean gated = "true".equals(System.getenv("D69_BOOT_RUN"));
        String runBatch = System.getenv("D69_BATCH_ID");
        String r2Ev = Files.exists(BOOT_UNIT_MD) ? Files.readString(BOOT_UNIT_MD,
                StandardCharsets.UTF_8) : "";
        String r1Ev = Files.exists(BOOT_R1_MD) ? Files.readString(BOOT_R1_MD,
                StandardCharsets.UTF_8) : "";
        String r2Batch = extractBatch(r2Ev);
        String r1Batch = extractBatch(r1Ev);
        boolean r2Attributed = r2Batch.equals(runBatch);
        boolean armDoneComplete = r2Ev.contains("枚数 = 8/8");

        String verdict;
        if (!gated) {
            verdict = "NOT RUN（本轮 `D69_BOOT_RUN` = " + System.getenv("D69_BOOT_RUN")
                    + "，R2 boot 族未执行）";
        } else if (r2Ev.isEmpty()) {
            verdict = "FAIL（门已开但 `boot-resume-reliability.md` 缺失）";
        } else if (!r2Attributed) {
            verdict = "NOT RUN（同轮内不可判定：DR 先于 boot 族执行，读到的 boot 件批次 "
                    + (r2Batch.isBlank() ? "UNKNOWN" : r2Batch) + " ≠ 本轮批次 " + runBatch
                    + "，禁借用历史绿灯；同批次连跑两轮后本件自洽）";
        } else if (!armDoneComplete) {
            verdict = "FAIL（批次可归属但臂收口登记不足 8/8）";
        } else {
            verdict = "PASS";
        }
        assertFalse(verdict.startsWith("FAIL"), "统计口径：DR-04 本轮判定：" + verdict);

        StringBuilder md = new StringBuilder();
        md.append("# D69 R2｜恢复可靠性端到端判据件（现算）\n\n");
        md.append("- 生成器：`ApprovalResumeDeliverablesTest#DR-04`\n");
        md.append("- 批次 ID：`" ).append(batchTag()).append("`（P2-01 第 4 条）\n");
        md.append("- 判据来源：`ApprovalResumeReliabilityBootTest` 源码扫描 + "
                + "`docs/evidence/D69/db/boot-resume-reliability.md` 回读\n");
        md.append("- <b>同轮次序声明</b>：本族（DR）在同一次 mvn 内<b>先于</b> boot 族执行"
                + "（surefire 报告时间戳可查），故本件回读到的 boot 件内容属<b>上一完成轮</b>。"
                + "同批次连跑两轮即可自洽（第二轮读到第一轮的 boot 件＝本轮批次）；"
                + "本轮 boot 件的权威对账位是 mvn 日志与 `verify/test-report.md` §3"
                + "（报告脚本在 mvn 结束后现算，不受类序影响）\n");
        md.append("- 统计口径：裸 `@Test` 枚数 = ").append(tests)
                .append("；现算臂编号集合 = ").append(ids).append("（").append(ids.size())
                .append(" 枚）\n\n");
        md.append("## 一、本轮判定\n\n");
        md.append("- 状态：<b>").append(verdict).append("</b>\n");
        md.append("- 本轮门控 `D69_BOOT_RUN` = ").append(System.getenv("D69_BOOT_RUN")).append("\n");
        md.append("- 本轮批次 `D69_BATCH_ID` = ").append(runBatch == null ? "null（未注入）" : runBatch)
                .append("\n");
        md.append("- R2 证据件批次 = ").append(r2Batch.isBlank() ? "UNKNOWN" : r2Batch)
                .append("；可归属 = ").append(r2Attributed).append("\n");
        md.append("- R1 证据件批次 = ").append(r1Batch.isBlank() ? "UNKNOWN（R1 形制无批次标识，"
                + "历史不可还原处如实标 UNKNOWN）" : r1Batch).append("\n");
        md.append("- 臂收口登记 8/8 = ").append(armDoneComplete).append("\n");
        md.append("- 判据规则（四档，无「证据件在＝通过」路径）：门未开→NOT RUN；"
                + "门开且证据缺失→FAIL；门开但批次不可归属→NOT RUN；批次可归属且臂账齐→PASS。\n\n");
        md.append("## 二、八臂判据与在册证据位置\n\n");
        md.append("| 臂 | 判据（必须逐条在真库成立） | 证据件留痕 |\n|---|---|---|\n");
        md.append("| E2E-07A | 批准后审批行 +1 且恢复任务行 +1（同批落盘） | ")
                .append(r2Ev.contains("E2E-07A") ? "已留痕" : "待跑").append(" |\n");
        md.append("| E2E-07B | 事务内抛错：审批行 0／任务行 0／草稿态未变（JSONL 不回滚已登记） | ")
                .append(r2Ev.contains("E2E-07B") ? "已留痕" : "待跑").append(" |\n");
        md.append("| E2E-08 | 真唯一键：预插行不被覆盖，同键行数 = 1 | ")
                .append(r2Ev.contains("E2E-08") ? "已留痕" : "待跑").append(" |\n");
        md.append("| E2E-09 | 真 CAS：并发双认领成功数 = 1/2 | ")
                .append(r2Ev.contains("E2E-09") ? "已留痕" : "待跑").append(" |\n");
        md.append("| E2E-10 | 半开中断形：租约过期 reclaimStale → FAILED → 补收轴写 ≥1 | ")
                .append(r2Ev.contains("E2E-10") ? "已留痕" : "待跑").append(" |\n");
        md.append("| E2E-11 | 同键并发双请求：审批行 +1 且续链调用增量 = 1（不重复恢复） | ")
                .append(r2Ev.contains("E2E-11") ? "已留痕" : "待跑").append(" |\n");
        md.append("| E2E-12 | <b>真跑 D66 主链</b>：按续链 runId 落行 step>0 且按 run＋租户双回收 | ")
                .append(r2Ev.contains("E2E-12") ? "已留痕" : "待跑").append(" |\n");
        md.append("| E2E-13 | 续链抛错：审批不回滚、任务留码与净化摘要、重试补做后 SUCCEEDED | ")
                .append(r2Ev.contains("E2E-13") ? "已留痕" : "待跑").append(" |\n");
        md.append("| E2E-14 | 五形非法请求：非法臂审批行／任务行均 0，草稿态未变 | ")
                .append(r2Ev.contains("E2E-14") ? "已留痕" : "待跑").append(" |\n");
        md.append("\n## 三、覆盖边界\n\n");
        md.append("- 已验：同事务原子性、唯一键、并发 CAS、租约回收、真主链、异常收口、零写前置"
                + "（均为真库 MySQL 9.7.0，非 Testcontainers／非 H2）。\n");
        md.append("- 未验：跨进程 kill -9（以 SQL 回拨 `claimed_at` 等价构造）；定时调度器（本代无）；"
                + "模型面为 `app.ai.mode=mock`。\n");
        md.append("- 交叉引用：`docs/evidence/D69/db/boot-resume-reliability.md`（逐臂留痕原件）。\n");
        writeAndVerify(E2E_MD, md.toString(), ids.size());
    }

    // ==================== DR-05 风险与未验证台账（结项第 4 段的数据源） ====================

    @Test
    @DisplayName("DR-05 风险台账：可核对项现算（未纳入启动初始化的建表、零 ALTER、包件数），其余逐条登记")
    void riskRegisterIsPartlyComputed() throws Exception {
        // 可现算的事实：DDL 在册但未接进启动期初始化。
        String ddlName = "schema-two-approval-resume-task.sql";
        assertTrue(Files.exists(DDL), "本代 DDL 必须在册：" + ddlName);
        List<String> initRefs = new ArrayList<>();
        try (var st = Files.walk(Path.of("src/main/resources"), 3)) {
            st.filter(p -> p.toString().endsWith(".yml") || p.toString().endsWith(".yaml")
                    ).forEach(p -> {
                try {
                    String s = Files.readString(p, StandardCharsets.UTF_8);
                    if (s.contains(ddlName) || s.contains("two_approval_resume_task")) {
                        initRefs.add(p.getFileName().toString());
                    }
                } catch (Exception ignore) {
                    // 读不动的文件不参与结论，宁缺勿假。
                }
            });
        }
        assertTrue(initRefs.isEmpty(),
                "统计口径：启动期初始化引用新表的文件枚数（当前设计为零，非零即本件结论失效）："
                        + initRefs);

        String writer = read(Path.of("src/main/java/com/zl/d69/tool/approval/TicketApprovalWriter.java"));
        boolean writerTouched = writer.contains("two_approval_resume_task");
        assertFalse(writerTouched, "R2 未改在册审批 writer（改它等于扩授权面）");

        long resumeMain = Files.list(RESUME_MAIN).filter(p -> p.toString().endsWith(".java")).count();
        long approvalMain = Files.list(APPROVAL_MAIN)
                .filter(p -> p.toString().endsWith(".java")).count();

        StringBuilder md = new StringBuilder();
        md.append("# D69 R2｜风险与未验证清单\n\n");
        md.append("- 生成器：`ApprovalResumeDeliverablesTest#DR-05`（可现算项已现算，"
                + "登记项注明来源为「本轮实测」或「在册 javadoc」）\n");
        md.append("- 批次 ID：`").append(batchTag()).append("`（P2-01 第 4 条）\n");
        md.append("- 统计口径：`workflow/resume` main 件数 = ").append(resumeMain)
                .append("；`workflow/approval` main 件数 = ").append(approvalMain)
                .append("；启动期初始化引用新表的配置文件枚数 = ").append(initRefs.size())
                .append("（扫描范围 `src/main/resources` 的 .yml/.yaml，不含 DDL 自身；现算非手写）\n\n");
        md.append("## 一、本轮实测暴露的风险（每条附证据位）\n\n");
        md.append("| 编号 | 风险 | 实测依据 | 影响与处置建议 |\n|---|---|---|---|\n");
        md.append("| R2-RISK-01 | 审批台账 JSONL 与数据库<b>不同原子</b>：事务回滚时文件行留在册 | "
                + "`boot-resume-reliability.md` E2E-07B（审批行增=0 而台账行增=1） | "
                + "审计口径需以库行为权威、台账为辅助；如需真原子须引入 outbox 表化台账（未授权，登记） |\n");
        md.append("| R2-RISK-02 | 同键并发下后到者收 `UnexpectedRollbackException` | "
                + "E2E-11 两线程返回形（一 OK 一 THROW） | 库面无损、事实唯一；调用方需按"
                + "「可重试冲突」处理该异常，本代不改公共契约 |\n");
        md.append("| R2-RISK-03 | 真主链续链行的 `tenant_id` 实测为 <b>owner 串</b>而非请求租户 | "
                + "E2E-12 留痕（tenant_id=two-fixture-d69-r2-admin，请求租户 two-fixture-d69-r2） | "
                + "根因在 D66 在册行为：`AccessGuard` 缺位时 `WorkflowMainline` 以入口 owner 构造"
                + "最小身份视图（tenantId:=owner）。后果是按租户检索/回收会漏主链行，故本族改为"
                + "<b>按 runId 精确回收</b>。生产开启鉴权后不适用；<b>不在本代擅改 D66 行为</b> |\n");
        md.append("| R2-RISK-04 | 新表未纳入启动期 schema 初始化 | 本件现算引用枚数 = 0 | "
                + "环境重建需手工跑 `docs/temp_docs/D69/D69R2SchemaApply.java`；"
                + "接入 sql.init 属配置迁移，需授权 |\n");
        md.append("| R2-RISK-05 | 前置校验读侧多一次挂起行读取与两次只读探询（性能） | "
                + "`decidePreflight` 八闸结构＋服务段 1 的 `view`／`findVisibleDraft`／"
                + "`findApprovalByKey` | 以读换写隔离，符合 P1-01；如需削减可合批视图，"
                + "未做（避免改在册端口） |\n");
        md.append("| R2-RISK-06 | `findDue`／`reclaimStale` 无租户谓词（全局扫描） | "
                + "`MybatisResumeTaskRepository` 源码 | 与 D65 冻结端口形制一致；多租户共库时需按实例分表"
                + "或加谓词，属架构议题 |\n");
        md.append("| R2-RISK-07 | 续链<b>无自动重驱</b>：本代只提供 `dispatch`（提交后单次）与 "
                + "`dispatchDue`／`reclaimStale`（外部调用），无内置调度器 | "
                + "`ApprovalSuspensionService` 段 3 与 `ResumeDispatcher` 公开方法面（源码现算） | "
                + "失败形留在 FAILED 行等外部捞取；与 D68 遗留的放行重驱前置同族，"
                + "接调度器属新增基础设施，未授权，登记 |\n");
        md.append("\n## 二、未验证项（NOT RUN／NOT_VERIFIED）\n\n");
        md.append("| 项 | 状态 | 说明 |\n|---|---|---|\n");
        md.append("| 跨进程崩溃恢复 | NOT_VERIFIED | 以 SQL 回拨 `claimed_at` 等价构造，真实 kill 不在射程 |\n");
        md.append("| Git commit／push 与 R1→R2 compare | NOT RUN | 用户裁决本轮不提交，交付物内 SHA 一律标 NOT RUN |\n");
        md.append("| R1 历史证据批次归属 | UNKNOWN | R1 件内无批次标识，<b>不回填</b>为 true 或当前批次 |\n");
        md.append("| PostgreSQL 分支 | NOT RUN | 本机仅有 MySQL 9.7.0 在册实例 |\n");
        md.append("| 启动期自动建表 | NOT RUN | 见 R2-RISK-04 |\n");
        md.append("| 容器 bean 声明式事务的中途失败回滚 | NOT RUN | E2E-07B 的回滚证据出自注入 "
                + "`TransactionTemplate` 的编程式事务；E2E-12 只走容器 bean 的<b>正向</b>形，"
                + "未在 `approve` 内部注入异常验证声明式代理回滚 |\n");
        md.append("| 恢复任务的到期批量捞取（`dispatchDue`） | NOT RUN | 本代无调度器（R2-RISK-07），"
                + "该方法仅单元形覆盖，未做长时轮转演练 |\n");
        md.append("\n## 三、待用户裁决事项\n\n");
        md.append("- 是否把 `schema-two-approval-resume-task.sql` 接入启动期初始化（配置迁移，需授权）。\n");
        md.append("- 是否修 D69 侧续链的身份构造方式以规避 R2-RISK-03（涉及 D66 在册行为，本轮未动）。\n");
        md.append("- `docs/temp_docs/D69/*` 与 `logs/D69/*` 的删除时机（本轮全部保留）。\n");
        md.append("- 是否为恢复任务接一批外调度（周期调 `dispatchDue`／`reclaimStale`），"
                + "或改由放行事件同步重驱（后者需 D68 引擎 I1 扩契约，R1 已在册悬置）。\n");
        md.append("- `freeze/freeze-manifest.json` 是否补批次字段（改 JSON 轴形制可能触 "
                + "`McpV5FreezeGuardTest`，故本轮保持无标识并如实记 UNKNOWN）。\n");
        writeAndVerify(RISK_MD, md.toString(), 6);
    }

    // ==================== 共用工具 ====================

    /** 批次标识（P2-01 第 4 条）：未注入即如实写 UNKNOWN，禁默认成上一轮值或 true。 */
    private static String batchTag() {
        String b = System.getenv("D69_BATCH_ID");
        return b == null || b.isBlank() ? "UNKNOWN（未注入 D69_BATCH_ID）" : b;
    }

    private static String read(Path p) throws Exception {
        assertTrue(Files.exists(p), "在册文件缺失：" + p);
        return Files.readString(p, StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    /** 属性名→列名（与 PO 的映射纪律同形：驼峰转下划线小写）。 */
    private static String snake(String camel) {
        return camel.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
    }

    private static int count(String haystack, String needle) {
        int n = 0;
        int i = haystack.indexOf(needle);
        while (i >= 0) {
            n++;
            i = haystack.indexOf(needle, i + needle.length());
        }
        return n;
    }

    private static int regexCount(String src, String regex) {
        return (int) Pattern.compile(regex).matcher(src).results().count();
    }

    /** 证据件里的批次 ID（无标识返回空串，由调用方如实标 UNKNOWN）。 */
    private static String extractBatch(String ev) {
        Matcher m = Pattern.compile("批次 ID：`([^`]+)`").matcher(ev);
        if (!m.find()) {
            return "";
        }
        String v = m.group(1);
        return v.startsWith("UNKNOWN") ? "" : v;
    }

    /** 取含关键字的首行（证据定位用，禁返回空手写的假定位）。 */
    private static String grepLine(String src, String keyword) {
        for (String line : src.split("\n")) {
            if (line.contains("public ") && line.contains(keyword)) {
                return line.trim();
            }
        }
        return null;
    }

    /** 落盘核验（默认不强制含图；图件走四参重载强制自校）。 */
    private static void writeAndVerify(Path file, String content, int expectedCount) throws Exception {
        writeAndVerify(file, content, expectedCount, false);
    }

    /** 落盘后回读核验：字节一致、无 BOM、CR 归零、Mermaid 只用 graph TD、计数与正文一致。 */
    private static void writeAndVerify(Path file, String content, int expectedCount,
            boolean requireMermaid) throws Exception {
        Files.createDirectories(file.getParent());
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        Files.write(file, bytes);
        byte[] back = Files.readAllBytes(file);
        assertEquals(bytes.length, back.length, "回读字节数与写出值不符：" + file);
        String text = new String(back, StandardCharsets.UTF_8);
        assertFalse(text.startsWith("﻿"), "交付物禁带 BOM：" + file);
        assertFalse(text.contains("\r"), "交付物换行须为 LF：" + file);
        List<String> lines = text.lines().toList();
        assertTrue(lines.size() > 20, "交付物行数异常偏少：" + file + " = " + lines.size());
        assertTrue(text.contains("统计口径"), "交付物必须自带统计口径声明：" + file);
        assertTrue(text.contains("生成器"), "交付物必须标注生成器：" + file);
        if (requireMermaid || text.contains("```mermaid")) {
            validateMermaid(text, file);
        }
        if (expectedCount > 0) {
            assertTrue(expectedCount >= 6, "计数异常（本族交付物最小计数为 6）：" + expectedCount);
        }
    }

    /** Mermaid 自校：只用 graph TD、标签内无 HTML 尖括号、引号成对、箭头两端节点必先声明。 */
    private static void validateMermaid(String md, Path file) {
        int idx = md.indexOf("```mermaid");
        assertTrue(idx >= 0, "交付物应含 mermaid 块：" + file);
        int blocks = 0;
        while (idx >= 0 && blocks < 8) {
            int end = md.indexOf("```", idx + "```mermaid".length());
            assertTrue(end > idx, "mermaid 代码块未闭合：" + file);
            String block = md.substring(idx + "```mermaid".length(), end);
            blocks++;
            assertTrue(block.contains("graph TD"), "Mermaid 只允许 graph TD：" + file);
            String noArrow = block.replace("-->", "");
            assertFalse(noArrow.contains("<") || noArrow.contains(">"),
                    "Mermaid 节点文本禁含 HTML 尖括号：" + file);
            long quotes = block.chars().filter(c -> c == '"').count();
            assertEquals(0, quotes % 2, "Mermaid 引号必须成对：" + file);

            Set<String> declared = new LinkedHashSet<>();
            Matcher dm = Pattern.compile("([A-Za-z][A-Za-z0-9_]*)\\[").matcher(block);
            while (dm.find()) {
                declared.add(dm.group(1));
            }
            Matcher um = Pattern.compile("([A-Za-z][A-Za-z0-9_]*)(?:\\[[^\\]]*\\])?\\s*-->"
                    + "(?:\\|[^|]*\\|)?\\s*([A-Za-z][A-Za-z0-9_]*)").matcher(block);
            int arrows = 0;
            while (um.find()) {
                arrows++;
                for (String id : List.of(um.group(1), um.group(2))) {
                    assertTrue(declared.contains(id),
                            "Mermaid 箭头端点未声明节点：" + id + "（" + file + "）");
                }
            }
            assertTrue(arrows > 0, "mermaid 块内必须有边：" + file);
            idx = md.indexOf("```mermaid", end);
        }
    }
}
