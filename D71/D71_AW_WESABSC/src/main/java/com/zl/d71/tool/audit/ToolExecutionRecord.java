package com.zl.d71.tool.audit;

import com.zl.d71.tool.audit.ToolCallLedgerEntry;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工具<b>执行记录</b>行（ 新增，§4 裁决三）——15 列，与 21 列权威台账<b>物理分文件</b>。
 *
 * <p>存在理由：一次调用在开了重试后可能包含 N 次端口尝试，而 21 列台账的
 * {@code elapsedMillis/resultCount} 只能表达"一个结果"。若在台账上追加列即违反
 * I5（21 列与四封闭枚举不扩，属 L1）；另立一份观测件既能记录 attempt/backoff/faultKind
 * 轴，又不碰权威面。范式直接沿用 D52 的 {@code TicketApprovalLedger}
 * （"另立物理分文件 + 写失败返 false + 不改权威台账"）。</p>
 *
 * <p><b>权威性次序（务必照此解读，禁颠倒）</b>：21 列 {@code tool-ledger.jsonl} 是
 * <b>唯一权威</b>；本件是<b>观测副本</b>。二者以 {@code traceId} 关联，同 traceId 的
 * {@code finalStatus}/{@code finalReasonCode} 必须与权威台账的 {@code status}/{@code reasonCode}
 * 一致——不一致即为缺陷（跨文件逐 traceId 对账的可执行断言见
 * {@code ToolExecRecordLedgerTest} 的 L-11 臂，§4 裁决三原文）。</p>
 *
 * <p><b>字段命名的一处刻意偏离</b>：任务书写的是 {@code faultCode}，本件取
 * {@code faultKind}。理由：本列承载的是 {@code ToolFailureKind}（Java 侧分类），
 * 而"码（code）"在本仓已被 {@link ToolCallLedgerEntry#reasonCode()}（对外 12 码）占用；
 * 若两列都叫 code 会诱导读者把内部分类当对外码（违反 §5.1「不是新码」纪律）。
 * 偏离已登记 -A06。</p>
 *
 * <p>KP6 延续：本件<b>不含</b>入参原文、不含注入异常原文（注入串只在测试进程内存里，
 * 最多落 {@code faultKind} 枚举名）。</p>
 */
public record ToolExecutionRecord(
        String traceId,
        String requestId,
        String toolName,
        String sideEffect,
        int attemptCount,
        String firstAttemptAt,
        String lastAttemptEndAt,
        long elapsedMillis,
        String budgetGate,
        boolean admitted,
        int perTurn,
        long chainUsedMillis,
        String faultKind,
        String finalStatus,
        String finalReasonCode
) {

    /** 有序 map（键序＝本 record 组件序＝§4 裁决三列表序；JSONL 单行序列化）。 */
    public Map<String, Object> toOrderedMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("traceId", traceId);
        m.put("requestId", requestId);
        m.put("toolName", toolName);
        m.put("sideEffect", sideEffect);
        m.put("attemptCount", attemptCount);
        m.put("firstAttemptAt", firstAttemptAt);
        m.put("lastAttemptEndAt", lastAttemptEndAt);
        m.put("elapsedMillis", elapsedMillis);
        m.put("budgetGate", budgetGate);
        m.put("admitted", admitted);
        m.put("perTurn", perTurn);
        m.put("chainUsedMillis", chainUsedMillis);
        m.put("faultKind", faultKind);
        m.put("finalStatus", finalStatus);
        m.put("finalReasonCode", finalReasonCode);
        return m;
    }
}
