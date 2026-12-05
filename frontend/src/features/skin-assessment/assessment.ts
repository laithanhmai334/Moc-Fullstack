import type { SkinPhotoIssue, SkinType } from "@/types";

export const skinLabels = {
  dry: "Da khô",
  oily: "Da dầu",
  normal: "Da thường",
  combination: "Da hỗn hợp",
} satisfies Record<SkinType, string>;

export const questions = [
  {
    id: "tZone",
    text: "Vùng chữ T (trán, mũi, cằm) có bóng nhờn vào giữa ngày?",
  },
  { id: "cheeks", text: "Hai má có bóng nhờn vào giữa ngày?" },
  {
    id: "tightness",
    text: "Hai má có cảm giác căng khô ngay sau khi rửa mặt nhẹ nhàng?",
  },
  {
    id: "flaking",
    text: "Bạn có thấy da hai má bong vảy khô li ti?",
  },
] as const;

export const options = [
  { value: "rare", text: "Không hoặc hiếm khi" },
  { value: "sometimes", text: "Một số ngày" },
  { value: "often", text: "Hầu hết các ngày" },
  { value: "unknown", text: "Chưa để ý" },
] as const;

export type Question = (typeof questions)[number]["id"];
export type Frequency = (typeof options)[number]["value"];
export type Answers = Partial<Record<Question, Frequency>>;

export const qualityMessages = {
  low_resolution: "Ảnh quá nhỏ. Hãy dùng ảnh rõ hơn hoặc chụp lại bằng camera.",
  too_dark: "Ảnh thiếu sáng. Hãy hướng mặt về nơi có ánh sáng dịu và đều.",
  too_bright: "Ánh sáng quá mạnh. Hãy tránh đèn chiếu thẳng hoặc nắng gắt.",
  face_not_visible:
    "Chưa thấy rõ khuôn mặt. Hãy vén tóc và để lộ mắt, mũi, miệng.",
  multiple_faces: "Ảnh cần có một khuôn mặt duy nhất.",
  center_face: "Hãy đặt toàn bộ khuôn mặt vào giữa khung hình.",
  move_closer: "Hãy đưa khuôn mặt lại gần camera hơn một chút.",
  move_back: "Hãy lùi lại để thấy rõ toàn bộ khuôn mặt.",
  blurred: "Ảnh thiếu nét. Hãy giữ máy ổn định và chờ camera lấy nét.",
  face_forward: "Hãy nhìn thẳng vào camera và giữ đầu thẳng.",
} satisfies Record<SkinPhotoIssue, string>;

export const skinObservations = {
  dry: "Hai vùng ít bóng nhờn, còn hai má thường căng khô hoặc bong vảy.",
  oily: "Vùng chữ T và hai má thường bóng nhờn, ít căng khô hoặc bong vảy.",
  normal: "Da ít bóng nhờn và hiếm khi căng khô hay bong vảy.",
  combination: "Vùng chữ T thường bóng nhờn, còn hai má hiếm khi bóng nhờn.",
} satisfies Record<SkinType, string>;

export function questionnaireType(answers: Answers): SkinType | null {
  if (questions.some(({ id }) => !answers[id])) return null;

  const { tZone, cheeks, tightness, flaking } = answers;
  const lowOil = tZone === "rare" && cheeks === "rare";
  const drynessOften = tightness === "often" || flaking === "often";
  const drynessRare = tightness === "rare" && flaking === "rare";

  // The regional pattern can be clear even when a dry-skin sign is unobserved.
  // Unobserved signs never count as absent.
  if (tZone === "often" && cheeks === "often" && drynessRare) return "oily";
  if (tZone === "often" && cheeks === "rare") return "combination";
  if (lowOil && drynessOften) return "dry";
  if (lowOil && drynessRare) return "normal";
  return null;
}

export type Assessment =
  | { skin: null }
  | {
      skin: SkinType;
      photo: "skipped" | "supports" | "differs" | "unclear" | "unavailable";
    };

export function assessSkin(
  skin: SkinType | null,
  photo?: SkinType | "inconclusive" | "unavailable",
): Assessment {
  if (!skin) return { skin: null };
  if (!photo) return { skin, photo: "skipped" };
  if (photo === "inconclusive") return { skin, photo: "unclear" };
  if (photo === "unavailable") return { skin, photo: "unavailable" };
  return { skin, photo: photo === skin ? "supports" : "differs" };
}
