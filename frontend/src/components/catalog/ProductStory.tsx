import type { Product } from "@/types";
import { demoProductProfiles } from "./demoProductProfiles";
import { ProductDescription } from "./ProductDescription";

const formats = {
  cleanser: {
    label: "Làm sạch",
    story:
      "Bắt đầu chu trình bằng bước rửa mặt để cuốn đi bụi bẩn và dầu thừa tích tụ trong ngày. Rửa lại với nước theo hướng dẫn trên bao bì rồi tiếp tục với các bước dưỡng.",
  },
  eyes: {
    label: "Chăm sóc vùng mắt",
    story:
      "Dành riêng một bước cho vùng da quanh mắt. Lấy một lượng nhỏ theo hướng dẫn của sản phẩm, tán nhẹ và tránh để mỹ phẩm tiếp xúc trực tiếp với mắt.",
  },
  mask: {
    label: "Đắp mặt nạ",
    story:
      "Một bước bổ sung cho những hôm bạn có thêm thời gian chăm da. Xem nhãn để biết mặt nạ cần rửa lại hay có thể để qua đêm, cũng như thời gian lưu trên da.",
  },
  moisturizer: {
    label: "Dưỡng ẩm",
    story:
      "Khép lại các bước dưỡng với kem hoặc gel dưỡng ẩm. Nếu dùng trong chu trình buổi sáng, hãy để lớp dưỡng ổn định trên da trước khi thoa kem chống nắng.",
  },
  sunscreen: {
    label: "Chống nắng",
    story:
      "Dành bước cuối buổi sáng cho sản phẩm chống nắng. Kiểm tra chỉ số và lượng dùng trên nhãn, đồng thời xem hướng dẫn thoa lại khi ở ngoài trời, đổ mồ hôi hoặc sau khi tiếp xúc với nước.",
  },
  treatment: {
    label: "Dưỡng chuyên biệt",
    story:
      "Thêm một bước dưỡng theo nhu cầu bạn đang ưu tiên. Đọc kỹ chỉ dẫn về thứ tự và tần suất dùng vì chúng có thể khác nhau giữa serum, dầu dưỡng và kem dưỡng chuyên biệt.",
  },
  exfoliant: {
    label: "Tẩy tế bào chết",
    story:
      "Đây là bước bổ sung vào chu trình làm sạch. Hãy xem thời gian tiếp xúc và tần suất trên nhãn trước khi dùng, nhất là khi chu trình đã có sản phẩm tẩy tế bào chết khác.",
  },
  makeup: {
    label: "Lớp nền trang điểm",
    story:
      "Sử dụng ở bước chuẩn bị hoặc tạo lớp nền, tùy định dạng sản phẩm. Tán từng lớp mỏng để dễ điều chỉnh độ che phủ và kiểm tra hướng dẫn chống nắng nếu nhãn có ghi chỉ số SPF.",
  },
  wipes: {
    label: "Làm sạch bằng miếng lau",
    story:
      "Định dạng miếng lau giúp lấy sẵn một phần cho mỗi lần dùng. Lau nhẹ theo hướng dẫn trên nhãn, tránh chà xát và đóng kín hộp sau khi lấy.",
  },
  toner: {
    label: "Toner sau rửa mặt",
    story:
      "Đưa toner vào ngay sau bước rửa mặt để dễ sắp xếp thứ tự các lớp dưỡng. Xem nhãn để biết nên vỗ trực tiếp hay dùng với bông.",
  },
  splashMask: {
    label: "Mặt nạ dạng nước",
    story:
      "Định dạng lỏng có cách dùng khác mặt nạ kem hoặc đất sét. Kiểm tra tỷ lệ pha, thời gian tiếp xúc và cách rửa lại trên bao bì trước khi sử dụng.",
  },
  essence: {
    label: "Tinh chất dưỡng",
    story:
      "Dành một lớp mỏng cho tinh chất sau bước làm sạch, rồi tiếp tục với lớp dưỡng phù hợp với chu trình của bạn. Theo dõi hướng dẫn nếu sản phẩm có thứ tự dùng riêng.",
  },
  eyeMask: {
    label: "Mặt nạ vùng mắt",
    story:
      "Đặt miếng mặt nạ theo hình dáng vùng da dưới mắt và canh thời gian theo nhãn. Sau khi gỡ, tiếp tục với các bước chăm sóc vùng mắt thường dùng của bạn.",
  },
};

