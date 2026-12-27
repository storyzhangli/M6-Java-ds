package com.zl.d74.workflow.observ;

import com.zl.d74.tool.audit.ToolCallLedger;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OB/OT/OD 族共用的确定性夹具（测试支撑类，非用例）。
 *
 * <p><b>为什么集中造样</b>：跨轨关联的正负向判定共用同一条「健康实例」，只在个别轴上做单点变异。
 * 若各用例各自造样，变异点会互相污染（一个用例的红可能来自另一用例的形制）。
 * 本类只保证三件事：TraceId 确定性（sha256 派生，禁随机）、状态码取自在册封闭枚举名、
 * 每枚变异只动一个轴。</p>
 */
final class ObservFixtures {

    /** 夹具租户（与在册 boot 族同纪律：{@code two-fixture-} 打头）。 */
    static final String TENANT = "two-fixture-d74-obs";

    /** 夹具用户。 */
    static final String USER = "obs-u1";

    /** 会话轴。 */
    static final String SESSION = "obs-s-0001";

    /** 健康实例的 TraceId（32 位小写十六进制，形制对齐 {@code TraceIdFilter} 自生值）。 */
    static final String TRACE_A = hex32("d74-obs-trace-a");

    /** 恢复实例的 TraceId。 */
    static final String TRACE_B = hex32("d74-obs-trace-b");

    /** 外实例 TraceId（用于串号变异）。 */
    static final String TRACE_C = hex32("d74-obs-trace-c");

    /** 健康实例的 run 轴。 */
    static final String RUN_A = "WFR-" + hex32("d74-obs-run-a");

    /** 恢复实例的 run 轴。 */
    static final String RUN_B = "WFR-" + hex32("d74-obs-run-b");

    /** 状态行 ID（{@code WFS-} 前缀，在册形制）。 */
    static final String STATE_A = "WFS-" + hex32("d74-obs-state-a");

    /** 草稿业务键（{@code DR-} 前缀，在册形制）。 */
    static final String DRAFT_A = "DR-" + hex32("d74-obs-draft-a");

    /** 恢复链号（{@code WFC-} 前缀，对齐 {@code LoopGuard.CHAIN_ID_PATTERN}）。 */
    static final String CHAIN_B = "WFC-" + hex32("d74-obs-chain-b");

    private ObservFixtures() {
    }

    /** 确定性 32 位十六进制派生口（禁随机，否则两轮对账与清理不可复现）。 */
    static String hex32(String seed) {
        return ToolCallLedger.sha256Hex(seed).substring(0, 32);
    }

    /** 构造一条观测记录（默认身份服务端可信、摘要已脱敏）。 */
    static ObservRecord rec(ObservTrack track, String traceId, String runId, String stepName,
                            long elapsedMillis, int sequence, String statusCode, String failureCode) {
        return new ObservRecord(track, traceId, track.traceAxis(), runId, TENANT, USER, stepName,
                elapsedMillis, sequence, statusCode, failureCode, true, true);
    }

    /** 无耗时轴轨的便捷构造（耗时与序号按在册轴形制取占位，用户轴只在有列的轨落值）。 */
    static ObservRecord recNoDuration(ObservTrack track, String traceId, String runId, String stepName,
                                      int sequence, String statusCode) {
        return new ObservRecord(track, traceId, track.traceAxis(), runId, TENANT,
                track.carriesUserColumn() ? USER : ObservRecord.NO_ID, stepName,
                track.durationBearing() ? 7L : ObservRecord.NO_DURATION,
                track.sequenceBearing() ? Math.max(1, sequence) : ObservRecord.NO_SEQUENCE,
                statusCode, ObservRecord.NO_FAILURE, true, true);
    }

