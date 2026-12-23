package com.zl.d70.workflow.failure;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zl.d70.workflow.failure.ChainAttemptLedger;
import com.zl.d70.workflow.failure.ChainAttemptPO;
import com.zl.d70.workflow.failure.ChainAttemptRecord;
import com.zl.d70.workflow.failure.RecoveryConfiguration;
import com.zl.d70.workflow.failure.mapper.ChainAttemptMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 链尝试台账的 MyBatis 实现（DEC-07 甲 ＋ DEC-08 甲：新表、只追加、{@code (chain_id, attempt_no)} 唯一）。
 *
 * <p><b>结构闸不在本类重复实现</b>：校验逻辑落在 {@link ChainAttemptLedger#requireShape}，
 * 内存臂与库臂共用同一份。若在库里再写一套，两臂就会出现「内存放行、库拒绝」的口径分裂，
 * 而穷举测试跑的是内存臂——那样的分裂会让测试全部失真。</p>
 *
 * <p><b>同链同序号冲突处置</b>：捕获 {@link DuplicateKeyException} 后回读该行，
 * 十一字段（剔除 {@code decidedAt}）全等则返 {@code 0}（幂等重放，不制造第二行），
 * 任一字段不等则抛 {@code WF_ATTEMPT_REJECT_REROLL}——同一次尝试不可能给出两种结论，
 * 后者等价于判定层出现了隐藏可变态。</p>
 *
 * <p><b>零越界写面</b>：只调 {@code insert}/{@code selectList}/{@code selectCount}，
 * 不调 {@code delete*}／{@code update*}，不拼原生 SQL，不引用 {@code JdbcTemplate}
 * （结构层由 {@code RecoveryStructureTest} 反射断言）。夹具清理走测试侧显式 SQL＋留痕，
 * 与 D66/D67 同口径。</p>
 *
 * <p><b>本代与 D66/D67 的一处形制差异（必须外显）</b>：本类<b>不</b>标 {@code @Repository}。
 * 因为本代台账有<b>两臂</b>（内存臂与库臂），臂的选择发生在
 * {@link RecoveryConfiguration#chainAttemptLedger} 里；若本类同时被组件扫描注册，
 * 容器里就会出现两枚 {@code ChainAttemptLedger} 同型 bean，
 * 按类型注入与 {@code getIfAvailable()} 都会打成 {@code NoUniqueBeanDefinitionException}
 * （D67 的 {@code MybatisRouteDecisionRepository} 是单臂、直扫，不存在这个问题）。</p>
 *
 * @author 项目迭代（失败分支、重试与终止）
 */
public class MybatisChainAttemptLedger implements ChainAttemptLedger {

    private static final Logger LOG = LoggerFactory.getLogger(MybatisChainAttemptLedger.class);

    /** 无失败占位（沿用 {@code MybatisRouteDecisionRepository.NO_FAILURE} 口径：空串，禁「无」/NA）。 */
    public static final String NO_FAILURE = ChainAttemptRecord.NONE;

    /** 链标识前缀（{@code LoopGuard.CHAIN_ID_PREFIX} 单源，禁本类另写字面量）。 */
    public static final String CHAIN_ID_PREFIX = LoopGuard.CHAIN_ID_PREFIX;

    private final ChainAttemptMapper mapper;

    private final int redriveCap;

    public MybatisChainAttemptLedger(ChainAttemptMapper mapper) {
        this(mapper, LoopGuard.CHAIN_REDRIVE_CAP);
    }

    public MybatisChainAttemptLedger(ChainAttemptMapper mapper, int redriveCap) {
        this.mapper = Objects.requireNonNull(mapper, "mapper 不可为 null");
        LoopGuard.validateCap(redriveCap);
        this.redriveCap = redriveCap;
    }

    @Override
    public int append(ChainAttemptRecord row) {
        ChainAttemptLedger.requireShape(row);
        if (LoopGuard.runCountExceeded(row.attemptNo(), redriveCap)) {
            throw new IllegalStateException("WF_LOOP_GUARD_TRIP: chain=" + row.chainId()
                    + " 尝试号 " + row.attemptNo() + " 超过允许 run 数 " + (redriveCap + 1)
                    + "，重驱预算已尽仍尝试入账");
        }
        // 跳号闸：库面唯一键只挡「同号」，挡不住 1→7 这种伪造进度。
        // 代价是每次入账多一条 COUNT（本表每链至多 2 行，且有 idx_two_workflow_recovery_chain 前缀命中），
        // 换来的是双臂判据逐字一致——否则同一份测试在替身上绿、在真库上绿得不是同一件事。
        int held = attemptsOf(row.chainId());
        if (row.attemptNo() > held + 1) {
            throw new IllegalStateException("WF_ATTEMPT_REJECT_GAP: chain=" + row.chainId()
                    + " 已有 " + held + " 行却尝试入账 " + row.attemptNo()
                    + "（尝试号必须连续，跳号＝伪造进度）");
        }
        ChainAttemptPO po = toPO(row);
        try {
            int affected = mapper.insert(po);
            if (affected != 1) {
                throw new IllegalStateException("WF_ATTEMPT_INSERT_AFFECTED: chain=" + row.chainId()
                        + " attempt=" + row.attemptNo() + " 影响行数=" + affected + "（只允许恰为 1）");
            }
            return 1;
        } catch (DuplicateKeyException ex) {
            return handleSameAttempt(row, ex);
        }
    }

    @Override
    public List<ChainAttemptRecord> findByChainId(String chainId) {
        LoopGuard.requireChainIdForm(chainId);
        LambdaQueryWrapper<ChainAttemptPO> query = Wrappers.<ChainAttemptPO>lambdaQuery()
                .eq(ChainAttemptPO::getChainId, chainId)
                .orderByAsc(ChainAttemptPO::getAttemptNo);
        List<ChainAttemptPO> held = mapper.selectList(query);
        List<ChainAttemptRecord> out = new ArrayList<>(held.size());
        for (ChainAttemptPO po : held) {
            out.add(toRecord(po));
        }
        return List.copyOf(out);
    }

    @Override
    public int attemptsOf(String chainId) {
        LoopGuard.requireChainIdForm(chainId);
        Long n = mapper.selectCount(Wrappers.<ChainAttemptPO>lambdaQuery()
                .eq(ChainAttemptPO::getChainId, chainId));
        return n == null ? 0 : n.intValue();
    }

    /**
     * 在册链数（{@code selectList} 取 {@code chain_id} 去重现算）。
     *
     * <p>不用 {@code COUNT(DISTINCT chain_id)}：那需要手写 SQL，与本仓
     * 「Mapper 零自定义方法、零手写 SQL」的形制冲突（{@code BaseMapper} 表达不了 distinct 计数）。
     * 本方法只用于测试与证据对账，不在请求路径上。</p>
     */
    @Override
    public int chainCount() {
        LambdaQueryWrapper<ChainAttemptPO> query = Wrappers.<ChainAttemptPO>lambdaQuery()
                .select(ChainAttemptPO::getChainId);
        Set<String> distinct = new LinkedHashSet<>();
        for (ChainAttemptPO po : mapper.selectList(query)) {
            distinct.add(po.getChainId());
        }
        return distinct.size();
    }

    /** 生效上限（证据件与测试对账用）。 */
    public int redriveCap() {
        return redriveCap;
    }

    private int handleSameAttempt(ChainAttemptRecord incoming, DuplicateKeyException cause) {
        List<ChainAttemptRecord> held = findByChainId(incoming.chainId());
        ChainAttemptRecord same = null;
        for (ChainAttemptRecord row : held) {
            if (row.attemptNo() == incoming.attemptNo()) {
                same = row;
                break;
            }
        }
        if (same == null) {
            throw new IllegalStateException("WF_ATTEMPT_REJECT_REROLL: chain=" + incoming.chainId()
                    + " 唯一键冲突却回读不到同尝试号行（库面与本类读口径不一致）", cause);
        }
        if (ChainAttemptLedger.sameIgnoringTime(same, incoming)) {
            LOG.info("链尝试重放命中同结论，不落第二行 chain={} attempt={}", incoming.chainId(),
                    incoming.attemptNo());
            return 0;
        }
        throw new IllegalStateException("WF_ATTEMPT_REJECT_REROLL: chain=" + incoming.chainId()
                + " attempt=" + incoming.attemptNo() + " 已存在且结论不同——账面上"
                + "同一次尝试出现两种判定，说明恢复层有隐藏可变态", cause);
    }

    private static ChainAttemptPO toPO(ChainAttemptRecord row) {
        ChainAttemptPO po = new ChainAttemptPO();
        po.setChainId(row.chainId());
        po.setRunId(row.runId());
        po.setTenantId(row.tenantId());
        po.setAttemptNo(row.attemptNo());
        po.setSourceCode(row.source());
        po.setFailureCode(row.failureCode());
        po.setFailedNode(row.failedNode());
        po.setDispositionCode(row.disposition());
        po.setReasonCode(row.reason());
        po.setClosingState(row.closingState());
        po.setExecutedNodes(row.executedNodes());
        po.setBudgetRemainedMs(row.budgetRemainedMs());
        po.setDecidedAt(row.decidedAt());
        return po;
    }

    private static ChainAttemptRecord toRecord(ChainAttemptPO po) {
        return new ChainAttemptRecord(po.getChainId(), po.getRunId(), po.getTenantId(),
                po.getAttemptNo() == null ? 0 : po.getAttemptNo(), po.getSourceCode(),
                po.getFailureCode(), po.getFailedNode(), po.getDispositionCode(), po.getReasonCode(),
                po.getClosingState(), po.getExecutedNodes() == null ? 0 : po.getExecutedNodes(),
                po.getBudgetRemainedMs() == null ? 0L : po.getBudgetRemainedMs(), po.getDecidedAt());
    }
}
