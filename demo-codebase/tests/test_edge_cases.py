"""测试 Agent 独立补测（生成/评估分离）。

这些用例由独立测试 Agent 生成，覆盖编码 Agent 自测未覆盖的边界/集成/契约点。
发现的问题只报告、不修（见 requirements/000-示例需求/test-report.md）。
"""
import unittest
from datetime import datetime
from decimal import Decimal

from orders.export import export_orders, format_amount
from orders import export_task as et
from orders.models import Order


def _fake_query(n, owner=1):
    def q(filters=None, owner_id=None):
        return [Order(f"N{i}", Decimal("1"), datetime(2026, 7, 1), "paid", owner or owner_id)
                for i in range(n)]
    return q


class EdgeCaseTest(unittest.TestCase):
    def setUp(self):
        et._reset()

    # —— 缺口1：筛选条件透传（编码 Agent 只测了空筛选） ——
    def test_status_filter_passthrough(self):
        r = export_orders(filters={"status": "refunded"}, current_user_id=1)
        self.assertEqual(r["count"], 1)
        self.assertIn("NO1002", r["content"])       # refunded
        self.assertNotIn("NO1001", r["content"])    # paid，应被过滤

    # —— 缺口2：阈值边界（恰好 1 万应仍走同步） ——
    def test_boundary_exactly_threshold_is_sync(self):
        r = export_orders(filters={}, current_user_id=1, query=_fake_query(10000))
        self.assertEqual(r["mode"], "sync")
        self.assertEqual(r["count"], 10000)

    # —— 缺口3：负金额（退款）格式化 ——
    def test_negative_amount_formatting(self):
        self.assertEqual(format_amount(Decimal("-12.5")), "-12.500000")

    # —— 缺口4：金额是"四舍五入"而非"截断"（行为刻画） ——
    def test_amount_is_rounded_not_truncated(self):
        # 1.0000009 → 进位为 1.000001（若截断则应为 1.000000）
        self.assertEqual(format_amount(Decimal("1.0000009")), "1.000001")
        # finding: 精确 .5 的舍入方向（HALF_UP vs 银行家舍入）需求未定义，见 test-report.md

    # —— 缺口5（集成）：export_orders 的异步判定尚未接上 export_task ——
    @unittest.expectedFailure
    def test_integration_async_wired_to_task(self):
        # 期望：判定异步后应真正建一个可检索任务。
        # 当前仅返回占位 {mode:"async"}，未与 export_task 打通 → 预期失败，交回编码 Agent。
        r = export_orders(filters={}, current_user_id=1, query=_fake_query(10001))
        self.assertEqual(r["mode"], "async")
        self.assertIn("task_id", r)                 # ← 当前无 task_id
        task = et.get_task(r["task_id"])            # ← 当前拿不到
        self.assertEqual(task.status, "queued")


if __name__ == "__main__":
    unittest.main()
