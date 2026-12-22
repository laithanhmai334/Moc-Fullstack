import type { Metadata } from "next";
import "./globals.css";
import { StoreProvider } from "@/providers/StoreProvider";
import { Header } from "@/components/layout/Header";
import { ZaloContact } from "@/components/layout/ZaloContact";
import { Footer } from "@/components/layout/Footer";
export const metadata: Metadata = {
  title: {
    default: "Mộc Skin & Soul — Chăm sóc da theo cách của bạn",
    template: "%s | Mộc Skin & Soul",
  },
  description: "Cửa hàng chăm sóc da — dự án học tập full-stack.",
};
export default function RootLayout({
  children,
}: {
  children: React.ReactNode;
}) {
  return (
    <html lang="vi">
      <body>
        <a className="skip-link" href="#main-content">Đến nội dung chính</a>
        <StoreProvider>
          <Header />
          <div id="main-content" tabIndex={-1}>{children}</div>
          <Footer />
          <ZaloContact />
        </StoreProvider>
      </body>
    </html>
  );
}
