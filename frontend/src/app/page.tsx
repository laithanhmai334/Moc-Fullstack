import { Suspense } from "react";
import { Catalog } from "@/features/catalog/Catalog";
import { HomeAdvertisement } from "@/features/catalog/HomeAdvertisement";
import { HeroSlider } from "@/components/layout/HeroSlider";
import { HomeWorkspaceRedirect } from "@/features/auth/HomeWorkspaceRedirect";
export default function Home() {
  return (
    <>
      <HomeWorkspaceRedirect />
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
