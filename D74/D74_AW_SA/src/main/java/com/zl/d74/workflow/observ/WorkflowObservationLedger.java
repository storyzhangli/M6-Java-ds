package com.zl.d74.workflow.observ;

import com.zl.d74.workflow.failure.LoopGuard;
import com.zl.d74.workflow.observ.ObservTraceAxis;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * 流程实例可观测账（D74 主件）。
 *
 * <p><b>是什么</b>：给定一批 {@link ObservRecord}（可来自内存夹具，也可由真库四轨读回），
 * 本件以 TraceId 为主轴把它们聚合成「一个流程实例」的观测面，并对
 * 跨请求关联、执行轮数、日志脱敏、数据权限四类验收项给出<b>逐键可判定</b>的结论。</p>
 *
 * <p><b>为什么需要它</b>：这四项事实在本代之前散落于 {@code logging}／{@code access}／
 * {@code tool.audit}／{@code workflow.run|state|mainline} 五个域，没有任何一处能回答
 * 「这条 TraceId 下四轨是否同租户、序号是否连续、越界重驱是否被拦、摘要是否走过脱敏口」。
 * 本件只做<b>关联与判定</b>，不重复实现 TraceId 生成、脱敏算法或权限决策——
 * 那些的权威仍是 {@code TraceIdFilter}／{@code LogMaskingUtils}／{@code AuthContext}（DEC-08）。</p>
 *
 * <p><b>执行流程</b>：{@code of(records)} → 二跳解析（桥接键 → 宿主 TraceId）→ 按 TraceId 分组
 * → 逐组跑 12 类判定 → {@link #findings()} 与 {@link #verdicts()} 双输出。全程不可变、
 * 无副作用、同输入必同输出（{@code OS 结构闸族} 断言确定性）。</p>
 *
 * <p><b>核心约束</b>：判定键集合 {@link #VERDICT_KEYS} 封闭为 11 枚（R1 增 {@code SOURCE_SEPARATION}），
 * 新增键必须同步改测试与文档，禁在运行时自增键（否则交付物与断言会各自漂移）。</p>
 */
public final class WorkflowObservationLedger {

    /** 判定键封闭集（声明序即输出序，R1 增"来源分离"后为 11 枚）。 */
    public static final List<String> VERDICT_KEYS = List.of(
            "CROSS_TRACK_OWNER", "RUN_BINDING", "BRIDGE_RESOLUTION", "STEP_SEQUENCE", "ROUND_CAP",
            "DURATION_AXIS", "IDENTITY_TRUST", "MASKING", "TRACE_COVERAGE", "TRACE_FORM",
            "SOURCE_SEPARATION");

    /** 二跳未解析出 TraceId 的记录归入该桶（禁丢弃，否则漏判）。 */
    public static final String UNRESOLVED = "（二跳未解析）";

    /** 链重驱上界（在册权威单源：{@code LoopGuard.CHAIN_REDRIVE_CAP}，允许尝试数＝cap＋1）。 */
    public static final int CHAIN_ATTEMPT_BOUND = LoopGuard.CHAIN_REDRIVE_CAP + 1;

    private final List<ObservRecord> records;
    private final Map<String, List<ObservRecord>> byTrace;
    private final List<ObservFinding> findings;
    private final Map<ObservFinding.Code, Integer> codeHits;
    private final Map<ObservRecord.TraceShape, Integer> shapeHits;
    /** 来源分布（R1）：三态各自条数，禁由正文措辞代替。 */
    private final Map<ObservSource, Integer> sourceHits;
    /** 本账是否声明为真实臂（经 {@link #runtimeLedger} 建账时为真）。 */
    private final boolean runtimeArm;

    private WorkflowObservationLedger(List<ObservRecord> input, boolean runtimeArm) {
        this.records = List.copyOf(input);
        this.byTrace = group(input);
        this.codeHits = new LinkedHashMap<>();
        this.shapeHits = new LinkedHashMap<>();
        this.sourceHits = new java.util.EnumMap<>(ObservSource.class);
        for (ObservSource s : ObservSource.values()) {
            this.sourceHits.put(s, 0);
        }
        for (ObservRecord r : input) {
            this.sourceHits.merge(r.source(), 1, Integer::sum);
        }
        this.runtimeArm = runtimeArm;
        this.findings = judge(this.byTrace);
    }

    /** 由一批记录建账（空集合法，表示零观测）。 */
    public static WorkflowObservationLedger of(List<ObservRecord> records) {
        return new WorkflowObservationLedger(new ArrayList<>(
                Objects.requireNonNull(records, "WF_OBS_REJECT_RECORDS: records 不可为 null")), false);
    }

    /**
     * 声明为<b>真实臂</b>建账（R1）：账本除常规判定外，还对"某轨只有夹具来源"出
     * {@link ObservFinding.Code#SOURCE_FIXTURE_ONLY} 告警——真实臂里夹具顶位是真问题，
     * 而在内存夹具族里它是常态，故该判定只在真实臂开启，避免把 {@code of()} 的既有口径打红。
     */
    public static WorkflowObservationLedger runtimeLedger(List<ObservRecord> records) {
        return new WorkflowObservationLedger(new ArrayList<>(
                Objects.requireNonNull(records, "WF_OBS_REJECT_RECORDS: records 不可为 null")), true);
    }

    /** 空账。 */
    public static WorkflowObservationLedger empty() {
        return of(List.of());
    }

    // ==================== 聚合 ====================

    /**
     * 二跳解析 ＋ 分组。
     *
     * <p>桥接表只从 {@link ObservTrack#RUN} 轨建立（运行台账是 runId→traceId 的权威源，
     * 库面 {@code uk_two_workflow_run_id} 保证同 run 唯一）。{@link ObservTrack#DRAFT} 轨名义上
     * 须经 {@code two_workflow_state.draft_id} 两跳，但两跳的落点由调用侧先解出 {@code run_id}
     * 再构造记录——本件不接受「三跳猜测」，解不出即进 {@link #UNRESOLVED} 桶并判红。</p>
     */
    private static Map<String, List<ObservRecord>> group(List<ObservRecord> input) {
        Map<String, String> runToTrace = new LinkedHashMap<>();
        for (ObservRecord r : input) {
            if (r.track() == ObservTrack.RUN && !r.runId().isEmpty() && !r.traceId().isEmpty()) {
                runToTrace.putIfAbsent(r.runId(), r.traceId());
            }
        }
        Map<String, List<ObservRecord>> m = new LinkedHashMap<>();
        for (ObservRecord r : input) {
            String key = resolve(r, runToTrace);
            m.computeIfAbsent(key, k -> new ArrayList<>()).add(r);
        }
        return m;
    }

    /** 解析该记录归属的 TraceId；解析不出返回 {@link #UNRESOLVED}。 */
    private static String resolve(ObservRecord r, Map<String, String> runToTrace) {
        if (!r.traceId().isEmpty()) {
            return r.traceId();
        }
        if (r.track().traceAxis() == ObservTraceAxis.BRIDGE && !r.runId().isEmpty()) {
            String t = runToTrace.get(r.runId());
            return t == null ? UNRESOLVED : t;
        }
        return UNRESOLVED;
    }

    // ==================== 判定 ====================

    private List<ObservFinding> judge(Map<String, List<ObservRecord>> grouped) {
        List<ObservFinding> out = new ArrayList<>();
        for (Map.Entry<String, List<ObservRecord>> e : grouped.entrySet()) {
            String trace = e.getKey();
            List<ObservRecord> rs = e.getValue();
            if (UNRESOLVED.equals(trace)) {
                // 二跳未解析桶只出 BRIDGE_UNRESOLVED 一条判定：该桶天然没有 RUN／STEP 轨，
                // 若照跑属主／绑定／覆盖三类判定，会把「未解析」放大成一片红，掩盖真因。
                judgeBridge(trace, rs, out);
                continue;
            }
            judgeOwner(trace, rs, out);
            judgeRunBinding(trace, rs, grouped, out);
            judgeBridge(trace, rs, out);
            judgeSequence(trace, rs, out);
            judgeRounds(trace, rs, out);
            judgeDuration(trace, rs, out);
            judgeIdentity(trace, rs, out);
            judgeMasking(trace, rs, out);
            judgeCoverage(trace, rs, out);
            judgeSource(trace, rs, out);
            for (ObservRecord r : rs) {
                if (!r.traceId().isEmpty()) {
                    shapeHits.merge(r.traceShape(), 1, Integer::sum);
                }
            }
        }
        for (ObservFinding f : out) {
            codeHits.merge(f.code(), 1, Integer::sum);
        }
        return Collections.unmodifiableList(out);
    }

    /**
     * 来源分离判定（R1／任务书 P1-2）。
     *
     * <p><b>为什么判混装而不判"来源值合法性"</b>：来源值的合法域已由
     * {@link ObservRecord#runtime} 工厂在构造期锁死（夹具来源禁进真实臂工厂），
     * 运行时唯一还能发生的破坏是「同一个 TraceId×同一轨里，真实记录和夹具记录被塞进同一桶」——
     * 这正是"用夹具补齐真实缺失数据"在账面上的可观测形态，故判红。</p>
     *
     * <p>{@code SOURCE_FIXTURE_ONLY} 只在 {@link #runtimeLedger} 建账时出，
     * 内存夹具族里夹具顶位是常态，开该判定会把既有 10 键口径打红。</p>
     */
    private void judgeSource(String trace, List<ObservRecord> rs, List<ObservFinding> out) {
        Map<ObservTrack, int[]> perTrack = new LinkedHashMap<>();
        for (ObservRecord r : rs) {
            int[] counter = perTrack.computeIfAbsent(r.track(), k -> new int[2]);
            if (r.fromRealPipeline()) {
                counter[0]++;
            } else {
                counter[1]++;
            }
        }
        for (Map.Entry<ObservTrack, int[]> e : perTrack.entrySet()) {
            int real = e.getValue()[0];
            int fixture = e.getValue()[1];
            if (real > 0 && fixture > 0) {
                out.add(new ObservFinding(ObservFinding.Code.SOURCE_MIXED,
                        ObservFinding.Code.SOURCE_MIXED.severity(), trace, e.getKey(),
                        "轨 " + e.getKey().name() + " 同桶混装真实来源 " + real + " 条与夹具来源 " + fixture
                                + " 条（口径：ObservRecord.source 计数，夹具禁补齐真实缺失数据）"));
            }
            if (runtimeArm && real == 0 && fixture > 0) {
                out.add(new ObservFinding(ObservFinding.Code.SOURCE_FIXTURE_ONLY,
                        ObservFinding.Code.SOURCE_FIXTURE_ONLY.severity(), trace, e.getKey(),
                        "真实臂内轨 " + e.getKey().name() + " 只有夹具来源 " + fixture + " 条，真实面缺席须登记缺失原因"));
            }
        }
    }

    /** 跨轨属主一致性：租户唯一、用户唯一、用户轴不得落在无该列的轨上。 */
    private void judgeOwner(String trace, List<ObservRecord> rs, List<ObservFinding> out) {
        Set<String> tenants = new TreeSet<>();
        Set<String> users = new TreeSet<>();
        for (ObservRecord r : rs) {
            tenants.add(r.tenantId());
            if (r.track().carriesUserColumn()) {
                if (!r.carriesUserAxis()) {
                    out.add(new ObservFinding(ObservFinding.Code.USER_AXIS_ABSENT,
                            ObservFinding.Code.USER_AXIS_ABSENT.severity(), trace, r.track(),
                            "轨 " + r.track().name() + " 库面有 user_id 列但记录未落用户"));
                }
                if (r.carriesUserAxis()) {
                    users.add(r.userId());
                }
            } else if (r.carriesUserAxis()) {
                out.add(new ObservFinding(ObservFinding.Code.USER_COLUMN_FOREIGN,
                        ObservFinding.Severity.BLOCK, trace, r.track(),
                        "轨 " + r.track().name() + " 库面无 user_id 列，落用户值不可持久化"));
            }
        }
        if (tenants.size() > 1) {
            out.add(new ObservFinding(ObservFinding.Code.TENANT_SPLIT, ObservFinding.Severity.BLOCK,
                    trace, ObservTrack.RUN, "同 TraceId 出现 " + tenants.size() + " 枚租户：" + String.join("／", tenants)));
        }
        if (users.size() > 1) {
            out.add(new ObservFinding(ObservFinding.Code.USER_SPLIT, ObservFinding.Severity.BLOCK,
                    trace, ObservTrack.RUN, "同 TraceId 在带 user_id 轴的轨上出现 " + users.size() + " 枚用户"));
        }
    }

    /** run 绑定：直轴轨引用的 runId 必须在 RUN 轨存在；无 RUN 轨记录记为缺轨。 */
    private void judgeRunBinding(String trace, List<ObservRecord> rs,
                                 Map<String, List<ObservRecord>> grouped, List<ObservFinding> out) {
        Set<String> boundRuns = new LinkedHashSet<>();
        for (ObservRecord r : rs) {
            if (r.track() == ObservTrack.RUN && !r.runId().isEmpty()) {
                boundRuns.add(r.runId());
            }
        }
        if (boundRuns.isEmpty()) {
            out.add(new ObservFinding(ObservFinding.Code.RUN_TRACK_MISSING, ObservFinding.Severity.WARN,
                    trace, ObservTrack.RUN, "该 TraceId 无 RUN 轨记录，实轨数=" + rs.size()));
        }
        Set<String> runs = new LinkedHashSet<>();
        for (ObservRecord r : rs) {
            if (!r.runId().isEmpty()) {
                runs.add(r.runId());
            }
        }
        if (runs.size() > 1) {
            out.add(new ObservFinding(ObservFinding.Code.TRACE_MULTI_RUN, ObservFinding.Severity.WARN,
                    trace, ObservTrack.RUN, "同 TraceId 关联 " + runs.size() + " 枚 run（跨请求关联复用）"));
        }
        if (!boundRuns.isEmpty()) {
            for (ObservRecord r : rs) {
                if (!r.runId().isEmpty() && !boundRuns.contains(r.runId())) {
                    out.add(new ObservFinding(ObservFinding.Code.RUN_UNBOUND, ObservFinding.Severity.BLOCK,
                            trace, r.track(), "轨 " + r.track().name() + " 引用 run=" + r.runId()
                                    + " 但 RUN 轨无此行"));
                }
            }
        }
    }

    /** 二跳轴是否解析成功。 */
    private void judgeBridge(String trace, List<ObservRecord> rs, List<ObservFinding> out) {
        for (ObservRecord r : rs) {
            if (r.track().traceAxis() == ObservTraceAxis.BRIDGE && UNRESOLVED.equals(trace)) {
                out.add(new ObservFinding(ObservFinding.Code.BRIDGE_UNRESOLVED, ObservFinding.Severity.BLOCK,
                        trace, r.track(), "桥接键 " + r.track().bridgeKey() + " 取值为空或在 RUN 轨查无宿主"));
            }
        }
    }

    /** 序号轴：同 run 的步骤序号必须从 1 连续无缺号无重复；状态轨序号不得超前。 */
    private void judgeSequence(String trace, List<ObservRecord> rs, List<ObservFinding> out) {
        Map<String, List<Integer>> stepSeqByRun = new LinkedHashMap<>();
        Map<String, Integer> stateSeqByRun = new LinkedHashMap<>();
        for (ObservRecord r : rs) {
            if (r.track() == ObservTrack.STEP && r.hasSequence()) {
                stepSeqByRun.computeIfAbsent(r.runId(), k -> new ArrayList<>()).add(r.sequence());
            }
            if (r.track() == ObservTrack.STATE && r.hasSequence()) {
                stateSeqByRun.merge(r.runId(), r.sequence(), Math::max);
            }
        }
        for (Map.Entry<String, List<Integer>> e : stepSeqByRun.entrySet()) {
            List<Integer> seq = new ArrayList<>(e.getValue());
            Collections.sort(seq);
            int expected = LoopGuard.FIRST_ATTEMPT;
            for (int s : seq) {
                if (s != expected) {
                    out.add(new ObservFinding(ObservFinding.Code.STEP_SEQ_GAP, ObservFinding.Severity.BLOCK,
                            trace, ObservTrack.STEP, "run=" + e.getKey() + " 步骤序号应为 " + expected
                                    + "，实=" + s + "（全序 " + seq + "）"));
                    break;
                }
                expected++;
            }
            int maxStep = seq.get(seq.size() - 1);
            Integer st = stateSeqByRun.get(e.getKey());
            if (st != null) {
                if (st > maxStep) {
                    out.add(new ObservFinding(ObservFinding.Code.STEP_SEQ_LAG, ObservFinding.Severity.BLOCK,
                            trace, ObservTrack.STATE, "run=" + e.getKey() + " 状态轨序号 " + st
                                    + " 超前步骤轨最大 " + maxStep));
                } else if (st < maxStep) {
                    out.add(new ObservFinding(ObservFinding.Code.STEP_SEQ_BEHIND, ObservFinding.Severity.WARN,
                            trace, ObservTrack.STATE, "run=" + e.getKey() + " 状态轨序号 " + st
                                    + " 落后步骤轨最大 " + maxStep));
                }
            }
        }
    }

    /** 轮数：恢复轨尝试号不得越过 {@code LoopGuard} 在册上界。 */
    private void judgeRounds(String trace, List<ObservRecord> rs, List<ObservFinding> out) {
        for (ObservRecord r : rs) {
            if (r.track() == ObservTrack.RECOVERY && r.hasSequence() && r.sequence() > CHAIN_ATTEMPT_BOUND) {
                out.add(new ObservFinding(ObservFinding.Code.ROUND_OVER_CAP, ObservFinding.Severity.BLOCK,
                        trace, r.track(), "attempt_no=" + r.sequence() + " > 在册上界 "
                                + CHAIN_ATTEMPT_BOUND + "（cap=" + LoopGuard.CHAIN_REDRIVE_CAP + "）"));
            }
        }
    }

    /** 耗时轴为 0 的观测登记（时钟未注入的信号）。 */
    private void judgeDuration(String trace, List<ObservRecord> rs, List<ObservFinding> out) {
        for (ObservRecord r : rs) {
            if (r.hasDuration() && r.elapsedMillis() == 0L) {
                out.add(new ObservFinding(ObservFinding.Code.ZERO_DURATION, ObservFinding.Severity.INFO,
                        trace, r.track(), "轨 " + r.track().name() + " 步骤 " + r.stepName() + " 耗时 0 ms"));
            }
        }
    }

    /** 数据权限：身份必须来自服务端可信凭据。 */
    private void judgeIdentity(String trace, List<ObservRecord> rs, List<ObservFinding> out) {
        for (ObservRecord r : rs) {
            if (!r.identityFromServer()) {
                out.add(new ObservFinding(ObservFinding.Code.IDENTITY_UNTRUSTED, ObservFinding.Severity.BLOCK,
                        trace, r.track(), "轨 " + r.track().name() + " 身份来自客户端自报（AuthContext 口径禁止）"));
            }
        }
    }

    /** 脱敏：有失败码必须走过脱敏口。 */
    private void judgeMasking(String trace, List<ObservRecord> rs, List<ObservFinding> out) {
        for (ObservRecord r : rs) {
            if (r.failed() && !r.summaryMasked()) {
                out.add(new ObservFinding(ObservFinding.Code.SUMMARY_UNMASKED, ObservFinding.Severity.BLOCK,
                        trace, r.track(), "轨 " + r.track().name() + " 带失败码 " + r.failureCode()
                                + " 但摘要未经 LogMaskingUtils 脱敏口"));
            }
        }
    }

    /** 轨覆盖：终态实例至少要有 RUN＋STEP＋STATE 三轨。 */
    private void judgeCoverage(String trace, List<ObservRecord> rs, List<ObservFinding> out) {
        if (UNRESOLVED.equals(trace)) {
            return;
        }
        Set<ObservTrack> present = new LinkedHashSet<>();
        for (ObservRecord r : rs) {
            present.add(r.track());
        }
        List<ObservTrack> missing = new ArrayList<>();
        for (ObservTrack must : List.of(ObservTrack.RUN, ObservTrack.STEP, ObservTrack.STATE)) {
            if (!present.contains(must)) {
                missing.add(must);
            }
        }
        if (!missing.isEmpty()) {
            List<String> names = new ArrayList<>();
            for (ObservTrack t : missing) {
                names.add(t.name());
            }
            out.add(new ObservFinding(ObservFinding.Code.COVERAGE_PARTIAL, ObservFinding.Severity.WARN,
                    trace, missing.get(0), "缺必选轨 " + String.join("／", names)
                            + "（实覆盖 " + present.size() + "／9）"));
        }
    }

    // ==================== 输出 ====================

    public int size() {
        return records.size();
    }

    public List<ObservRecord> records() {
        return records;
    }

    /** TraceId 桶（首现序；含 {@link #UNRESOLVED} 桶）。 */
    public List<String> traceIds() {
        return List.copyOf(byTrace.keySet());
    }

    public List<ObservRecord> recordsOf(String traceId) {
        return List.copyOf(byTrace.getOrDefault(traceId, List.of()));
    }

    public List<ObservRecord> recordsOf(String traceId, ObservTrack track) {
        List<ObservRecord> out = new ArrayList<>();
        for (ObservRecord r : recordsOf(traceId)) {
            if (r.track() == track) {
                out.add(r);
            }
        }
        return out;
    }

    /** 该 TraceId 实际覆盖的轨（声明序）。 */
    public Set<ObservTrack> tracksOf(String traceId) {
        Set<ObservTrack> present = new LinkedHashSet<>();
        for (ObservRecord r : recordsOf(traceId)) {
            present.add(r.track());
        }
        return present;
    }

    public List<ObservFinding> findings() {
        return findings;
    }

    public List<ObservFinding> findings(ObservFinding.Severity severity) {
        List<ObservFinding> out = new ArrayList<>();
        for (ObservFinding f : findings) {
            if (f.severity() == severity) {
                out.add(f);
            }
        }
        return out;
    }

    /** 机读码 → 命中次数（零命中不建行，便于测试断言「零命中须显式登记」）。 */
    public Map<ObservFinding.Code, Integer> codeHits() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(codeHits));
    }

    /** TraceId 形态分布（仅统计已解析出 trace 的记录）。 */
    public Map<ObservRecord.TraceShape, Integer> shapeHits() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(shapeHits));
    }

    /**
     * 来源分布（R1）：三态恒建行（缺位记 {@code 0}），使"真实面零数据"与"未统计"
     * 在账面上可区分——本仓纪律：空结果不等于失败，也不等于通过。
     */
    public Map<ObservSource, Integer> sourceHits() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(sourceHits));
    }

    /** 本账是否由 {@link #runtimeLedger} 建账（真实臂声明）。 */
    public boolean isRuntimeArm() {
        return runtimeArm;
    }

    /** 无任何 BLOCK 级发现即为一致。 */
    public boolean consistent() {
        return findings(ObservFinding.Severity.BLOCK).isEmpty();
    }

    /**
     * 十键判定表（{@link #VERDICT_KEYS} 封闭集，逐键必出行，禁省略）。
     *
     * <p>值形制：无发现＝{@code OK}；有发现＝{@code BLOCK(n)／WARN(m)／INFO(k)}，
     * 零计数分栏省略；{@code TRACE_FORM} 键给形态分布。</p>
     */
    public Map<String, String> verdicts() {
        Map<String, String> out = new LinkedHashMap<>();
        Map<ObservFinding.Code, Integer> hits = codeHits();
        for (String key : VERDICT_KEYS) {
            List<ObservFinding.Code> codes = codesOf(key);
            int block = 0;
            int warn = 0;
            int info = 0;
            for (ObservFinding.Code c : codes) {
                int n = hits.getOrDefault(c, 0);
                switch (c.severity()) {
                    case BLOCK -> block += n;
                    case WARN -> warn += n;
                    case INFO -> info += n;
                }
            }
            if ("TRACE_FORM".equals(key)) {
                out.put(key, "OK(hex=" + shapeHits.getOrDefault(ObservRecord.TraceShape.HEX32, 0)
                        + ",prefix=" + shapeHits.getOrDefault(ObservRecord.TraceShape.PREFIXED, 0)
                        + ",loose=" + shapeHits.getOrDefault(ObservRecord.TraceShape.LOOSE, 0) + ")");
                continue;
            }
            if (block == 0 && warn == 0 && info == 0) {
                out.put(key, "OK");
                continue;
            }
            List<String> parts = new ArrayList<>();
            if (block > 0) {
                parts.add("BLOCK(" + block + ")");
            }
            if (warn > 0) {
                parts.add("WARN(" + warn + ")");
            }
            if (info > 0) {
                parts.add("INFO(" + info + ")");
            }
            out.put(key, String.join("／", parts));
        }
        return out;
    }

    /** 判定键 → 机读码集合（10 键全覆盖 16 枚码，禁出现无主码）。 */
    public static List<ObservFinding.Code> codesOf(String verdictKey) {
        return switch (verdictKey) {
            case "CROSS_TRACK_OWNER" -> List.of(ObservFinding.Code.TENANT_SPLIT,
                    ObservFinding.Code.USER_SPLIT, ObservFinding.Code.USER_COLUMN_FOREIGN);
            case "RUN_BINDING" -> List.of(ObservFinding.Code.RUN_UNBOUND,
                    ObservFinding.Code.RUN_TRACK_MISSING, ObservFinding.Code.TRACE_MULTI_RUN);
            case "BRIDGE_RESOLUTION" -> List.of(ObservFinding.Code.BRIDGE_UNRESOLVED);
            case "STEP_SEQUENCE" -> List.of(ObservFinding.Code.STEP_SEQ_GAP,
                    ObservFinding.Code.STEP_SEQ_LAG, ObservFinding.Code.STEP_SEQ_BEHIND);
            case "ROUND_CAP" -> List.of(ObservFinding.Code.ROUND_OVER_CAP);
            case "DURATION_AXIS" -> List.of(ObservFinding.Code.ZERO_DURATION);
            case "IDENTITY_TRUST" -> List.of(ObservFinding.Code.IDENTITY_UNTRUSTED);
            case "MASKING" -> List.of(ObservFinding.Code.SUMMARY_UNMASKED);
            case "TRACE_COVERAGE" -> List.of(ObservFinding.Code.COVERAGE_PARTIAL,
                    ObservFinding.Code.USER_AXIS_ABSENT);
            case "TRACE_FORM" -> List.of();
            case "SOURCE_SEPARATION" -> List.of(ObservFinding.Code.SOURCE_MIXED,
                    ObservFinding.Code.SOURCE_FIXTURE_ONLY);
            default -> throw new IllegalArgumentException("WF_OBS_REJECT_VERDICT_KEY: 未在册判定键 " + verdictKey);
        };
    }

    /** 汇总行（交付物头部用，含账大小／trace 桶数／三级发现计数／来源分布）。 */
    public String summary() {
        return "记录 " + records.size() + " 条／TraceId 桶 " + byTrace.size() + " 个（含二跳未解析桶）"
                + "／发现 " + findings.size() + " 条（阻断 " + findings(ObservFinding.Severity.BLOCK).size()
                + "、告警 " + findings(ObservFinding.Severity.WARN).size()
                + "、事实 " + findings(ObservFinding.Severity.INFO).size() + "）"
                + "／来源 真实 " + sourceHits.get(ObservSource.RUNTIME)
                + "、桩 " + sourceHits.get(ObservSource.MOCK)
                + "、夹具 " + sourceHits.get(ObservSource.FIXTURE)
                + "；一致性=" + (consistent() ? "HELD" : "DRIFT");
    }
}
