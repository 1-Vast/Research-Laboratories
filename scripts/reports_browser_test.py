"""周报浏览器回归（#11）。启动前端后执行 python scripts/reports_browser_test.py。

使用 python -m pip install playwright 和 python -m playwright install chromium 安装依赖。
可设置 LABFLOW_UI_URL 和 PLAYWRIGHT_CHANNEL。所有 API 均由本脚本模拟。
"""
import os
import unittest
from urllib.parse import parse_qs, urlsplit

from playwright.sync_api import expect, sync_playwright


BASE = os.getenv("LABFLOW_UI_URL", "http://127.0.0.1:5173").rstrip("/")
TASKS = [dict(id=i, title=f"任务 {i}") for i in range(1, 102)]


class ReportPageTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        pw = sync_playwright().start()
        cls.addClassCleanup(pw.stop)
        cls.browser = pw.chromium.launch(channel=os.getenv("PLAYWRIGHT_CHANNEL"))
        cls.addClassCleanup(cls.browser.close)

    def setUp(self):
        self.page = self.browser.new_page()
        self.page.set_default_timeout(5000)
        self.addCleanup(self.page.close)
        self.user_id = 1
        self.review_permission = True
        self.draft = dict(id=10, authorId=1, work="草稿", status="DRAFT", version=0, taskIds=[101])
        self.page.route("**/api/v1/**", self.mock_api)
        self.page.goto(BASE + "/reports?projectId=1")
        self.editor = self.page.locator(".editor-panel")

    def mock_api(self, route):
        req = route.request
        url = urlsplit(req.url)
        path = url.path.removeprefix("/api/v1")
        if path == "/auth/refresh":
            permissions = ["report:read", "report:create"]
            if self.review_permission:
                permissions.append("report:review")
            user = dict(id=self.user_id, roles=[], permissions=permissions)
            data = dict(accessToken="test", user=user)
        elif path == "/projects/1/tasks":
            params = parse_qs(url.query)
            size = int(params["size"][0])
            start = (int(params["page"][0]) - 1) * size
            keyword = params.get("keyword", [""])[0]
            tasks = [t for t in TASKS if keyword in t["title"]]
            data = dict(items=tasks[start:start + size], total=len(tasks))
        elif path == "/projects/1/reports" and req.method == "GET":
            rows = [self.draft, dict(id=11, authorId=1, status="SUBMITTED", work="负责人周报"),
                    dict(id=12, authorId=2, status="SUBMITTED", work="成员周报")]
            reviewable = {1: [12], 3: [11]}.get(self.user_id, [])
            data = dict(items=[dict(row, weekStart="2026-11-02") for row in rows], total=len(rows),
                        archived=False, reviewableIds=reviewable)
        elif (path, req.method) in [("/reports/10", "PUT"), ("/projects/1/reports", "POST")]:
            self.draft.update(req.post_data_json)
            data = self.draft
        else:
            return route.abort()
        route.fulfill(json=dict(code=0, data=data))

    def save(self, *ids):
        self.editor.get_by_text("保存草稿").click()
        expect(self.editor).to_have_count(0)
        self.assertCountEqual(self.draft["taskIds"], ids)

    def test_edit_preserves_off_page_selection(self):
        self.page.get_by_text("编辑", exact=True).click()
        self.page.get_by_label("本周工作").fill("修改正文")
        self.save(101)
        self.page.get_by_text("编辑", exact=True).click()
        self.page.get_by_role("checkbox", name="任务 1", exact=True).check()
        self.save(1, 101)
        self.page.get_by_text("编辑", exact=True).click()
        self.page.get_by_label("搜索关联任务").fill("101")
        last = self.page.get_by_role("checkbox", name="任务 101", exact=True)
        expect(last).to_be_checked()
        last.uncheck()
        self.save(1)

    def test_create_across_pages(self):
        self.page.get_by_text("写周报").click()
        self.page.get_by_role("checkbox", name="任务 1", exact=True).check()
        self.editor.get_by_text("下一页").click()
        expect(self.page.get_by_role("checkbox", name="任务 21", exact=True)).to_be_visible()
        self.page.get_by_label("搜索关联任务").fill("101")
        self.page.get_by_role("checkbox", name="任务 101", exact=True).check()
        self.save(1, 101)

    def test_review_buttons(self):
        leader = self.page.get_by_role("row").filter(has_text="负责人周报")
        member = self.page.get_by_role("row").filter(has_text="成员周报")
        expect(member.get_by_role("button")).to_have_text(["通过", "退回"])
        expect(leader.get_by_role("button")).to_have_count(0)
        self.user_id = 3
        self.page.reload()
        expect(leader.get_by_role("button")).to_have_text(["通过", "退回"])
        expect(member.get_by_role("button")).to_have_count(0)

    def test_review_permission_required_even_for_pi(self):
        self.user_id = 3
        self.review_permission = False
        self.page.reload()
        row = self.page.get_by_role("row").filter(has_text="负责人周报")
        expect(row).to_be_visible()
        expect(row.get_by_role("button")).to_have_count(0)


if __name__ == "__main__":
    unittest.main()