    /**
     * 健康实例（7 步主链＋状态机＋工具台账＋路由＋审批＋草稿二跳），共 7 轨。
     *
     * <p>覆盖 RUN／STEP／STATE／TOOL／ROUTE／APPROVAL／DRAFT 七轨；
     * RESUME 与 RECOVERY 属「有挂起／有重驱才有行」的轨，健康实例按设计无行，
     * 由 {@link #traceB()} 补齐以证 9／9。</p>
     */
    static List<ObservRecord> traceA() {
        List<ObservRecord> out = new ArrayList<>();
        out.add(new ObservRecord(ObservTrack.RUN, TRACE_A, ObservTraceAxis.DIRECT, RUN_A, TENANT, USER,
                "AUTHZ>AUDIT", 596L, ObservRecord.NO_SEQUENCE, "ANSWERED", ObservRecord.NO_FAILURE, true, true));
        int seq = 1;
        for (Object[] hop : STEPS_A) {
            out.add(new ObservRecord(ObservTrack.STEP, TRACE_A, ObservTraceAxis.DIRECT, RUN_A, TENANT,
                    ObservRecord.NO_ID, hop[0] + "/" + hop[1], (Long) hop[2], seq,
                    (String) hop[3], ObservRecord.NO_FAILURE, true, true));
            seq++;
        }
        out.add(new ObservRecord(ObservTrack.STATE, TRACE_A, ObservTraceAxis.DIRECT, RUN_A, TENANT, USER,
                "AUDIT", 596L, STEPS_A.length, "SUCCEEDED", ObservRecord.NO_FAILURE, true, true));
        out.add(new ObservRecord(ObservTrack.TOOL, TRACE_A, ObservTraceAxis.DIRECT, RUN_A, TENANT,
                ObservRecord.NO_ID, "search_fault_manual", 88L, 2, "TOOL_OK", ObservRecord.NO_FAILURE,
                true, true));
        out.add(recNoDuration(ObservTrack.ROUTE, TRACE_A, ObservRecord.NO_ID, "RAG_WITH_APPROVAL", 1, "ALLOW"));
        out.add(recNoDuration(ObservTrack.APPROVAL, TRACE_A, ObservRecord.NO_ID, "TKT-" + TRACE_A.substring(0, 8),
                1, "APPROVED"));
        out.add(new ObservRecord(ObservTrack.DRAFT, "", ObservTraceAxis.BRIDGE, RUN_A, TENANT,
                ObservRecord.NO_ID, DRAFT_A, ObservRecord.NO_DURATION, ObservRecord.NO_SEQUENCE,
                "EMITTED", ObservRecord.NO_FAILURE, true, true));
        return out;
    }

    /** 健康实例的 7 跳（步骤名＝{@code node_code/phase_code}，状态取 {@code WorkflowStage} 名）。 */
    private static final Object[][] STEPS_A = {
            {"AUTHZ", "GOVERNANCE", 5L, "APPROVED"},
            {"CLASSIFY", "INTENT_CLASSIFY", 8L, "ANSWERED"},
            {"CONTEXT_LOAD", "EVIDENCE_RETRIEVAL", 120L, "TOOL_OK"},
            {"RETRIEVE", "EVIDENCE_RETRIEVAL", 90L, "TOOL_OK"},
            {"RISK_GATE", "GOVERNANCE", 10L, "APPROVED"},
            {"EMIT", "ANSWER_GENERATION", 260L, "ANSWERED"},
            {"AUDIT", "GOVERNANCE", 3L, "ANSWERED"},
    };

    /** 恢复实例（9 轨全覆盖，含续跑任务与一次重驱）。 */
    static List<ObservRecord> traceB() {
        List<ObservRecord> out = new ArrayList<>();
        out.add(new ObservRecord(ObservTrack.RUN, TRACE_B, ObservTraceAxis.DIRECT, RUN_B, TENANT, USER,
                "AUTHZ>AUDIT", 1_840L, ObservRecord.NO_SEQUENCE, "ANSWERED", ObservRecord.NO_FAILURE, true, true));
        int seq = 1;
        for (Object[] hop : STEPS_B) {
            out.add(new ObservRecord(ObservTrack.STEP, TRACE_B, ObservTraceAxis.DIRECT, RUN_B, TENANT,
                    ObservRecord.NO_ID, hop[0] + "/" + hop[1], (Long) hop[2], seq,
                    (String) hop[3], (String) hop[4], true, Boolean.TRUE.equals(hop[5])));
            seq++;
        }
        out.add(new ObservRecord(ObservTrack.STATE, TRACE_B, ObservTraceAxis.DIRECT, RUN_B, TENANT, USER,
                "AUDIT", 1_840L, STEPS_B.length, "SUCCEEDED", ObservRecord.NO_FAILURE, true, true));
        out.add(new ObservRecord(ObservTrack.TOOL, TRACE_B, ObservTraceAxis.DIRECT, RUN_B, TENANT,
                ObservRecord.NO_ID, "create_ticket_draft", 41L, 1, "TOOL_EMPTY",
                "TOOL_UPSTREAM_ERROR", true, true));
        out.add(recNoDuration(ObservTrack.ROUTE, TRACE_B, ObservRecord.NO_ID, "TOOL_WITH_APPROVAL", 1, "ALLOW"));
        out.add(recNoDuration(ObservTrack.APPROVAL, TRACE_B, ObservRecord.NO_ID, "TKT-" + TRACE_B.substring(0, 8),
                1, "APPROVED"));
        out.add(new ObservRecord(ObservTrack.RESUME, TRACE_B, ObservTraceAxis.DIRECT, RUN_B, TENANT,
                ObservRecord.NO_ID, "RST-" + TRACE_B.substring(0, 8) + "/1", 1_100L, 1,
                "DONE", ObservRecord.NO_FAILURE, true, true));
        out.add(new ObservRecord(ObservTrack.RECOVERY, TRACE_B, ObservTraceAxis.BRIDGE, RUN_B, TENANT,
                ObservRecord.NO_ID, "source_code=redrive ＋ failed_node=EMIT", ObservRecord.NO_DURATION,
                1, "RETRY", "TOOL_UPSTREAM_ERROR", true, true));
        out.add(new ObservRecord(ObservTrack.DRAFT, "", ObservTraceAxis.BRIDGE, RUN_B, TENANT,
                ObservRecord.NO_ID, "DR-" + TRACE_B.substring(0, 8), ObservRecord.NO_DURATION,
                ObservRecord.NO_SEQUENCE, "EMITTED", ObservRecord.NO_FAILURE, true, true));
        return out;
    }

