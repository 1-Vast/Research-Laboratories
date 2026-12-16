"""任务页浏览器回归（#12）。启动前端后执行 python scripts/tasks_browser_test.py。

使用 python -m pip install playwright 和 python -m playwright install chromium 安装依赖。
可设置 LABFLOW_UI_URL 和 PLAYWRIGHT_CHANNEL。所有 API 均由本脚本模拟。
"""
import os
import unittest
from urllib.parse import parse_qs, urlsplit

from playwright.sync_api import expect, sync_playwright


BASE = os.getenv("LABFLOW_UI_URL", "http://127.0.0.1:5173").rstrip("/")
BOARD = BASE + "/tasks?projectId=1"
OTHER = dict(id=1, assigneeId=2, title="其他成员任务", status="TODO", priority="NORMAL")
MINE = dict(id=2, assigneeId=1, title="本人任务", status="IN_PROGRESS", priority="NORMAL")
USER = dict(id=1, username="leader", roles=[], permissions=["task:read", "task:create", "task:submit"])


class TaskPageTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        pw = sync_playwright().start()
        cls.addClassCleanup(pw.stop)
        cls.browser = pw.chromium.launch(channel=os.getenv("PLAYWRIGHT_CHANNEL"))
        cls.addClassCleanup(cls.browser.close)

    def setUp(self):
        self.page = self.browser.new_page()
        self.addCleanup(self.page.close)
        self.pending = {}
        self.page.route("**/api/v1/**", self.mock_api)
        self.page.goto(BOARD)
        self.status = self.page.get_by_label("筛选任务状态")
        self.count = self.page.locator(".filter-count")
        self.next_page = self.page.get_by_role("button", name="下一页")
        expect(self.next_page).to_be_enabled()

    def mock_api(self, route):
        url = urlsplit(route.request.url)
        path = url.path.removeprefix("/api/v1")
        if path == "/projects/1/tasks":
            query = parse_qs(url.query)
            status = query.get("status", [""])[0]
            if status in ("TODO", "IN_PROGRESS") or query["page"] == ["2"]:
                # 挂起指定请求，由用例决定响应顺序。
                self.pending[status or "page2"] = route
                return
            data = dict(items=[], total=0) if status == "DONE" else dict(items=[OTHER, MINE], total=101)
        else:
            data = {
                "/auth/refresh": dict(accessToken="test", user=USER),
                "/projects/1": dict(project=dict(leaderId=1)),
                "/projects/1/members": [],
                "/projects/1/permissions": dict(leader=True, labPi=False),
                "/tasks/1/submissions": [],
                "/tasks/2/attachments/staged": [],
                "/tasks/mine": dict(items=[MINE], total=1),
            }[path]
        route.fulfill(json={"data": data})

    def release(self, key, fail=False):
        route = self.pending.pop(key)
        with self.page.expect_response(lambda response: response.url == route.request.url) as response:
            if fail:
                route.fulfill(status=500, json={"message": "查询失败"})
            else:
                route.fulfill(json={"data": dict(items=[OTHER], total=101)})
        response.value.finished()
        # 等待浏览器处理 XHR 并完成本轮 Vue 更新，再检查旧响应是否污染视图。
        self.page.evaluate("() => new Promise(resolve => requestAnimationFrame(resolve))")

    def test_navigation(self):
        page = self.page
        page.get_by_role("button", name="分派任务").click()
        page.locator("#t-title").fill("未提交的任务")
        page.get_by_role("button", name="交付历史").first.click()
        expect(page.get_by_text("暂无交付记录。")).to_be_visible()
        page.get_by_role("button", name="提交交付").click()
        page.locator("#delivery-content").fill("未提交的正文")
        with page.expect_request("**/api/v1/tasks/mine?*"):
            page.get_by_role("link", name="我的任务").click()
        for step, project in [(None, False), (page.go_back, True), (page.go_forward, False)]:
            if step:
                step()
            expect(page).to_have_url(BOARD if project else BASE + "/tasks")
            expect(page.locator("h1")).to_have_text("项目任务" if project else "我的任务")
            expect(self.count).to_have_text("共 101 条任务" if project else "共 1 条任务")
            expect(page.get_by_text("本人任务", exact=True)).to_be_visible()
            expect(page.get_by_text("其他成员任务", exact=True)).to_have_count(int(project))
            expect(page.get_by_role("button", name="分派任务")).to_have_count(1 if project else 0)
            expect(page.get_by_role("button", name="取消", exact=True)).to_have_count(2 if project else 0)
            expect(page.locator(".editor-panel")).to_have_count(0)

    def check_stale(self, key, fail=False):
        if key == "page2":
            self.next_page.click()
        else:
            self.status.select_option(key)
        self.status.select_option("DONE")
        expect(self.count).to_have_text("共 0 条任务")
        self.release(key, fail)
        expect(self.count).to_have_text("共 0 条任务")
        expect(self.page.get_by_role("alert")).to_have_count(0)
        expect(self.page.get_by_text("该项目还没有任务")).to_be_visible()
        expect(self.page.get_by_text("第 1 页")).to_be_visible()

    def test_stale_success(self):
        self.check_stale("TODO")

    def test_stale_error(self):
        self.check_stale("TODO", fail=True)

    def test_stale_page(self):
        self.check_stale("page2")

    def test_loading_and_current_error(self):
        self.status.select_option("TODO")
        self.status.select_option("IN_PROGRESS")
        self.release("TODO")
        expect(self.next_page).to_be_disabled()
        self.release("IN_PROGRESS", fail=True)
        expect(self.page.get_by_role("alert")).to_have_text("查询失败")
        expect(self.next_page).to_be_enabled()


if __name__ == "__main__":
    unittest.main(verbosity=2)
