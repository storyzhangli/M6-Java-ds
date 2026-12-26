package com.zl.d73.workflow.eval;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d73.workflow.approval.ApprovalFlowEvent;
import com.zl.d73.workflow.eval.EvalApprovalStep;
import com.zl.d73.workflow.eval.EvalCategory;
import com.zl.d73.workflow.eval.EvalReplayRunner;
import com.zl.d73.workflow.eval.WorkflowEvalCase;
import com.zl.d73.workflow.failure.RecoveryDisposition;
import com.zl.d73.workflow.route.RouteConfidence;
import com.zl.d73.workflow.state.WorkflowRunState;
import com.zl.d73.workflow.state.WorkflowStateTransitions;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 工作流评测集装载器与自校器（DEC-01 甲：数据资产落 {@code src/main/resources}，装载单源在本件）。
 *
 * <p><b>为什么把数据放 main/resources 而不是 test/resources 或 Java 常量</b>：
 * 本仓既有先例是把评测输入当运行时资产——知识语料在 {@code knowledge/}、
 * Prompt 模板在 {@code prompt-templates/}、工具目录在 {@code tool-catalog/}，
 * 都由 main 侧装载。若把 20 余例写进测试方法体，数据集就失去了"可被业务方直接阅读与追加"的资格，
 * 也无法在 boot 臂与交付件之间共用同一份口径。</p>
 *
 * <p><b>严格装载（显式字段白名单）</b>：每行 JSON 的顶层键集合必须与 {@link #TOP_FIELDS} 全等，
 * 多一键少一键都拒。这不是洁癖：评测集的字段就是契约，
 * 一个拼错的 {@code finalStat} 若被静默忽略，该例的终态断言就会凭空消失，
 * 首轮结果照样全绿——这是最典型的"假绿"形制。</p>
 *
 * <p><b>自校与回放分途</b>：{@link #selfCheck()} 只查数据自身的一致性（标识唯一、分桶达标、
 * 终态在册可达、证据标识存在、预期轴自洽），不查被测行为；被测行为由 {@link EvalReplayRunner} 现算。
 * 两者分开，才能保证"样例写错"不会被算成"产品缺陷"，反之亦然。</p>
 *
 * @author 项目迭代（工作流评测集与业务成功标准）
 */
public final class WorkflowEvalSuite {

    /** 数据集在册路径（classpath 相对路径，唯一装载入口）。 */
    public static final String RESOURCE = "workflow-eval/workflow-eval.jsonl";

    /** 顶层字段白名单（顺序即交付物列序；装载侧逐行核对全等）。 */
    public static final List<String> TOP_FIELDS = List.of(
            "id", "title", "category", "turn", "route", "evidence",
            "recovery", "approval", "finalState", "criteria");

    /** turn 字段白名单。 */
    public static final List<String> TURN_FIELDS = List.of(
            "message", "draftRequested", "history", "principal", "facts");

    /** route 字段白名单。 */
    public static final List<String> ROUTE_FIELDS = List.of(
            "branch", "confidence", "verdict", "dispatched", "failureCode", "rationaleAny");

    /** evidence 字段白名单。 */
    public static final List<String> EVIDENCE_FIELDS = List.of(
            "requireHit", "minChunks", "documentIds", "chunkIds", "queryTerms");

    /** principal 字段白名单。 */
    public static final List<String> PRINCIPAL_FIELDS = List.of(
            "present", "admin", "deviceScopeOpen", "writeAdmitted");

    /** facts 字段白名单（为空时整节点允许 null）。 */
    public static final List<String> FACTS_FIELDS = List.of(
            "deviceModel", "deviceIdentifier", "deviceType", "faultCode", "observedSymptoms",
            "onset", "frequency", "currentState", "highRiskMentioned");

    /** recovery 字段白名单（为空时整节点允许 null）。 */
    public static final List<String> RECOVERY_FIELDS = List.of(
            "failureCode", "failedNode", "executedNodes", "attemptNo", "budgetRemainedMillis",
            "expectedSource", "expectedDisposition", "expectedClosingState", "expectedReason",
            "expectedRedrive");

    /** approval 字段白名单（为空时整节点允许 null）。 */
    public static final List<String> APPROVAL_FIELDS = List.of(
            "roleAdmin", "approvalCode", "effective", "storedStatus", "viewStatus", "stateFrom",
            "stateNode", "expectedEvent", "expectedReason", "expectedStateTo", "expectedReleased");

    /** 需求下限：至少 20 例（brief 原话"至少 20 个设备故障／工单任务样例"）。 */
    public static final int MIN_CASES = 20;

    /** 每类下限：防止"20 例全是正常类"这种刷量形制。 */
    public static final int MIN_PER_CATEGORY = 3;

    private final List<WorkflowEvalCase> cases;
    private final EvalCorpus corpus;
    private final Audit audit;

    private WorkflowEvalSuite(List<WorkflowEvalCase> cases, EvalCorpus corpus, Audit audit) {
        this.cases = List.copyOf(cases);
        this.corpus = corpus;
        this.audit = audit;
    }

    /**
     * 装载并自校（任何一项不合格即抛，禁"先装载后凑合"）。
     *
     * <p>装载即跑 {@link EvalCategory#assertClosedSet()} 与
     * {@link EvalCriterion#assertClosedSet()}：这两道闸保证本方法与册枚数一致，
     * 若有人在未同步结构闸的情况下扩枚，此处立即显形。</p>
     */
    public static WorkflowEvalSuite load() {
        String jsonl;
        try (InputStream in = new ClassPathResource(RESOURCE).getInputStream()) {
            jsonl = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("WF_EVAL_RESOURCE_ABSENT: 数据集装载失败 path=" + RESOURCE, e);
        }
        List<WorkflowEvalCase> cases = parseLines(jsonl);
        EvalCorpus corpus = EvalCorpus.fromClasspath();
        WorkflowEvalSuite suite = new WorkflowEvalSuite(cases, corpus, null);
        Audit checked = suite.audit();
        if (!checked.defects().isEmpty()) {
            throw new IllegalStateException("WF_EVAL_DATASET_UNAUDITED（" + checked.defects().size()
                    + " 项）：" + String.join(" | ", checked.defects()));
        }
        return new WorkflowEvalSuite(cases, corpus, checked);
    }

    /**
     * 按与 {@link #load()} 完全相同的 strict 口径装载任意 JSONL 文本。
     *
     * <p>存在理由：负向测试必须能喂"坏数据"给<b>同一</b>解析器，否则它证明的是另一套代码。
     * 本方法不允许出现第二份解析实现（结构闸 ES 族按文本核 {@code parse(} 调用点唯一）。</p>
     */
    public static List<WorkflowEvalCase> parseLines(String jsonl) {
        EvalCategory.assertClosedSet();
        EvalCriterion.assertClosedSet();
        ObjectMapper mapper = new ObjectMapper();
        List<String> defects = new ArrayList<>();
        List<WorkflowEvalCase> cases = new ArrayList<>();
        int lineNo = 0;
        // 不用 split(..., -1)：文件末尾换行是 POSIX 惯例，不该被当成"空行"缺陷；行内空行仍要报。
        for (String line : jsonl.split("\r?\n")) {
            lineNo++;
            if (line.isBlank()) {
                defects.add("L" + lineNo + " 空行（数据集内不得留空行，空行会让行数与例数不等）");
                continue;
            }
            try {
                cases.add(parse(mapper, line));
            } catch (IOException | RuntimeException e) {
                defects.add("L" + lineNo + " 装载失败：" + e.getMessage());
            }
        }
        if (!defects.isEmpty()) {
            throw new IllegalStateException("WF_EVAL_DATASET_REJECTED（" + defects.size() + " 项）："
                    + String.join(" | ", defects));
        }
        if (cases.isEmpty()) {
            throw new IllegalStateException("WF_EVAL_DATASET_EMPTY: 文本未解析出任何样例");
        }
        return List.copyOf(cases);
    }

    public List<WorkflowEvalCase> cases() {
        return cases;
    }

    public EvalCorpus corpus() {
        return corpus;
    }

    public Audit audit() {
        return audit(cases, corpus);
    }

    /** 按类别取例（交付物分桶与测试分臂同源）。 */
    public List<WorkflowEvalCase> byCategory(EvalCategory category) {
        List<WorkflowEvalCase> hit = new ArrayList<>();
        for (WorkflowEvalCase c : cases) {
            if (c.category() == category) {
                hit.add(c);
            }
        }
        return List.copyOf(hit);
    }

    /** 在册最小样例数（供结构断言与交付物同源引用）。 */
    public static int minCases() {
        return MIN_CASES;
    }

    // ==================== 解析 ====================

    private static WorkflowEvalCase parse(ObjectMapper mapper, String line) throws IOException {
        JsonNode root = mapper.readTree(line);
        requireFields(root, TOP_FIELDS, "顶层");
        List<String> criteriaNames = stringList(root.get("criteria"), "criteria");
        List<EvalCriterion> criteria = new ArrayList<>(criteriaNames.size());
        for (String name : criteriaNames) {
            criteria.add(EvalCriterion.of(name));
        }
        return new WorkflowEvalCase(
                text(root, "id"),
                text(root, "title"),
                EvalCategory.of(text(root, "category")),
                parseTurn(root.get("turn")),
                parseRoute(root.get("route")),
                parseEvidence(root.get("evidence")),
                root.get("recovery") == null || root.get("recovery").isNull()
                        ? null : parseRecovery(text(root, "id"), root.get("recovery")),
                root.get("approval") == null || root.get("approval").isNull()
                        ? null : parseApproval(text(root, "id"), root.get("approval")),
                WorkflowRunState.valueOf(text(root, "finalState")),
                criteria);
    }

    private static EvalTurnInput parseTurn(JsonNode node) {
        requireFields(node, TURN_FIELDS, "turn");
        JsonNode principal = node.get("principal");
        requireFields(principal, PRINCIPAL_FIELDS, "turn.principal");
        com.zl.d73.workflow.route.RoutePrincipal rp = new com.zl.d73.workflow.route.RoutePrincipal(
                principal.get("present").asBoolean(),
                principal.get("admin").asBoolean(),
                principal.get("deviceScopeOpen").asBoolean(),
                principal.get("writeAdmitted").asBoolean());
        return new EvalTurnInput(
                // message 允许空串（在册路由语义：空串恒落澄清轨），故不走 text() 的非空白闸。
                requireTextNode(node, "message").asText(),
                node.get("draftRequested").asBoolean(),
                rp,
                parseFacts(node.get("facts")),
                stringList(node.get("history"), "turn.history"));
    }

    /** 存在性校验（允许空串的字段专用，禁与 {@link #text} 混用而把"必填"洗成"可缺"）。 */
    private static JsonNode requireTextNode(JsonNode node, String field) {
        JsonNode child = node.get(field);
        if (child == null || !child.isTextual()) {
            throw new IllegalArgumentException("字段 " + field + " 必须存在且为字符串（可为空串）");
        }
        return child;
    }

    private static com.zl.d73.equipment.EquipmentFacts parseFacts(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        requireFields(node, FACTS_FIELDS, "turn.facts");
        List<String> symptoms = stringList(node.get("observedSymptoms"), "observedSymptoms");
        return new com.zl.d73.equipment.EquipmentFacts(
                nullableText(node, "deviceModel"),
                nullableText(node, "deviceIdentifier"),
                nullableText(node, "deviceType"),
                nullableText(node, "faultCode"),
                symptoms,
                nullableText(node, "onset"),
                nullableText(node, "frequency"),
                nullableText(node, "currentState"),
                node.get("highRiskMentioned").asBoolean());
    }

    private static WorkflowEvalCase.RouteExpectation parseRoute(JsonNode node) {
        requireFields(node, ROUTE_FIELDS, "route");
        return new WorkflowEvalCase.RouteExpectation(
                com.zl.d73.workflow.route.RouteBranch.valueOf(text(node, "branch")),
                RouteConfidence.valueOf(text(node, "confidence")),
                com.zl.d73.workflow.model.WorkflowVerdict.valueOf(text(node, "verdict")),
                node.get("dispatched").asBoolean(),
                nullableText(node, "failureCode") == null ? null
                        : com.zl.d73.workflow.model.WorkflowFailureCode.valueOf(
                                nullableText(node, "failureCode")),
                stringList(node.get("rationaleAny"), "rationaleAny"));
    }

    private static EvalEvidenceSpec parseEvidence(JsonNode node) {
        requireFields(node, EVIDENCE_FIELDS, "evidence");
        return new EvalEvidenceSpec(
                node.get("requireHit").asBoolean(),
                node.get("minChunks").asInt(),
                stringList(node.get("documentIds"), "documentIds"),
                stringList(node.get("chunkIds"), "chunkIds"),
                stringList(node.get("queryTerms"), "queryTerms"));
    }

    private static EvalRecoveryStep parseRecovery(String caseId, JsonNode node) {
        requireFields(node, RECOVERY_FIELDS, "recovery");
        return new EvalRecoveryStep(caseId,
                nullableText(node, "failureCode"),
                nullableText(node, "failedNode"),
                stringList(node.get("executedNodes"), "executedNodes"),
                node.get("attemptNo").asInt(),
                node.get("budgetRemainedMillis").asLong(),
                nullableText(node, "expectedSource"),
                text(node, "expectedDisposition"),
                text(node, "expectedClosingState"),
                text(node, "expectedReason"),
                node.get("expectedRedrive").asBoolean());
    }

    private static EvalApprovalStep parseApproval(String caseId, JsonNode node) {
        requireFields(node, APPROVAL_FIELDS, "approval");
        return new EvalApprovalStep(caseId,
                node.get("roleAdmin").asBoolean(),
                text(node, "approvalCode"),
                node.get("effective").asBoolean(),
                text(node, "storedStatus"),
                text(node, "viewStatus"),
                text(node, "stateFrom"),
                text(node, "stateNode"),
                text(node, "expectedEvent"),
                text(node, "expectedReason"),
                nullableText(node, "expectedStateTo"),
                node.get("expectedReleased").asBoolean());
    }

    // ==================== 自校 ====================

    /**
     * 数据自身的一致性审计（零被测行为参与）。
     *
     * @param cases  已装载样例
     * @param corpus 语料视图（证据标识的存在性权威）
     * @return 审计结果（含缺陷清单，空表＝自校通过）
     */
    public static Audit audit(List<WorkflowEvalCase> cases, EvalCorpus corpus) {
        Map<EvalCategory, Integer> buckets = new LinkedHashMap<>();
        for (EvalCategory c : EvalCategory.ordered()) {
            buckets.put(c, 0);
        }
        Set<String> seen = new HashSet<>();
        List<String> duplicateIds = new ArrayList<>();
        List<String> unreachable = new ArrayList<>();
        List<String> orphanDocuments = new ArrayList<>();
        List<String> orphanChunks = new ArrayList<>();
        List<String> recoveryMismatches = new ArrayList<>();
        List<String> approvalMismatches = new ArrayList<>();
        List<String> malformedIds = new ArrayList<>();
        Set<WorkflowRunState> reachable = reachableFromInitial();
        Map<EvalCriterion, Integer> criterionHits = new LinkedHashMap<>();
        for (EvalCriterion c : EvalCriterion.ordered()) {
            criterionHits.put(c, 0);
        }
        for (WorkflowEvalCase c : cases) {
            if (!seen.add(c.id())) {
                duplicateIds.add(c.id());
            }
            if (!c.id().matches(WorkflowEvalCase.ID_PATTERN)) {
                malformedIds.add(c.id());
            }
            buckets.merge(c.category(), 1, Integer::sum);
            if (!reachable.contains(c.finalState())) {
                unreachable.add(c.id() + "→" + c.finalState());
            }
            EvalEvidenceSpec evidence = c.evidence();
            orphanDocuments.addAll(tag(c.id(), evidence.undeclaredDocuments(corpus), "文档标识不在语料"));
            orphanChunks.addAll(tag(c.id(), evidence.undeclaredChunks(corpus), "分块标识不在语料"));
            if (c.recovery() != null) {
                RecoveryDisposition disposition = c.recovery().expectedDispositionEnum();
                // 只锁"处置是否续链"这一条在册恒等式。收口态不锁：在册策略在预算闸上会用
                // TERMINATE 配 EXPIRED（见取地探针 R-c），枚举自带的 closingState 只是默认值。
                if (disposition.chainContinues() != c.recovery().expectedRedrive()) {
                    recoveryMismatches.add(c.id() + "：处置 " + disposition + " 的 chainContinues="
                            + disposition.chainContinues() + "，预期 expectedRedrive="
                            + c.recovery().expectedRedrive());
                }
            }
            if (c.approval() != null) {
                ApprovalFlowEvent event = c.approval().expectedEventEnum();
                boolean wantsAdvance = !c.approval().expectedStateTo().isEmpty();
                if (event.stateAdvancing() != wantsAdvance) {
                    approvalMismatches.add(c.id() + "：事件 " + event + " 的推进授权="
                            + event.stateAdvancing() + "，却" + (wantsAdvance ? "给了" : "没给") + "目标态");
                }
                if (event.stateAdvancing() != c.approval().expectedReleased()) {
                    approvalMismatches.add(c.id() + "：事件 " + event + " 的推进授权="
                            + event.stateAdvancing() + "，预期 expectedReleased="
                            + c.approval().expectedReleased());
                }
            }
            for (EvalCriterion criterion : c.criteria()) {
                criterionHits.merge(criterion, 1, Integer::sum);
            }
        }
        List<String> thinBuckets = new ArrayList<>();
        List<String> bucketView = new ArrayList<>();
        for (Map.Entry<EvalCategory, Integer> e : buckets.entrySet()) {
            bucketView.add(e.getKey().name() + "=" + e.getValue());
            if (e.getValue() < MIN_PER_CATEGORY) {
                thinBuckets.add(e.getKey().name() + " 仅 " + e.getValue() + " 例（下限 "
                        + MIN_PER_CATEGORY + "）");
            }
        }
        List<String> criteriaView = new ArrayList<>();
        List<String> uncovered = new ArrayList<>();
        for (Map.Entry<EvalCriterion, Integer> e : criterionHits.entrySet()) {
            criteriaView.add(e.getKey().name() + "=" + e.getValue());
            if (e.getValue() == 0) {
                uncovered.add(e.getKey().name());
            }
        }
        List<String> shortOverall = new ArrayList<>();
        if (cases.size() < MIN_CASES) {
            shortOverall.add("样例总数 " + cases.size() + " < 需求下限 " + MIN_CASES);
        }
        List<String> defects = new ArrayList<>();
        defects.addAll(shortOverall);
        defects.addAll(tagAll(duplicateIds, "样例标识重复"));
        defects.addAll(tagAll(malformedIds, "样例标识形态非法"));
        defects.addAll(tagAll(thinBuckets, "分桶不达下限"));
        defects.addAll(tagAll(unreachable, "预期终态从 CREATED 不可达"));
        defects.addAll(orphanDocuments);
        defects.addAll(orphanChunks);
        defects.addAll(tagAll(recoveryMismatches, "恢复预期轴不自洽"));
        defects.addAll(tagAll(approvalMismatches, "审批预期轴不自洽"));
        defects.addAll(tagAll(uncovered, "判据零覆盖（写了判据集却没有任何样例声明它）"));
        return new Audit(cases.size(), bucketView, criteriaView, corpus.documentCount(),
                corpus.chunkCount(), List.copyOf(defects));
    }

    /** 在册矩阵上从 {@code CREATED} 可达的状态集（含自身）。 */
    private static Set<WorkflowRunState> reachableFromInitial() {
        Set<WorkflowRunState> seen = new HashSet<>();
        ArrayDeque<WorkflowRunState> queue = new ArrayDeque<>();
        queue.add(WorkflowStateTransitions.INITIAL);
        seen.add(WorkflowStateTransitions.INITIAL);
        while (!queue.isEmpty()) {
            WorkflowRunState current = queue.poll();
            for (WorkflowRunState next : WorkflowStateTransitions.legalSuccessors(current)) {
                if (seen.add(next)) {
                    queue.add(next);
                }
            }
        }
        return Set.copyOf(seen);
    }

    /** 可达集（供交付件与测试同源引用，禁各自再算一遍）。 */
    public static Set<WorkflowRunState> reachableStates() {
        return reachableFromInitial();
    }

    private static List<String> tag(String caseId, List<String> items, String what) {
        List<String> out = new ArrayList<>(items.size());
        for (String item : items) {
            out.add(caseId + "：" + what + " " + item);
        }
        return out;
    }

    private static List<String> tagAll(List<String> items, String what) {
        List<String> out = new ArrayList<>(items.size());
        for (String item : items) {
            out.add(what + "：" + item);
        }
        return out;
    }

    private static String text(JsonNode node, String field) {
        JsonNode child = node.get(field);
        if (child == null || child.isNull() || !child.isTextual() || child.asText().isBlank()) {
            throw new IllegalArgumentException("字段 " + field + " 必须存在且为非空白字符串（实="
                    + (child == null ? "缺失" : child.asText()) + "）");
        }
        return child.asText().trim();
    }

    private static String nullableText(JsonNode node, String field) {
        JsonNode child = node.get(field);
        if (child == null || child.isNull()) {
            return null;
        }
        if (!child.isTextual()) {
            throw new IllegalArgumentException("字段 " + field + " 若存在必须为字符串（实=" + child.getNodeType() + "）");
        }
        return child.asText().isBlank() ? null : child.asText().trim();
    }

    private static List<String> stringList(JsonNode node, String field) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        if (!node.isArray()) {
            throw new IllegalArgumentException("字段 " + field + " 必须为数组（实=" + node.getNodeType() + "）");
        }
        List<String> out = new ArrayList<>();
        for (JsonNode item : node) {
            if (!item.isTextual() || item.asText().isBlank()) {
                throw new IllegalArgumentException("字段 " + field + " 含空白或非字符串项");
            }
            out.add(item.asText().trim());
        }
        return List.copyOf(out);
    }

    /** 键集合全等校验（多键少键都拒；这就是"显式字段白名单"的执行点）。 */
    private static void requireFields(JsonNode node, List<String> expected, String where) {
        if (node == null || node.isNull() || !node.isObject()) {
            throw new IllegalArgumentException(where + " 必须为对象");
        }
        List<String> actual = new ArrayList<>();
        node.fieldNames().forEachRemaining(actual::add);
        List<String> sortedActual = new ArrayList<>(actual);
        List<String> sortedExpected = new ArrayList<>(expected);
        java.util.Collections.sort(sortedActual);
        java.util.Collections.sort(sortedExpected);
        if (!sortedActual.equals(sortedExpected)) {
            throw new IllegalArgumentException(where + " 字段集合与白名单不等：白名单="
                    + sortedExpected + "，实=" + sortedActual);
        }
    }

    /**
     * 自校结果（全为现算，禁手工填数）。
     *
     * @param caseCount      样例数
     * @param bucketView     分桶视图（{@code 类别=例数}，序＝{@link EvalCategory} 声明序）
     * @param criteriaView   判据覆盖视图（{@code 判据=被声明次数}，序＝{@link EvalCriterion} 声明序）
     * @param corpusDocuments 语料文档数（现扫）
     * @param corpusChunks    语料分块数（现扫）
     * @param defects        缺陷清单（空表＝自校通过）
     */
    public record Audit(int caseCount,
                        List<String> bucketView,
                        List<String> criteriaView,
                        int corpusDocuments,
                        int corpusChunks,
                        List<String> defects) {

        public Audit {
            Objects.requireNonNull(defects, "defects");
        }

        /** 分桶数（与类别枚数同源核对）。 */
        public int bucketCount() {
            return bucketView.size();
        }

        /** 判据声明总次数（交付物指标同源）。 */
        public int criterionDeclarations() {
            int sum = 0;
            for (String view : criteriaView) {
                sum += Integer.parseInt(view.substring(view.indexOf('=') + 1));
            }
            return sum;
        }

        /** 某类别例数（视图缺失即抛，禁把"没统计到"读成 0）。 */
        public int bucketOf(EvalCategory category) {
            return valueOf(bucketView, category.name(), "WF_EVAL_AUDIT_BUCKET_ABSENT");
        }

        /** 某判据被声明次数（同上，缺失即抛）。 */
        public int coverageOf(EvalCriterion criterion) {
            return valueOf(criteriaView, criterion.name(), "WF_EVAL_AUDIT_CRITERION_ABSENT");
        }

        private static int valueOf(List<String> view, String key, String errCode) {
            for (String cell : view) {
                if (cell.startsWith(key + "=")) {
                    return Integer.parseInt(cell.substring(key.length() + 1));
                }
            }
            throw new IllegalStateException(errCode + ": " + key);
        }
    }
}
