import type { VerifiedProductReview } from "@/types";

type ReviewContent = Pick<VerifiedProductReview, "rating" | "content">;
export type DemoReview = ReviewContent & { reviewer_name: string };

const demoReviewerNames = ["Minh Anh", "Thu Hà", "Bảo Ngọc"];

const byCategory: Record<string, readonly ReviewContent[]> = {
  "Tẩy trang": [
    {
      rating: 5,
      content:
        "Mình dùng cuối ngày để lau lớp chống nắng. Dễ thao tác, sau đó mình vẫn rửa mặt như bình thường.",
    },
    {
      rating: 4,
      content:
        "Lớp nền mỏng lau khá nhanh. Mình cần thêm một lượt ở những chỗ có trang điểm kỹ hơn.",
    },
    {
      rating: 3,
      content:
        "Tiện khi dùng ở nhà, nhưng mình muốn có dung tích nhỏ hơn để mang đi.",
    },
  ],
  "Sữa rửa mặt": [
    {
      rating: 5,
      content:
        "Mình dùng vào buổi tối sau bước tẩy trang. Chỉ cần một lượng nhỏ, rửa lại với nước cũng nhanh.",
    },
    {
      rating: 4,
      content:
        "Da thấy sạch sau khi rửa. Những hôm mặt khô hơn mình muốn thoa kem dưỡng ngay.",
    },
    {
      rating: 3,
      content:
        "Hợp với chu trình buổi tối của mình. Mình thích loại tạo ít bọt hơn cho buổi sáng.",
    },
  ],
  Serum: [
    {
      rating: 5,
      content:
        "Mình dùng vài giọt trước kem dưỡng. Dễ tán một lớp mỏng và không phải đợi lâu giữa hai bước.",
    },
    {
      rating: 4,
      content:
        "Mình thích dùng buổi tối hơn. Buổi sáng nếu lấy hơi nhiều thì phải đợi thêm trước khi bôi chống nắng.",
    },
    {
      rating: 3,
      content:
        "Kết cấu dễ dùng. Sau vài lần thử mình vẫn chưa thấy khác biệt rõ trong chu trình hiện tại.",
    },
  ],
  "Kem dưỡng ẩm": [
    {
      rating: 5,
      content:
        "Một lớp mỏng sau khi rửa mặt là vừa với mình. Vùng hai má có cảm giác dễ chịu hơn khi ngồi phòng máy lạnh.",
    },
    {
      rating: 4,
      content:
        "Mình dùng buổi tối là hợp nhất. Ban ngày chỉ lấy một ít ở hai má để vùng trán đỡ bóng.",
    },
    {
      rating: 3,
      content: "Dễ tán, nhưng những hôm trời nóng mình thích kết cấu nhẹ hơn.",
    },
  ],
  "Kem chống nắng": [
    {
      rating: 5,
      content:
        "Mình bôi sau kem dưỡng rồi đợi một chút trước khi ra ngoài. Dễ tán đều quanh mũi và viền tóc.",
    },
    {
      rating: 4,
      content:
        "Dùng hằng ngày khá tiện. Khi bôi lại giữa trưa mình thấy vùng trán hơi bóng.",
    },
    {
      rating: 3,
      content:
        "Mình dùng ổn khi để mặt mộc. Lúc có lớp nền bên trên mình phải tán chậm hơn.",
    },
  ],
  "Nước hoa hồng/Toner": [
    {
      rating: 5,
      content:
        "Mình đổ một ít ra tay rồi vỗ lên da sau bước rửa mặt. Thêm vào chu trình buổi sáng khá nhanh.",
    },
    {
      rating: 4,
      content:
        "Dùng một lớp mỏng thấy dễ chịu. Nếu vội mình vẫn bỏ qua bước này và bôi kem dưỡng luôn.",
    },
    {
      rating: 3,
      content: "Dùng đơn giản, nhưng mình chưa thấy cần dùng đều mỗi ngày.",
    },
  ],
  "Mặt nạ dưỡng da": [
    {
      rating: 5,
      content:
        "Mình thường để dành dùng cuối tuần, khi có thời gian làm đủ các bước theo hướng dẫn. Da thấy dễ chịu sau đó.",
    },
    {
      rating: 4,
      content:
        "Mình thích cảm giác mát lúc dùng. Sau khi lấy mặt nạ xuống, mình đợi một lúc rồi mới thoa kem dưỡng.",
    },
    {
      rating: 3,
      content:
        "Dùng thử thấy ổn, nhưng mình thích một chu trình ngắn hơn vào những ngày đi làm.",
    },
  ],
  "Tẩy tế bào chết": [
    {
      rating: 4,
      content:
        "Mình dùng buổi tối theo tần suất trên nhãn. Thao tác đơn giản và dễ thêm vào chu trình cuối tuần.",
    },
    {
      rating: 3,
      content:
        "Mình vẫn đang thử với tần suất thưa. Vùng má khô nên mình cẩn thận hơn khi dùng ở chỗ đó.",
    },
    {
      rating: 2,
      content:
        "Sau lần thử đầu, da mình thấy hơi căng. Mình quay lại chu trình dưỡng quen thuộc.",
    },
  ],
  "Kem mắt": [
    {
      rating: 5,
      content:
        "Chấm một lượng nhỏ quanh vùng mắt là đủ. Mình thích dùng trước kem dưỡng vào buổi tối.",
    },
    {
      rating: 4,
      content:
        "Dễ lấy lượng vừa dùng. Buổi sáng mình chỉ thoa một lớp rất mỏng trước khi trang điểm.",
    },
    {
      rating: 3,
      content:
        "Cảm giác dễ chịu lúc thoa. Mình chưa thấy khác biệt rõ sau vài lần dùng.",
    },
  ],
  "Dầu dưỡng da": [
    {
      rating: 5,
      content:
        "Mình dùng một giọt ở vùng má vào cuối chu trình tối. Dễ dàn mỏng mà không cần lấy thêm.",
    },
    {
      rating: 4,
      content:
        "Hợp với mình vào những hôm da khô. Nếu dùng nhiều thì phần trán hơi bóng.",
    },
    {
      rating: 3,
      content: "Mình chỉ dùng buổi tối vì ban ngày thích cảm giác nhẹ hơn.",
    },
  ],
};

const legacyCategories: Record<string, string> = {
  "Làm sạch": "Sữa rửa mặt",
  "Dưỡng ẩm": "Kem dưỡng ẩm",
  "Chống nắng": "Kem chống nắng",
};

const generalReviews: readonly ReviewContent[] = [
  {
    rating: 5,
    content:
      "Nhãn dễ đọc và có hướng dẫn rõ. Mình dùng thử vào cuối tuần để có thời gian làm quen với sản phẩm.",
  },
  {
    rating: 4,
    content:
      "Dễ thêm vào chu trình hiện tại. Mình muốn dùng lâu hơn rồi mới quyết định có mua lại không.",
  },
  {
    rating: 3,
    content:
      "Trải nghiệm ban đầu ở mức ổn. Mình vẫn thích sản phẩm quen thuộc hơn cho những ngày cần chuẩn bị nhanh.",
  },
];

export function demoReviewsFor(category: string): readonly DemoReview[] {
  const name = category.trim();
  const canonical = Object.hasOwn(legacyCategories, name)
    ? legacyCategories[name]
    : name;
  const reviews = Object.hasOwn(byCategory, canonical)
    ? byCategory[canonical]
    : generalReviews;
  return reviews.map((review, index) => ({
    ...review,
    reviewer_name: demoReviewerNames[index % demoReviewerNames.length],
  }));
}
