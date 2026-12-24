package com.zl.d71.common;

import lombok.Getter;

/**
 * 统一业务返回码。
 *
 * <p>HTTP 层统一返回 200，调用结果通过该业务码区分，保持 {@code code/msg/data} 契约稳定。</p>
 */
@Getter
public enum ResultCode {

    /** 成功。 */
    SUCCESS(200, "success"),

    /** 请求参数校验失败（空白、超长、报文不可读等）。 */
    PARAM_INVALID(4001, "请求参数校验失败"),

    /** AI 配置/鉴权/客户端错误：缺失或占位密钥、上游 4xx（含 401）。 */
    AI_CONFIG_ERROR(5001, "AI 服务配置或鉴权异常，请检查密钥与参数配置"),

    /** AI 服务端暂不可用：上游 5xx/超时/限流且重试耗尽。 */
    AI_UNAVAILABLE(5002, "AI 服务暂不可用，请稍后重试"),

    /** 知识文档不存在。 */
    DOCUMENT_NOT_FOUND(4041, "知识文档不存在"),

    /** 当前文档状态不允许执行导入。 */
    DOCUMENT_STATE_CONFLICT(4091, "知识文档当前状态不允许导入"),

    /** 文件内容已由其他文档导入。 */
    DOCUMENT_DUPLICATE(4092, "相同内容的文档已存在"),

    /** 上传文件不满足安全或格式要求。 */
    DOCUMENT_FILE_INVALID(4101, "上传文件不合法"),

    /** 文件基础解析失败。 */
    DOCUMENT_PARSE_FAILED(4221, "文件基础解析失败"),

    /** Embedding 输入为空、纯空白或超过模型上限。 */
    EMBEDDING_INPUT_INVALID(4002, "Embedding 输入不合法"),

    /** Embedding 返回空向量、维度错误或非法数值。 */
    EMBEDDING_RESPONSE_INVALID(4222, "Embedding 响应不合法"),

    // ==== 人工审批与审计（任务书 §6.3 返回态 → 本仓「HTTP 恒 200 + Result.code」
    // 口径的业务码落位，用户拍板：分号段、每码独立数字、四码不互洗为 L0）====

    /** 审批幂等重放：同人同键已有生效行——重复不是失败（201，禁映射成冲突）。 */
    APPROVAL_IDEMPOTENT_REPLAY(201, "同一审批人的同一次裁决已生效（幂等重放，非失败）"),

    /** 审批入参非法：draftId 形态、decision 字面量、comment 约束、未知键（4003，禁返 404）。 */
    APPROVAL_ARGS_INVALID(4003, "审批请求参数不合法"),

    /** 无审批权限：未认证/非 ADMIN/身份件缺失（4031，fail-closed；禁使用工具侧 TOOL_DENIED_ROLE）。 */
    APPROVAL_FORBIDDEN(4031, "该操作仅限经认证的管理员"),

    /** 草稿不存在，或与当前租户不可见——两者响应体同型，不泄露存在性（4042，I7/D-05）。 */
    APPROVAL_DRAFT_NOT_FOUND(4042, "工单草稿不存在或对当前身份不可见"),

    /** 他人（或此前）已裁决：CAS 影响行数 0，真冲突（4095，禁与幂等重放互洗——L0）。 */
    APPROVAL_ALREADY_DECIDED(4095, "该草稿已被裁决，本次裁决未生效"),

    /** 过期草稿裁决：派生判定（§5.3），库内态保持 PENDING_APPROVAL 不变（4096，禁写 EXPIRED）。 */
    APPROVAL_TICKET_EXPIRED(4096, "草稿已超审批时限（库内状态未变化）"),

    /** 防御位：uk 命中但按键回读为空（理论不应出现；与重放/冲突严格区分，4097）。 */
    APPROVAL_IDEMPOTENCY_CONFLICT(4097, "审批键与既有记录不一致，未能确认重放语义"),

    /** 审计载体不可用：审批器缺件或台账写失败——整体回滚、审批不生效（5003，fail-closed，§6.1 偏离 M3）。 */
    APPROVAL_AUDIT_UNAVAILABLE(5003, "审批审计写入不可用，本次审批已拒绝并回滚"),

    /** 目标向量索引与当前模型向量空间不兼容。 */
    VECTOR_INDEX_INCOMPATIBLE(4093, "向量索引不兼容"),

    /** 向量索引任务状态冲突（并发或状态前置条件不满足）。 */
    VECTOR_INDEX_STATE_CONFLICT(4094, "向量索引任务状态冲突"),

    /** 向量索引写入或数量核对失败（已记录可恢复状态，可重试）。 */
    VECTOR_INDEX_FAILED(4223, "向量索引处理失败"),

    /** 未预期的系统兜底错误。 */
    SYSTEM_ERROR(5000, "系统繁忙，请稍后重试");

    private final Integer code;

    private final String msg;

    ResultCode(Integer code, String msg) {
        this.code = code;
        this.msg = msg;
    }
}
