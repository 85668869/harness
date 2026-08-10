package com.acme.harness.web;

import static com.acme.harness.state.RequirementState.*;

import com.acme.harness.llm.LlmClient;
import com.acme.harness.state.RequirementState;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

/**
 * 服务端自驱 + 人在环（HITL）——产品化 P2。
 *
 * <p>镜像 {@code Orchestrator.drive()} 语义，但面向 Web/Docker 可运行的三阶段（方案/编码/评测），
 * 复用引擎真 StateMachine+StateStore（经 {@link RequirementService}）：
 * <ul>
 *   <li>后台线程自驱：CLARIFIED→生成方案、STORY_READY→生成代码、EVALUATING→评测、EVAL_PASSED→归档，全自动推进；</li>
 *   <li>人工门禁异步暂停：到 DESIGNING/CODING（及归档）时，工作线程 park 在一个 per-需求的 future 上，
 *       Web 侧 approve/reject 通过 {@link #decide} 完成该 future 唤醒线程（不重跑已产出的阶段）；</li>
 *   <li>反馈闭环：驳回→回退+带反馈重跑；评测不达标→自动回退编码返工；</li>
 *   <li>崩溃恢复：状态落盘，重启后 {@link #resumeAll} 对未完成需求重新拉起驱动（停在人工门禁的会再次 park 等审批）。</li>
 * </ul>
 * 每需求选用的模型（自带 key）只存内存 {@link #clients}，绝不落盘；重启后回退服务器默认模型。
 */
@Service
public class DriveService {

    private static final Logger log = LoggerFactory.getLogger(DriveService.class);

    private final RequirementService svc;
    private final LlmClient defaultLlm;

    private final ExecutorService pool = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "drive-worker");
        t.setDaemon(true);
        return t;
    });

    private final Set<String> running = ConcurrentHashMap.newKeySet();
    private final Map<String, LlmClient> clients = new ConcurrentHashMap<>();
    private final Map<String, String> pendingGate = new ConcurrentHashMap<>();          // id → 待审阶段 design|code|archive
    private final Map<String, CompletableFuture<Decision>> waiters = new ConcurrentHashMap<>();
    private final Set<String> cancelled = ConcurrentHashMap.newKeySet();

    public record Decision(boolean approved, String feedback) {}

    public DriveService(RequirementService svc, LlmClient defaultLlm) {
        this.svc = svc;
        this.defaultLlm = defaultLlm;
    }

    // ——— 对外 ———

    /** 启动/续跑某需求的驱动（幂等）。client 为该需求选用的模型（可空→默认）。 */
    public void launch(String id, LlmClient client) {
        if (client != null) clients.put(id, client);
        if (!running.add(id)) return;          // 已在驱动
        pool.submit(() -> {
            try { driveLoop(id); }
            catch (Exception e) { log.error("驱动 {} 异常: {}", id, e.toString()); }
            finally { running.remove(id); waiters.remove(id); pendingGate.remove(id); }
        });
    }

    public void launch(String id) { launch(id, null); }

    /** Web 侧投递人工决定；命中当前待审门禁则唤醒工作线程，返回 true。 */
    public boolean decide(String id, String stage, boolean approved, String feedback) {
        CompletableFuture<Decision> f = waiters.get(id);
        if (f == null || !stage.equals(pendingGate.get(id))) {
            if (!running.contains(id)) launch(id);   // 线程可能已因重启丢失，先拉起，让用户重试
            return false;
        }
        return f.complete(new Decision(approved, feedback));
    }

    /** 取消并遗忘某需求的驱动（删除前调用）：唤醒 park 的工作线程并使其退出，不再对该需求做任何操作。 */
    public void cancel(String id) {
        cancelled.add(id);
        clients.remove(id);
        CompletableFuture<Decision> f = waiters.remove(id);
        if (f != null) f.complete(new Decision(false, "cancelled"));
        pendingGate.remove(id);
    }

    /** 供 detail/list 合并展示：该需求是否在驱动中、当前 park 在哪个待审门禁（无则 null）。 */
    public boolean isRunning(String id) { return running.contains(id); }
    public String pending(String id) { return pendingGate.get(id); }

    /** 服务重启后，对所有未完成需求重新拉起驱动。 */
    @EventListener(ApplicationReadyEvent.class)
    public void resumeAll() {
        try {
            for (String id : svc.allIds()) {
                RequirementState st = svc.currentState(id);
                if (st != null && !st.terminal()) {
                    log.info("重启续跑需求 {} @ {}", id, st);
                    launch(id);
                }
            }
        } catch (IOException e) {
            log.warn("重启续跑扫描失败: {}", e.getMessage());
        }
    }

    // ——— 驱动循环 ———

    private void driveLoop(String id) throws IOException, InterruptedException {
        while (true) {
            if (cancelled.remove(id)) return;                            // 已取消（删除）→ 退出
            RequirementState st = svc.currentState(id);
            if (st == null || st.terminal()) return;
            LlmClient llm = clients.getOrDefault(id, defaultLlm);
            switch (st) {
                case CLARIFIED  -> svc.runDesign(id, llm, svc.consumeFeedback(id, "design"));
                case DESIGNING  -> {
                    Decision d = awaitDecision(id, "design");
                    if (cancelled.remove(id)) return;
                    if (d.approved()) svc.approveDesign(id); else svc.rejectDesign(id, d.feedback());
                }
                case STORY_READY -> svc.runCode(id, llm, svc.consumeFeedback(id, "code"));
                case CODING     -> {
                    Decision d = awaitDecision(id, "code");
                    if (cancelled.remove(id)) return;
                    if (d.approved()) svc.approveCode(id); else svc.rejectCode(id, d.feedback());
                }
                case EVALUATING -> svc.runEval(id, llm);                 // 达标→EVAL_PASSED；不达标→回退 STORY_READY 自动返工
                case EVAL_PASSED -> {
                    awaitDecision(id, "archive");                        // 最终人工确认（仅“完成并归档”）
                    if (cancelled.remove(id)) return;
                    svc.finish(id);
                }
                default -> { log.warn("需求 {} 停在无驱动分支的状态 {}", id, st); return; }
            }
        }
    }

    /** 在人工门禁上 park，直到 Web 侧投递决定。 */
    private Decision awaitDecision(String id, String stage) throws InterruptedException {
        CompletableFuture<Decision> f = new CompletableFuture<>();
        pendingGate.put(id, stage);      // 先登记待审，再放 waiter（保证 decide 看到 waiter 时 pendingGate 已就绪）
        waiters.put(id, f);
        try {
            return f.get();
        } catch (ExecutionException e) {
            return new Decision(false, "内部错误：" + e.getMessage());
        } finally {
            waiters.remove(id);
            pendingGate.remove(id);
        }
    }
}
