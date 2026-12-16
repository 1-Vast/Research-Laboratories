"""周报归档、退回意见回归测试。启动前端后执行 python scripts/report_archive_browser_test.py。

依赖 python -m pip install playwright 和 python -m playwright install chromium。
可设置 LABFLOW_UI_URL 和 PLAYWRIGHT_CHANNEL。脚本模拟全部 API，不写入业务数据。
"""
import os
import unittest
from urllib.parse import urlsplit

from playwright.sync_api import expect, sync_playwright


BASE = os.getenv("LABFLOW_UI_URL", "http://127.0.0.1:5173").rstrip("/")
NOTE = "请补充实验样本量和误差范围。"


class ReportArchiveTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        pw = sync_playwright().start()
        cls.addClassCleanup(pw.stop)
        cls.browser = pw.chromium.launch(channel=os.getenv("PLAYWRIGHT_CHANNEL"))
        cls.addClassCleanup(cls.browser.close)

    def open_reports(self, archived):
        page = self.browser.new_page()
        self.addCleanup(page.close)
        user = dict(id=1, roles=[], permissions=["report:read", "report:create", "report:review"])
        rows = [
            dict(id=1, authorId=1, work="本人草稿", status="DRAFT"),
            dict(id=2, authorId=1, work="待补充", status="RETURNED", reviewNote=NOTE),
            dict(id=3, authorId=2, work="待审核", status="SUBMITTED", reviewNote="旧意见"),
        ]
        data = {
            "/auth/refresh": dict(accessToken="test", user=user),
            "/projects/1/permissions": dict(leader=True, labPi=False, archived=archived),
            "/projects/1/tasks": dict(items=[], total=0),
            "/projects/1/reports": dict(total=len(rows), items=[
                dict(row, weekStart=f"2026-11-{2 + i * 7:02}", taskIds=[], version=0)
                for i, row in enumerate(rows)
            ]),
        }

        def respond(route):
            path = urlsplit(route.request.url).path.removeprefix("/api/v1")
            if path == "/projects/1/permissions" and archived is None:
                return route.fulfill(status=503, json=dict(message="项目状态查询失败"))
            route.fulfill(json=dict(data=data[path]))

        page.route("**/api/v1/**", respond)
        page.goto(BASE + "/reports?projectId=1")
        expect(page.get_by_text("本人草稿", exact=True)).to_be_visible()
        return page

    def test_archived_reports_remain_readable(self):
        page = self.open_reports(True)
        expect(page.get_by_role("button", name="写周报")).to_have_count(0)
        expect(page.get_by_role("table").get_by_role("button")).to_have_count(0)
        expect(page.get_by_text("项目已归档", exact=False)).to_be_visible()
        expect(page.get_by_role("button", name="筛选")).to_be_enabled()
        expect(page.get_by_text(NOTE, exact=False)).to_be_visible()

    def test_return_note_in_row_and_editor(self):
        page = self.open_reports(False)
        expect(page.get_by_role("button", name="写周报")).to_be_visible()
        returned = page.get_by_role("row").filter(has_text="待补充")
        expect(returned).to_contain_text(NOTE)
        expect(page.get_by_role("table")).not_to_contain_text("旧意见")
        pending = page.get_by_role("row").filter(has_text="待审核")
        expect(pending.get_by_role("button")).to_have_text(["通过", "退回"])
        returned.get_by_role("button", name="编辑").click()
        expect(page.locator(".editor-panel")).to_contain_text(NOTE)
        page.get_by_role("button", name="写周报").click()
        expect(page.locator(".editor-panel")).not_to_contain_text(NOTE)

    def test_failed_permission_request_keeps_writes_hidden(self):
        page = self.open_reports(None)
        expect(page.get_by_role("button", name="写周报")).to_have_count(0)
        expect(page.get_by_role("table").get_by_role("button")).to_have_count(0)
        expect(page.get_by_role("alert")).to_contain_text("项目状态查询失败")


if __name__ == "__main__":
    unittest.main(verbosity=2)
