# 澄清门禁（/clarify）· 9 维扫描清单

> 用途：PRD 进系统后的第一道关。逐维扫描 spec，判定 Clear / Partial / Missing。
> 从 Partial/Missing 中挑最高风险的，**最多问 5 个问题**（多选带推荐项，或 ≤5 字短答）。
> 每收到一个回答：① 回写到 spec 对应章节 ② 在 `## Clarifications` 追加一行 ③ 立即保存。
> 全部澄清完成 → spec 内无残留 `[NEEDS CLARIFICATION]` → 可冻结。

| # | 维度 | 检查要点 | 判定 |
|---|---|---|---|
| 1 | 功能范围 | 要做什么、不做什么，边界在哪 | ☐ Clear ☐ Partial ☐ Missing |
| 2 | 数据模型 | 涉及哪些实体/表/字段，粒度、口径、类型 | ☐ Clear ☐ Partial ☐ Missing |
| 3 | 交互/UX | 用户操作流、页面/接口形态 | ☐ Clear ☐ Partial ☐ Missing |
| 4 | 非功能 | 性能、并发、权限、安全、埋点、灰度 | ☐ Clear ☐ Partial ☐ Missing |
| 5 | 集成 | 依赖哪些既有系统/服务/接口，兼容要求 | ☐ Clear ☐ Partial ☐ Missing |
| 6 | 边界情况 | 异常、空值、超限、并发冲突、回滚 | ☐ Clear ☐ Partial ☐ Missing |
| 7 | 约束/取舍 | 技术选型限制、不能碰的东西、deadline | ☐ Clear ☐ Partial ☐ Missing |
| 8 | 术语 | 业务黑话、缩写、同名不同义 | ☐ Clear ☐ Partial ☐ Missing |
| 9 | 完成信号 | 怎样算做完、验收由谁、成功指标 | ☐ Clear ☐ Partial ☐ Missing |

## 提问规则
- 一次会话最多 5 问，优先问「答错会导致整个方案返工」的问题。
- 每题给 2–5 个带推荐项的选项，或要求 ≤5 字短答，降低用户成本。
- **禁止编造**：拿不准的不要替用户假设，宁可问。

## 提问示例
- Q：「支持批量导出」的量级？ → ① <1万行 ② 1–10万 ③ >10万（推荐先确认，影响是否需异步）
- Q：权限谁可用？ → ① 全员 ② 仅管理员 ③ 按角色（推荐③）