const mocStories: Record<string, { intro: string; routine: string }> = {
  "MOC-CL-001": {
    intro:
      "Daily Balance mở đầu chu trình bằng một bước rửa mặt nhẹ nhàng. Chai 150 ml dành cho bước làm sạch hằng ngày, với glycerin và trà xanh trong danh sách thành phần.",
    routine:
      "Làm ướt mặt, massage nhẹ và rửa lại với nước. Tiếp tục với serum hoặc kem dưỡng sau khi thấm khô da.",
  },
  "MOC-SE-001": {
    intro:
      "Dew Drops là serum cấp ẩm 30 ml cho chu trình dưỡng da khô hoặc da thường. Công thức minh họa kết hợp hyaluronic acid và glycerin.",
    routine:
      "Thoa serum sau bước làm sạch, rồi thêm kem dưỡng nếu bạn muốn khép lại chu trình với một lớp dưỡng ẩm.",
  },
  "MOC-MO-001": {
    intro:
      "Soft Cloud là kem dưỡng ẩm 50 g dùng hằng ngày. Ceramide và glycerin có trong danh sách thành phần của sản phẩm minh họa này.",
    routine:
      "Tán kem sau serum hoặc dùng ngay sau khi rửa mặt trong một chu trình đơn giản. Buổi sáng, tiếp tục với kem chống nắng.",
  },
  "MOC-SP-001": {
    intro:
      "Daily Shade là kem chống nắng 50 ml cho bước cuối của chu trình buổi sáng. Danh mục minh họa ghi nhận glycerin trong danh sách thành phần.",
    routine:
      "Thoa sau kem dưỡng và trước lớp trang điểm. Đối chiếu chỉ số bảo vệ và hướng dẫn thoa lại trên nhãn bao bì.",
  },
  "MOC-MO-002": {
    intro:
      "Fresh Leaf là gel dưỡng 50 g có kết cấu mỏng nhẹ. Danh mục minh họa xếp sản phẩm vào nhóm dành cho da dầu và da hỗn hợp, với glycerin và panthenol trong bảng thành phần.",
    routine:
      "Tán một lớp gel sau bước làm sạch hoặc serum. Buổi sáng, chờ lớp dưỡng ổn định trước khi thoa chống nắng.",
  },
  "MOC-SE-002": {
    intro:
      "Calm Morning là serum 30 ml cho bước chăm sóc da hằng ngày. Niacinamide và panthenol là hai thành phần được ghi trong danh mục minh họa.",
    routine:
      "Dùng sau bước làm sạch rồi tiếp tục với kem hoặc gel dưỡng. Nếu dùng vào buổi sáng, hoàn tất chu trình bằng kem chống nắng.",
  },
};

const familiarIngredients = new Set([
  "glycerin",
  "panthenol",
  "niacinamide",
  "sodium hyaluronate",
  "hyaluronic acid",
  "squalane",
  "tocopherol",
]);

export function ProductStory({ product }: { product: Product }) {
  const seed = Object.hasOwn(mocStories, product.sku)
    ? mocStories[product.sku]
    : undefined;
  const demo = Object.hasOwn(demoProductProfiles, product.sku)
    ? demoProductProfiles[product.sku as keyof typeof demoProductProfiles]
    : undefined;
  const format = demo && formats[demo[1]];
  const sourceDescription =
    product.descriptionFormat !== "html" &&
    (seed
      ? product.description.endsWith("Sản phẩm minh họa.")
      : Boolean(demo && product.description.includes("dataset nguồn")));
  const ingredients = (product.ingredients ?? "")
    .split(",")
    .map((value) => value.trim())
    .filter((value) => familiarIngredients.has(value.toLowerCase()))
    .slice(0, 3);

  return (
    <section
      className="admin-product-section product-story"
      aria-labelledby="product-story-title"
    >
      <h2 id="product-story-title">Mô tả sản phẩm</h2>
      {!sourceDescription && (
        <ProductDescription
          value={product.description}
          format={product.descriptionFormat}
        />
      )}
      {seed && sourceDescription && <p>{seed.intro}</p>}
      {demo && format && sourceDescription && (
        <p>
          {product.name} của {demo[0]} thuộc nhóm{" "}
          {format.label.toLocaleLowerCase("vi-VN")}.{" "}
          {ingredients.length > 0 && (
            <>Trong danh sách thành phần có {ingredients.join(", ")}.</>
          )}
        </p>
      )}
      {(seed || format) && (
        <div className="product-story-routine">
          <h3>Vị trí trong chu trình</h3>
          <p>{seed?.routine ?? format?.story}</p>
        </div>
      )}
      {demo && (
        <p className="muted">
          Thành phần và nhãn loại da tham khảo từ bộ dữ liệu mỹ phẩm. Đối chiếu
          với bao bì trước khi sử dụng.
        </p>
      )}
    </section>
  );
}
