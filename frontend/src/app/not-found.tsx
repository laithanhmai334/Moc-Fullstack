import Link from "next/link";
export default function NotFound() {
  return (
    <main>
      <h2>Không tìm thấy trang.</h2>
      <Link className="primary" href="/">
        Về trang chủ
      </Link>
    </main>
  );
}
