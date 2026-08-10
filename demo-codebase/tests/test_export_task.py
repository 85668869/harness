"""Story 000.2 测试：异步导出任务 + 站内信 + 格式一致性 + 应用 story1 经验。"""
import unittest
from datetime import datetime
from decimal import Decimal

from orders import export_task as et
from orders.export import build_csv, EXPORT_COLUMNS
from orders.models import Order


def _fake_query(n, owner=1):
    def q(filters=None, owner_id=None):
        return [Order(f"N{i}", Decimal("1"), datetime(2026, 7, 1), "paid", owner or owner_id)
                for i in range(n)]
    return q


class ExportTaskTest(unittest.TestCase):
    def setUp(self):
        et._reset()

    def test_ac1_create_returns_queued(self):
        task = et.create_export_task(filters={}, current_user_id=1)
        self.assertIsNotNone(task.task_id)
        self.assertEqual(task.status, "queued")

    def test_ac2_run_done_and_notified(self):
        task = et.create_export_task(filters={}, current_user_id=1)
        et.run_export_task(task.task_id)
        done = et.get_task(task.task_id)
        self.assertEqual(done.status, "done")
        self.assertEqual(len(et.notifications_for(1)), 1)   # 站内信发给发起人

    def test_ac3_permission_excludes_others(self):
        task = et.create_export_task(filters={}, current_user_id=1)
        et.run_export_task(task.task_id)
        self.assertNotIn("NO1003", et.get_task(task.task_id).content)  # 属 owner=2

    def test_ac4_format_identical_to_sync(self):
        # 复用 build_csv → 与同步导出格式一致（表头 + 金额 6 位小数）
        task = et.create_export_task(filters={}, current_user_id=1)
        et.run_export_task(task.task_id)
        content = et.get_task(task.task_id).content
        rows = content.splitlines()                          # 应用 story1 经验：\r\n → splitlines
        self.assertEqual(rows[0], ",".join(EXPORT_COLUMNS))
        self.assertIn("0.000000", content)                   # 金额 6 位小数

    def test_applies_crlf_learning(self):
        # 显式验证 story1 传递的 [坑]：csv.writer 行尾为 \r\n
        task = et.create_export_task(filters={}, current_user_id=1)
        et.run_export_task(task.task_id)
        self.assertIn("\r\n", et.get_task(task.task_id).content)

    def test_di_large_dataset(self):
        # 沿用 story1 的 query= 依赖注入模式测大数据量
        task = et.create_export_task(filters={}, current_user_id=1)
        et.run_export_task(task.task_id, query=_fake_query(50000))
        self.assertEqual(et.get_task(task.task_id).count, 50000)


if __name__ == "__main__":
    unittest.main()
