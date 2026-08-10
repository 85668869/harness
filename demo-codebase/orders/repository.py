"""订单数据访问（既有代码）。export 需复用本接口，勿改其签名。"""
from datetime import datetime
from decimal import Decimal

from .models import Order

# 模拟已有数据源（实际接 DB/服务）
_SEED = [
    Order("NO1001", Decimal("12.5"), datetime(2026, 7, 1, 10, 0), "paid", owner_id=1),
    Order("NO1002", Decimal("0"), datetime(2026, 7, 2, 11, 0), "refunded", owner_id=1),
    Order("NO1003", Decimal("999.999999"), datetime(2026, 7, 3, 9, 0), "paid", owner_id=2),
]


def query_orders(filters=None, owner_id=None):
    """按 filters 过滤订单；owner_id 非空时施加数据权限。

    既有接口，签名不可变更。
    """
    filters = filters or {}
    result = list(_SEED)
    if owner_id is not None:
        result = [o for o in result if o.owner_id == owner_id]
    status = filters.get("status")
    if status:
        result = [o for o in result if o.status == status]
    return result
