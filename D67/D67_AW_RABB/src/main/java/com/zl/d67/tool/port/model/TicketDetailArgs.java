package com.zl.d67.tool.port.model;

/**
 * 工单详情入参（§7.1）。
 *
 * <p>ticketRef 只接受本仓派生形态 {@code CAND-[0-9a-f]{12}}（ownerTag4+contentTag8，
 * 见 SessionDerivedTicketAdapter 类注释）——业务工单号形态（TK-…）在 G1 schema
 * pattern 即拒（H2/KP2：禁伪造业务工单号，也禁把外部编号送进本仓冒充可查）。</p>
 */
public record TicketDetailArgs(String ticketRef) {
}
