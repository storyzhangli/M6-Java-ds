package com.zl.d68.workflow.mainline;

import com.zl.d68.access.AuthContext;
import com.zl.d68.conversation.RoleConversationService;
import com.zl.d68.dto.CitationDto;
import com.zl.d68.equipment.EquipmentClarificationPolicy;
import com.zl.d68.equipment.EquipmentFacts;
import com.zl.d68.equipment.model.EquipmentTicketCandidate;
import com.zl.d68.prompt.model.PromptTemplateEntity;
import com.zl.d68.rag.model.AssembledContext;
import com.zl.d68.rag.model.EvidenceAssessment;
import com.zl.d68.rag.model.RetrievedChunk;
import com.zl.d68.workflow.mainline.MainlineRequest;

import java.util.ArrayList;
import java.util.List;

/**
 * 主链步间累积态（任务书 §2.4；本代按 DEC-03 乙「适配器与编排合一」落地为
 * 单线程受限可变累加器，替代原册的 record＋withers——差异已登记 §16）。
 *
 * <p><b>为什么不再是 record＋withers</b>：甲方案下槽位只有 5～6 个（桩返回什么就装什么），
 * 本代节点直接转调真件，产出类型随真件走（{@code AuthContext}／{@code EquipmentFacts}／
 * {@code Assessment}／{@code EquipmentTicketCandidate}／{@code PreparedConversation}／
 * {@code List<RetrievedChunk>}／{@code EvidenceAssessment}＋答案四件套），共 11 个槽位。
 * record＋withers 在这个规模上会产生 11×11 的样板组合面，而本类的线程模型是
 * <b>一次 run 一个实例、单线程推进</b>（{@code WorkflowEngine#run} 本身非并发），
 * withers 带来的不可变性收益为零、复制成本为 121 行。故改为受控可变体，
 * 并把"不得跨 run 复用实例"写进构造约定。</p>
 *
 * <p><b>调用方计数是本类的第二职责</b>（不是顺手加的装饰）：本代三类负向的验收语句
 * 都是"调用次数"形式的可观测判据——空检索臂必须 {@code modelCalls==0}
 * （无证据禁调用）、超时臂必须 {@code modelCalls==1}（禁就地重试）、
 * 澄清臂必须 {@code retrievalCalls==0}（该轨零模型零检索）。没有计数器这些判据只能靠
 * 断言返回值间接猜，属弱断言。计数面与写面（{@code turnCompletions}）同轴，
 * 也是 DEC-07 甲「boot 臂零库面写入」的直接证据。</p>
 *
 * <p><b>敏感面</b>：{@link #toString()} 只投影轴值与长度，绝不含消息原文、prompt 原文、
 * 凭据或凭据摘要（ML-7 用反射逐槽位核过：本类没有任何 {@code char[]}/{@code String}
 * 形式的原文槽位，除 {@code answer}／{@code model}／{@code mode} 三枚产出侧文本，
 * 而这三枚只进内存与响应体，不进 {@code two_mainline_step}）。</p>
 *
 * @author  项目迭代（确定性主流程实现）
 */
public final class MainlineState {

    private final MainlineRequest request;

    private AuthContext principal;
    private EquipmentFacts facts;
    private EquipmentClarificationPolicy.Assessment clarification;
    private EquipmentTicketCandidate candidate;
    private PromptTemplateEntity template;
    private RoleConversationService.PreparedConversation prepared;
    private List<RetrievedChunk> retrieved = List.of();
    private EvidenceAssessment evidence;
    private AssembledContext assembled;
    private String answer;
    private String mode;
    private String model;
    private Boolean mocked;
    private List<CitationDto> citations = List.of();
    private boolean draftProduced;
    private String clarificationAnswer;
    /** 可能方向（响应体第 13 位；由 {@code candidateExtractor#possibleDirections} 在 N2 产出）。 */
    private List<String> possibleDirections = List.of();
    /** 身份位是否来自"开发态最小身份视图"（{@code AccessGuard} 缺席时为真，禁伪装成已鉴权）。 */
    private boolean devIdentity;

