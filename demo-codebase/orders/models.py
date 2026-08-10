"""订单领域模型（既有代码，勿改签名）。"""
from dataclasses import dataclass
from datetime import datetime
from decimal import Decimal


@dataclass(frozen=True)
class Order:
    order_no: str
    amount: Decimal          # 宪法：金额统一 DECIMAL(22,6)
    created_at: datetime
    status: str              # paid / refunded / pending
    owner_id: int            # 数据权限：订单归属的运营
