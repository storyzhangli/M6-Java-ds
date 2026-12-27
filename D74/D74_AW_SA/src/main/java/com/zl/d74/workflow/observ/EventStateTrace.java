package com.zl.d74.workflow.observ;

import com.zl.d74.workflow.observ.ObservTrack;
import com.zl.d74.workflow.observ.WorkflowObservationLedger;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 事件／状态轨迹（当日交付物②的生成件）。
 *
 * <p><b>是什么</b>：把同一 TraceId 下的步骤落账（{@link ObservTrack#STEP}）与状态落账
 * （{@link ObservTrack#STATE}）折叠成一条有序 hop 序列，每跳记录
 * 「序号｜事件种类｜步骤名｜迁移前态｜迁移后态｜耗时｜结论码｜失败码」，
 * 并判定四件事：序号连续、状态衔接、终态与运行台账同值、耗时轴有无。</p>
 *
 * <p><b>与 {@link WorkflowObservationLedger} 的分工</b>：账做的是<b>跨轨</b>关联（横向），
 * 本件做的是<b>单轨内时序</b>（纵向）。两者判据不重叠，故当日物①②不会互相抄数。</p>
 *
 * <p><b>封闭约定</b>：hop 序号从 1 起（对齐 {@code MainlineStepRecord#seq()}＝{@code index+1}
 * 与库列 {@code step_seq}）；{@code fromState} 首跳固定为 {@link #ORIGIN}；状态码一律用在册
 * 机读码原形（{@code WorkflowRunState}／{@code WorkflowStage} 的 {@code name()}），禁中文别名。</p>
 */
public final class EventStateTrace {

    /** 首跳的迁移前态占位（流程尚未开始，非状态枚举值）。 */
    public static final String ORIGIN = "ORIGIN";

    /** 无耗时观测占位（与 0 ms 严格区分）。 */
    public static final long NO_MS = ObservRecord.NO_DURATION;

    /** 一跳事件。 */
    public record Hop(int seq,
                      String eventKind,
                      String stepName,
                      String fromState,
                      String toState,
                      long elapsedMillis,
                      String verdictCode,
                      String failureCode) {

        /** 无结论码占位。 */
        public static final String NO_VERDICT = "";

        public Hop {
            Objects.requireNonNull(eventKind, "WF_OBS_REJECT_EVENT_KIND: eventKind 不可为 null");
            if (seq < 1) {
                throw new IllegalArgumentException("WF_OBS_REJECT_HOP_SEQ: hop 序号必须 >= 1，实=" + seq);
            }
            if (stepName == null || stepName.isBlank()) {
                throw new IllegalArgumentException("WF_OBS_REJECT_HOP_STEP: 步骤名不可为空，seq=" + seq);
            }
            if (fromState == null || fromState.isBlank()) {
                throw new IllegalArgumentException("WF_OBS_REJECT_HOP_FROM: 迁移前态不可为空，seq=" + seq);
            }
            if (toState == null || toState.isBlank()) {
                throw new IllegalArgumentException("WF_OBS_REJECT_HOP_TO: 迁移后态不可为空，seq=" + seq);
            }
            if (elapsedMillis < 0 && elapsedMillis != NO_MS) {
                throw new IllegalArgumentException("WF_OBS_REJECT_HOP_MS: 耗时非法，实=" + elapsedMillis);
            }
            verdictCode = verdictCode == null ? NO_VERDICT : verdictCode;
            failureCode = failureCode == null ? ObservRecord.NO_FAILURE : failureCode;
        }

        /** 该跳是否失败。 */
        public boolean failed() {
            return !ObservRecord.NO_FAILURE.equals(failureCode);
        }
    }

    private final String traceId;
    private final List<Hop> hops;
    private final String terminalFromRun;

    private EventStateTrace(String traceId, List<Hop> hops, String terminalFromRun) {
        this.traceId = Objects.requireNonNull(traceId, "WF_OBS_REJECT_TRACE: traceId 不可为 null");
        this.hops = List.copyOf(hops);
        this.terminalFromRun = terminalFromRun;
    }

    /** 由 hop 列表直接建轨迹（终态轴不参与，仅判时序结构）。 */
    public static EventStateTrace of(String traceId, List<Hop> hops) {
        if (hops == null || hops.isEmpty()) {
            throw new IllegalArgumentException("WF_OBS_REJECT_EMPTY_TRACE: 轨迹不得为空集，TraceId=" + traceId);
        }
        return new EventStateTrace(traceId, hops, "");
    }

    /**
     * 由可观测账折叠出轨迹。
     *
     * <p>取该 TraceId 的 STEP 轨记录按 {@code step_seq} 升序成跳；{@code fromState} 取前一跳的
     * {@code toState}；末跳之后若存在 RUN 轨记录，其状态码作为终态对照轴。</p>
     */
    public static EventStateTrace fromLedger(String traceId, WorkflowObservationLedger ledger) {
        Objects.requireNonNull(ledger, "WF_OBS_REJECT_LEDGER: ledger 不可为 null");
        List<ObservRecord> steps = new ArrayList<>(ledger.recordsOf(traceId, ObservTrack.STEP));
        steps.sort((a, b) -> Integer.compare(a.sequence(), b.sequence()));
        List<Hop> hops = new ArrayList<>();
        String prev = ORIGIN;
        for (ObservRecord r : steps) {
            hops.add(new Hop(r.sequence(), "STEP_APPEND", r.stepName(), prev, r.statusCode(),
                    r.elapsedMillis(), "", r.failureCode()));
            prev = r.statusCode();
        }
        if (hops.isEmpty()) {
            // 无步骤轨时退化到状态轨单跳（状态轨允许改写，一行为一跳终态），禁产出空轨迹
            List<ObservRecord> states = new ArrayList<>(ledger.recordsOf(traceId, ObservTrack.STATE));
            states.sort((a, b) -> Integer.compare(a.sequence(), b.sequence()));
            for (ObservRecord r : states) {
                hops.add(new Hop(Math.max(1, r.hasSequence() ? r.sequence() : 1), "STATE_CAS",
                        r.stepName(), prev, r.statusCode(), ObservRecord.NO_DURATION, "", r.failureCode()));
                prev = r.statusCode();
            }
        }
        if (hops.isEmpty()) {
            throw new IllegalArgumentException("WF_OBS_REJECT_EMPTY_TRACE: TraceId " + traceId
                    + " 既无 STEP 轨也无 STATE 轨记录，无法折叠轨迹");
        }
        String terminal = "";
        for (ObservRecord r : ledger.recordsOf(traceId, ObservTrack.RUN)) {
            terminal = r.statusCode();
        }
        return new EventStateTrace(traceId, hops, terminal);
    }

    public String traceId() {
        return traceId;
    }

    public List<Hop> hops() {
        return hops;
    }

    /** RUN 轨终态（无 RUN 轨记录时为空串）。 */
    public String terminalFromRun() {
        return terminalFromRun;
    }

    /** 末跳的迁移后态。 */
    public String lastState() {
        return hops.get(hops.size() - 1).toState();
    }

    /**
     * 结构性异常清单（空表＝轨迹闭合）。
     *
     * <p>四类：序号断号或重复、状态不衔接、终态与运行台账不同值、含失败码之后仍出现无失败的成功跳
     * （后者属可解释形制，计入 {@link #warnings()} 而非异常）。</p>
     */
    public List<String> anomalies() {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < hops.size(); i++) {
            Hop h = hops.get(i);
            if (h.seq() != i + 1) {
                out.add("序号断号：第 " + (i + 1) + " 跳的 seq=" + h.seq());
            }
            if (i == 0 && !ORIGIN.equals(h.fromState())) {
                out.add("首跳迁移前态应为 " + ORIGIN + "，实=" + h.fromState());
            }
            if (i > 0) {
                String expect = hops.get(i - 1).toState();
                if (!expect.equals(h.fromState())) {
                    out.add("状态不衔接：第 " + (i + 1) + " 跳 from=" + h.fromState() + "，上一跳 to=" + expect);
                }
            }
        }
        if (!terminalFromRun.isEmpty() && !terminalFromRun.equals(lastState())) {
            out.add("终态与 RUN 轨不同值：轨迹末态=" + lastState() + "，运行台账=" + terminalFromRun);
        }
        return out;
    }

    /** 可解释形制（不计入异常，但交付物须登记）。 */
    public List<String> warnings() {
        List<String> out = new ArrayList<>();
        boolean seenFailure = false;
        for (Hop h : hops) {
            if (h.failed()) {
                seenFailure = true;
            } else if (seenFailure) {
                out.add("失败码出现在第 " + h.seq() + " 跳之前，其后仍有无失败跳（恢复后继续，属在册形制）");
                break;
            }
        }
        return out;
    }

    /** 轨迹是否闭合（无结构性异常）。 */
    public boolean closed() {
        return anomalies().isEmpty();
    }

    /** 耗时合计（无耗时轴跳不计入）。 */
    public long totalElapsedMillis() {
        long sum = 0L;
        for (Hop h : hops) {
            if (h.elapsedMillis() != NO_MS) {
                sum += h.elapsedMillis();
            }
        }
        return sum;
    }

    /** 轨迹表头。 */
    public static String headerRow() {
        return "| seq | 事件种类 | 步骤名称 | 迁移前态 | 迁移后态 | 耗时 | 结论码 | 失败码 |";
    }

    /** 轨迹表分隔行。 */
    public static String separatorRow() {
        return "| --- | --- | --- | --- | --- | --- | --- | --- |";
    }

    /** 渲染轨迹表（含合计行）。 */
    public String renderTable() {
        StringBuilder sb = new StringBuilder();
        sb.append(headerRow()).append('\n').append(separatorRow()).append('\n');
        for (Hop h : hops) {
            sb.append("| ").append(h.seq())
                    .append(" | ").append(h.eventKind())
                    .append(" | ").append(h.stepName())
                    .append(" | ").append(h.fromState())
                    .append(" | ").append(h.toState())
                    .append(" | ").append(h.elapsedMillis() == NO_MS ? "无耗时轴" : h.elapsedMillis() + " ms")
                    .append(" | ").append(h.verdictCode().isEmpty() ? "—" : h.verdictCode())
                    .append(" | ").append(h.failed() ? "`" + h.failureCode() + "`" : "—")
                    .append(" |\n");
        }
        sb.append("\n- 跳数＝").append(hops.size())
                .append("，耗时合计＝").append(totalElapsedMillis()).append(" ms")
                .append("，轨迹末态＝").append(lastState())
                .append("，RUN 轨终态＝").append(terminalFromRun.isEmpty() ? "无 RUN 轨" : terminalFromRun)
                .append("，闭合＝").append(closed() ? "HELD" : "DRIFT").append('\n');
        for (String a : anomalies()) {
            sb.append("  - 异常：").append(a).append('\n');
        }
        for (String w : warnings()) {
            sb.append("  - 形制：").append(w).append('\n');
        }
        return sb.toString();
    }

    /**
     * Mermaid 轨迹图（线级 §8：仅用 {@code graph TD}，节点文本用英文半角双引号，禁 HTML 标签）。
     */
    public String renderMermaid() {
        StringBuilder sb = new StringBuilder();
        sb.append("```mermaid\ngraph TD\n");
        for (Hop h : hops) {
            sb.append("  H").append(h.seq()).append("[\"")
                    .append(h.seq()).append(' ').append(h.stepName()).append(" -> ").append(h.toState())
                    .append("\"]\n");
        }
        for (int i = 1; i < hops.size(); i++) {
            sb.append("  H").append(i).append(" --> H").append(i + 1).append('\n');
        }
        sb.append("```\n");
        return sb.toString();
    }
}