    /** 恢复实例的 8 跳（第 6 跳审批挂起、第 7 跳带失败码后由恢复轨续跑）。 */
    private static final Object[][] STEPS_B = {
            {"AUTHZ", "GOVERNANCE", 6L, "APPROVED", ObservRecord.NO_FAILURE, Boolean.TRUE},
            {"CLASSIFY", "INTENT_CLASSIFY", 9L, "ANSWERED", ObservRecord.NO_FAILURE, Boolean.TRUE},
            {"CONTEXT_LOAD", "EVIDENCE_RETRIEVAL", 131L, "TOOL_OK", ObservRecord.NO_FAILURE, Boolean.TRUE},
            {"RETRIEVE", "EVIDENCE_RETRIEVAL", 96L, "TOOL_EMPTY", "NO_EVIDENCE", Boolean.TRUE},
            {"RISK_GATE", "GOVERNANCE", 11L, "PENDING_APPROVAL", ObservRecord.NO_FAILURE, Boolean.TRUE},
            {"APPROVAL", "GOVERNANCE", 0L, "APPROVED", ObservRecord.NO_FAILURE, Boolean.TRUE},
            {"EMIT", "ANSWER_GENERATION", 640L, "GENERATION_FAILED", "TOOL_UPSTREAM_ERROR", Boolean.TRUE},
            {"AUDIT", "GOVERNANCE", 4L, "ANSWERED", ObservRecord.NO_FAILURE, Boolean.TRUE},
    };

    /** 两实例合并（默认账本）。 */
    static List<ObservRecord> both() {
        List<ObservRecord> out = new ArrayList<>(traceA());
        out.addAll(traceB());
        return out;
    }

