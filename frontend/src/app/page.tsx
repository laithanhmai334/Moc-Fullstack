import Link from "next/link";
import { Suspense } from "react";
import { Catalog } from "@/features/catalog/Catalog";
import { HomeAdvertisement } from "@/features/catalog/HomeAdvertisement";
import { HeroSlider } from "@/components/layout/HeroSlider";
export default function Home() {
  return (
    <>
     <HeroSlider />
      <div className="values home-values">
        <span>Hiểu làn da của bạn</span>
        <span>Thông tin thành phần rõ ràng</span>
        <span>Chu trình vừa đủ mỗi ngày</span>
      </div>
      <main className="home-content">
        <Suspense fallback={null}>
          <HomeAdvertisement />
        </Suspense>
        <Suspense fallback={<p role="status">Đang tải sản phẩm…</p>}>
          <Catalog />
        </Suspense>
        <section className="routine">
          <div>
            <span className="eyebrow">YOUR SKIN, YOUR RITUAL</span>
            <h2>
              Hiểu da một chút.
              <br />
              Chăm da đúng hơn.
            </h2>
            <p>
              Lưu hồ sơ da, chọn nhu cầu và ngân sách để khám phá gợi ý có giải
              thích từ hệ thống.
            </p>
          </div>
          <div>
            <Link className="primary" href="/skin-assessment">
              Tìm hiểu làn da của bạn
            </Link>
            <p>Gợi ý hỗ trợ mua sắm, không thay thế tư vấn da liễu.</p>
          </div>
        </section>
        <section className="editorial">
          <div>
            <span className="eyebrow">LESS, BUT BETTER</span>
            <h2>Chăm da không cần phức tạp.</h2>
            <p>
              Ba bước cơ bản là một khởi đầu để bạn khám phá thói quen chăm sóc
              da.
            </p>
          </div>
          <div className="steps">
            {["Làm sạch", "Dưỡng ẩm", "Chống nắng"].map((s, i) => (
              <div className="step" key={s}>
                <b>0{i + 1}</b>
                <p>{s}</p>
              </div>
            ))}
          </div>
        </section>
      </main>
    </>
  );
}
