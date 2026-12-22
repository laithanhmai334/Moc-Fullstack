import { expect, test } from "@playwright/test";

for (const width of [390, 1280]) {
  test(`Receiving shipper negotiates a meeting at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 850 });
    const row = { orderId: 99001, revision: 1, from: "Shipper kiểm thử", note: "Điều chuyển kiểm thử",
      released: false, accepted: false,
      meeting: { location: "Cổng kho kiểm thử — lối vào dành cho giao nhận hàng hóa", at: "2030-01-02T09:30:00+07:00",
        confirmed: false, changeNote: null as string | null } };
    const actions: string[] = [];
    await page.route("**/api/**", async route => {
      const { pathname } = new URL(route.request().url());
      const reply = (json: unknown) => route.fulfill({ json });
      if (pathname === "/api/auth/me") return reply({ id: 992, role: "SHIPPER", name: "Kiểm thử", eligible: true });
      if (pathname === "/api/auth/csrf") return reply({ token: "fixture" });
      if (pathname === "/api/auth/session-status" || pathname === "/api/auth/activity") {
        const expires = new Date(Date.now() + 3600000).toISOString();
        return reply({ sessionRef: "meeting", serverTime: new Date().toISOString(), idleExpiresAt: expires, absoluteExpiresAt: expires });
      }
      if (pathname === "/api/notifications") return reply({ unread: 0, items: [], unreadByCategory: {} });
      if (pathname === "/api/shipper/deliveries") return reply([]);
      if (pathname === "/api/shipper/parcels") return reply([row]);
      if (pathname === "/api/shipper/parcels/99001" && route.request().method() === "POST") {
        const body = route.request().postData() ?? "";
        const action = body.match(/name="action"\r\n\r\n([^\r]+)/)?.[1] ?? "";
        actions.push(action);
        if (action === "CONFIRM_MEETING") row.meeting.confirmed = true;
        if (action === "CHANGE_MEETING") {
          row.meeting.confirmed = false;
          row.meeting.changeNote = "Xin đổi sang cổng B";
        }
        if (action === "ACCEPT") row.accepted = true;
        row.revision++;
        return route.fulfill({ status: 204 });
      }
      return route.fulfill({ status: 404, json: {} });
    });
    await page.goto("/shipper");
    const panel = page.locator("#tiep-nhan");
    await expect(panel.getByText(row.meeting.location)).toBeVisible();
    await expect(panel.getByText(/09:30/)).toBeVisible();
    await expect(panel.getByRole("button", { name: "Tôi đã kiểm tra và nhận đủ hàng" })).toHaveCount(0);
    await panel.getByRole("button", { name: "Đồng ý điểm hẹn", exact: true }).click();
    await expect(panel.getByText("Shipper nhận hàng đã đồng ý điểm hẹn.")).toBeVisible();
    await panel.getByRole("button", { name: "Đề nghị đổi điểm hẹn", exact: true }).click();
    await panel.getByRole("textbox").fill("Xin đổi sang cổng B");
    await panel.getByRole("button", { name: "Gửi đề nghị thay đổi" }).click();
    await expect(panel.getByText("Cần shipper đang giữ hàng đề xuất lại điểm hẹn.")).toBeVisible();
    await expect(panel.getByRole("button", { name: "Đồng ý điểm hẹn", exact: true })).toHaveCount(0);
    expect(actions).toEqual(["CONFIRM_MEETING", "CHANGE_MEETING"]);
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
    row.released = true;
    await page.reload();
    await panel.getByRole("button", { name: "Tôi đã kiểm tra và nhận đủ hàng" }).click();
    await expect(panel.getByText("Đã nhận hàng. Chờ admin duyệt trước khi giao.")).toBeVisible();
    expect(actions.at(-1)).toBe("ACCEPT");
  });
}
