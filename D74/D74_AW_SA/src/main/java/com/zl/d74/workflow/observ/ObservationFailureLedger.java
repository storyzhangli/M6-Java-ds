package com.zl.d74.workflow.observ;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.zl.d74.workflow.observ.ObservTrack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 观测失败台账（R1 新增，任务书 P0-1 附加要求"记录并显式提示，禁静默吞掉"）。
 *
 * <p><b>是什么</b>：观测装配过程中任何"取不到数／取到半截数"的事实，都落成一行
 * {@link Degradation} 记录并可机读计数，同时按 WARN 级落日志。它是观测面自己的
 * 故障账，不参与业务判定——业务表写读是否受影响由 {@code RI 真实接入族} 断言。</p>
 *
 * <p><b>为什么必须显式建账而不是 catch 后 return</b>：{@link RuntimeObservationAdapter}
 * 要读九个来源（八张库表＋两份 JSONL 台账），任何一个来源缺失（表不存在、台账文件未生成、
 * 行形制不符）时，若静默跳过，交付物上的"九轨"就会悄悄变成"七轨"，
 * 而这恰恰是任务书要修的原始缺口——账面齐全、实际没接线。显式台账使"缺哪一轨、
 * 为什么缺"成为可断言、可进交付物的数据（AC-R1-5 的"缺失原因"字段即取自本账）。</p>
 *
 * <p><b>机读码纪律</b>：本账码名统一前缀 {@code WF_OBS_DEGRADED_}，与观测判定码
 * {@code WF_OBS_REJECT_*}（违约即拒）区分：DEGRADED 表示"数据面不完整"，
 * 属可运行但需告警的状态；REJECT 表示"调用方给的东西不合契约"，属拒绝状态。</p>
 *
 * @author 项目迭代（R1：可观测性真实运行接入与安全整改）
 */
public final class ObservationFailureLedger {

    private static final Logger LOG = LoggerFactory.getLogger(ObservationFailureLedger.class);

    /** 观测装配的降级事实（封闭 5 枚，禁第 6 枚）。 */
    public enum Degradation {

        /** 来源整体缺失：库表不存在／台账文件未生成／仓储未装配。 */
        SOURCE_ABSENT("WF_OBS_DEGRADED_SOURCE_ABSENT", "来源缺失"),

        /** 来源在但按关联键取回空行：该轨在本实例上确实无记录（与"未接线"区分开）。 */
        ROWS_EMPTY("WF_OBS_DEGRADED_ROWS_EMPTY", "关联键零行"),

        /** 行取到但关联轴不符（如直轴行缺 trace_id）：该轨被跳过并计数。 */
        AXIS_MISMATCH("WF_OBS_DEGRADED_AXIS_MISMATCH", "关联轴不符"),

        /** 行取到但契约字段缺失（状态为空／租户为空），无法构成合法观测记录。 */
        FIELD_MISSING("WF_OBS_DEGRADED_FIELD_MISSING", "契约字段缺失"),

        /** 读取本身抛异常（含台账 JSON 解析失败）：异常名只落简单类名，禁落原始报文。 */
        READ_ERROR("WF_OBS_DEGRADED_READ_ERROR", "读取异常");

        private final String machineCode;
        private final String cnLabel;

        Degradation(String machineCode, String cnLabel) {
            this.machineCode = machineCode;
            this.cnLabel = cnLabel;
        }

        public String machineCode() {
            return machineCode;
        }

        public String cnLabel() {
            return cnLabel;
        }
    }

    /** 单条降级记录（封闭 record，禁无约束 Map）。 */
    public record Entry(Degradation degradation, ObservTrack track, String detail) {

        /** 无来源轨（跨轨事实）占位轨名，避免用 null 表达"没有轨"。 */
        public static final String NO_TRACK_DETAIL = "—";

        public Entry {
            Objects.requireNonNull(degradation, "WF_OBS_REJECT_TRACK: degradation 不可为 null");
            detail = detail == null || detail.isBlank() ? NO_TRACK_DETAIL : detail;
        }

        /** Markdown 行（交付物用）。 */
        public String toRow() {
            return "| " + (track == null ? "跨轨" : track.cnLabel())
                    + " | `" + degradation.machineCode() + "`"
                    + " | " + degradation.cnLabel()
                    + " | " + detail + " |";
        }
    }

    private final List<Entry> entries = new ArrayList<>();
    private final Map<Degradation, Integer> hits = new EnumMap<>(Degradation.class);

    private ObservationFailureLedger() {
        for (Degradation d : Degradation.values()) {
            hits.put(d, 0);
        }
    }

    public static ObservationFailureLedger create() {
        return new ObservationFailureLedger();
    }

    /**
     * 记一条降级事实并按 WARN 落日志。
     *
     * <p>日志只落机读码＋轨名＋受控 detail：detail 由调用方负责已净化
     * （异常仅取简单类名，禁异常 message 原文——异常原文可能含 SQL 与参数）。</p>
     */
    public ObservationFailureLedger record(Degradation degradation, ObservTrack track, String detail) {
        Objects.requireNonNull(degradation, "WF_OBS_REJECT_TRACK: degradation 不可为 null");
        entries.add(new Entry(degradation, track, detail));
        hits.merge(degradation, 1, Integer::sum);
        LOG.warn("观测降级：码={}，轨={}，明细={}", degradation.machineCode(),
                track == null ? "跨轨" : track.name(), Entry.NO_TRACK_DETAIL.equals(detail) ? "—" : detail);
        return this;
    }

    /** 降级记录（插入序）。 */
    public List<Entry> entries() {
        return Collections.unmodifiableList(new ArrayList<>(entries));
    }

    /** 五码计数（恒建行，缺位记 0，使"零降级"与"未统计"可区分）。 */
    public Map<Degradation, Integer> hits() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(hits));
    }

    public int size() {
        return entries.size();
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    /** 是否存在"来源整体缺失／读取异常"这两类硬降级（真接入验收据此判红）。 */
    public boolean hasBlockingAbsence() {
        return hits.get(Degradation.SOURCE_ABSENT) > 0 || hits.get(Degradation.READ_ERROR) > 0;
    }

    /** 汇总行（交付物头部用）。 */
    public String summary() {
        StringBuilder sb = new StringBuilder("降级 ").append(entries.size()).append(" 条（");
        boolean first = true;
        for (Map.Entry<Degradation, Integer> e : hits.entrySet()) {
            if (e.getValue() == 0) {
                continue;
            }
            if (!first) {
                sb.append('、');
            }
            sb.append(e.getKey().cnLabel()).append(' ').append(e.getValue());
            first = false;
        }
        return sb.append(first ? "无" : "").append("）").toString();
    }
}