    private int modelCalls;
    private int retrievalCalls;
    private int catalogLookups;
    private int turnCompletions;
    private int turnFailures;
    private int ledgerWrites;
    private int stateAxisWrites;
    /** 真件调用总数（逐节点求差的基准；与三枚分轴计数不冲突，分轴仍是负向判据的权威位）。 */
    private int nodeCalls;
    /** 步骤台账笔失败次数（best-effort 证据；{@code ML_LEDGER_BEST_EFFORT} 的观测位）。 */
    private int ledgerFailures;
    /** 状态轴联动失败次数（CAS 判负与异常同计数——禁把账面失败升级成业务失败）。 */
    private int stateAxisFailures;

    /** 有意的状态轴跳过（非法 runId／等待态原地步）；与失败分列，否则归因会把设计行为当事故。 */
    private int stateAxisSkips;

    MainlineState(MainlineRequest request) {
        this.request = java.util.Objects.requireNonNull(request, "request 不可为 null");
    }

    /** 新建一次 run 的累加态（禁跨 run 复用：复用会让计数串账）。 */
    public static MainlineState start(MainlineRequest request) {
        return new MainlineState(request);
    }

    public MainlineRequest request() {
        return request;
    }

    // ==== 槽位读写（setter 为包内可见：写点只在 WorkflowMainline 内，测试经真件行为观测） ====

    AuthContext principal() {
        return principal;
    }

    void principal(AuthContext value) {
        this.principal = value;
    }

    public EquipmentFacts facts() {
        return facts;
    }

    void facts(EquipmentFacts value) {
        this.facts = value;
    }

    public EquipmentClarificationPolicy.Assessment clarification() {
        return clarification;
    }

    void clarification(EquipmentClarificationPolicy.Assessment value) {
        this.clarification = value;
    }

    public EquipmentTicketCandidate candidate() {
        return candidate;
    }

    void candidate(EquipmentTicketCandidate value) {
        this.candidate = value;
    }

    public PromptTemplateEntity template() {
        return template;
    }

    void template(PromptTemplateEntity value) {
        this.template = value;
    }

    public RoleConversationService.PreparedConversation prepared() {
        return prepared;
    }

    void prepared(RoleConversationService.PreparedConversation value) {
        this.prepared = value;
    }

    public List<RetrievedChunk> retrieved() {
        return retrieved;
    }

    void retrieved(List<RetrievedChunk> value) {
        this.retrieved = value == null ? List.of() : List.copyOf(value);
    }

    public EvidenceAssessment evidence() {
        return evidence;
    }

    void evidence(EvidenceAssessment value) {
        this.evidence = value;
    }

    public String answer() {
        return answer;
    }

    /** 上下文装配产出（EMIT 的入参；{@code usable==false} 即"无可用上下文"，禁进生成段）。 */
    public AssembledContext assembled() {
        return assembled;
    }

    void assembled(AssembledContext value) {
        this.assembled = value;
    }

    void answer(String value) {
        this.answer = value;
    }

    public String mode() {
        return mode;
    }

    void mode(String value) {
        this.mode = value;
    }

    public String model() {
        return model;
    }

    void model(String value) {
        this.model = value;
    }

    public Boolean mocked() {
        return mocked;
    }

    void mocked(Boolean value) {
        this.mocked = value;
    }

    public List<CitationDto> citations() {
        return citations;
    }

    void citations(List<CitationDto> value) {
        this.citations = value == null ? List.of() : List.copyOf(value);
    }

    public boolean draftProduced() {
        return draftProduced;
    }

    void draftProduced(boolean value) {
        this.draftProduced = value;
    }

    public String clarificationAnswer() {
        return clarificationAnswer;
    }

    void clarificationAnswer(String value) {
        this.clarificationAnswer = value;
    }

    public List<String> possibleDirections() {
        return possibleDirections;
    }

    void possibleDirections(List<String> value) {
        this.possibleDirections = value == null ? List.of() : List.copyOf(value);
    }

