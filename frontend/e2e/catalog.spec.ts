import { expect, test } from "./support/fixtures";

test("Khách xem danh mục, tìm sản phẩm và mở chi tiết", async ({
  page,
  catalog,
}) => {
  await page.goto("/products");
  await page
    .getByRole("searchbox", { name: "Tìm kiếm sản phẩm" })
    .fill(catalog.product.name);
  await page.getByRole("button", { name: "Tìm kiếm", exact: true }).click();
  await page
    .getByRole("link", { name: catalog.product.name, exact: true })
    .click();
  await expect(
    page.getByRole("heading", { name: catalog.product.name }),
  ).toBeVisible();
  await expect(
    page.getByRole("button", { name: "Thêm vào giỏ hàng", exact: true }),
  ).toBeEnabled();
});

test("Hoàn thành đánh giá da bằng bảng hỏi", async ({ page }) => {
  await page.goto("/skin-assessment");
  const questions = page
    .getByRole("group")
    .filter({ has: page.getByRole("radio") });
  await expect(questions.first()).toBeVisible();
  for (const question of await questions.all())
    await question.getByRole("radio").first().check();
  await page.getByRole("button", { name: "Tiếp tục", exact: true }).click();
  await page.getByRole("button", { name: "Xem kết quả", exact: true }).click();
  await expect(page.locator("#skin-result-heading")).toBeVisible();
});

test("Phân tích ảnh trả lỗi khi khách chưa cấp quyền gửi ảnh", async ({
  request,
}) => {
  const response = await request.post("/api/skin-assessment/classify", {
    data: Buffer.from([0xff, 0xd8, 0xff, 0xd9]),
    headers: {
      "content-type": "image/jpeg",
      "x-moc-questionnaire-skin": "normal",
    },
  });
  expect(response.status()).toBe(422);
  expect(await response.json()).toEqual({ error: "photo_consent_required" });
});