    /**
     * 单点变异集：键＝机读名，值＝变异后的记录全集（每枚只动一个轴，其余与健康实例同形）。
     *
     * <p>变异只作用于 TRACE_A 桶，TRACE_B 保持干净，以便断言「发现数＝1」而非「整账皆红」。</p>
     */
    static Map<String, List<ObservRecord>> mutants() {
        Map<String, List<ObservRecord>> m = new LinkedHashMap<>();

        m.put("TENANT_SPLIT", mutateA(rs -> {
            List<ObservRecord> out = new ArrayList<>();
            for (ObservRecord r : rs) {
                out.add("SUCCEEDED".equals(r.statusCode())
                        ? withTenant(r, "two-fixture-d74-obs-foreign") : r);
            }
            return out;
        }));

        m.put("USER_SPLIT", mutateA(rs -> {
            List<ObservRecord> out = new ArrayList<>();
            for (ObservRecord r : rs) {
                out.add(ObservTrack.RUN == r.track() ? withUser(r, "obs-u2") : r);
            }
            return out;
        }));

        m.put("USER_FOREIGN", mutateA(rs -> {
            List<ObservRecord> out = new ArrayList<>();
            for (ObservRecord r : rs) {
                out.add(ObservTrack.TOOL == r.track() ? withUser(r, "obs-u9") : r);
            }
            return out;
        }));

        m.put("RUN_UNBOUND", mutateA(rs -> {
            List<ObservRecord> out = new ArrayList<>();
            for (ObservRecord r : rs) {
                if (ObservTrack.APPROVAL == r.track()) {
                    out.add(new ObservRecord(r.track(), r.traceId(), r.axis(), "WFR-" + hex32("ghost"),
                            r.tenantId(), ObservRecord.NO_ID, r.stepName(), ObservRecord.NO_DURATION,
                            ObservRecord.NO_SEQUENCE, r.statusCode(), r.failureCode(), true, true));
                } else {
                    out.add(r);
                }
            }
            return out;
        }));

        m.put("RUN_TRACK_MISSING", mutateA(rs -> {
            List<ObservRecord> out = new ArrayList<>();
            for (ObservRecord r : rs) {
                if (ObservTrack.RUN != r.track()) {
                    out.add(r);
                }
            }
            return out;
        }));

        m.put("BRIDGE_UNRESOLVED", mutateA(rs -> {
            List<ObservRecord> out = new ArrayList<>();
            for (ObservRecord r : rs) {
                if (ObservTrack.DRAFT == r.track()) {
                    out.add(new ObservRecord(r.track(), "", r.axis(), "WFR-" + hex32("no-such-run"),
                            r.tenantId(), ObservRecord.NO_ID, r.stepName(), ObservRecord.NO_DURATION,
                            ObservRecord.NO_SEQUENCE, r.statusCode(), ObservRecord.NO_FAILURE, true, true));
                } else {
                    out.add(r);
                }
            }
            return out;
        }));

        m.put("STEP_SEQ_GAP", mutateA(rs -> {
            List<ObservRecord> out = new ArrayList<>();
            boolean dropped = false;
            for (ObservRecord r : rs) {
                if (!dropped && ObservTrack.STEP == r.track() && r.sequence() == 4) {
                    dropped = true;
                    continue;
                }
                out.add(r);
            }
            return out;
        }));

        m.put("STATE_AHEAD", mutateA(rs -> {
            List<ObservRecord> out = new ArrayList<>();
            for (ObservRecord r : rs) {
                out.add(ObservTrack.STATE == r.track()
                        ? withSequence(r, r.sequence() + 2) : r);
            }
            return out;
        }));

        m.put("STATE_BEHIND", mutateA(rs -> {
            List<ObservRecord> out = new ArrayList<>();
            for (ObservRecord r : rs) {
                out.add(ObservTrack.STATE == r.track()
                        ? withSequence(r, r.sequence() - 2) : r);
            }
            return out;
        }));

        m.put("ROUND_OVER_CAP", withB(rs -> {
            List<ObservRecord> out = new ArrayList<>();
            for (ObservRecord r : rs) {
                out.add(ObservTrack.RECOVERY == r.track() ? withSequence(r, 3) : r);
            }
            return out;
        }));

        m.put("IDENTITY_UNTRUSTED", mutateA(rs -> {
            List<ObservRecord> out = new ArrayList<>();
            for (ObservRecord r : rs) {
                out.add(ObservTrack.STEP == r.track() && r.sequence() == 1
                        ? untrust(r) : r);
            }
            return out;
        }));

        m.put("SUMMARY_UNMASKED", mutateA(rs -> {
            List<ObservRecord> out = new ArrayList<>();
            for (ObservRecord r : rs) {
                out.add(ObservTrack.TOOL == r.track()
                        ? new ObservRecord(r.track(), r.traceId(), r.axis(), r.runId(), r.tenantId(),
                        r.userId(), r.stepName(), r.elapsedMillis(), r.sequence(), "TOOL_ERROR",
                        "TOOL_UPSTREAM_ERROR", true, false) : r);
            }
            return out;
        }));

        m.put("COVERAGE_PARTIAL", mutateA(rs -> {
            List<ObservRecord> out = new ArrayList<>();
            for (ObservRecord r : rs) {
                if (ObservTrack.STATE != r.track()) {
                    out.add(r);
                }
            }
            return out;
        }));

        m.put("ZERO_DURATION", mutateA(rs -> {
            List<ObservRecord> out = new ArrayList<>();
            for (ObservRecord r : rs) {
                out.add(ObservTrack.STEP == r.track() && r.sequence() == 2
                        ? new ObservRecord(r.track(), r.traceId(), r.axis(), r.runId(), r.tenantId(),
                        r.userId(), r.stepName(), 0L, r.sequence(), r.statusCode(), r.failureCode(),
                        true, true) : r);
            }
            return out;
        }));

        m.put("MULTI_RUN", mutateA(rs -> {
            List<ObservRecord> out = new ArrayList<>(rs);
            // 同一 TraceId 复用到第二个 run（跨请求关联的正常形制，只出 WARN 不出 BLOCK）
            out.add(new ObservRecord(ObservTrack.RUN, TRACE_A, ObservTraceAxis.DIRECT,
                    "WFR-" + hex32("second-run"), TENANT, USER, "AUTHZ>AUDIT", 120L,
                    ObservRecord.NO_SEQUENCE, "ANSWERED", ObservRecord.NO_FAILURE, true, true));
            return out;
        }));

        m.put("TERMINAL_DRIFT", mutateA(rs -> {
            List<ObservRecord> out = new ArrayList<>();
            for (ObservRecord r : rs) {
                out.add(ObservTrack.RUN == r.track()
                        ? new ObservRecord(r.track(), r.traceId(), r.axis(), r.runId(), r.tenantId(), r.userId(),
                        r.stepName(), r.elapsedMillis(), r.sequence(), "EXPIRED", r.failureCode(),
                        r.identityFromServer(), r.summaryMasked())
                        : r);
            }
            return out;
        }));

        return m;
    }

    /** 按变异键取记录全集（未知键即抛，防用例拼错键名却静默跑成健康账造成假绿）。 */
    static List<ObservRecord> mutant(String key) {
        List<ObservRecord> rs = mutants().get(key);
        if (rs == null) {
            throw new IllegalArgumentException("WF_OBS_REJECT_MUTANT_KEY: 未在册变异键 " + key
                    + "，在册集＝" + mutants().keySet());
        }
        return rs;
    }

