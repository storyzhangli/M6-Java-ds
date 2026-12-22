package com.zl.d69.tool.draft;

/**
 * 工单草稿状态（单值封闭枚举 → 四值封闭枚举）。
 *
 * <p>D51 曾以「范围声明」形式将本枚举锁定为单常量，用以关闭工具面的工单流转能力
 * （D51 §5.2 I4、§14 D-13）。需求①「增加草稿待审核、批准、驳回状态」是对该范围的
 * 正式改判，经用户授权后于本代推进。
 *
 * <p>关键约束不因扩值而放松：
 *   ① 工具面（{@code @Tool} / tool-catalog）依然只能产生 PENDING_APPROVAL——
 *      APPROVED / REJECTED 只能由人工审核 API 写入（任务书 §4、I1）；
 *   ② EXPIRED 是<b>视图态</b>，任何写路径落库 EXPIRED 都是缺陷（任务书 §5.3、I6）；
 *   ③ 终态不可逆：APPROVED / REJECTED 无出边。
 */
public enum TicketDraftStatus {

    /** 既有，序数 0，语义不变：草稿已落库、待人工裁决；工具面唯一可产出态。 */
    PENDING_APPROVAL,
    /** 新增：人工批准，终态；只能由审核 API 写入（任务书 §4 I1）。 */
    APPROVED,
    /** 新增：人工驳回，终态；只能由审核 API 写入，驳回必须带 comment（§6.2）。 */
    REJECTED,
    /** 新增：仅视图态（§5.3 派生结论），写侧永不落库；落库即缺陷（I6）。 */
    EXPIRED;

    /** 与既有枚举一致的机器码口径（{@code ToolReasonCode#code()} 同形：name 即码）。 */
    public String code() {
        return name();
    }
}
