package com.acme.harness.web;

import static com.acme.harness.state.RequirementState.*;

import com.acme.harness.agent.AgentContext;
import com.acme.harness.agent.AgentContext.ComplexityLevel;
import com.acme.harness.agent.AgentResult;
import com.acme.harness.agent.DesignAgent;
import com.acme.harness.eval.ExecutionEvaluator;
import com.acme.harness.llm.LlmClient;
import com.acme.harness.llm.OpenAiCompatLlmClient;
import com.acme.harness.retrieval.CodeRetriever;
import com.acme.harness.retrieval.Redactor;
import com.acme.harness.state.RequirementState;
import com.acme.harness.state.StateFile;
import com.acme.harness.state.StateMachine;
import com.acme.harness.state.StateStore;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 有状态的需求服务（产品化 P1 地基）：把 REST 层从"无状态直调 Agent"升级为
 * 跑在真 {@link StateMachine} + {@link StateStore} 上——每个需求一目录，状态/流转/产物落盘，
 * 支持列出与断点续接。未实现的阶段（澄清/拆解/测试/部署）作为合法 pass-through 自动跳过并记入审计，
 * 不改核心枚举 allowedNext（因此不破坏既有状态机测试）。
 */
@Service
public class RequirementService {

    private static final Logger log = LoggerFactory.getLogger(RequirementService.class);

    private static final String EVAL_SYS = """
        你是独立评测裁判，未参与实现。判断产出是否满足需求与验收点。
        只输出 JSON：{"passed": true|false, "score": 0.0~1.0, "reason": "一句话理由"}
        """;
    private static final String CODETEST_SYS = """
        你是资深 Java 工程师，实践 TDD。根据需求产出：实现代码 + JUnit 5 单元测试，二者自洽、能编译并跑绿。
        硬约束：
        - Java 21；可用包结构（package 声明），允许多文件、多类。
        - 测试用 JUnit 5：import org.junit.jupiter.api.Test 与 static org.junit.jupiter.api.Assertions.*；
          用 @Test 方法 + assertEquals/assertThrows/assertTrue 等，覆盖核心行为与关键边界；
          每个断言的期望值必须你亲自正确计算并复核（错误的期望会让正确实现被误判）。
        - 只依赖 JDK 标准库 + JUnit 5（org.junit.jupiter.*）；不要引入 Spring/其它第三方库/外部资源（无网络、无数据库、无磁盘 IO）。
        - 每个文件严格用如下格式分隔（不要 markdown 围栏、不要多余解释），路径含包目录：
          <<<FILE src/main/java/com/acme/Foo.java>>>
          <完整文件内容>
          <<<END>>>
          实现放 src/main/java/... ，测试放 src/test/java/... 。
        """;
    private static final java.util.regex.Pattern FILE_BLOCK =
        java.util.regex.Pattern.compile("<<<FILE[ \\t]+([^>\\r\\n]+?)[ \\t]*>>>[ \\t]*\\r?\\n(.*?)<<<END>>>",
                java.util.regex.Pattern.DOTALL);
    private static final int MAX_CODE_REPAIRS = 2;
    /** 绿地模式内层测试脚本（javac 编译全部 + JUnit 控制台跑 @Test）。 */
    private static final String GREENFIELD_SCRIPT =
        "javac -cp /opt/junit.jar -d out $(find . -name '*.java') 2>&1 && "
        + "timeout 60 java -Xmx256m -jar /opt/junit.jar execute --class-path out --scan-class-path "
        + "--fail-if-no-tests --disable-banner --details=summary 2>&1";
    /** 真实仓库模式：基于现有代码产出改动。 */
    private static final String REPO_SYS = """
        你是资深工程师，在【现有代码仓库】上按需求做最小改动。硬约束：
        - 只输出需要新增或修改的文件；修改现有文件要给出该文件的【完整新内容】（不是片段/diff）。
        - 遵循仓库既有的语言、框架、目录结构与代码风格；复用现有类/方法，别另起炉灶。
        - 补齐能覆盖本需求的测试（用仓库既有的测试框架与目录）。
        - 不改与本需求无关的文件；不要动构建配置除非必须。
        - 每个文件严格用如下格式（不要 markdown 围栏、不要解释），路径相对仓库根：
          <<<FILE 相对/路径/File.ext>>>
          <完整文件内容>
          <<<END>>>
        """;

    private final StateMachine sm;
    private final StateStore store;
    private final Path root;
    private final Path sandboxRoot;   // 代码执行沙箱根（独立于数据卷）
    private final boolean hardened;    // 是否降权到非 root 沙箱用户执行
    private final ObjectMapper om = new ObjectMapper();

