package com.zl.d72.workflow.route;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zl.d72.workflow.model.WorkflowFailureCode;
import com.zl.d72.workflow.model.WorkflowVerdict;
import com.zl.d72.workflow.route.RouteBranch;
import com.zl.d72.workflow.route.RouteConfidence;
import com.zl.d72.workflow.route.RouteDecisionPO;
import com.zl.d72.workflow.route.RouteDecisionRepository;
import com.zl.d72.workflow.route.mapper.RouteDecisionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * {@link RouteDecisionRepository} 的 MyBatis-Plus 实现（DEC-08 乙 ＋ DEC-09 甲 口径：
 * 读面只走 {@code selectList}/{@code selectCount}，写面只走 {@code insert}，零手写 SQL）。
 *
 * <p><b>本类是判定落盘前的最后一道结构闸</b>：四个码列全部现算校验是否属于在册封闭枚举，
 * 越界即抛（而不是写进去指望库面 CHECK——实测 MySQL 侧本仓两态表与本族新表都是
 * VARCHAR 无 CHECK，与 {@code two_mainline_step} 同形制）。价值在于：有人为了"先跑通"
 * 往库里塞自造分支码，问题在<b>写入点</b>就炸，而不是等到交付物②③对账才发现账实不符。</p>
 *
 * <p><b>档位自证对（本类独有，D66 没有的一条）</b>：{@code confidence_code} 必须能被
 * {@code (top_score, margin)} 用 {@link RouteConfidence#of(int, int)} 反推出来。
 * 这意味着账面上<b>不可能存在"分数说低置信、码写 HIGH"的行</b>——档位不是被信任的声明，
 * 而是可重算的派生值。这条闸让交付物③的"置信档"一列具备独立于代码路径的复核能力。</p>
 *
 * <p><b>同 trace 冲突处置</b>（与 D66 步序键刻意不同，理由见端口注释）：
 * 捕获 {@link DuplicateKeyException} 后回读该行，八列全等则返 {@code 0}（幂等重放，
 * 不制造第二行），任一列不等则抛 {@code RT_LEDGER_CONFLICT_OFF_AXIS}——
 * 后者等价于"判定层出现了隐藏可变态"，是设计级事故。</p>
 *
 * <p><b>零越界写面</b>：不调用 {@code delete*}／{@code update*}，不拼原生 SQL，
 * 不引用 {@code JdbcTemplate}（RT-8 反射断言）。夹具清理走测试侧显式 SQL＋留痕。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
@Repository
public class MybatisRouteDecisionRepository implements RouteDecisionRepository {

    private static final Logger LOG = LoggerFactory.getLogger(MybatisRouteDecisionRepository.class);

    /** 无失败占位（沿用 {@code WorkflowRunRecorder.NO_FAILURE} 口径：空串，禁「无」/NA）。 */
    public static final String NO_FAILURE = "";

    /** 决策标识前缀（与 {@code MainlineRequest.newRunId()} 的 {@code WFS-} 同族形制）。 */
    public static final String DECISION_ID_PREFIX = "RTD-";

    private static final Set<String> BRANCH_CODES = namesOf(RouteBranch.values());
    private static final Set<String> CONFIDENCE_CODES = namesOf(RouteConfidence.values());
    private static final Set<String> VERDICT_CODES = namesOf(WorkflowVerdict.values());
    private static final Set<String> FAILURE_CODES = withEmpty(namesOf(WorkflowFailureCode.values()));

    private static final int MIN_DECISION_ID_LEN = DECISION_ID_PREFIX.length() + 32;

    private final RouteDecisionMapper mapper;

    public MybatisRouteDecisionRepository(RouteDecisionMapper mapper) {
        this.mapper = Objects.requireNonNull(mapper, "mapper 不可为 null");
    }

    @Override
    public int append(RouteDecisionPO row) {
        if (row == null) {
            throw new IllegalArgumentException("RT_LEDGER_REJECT_NULL: 判定行入参不可为 null");
        }
        requireText(row.getDecisionId(), "RT_LEDGER_REJECT_BLANK: decisionId");
        requireText(row.getTraceId(), "RT_LEDGER_REJECT_BLANK: traceId");
        requireText(row.getTenantId(), "RT_LEDGER_REJECT_BLANK: tenantId");
        if (row.getDecisionId().length() < MIN_DECISION_ID_LEN
                || !row.getDecisionId().startsWith(DECISION_ID_PREFIX)) {
            throw new IllegalArgumentException("RT_LEDGER_REJECT_ID_FORM: decisionId 须为 "
                    + DECISION_ID_PREFIX + "＋32 位十六进制（实长=" + row.getDecisionId().length() + "）");
        }
        requireCode(row.getBranchCode(), BRANCH_CODES, "branch_code", "RouteBranch");
        requireCode(row.getConfidenceCode(), CONFIDENCE_CODES, "confidence_code", "RouteConfidence");
        requireCode(row.getVerdictCode(), VERDICT_CODES, "verdict_code", "WorkflowVerdict");
        requireCode(row.getFailureCode(), FAILURE_CODES, "failure_code", "WorkflowFailureCode");
        int topScore = requireNonNegative(row.getTopScore(), "top_score");
        int margin = requireNonNegative(row.getMargin(), "margin");
        requireNonNegative(row.getAnchorCount(), "anchor_count");
        requireNonNegative(row.getInputChars(), "input_chars");
        if (row.getDecidedAt() == null) {
            throw new IllegalArgumentException("RT_LEDGER_REJECT_TIME: decided_at 不可为 null"
                    + "（判定时刻由调用方时钟注入，本类不取系统时钟）");
        }

        // 档位自证对：码必须能由两个整数反推出来（本类独有的结构闸，见类注释）
        RouteConfidence derived = RouteConfidence.of(topScore, margin);
        if (!derived.name().equals(row.getConfidenceCode())) {
            throw new IllegalArgumentException("RT_LEDGER_REJECT_TIER_NOT_DERIVABLE: "
                    + "top_score=" + topScore + " margin=" + margin + " 应推得 "
                    + derived.name() + "，账上写 " + row.getConfidenceCode());
        }
        // 低置信必须落兜底轨（R3 的库面复述：账上也不允许出现 LOW×业务分支 的组合）
        if (derived == RouteConfidence.LOW && !RouteBranch.CLARIFY.name().equals(row.getBranchCode())) {
            throw new IllegalArgumentException("RT_LEDGER_REJECT_LOW_NOT_CLARIFY: 低置信却写业务分支 "
                    + row.getBranchCode());
        }
        if (row.getSessionId() == null) {
            row.setSessionId("");
        }
        if (row.getFailureCode() == null) {
            row.setFailureCode(NO_FAILURE);
        }

        try {
            int affected = mapper.insert(row);
            if (affected != 1) {
                throw new IllegalStateException("RT_LEDGER_APPEND_UNEXPECTED: trace=" + row.getTraceId()
                        + " 期望影响 1 行，实=" + affected);
            }
            LOG.debug("two_route_decision 追加 decisionId={} trace={} branch={} confidence={}",
                    row.getDecisionId(), row.getTraceId(), row.getBranchCode(), row.getConfidenceCode());
            return affected;
        } catch (DuplicateKeyException ex) {
            return handleSameTrace(row, ex);
        }
    }

    /** 同 trace 冲突处置：八列全等＝幂等重放返 0；否则＝判定层不再是纯函数，抛。 */
    private int handleSameTrace(RouteDecisionPO incoming, DuplicateKeyException cause) {
        List<RouteDecisionPO> existing = findByTraceId(incoming.getTraceId());
        if (existing.isEmpty()) {
            // 冲突却读不到行：可能是 decision_id 键撞车（另一 trace 复用了同一 id）
            throw new IllegalStateException("RT_LEDGER_CONFLICT_UNREADABLE: trace="
                    + incoming.getTraceId() + " 报唯一键冲突但按 trace 读不到行，"
                    + "疑为 decision_id 撞车（禁复用标识）", cause);
        }
        RouteDecisionPO held = existing.get(0);
        if (sameAxis(held, incoming)) {
            LOG.debug("two_route_decision 幂等重放命中同结论 trace={} decisionId={}",
                    incoming.getTraceId(), held.getDecisionId());
            return 0;
        }
        throw new IllegalStateException("RT_LEDGER_CONFLICT_OFF_AXIS: trace=" + incoming.getTraceId()
                + " 同键已存在不同结论（账上 " + held.getBranchCode() + "/" + held.getConfidenceCode()
                + " vs 本次 " + incoming.getBranchCode() + "/" + incoming.getConfidenceCode()
                + "）——判定层出现隐藏可变态，须查锚点表与时钟注入");
    }

    private static boolean sameAxis(RouteDecisionPO a, RouteDecisionPO b) {
        return Objects.equals(a.getBranchCode(), b.getBranchCode())
                && Objects.equals(a.getConfidenceCode(), b.getConfidenceCode())
                && Objects.equals(a.getVerdictCode(), b.getVerdictCode())
                && Objects.equals(a.getFailureCode(), b.getFailureCode())
                && Objects.equals(a.getTopScore(), b.getTopScore())
                && Objects.equals(a.getMargin(), b.getMargin())
                && Objects.equals(a.getAnchorCount(), b.getAnchorCount())
                && Objects.equals(a.getInputChars(), b.getInputChars());
    }

    @Override
    public List<RouteDecisionPO> findByDecisionId(String decisionId) {
        requireText(decisionId, "RT_LEDGER_REJECT_BLANK: decisionId");
        LambdaQueryWrapper<RouteDecisionPO> q = Wrappers.<RouteDecisionPO>lambdaQuery()
                .eq(RouteDecisionPO::getDecisionId, decisionId)
                .orderByAsc(RouteDecisionPO::getId);
        return List.copyOf(mapper.selectList(q));
    }

    @Override
    public List<RouteDecisionPO> findByTraceId(String traceId) {
        requireText(traceId, "RT_LEDGER_REJECT_BLANK: traceId");
        LambdaQueryWrapper<RouteDecisionPO> q = Wrappers.<RouteDecisionPO>lambdaQuery()
                .eq(RouteDecisionPO::getTraceId, traceId)
                .orderByAsc(RouteDecisionPO::getId);
        return List.copyOf(mapper.selectList(q));
    }

    @Override
    public long countByTenant(String tenantId) {
        requireText(tenantId, "RT_LEDGER_REJECT_BLANK: tenantId");
        Long n = mapper.selectCount(Wrappers.<RouteDecisionPO>lambdaQuery()
                .eq(RouteDecisionPO::getTenantId, tenantId));
        return n == null ? 0L : n;
    }

    @Override
    public long countByBranch(String branchCode) {
        requireCode(branchCode, BRANCH_CODES, "branch_code", "RouteBranch");
        Long n = mapper.selectCount(Wrappers.<RouteDecisionPO>lambdaQuery()
                .eq(RouteDecisionPO::getBranchCode, branchCode));
        return n == null ? 0L : n;
    }

    private static void requireText(String value, String message) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(message);
        }
    }

    private static void requireCode(String code, Set<String> allowed, String column, String axis) {
        if (code == null || !allowed.contains(code)) {
            throw new IllegalArgumentException("RT_LEDGER_REJECT_CODE_OFF_AXIS: " + column
                    + " 不在 " + axis + " 在册集内（实=" + code + "）");
        }
    }

    private static int requireNonNegative(Integer value, String column) {
        if (value == null || value < 0) {
            throw new IllegalArgumentException("RT_LEDGER_REJECT_SCORE: " + column
                    + " 必须为非负整数（实=" + value + "）");
        }
        return value;
    }

    private static Set<String> namesOf(Enum<?>[] values) {
        Set<String> names = new LinkedHashSet<>();
        for (Enum<?> value : values) {
            names.add(value.name());
        }
        return Set.copyOf(names);
    }

    private static Set<String> withEmpty(Set<String> codes) {
        Set<String> merged = new LinkedHashSet<>(codes);
        merged.add(NO_FAILURE);
        return Set.copyOf(merged);
    }
}
