# 技术方案：用户批量导出订单

## 1. 架构概览

### 1.1 系统上下文
- **当前系统**：订单管理模块，已有订单查询、列表展示功能
- **新增能力**：订单导出为CSV文件，含同步/异步两种模式
- **边界**：仅导出当前用户可见订单（权限复用已有过滤逻辑）[Source: spec.md#clarifications]

### 1.2 核心流程
```
用户点击导出 → 查询筛选结果行数 → <1万：同步生成CSV并返回下载链接
                                    ≥1万：创建异步任务 → 任务完成后站内信通知
                                    >10万：拒绝并提示
```

### 1.3 组件职责
| 组件 | 职责 |
|------|------|
| OrderExportService | 核心导出逻辑（已存在，需扩展）[Source: Verify.java:47] |
| OrderQueryService | 复用现有订单筛选查询逻辑（需确认是否存在） |
| AsyncTaskService | 异步任务管理（需新增或复用已有组件） |
| NotificationService | 站内信通知（需确认是否存在） |

## 2. 数据模型

### 2.1 新增表：export_task
```sql
CREATE TABLE order_export_task (
  task_id         BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id         VARCHAR(64)   NOT NULL COMMENT '操作用户ID',
  filter_params   JSON          NOT NULL COMMENT '筛选参数（序列化后的Map）',
  total_rows      INT           NOT NULL DEFAULT 0 COMMENT '筛选结果行数',
  status          VARCHAR(20)   NOT NULL DEFAULT 'pending',
  file_path       VARCHAR(500)  DEFAULT NULL COMMENT '生成文件路径',
  created_at      DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  completed_at    DATETIME      DEFAULT NULL,
  
  INDEX idx_user_status (user_id, status)
) COMMENT='订单导出异步任务表';
```
- status 枚举：`pending` / `processing` / `completed` / `failed`
- [Decision] 新增独立表管理异步任务，与现有订单表解耦

### 2.2 字段对齐
- 金额字段使用 `DECIMAL(22,6)`，与宪法规范一致 [Source: constitution.md#数仓工程规范约束]
- 订单号 `order_no` 为 `VARCHAR(64)`
- 导出CSV列：orders.订单号, orders.金额, orders.下单时间, orders.状态 + 列表可见列 [Source: spec.md#FR-002]

## 3. 接口契约

### 3.1 导出触发接口（新增）
```
POST /api/orders/export
Request: {
  filters: { ... }  // 与现有列表筛选参数格式一致，需确认
}
Response: {
  taskId: Long | null,   // 异步任务ID（>1万行时返回）
  downloadUrl: String | null,  // 同步导出下载URL（<1万行时返回）
  totalRows: Int,
  message: String
}
HTTP 400: 筛选结果>10万行时返回 { error: "超出导出上限，请缩小筛选范围" }
HTTP 403: 无权限时返回 { error: "无权限" }
```

### 3.2 异步任务状态查询（新增）
```
GET /api/orders/export/status?taskId={taskId}
Response: {
  status: String,          // pending / processing / completed / failed
  downloadUrl: String | null,  // 仅completed时存在
  progress: Int | null     // 可选：处理进度百分比
}
```

### 3.3 站内信通知（复用或新增）
```
// 通知接口，需确认现有NotificationService存在及签名
通知内容模板：
  "订单导出任务已完成，共导出{n}条记录。点击下载：{downloadUrl}"
[Decision] 通知机制复用现有站内信服务，无需新接入外部消息队列
```

### 3.4 现有服务复用
- `OrderExportService.exportOrders(Map, int)` 已存在，签名需扩展支持分页游标 [Source: Verify.java:47-50]
- 筛选查询复用 `OrderQueryService`，需确认是否存在及接口签名

## 4. 详细设计

### 4.1 同步导出（≤1万行）
```
1. 接收筛选参数
2. 查询筛选结果总数（复用OrderQueryService.count()，需确认）
3. 若>1万，转入异步流程
4. 若>10万，返回400错误
5. 查询所有匹配订单（分批，每批1000行）
6. 生成CSV内容（包含表头+数据行）
7. 上传至临时存储（本地磁盘或OSS，需确认）
8. 返回下载URL（含临时Token，有效期30分钟）
```

### 4.2 异步导出（>1万行，≤10万行）
```
1. 接收筛选参数
2. 创建export_task记录，status=pending
3. 响应返回taskId
4. 异步线程执行：
   a. status→processing
   b. 分批查询（每批1000行），逐批追加写入CSV文件
   c. 文件写入完成→上传临时存储
   d. status→completed，记录file_path
   e. 调用NotificationService发送站内信
5. 用户轮询status接口或等待站内信通知
```

### 4.3 边界处理
- **筛选结果0行**：生成空CSV（仅表头）+ 响应返回 `message: "未找到符合条件的订单，已生成空文件"`
- **>10万行**：直接返回HTTP 400，拒绝创建任务 [Source: spec.md#边界情况]
- **权限过滤**：查询时强制追加 `user_id = current_user` 条件，复用现有权限逻辑 [Source: spec.md#clarifications]

### 4.4 成功标准对标
- **SC-001**（1万行内同步P95<3s）：分批查询优化，每次查询限制1000行；若现有单次查询超时，需确认是否需添加索引或缓存 [Source: spec.md#成功标准]
- **SC-002**（行数100%一致）：导出完成后执行 `COUNT` 校验，行数不一致则记录异常日志 + 标记failed

## 5. 风险与缓解措施

| 风险 | 影响 | 缓解 |
|------|------|------|
| 现有OrderQueryService未提供count接口 | 无法预判行数 | 新增count方法或使用list.size()（效率下降） |
| 异步任务在服务重启后丢失 | 任务不可达 | 使用数据库持久化 + 启动时扫描pending任务重试 |
| CSV文件下载时权限验证 | 非授权下载 | 生成临时签名URL，过期时间30分钟 |
| 大量用户同时导出导致DB压力 | 服务降级 | 限制每用户并发任务数（max 3 pending）/ 限流 |
| 金额精度截断 | 对账不符 | 金额导出格式固定6位小数，使用BigDecimal → String [Source: Verify.java:49] |

## 6. 未确认项（需clarify）

- [ ] `OrderQueryService` 是否存在？接口签名？是否支持count + 分页查询？
- [ ] `NotificationService` 是否存在？站内信发送接口签名？
- [ ] 文件存储方案：本地磁盘路径？还是OSS/S3？
- [ ] 现有 `OrderExportService.EXPORT_COLUMNS` 定义是否需扩展包含所有可见列？[Source: Verify.java:47]
- [ ] 异步任务线程池配置（核心线程数/队列大小）如何确定？
- [ ] 临时下载URL的有效期时长是否接受30分钟？

## 7. 宪法合规检查

| 原则 | 检查结果 | 说明 |
|------|----------|------|
| Human-in-the-loop | ✅ | 导出无需人工审批，但任务状态变更（如重试）会记录日志供审计 |
| 禁止编造 | ✅ | 所有接口/字段标注来源，未确认项均标记 |
| 职责边界 | ✅ | 本方案仅产出设计，不涉及代码实现 |
| 测试背书 | 待补充 | 编码后需补充同步/异步/边界测试 |
| Spec驱动 | ✅ | 覆盖FR-001~003、SC-001~002、边界情况 |