    /**
     * 决策矩阵五臂（正常／无证据／权限失败／工具错误／审批拒绝），每臂一条独立 TraceId。
     *
     * <p>口径：五臂是「五台不同结局的流程实例」，不是五种缺陷——每臂的记录集都必须满足在册契约
     * （身份服务端可信、摘要走脱敏口、序号连续、RUN 终态与末跳同轴同值）。因此按账本判定五臂
     * 一律 HELD，结局差异只体现在状态轴与失败码轴的取值上，供审计用例册现算期望值。</p>
     */
    static Map<String, List<ObservRecord>> matrixArms() {
        Map<String, List<ObservRecord>> m = new LinkedHashMap<>();

        m.put("NORMAL", arm("normal", new Object[][]{
                {"AUTHZ/GOVERNANCE", 5L, "APPROVED", ObservRecord.NO_FAILURE},
                {"RETRIEVE/EVIDENCE_RETRIEVAL", 80L, "TOOL_OK", ObservRecord.NO_FAILURE},
                {"EMIT/ANSWER_GENERATION", 240L, "ANSWERED", ObservRecord.NO_FAILURE},
        }, "SUCCEEDED", (trace, run) -> List.of(
                tool(trace, run, "search_fault_manual", 88L, 1, "TOOL_OK", ObservRecord.NO_FAILURE),
                route(trace, run, "RAG_DIRECT", 1, "ALLOW"),
                approval(trace, run, "TKT-" + trace.substring(0, 8), 1, "APPROVED", ObservRecord.NO_FAILURE),
                draft(trace, run, "DR-" + trace.substring(0, 8), 1, "EMITTED"))));

        m.put("NO_EVIDENCE", arm("no-evidence", new Object[][]{
                {"AUTHZ/GOVERNANCE", 6L, "APPROVED", ObservRecord.NO_FAILURE},
                {"RETRIEVE/EVIDENCE_RETRIEVAL", 70L, "TOOL_EMPTY", "NO_EVIDENCE"},
                {"EMIT/ANSWER_GENERATION", 180L, "CLARIFY_REQUIRED", ObservRecord.NO_FAILURE},
        }, "SUCCEEDED", (trace, run) -> List.of(
                tool(trace, run, "search_fault_manual", 70L, 1, "TOOL_EMPTY", "NO_EVIDENCE"),
                route(trace, run, "CLARIFY", 1, "ALLOW"))));

        m.put("AUTHZ_DENY", arm("authz-deny", new Object[][]{
                {"AUTHZ/GOVERNANCE", 4L, "DENIED", "TOOL_DENIED_SCOPE"},
                {"AUDIT/GOVERNANCE", 2L, "ANSWERED", ObservRecord.NO_FAILURE},
        }, "FAILED", (trace, run) -> List.of(
                tool(trace, run, "query_device_status", 1L, 1, "DENIED", "TOOL_DENIED_SCOPE"),
                route(trace, run, "DENY", 1, "ALLOW"))));

        m.put("TOOL_ERROR", arm("tool-error", new Object[][]{
                {"AUTHZ/GOVERNANCE", 7L, "APPROVED", ObservRecord.NO_FAILURE},
                {"RETRIEVE/EVIDENCE_RETRIEVAL", 95L, "TOOL_EMPTY", "TOOL_UPSTREAM_ERROR"},
                {"EMIT/ANSWER_GENERATION", 210L, "GENERATION_FAILED", "TOOL_UPSTREAM_ERROR"},
        }, "FAILED", (trace, run) -> List.of(
                tool(trace, run, "search_fault_manual", 95L, 2, "TOOL_ERROR", "TOOL_UPSTREAM_ERROR"),
                route(trace, run, "RAG_WITH_APPROVAL", 1, "ALLOW"))));

        m.put("APPROVAL_REJECTED", arm("approval-rejected", new Object[][]{
                {"AUTHZ/GOVERNANCE", 5L, "APPROVED", ObservRecord.NO_FAILURE},
                {"CONTEXT_LOAD/EVIDENCE_RETRIEVAL", 120L, "TOOL_OK", ObservRecord.NO_FAILURE},
                {"EMIT/ANSWER_GENERATION", 150L, "REJECTED", "APPROVAL_TICKET_EXPIRED"},
        }, "EXPIRED", (trace, run) -> List.of(
                approval(trace, run, "TKT-" + trace.substring(0, 8), 1, "REJECTED", "APPROVAL_TICKET_EXPIRED"),
                draft(trace, run, "DR-" + trace.substring(0, 8), 1, "EMITTED"))));

        return m;
    }

    /** 取单臂记录集（键必须在册）。 */
    static List<ObservRecord> arm(String name) {
        List<ObservRecord> rs = matrixArms().get(name);
        if (rs == null) {
            throw new IllegalArgumentException("WF_OBS_REJECT_ARM_KEY: 未在册臂名 " + name
                    + "，在册集＝" + matrixArms().keySet());
        }
        return rs;
    }

    /** 五臂合并账（交付物①的多实例样例源）。 */
    static List<ObservRecord> allArms() {
        List<ObservRecord> out = new ArrayList<>();
        for (List<ObservRecord> rs : matrixArms().values()) {
            out.addAll(rs);
        }
        return out;
    }

