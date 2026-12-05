"use client";
import { FormEvent, useEffect, useState } from "react";
import { api, json, message } from "@/lib/api";
import type { CatalogOption, Profile, Match } from "@/types";
import { ProductCard } from "@/components/catalog/ProductCard";
export function ProfileForm() {
  const [profile, setProfile] = useState<Profile | null>(null),
    [matches, setMatches] = useState<Match[] | null>(null),
    [error, setError] = useState(""),
    [busy, setBusy] = useState(false);
  const [skinTypes, setSkinTypes] = useState<CatalogOption[]>([]);
    const [categories, setCategories] = useState<{ id: number; name: string }[]>([]);

useEffect(() => {
  api<{ id: number; name: string }[]>("/categories")
    .then(setCategories)
    .catch((e) => setError(message(e)));
}, []);
  useEffect(() => {
    api<CatalogOption[]>("/skin-types").then(setSkinTypes).catch(e => setError(message(e)));
    api<Profile>("/profile")
      .then(setProfile)
      .catch((e) => setError(message(e)));
  }, []);
  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError("");
    try {
      await api("/profile", json("PUT", profile));
      setMatches(await api<Match[]>("/recommendations"));
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  return (
    <>
      <span className="eyebrow">YOUR SKIN, YOUR RITUAL</span>
      <h2>Hiểu da một chút.</h2>
      <p>
        Ngân sách áp dụng cho mỗi sản phẩm. Thành phần cần tránh cách nhau bằng
        dấu phẩy, khớp tên thành phần khai báo.
      </p>
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
      {profile && (
        <form className="profile-form" onSubmit={submit}>
          <label>
            Loại da
            <select
              value={profile.skin}
              onChange={(e) => setProfile({ ...profile, skin: e.target.value })}
            >
              {!profile.skin && <option value="" disabled>Chọn loại da</option>}
              {profile.skin && !skinTypes.some(option => option.name === profile.skin) && <option>{profile.skin}</option>}
              {skinTypes.map(option => <option key={option.id}>{option.name}</option>)}
            </select>
          </label>
          <label>
            Ngân sách / sản phẩm (₫)
            <input
              type="number"
              required
              min={1}
              max={100000000}
              value={profile.budget}
              onChange={(e) =>
                setProfile({ ...profile, budget: Number(e.target.value) })
              }
            />
          </label>
<label>
  Danh mục sản phẩm
  <select
    value={profile.categoryId ?? ""}
    onChange={(e) => {
      const value = e.target.value;
      setProfile({
        ...profile,
        categoryId: value === "" ? null : Number(value),
      });
    }}
  >
    <option value="">Tất cả danh mục</option>
    {profile.categoryId && !categories.some(category => category.id === profile.categoryId) && <option value={profile.categoryId}>Danh mục trước đây</option>}
    {categories.map((category) => (
      <option key={category.id} value={category.id}>
        {category.name}
      </option>
    ))}
  </select>
</label>
          <label>
            Thành phần cần tránh
            <input
              maxLength={1000}
              placeholder="Ví dụ: Niacinamide, Glycerin"
              value={profile.avoid}
              onChange={(e) =>
                setProfile({ ...profile, avoid: e.target.value })
              }
            />
          </label>
          <button className="primary" disabled={busy || !profile.skin}>
            {busy ? "Đang xử lý…" : "Lưu hồ sơ & xem gợi ý ↗"}
          </button>
        </form>
      )}
      <p className="muted">
        Gợi ý dựa trên luật và dữ liệu khai báo, không chẩn đoán tình trạng da.
      </p>
      {matches && (
        <>
          <h2>Gợi ý cho bạn</h2>
          <div className="grid">
            {matches.map((m) => (
              <div key={m.product.id}>
                <ProductCard product={m.product} />
                <p className="reason">
                  Điểm xếp hạng: {m.score}/100
                  <br />
                  {m.reasons.join(" · ")}
                </p>
              </div>
            ))}
            {!matches.length && (
              <p>
                Chưa có sản phẩm thỏa điều kiện. Điều chỉnh hồ sơ hoặc ngân
                sách.
              </p>
            )}
          </div>
        </>
      )}
    </>
  );
}
