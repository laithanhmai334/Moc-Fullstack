import type { Metadata } from "next";
import { SkinAssessment } from "@/features/skin-assessment/SkinAssessment";

export const metadata: Metadata = {
  title: "Tìm hiểu da | Mộc",
  description:
    "Quan sát da theo vùng và dùng ảnh khuôn mặt để đối chiếu xu hướng loại da.",
};

export default function Page() {
  return <SkinAssessment />;
}
