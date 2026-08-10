"""订单批量导出（Story 000.1 产出）。

复用既有 orders.repository.query_orders，不改其签名。
金额输出遵循宪法 DECIMAL(22,6)。
"""
import csv
import io
from decimal import Decimal

from . import repository

SYNC_THRESHOLD = 10000      # 超过则转异步
HARD_LIMIT = 100000         # 超过则拒绝
EXPORT_COLUMNS = ["order_no", "amount", "created_at", "status"]


class ExportRejected(Exception):
    """结果超过硬上限，拒绝导出。"""


def format_amount(amount) -> str:
    """宪法：金额统一 DECIMAL(22,6)。公共 helper，供导出各处复用。"""
    return f"{Decimal(amount):.6f}"


def build_csv(orders) -> str:
    """把订单列表构造为 CSV 字符串（含表头）。公共 helper。

    注意 csv.writer 默认行尾 \\r\\n —— 统计行数用 splitlines()。
    """
    buf = io.StringIO()
    writer = csv.writer(buf)
    writer.writerow(EXPORT_COLUMNS)
    for o in orders:
        writer.writerow([
            o.order_no,
            format_amount(o.amount),
            o.created_at.isoformat(),
            o.status,
        ])
    return buf.getvalue()


def export_orders(filters, current_user_id, *, query=None):
    """按筛选条件导出当前用户可见订单。

    参数 query 可注入（便于测试大数据量），默认走既有 repository。
    返回 dict：
      - 同步：{mode:"sync", count, filename, content(CSV字符串)}
      - 异步：{mode:"async", count, notify}
    结果超硬上限抛 ExportRejected。
    """
    query = query or repository.query_orders
    # 数据权限：只查本人可见订单
    orders = query(filters=filters, owner_id=current_user_id)
    count = len(orders)

    if count > HARD_LIMIT:
        raise ExportRejected(
            f"结果 {count} 行超过上限 {HARD_LIMIT}，请缩小筛选范围"
        )
    if count > SYNC_THRESHOLD:
        return {"mode": "async", "count": count, "notify": "站内信"}

    return {
        "mode": "sync",
        "count": count,
        "filename": "orders_export.csv",
        "content": build_csv(orders),
    }