    public RequirementService(StateMachine sm, StateStore store) {
        this.sm = sm;
        this.store = store;
        String dir = System.getenv("REQ_STORE_DIR");
        this.root = Path.of(dir == null || dir.isBlank() ? "data/requirements" : dir);
        try {
            Files.createDirectories(root);
        } catch (IOException e) {
            throw new UncheckedIOException("无法创建需求存储目录 " + root, e);
        }
        // 代码执行沙箱根：优先 /sandbox（Docker 镜像里非 root 用户 sandbox 拥有，独立于数据卷）
        String sb = System.getenv("SANDBOX_DIR");
        Path sr = Path.of(sb == null || sb.isBlank() ? "/sandbox" : sb);
        boolean canHarden = "root".equals(System.getProperty("user.name")) && Files.isDirectory(sr)
                && (Files.exists(Path.of("/bin/su")) || Files.exists(Path.of("/usr/bin/su")));
        if (!Files.isDirectory(sr)) {
            try { sr = Files.createDirectories(root.resolve("_sandbox")); } catch (IOException e) { sr = root; }
        }
        this.sandboxRoot = sr;
        this.hardened = canHarden;
        // 收紧数据目录权限：非 root 的沙箱用户不可穿越读取其他需求（含 usage/state）
        try {
            Files.setPosixFilePermissions(root, java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
        } catch (Exception ignore) { /* 非 POSIX/本地开发忽略 */ }
        log.info("存储根={} 代码沙箱根={} 隔离模式={}",
                root.toAbsolutePath(), sandboxRoot.toAbsolutePath(), hardened ? "非root+清env+ulimit" : "清env+ulimit");
    }

    // ——— 生命周期 ———

    /** 创建需求：落盘 PRD，进入状态机；澄清阶段暂无 Agent，自动跳过到 CLARIFIED（待生成方案）。 */
    public Map<String, Object> create(String name, String prd, String owner, Map<String, Object> repo) throws IOException {
        String id = "req-" + Long.toString(System.currentTimeMillis(), 36)
                + "-" + UUID.randomUUID().toString().substring(0, 4);
        Path dir = root.resolve(id);
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("prd.md"), prd == null ? "" : prd);
        Files.writeString(dir.resolve("owner.txt"), owner == null || owner.isBlank() ? "public" : owner);
        if (repo != null && repo.get("url") != null && !repo.get("url").toString().isBlank()) {
            Files.writeString(dir.resolve("repo.json"), om.writeValueAsString(repo));   // 关联真实仓库 → 代码阶段走仓库模式
        }
        String nm = (name == null || name.isBlank()) ? firstLine(prd, id) : name;
        StateFile s = new StateFile(id, nm, "L3", REQUIREMENT_RECEIVED);
        s.apply(sm.advance(REQUIREMENT_RECEIVED, CLARIFYING, "start clarify", "system"));
        s.apply(sm.advance(CLARIFYING, CLARIFIED, "澄清自动跳过（暂无 clarify-agent）", "system"));
        store.save(dir, s);
        log.info("创建需求 {} “{}”", id, nm);
        return detail(id);
    }

    /** 生成/重跑技术方案。current 为 CLARIFIED（首次）或 DESIGNING（带反馈重跑）。 */
    public Map<String, Object> runDesign(String id, LlmClient llm, String feedback) throws IOException {
        Path dir = dir(id);
        StateFile s = store.load(dir);
        if (s.current == CLARIFIED) {
            s.apply(sm.advance(CLARIFIED, DESIGNING, "start design", "design-agent"));
        } else if (s.current != DESIGNING) {
            throw badState(s.current, "CLARIFIED 或 DESIGNING");
        }
        String prd = readIf(dir, "prd.md");
        Files.writeString(dir.resolve("spec.md"),
                prd + (feedback == null || feedback.isBlank() ? "" : "\n\n## 评审反馈（本轮需修正）\n" + feedback));
        var agent = new DesignAgent(llm, new CodeRetriever(new Redactor()));
        var ctx = new AgentContext(dir, dir, dir.resolve("_no_constitution_"), null, ComplexityLevel.L3);
        AgentResult r = agent.run(ctx);
        recordUsage(dir, "design");
        String plan = Files.exists(dir.resolve("plan.md")) ? Files.readString(dir.resolve("plan.md")) : r.summary();
        store.save(dir, s);
        return detail(id);
    }

    /** 审核方案：通过 → 拆解自动跳过 → STORY_READY（待编码）。 */
    public Map<String, Object> approveDesign(String id) throws IOException {
        Path dir = dir(id);
        StateFile s = store.load(dir);
        requireState(s.current, DESIGNING);
        s.apply(sm.advance(DESIGNING, DESIGN_REVIEW_PASSED, "方案审核通过", "human"));
        s.lastStablePoint = DESIGN_REVIEW_PASSED;
        s.apply(sm.advance(DESIGN_REVIEW_PASSED, TASK_SPLITTING, "start split", "system"));
        s.apply(sm.advance(TASK_SPLITTING, STORY_READY, "拆解自动跳过（暂无 split-agent）", "system"));
        store.save(dir, s);
        return detail(id);
    }

    /** 驳回方案：回退到 CLARIFIED，带反馈重跑设计。 */
    public Map<String, Object> rejectDesign(String id, String feedback) throws IOException {
        Path dir = dir(id);
        StateFile s = store.load(dir);
        requireState(s.current, DESIGNING);
        s.retryCount++;
        s.apply(sm.rollback(DESIGNING, CLARIFIED, "方案驳回#" + s.retryCount + "：" + nz(feedback)));
        Files.writeString(dir.resolve("design_fb.txt"), nz(feedback));
        store.save(dir, s);
        return detail(id);
    }

    /**
     * 生成/重跑代码——P3 真测试执行：先据需求产出验收测试 Tests.java（红），
     * 再由 {@link LlmCodingAgent} 产出实现并 javac 编译、java 运行，失败带报错红-绿修复（绿）。
     * 测试结果（真实编译/运行退出码）落 test.json；current 为 STORY_READY（首次）或 CODING（返工）。
     */
    public Map<String, Object> runCode(String id, LlmClient llm, String feedback) throws IOException {
        Path dir = dir(id);
        StateFile s = store.load(dir);
        if (s.current == STORY_READY) {
            s.apply(sm.advance(STORY_READY, CODING, "start coding", "coding-agent"));
        } else if (s.current != CODING) {
            throw badState(s.current, "STORY_READY 或 CODING");
        }
        Map<String, Object> test = Files.exists(dir.resolve("repo.json"))
                ? runOnRepo(id, dir, llm, feedback)
                : runGreenfield(id, dir, llm, feedback);
        Files.writeString(dir.resolve("test.json"), om.writeValueAsString(test));
        store.save(dir, s);
        return detail(id);
    }

