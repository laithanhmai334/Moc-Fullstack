import type { Metadata } from "next";
import { SkinAssessment } from "@/features/skin-assessment/SkinAssessment";

export const metadata: Metadata = {
  title: "Tìm hiểu da",
  description: "Tìm hiểu loại da qua ảnh khuôn mặt hoặc bốn câu hỏi về da.",
};

export default function Page() {
  return <SkinAssessment />;
}
