package com.zl.d73.e2e;

/**
 * P4（任务书 §6.3 冻结，实现期禁私改）：E2E 场景 S01–S12 定义。
 *
 * <p>每个场景携带：断言口径（summary）、前置依赖（dependsOn，逗号分隔场景号，空=独立）。
 * 前置失败时依赖场景记 BLOCKED + E2E_PRECONDITION_BLOCKED（四态语义）。夹具前缀 d73e2e-。</p>
 */
public enum E2eScenario {

    S01("登记+导入 txt：201/200 成功；页文本落库；documentId 前缀正确", ""),
    S02("导入受控夹具：页数=夹具冻结值；关键句在对应页（PDF 受控夹具在库缺失，本轮 txt×2 退化+NOT RUN 注记）", ""),
    S03("切分：480/60 口径；chunk 数与 Gold 映射一致；边界码合法", "S01"),
    S04("向量入库：vector_chunk_index 行=chunk 数；sync SYNCED；UUID 清单登记", "S03"),
    S05("检索 Top-5：Q01–Q10 逐题判题（Gold 命中）；饱和事实如实记录", "S04"),
    S06("RAG 回答（mock）：/rag/answer 成功；引用全部 ∈ 本次来源白名单；excerpt ≤200", "S05"),
    S07("无证据拒答：语料外问题→NO_EVIDENCE（或实码等价拒答），零编造引用", "S05"),
    S08("新版本发布：新向量先写→版本切换→旧向量清理收敛；差异句检索命中 v2；UPDATE_CLEANUP 终态 SYNCED", "S01"),
    S09("文档删除：元数据标记→向量=0→双端确认；检索不再命中该文档", "S01"),
    S10("受控故障恢复：D73_FAULT_INJECTION_* 预设（-D 显式）→删除 FAILED 落库→恢复后 retry 收敛 SYNCED", "S09"),
    S11("权限矩阵：P01–P10 全执行（§6.4），零越权泄漏", ""),
    S12("删除后引用：对已删文档的历史引用请求→CITATION_TARGET_DELETED（实码为准）", "S09"),

    // ==== 新增（D-07 甲：扩本枚举承载 §5 六场景，复用 E2eVerdict 四态与 E2eReportWriter）====
    // 纪律：本段只加"定义侧"文案，判定与观测值一律由测试侧 ScenarioRecord 承载（定义与结果分离）；
    // S01–S12 逐字不动（前代 RAG 链路口径），依赖位仅指向本代内部前置。
    S13("Tool Calling 正常链：桩模型 4 步 tool_calls 顺序经桥接回调执行，"
            + "每步 status=OK/EMPTY，末步草稿 PENDING_APPROVAL，台账与执行记录双账同 traceId 一致",
            ""),
    S14("Tool Calling 无权限：USER 身份（非 ADMIN）经模型面触发写面，"
            + "端口 callCount 必须不涨（证「没执行」而非只证「返回拒绝」），码落 TOOL_DENIED_*", "S13"),
    S15("Tool Calling 空检索：语料外关键词走 search_fault_manual，"
            + "status=EMPTY 且 items=[]，禁伪装 OK", "S13"),
    S16("Tool Calling 工具失败（模型面）：端口抛异常经回调返回结构化 JSON 且 call() 不抛，"
            + "回喂体禁含 Exception/栈帧/SQL/端口类名，映射既有 ToolReasonCode 零新码", "S13"),
    S17("Tool Calling 重复请求（真库）：同幂等键经模型面连投两次 create_ticket_draft，"
            + "第二次零新增行、同 draftId、attemptCount=1", "S13"),
    S18("Tool Calling 审批拒绝（真库）：ADMIN 显式 REJECT 链上草稿，"
            + "状态转 REJECTED，审计双载体各追加一行且不改草稿历史；I6 要求链上零自动 APPROVED",
            "S17");

    private final String assertionSpec;
    private final String dependsOn;

    E2eScenario(String assertionSpec, String dependsOn) {
        this.assertionSpec = assertionSpec;
        this.dependsOn = dependsOn;
    }

    /** 场景号（S01…S12 为 RAG 链路；S13…S18 为  Tool Calling 链路），报告主键。 */
    public String scenarioId() {
        return name();
    }

    /** 断言口径全文（§6.3 冻结原文，报告“定义与结果分离”的定义侧）。 */
    public String assertionSpec() {
        return assertionSpec;
    }

    /** 前置依赖场景号；空串=独立场景。 */
    public String dependsOn() {
        return dependsOn;
    }

    public boolean isIndependent() {
        return dependsOn.isEmpty();
    }
}