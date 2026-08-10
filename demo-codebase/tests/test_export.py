"""Story 000.1 测试：覆盖全部验收标准 + 宪法金额格式 + 数据权限。"""
import unittest
from datetime import datetime
from decimal import Decimal

from orders.export import export_orders, ExportRejected, EXPORT_COLUMNS
from orders.models import Order


def _fake_query(n):
    """注入用：返回 n 条订单，避免造大量真实数据。"""
    def q(filters=None, owner_id=None):
        return [
            Order(f"N{i}", Decimal("1"), datetime(2026, 7, 1), "paid", owner_id or 1)
            for i in range(n)
        ]
    return q


class ExportOrdersTest(unittest.TestCase):
    def _rows(self, content):
        lines = [l for l in content.splitlines() if l != ""]
        return lines

    def test_ac1_row_count_matches_filter(self):
        # owner=1 在种子里有 2 条（NO1001, NO1002）
        r = export_orders(filters={}, current_user_id=1)
        self.assertEqual(r["mode"], "sync")
        self.assertEqual(r["count"], 2)
        rows = self._rows(r["content"])
        self.assertEqual(len(rows), 1 + 2)  # 表头 + 2 行 (SC-002)

    def test_permission_excludes_others(self):
        r = export_orders(filters={}, current_user_id=1)
        self.assertNotIn("NO1003", r["content"])  # NO1003 属 owner=2

    def test_ac2_empty_result_header_only(self):
        r = export_orders(filters={}, current_user_id=999)
        self.assertEqual(r["count"], 0)
        rows = self._rows(r["content"])
        self.assertEqual(len(rows), 1)  # 仅表头
        self.assertEqual(rows[0], ",".join(EXPORT_COLUMNS))

    def test_constitution_amount_6_decimals(self):
        # owner=2 的 NO1003 金额 999.999999
        r = export_orders(filters={}, current_user_id=2)
        self.assertIn("999.999999", r["content"])
        # owner=1 的 NO1002 金额 0 → 0.000000
        r1 = export_orders(filters={}, current_user_id=1)
        self.assertIn("0.000000", r1["content"])

    def test_columns_header(self):
        r = export_orders(filters={}, current_user_id=1)
        self.assertEqual(self._rows(r["content"])[0], ",".join(EXPORT_COLUMNS))

    def test_ac4_over_hard_limit_rejected(self):
        with self.assertRaises(ExportRejected):
            export_orders(filters={}, current_user_id=1, query=_fake_query(100001))

    def test_ac3_over_threshold_async(self):
        r = export_orders(filters={}, current_user_id=1, query=_fake_query(10001))
        self.assertEqual(r["mode"], "async")
        self.assertEqual(r["count"], 10001)
        self.assertIn("notify", r)


if __name__ == "__main__":
    unittest.main()