    /** 绿地模式：空沙箱里让 LLM 一致产出实现 + JUnit，真 javac 编译/运行 + 红绿修复。 */
    private Map<String, Object> runGreenfield(String id, Path dir, LlmClient llm, String feedback) throws IOException {
        String design = readIf(dir, "plan.md");
        String fb = feedback == null ? "" : feedback;
        Path sandbox = sandboxRoot.resolve(id);
        deleteDir(sandbox);
        Files.createDirectories(sandbox);
        String base = "需求/技术方案：\n" + design + (fb.isBlank() ? "" : "\n\n上轮审核反馈（需修正）：\n" + fb);
        boolean passed = false; String summary = ""; String failure = null;
        for (int attempt = 1; attempt <= MAX_CODE_REPAIRS + 1; attempt++) {
            String prompt = failure == null ? base : base + "\n\n上次编译/运行失败，请修正后重新输出全部文件：\n" + failure;
            int written = writeFileBlocks(sandbox, llm.complete(CODETEST_SYS, prompt));
            recordUsage(dir, "code");
            if (written == 0) { summary = "模型未按 <<<FILE>>> 格式产出文件（第 " + attempt + " 次）"; failure = summary; continue; }
            ExecutionEvaluator.Result rr = hardenedRun(sandbox, GREENFIELD_SCRIPT);
            if (rr.exitCode() == 0) { passed = true; summary = "测试通过（第 " + attempt + " 次尝试，写 " + written + " 文件，真实 javac + JUnit 5）"; break; }
            failure = tail(rr.stdout(), 1500);
            summary = "测试未通过（第 " + attempt + " 次，exit=" + rr.exitCode() + "）";
        }
        Files.writeString(dir.resolve("code.txt"), collectCode(sandbox));
        deleteDir(sandbox);
        return orderedTest(passed, summary, failure);
    }

    /**
     * 真实仓库模式：clone 目标仓库 → 让 LLM 基于现有代码产出改动 → 跑仓库自己的测试命令 → 红绿修复
     * → 产出 git diff（补丁）+ 建分支 harness/&lt;id&gt; 提交；配 GITHUB_TOKEN + github 远端则 push 开 PR。
     */
    private Map<String, Object> runOnRepo(String id, Path dir, LlmClient llm, String feedback) throws IOException {
        JsonNode repo = om.readTree(readIf(dir, "repo.json"));
        String url = repo.path("url").asText("");
        String ref = repo.path("ref").asText("");
        String testCmd = repo.path("testCmd").asText("");
        String design = readIf(dir, "plan.md");
        String fb = feedback == null ? "" : feedback;

        Path work = sandboxRoot.resolve(id);
        deleteDir(work);
        Files.createDirectories(work);
        Path repoDir = work.resolve("repo");

        // 1. clone（root）
        List<String> clone = new java.util.ArrayList<>(List.of("git", "clone", "--depth", "1"));
        if (!ref.isBlank()) { clone.add("--branch"); clone.add(ref); }
        clone.add(authUrl(url)); clone.add(repoDir.toString());   // 私有 github 仓库用 token 认证 clone
        ExecutionEvaluator.Result cr = runAsRootCapture(clone, work);
        if (cr.exitCode() != 0 || !Files.isDirectory(repoDir.resolve(".git"))) {
            deleteDir(work);
            return orderedTest(false, "克隆仓库失败：" + url, tail(scrub(cr.stdout()), 800));
        }

        String cmd = testCmd.isBlank() ? detectTestCmd(repoDir) : testCmd;
        String tree = repoTree(repoDir);
        String codeCtx;
        try { codeCtx = new CodeRetriever(new Redactor()).contextFor(repoDir, keywords(design + " " + fb), 16); }
        catch (Exception e) { codeCtx = "（检索失败：" + e.getMessage() + "）"; }

        boolean passed = false; String summary = ""; String failure = null;
        for (int attempt = 1; attempt <= MAX_CODE_REPAIRS + 1; attempt++) {
            String prompt = "技术方案：\n" + design
                    + (fb.isBlank() ? "" : "\n\n审核反馈：\n" + fb)
                    + "\n\n仓库文件树（节选）：\n" + tree
                    + "\n\n相关现有代码（脱敏节选）：\n" + codeCtx
                    + (failure == null ? "" : "\n\n上次测试失败，请据报错修正后重新输出全部改动文件：\n" + failure);
            int written = writeFileBlocks(repoDir, llm.complete(REPO_SYS, prompt));
            recordUsage(dir, "code");
            if (written == 0) { summary = "模型未按 <<<FILE>>> 产出改动（第 " + attempt + " 次）"; failure = summary; continue; }
            ExecutionEvaluator.Result rr = hardenedRun(repoDir, cmd + " 2>&1");
            if (rr.exitCode() == 0) { passed = true; summary = "仓库测试通过（第 " + attempt + " 次，命令：" + cmd + "）"; break; }
            failure = tail(rr.stdout(), 1800);
            summary = "仓库测试未通过（第 " + attempt + " 次 exit=" + rr.exitCode() + "，命令：" + cmd + "）";
        }

        // 产出 diff + 建分支提交（git as root，safe.directory=*）
        runAsRootCapture(List.of("git", "-C", repoDir.toString(), "add", "-A"), work);
        // 剔除构建产物，避免污染 diff/提交（真实仓库通常已 .gitignore，此为兜底）
        runAsRootCapture(List.of("git", "-C", repoDir.toString(), "reset", "-q", "--",
                "out", "target", "build", "dist", "node_modules", "bin", ".gradle", ":(glob)**/*.class"), work);
        String diff = runAsRootCapture(List.of("git", "-C", repoDir.toString(), "diff", "--cached"), work).stdout();
        String branch = "harness/" + id;
        runAsRootCapture(List.of("git", "-C", repoDir.toString(), "checkout", "-b", branch), work);
        runAsRootCapture(List.of("git", "-C", repoDir.toString(), "commit", "-m", "harness: " + firstLine(design, id)), work);
        Files.writeString(dir.resolve("diff.txt"), diff.isBlank() ? "（无改动）" : diff);
        Files.writeString(dir.resolve("code.txt"), diff.isBlank() ? collectCode(repoDir) : diff);

        String prUrl = maybeOpenPr(repo, repoDir, branch, design, work);

        Map<String, Object> t = orderedTest(passed, summary, failure);
        t.put("mode", "repo");
        t.put("diffLines", diff.isBlank() ? 0 : diff.split("\n", -1).length);
        if (prUrl != null) t.put("prUrl", prUrl);
        deleteDir(work);
        return t;
    }

