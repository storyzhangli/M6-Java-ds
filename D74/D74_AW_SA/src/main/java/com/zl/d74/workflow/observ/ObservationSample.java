package com.zl.d74.workflow.observ;

import com.zl.d74.workflow.observ.ObservFinding;
import com.zl.d74.workflow.observ.ObservSource;
import com.zl.d74.workflow.observ.ObservTrack;
import com.zl.d74.workflow.observ.WorkflowObservationLedger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 单流程实例的可观测样例（当日交付物①的生成件）。
 *
 * <p><b>是什么</b>：把 {@link WorkflowObservationLedger} 里某一个 TraceId 桶的全部观测记录，
 * 渲染成一段自证式的 Markdown——表头逐列对应主题要求的四项字段
 * （TraceId／步骤名称／耗时／状态）与安全审计字段（租户／用户／身份来源／脱敏态），
 * 末尾附该实例的十键判定行。交付物由测试运行时现算落盘，禁手抄（线级 §1.2）。</p>
 *
 * <p><b>为什么单独成件而不是让测试直接拼字符串</b>：形制必须唯一。三件当日物里
 * 样例、轨迹、审计册共用同一套表头与渲染序，散在测试里写会随用例增删漂移。</p>
 */
public final class ObservationSample {

    /** 样例表头（与 {@link ObservRecord#toRow()} 列序逐字同序，结构闸族断言；R1 末列增"来源"）。 */
    public static final List<String> COLUMNS = List.of("轨", "TraceId", "run", "步骤名称",
            "耗时", "序号", "状态", "失败码", "身份来源", "脱敏", "租户", "用户", "来源");

    private final String traceId;
    private final WorkflowObservationLedger ledger;
    private final List<ObservRecord> records;

    private ObservationSample(String traceId, WorkflowObservationLedger ledger) {
        this.traceId = Objects.requireNonNull(traceId, "WF_OBS_REJECT_TRACE: traceId 不可为 null");
        this.ledger = Objects.requireNonNull(ledger, "WF_OBS_REJECT_LEDGER: ledger 不可为 null");
        this.records = ledger.recordsOf(traceId);
        if (records.isEmpty()) {
            throw new IllegalArgumentException("WF_OBS_REJECT_EMPTY_SAMPLE: TraceId " + traceId
                    + " 在账内零记录，禁产出空样例（空样例会被误读为「该实例无观测」）");
        }
    }

    /** 取该 TraceId 桶建样例。 */
    public static ObservationSample of(String traceId, WorkflowObservationLedger ledger) {
        return new ObservationSample(traceId, ledger);
    }

    public String traceId() {
        return traceId;
    }

    public List<ObservRecord> records() {
        return records;
    }

    /** 该实例命中的轨（声明序）。 */
    public List<ObservTrack> tracksCovered() {
        List<ObservTrack> out = new ArrayList<>();
        for (ObservTrack t : ObservTrack.values()) {
            if (ledger.tracksOf(traceId).contains(t)) {
                out.add(t);
            }
        }
        return out;
    }

    /**
     * 该实例的来源分布（枚举全列在场，缺位记 {@code 0}）。R1 交付物据此分栏，
     * 使"真实面到底有没有数据"成为可核对事实，而非靠正文措辞担保。
     */
    public Map<ObservSource, Integer> sourceBreakdown() {
        Map<ObservSource, Integer> out = new java.util.EnumMap<>(ObservSource.class);
        for (ObservSource s : ObservSource.values()) {
            out.put(s, 0);
        }
        for (ObservRecord r : records) {
            out.merge(r.source(), 1, Integer::sum);
        }
        return java.util.Collections.unmodifiableMap(out);
    }

    /** 该实例是否全部出自真实链路（夹具混入即为假，返 false 而不抛）。 */
    public boolean runtimeOnly() {
        for (ObservRecord r : records) {
            if (!r.fromRealPipeline()) {
                return false;
            }
        }
        return true;
    }

    /** 该实例的阻断级发现（空表＝一致）。 */    public List<ObservFinding> blockFindings() {
        List<ObservFinding> out = new ArrayList<>();
        for (ObservFinding f : ledger.findings()) {
            if (f.severity() == ObservFinding.Severity.BLOCK && traceId.equals(f.traceId())) {
                out.add(f);
            }
        }
        return out;
    }

    /** 表头行（Markdown）。 */
    public static String headerRow() {
        return "| " + String.join(" | ", COLUMNS) + " |";
    }

    /** 分隔行。 */
    public static String separatorRow() {
        return "| --- ".repeat(COLUMNS.size()) + "|";
    }

    /** 汇总索引行：TraceId｜轨覆盖｜记录数｜耗时合计｜终态｜一致性。 */
    public String indexRow() {
        long totalMs = 0L;
        boolean anyDuration = false;
        String terminal = "—";
        for (ObservRecord r : records) {
            if (r.hasDuration()) {
                totalMs += r.elapsedMillis();
                anyDuration = true;
            }
            if (r.track() == ObservTrack.RUN) {
                terminal = r.statusCode();
            }
        }
        return "| `" + traceId + "` | " + tracksCovered().size() + "／" + ObservTrack.values().length
                + " | " + records.size()
                + " | " + (anyDuration ? totalMs + " ms" : "无耗时观测")
                + " | " + terminal
                + " | " + (blockFindings().isEmpty() ? "HELD" : "DRIFT") + " |";
    }

    /**
     * 渲染该实例的完整样例块。
     *
     * @param title 小节标题（含用例号，由测试侧传入，禁本件自造编号）
     */
    public String renderBlock(String title) {
        StringBuilder sb = new StringBuilder();
        sb.append("### ").append(title).append("｜TraceId `").append(traceId).append("`\n\n");
        sb.append(headerRow()).append('\n');
        sb.append(separatorRow()).append('\n');
        for (ObservRecord r : records) {
            sb.append(r.toRow()).append('\n');
        }
        sb.append('\n');
        sb.append("- 轨覆盖：").append(describeCoverage()).append('\n');
        sb.append("- 判定行：`").append(renderVerdicts()).append("`\n");
        if (blockFindings().isEmpty()) {
            sb.append("- 阻断级发现：无（该实例跨轨关联与审计面 HELD）\n");
        } else {
            sb.append("- 阻断级发现 ").append(blockFindings().size()).append(" 条：\n");
            for (ObservFinding f : blockFindings()) {
                sb.append("  - `").append(f.code().machineCode()).append("` ")
                        .append(f.track().cnLabel()).append('：').append(f.detail()).append('\n');
            }
        }
        return sb.toString();
    }

    /** 十键判定串（与 {@link WorkflowObservationLedger#verdicts()} 同序同值）。 */
    public String renderVerdicts() {
        Map<String, String> v = ledger.verdicts();
        List<String> parts = new ArrayList<>();
        for (String key : WorkflowObservationLedger.VERDICT_KEYS) {
            parts.add(key + '=' + v.get(key));
        }
        return String.join("；", parts);
    }

    private String describeCoverage() {
        List<ObservTrack> covered = tracksCovered();
        List<String> names = new ArrayList<>();
        for (ObservTrack t : covered) {
            names.add(t.cnLabel() + "（" + t.traceAxis().cnLabel() + "）");
        }
        List<String> missing = new ArrayList<>();
        for (ObservTrack t : ObservTrack.values()) {
            if (!covered.contains(t)) {
                missing.add(t.cnLabel());
            }
        }
        return String.join("＋", names)
                + (missing.isEmpty() ? "（全覆盖 9／9）" : "；未覆盖：" + String.join("／", missing));
    }
}
