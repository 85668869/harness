package com.acme.harness.state;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 状态文件持久化：断点续接的基础。
 *
 * 说明：生产环境用 SnakeYAML 读写 state.yaml；此处为零依赖可运行版本，
 * 用简单的管道分隔行格式（scalar | transition|...），逻辑与 YAML 版等价。
 */
public class StateStore {

    private static final String FILE = "state.data";

    public void save(Path requirementDir, StateFile s) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("id|" + nz(s.id));
        lines.add("name|" + nz(s.name));
        lines.add("level|" + nz(s.level));
        lines.add("current|" + s.current);
        lines.add("lastStablePoint|" + s.lastStablePoint);
        lines.add("retryCount|" + s.retryCount);
        for (StateMachine.Transition t : s.transitions) {
            lines.add(String.join("|", "transition",
                    t.from().name(), t.to().name(), t.at().toString(), esc(t.reason()), esc(t.by())));
        }
        // 原子写：先写临时文件再 move，避免并发读（看板轮询）读到半截文件。
        Path target = requirementDir.resolve(FILE);
        Path tmp = requirementDir.resolve(FILE + ".tmp");
        Files.write(tmp, lines);
        try {
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException atomicUnsupported) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public StateFile load(Path requirementDir) throws IOException {
        StateFile s = new StateFile();
        for (String line : Files.readAllLines(requirementDir.resolve(FILE))) {
            String[] p = line.split("\\|", -1);
            switch (p[0]) {
                case "id"              -> s.id = p[1];
                case "name"            -> s.name = p[1];
                case "level"           -> s.level = p[1];
                case "current"         -> s.current = RequirementState.valueOf(p[1]);
                case "lastStablePoint" -> s.lastStablePoint = RequirementState.valueOf(p[1]);
                case "retryCount"      -> s.retryCount = Integer.parseInt(p[1]);
                case "transition"      -> s.transitions.add(new StateMachine.Transition(
                        RequirementState.valueOf(p[1]), RequirementState.valueOf(p[2]),
                        Instant.parse(p[3]), unesc(p[4]), unesc(p[5])));
                default -> { /* 忽略未知行 */ }
            }
        }
        return s;
    }

    private static String nz(String v)   { return v == null ? "" : v; }
    private static String esc(String v)  { return v == null ? "" : v.replace("|", "/"); }
    private static String unesc(String v) { return v; }
}