    private Map<String, Object> orderedTest(boolean passed, String summary, String failure) {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("passed", passed);
        t.put("summary", summary);
        t.put("output", failure == null ? "" : failure);
        return t;
    }

    /** 探测仓库测试命令（best-effort；真实仓库建议创建时显式配 testCmd）。 */
    private String detectTestCmd(Path repo) {
        if (Files.exists(repo.resolve("mvnw"))) return "chmod +x mvnw 2>/dev/null; ./mvnw -q -B test";
        if (Files.exists(repo.resolve("pom.xml"))) return "mvn -q -B test";
        if (Files.exists(repo.resolve("gradlew"))) return "chmod +x gradlew 2>/dev/null; ./gradlew test";
        if (Files.exists(repo.resolve("package.json"))) return "npm test --silent";
        if (Files.exists(repo.resolve("pyproject.toml")) || Files.exists(repo.resolve("pytest.ini"))
                || Files.exists(repo.resolve("requirements.txt"))) return "pytest -q";
        return GREENFIELD_SCRIPT;   // 兜底：纯 JDK 编译 + JUnit
    }

    private String repoTree(Path repo) throws IOException {
        StringBuilder sb = new StringBuilder();
        try (Stream<Path> st = Files.walk(repo, 6)) {
            st.filter(Files::isRegularFile)
              .filter(p -> !p.toString().contains(java.io.File.separator + ".git" + java.io.File.separator))
              .limit(200)
              .forEach(p -> sb.append(repo.relativize(p)).append('\n'));
        }
        return sb.toString();
    }

    private static final java.util.regex.Pattern KW = java.util.regex.Pattern.compile("[A-Za-z][A-Za-z0-9_]{3,}");
    private static java.util.Set<String> keywords(String s) {
        java.util.LinkedHashSet<String> k = new java.util.LinkedHashSet<>();
        java.util.regex.Matcher m = KW.matcher(s == null ? "" : s);
        while (m.find() && k.size() < 12) k.add(m.group());
        return k;
    }

    /** github https 远端在有 token 时注入认证；其余原样返回。 */
    private String authUrl(String url) {
        String token = System.getenv("GITHUB_TOKEN");
        if (token != null && !token.isBlank() && url.startsWith("https://github.com/")) {
            return "https://x-access-token:" + token + "@" + url.substring("https://".length());
        }
        return url;
    }

    /** 从要落盘/记录的文本里抹掉 token，避免泄露。 */
    private String scrub(String s) {
        String token = System.getenv("GITHUB_TOKEN");
        return (s != null && token != null && !token.isBlank()) ? s.replace(token, "***") : s;
    }

