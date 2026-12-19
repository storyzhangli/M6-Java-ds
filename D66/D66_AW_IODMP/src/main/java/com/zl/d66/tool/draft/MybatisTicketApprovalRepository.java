package com.zl.d66.tool.draft;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zl.d66.tool.draft.TicketApprovalIdempotencyPolicy;
import com.zl.d66.tool.draft.TicketApprovalRepository;
import com.zl.d66.tool.draft.TwoTicketApprovalPO;
import com.zl.d66.tool.draft.mapper.TwoTicketApprovalMapper;
import com.zl.d66.tool.port.DataUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Objects;

/**
 * 审批记录仓储真库实现（任务书 §11 A7；只追加，I5）。
 *
 * <p><b>实现顺序说明（与任务书写序的申报偏差，§11 M5）</b>：任务书 §5.2 写序为
 * 「INSERT 审批 → CAS → affected=0 回滚」。本实现改为同一事务内「CAS 先行定 affected →
 * INSERT 审批（effective 按实判定）」。原因：只追加载体（本类反射断言无 update）意味着
 * 先 INSERT 的行无法回填 effective 真值，「先插后 CAS」要么把 effective 写死、要么需要
 * UPDATE——两条都违 I5。同事务不变量不变（审批行与草稿态变更同提交/同回滚，无双权威
 * 分裂），「谁在何时试过」留痕语义完整（败方行以 effective=false 落库，D-03 已批）。
 * 判定先于落行即无「从未生效的批准」假行——比原序更强。</p>
 *
 * <p>诊断计数范式对齐 {@code MybatisTicketDraftRepository}（LongAdder，进程内，不进台账）。</p>
 */
@Repository
public class MybatisTicketApprovalRepository implements TicketApprovalRepository {

    private static final Logger LOG = LoggerFactory.getLogger(MybatisTicketApprovalRepository.class);

    private final TwoTicketApprovalMapper mapper;

    /** 成功追加行数（对账面：审计 JSONL 行数应与本值+历史库行数同轴）。 */
    private final java.util.concurrent.atomic.LongAdder appended =
            new java.util.concurrent.atomic.LongAdder();

    public MybatisTicketApprovalRepository(TwoTicketApprovalMapper mapper) {
        this.mapper = Objects.requireNonNull(mapper, "mapper 不得为空");
    }

    @Override
    public int insert(TwoTicketApprovalPO po) {
        Objects.requireNonNull(po, "审批行不得为空");
        if (po.getIdempotencyKey() == null || po.getIdempotencyKey().isBlank()) {
            throw new IllegalArgumentException("审批幂等键不得为空（空键使唯一约束退化为 NULL 共存）");
        }
        if (po.getApprovalId() == null
                || !po.getApprovalId().equals(TicketApprovalIdempotencyPolicy
                        .approvalIdOf(po.getIdempotencyKey()))) {
            throw new IllegalArgumentException("approvalId 必须由幂等键派生（§7.2 注），禁外部传入任意标识");
        }
        int affected = mapper.insert(po);
        if (affected != 1) {
            throw new DataUnavailableException("审批行插入影响行数异常（实测=" + affected
                    + "），无法确认单行语义");
        }
        appended.increment();
        LOG.info("ticket-approval 追加审批行 approvalId={} draftId={} decision={} effective={}"
                        + " expiredAtApply={}（comment 不入日志）",
                po.getApprovalId(), po.getDraftId(), po.getDecision(), po.getEffective(),
                po.getExpiredAtApply());
        return affected;
    }

    @Override
    public TwoTicketApprovalPO findByKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("回读禁以空键检索（空键会命中全表首行）");
        }
        List<TwoTicketApprovalPO> rows = mapper.selectList(
                Wrappers.<TwoTicketApprovalPO>lambdaQuery()
                        .eq(TwoTicketApprovalPO::getIdempotencyKey, idempotencyKey)
                        .orderByAsc(TwoTicketApprovalPO::getId));
        return rows.isEmpty() ? null : rows.get(0);
    }

    @Override
    public long countByKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("计数禁以空键检索");
        }
        Long count = mapper.selectCount(Wrappers.<TwoTicketApprovalPO>lambdaQuery()
                .eq(TwoTicketApprovalPO::getIdempotencyKey, idempotencyKey));
        return count == null ? 0L : count;
    }

    @Override
    public List<TwoTicketApprovalPO> findByDraftId(String tenantId, String draftId) {
        if (tenantId == null || tenantId.isBlank() || draftId == null || draftId.isBlank()) {
            throw new IllegalArgumentException("审计链查询必须双轴非空（禁跨租户全表扫）");
        }
        return mapper.selectList(Wrappers.<TwoTicketApprovalPO>lambdaQuery()
                .eq(TwoTicketApprovalPO::getTenantId, tenantId)
                .eq(TwoTicketApprovalPO::getDraftId, draftId)
                .orderByAsc(TwoTicketApprovalPO::getDecidedAt)
                .orderByAsc(TwoTicketApprovalPO::getId));
    }

    @Override
    public TwoTicketApprovalPO findLatestEffectiveByDraft(String tenantId, String draftId) {
        if (tenantId == null || tenantId.isBlank() || draftId == null || draftId.isBlank()) {
            throw new IllegalArgumentException("生效裁决查询必须双轴非空");
        }
        List<TwoTicketApprovalPO> rows = mapper.selectList(Wrappers.<TwoTicketApprovalPO>lambdaQuery()
                .eq(TwoTicketApprovalPO::getTenantId, tenantId)
                .eq(TwoTicketApprovalPO::getDraftId, draftId)
                .eq(TwoTicketApprovalPO::getEffective, true)
                .orderByDesc(TwoTicketApprovalPO::getId));
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** 诊断：本进程成功追加次数（T4/T5 断言面）。 */
    public long appendedCount() {
        return appended.sum();
    }
}
