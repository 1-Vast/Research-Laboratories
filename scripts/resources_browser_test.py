"""资源页权限回归。启动前端后执行 python scripts/resources_browser_test.py，API 全部模拟。"""
import os
import unittest
from urllib.parse import parse_qs, urlsplit

from playwright.sync_api import expect, sync_playwright


BASE = os.getenv("LABFLOW_UI_URL", "http://127.0.0.1:5173").rstrip("/")


class ResourcePageTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        pw = sync_playwright().start()
        cls.addClassCleanup(pw.stop)
        cls.browser = pw.chromium.launch(channel=os.getenv("PLAYWRIGHT_CHANNEL"))
        cls.addClassCleanup(cls.browser.close)

    def open_resources(self, lab_access=False, lab_status=200):
        page = self.browser.new_page()
        self.addCleanup(page.close)
        user = dict(id=1, roles=[], permissions=["resource:read"])
        if lab_access:
            user["permissions"].append("lab:read")
        self.requests = []

        def respond(route):
            url = urlsplit(route.request.url)
            path = url.path.removeprefix("/api/v1")
            self.requests.append(path)
            if path == "/auth/refresh":
                data = dict(accessToken="test", user=user)
            elif path == "/labs":
                if not lab_access or lab_status != 200:
                    return route.fulfill(status=lab_status if lab_access else 403, json={})
                data = [dict(id=7, name="光学实验室")]
            elif path == "/resources":
                name = "筛选后的设备" if parse_qs(url.query).get("labId") == ["7"] else "光谱仪"
                data = dict(total=1, items=[dict(id=4, name=name, labId=7, enabled=True, category="EQUIPMENT")])
            else:
                return route.abort()
            route.fulfill(json=dict(data=data))

        page.route("**/api/v1/**", respond)
        page.goto(BASE + "/resources")
        expect(page.get_by_role("row").filter(has_text="光谱仪")).to_be_visible()
        return page

    def test_read_resources_without_lab_permission(self):
        page = self.open_resources()
        self.assertNotIn("/labs", self.requests)
        self.assertNotIn("/bookings", self.requests)
        expect(page.locator("#resource-lab-filter")).to_have_count(0)
        expect(page.get_by_role("alert")).to_have_count(0)
        expect(page.get_by_text("实验室 #7")).to_be_visible()

    def test_lab_lookup_failure_does_not_block_resources(self):
        page = self.open_resources(lab_access=True, lab_status=503)
        expect(page.get_by_text("实验室 #7")).to_be_visible()
        expect(page.locator("#resource-lab-filter")).to_have_count(0)

    def test_filter_by_authorized_lab(self):
        page = self.open_resources(lab_access=True)
        expect(page.get_by_role("cell", name="光学实验室")).to_be_visible()
        page.locator("#resource-lab-filter").select_option("7")
        expect(page.get_by_role("cell", name="筛选后的设备")).to_be_visible()


if __name__ == "__main__":
    unittest.main()
