import { expect, test } from "@playwright/test";

for (const width of [390, 1366]) {
  test("Kho, mua hàng, khuyến mãi, tài chính và Zalo · " + width, async ({page}) => {
    await page.setViewportSize({width,height:880});
    const name = "Sữa rửa mặt dưỡng ẩm dịu nhẹ cho làn da nhạy cảm · Mẫu thử";
    const product = { id:1,sku:"TEST-01", name, supplier:{id:1,name:"Đơn vị mẫu"} };
    const requests: string[] = [];
    await page.route("**/api/**", async route => {
      const req = route.request();
      const path = new URL(req.url()).pathname.slice(4);
      if(req.method() === "POST") {
        requests.push(path);
        return route.fulfill({status:204});
      }
      const responses: Record<string,unknown> = {
        "/auth/me": {id:1, name:"Kiểm thử",role:"ADMIN",eligible:true},
        "/auth/csrf":{token:"synthetic"},
        "/admin/products":[product],
        "/admin/shipper-payroll":[{shipperId:5,shipperName:"Nhân viên mẫu",role:"EMPLOYEE",month:"2026-12",revision:0,
          basePay:0,qualityBudget:0,perDeliveryPay:0,deliveryCount:0,totalPay:0,
          terms:{mode:"MONTHLY",overtimeRate:0,allowance:0,kpiBonus:0,approvedMinutes:0,paidLeave:false},
          breakdown:{regularMinutes:450,extraMinutes:20,pending:0}}],
        "/admin/orders/45":{id:45,total:150000,status:"CANCELLED",createdAt:"2026-01-01T00:00:00Z",
          payment:{method:"COD",status:"UNPAID"},stockReturnStatus:"RETURN_IN_TRANSIT",
          items:[{productId:1,productName:name,unitPrice:50000,quantity:2},{productId:2,productName:"Mẫu cũ",unitPrice:50000,quantity:1}]},
        "/admin/orders/45/disputes":[],
        "/orders/45/delivery":{orderId:45,orderStatus:"CANCELLED",status:"FAILED",custody:"RETURN_PENDING",parcelRevision:2,codCollected:0,events:[]},
        "/admin/parcels/45":[],
        "/admin/purchases": {partners:[product.supplier],orders:[{id:1,supplier:"Đơn vị mẫu",dueDate:"2030-12-31",total:20000,paid:0}],lines:[{purchaseId:1,productId:1,name,quantity:2,unitCost:10000}],payments:[]},
        "/admin/inventory":{rows:[{name,sku:product.sku,productId:1,quantity:10}],history:[]},
        "/admin/promotions":[{name:"Mã thử",code:"TEST10",starts:"2020-01-01",ends:"2030-01-01",percent:true,value:10,minimum:0,quota:5,used:1,enabled:true}],
        "/admin/finance":{sales:200000,costs:10000,wages:0,unpaidWages:0,expenses:1000,net:189000,payable:0,overdue:0,codDue:0,estimatedLines:0,entries:[]},
      };
      return route.fulfill({json: responses[path] ?? {items:[],unread:0}});
    });
    const fits=async()=>expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(width+1);
    await page.goto("/admin?tab=purchases");
    await page.getByText("Lập đơn mua hàng").click();
    await page.getByRole("button",{name:/#1 · Đơn vị mẫu/}).click();
    await expect(page.getByText("Xác nhận nhận đủ và nhập kho")).toBeVisible();
    await fits();
    await page.goto("/admin?tab=inventory");
    await page.getByRole("button",{name:"Kiểm kê",exact:true}).click();
    await page.getByLabel("Thực đếm").fill("9");
    await page.getByLabel("Biên bản / lý do").fill("Hỏng một sản phẩm");
    await fits();
    await page.getByText("Chốt tồn thực tế").click();
    await expect.poll(()=>requests).toContain("/admin/inventory/checks");
    await page.goto("/admin?tab=promotions");
    await expect(page.getByText("Tạm dừng",{exact:true})).toBeVisible();
    await fits();
    await page.goto("/admin?tab=finance");
    await expect(page.getByText("Lợi nhuận ròng ước tính")).toBeVisible();
    await fits();
    await page.goto("/admin/shipper-payroll");
    await page.getByRole("button",{name:"Lập bảng lương",exact:true}).click();
    await page.getByLabel("Cách tính lương").selectOption("HOURLY");
    await expect(page.getByText(/Đã chấm 450 phút/)).toBeVisible();
    await fits();
    await page.goto("/admin/orders/45");
    await page.getByLabel("Tình trạng hàng").selectOption("damaged");
    await expect(page.getByLabel(/Số còn bán được/)).toHaveCount(2);
    await fits();
    await page.unrouteAll({behavior:"wait"});
    await page.goto("/cart");
    await expect(page.getByRole("link",{name:"Chăm sóc khách hàng qua Zalo"})).toHaveAttribute("href",/^https:\/\/(oa\.)?zalo\.me\//);
  });
}