    // ==================== 当日交付物③：审计用例册（唯一构造口，OD 族直接落盘） ====================

    /** 审计册图例（交付物正文须原样引用，防「反例自检」被读成产品缺陷）。 */
    static final String AUDIT_LEGEND =
            "判定三态口径：成立＝期望与实算逐字相等；漂移＝本册的**反例自检**与产品缺陷同形，"
                    + "故凡用例名前缀为「反例自检」者，其期望值取自在册契约、实算值取自**故意变异的记录集**，"
                    + "出现漂移属预期（证明本册不会一律判通过）；未执行＝结构性排除，须在结项汇报逐条给原因。";

    /**
     * 构建 D74 安全审计用例册（{@code ≥14} 枚，六轴齐出）。
     *
     * <p>期望侧来源只有两类：① 在册库面／枚举现扫事实（写死为字面量并注来源文件），
     * ② 契约要求（如「无阻断级发现」）。实算侧一律由本代账本、轨册、脱敏探针、轨迹件现算，
     * 禁把实算结果回填成期望（那等于自证）。</p>
     */
    static SecurityAuditCaseBook auditBook() {
        WorkflowObservationLedger full = WorkflowObservationLedger.of(both());
        WorkflowObservationLedger healthy = WorkflowObservationLedger.of(traceA());
        SecurityAuditCaseBook book = new SecurityAuditCaseBook();

        book.register(SecurityAuditCase.of("A01", "健康实例跨轨属主一致", SecurityAuditCase.Axis.CORRELATION,
                "OK", healthy.verdicts().get("CROSS_TRACK_OWNER")));
        book.register(SecurityAuditCase.of("A02", "双实例账 run 绑定一致", SecurityAuditCase.Axis.CORRELATION,
                "OK", full.verdicts().get("RUN_BINDING")));
        book.register(SecurityAuditCase.of("A03", "二跳记录全部解析出入", SecurityAuditCase.Axis.CORRELATION,
                "RESOLVED", full.traceIds().contains(WorkflowObservationLedger.UNRESOLVED)
                        ? "UNRESOLVED" : "RESOLVED"));
        book.register(SecurityAuditCase.of("A04", "同 TraceId 跨请求关联可反查", SecurityAuditCase.Axis.CORRELATION,
                "2", String.valueOf(full.traceIds().size())));

        // 期望字面量取自 docs/temp_docs/D74/D74-scan-01 §5.4 的 DDL 现扫表，实算取自轨册
        int direct = ObservTrack.directTracks().size();
        int bridge = ObservTrack.bridgeTracks().size();
        book.register(SecurityAuditCase.of("A05", "关联轴形制：直轴 7／二跳 2／无轴 0",
                SecurityAuditCase.Axis.TRACE_AXIS, "7／2／0",
                direct + "／" + bridge + "／" + (ObservTrack.values().length - direct - bridge)));
        book.register(SecurityAuditCase.of("A06", "带耗时轴轨数＝5（RUN/STEP/STATE/TOOL/RESUME）",
                SecurityAuditCase.Axis.TRACE_AXIS, "5",
                String.valueOf(java.util.Arrays.stream(ObservTrack.values())
                        .filter(ObservTrack::durationBearing).count())));
        book.register(SecurityAuditCase.of("A07", "带序号轴轨数＝5（STEP/STATE/TOOL/RESUME/RECOVERY）",
                SecurityAuditCase.Axis.TRACE_AXIS, "5",
                String.valueOf(java.util.Arrays.stream(ObservTrack.values())
                        .filter(ObservTrack::sequenceBearing).count())));

        MaskingProbe probe = MaskingProbe.onDefaults();
        probe.probeHeaders("hval-" + SESSION);
        probe.probeQuery("qval-" + SESSION);
        probe.probeJsonBody("bval-" + SESSION);
        probe.probeJsonLine("lval-" + SESSION);
        probe.probeTruncate(4096);
        probe.probeUnparseable("uval-" + SESSION);
        book.register(SecurityAuditCase.of("A08", "失败码摘要一律经脱敏口", SecurityAuditCase.Axis.MASKING,
                "OK", full.verdicts().get("MASKING")));
        book.register(SecurityAuditCase.of("A09", "脱敏六类取样零漂移", SecurityAuditCase.Axis.MASKING,
                "6／0", probe.probes().size() + "／" + probe.failed().size()));
        book.register(SecurityAuditCase.of("A10", "非法 JSON 正文不回显原文", SecurityAuditCase.Axis.MASKING,
                "UNPARSEABLE_SAFE", MaskingProbe.onDefaults().probeUnparseable("x=" + SESSION).output()
                        .contains(SESSION) ? "LEAK" : "UNPARSEABLE_SAFE"));

        book.register(SecurityAuditCase.of("A11", "恢复轮数不越过在册上界", SecurityAuditCase.Axis.ROUNDS,
                "OK", full.verdicts().get("ROUND_CAP")));
        int maxAttempt = 0;
        for (ObservRecord r : full.recordsOf(TRACE_B, ObservTrack.RECOVERY)) {
            maxAttempt = Math.max(maxAttempt, r.sequence());
        }
        book.register(SecurityAuditCase.of("A12", "恢复实例实测轮数＝1（≤ 在册上界 cap＋1＝2）",
                SecurityAuditCase.Axis.ROUNDS, "1", String.valueOf(maxAttempt)));
        book.register(SecurityAuditCase.of("A13", "健康实例步骤序号连续 1..7", SecurityAuditCase.Axis.ROUNDS,
                "7", String.valueOf(healthy.recordsOf(TRACE_A, ObservTrack.STEP).size())));

        book.register(SecurityAuditCase.of("A14", "身份来源全部服务端可信", SecurityAuditCase.Axis.DATA_PERMISSION,
                "OK", full.verdicts().get("IDENTITY_TRUST")));
        book.register(SecurityAuditCase.of("A15", "库面自带 user_id 的轨＝2（run/state）",
                SecurityAuditCase.Axis.DATA_PERMISSION, "2",
                String.valueOf(java.util.Arrays.stream(ObservTrack.values())
                        .filter(ObservTrack::carriesUserColumn).count())));
        book.register(SecurityAuditCase.notRun("A16", "真库跨租户读写隔离（门控臂未开）",
                SecurityAuditCase.Axis.DATA_PERMISSION,
                "NOT_RUN：本族为结构闸与内存账臂，真库臂受 D74_BOOT_RUN 门控，留痕见 docs/evidence/D74/db/boot-observ-trace.md"));

        book.register(SecurityAuditCase.of("A17", "健康实例轨迹闭合（序号／衔接／终态）",
                SecurityAuditCase.Axis.STATE_DURATION, "HELD",
                EventStateTrace.fromLedger(TRACE_A, full).closed() ? "HELD" : "DRIFT"));
        book.register(SecurityAuditCase.of("A18", "恢复实例轨迹含失败后继续形制",
                SecurityAuditCase.Axis.STATE_DURATION, "1",
                String.valueOf(EventStateTrace.fromLedger(TRACE_B, full).warnings().size())));

        // 反例自检：期望值取契约，实算值取变异账——本册必须判出漂移，否则册本身是假绿
        book.register(SecurityAuditCase.of("A19", "反例自检：租户串号必须被关联轴判红",
                SecurityAuditCase.Axis.CORRELATION, "OK",
                WorkflowObservationLedger.of(mutant("TENANT_SPLIT")).verdicts().get("CROSS_TRACK_OWNER")));
        book.register(SecurityAuditCase.of("A20", "反例自检：越界重驱必须被轮数轴判红",
                SecurityAuditCase.Axis.ROUNDS, "OK",
                WorkflowObservationLedger.of(mutant("ROUND_OVER_CAP")).verdicts().get("ROUND_CAP")));
        book.register(SecurityAuditCase.of("A21", "反例自检：未脱敏失败摘要必须被脱敏轴判红",
                SecurityAuditCase.Axis.MASKING, "OK",
                WorkflowObservationLedger.of(mutant("SUMMARY_UNMASKED")).verdicts().get("MASKING")));
        book.register(SecurityAuditCase.of("A22", "反例自检：客户端自报身份必须被权限轴判红",
                SecurityAuditCase.Axis.DATA_PERMISSION, "OK",
                WorkflowObservationLedger.of(mutant("IDENTITY_UNTRUSTED")).verdicts().get("IDENTITY_TRUST")));
        book.register(SecurityAuditCase.of("A23", "反例自检：终态与运行台账失配必须被轨迹件判红",
                SecurityAuditCase.Axis.STATE_DURATION, "HELD",
                EventStateTrace.fromLedger(TRACE_A, WorkflowObservationLedger.of(mutant("TERMINAL_DRIFT")))
                        .closed() ? "HELD" : "DRIFT"));

        return book;
    }

