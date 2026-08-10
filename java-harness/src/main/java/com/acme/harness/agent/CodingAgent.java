package com.acme.harness.agent;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

/**
 * 编码 Agent —— 包壳 Claude Code（不重写 Agent）。
 * 复用已实测的 /dev-story；红线"测试没过不算完成"由独立再跑 mvn test 兜底。
 */
@Component
public class CodingAgent implements Agent {

    @Override
    public AgentResult run(AgentContext ctx) {
        if (ctx.storyFile() == null) {
            return new AgentResult(false, List.of(), Map.of(), "缺少 story 文件");
        }
        try {
            int dev = exec(ctx.targetRepo(), "claude", "-p", "/dev-story " + ctx.storyFile());
            int test = exec(ctx.targetRepo(), "mvn", "-q", "test");   // 独立验证，生成/评估分离
            boolean ok = dev == 0 && test == 0;
            return new AgentResult(ok, List.of(),
                    Map.of("story", ctx.storyFile().toString()),
                    ok ? "编码完成，mvn test 通过" : "编码/测试失败(dev=" + dev + ",test=" + test + ")");
        } catch (IOException | InterruptedException e) {
            Thread.currentThread().interrupt();
            return new AgentResult(false, List.of(), Map.of(), "编码子进程异常: " + e.getMessage());
        }
    }

    private int exec(Path workDir, String... cmd) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(cmd).directory(workDir.toFile()).inheritIO().start();
        if (!p.waitFor(30, TimeUnit.MINUTES)) {
            p.destroyForcibly();
            throw new IOException("子进程超时: " + String.join(" ", cmd));
        }
        return p.exitValue();
    }

    @Override public String name() { return "coding-agent"; }
}
