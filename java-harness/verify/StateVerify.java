package com.acme.harness.state;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * state 模块零依赖自验证（本地无 Maven/JUnit 时用）。断言等价于 StateMachineTest。
 * javac 编译 state 包 + 本类，java 运行；失败 System.exit(1)。
 */
public class StateVerify {
    static int passed = 0, failed = 0;
    static void check(String name, boolean cond) {
        if (cond) { passed++; System.out.println("  ok   " + name); }
        else       { failed++; System.out.println("  FAIL " + name); }
    }

    public static void main(String[] args) throws Exception {
        var sm = new StateMachine();

        // 1) 合法流转
        var t = sm.advance(RequirementState.DESIGNING, RequirementState.DESIGN_REVIEW_PASSED, "评审通过", "orch");
        check("legal transition advances", t.to() == RequirementState.DESIGN_REVIEW_PASSED);

        // 2) 非法流转被拒
        boolean rejected = false;
        try { sm.advance(RequirementState.DESIGNING, RequirementState.COMPLETED, "跳级", "x"); }
        catch (IllegalStateException e) { rejected = true; }
        check("illegal transition rejected", rejected);

        // 3) 回退绕过图约束
        check("rollback bypasses graph",
                sm.rollback(RequirementState.TESTING, RequirementState.CODING, "测试不过").to() == RequirementState.CODING);

        // 4) 持久化 round-trip（断点续接基础）
        Path dir = Files.createTempDirectory("statetest");
        var s = new StateFile("000", "示例", "L3", RequirementState.REQUIREMENT_RECEIVED);
        s.apply(sm.advance(s.current, RequirementState.CLARIFYING, "启动澄清", "orch"));
        s.apply(sm.advance(s.current, RequirementState.CLARIFIED, "澄清完成", "user"));
        var store = new StateStore();
        store.save(dir, s);
        var loaded = store.load(dir);
        check("persistence round-trip (current)", loaded.current == RequirementState.CLARIFIED);
        check("persistence round-trip (transitions)", loaded.transitions.size() == 2);
        check("persistence round-trip (id)", "000".equals(loaded.id));

        System.out.println("\n" + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
