# 任务清单 Tasks：{{需求名}}

> 由 plan.md + spec.md 拆解。格式：`- [ ] T### [P] [US#] 描述 + 精确文件路径`
> `[P]` = 可并行（不同文件、无未完成依赖）；`[US#]` = 绑定用户故事；做完翻 `[X]`。
> 阶段严格有序：Setup → Foundational → 各用户故事（按优先级）→ Polish。

## Phase 1｜Setup（工程初始化）
- [ ] T001 初始化项目结构 / 依赖 —— `path/`

## Phase 2｜Foundational（⚠️ 完成前任何用户故事都不能开工）
- [ ] T002 核心基础设施：{{数据层/公共组件}} —— `path/`
- [ ] T003 [P] {{可并行的基础项}} —— `path/`

## Phase 3｜US1（P1）：{{故事标题}}
<!-- 故事内顺序：Tests → Models → Services → Endpoints → Integration -->
- [ ] T004 [US1] 编写失败测试 —— `tests/...`
- [ ] T005 [US1] 数据模型 —— `models/...`
- [ ] T006 [US1] 服务逻辑 —— `services/...`
- [ ] T007 [US1] 接口/端点 —— `api/...`
- [ ] ✅ 检查点：US1 完整且可独立测试

## Phase 4｜US2（P2）：{{故事标题}}
- [ ] T008 [P] [US2] ... —— `path/`

## Phase 5｜Polish（跨切面收尾）
- [ ] T009 [P] 文档 / 日志 / 埋点 —— `path/`

## 依赖与并行说明
- 串行链：T002 → T003 → (T004→T007)
- 可并行组：`[P]` 标记的任务（如 T003、T008、T009）—— 对应「多码专家并行」，N 张无依赖的表 = N 个编码 Agent 同时跑。