    /** Layer B：配 GITHUB_TOKEN + github https 远端 → push 分支并开 PR，返回 PR url；否则 null（diff 即交付物）。 */
    private String maybeOpenPr(JsonNode repo, Path repoDir, String branch, String design, Path work) {
        String token = System.getenv("GITHUB_TOKEN");
        String url = repo.path("url").asText("");
        if (token == null || token.isBlank()) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("github\\.com[/:]([^/]+)/([^/.]+)").matcher(url);
        if (!m.find()) return null;
        String owner = m.group(1), name = m.group(2), base = repo.path("ref").asText("main");
        try {
            String pushUrl = "https://x-access-token:" + token + "@github.com/" + owner + "/" + name + ".git";
            ExecutionEvaluator.Result pr = runAsRootCapture(List.of("git", "-C", repoDir.toString(), "push", pushUrl, branch), work);
            if (pr.exitCode() != 0) { log.warn("push 失败: {}", tail(scrub(pr.stdout()), 300)); return null; }
            String body = om.writeValueAsString(Map.of("title", "harness: " + firstLine(design, name),
                    "head", branch, "base", base, "body", "由研发能效系统自动生成。"));
            var req = java.net.http.HttpRequest.newBuilder(java.net.URI.create("https://api.github.com/repos/" + owner + "/" + name + "/pulls"))
                    .header("Authorization", "Bearer " + token).header("Accept", "application/vnd.github+json")
                    .header("content-type", "application/json")
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body)).build();
            var resp = java.net.http.HttpClient.newHttpClient().send(req, java.net.http.HttpResponse.BodyHandlers.ofString());
            return om.readTree(resp.body()).path("html_url").asText(null);
        } catch (Exception e) {
            log.warn("开 PR 失败: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 加固执行 LLM 生成代码：清空环境（key 等机密不进子进程）+ ulimit 资源上限 + -Xmx；
     * hardened 时用 su 降权到非 root 的 sandbox 用户。javac 编译 + JUnit 控制台跑测试，退出码 0 为通过。
     */
    private ExecutionEvaluator.Result hardenedRun(Path execDir, String innerScript) throws IOException {
        String abs = execDir.toAbsolutePath().toString();
        String script = "export PATH=/opt/java/openjdk/bin:/usr/local/bin:/usr/bin:/bin; "
                + "cd '" + abs + "' && ulimit -t 300 -f 400000 -u 512 2>/dev/null; " + innerScript;
        List<String> cmd;
        if (hardened) {
            runAsRoot(List.of("chown", "-R", "sandbox:sandbox", abs));   // 工作目录归属沙箱用户
            cmd = List.of("su", "-s", "/bin/sh", "-c", script, "sandbox");
        } else {
            cmd = List.of("/bin/sh", "-c", script);
        }
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
        pb.environment().clear();   // 关键：不把 LLM_API_KEY 等机密传给子进程
        pb.environment().put("PATH", "/opt/java/openjdk/bin:/usr/local/bin:/usr/bin:/bin");
        pb.environment().put("HOME", "/tmp");
        pb.environment().put("LANG", "C.UTF-8");
        try {
            Process p = pb.start();
            String out = new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            if (!p.waitFor(12, java.util.concurrent.TimeUnit.MINUTES)) {
                p.destroyForcibly();
                return new ExecutionEvaluator.Result(124, out + "\n[执行超时，已强制结束]");
            }
            return new ExecutionEvaluator.Result(p.exitValue(), out);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new ExecutionEvaluator.Result(130, "执行被中断");
        }
    }

    private void runAsRoot(List<String> cmd) {
        try {
            new ProcessBuilder(cmd).redirectErrorStream(true).start()
                    .waitFor(30, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception e) {
            log.warn("root 命令失败: {}", e.getMessage());
        }
    }

    /** 以应用身份（root）执行并捕获输出（git clone/diff/commit/push 等可信操作）。 */
    private ExecutionEvaluator.Result runAsRootCapture(List<String> cmd, Path workDir) {
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
            if (workDir != null) pb.directory(workDir.toFile());
            Process p = pb.start();
            String out = new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            if (!p.waitFor(8, java.util.concurrent.TimeUnit.MINUTES)) { p.destroyForcibly(); return new ExecutionEvaluator.Result(124, out + "\n[超时]"); }
            return new ExecutionEvaluator.Result(p.exitValue(), out);
        } catch (Exception e) {
            return new ExecutionEvaluator.Result(1, "命令异常: " + e.getMessage());
        }
    }

    /** 解析 <<<FILE 路径>>>…<<<END>>> 文件块并写入沙箱（防路径逃逸）。返回写入文件数。 */
    private int writeFileBlocks(Path sandbox, String reply) throws IOException {
        java.util.regex.Matcher m = FILE_BLOCK.matcher(reply == null ? "" : reply);
        int n = 0;
        Path base = sandbox.normalize();
        while (m.find()) {
            String rel = m.group(1).trim();
            if (rel.isEmpty() || rel.contains("..") || !rel.matches("[\\w./-]+")) continue;  // 只接受安全文件名
            Path target = sandbox.resolve(rel).normalize();
            if (!target.startsWith(base)) continue;   // 防逃逸
            try {
                if (target.getParent() != null) Files.createDirectories(target.getParent());
                Files.writeString(target, m.group(2));
                n++;
            } catch (IOException skip) { /* 跳过坏文件块，不让整个编码阶段崩溃 */ }
        }
        return n;
    }

    private static String tail(String s, int n) {
        return s == null ? "" : (s.length() <= n ? s : s.substring(s.length() - n));
    }

    /** 审核代码：通过 → 测试自动跳过 → EVALUATING（待评测）。 */
    public Map<String, Object> approveCode(String id) throws IOException {
        Path dir = dir(id);
        StateFile s = store.load(dir);
        requireState(s.current, CODING);
        boolean testPassed = false;
        String testSummary = "";
        Path tj = dir.resolve("test.json");
        if (Files.exists(tj)) {
            JsonNode n = om.readTree(Files.readString(tj));
            testPassed = n.path("passed").asBoolean(false);
            testSummary = n.path("summary").asText("");
        }
        s.apply(sm.advance(CODING, CODE_REVIEW_PASSED, "代码审核通过", "human"));
        s.lastStablePoint = CODE_REVIEW_PASSED;
        s.apply(sm.advance(CODE_REVIEW_PASSED, TESTING, "start test", "system"));
        RequirementState afterTest = testPassed ? TEST_PASSED : TEST_SKIPPED;
        s.apply(sm.advance(TESTING, afterTest,
                (testPassed ? "测试通过：" : "测试未通过/人工放行：") + testSummary, "test-agent"));
        s.apply(sm.advance(afterTest, EVALUATING, "start eval", "system"));
        store.save(dir, s);
        return detail(id);
    }

    /** 驳回代码：回退到 STORY_READY，带反馈重跑编码。 */
    public Map<String, Object> rejectCode(String id, String feedback) throws IOException {
        Path dir = dir(id);
        StateFile s = store.load(dir);
        requireState(s.current, CODING);
        s.retryCount++;
        s.apply(sm.rollback(CODING, STORY_READY, "代码驳回#" + s.retryCount + "：" + nz(feedback)));
        Files.writeString(dir.resolve("code_fb.txt"), nz(feedback));
        store.save(dir, s);
        return detail(id);
    }

    /** 读取并清除某阶段的驳回反馈（design/code）；用于返工时把反馈带入下一次生成。 */
    public String consumeFeedback(String id, String stage) throws IOException {
        Path p = dir(id).resolve(stage + "_fb.txt");
        if (!Files.exists(p)) return "";
        String fb = Files.readString(p);
        Files.delete(p);
        return fb;
    }

    /** 评测：达标 → EVAL_PASSED（待归档）；不达标 → 回退 STORY_READY 返工（引擎反馈闭环）。 */
    public Map<String, Object> runEval(String id, LlmClient llm) throws IOException {
        Path dir = dir(id);
        StateFile s = store.load(dir);
        requireState(s.current, EVALUATING);
        String prd = readIf(dir, "prd.md");
        String artifact = Files.exists(dir.resolve("code.txt")) ? readIf(dir, "code.txt") : readIf(dir, "plan.md");
        String testCtx = Files.exists(dir.resolve("test.json")) ? "\n\n自动化测试结论：" + readIf(dir, "test.json") : "";
        String reply = llm.complete(EVAL_SYS,
                "需求：\n" + prd + "\n\n产出：\n" + artifact + testCtx + "\n\n请判定（自动化测试已通过是达标的强证据）。");
        recordUsage(dir, "eval");
        boolean passed = false;
        double score = 0.0;
        String reason = "无法解析评测输出";
        try {
            int i = reply.indexOf('{'), j = reply.lastIndexOf('}');
            if (i >= 0 && j > i) {
                JsonNode n = om.readTree(reply.substring(i, j + 1));
                passed = n.path("passed").asBoolean(false);
                score = n.path("score").asDouble(0.0);
                reason = n.path("reason").asText("");
            }
        } catch (Exception ignore) { /* fallthrough */ }
        Files.writeString(dir.resolve("eval.json"),
                om.writeValueAsString(Map.of("passed", passed, "score", score, "reason", reason)));
        if (passed) {
            s.apply(sm.advance(EVALUATING, EVAL_PASSED, "评测达标 score=" + score, "eval-agent"));
            s.lastStablePoint = EVAL_PASSED;
        } else {
            s.retryCount++;
            s.apply(sm.rollback(EVALUATING, STORY_READY, "评测不达标 score=" + score + " → 返工#" + s.retryCount));
        }
        store.save(dir, s);
        return detail(id);
    }

    /** 归档完成：部署阶段暂无 Agent，自动跳过到 COMPLETED（终态）。 */
    public Map<String, Object> finish(String id) throws IOException {
        Path dir = dir(id);
        StateFile s = store.load(dir);
        requireState(s.current, EVAL_PASSED);
        s.apply(sm.advance(EVAL_PASSED, DEPLOYING, "start deploy", "system"));
        s.apply(sm.advance(DEPLOYING, COMPLETED, "部署/归档自动跳过（暂无 deploy-agent）", "system"));
        s.lastStablePoint = COMPLETED;
        store.save(dir, s);
        appendEvalSet(id, s);
        return detail(id);
    }

    /** 归档时把该需求的真实测试/评测结论沉淀到评测集 data/evalset.jsonl（回归可见）。 */
    private void appendEvalSet(String id, StateFile s) {
        try {
            Path dir = dir(id);
            JsonNode ev = Files.exists(dir.resolve("eval.json")) ? om.readTree(readIf(dir, "eval.json")) : null;
            JsonNode tj = Files.exists(dir.resolve("test.json")) ? om.readTree(readIf(dir, "test.json")) : null;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", s.id);
            row.put("name", s.name);
            row.put("testPassed", tj != null && tj.path("passed").asBoolean(false));
            row.put("evalPassed", ev != null && ev.path("passed").asBoolean(false));
            row.put("evalScore", ev != null ? ev.path("score").asDouble(0.0) : 0.0);
            row.put("steps", s.transitions.size());
            row.put("retryCount", s.retryCount);
            row.put("completedAt", s.transitions.isEmpty() ? "" : s.transitions.get(s.transitions.size() - 1).at().toString());
            Files.writeString(root.resolveSibling("evalset.jsonl"), om.writeValueAsString(row) + "\n",
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (Exception e) {
            log.warn("写评测集失败: {}", e.getMessage());
        }
    }

    /** 评测集：累计的已归档需求真实结论 + 通过率汇总（回归看板）。 */
    @SuppressWarnings("unchecked")
    public Map<String, Object> evalSet() throws IOException {
        Path f = root.resolveSibling("evalset.jsonl");
        List<Map<String, Object>> rows = new ArrayList<>();
        if (Files.exists(f)) {
            for (String line : Files.readAllLines(f)) {
                if (!line.isBlank()) rows.add(om.readValue(line, Map.class));
            }
        }
        java.util.Collections.reverse(rows);   // 新的在前
        int n = rows.size();
        long testPass = rows.stream().filter(r -> Boolean.TRUE.equals(r.get("testPassed"))).count();
        long evalPass = rows.stream().filter(r -> Boolean.TRUE.equals(r.get("evalPassed"))).count();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("count", n);
        out.put("testPassRate", n == 0 ? 0.0 : (double) testPass / n);
        out.put("evalPassRate", n == 0 ? 0.0 : (double) evalPass / n);
        out.put("rows", rows);
        return out;
    }

    // ——— 用量 / 成本可观测 ———

    /** 每模型每百万 token 估算价（USD：[input, output]）；仅估算，实际以账单为准。 */
    private static final Map<String, double[]> PRICE = Map.of(
            "deepseek-chat", new double[]{0.27, 1.10},
            "deepseek-reasoner", new double[]{0.55, 2.19},
            "gpt-4o-mini", new double[]{0.15, 0.60},
            "gpt-4o", new double[]{2.50, 10.0},
            "glm-4-flash", new double[]{0.0, 0.0},
            "glm-4-plus", new double[]{7.0, 7.0});

    private static double estCost(String model, long prompt, long completion) {
        double[] pr = PRICE.getOrDefault(model, new double[]{0.5, 1.5});
        return prompt / 1_000_000.0 * pr[0] + completion / 1_000_000.0 * pr[1];
    }

    /** 把最近一次 LLM 调用的 token 用量累加到该需求 usage.json（按阶段）。 */
    private void recordUsage(Path dir, String stage) {
        OpenAiCompatLlmClient.Usage u = OpenAiCompatLlmClient.pollUsage();
        if (u == null || u.total() == 0) return;
        try {
            Path f = dir.resolve("usage.json");
            ObjectNode r = Files.exists(f) ? (ObjectNode) om.readTree(readIf(dir, "usage.json")) : om.createObjectNode();
            r.put("model", u.model());
            r.put("prompt", r.path("prompt").asInt(0) + u.prompt());
            r.put("completion", r.path("completion").asInt(0) + u.completion());
            r.put("calls", r.path("calls").asInt(0) + 1);
            ObjectNode by = r.has("byStage") ? (ObjectNode) r.get("byStage") : r.putObject("byStage");
            ObjectNode s = by.has(stage) ? (ObjectNode) by.get(stage) : by.putObject(stage);
            s.put("prompt", s.path("prompt").asInt(0) + u.prompt());
            s.put("completion", s.path("completion").asInt(0) + u.completion());
            Files.writeString(f, om.writeValueAsString(r));
        } catch (Exception e) {
            log.warn("记录用量失败: {}", e.getMessage());
        }
    }

    /** 全局用量/成本聚合（跨所有需求）：总 token、估算成本、按模型、按需求。 */
    public Map<String, Object> usage() throws IOException {
        long p = 0, c = 0, calls = 0;
        int reqs = 0;
        Map<String, long[]> byModel = new LinkedHashMap<>();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String id : allIds()) {
            Path f = root.resolve(id).resolve("usage.json");
            if (!Files.exists(f)) continue;
            JsonNode u = om.readTree(Files.readString(f));
            long up = u.path("prompt").asLong(0), uc = u.path("completion").asLong(0);
            if (up + uc == 0) continue;
            p += up; c += uc; calls += u.path("calls").asLong(0); reqs++;
            String model = u.path("model").asText("?");
            byModel.computeIfAbsent(model, k -> new long[2]);
            byModel.get(model)[0] += up; byModel.get(model)[1] += uc;
            String name;
            try { name = store.load(root.resolve(id)).name; } catch (Exception e) { name = id; }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", id); row.put("name", name); row.put("model", model);
            row.put("prompt", up); row.put("completion", uc); row.put("total", up + uc);
            row.put("cost", estCost(model, up, uc));
            rows.add(row);
        }
        rows.sort(Comparator.comparingLong((Map<String, Object> x) -> ((Number) x.get("total")).longValue()).reversed());
        List<Map<String, Object>> models = new ArrayList<>();
        double totalCost = 0;
        for (var e : byModel.entrySet()) {
            long mp = e.getValue()[0], mc = e.getValue()[1];
            double cost = estCost(e.getKey(), mp, mc);
            totalCost += cost;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("model", e.getKey()); m.put("prompt", mp); m.put("completion", mc); m.put("total", mp + mc); m.put("cost", cost);
            models.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("prompt", p); out.put("completion", c); out.put("total", p + c);
        out.put("calls", calls); out.put("requirements", reqs); out.put("cost", totalCost);
        out.put("byModel", models); out.put("rows", rows);
        return out;
    }

    // ——— 查询 ———

    /** 删除需求（连同数据与可能残留的执行沙箱）。 */
    public void delete(String id) throws IOException {
        Path dir = dir(id);   // 校验存在
        deleteDir(dir);
        deleteDir(sandboxRoot.resolve(id));
    }

    /** 归属用户（多用户过滤）；无 owner.txt 视为 public。 */
    public String ownerOf(String id) {
        try {
            Path f = dir(id).resolve("owner.txt");
            return Files.exists(f) ? Files.readString(f).trim() : "public";
        } catch (Exception e) {
            return "public";
        }
    }

    /** 列出该用户可见的需求；public/default 视为单租户共享，看全部；其余用户只看自己拥有的。 */
    public List<Map<String, Object>> list(String user) throws IOException {
        boolean all = user == null || user.equals("public") || user.equals("default");
        List<Map<String, Object>> out = new ArrayList<>();
        try (Stream<Path> st = Files.list(root)) {
            st.filter(Files::isDirectory).forEach(d -> {
                try {
                    if (!Files.exists(d.resolve("state.data"))) return;
                    if (!all) {
                        Path of = d.resolve("owner.txt");
                        String owner = Files.exists(of) ? Files.readString(of).trim() : "public";
                        if (!owner.equals(user)) return;
                    }
                    out.add(summary(store.load(d)));
                } catch (IOException e) {
                    log.warn("读取需求目录失败 {}: {}", d, e.getMessage());
                }
            });
        }
        out.sort(Comparator.comparing((Map<String, Object> m) -> (String) m.getOrDefault("updatedAt", "")).reversed());
        return out;
    }

    /** 轻量读当前状态（供 DriveService 驱动循环，避免每轮组装完整 detail）。 */
    public RequirementState currentState(String id) throws IOException {
        return store.load(dir(id)).current;
    }

    /** 所有需求 id（供服务重启后重新拉起未完成需求的驱动）。 */
    public List<String> allIds() throws IOException {
        List<String> ids = new ArrayList<>();
        try (Stream<Path> st = Files.list(root)) {
            st.filter(Files::isDirectory).forEach(d -> {
                if (Files.exists(d.resolve("state.data"))) ids.add(d.getFileName().toString());
            });
        }
        return ids;
    }

    public Map<String, Object> detail(String id) throws IOException {
        Path dir = dir(id);
        StateFile s = store.load(dir);
        Map<String, Object> m = summary(s);
        List<Map<String, Object>> hist = new ArrayList<>();
        for (StateMachine.Transition t : s.transitions) {
            Map<String, Object> tm = new LinkedHashMap<>();
            tm.put("from", t.from().name());
            tm.put("to", t.to().name());
            tm.put("at", t.at().toString());
            tm.put("reason", t.reason());
            tm.put("by", t.by());
            hist.add(tm);
        }
        m.put("transitions", hist);
        m.put("prd", readIf(dir, "prd.md"));
        m.put("plan", readIf(dir, "plan.md"));
        m.put("code", readIf(dir, "code.txt"));
        m.put("eval", Files.exists(dir.resolve("eval.json")) ? om.readTree(readIf(dir, "eval.json")) : null);
        m.put("test", Files.exists(dir.resolve("test.json")) ? om.readTree(readIf(dir, "test.json")) : null);
        m.put("usage", Files.exists(dir.resolve("usage.json")) ? om.readTree(readIf(dir, "usage.json")) : null);
        m.put("repo", Files.exists(dir.resolve("repo.json")) ? om.readTree(readIf(dir, "repo.json")) : null);
        m.put("diff", Files.exists(dir.resolve("diff.txt")) ? readIf(dir, "diff.txt") : null);
        return m;
    }

    private Map<String, Object> summary(StateFile s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.id);
        m.put("name", s.name);
        m.put("level", s.level);
        m.put("state", s.current == null ? null : s.current.name());
        m.put("terminal", s.current != null && s.current.terminal());
        m.put("retryCount", s.retryCount);
        m.put("steps", s.transitions.size());
        m.put("updatedAt", s.transitions.isEmpty() ? "" : s.transitions.get(s.transitions.size() - 1).at().toString());
        return m;
    }

    // ——— 内部工具 ———

    private Path dir(String id) {
        if (id == null || id.isBlank() || id.contains("/") || id.contains("..")) {
            throw new IllegalArgumentException("非法需求 id: " + id);
        }
        Path d = root.resolve(id);
        if (!Files.isDirectory(d)) throw new IllegalArgumentException("需求不存在: " + id);
        return d;
    }

    private String readIf(Path dir, String file) throws IOException {
        Path p = dir.resolve(file);
        return Files.exists(p) ? Files.readString(p) : "";
    }

    /** 汇总沙箱里所有 .java（实现 + Tests）作为可读的 code.txt。 */
    private String collectCode(Path sandbox) throws IOException {
        StringBuilder sb = new StringBuilder();
        try (Stream<Path> st = Files.walk(sandbox)) {
            for (Path p : (Iterable<Path>) st.filter(Files::isRegularFile)
                    .filter(x -> x.toString().endsWith(".java")).sorted()::iterator) {
                sb.append("// FILE: ").append(sandbox.relativize(p)).append('\n')
                  .append(Files.readString(p)).append("\n\n");
            }
        }
        return sb.toString();
    }

    private void deleteDir(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (Stream<Path> st = Files.walk(dir)) {
            st.sorted(Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (IOException ignore) { /* best-effort */ }
            });
        }
    }


    private void requireState(RequirementState cur, RequirementState want) {
        if (cur != want) throw badState(cur, want.name());
    }

    private IllegalStateException badState(RequirementState cur, String want) {
        return new IllegalStateException("当前状态 " + cur + " 不允许该操作（需 " + want + "）");
    }

    private static String nz(String v) {
        return v == null || v.isBlank() ? "（未填写具体意见）" : v;
    }

    private static String firstLine(String prd, String fallback) {
        if (prd == null) return fallback;
        for (String ln : prd.split("\n")) {
            String t = ln.replaceAll("^#+\\s*", "").trim();
            if (!t.isEmpty()) return t.length() > 40 ? t.substring(0, 40) : t;
        }
        return fallback;
    }
}
