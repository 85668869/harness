package com.acme.harness.web;

import com.acme.harness.llm.LlmClient;
import com.acme.harness.llm.OpenAiCompatLlmClient;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * 有状态需求 REST（产品化 P2：服务端自驱 + HITL）。
 * 创建即由 {@link DriveService} 后台自驱流水线；到人工门禁自动暂停，approve/reject 唤醒恢复。
 * 每个响应都并入驱动态（running / pending 门禁），供前端轮询渲染。
 */
@RestController
@RequestMapping("/api/requirements")
@CrossOrigin
public class RequirementController {

    private final RequirementService svc;
    private final DriveService drive;
    private final LlmClient defaultLlm;

    public RequirementController(RequirementService svc, DriveService drive, LlmClient defaultLlm) {
        this.svc = svc;
        this.drive = drive;
        this.defaultLlm = defaultLlm;
    }

    @GetMapping
    public List<Map<String, Object>> list(@RequestAttribute(name = "user", required = false) String user) throws IOException {
        List<Map<String, Object>> items = svc.list(user);
        for (Map<String, Object> it : items) mergeStatus(it, (String) it.get("id"));
        return items;
    }

    @GetMapping("/{id}")
    public Map<String, Object> get(@PathVariable String id,
                                   @RequestAttribute(name = "user", required = false) String user) throws IOException {
        authz(id, user);
        return mergeStatus(svc.detail(id), id);
    }

    /** 评测集：已归档需求的真实测试/评测结论累计 + 通过率（回归看板）。 */
    @GetMapping("/-/evalset")
    public Map<String, Object> evalset() throws IOException {
        return svc.evalSet();
    }

    /** 用量/成本：跨所有需求的 token 用量聚合 + 估算成本（可观测）。 */
    @GetMapping("/-/usage")
    public Map<String, Object> usage() throws IOException {
        return svc.usage();
    }

    /** 创建需求并启动服务端自驱（用 body.llm 覆盖模型则仅存内存，驱动期间使用，不落盘）。 */
    @PostMapping
    @SuppressWarnings("unchecked")
    public Map<String, Object> create(@RequestBody Map<String, Object> body,
                                      @RequestAttribute(name = "user", required = false) String user) throws IOException {
        Map<String, Object> repo = body.get("repo") instanceof Map ? (Map<String, Object>) body.get("repo") : null;
        Map<String, Object> d = svc.create(str(body.get("name")), str(body.get("prd")), user, repo);
        String id = (String) d.get("id");
        drive.launch(id, override(body));
        return mergeStatus(svc.detail(id), id);
    }

    /** 人工门禁：通过。stage=design|code|archive。 */
    @PostMapping("/{id}/approve/{stage}")
    public Map<String, Object> approve(@PathVariable String id, @PathVariable String stage,
                                       @RequestAttribute(name = "user", required = false) String user) throws IOException {
        authz(id, user);
        drive.decide(id, stage, true, "");
        return mergeStatus(svc.detail(id), id);
    }

    /** 人工门禁：驳回（带反馈重跑本阶段）。stage=design|code。 */
    @PostMapping("/{id}/reject/{stage}")
    public Map<String, Object> reject(@PathVariable String id, @PathVariable String stage,
                                      @RequestBody(required = false) Map<String, Object> body,
                                      @RequestAttribute(name = "user", required = false) String user) throws IOException {
        authz(id, user);
        drive.decide(id, stage, false, str(body == null ? null : body.get("feedback")));
        return mergeStatus(svc.detail(id), id);
    }

    /** 删除需求（取消驱动 + 清数据/沙箱）。 */
    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable String id,
                                      @RequestAttribute(name = "user", required = false) String user) throws IOException {
        authz(id, user);
        drive.cancel(id);
        svc.delete(id);
        return Map.of("ok", true, "id", id);
    }

    /** 继续驱动（重启后线程丢失/异常时的兜底；resumeAll 通常已自动拉起）。 */
    @PostMapping("/{id}/resume")
    public Map<String, Object> resume(@PathVariable String id,
                                      @RequestAttribute(name = "user", required = false) String user) throws IOException {
        authz(id, user);
        drive.launch(id);
        return mergeStatus(svc.detail(id), id);
    }

    /** 需求不存在 / 非法 id → 404（而非 500）。 */
    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Map<String, Object> notFound(IllegalArgumentException e) {
        return Map.of("error", "not_found", "message", e.getMessage());
    }

    // ——— helpers ———

    /** 多用户归属校验：具名用户只能访问自己拥有的需求（public/default 为单租户共享，放行）。 */
    private void authz(String id, String user) {
        if (user == null || user.equals("public") || user.equals("default")) return;
        if (!user.equals(svc.ownerOf(id))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "无权访问该需求");
        }
    }

    private Map<String, Object> mergeStatus(Map<String, Object> detail, String id) {
        detail.put("running", drive.isRunning(id));
        detail.put("pending", drive.pending(id));   // design|code|archive|null
        return detail;
    }

    /** body.llm = {baseUrl,model,apiKey} 三者齐全 → 临时模型（仅内存）；否则默认 bean。 */
    private LlmClient override(Map<String, Object> body) {
        Object o = body.get("llm");
        if (o instanceof Map<?, ?> m) {
            String key = str(m.get("apiKey")), base = str(m.get("baseUrl")), model = str(m.get("model"));
            if (!key.isBlank() && !base.isBlank() && !model.isBlank()) {
                return new OpenAiCompatLlmClient(key, base, model, 4096);
            }
        }
        return null;   // 用默认
    }

    private static String str(Object o) {
        return o == null ? "" : o.toString();
    }
}