    /** 真＝本轮身份由入口 {@code owner} 派生（权限体系未装配）；假＝来自 {@code AccessGuard} 权威。 */
    public boolean devIdentity() {
        return devIdentity;
    }

    void devIdentity(boolean value) {
        this.devIdentity = value;
    }

    // ==== 计数面（本代负向判据的直接观测点） ====

    public int modelCalls() {
        return modelCalls;
    }

    void modelCall() {
        this.modelCalls++;
    }

    public int retrievalCalls() {
        return retrievalCalls;
    }

    void retrievalCall() {
        this.retrievalCalls++;
    }

    public int catalogLookups() {
        return catalogLookups;
    }

    void catalogLookup() {
        this.catalogLookups++;
    }

    public int turnCompletions() {
        return turnCompletions;
    }

    void turnCompleted() {
        this.turnCompletions++;
    }

    public int turnFailures() {
        return turnFailures;
    }

    void turnFailed() {
        this.turnFailures++;
    }

    public int ledgerWrites() {
        return ledgerWrites;
    }

    void ledgerWrite() {
        this.ledgerWrites++;
    }

    public int stateAxisWrites() {
        return stateAxisWrites;
    }

    void stateAxisWrite() {
        this.stateAxisWrites++;
    }

    public int nodeCalls() {
        return nodeCalls;
    }

    /** 每次真件调用点记一笔（步台账 {@code calls} 列由前后差得出，禁在编排件里另数）。 */
    void nodeCall() {
        this.nodeCalls++;
    }

    public int ledgerFailures() {
        return ledgerFailures;
    }

    void ledgerFailure() {
        this.ledgerFailures++;
    }

    public int stateAxisFailures() {
        return stateAxisFailures;
    }

    void stateAxisFailure() {
        this.stateAxisFailures++;
    }

    public int stateAxisSkips() {
        return stateAxisSkips;
    }

    void stateAxisSkip() {
        this.stateAxisSkips++;
    }

    /** 产出侧文本总字数（交付物③表格用，零原文外泄）。 */
    public int answerChars() {
        return answer == null ? 0 : answer.length();
    }

    /** 本步消费的过境输入长度（写 {@code input_chars} 列的唯一来源）。 */
    public int inputCharsFor(int stepIndex) {
        return stepIndex <= 0 ? 0 : request.inputChars();
    }

    /** 只读投影，禁用于序列化落盘（不含原文）。 */
    @Override
    public String toString() {
        List<String> slots = new ArrayList<>();
        slots.add("principal=" + (principal == null ? "0" : "1"));
        slots.add("devIdentity=" + devIdentity);
        slots.add("facts=" + (facts == null ? 0 : 1));
        slots.add("clarification=" + (clarification == null ? 0 : 1));
        slots.add("candidate=" + (candidate == null ? 0 : 1));
        slots.add("prepared=" + (prepared == null ? 0 : 1));
        slots.add("retrieved=" + retrieved.size());
        slots.add("evidence=" + (evidence == null ? 0 : 1));
        slots.add("answerChars=" + answerChars());
        slots.add("citations=" + citations.size());
        slots.add("draftProduced=" + draftProduced);
        slots.add("possibleDirections=" + possibleDirections.size());
        slots.add("assembled=" + (assembled == null ? 0 : 1));
        slots.add("modelCalls=" + modelCalls);
        slots.add("retrievalCalls=" + retrievalCalls);
        slots.add("catalogLookups=" + catalogLookups);
        slots.add("turnCompletions=" + turnCompletions);
        slots.add("turnFailures=" + turnFailures);
        slots.add("ledgerWrites=" + ledgerWrites);
        slots.add("stateAxisWrites=" + stateAxisWrites);
        slots.add("nodeCalls=" + nodeCalls);
        slots.add("ledgerFailures=" + ledgerFailures);
        slots.add("stateAxisFailures=" + stateAxisFailures);
        slots.add("stateAxisSkips=" + stateAxisSkips);
        return "MainlineState{" + String.join(", ", slots) + "}";
    }
}
