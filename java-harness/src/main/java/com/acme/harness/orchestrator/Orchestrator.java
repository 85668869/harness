package com.acme.harness.orchestrator;

import com.acme.harness.agent.Agent;
import com.acme.harness.agent.AgentContext;
import com.acme.harness.agent.AgentResult;
import com.acme.harness.gate.Gate;
import com.acme.harness.state.RequirementState;
import com.acme.harness.state.StateFile;
import com.acme.harness.state.StateMachine;
import com.acme.harness.state.StateStore;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 协调者：驱动一个需求走完状态机。不下场生成，只调度/门禁/汇报/回退。
 * 每阶段两跳（检查点 → in-progress → 检查点），全程持久化以支持断点续接。
 */
@Component
public class Orchestrator {

    private static final Logger log = LoggerFactory.getLogger(Orchestrator.class);

    /** 质量门禁不过时的最大返工次数；超过则中止（Recovery 三分级里的"必须中止"）。 */
    static final int MAX_REWORK = 3;

    private final StateMachine sm;
    private final StateStore store;
    private final Workflow workflow;
    private final ApprovalPort approvals;
    private final Map<String, Agent> agents;
    private final Map<String, Gate> gates;

    public Orchestrator(StateMachine sm, StateStore store, Workflow workflow, ApprovalPort approvals,
                        List<Agent> agentList, List<Gate> gateList) {
        this.sm = sm;
        this.store = store;
        this.workflow = workflow;
        this.approvals = approvals;
        this.agents = agentList.stream().collect(Collectors.toMap(Agent::name, Function.identity()));
        this.gates = gateList.stream().collect(Collectors.toMap(Gate::name, Function.identity()));
    }

    /** 从需求目录的 state.yaml 当前状态驱动（可重入）。 */
    public DriveOutcome drive(AgentContext ctx) {
        StateFile s = load(ctx.requirementDir());

        // 崩溃恢复：若停在 in-progress，退回其检查点重跑该阶段
        workflow.checkpointOf(s.current).ifPresent(cp -> {
            log.info("恢复：{} 属未完成阶段，回退到检查点 {}", s.current, cp);
            s.apply(sm.rollback(s.current, cp, "resume from in-progress"));
            save(ctx.requirementDir(), s);
        });

        while (!s.current.terminal()) {
            var stageOpt = workflow.stageFrom(s.current, ctx.level());
            if (stageOpt.isEmpty()) break;
            Stage stage = stageOpt.get();

            // 跳1：进入 in-progress（持久化，支持断点续接）
            s.apply(sm.advance(s.current, stage.inProgress(), "start " + stage.agent(), "orchestrator"));
            save(ctx.requirementDir(), s);

            AgentResult r = require(agents, stage.agent(), "agent").run(ctx);
            if (!r.ok()) {
                log.warn("[{}] 失败: {} → 回退 {}", stage.agent(), r.summary(), stage.rollbackTo());
                return rollback(ctx, s, stage.rollbackTo(), DriveOutcome.Status.AGENT_FAILED);
            }

            Gate.GateResult gr = require(gates, stage.gate(), "gate").check(ctx, r);
            if (gr.humanRequired()) {
                if (!approvals.awaitApproval(ctx, stage)) {
                    log.info("[{}] 人工拒绝 → 回退 {}", stage.gate(), stage.rollbackTo());
                    return rollback(ctx, s, stage.rollbackTo(), DriveOutcome.Status.HUMAN_REJECTED);
                }
            } else if (!gr.passed()) {
                // 质量门禁不过（如评测未达标）：自动回退返工，带重试上限（反馈闭环）
                if (s.retryCount + 1 > MAX_REWORK) {
                    log.warn("[{}] 反复不过，已达返工上限 {} → 中止", stage.gate(), MAX_REWORK);
                    return rollback(ctx, s, stage.rollbackTo(), DriveOutcome.Status.ABORTED);
                }
                s.retryCount++;
                log.info("[{}] 未达标（第 {} 次返工）→ 回退 {} 重做", stage.gate(), s.retryCount, stage.rollbackTo());
                s.apply(sm.rollback(s.current, stage.rollbackTo(), "rework#" + s.retryCount));
                save(ctx.requirementDir(), s);
                continue;   // 回退后继续循环，从检查点重跑
            }

            // 跳2：到达检查点
            s.apply(sm.advance(s.current, stage.done(), r.summary(), stage.agent()));
            s.lastStablePoint = s.current;
            save(ctx.requirementDir(), s);
            log.info("→ {}", s.current);
        }
        return new DriveOutcome(DriveOutcome.Status.COMPLETED, s.current);
    }

    private DriveOutcome rollback(AgentContext ctx, StateFile s, RequirementState to, DriveOutcome.Status st) {
        s.apply(sm.rollback(s.current, to, st.name()));
        save(ctx.requirementDir(), s);
        return new DriveOutcome(st, s.current);
    }

    private static <T> T require(Map<String, T> m, String key, String kind) {
        T v = m.get(key);
        if (v == null) throw new IllegalStateException("未注册的 " + kind + ": " + key);
        return v;
    }

    private StateFile load(java.nio.file.Path dir) {
        try { return store.load(dir); } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    private void save(java.nio.file.Path dir, StateFile s) {
        try { store.save(dir, s); } catch (IOException e) { throw new UncheckedIOException(e); }
    }
}
