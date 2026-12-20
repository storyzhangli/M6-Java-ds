package com.zl.d67.workflow.route;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.zl.d67.equipment.EquipmentFacts;
import com.zl.d67.workflow.model.WorkflowVerdict;
import com.zl.d67.workflow.route.mapper.RouteDecisionMapper;
import org.springframework.dao.DuplicateKeyException;

import java.lang.reflect.Proxy;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * RT 族共享夹具（D67 路由与业务分支）。
 *
 * <h2>本件是三件当日交付物的唯一数据源</h2>
 * <p>交付物②「20 条以上意图测试集」与交付物③「误分类清单」都从 {@link #SAMPLES}
 * 与 {@link #AMBIGUOUS} 两张在册表导出（现算器 {@code temp_docs/D67/D67Deliverables.java}
 * 直接解析本文件源码取表，禁在文档里另抄一份）。这样做的原因很实际：
 * 上一代吃过"文档表格与测试表不同步"的亏——测试改了样例，交付物还是旧数，
 * 验收时对不上才发现。单源之后，样例一改，三处（测试、清单、文档）同时变。</p>
 *
 * <h2>身份轴只留六个在册形</h2>
 * <p>{@link #FULL}／{@link #ADMIN_NO_SCOPE}／{@link #USER}／{@link #PLAIN}／{@link #ANON}
 * 覆盖四道权限闸的全部分叉（在场与否 × 是否 admin × 设备范围是否开放 × 写面是否放行）。
 * 禁在断言里现拼 {@code new RoutePrincipal(true, false, true, false)} 这类四元组——
 * 一旦顺序记错，测的就不是你以为的那道闸（{@link RoutePrincipal} 的紧凑构造器只拦
 * "身份缺席却带权限"这一种不自洽）。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
public final class RouteFixture {

    /** 合成租户前缀（对齐 {@code MainlineFixture.SYNTHETIC_PREFIX} 口径，本代按 DEC-16 乙 一律打头）。 */
    public static final String FIXTURE_PREFIX = "two-fixture-";

    public static final String TENANT = FIXTURE_PREFIX + "d67-rt";

    public static final String TENANT_OTHER = FIXTURE_PREFIX + "d67-rt-other";

    public static final String TRACE = "trace-d67-rt-0001";

    // ==== 身份轴六形 ====

    /** 在场＋admin＋设备范围开放＋写面放行：四道闸全开（用于正向样例，隔离权限变量）。 */
    public static final RoutePrincipal FULL = RoutePrincipal.requirePresent(true, true, true);

    /** 在场＋admin＋设备范围<b>未</b>开放：专测 SCOPE 闸（admin 不等于范围开放，这是两轴）。 */
    public static final RoutePrincipal ADMIN_NO_SCOPE = RoutePrincipal.requirePresent(true, false, true);

    /** 在场＋非 admin＋范围开放＋写面未放行：普通登录用户形。 */
    public static final RoutePrincipal USER = RoutePrincipal.requirePresent(false, true, false);

    /** 在场但两轴皆闭、写面未放行：最窄的合法身份（只有 CONTEXT 闸能过）。 */
    public static final RoutePrincipal PLAIN = RoutePrincipal.requirePresent(false, false, false);

    /** 身份缺席。 */
    public static final RoutePrincipal ANON = RoutePrincipal.anonymous();

    /** 无事实（路由只按词面判）。 */
    public static final EquipmentFacts NO_FACTS = null;

    // ==== 事实轴形（全部由 EquipmentFacts 的构造入参表达，零自造词表） ====

    /** 只有设备身份（型号）：在册权重下<b>不给任何分支加分</b>（见 RouteAnchors 的 DEVICE_IDENTITY 说明）。 */
    public static EquipmentFacts identityOnly() {
        return facts("MX-9000", "", null, null, List.of(), null, null, null, false);
    }

    /** 只有设备类型：唯一能把 {@code TICKET_DRAFT} 抬到 1 分（顶分不足 → 低置信）的弱事实轴。 */
    public static EquipmentFacts typeOnly() {
        return facts(null, null, "液压站", null, List.of(), null, null, null, false);
    }

    /** 故障码＋现象：知识问答的两枚事实轴（FAULT_CODE 2 ＋ SYMPTOM 2 ＝ 4 分）。 */
    public static EquipmentFacts faultAndSymptom() {
        return facts(null, null, null, "E-12", List.of("漏油"), null, null, null, false);
    }

    /** 运行态＋身份：设备状态分支的事实轴（STATE 2 分；身份轴不计分，只作对账留痕）。 */
    public static EquipmentFacts runningState() {
        return facts("MX-9000", "", null, null, List.of(), null, null, "运行中", false);
    }

    /** 全轴皆闭的空事实（与 {@code null} 不同：null 是"没跑提取器"，本形是"跑了但什么都没命中"）。 */
    public static EquipmentFacts emptyFacts() {
        return facts(null, null, null, null, List.of(), null, null, null, false);
    }

    private static EquipmentFacts facts(String model, String identifier, String type, String fault,
                                        List<String> symptoms, String onset, String frequency,
                                        String state, boolean highRisk) {
        return new EquipmentFacts(model, identifier, type, fault, symptoms, onset, frequency,
                state, highRisk);
    }

    // ==== 样例表（交付物②的唯一数据源） ====

    /**
     * 一条意图样例。
     *
     * @param id         样例号（导出到交付物②③的同名锚）
     * @param text       用户话语文本（<b>只存在于测试与证据件，永不入库</b>）
     * @param draft      是否带显式建单动作位（{@code draftRequested}）
     * @param principal  身份轴
     * @param facts      事实轴（可为 {@code null}＝不注入提取器结论）
     * @param branch     期望判到的分支
     * @param verdict    期望裁决
     * @param dispatched 期望是否派发执行体
     * @param note       这条样例在钉什么（导出到交付物②的备注列）
     */
    public record Sample(String id,
                         String text,
                         boolean draft,
                         RoutePrincipal principal,
                         EquipmentFacts facts,
                         RouteBranch branch,
                         WorkflowVerdict verdict,
                         boolean dispatched,
                         String note) {
    }

    /**
     * 在册样例表（24 条，满足任务书"至少 20 条"）。
     *
     * <p>分值口径（{@link RouteAnchors}）：意图动词锚每命中一枚 ＋{@value RouteAnchors#WEIGHT_LEXICAL}；
     * 事实轴按 {@link RouteAnchors#factAxes} 加权；显式建单位 ＋{@value RouteAnchors#WEIGHT_ACTION}。
     * 档位（{@link RouteConfidence}）：{@code topScore>=4 且 margin>=2 → HIGH}；
     * {@code topScore>=2 且 margin>=1 → MEDIUM}；否则 LOW＝落澄清轨。</p>
     */
    public static final List<Sample> SAMPLES = List.of(
            // —— 知识问答（4 条）
            new Sample("S01", "液压站漏油怎么处理", false, FULL, NO_FACTS,
                    RouteBranch.KNOWLEDGE_QA, WorkflowVerdict.ANSWER, true,
                    "单枚动词锚（怎么处理）＝3 分、领先 3 → MEDIUM 派发"),
            new Sample("S02", "这个故障码是什么原因", false, FULL, NO_FACTS,
                    RouteBranch.KNOWLEDGE_QA, WorkflowVerdict.ANSWER, true,
                    "原因锚命中；故障码形文本不带设备词，验证知识轨不被工单轨抢走"),
            new Sample("S03", "说明书里的装配步骤在哪页", false, FULL, NO_FACTS,
                    RouteBranch.KNOWLEDGE_QA, WorkflowVerdict.ANSWER, true,
                    "说明＋步骤两枚锚＝6 分、领先 6 → HIGH"),
            new Sample("S04", "点检方法与判定标准分别是什么", false, FULL, NO_FACTS,
                    RouteBranch.KNOWLEDGE_QA, WorkflowVerdict.ANSWER, true,
                    "方法＋标准两枚锚＝6 分，HIGH 的第二形（与 S03 不同锚集）"),
            // —— 设备状态（4 条）
            new Sample("S05", "冷却泵现在温度是多少度", false, FULL, NO_FACTS,
                    RouteBranch.DEVICE_STATUS, WorkflowVerdict.ANSWER, true,
                    "温度是＋多少度两枚锚＝6 分 → HIGH；数字疑问句式不得落澄清"),
            new Sample("S06", "1 号机组还在跑吗", false, FULL, NO_FACTS,
                    RouteBranch.DEVICE_STATUS, WorkflowVerdict.ANSWER, true,
                    "还在跑单锚＝3 分 → MEDIUM（低分但唯一命中，必须派发而非澄清）"),
            new Sample("S07", "查一下机床当前的运行状态", false, FULL, NO_FACTS,
                    RouteBranch.DEVICE_STATUS, WorkflowVerdict.ANSWER, true,
                    "状态单锚；查字打头不得误判为工单查询"),
            new Sample("S08", "3 号线的稼动和负载率各是多少", false, FULL, NO_FACTS,
                    RouteBranch.DEVICE_STATUS, WorkflowVerdict.ANSWER, true,
                    "稼动＋负载率两枚锚＝6 分 → HIGH"),
            // —— 工单查询（4 条）
            new Sample("S09", "我上周报的那张工单到哪一步了", false, FULL, NO_FACTS,
                    RouteBranch.TICKET_QUERY, WorkflowVerdict.ANSWER, true,
                    "工单单锚＝3 分；报字被拆散不构成报修锚，验证不与建单轨混"),
            new Sample("S10", "查单 GX-2261 的处理进度", false, FULL, NO_FACTS,
                    RouteBranch.TICKET_QUERY, WorkflowVerdict.ANSWER, true,
                    "查单＋进度两枚锚＝6 分 → HIGH"),
            new Sample("S11", "历史工单里有几单已完成", false, FULL, NO_FACTS,
                    RouteBranch.TICKET_QUERY, WorkflowVerdict.ANSWER, true,
                    "历史工单＋工单两枚锚＝6 分（同分支锚叠加，不是两分支各 3）"),
            new Sample("S12", "最近的维修记录里有没有这台", false, FULL, NO_FACTS,
                    RouteBranch.TICKET_QUERY, WorkflowVerdict.ANSWER, true,
                    "维修记录单锚＝3 分 → MEDIUM"),
            // —— 工单草稿（4 条）
            new Sample("S13", "帮我建一张报修单", false, FULL, NO_FACTS,
                    RouteBranch.TICKET_DRAFT, WorkflowVerdict.DEFER_TO_HUMAN, true,
                    "报修锚命中；建字被拆散不构成建单锚。裁决必须是 DEFER_TO_HUMAN 而非 ANSWER"),
            new Sample("S14", "给这条产线开单", false, FULL, NO_FACTS,
                    RouteBranch.TICKET_DRAFT, WorkflowVerdict.DEFER_TO_HUMAN, true,
                    "开单单锚＝3 分 → MEDIUM 派发写轨"),
            new Sample("S15", "请按模板录入故障并生成工单", false, FULL, NO_FACTS,
                    RouteBranch.TICKET_DRAFT, WorkflowVerdict.DEFER_TO_HUMAN, true,
                    "录入故障＋生成工单两枚锚＝6 分 → HIGH"),
            new Sample("S16", "先出个草稿我看看", false, FULL, NO_FACTS,
                    RouteBranch.TICKET_DRAFT, WorkflowVerdict.DEFER_TO_HUMAN, true,
                    "草稿锚命中（DEC-06 乙 补入，与 catalog 工单草稿创建 title 对账同源）"),
            // —— 零锚与并列（6 条：交付物③的主要来源）
            new Sample("S17", "今天天气不错", false, FULL, NO_FACTS,
                    RouteBranch.CLARIFY, WorkflowVerdict.CLARIFY, false,
                    "零锚 → LOW → 澄清轨；理由 NO_ANCHOR_HIT"),
            new Sample("S18", "新建工单", false, FULL, NO_FACTS,
                    RouteBranch.CLARIFY, WorkflowVerdict.CLARIFY, false,
                    "在册歧义①：新建工单（草稿 3）与 工单（查询 3）并列 → margin 0 → 澄清"),
            new Sample("S19", "新建工单", true, FULL, NO_FACTS,
                    RouteBranch.TICKET_DRAFT, WorkflowVerdict.DEFER_TO_HUMAN, true,
                    "在册歧义①的解法：显式建单位把草稿轨抬到 7 分，并列被动作位消除"),
            new Sample("S20", "报修记录怎么查", false, FULL, NO_FACTS,
                    RouteBranch.CLARIFY, WorkflowVerdict.CLARIFY, false,
                    "在册歧义②：报修记录（查询 3）＋怎么查不成锚，报修（草稿 3）→ 并列澄清"),
            new Sample("S21", "空调不制冷，怎么处理并建单", false, FULL, NO_FACTS,
                    RouteBranch.CLARIFY, WorkflowVerdict.CLARIFY, false,
                    "在册歧义③：知识轨与草稿轨各 3 分并列，多意图不得由路由层擅自取一"),
            new Sample("S22", "把机床状态和历史工单都看一下", false, FULL, NO_FACTS,
                    RouteBranch.TICKET_QUERY, WorkflowVerdict.ANSWER, true,
                    "多意图但不并列：查询 6 分 vs 状态 3 分、领先 3 → 取高者并记入清单"),
            // —— 事实轴驱动（DEC-06 乙 的两条行为后果：复用提取器输出，而非另立词表）
            new Sample("S23", "这台又出情况了", false, FULL, faultAndSymptom(),
                    RouteBranch.KNOWLEDGE_QA, WorkflowVerdict.ANSWER, true,
                    "零词锚但两枚设备事实（故障码＋现象）合计 4 分、领先 3 → HIGH 派发"),
            new Sample("S24", "机床有点不对劲", false, FULL, typeOnly(),
                    RouteBranch.CLARIFY, WorkflowVerdict.CLARIFY, false,
                    "只有一枚弱事实轴（设备类型 1 分）→ LOW → 理由 LOW_MARGIN（三枚理由的最后一枚）"));

    /**
     * 在册歧义／误分类清单（交付物③的唯一数据源）。
     *
     * <p>这里登记的<b>不是 bug</b>，而是"纯词面路由在哪些话上必然给不出单一分支"的在册事实：
     * 每条都给出实判结果与用户意图的偏差方向，以及本代为什么不调锚去凑对（调锚会让清单不可复现，
     * DEC-04 甲 的整数档位一旦为了样例绿而改，下一轮就无法证明没被继续调）。
     * {@code RT-6} 逐条复算本表，条数与实判双对账。</p>
     */
    public record Ambiguous(String id,
                            String text,
                            RouteBranch actual,
                            RouteBranch wanted,
                            String reason,
                            String disposition) {
    }

    public static final List<Ambiguous> AMBIGUOUS = List.of(
            new Ambiguous("M1", "新建工单", RouteBranch.CLARIFY, RouteBranch.TICKET_DRAFT,
                    "ANCHOR_TIE", "接受：落澄清轨，由用户回一句确认；不调锚（工单是查询轨主锚，删它等于砍主干）"),
            new Ambiguous("M2", "报修记录怎么查", RouteBranch.CLARIFY, RouteBranch.TICKET_QUERY,
                    "ANCHOR_TIE", "接受：查历史还是发新单语义确实两可；把「怎么查」加进知识锚反而会把查轨挤掉"),
            new Ambiguous("M3", "空调不制冷，怎么处理并建单", RouteBranch.CLARIFY,
                    RouteBranch.TICKET_DRAFT, "ANCHOR_TIE", "接受：多意图并列时不擅自取一，交主链澄清一次问清"),
            new Ambiguous("M4", "工单草稿", RouteBranch.CLARIFY, RouteBranch.TICKET_DRAFT,
                    "ANCHOR_TIE", "接受：两枚锚各 3 分；词面上无法区分「我要看草稿」与「我要建草稿」"),
            new Ambiguous("M5", "开一单吧", RouteBranch.CLARIFY, RouteBranch.TICKET_DRAFT,
                    "NO_ANCHOR_HIT", "登记词表覆盖缺口：量词插入使「开单」不连续。补锚属调参凑对，留待下代用真样本决定"),
            new Ambiguous("M6", "机器现在如何", RouteBranch.CLARIFY, RouteBranch.DEVICE_STATUS,
                    "NO_ANCHOR_HIT", "登记近义词缺口：「现在怎么样」在册而「现在如何」不在册；同上，不为过测补词"));

    /** 样例表中被判到兜底轨的条数（交付物②③的口径数字，现算非手填）。 */
    public static long clarifySampleCount() {
        return SAMPLES.stream().filter(s -> s.branch() == RouteBranch.CLARIFY).count();
    }

    /** 样例表中业务分支各自的条数（现算，交付物②的分支分布列）。 */
    public static Map<RouteBranch, Integer> branchDistribution() {
        Map<RouteBranch, Integer> map = new LinkedHashMap<>();
        for (RouteBranch branch : RouteBranch.ALL_BRANCHES) {
            map.put(branch, 0);
        }
        for (Sample sample : SAMPLES) {
            map.merge(sample.branch(), 1, Integer::sum);
        }
        return Map.copyOf(map);
    }

    // ==== 驱动 ====

    public static RouteDecision decide(Sample sample) {
        return decide(sample, new IntentRouter());
    }

    public static RouteDecision decide(Sample sample, IntentRouter router) {
        RouteRequest request = sample.draft()
                ? RouteRequest.ofDraftIntent(sample.text(), sample.principal())
                : RouteRequest.ofTurn(sample.text(), sample.principal());
        return router.route(request, sample.facts());
    }

    /** 单条样例的可读快照（断言消息与证据件共用，保证两者同一口径）。 */
    public static String describe(RouteDecision decision) {
        RouteSignals signals = decision.signals();
        return "branch=" + decision.branch().name()
                + " verdict=" + decision.verdict().name()
                + " confidence=" + decision.confidence().name()
                + " dispatched=" + decision.dispatched()
                + " failure=" + decision.failureCodeOrBlank()
                + " top=" + signals.topScore() + "/" + signals.runnerUp().name() + signals.runnerScore()
                + " margin=" + signals.margin()
                + " anchors=" + signals.anchors()
                + " rationale=" + decision.rationale();
    }

    // ==== 台账替身（不连库驱动结构闸，沿用 D66 ML-9 的 Proxy 形制） ====

    /**
     * Mapper 替身。
     *
     * @param rows      {@code selectList} 的返回集（供同 trace 冲突臂回读"账上已有一行"）
     * @param insertResult {@code insert} 的受影响行数（非 1 时用于逼 {@code RT_LEDGER_APPEND_UNEXPECTED}）
     * @param dupOnInsert 为真则 insert 抛 {@link DuplicateKeyException}，走幂等／冲突处置支
     */
    public static RouteDecisionMapper mapper(List<RouteDecisionPO> rows, int insertResult,
                                             boolean dupOnInsert) {
        return (RouteDecisionMapper) Proxy.newProxyInstance(
                RouteDecisionMapper.class.getClassLoader(),
                new Class<?>[]{RouteDecisionMapper.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "insert" -> {
                        if (dupOnInsert) {
                            throw new DuplicateKeyException("替身：唯一键冲突（uk_two_route_decision_trace）");
                        }
                        yield insertResult;
                    }
                    case "selectList" -> List.copyOf(rows);
                    case "selectCount" -> (long) rows.size();
                    default -> null;
                });
    }

    /** 结构合法的判定行（列值全部来自在册枚举名，档位与分值互算自洽）。 */
    public static RouteDecisionPO validRow() {
        RouteDecisionPO row = new RouteDecisionPO();
        row.setDecisionId("RTD-" + "0f".repeat(16));
        row.setTraceId(TRACE);
        row.setTenantId(TENANT);
        row.setSessionId("");
        row.setBranchCode(RouteBranch.KNOWLEDGE_QA.name());
        row.setConfidenceCode(RouteConfidence.MEDIUM.name());
        row.setVerdictCode(WorkflowVerdict.ANSWER.name());
        row.setFailureCode(MybatisRouteDecisionRepository.NO_FAILURE);
        row.setTopScore(3);
        row.setMargin(3);
        row.setAnchorCount(1);
        row.setInputChars(9);
        row.setDecidedAt(LocalDateTime.of(2026, 12, 20, 10, 0, 0));
        return row;
    }

    /** 用替身 Mapper 造一个仓储（不连库）。 */
    public static MybatisRouteDecisionRepository repo(List<RouteDecisionPO> rows, int insertResult,
                                                      boolean dupOnInsert) {
        return new MybatisRouteDecisionRepository(mapper(rows, insertResult, dupOnInsert));
    }

    /** 表列声明序（与 {@code schema-two-route-decision.sql} 同序，RT-1／RT-7 双向对账用）。 */
    public static List<String> declaredColumns() {
        return List.of("id", "decision_id", "trace_id", "tenant_id", "session_id",
                "branch_code", "confidence_code", "verdict_code", "failure_code",
                "top_score", "margin", "anchor_count", "input_chars", "decided_at");
    }

    /** MyBatis-Plus 的 Wrapper 参数在本夹具里从不被解读（替身只看方法名），留此断言防签名漂移。 */
    public static boolean isWrapperArgument(Object[] args) {
        return args != null && args.length == 1 && args[0] instanceof Wrapper<?>;
    }

    private RouteFixture() {
    }
}