    private interface Extras {
        List<ObservRecord> build(String trace, String run);
    }

    /**
     * 单臂构造：RUN（终态＝末跳状态，保证轨迹闭合）＋ STEP 连续序号 ＋ STATE（序号＝跳数）＋ 该臂附加轨。
     * 状态与失败码全部取在册封闭枚举名（{@code WorkflowStage}／{@code WorkflowRunState}／
     * {@code WorkflowFailureCode}），禁自造。
     */
    private static List<ObservRecord> arm(String seed, Object[][] hops, String runState, Extras extras) {
        String trace = hex32("d74-matrix-" + seed);
        String run = "WFR-" + hex32("d74-matrix-run-" + seed);
        List<ObservRecord> out = new ArrayList<>();
        long total = 0L;
        for (Object[] h : hops) {
            total += (Long) h[1];
        }
        out.add(new ObservRecord(ObservTrack.RUN, trace, ObservTraceAxis.DIRECT, run, TENANT, USER,
                "AUTHZ>" + ((String) hops[hops.length - 1][0]).split("/")[0], total,
                ObservRecord.NO_SEQUENCE, (String) hops[hops.length - 1][2],
                ObservRecord.NO_FAILURE, true, true));
        int seq = 1;
        for (Object[] h : hops) {
            out.add(new ObservRecord(ObservTrack.STEP, trace, ObservTraceAxis.DIRECT, run, TENANT,
                    ObservRecord.NO_ID, (String) h[0], (Long) h[1], seq, (String) h[2], (String) h[3],
                    true, true));
            seq++;
        }
        out.add(new ObservRecord(ObservTrack.STATE, trace, ObservTraceAxis.DIRECT, run, TENANT, USER,
                "AUDIT", total, hops.length, runState,
                hops[hops.length - 1][3] == ObservRecord.NO_FAILURE
                        ? ObservRecord.NO_FAILURE : (String) hops[hops.length - 1][3], true, true));
        out.addAll(extras.build(trace, run));
        return out;
    }

