package com.acme.harness.eval;

import com.acme.harness.agent.AgentContext;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 执行型评测器（无需 key）：在目标工程跑构建测试命令，按通过率判达标（SWE-bench 式客观评测）。
 * 命令执行抽象为 CommandRunner，便于测试注入；默认用真实子进程。
 */
public class ExecutionEvaluator implements Evaluator {

    /** 命令执行抽象。 */
    @FunctionalInterface
    public interface CommandRunner {
        Result run(Path workDir, List<String> command);
    }

    public record Result(int exitCode, String stdout) {}

    /** 匹配 Surefire 摘要：Tests run: N, Failures: F, Errors: E（取最后一次出现）。 */
    private static final Pattern SUMMARY =
        Pattern.compile("Tests run:\\s*(\\d+),\\s*Failures:\\s*(\\d+),\\s*Errors:\\s*(\\d+)");

    private final CommandRunner runner;
    private final List<String> command;

    public ExecutionEvaluator(CommandRunner runner, List<String> command) {
        this.runner = runner;
        this.command = command;
    }

    @Override
    public Verdict evaluate(AgentContext ctx) {
        Result r = runner.run(ctx.targetRepo(), command);

        int total = -1, bad = 0;
        Matcher m = SUMMARY.matcher(r.stdout());
        while (m.find()) {                       // 取最后一次摘要（多模块时是汇总行）
            total = Integer.parseInt(m.group(1));
            bad = Integer.parseInt(m.group(2)) + Integer.parseInt(m.group(3));
        }

        if (total >= 0) {
            double score = total == 0 ? 1.0 : (double) (total - bad) / total;
            boolean passed = r.exitCode() == 0 && bad == 0;
            return new Verdict(passed, score, "tests=" + total + " failed=" + bad + " exit=" + r.exitCode());
        }
        // 无测试摘要：以退出码兜底
        boolean passed = r.exitCode() == 0;
        return new Verdict(passed, passed ? 1.0 : 0.0, "无测试摘要，exit=" + r.exitCode());
    }

    /** 默认真实子进程执行器（合并 stderr，捕获 stdout，30 分钟超时）。 */
    public static CommandRunner processRunner() {
        return (workDir, command) -> {
            try {
                Process p = new ProcessBuilder(command)
                        .directory(workDir.toFile())
                        .redirectErrorStream(true)
                        .start();
                String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                if (!p.waitFor(30, TimeUnit.MINUTES)) {
                    p.destroyForcibly();
                    throw new IOException("命令超时: " + String.join(" ", command));
                }
                return new Result(p.exitValue(), out);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RuntimeException(e);
            }
        };
    }
}
