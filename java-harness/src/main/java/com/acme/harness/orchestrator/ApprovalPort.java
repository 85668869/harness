package com.acme.harness.orchestrator;

import com.acme.harness.agent.AgentContext;

/**
 * 人工确认端口（HITL 抽象）。
 * 生产实现：向 IM/钉钉推确认卡片并阻塞/回调等待用户点头；测试：注入自动批准/拒绝的桩。
 */
@FunctionalInterface
public interface ApprovalPort {
    boolean awaitApproval(AgentContext ctx, Stage stage);
}
