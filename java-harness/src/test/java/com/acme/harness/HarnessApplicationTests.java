package com.acme.harness;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/** Spring 上下文冒烟测试：所有 bean 可装配（Orchestrator/Workflow/Gates/Agents/Config）。 */
@SpringBootTest
class HarnessApplicationTests {

    @Test void contextLoads() {
        // 上下文成功启动即通过
    }
}
