"""异步导出任务（Story 000.2 产出）。

落地 story 000.1 的异步分支：建任务 → 执行 → 生成 CSV → 站内信通知。
复用 export.build_csv 与 repository.query_orders（应用 story 000.1 的可传递经验）。
"""
from dataclasses import dataclass, field

from . import repository
from .export import build_csv


@dataclass
class ExportTask:
    task_id: int
    user_id: int
    filters: dict
    status: str = "queued"      # queued / done / failed
    count: int = 0
    content: str = ""           # 生成的 CSV
    filename: str = "orders_export.csv"


# 内存 store（实际接 DB/队列）；task_id 递增，便于测试复现
_TASKS: dict = {}
_SEQ = {"n": 0}
# 站内信 stub（实际接消息服务）：[(user_id, message)]
_NOTIFICATIONS: list = []


def _next_id() -> int:
    _SEQ["n"] += 1
    return _SEQ["n"]


def create_export_task(filters, current_user_id, *, query=None) -> ExportTask:
    """创建异步导出任务，返回 queued 状态的任务。"""
    task = ExportTask(
        task_id=_next_id(),
        user_id=current_user_id,
        filters=dict(filters or {}),
    )
    _TASKS[task.task_id] = task
    # query 透传，便于 run 阶段测试注入
    task._query = query  # type: ignore[attr-defined]
    return task


def run_export_task(task_id, *, query=None) -> ExportTask:
    """执行任务：查数据(带数据权限) → 复用 build_csv → 落库 → 站内信通知。"""
    task = _TASKS[task_id]
    q = query or getattr(task, "_query", None) or repository.query_orders
    # 数据权限：只查发起人可见订单（复用 story 000.1 模式）
    orders = q(filters=task.filters, owner_id=task.user_id)
    task.count = len(orders)
    task.content = build_csv(orders)   # 格式与同步导出完全一致
    task.status = "done"
    _NOTIFICATIONS.append((task.user_id, f"导出任务 #{task.task_id} 已完成，{task.count} 行"))
    return task


def get_task(task_id) -> ExportTask:
    return _TASKS[task_id]


def notifications_for(user_id) -> list:
    return [msg for uid, msg in _NOTIFICATIONS if uid == user_id]


def _reset():
    """测试隔离用。"""
    _TASKS.clear()
    _NOTIFICATIONS.clear()
    _SEQ["n"] = 0