    /** 工具台账轨取样（在册 {@code ToolExecutionRecord} 分量形制）。 */
    private static ObservRecord tool(String trace, String run, String toolName, long millis,
                                     int attempt, String status, String failure) {
        return new ObservRecord(ObservTrack.TOOL, trace, ObservTraceAxis.DIRECT, run, TENANT,
                ObservRecord.NO_ID, toolName, millis, attempt, status, failure, true, true);
    }

    /** 路由决策轨取样（无耗时轴、无序数轴）。 */
    private static ObservRecord route(String trace, String run, String branch, int seq, String verdict) {
        return new ObservRecord(ObservTrack.ROUTE, trace, ObservTraceAxis.DIRECT, ObservRecord.NO_ID,
                TENANT, ObservRecord.NO_ID, branch, ObservRecord.NO_DURATION, ObservRecord.NO_SEQUENCE,
                verdict, ObservRecord.NO_FAILURE, true, true);
    }

    /** 审批单轨取样（无耗时轴，状态取 {@code TicketDraftStatus} 名）。 */
    private static ObservRecord approval(String trace, String run, String approvalId, int seq,
                                         String status, String failure) {
        return new ObservRecord(ObservTrack.APPROVAL, trace, ObservTraceAxis.DIRECT, ObservRecord.NO_ID,
                TENANT, ObservRecord.NO_ID, approvalId, ObservRecord.NO_DURATION,
                ObservRecord.NO_SEQUENCE, status, failure, true, true);
    }

    /** 工单草稿轨取样（二跳轴，TraceId 落空串）。 */
    private static ObservRecord draft(String trace, String run, String draftId, int seq, String status) {
        return new ObservRecord(ObservTrack.DRAFT, "", ObservTraceAxis.BRIDGE, run, TENANT,
                ObservRecord.NO_ID, draftId, ObservRecord.NO_DURATION, ObservRecord.NO_SEQUENCE,
                status, ObservRecord.NO_FAILURE, true, true);
    }

    // ---------- 变异工具（每条只动一个轴） ----------

    private interface Mutation {
        List<ObservRecord> apply(List<ObservRecord> records);
    }

    private static List<ObservRecord> mutateA(Mutation mutation) {
        List<ObservRecord> all = new ArrayList<>();
        all.addAll(mutation.apply(traceA()));
        all.addAll(traceB());
        return all;
    }

    private static List<ObservRecord> withB(Mutation mutation) {
        List<ObservRecord> all = new ArrayList<>();
        all.addAll(traceA());
        all.addAll(mutation.apply(traceB()));
        return all;
    }

    private static ObservRecord withTenant(ObservRecord r, String tenant) {
        return new ObservRecord(r.track(), r.traceId(), r.axis(), r.runId(), tenant, r.userId(),
                r.stepName(), r.elapsedMillis(), r.sequence(), r.statusCode(), r.failureCode(),
                r.identityFromServer(), r.summaryMasked());
    }

    private static ObservRecord withUser(ObservRecord r, String user) {
        return new ObservRecord(r.track(), r.traceId(), r.axis(), r.runId(), r.tenantId(), user,
                r.stepName(), r.elapsedMillis(), r.sequence(), r.statusCode(), r.failureCode(),
                r.identityFromServer(), r.summaryMasked());
    }

    private static ObservRecord withSequence(ObservRecord r, int sequence) {
        return new ObservRecord(r.track(), r.traceId(), r.axis(), r.runId(), r.tenantId(), r.userId(),
                r.stepName(), r.elapsedMillis(), sequence, r.statusCode(), r.failureCode(),
                r.identityFromServer(), r.summaryMasked());
    }

    private static ObservRecord untrust(ObservRecord r) {
        return new ObservRecord(r.track(), r.traceId(), r.axis(), r.runId(), r.tenantId(), r.userId(),
                r.stepName(), r.elapsedMillis(), r.sequence(), r.statusCode(), r.failureCode(),
                false, r.summaryMasked());
    }
}
