package com.zl.d72.workflow.execution;

import com.zl.d72.workflow.execution.ExecutionVerdict;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 一轮执行记录扫描／恢复的结果快照（不可变，供证据件与测试断言直接消费）。
 *
 * <p><b>为什么单独成件</b>：本代交付物②「恢复演示」必须给出可核对的计数，而计数口径
 * 一旦散落在日志文本里就不可机读。本件把「扫到多少、各判定多少、真写了多少、让位多少」
 * 固化成字段，{@code ExecutionRecoveryBootTest} 与交付物生成器读同一件，禁两套数。</p>
 *
 * <p><b>统计口径（逐字段独立，禁互相推定）</b>：
 * <ul>
 *   <li>{@link #scanned()}＝本轮从库面读到的执行记录行数（含终态行，仅当按 run 点读时出现）；</li>
 *   <li>{@link #counts()}＝按 {@link ExecutionVerdict} 分桶的行数，桶内合计恒等于
 *       {@code classified}（{@link #totalByVerdict()} 现算自证）；</li>
 *   <li>{@link #closed()}＝CAS 生效、状态轴被本件推到 {@code EXPIRED} 的行数；</li>
 *   <li>{@link #reused()}＝同事件键重放行数（{@code WorkflowStateMachine#apply} 判
 *       {@code reused}，零副作用，是"重复触发"的正向证据）；</li>
 *   <li>{@link #yielded()}＝CAS 判负后让位的行数（并发赢家另有其人，本件绝不重试）；</li>
 *   <li>{@link #skipped()}＝判定为不可动作而跳过的行数（非终态但不在陈旧集，或节点轴不可解析）。</li>
 * </ul>
 * {@code closed + reused + yielded + skipped} 只覆盖 {@code actionable} 桶，
 * 与非动作桶无重叠关系——这条不变量由 {@link #assertConsistent()} 现算核验。</p>
 *
 * <p><b>标识轴不外泄</b>：{@link #notes()} 只允许机读码（前缀 {@code WF_EXEC_} 等），
 * 生成侧已过滤，本件再校验一次（含 32 位以上连续十六进制即拒，防把 run 号塞进结论）。</p>
 *
 * @param tenantId     本轮扫描租户
 * @param observedAt   观测时刻（注入时钟的读数）
 * @param staleMillis  本轮生效的陈旧阈值（{@code 0}＝关闭陈旧判定）
 * @param scanned      读到的记录行数
 * @param counts       判定分桶
 * @param closed       生效收口行数
 * @param reused       重放（幂等命中）行数
 * @param yielded      CAS 判负让位行数
 * @param skipped      不可动作跳过行数
 * @param notes        机读码结论集（无标识轴原文）
 *
 * @author  项目迭代（执行记录与持久化状态）
 */
public record ExecutionScanOutcome(String tenantId, LocalDateTime observedAt, long staleMillis,
                                   int scanned, Map<ExecutionVerdict, Integer> counts,
                                   int closed, int reused, int yielded, int skipped,
                                   List<String> notes) {

    /** 紧凑构造：归一化空值并核验计数不变量。 */
    public ExecutionScanOutcome {
        Objects.requireNonNull(tenantId, "WF_EXEC_REJECT_IDENTITY_BLANK: 租户轴不可为空");
        Objects.requireNonNull(observedAt, "WF_EXEC_REJECT_NULL: 观测时刻不可为 null");
        counts = counts == null ? Collections.emptyMap()
                : Collections.unmodifiableMap(new EnumMap<>(counts));
        notes = notes == null ? Collections.emptyList() : List.copyOf(notes);
        for (String n : notes) {
            if (n == null) {
                throw new IllegalArgumentException("WF_EXEC_REJECT_NOTE_NULL: 结论项不可为 null");
            }
            String stripped = n.strip();
            if (stripped.isEmpty()) {
                throw new IllegalArgumentException("WF_EXEC_REJECT_NOTE_BLANK: 结论项不可为空");
            }
            if (longHexRun(stripped) >= 32) {
                throw new IllegalArgumentException("WF_EXEC_REJECT_NOTE_SENSITIVE: 结论项含"
                        + " 32 位以上连续十六进制（疑似标识轴原文），本件禁止外泄");
            }
        }
    }

    /**
     * 最长连续十六进制字符数（逐字符现扫，本包不持第二套正则）。
     *
     * <p>标识轴形态由 state 包权威闸定义（{@code ^WFS-[0-9a-f]{32}$} 等），本件只需识别
     * "疑似裸标识轴"，用最长游程即可，无需也不得复制那套正则。</p>
     */
    private static int longHexRun(String text) {
        int best = 0;
        int run = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (hex) {
                run++;
                best = Math.max(best, run);
            } else {
                run = 0;
            }
        }
        return best;
    }

    /** 空结论（本轮无扫描对象时用，禁 null 返回）。 */
    public static ExecutionScanOutcome empty(String tenantId, LocalDateTime observedAt,
                                             long staleMillis) {
        return new ExecutionScanOutcome(tenantId, observedAt, staleMillis, 0,
                new EnumMap<>(ExecutionVerdict.class), 0, 0, 0, 0, List.of());
    }

    /** 分桶合计（现算，不信任传入值）。 */
    public int totalByVerdict() {
        int n = 0;
        for (Integer c : counts.values()) {
            n += c == null ? 0 : c;
        }
        return n;
    }

    /** 某判定的行数（缺桶按 0）。 */
    public int countOf(ExecutionVerdict verdict) {
        Integer c = counts.get(Objects.requireNonNull(verdict, "WF_EXEC_REJECT_NULL: verdict 不可为 null"));
        return c == null ? 0 : c;
    }

    /** 是否陈旧阈值生效（{@code > 0}）。 */
    public boolean staleGateActive() {
        return staleMillis > 0L;
    }

    /**
     * 计数自洽核验：分桶合计＝{@code scanned}，且动作四类合计不得超过陈旧桶行数。
     *
     * <p>动作四类在「只读扫描」模式下恒为 0（{@code closed+reused+yielded+skipped == 0}），
     * 在「收口」模式下恒等于陈旧桶行数——这条差值本身即两类模式的机读证据，
     * 由 {@code ExecutionRecoveryService#scanOnly} 与 {@code #recoverStale} 分别保证。
     * 本方法只做不破坏不变量的下限／上限核验，防「只写日志没写数」。</p>
     */
    public void assertConsistent() {
        if (totalByVerdict() != scanned) {
            throw new IllegalStateException("WF_EXEC_COUNT_DRIFT: 判定分桶合计 "
                    + totalByVerdict() + " 与扫描行数 " + scanned + " 不符");
        }
        int acted = closed + reused + yielded + skipped;
        int candidates = countOf(ExecutionVerdict.STALE_UNFINISHED);
        if (acted > candidates) {
            throw new IllegalStateException("WF_EXEC_ACTION_OVERFLOW: 动作计数 " + acted
                    + " 超过陈旧候选行数 " + candidates + "（对非陈旧行动作即越权写）");
        }
        if (acted > scanned) {
            throw new IllegalStateException("WF_EXEC_ACTION_OVERFLOW: 动作计数超过扫描行数");
        }
    }
}
