"use client";

import Link from "next/link";
import { useEffect, useState } from "react";

const slides = [
  "/images/hero-skincare.webp",
  "/images/hero-skincare-2.webp",
  "/images/hero-skincare-3.webp",
  "/images/hero-skincare-4.webp",
];

export function HeroSlider() {
  const [current, setCurrent] = useState(0);
  const [started, setStarted] = useState(false);
  const [paused, setPaused] = useState(false);
  const [reduceMotion, setReduceMotion] = useState(false);
  const [hidden, setHidden] = useState(false);

  useEffect(() => {
    const preference = window.matchMedia("(prefers-reduced-motion: reduce)");
    const updateMotion = () => setReduceMotion(preference.matches);
    const updateVisibility = () => setHidden(document.hidden);
    updateMotion();
    updateVisibility();
    preference.addEventListener("change", updateMotion);
    document.addEventListener("visibilitychange", updateVisibility);
    return () => {
      preference.removeEventListener("change", updateMotion);
      document.removeEventListener("visibilitychange", updateVisibility);
    };
  }, []);

  useEffect(() => {
    if (paused || reduceMotion || hidden) return;
    const timer = window.setTimeout(() => {
      setStarted(true);
      setCurrent((index) => (index + 1) % slides.length);
    }, 5000);
    return () => window.clearTimeout(timer);
  }, [current, paused, reduceMotion, hidden]);

  function changeSlide(direction: number) {
    setPaused(true);
    setStarted(true);
    setCurrent(
      (index) => (index + direction + slides.length) % slides.length,
    );
  }

  return (
    <section
      className="hero-slider"
      aria-label="Bộ sưu tập chăm sóc da Mộc"
      aria-roledescription="carousel"
    >
      <picture className="hero-slide" aria-hidden="true">
        {current === 0 && <source media="(max-width: 640px)" srcSet="/images/hero-skincare-mobile.webp" />}
        <img src={slides[current]} alt="" fetchPriority={started ? "auto" : "high"} />
      </picture>

      {/* Lớp phủ giúp chữ dễ đọc */}
      <div className="hero-slider-shade" />

      <div className="hero-slider-content">
        <span className="eyebrow">
          Chăm da giản đơn · Yêu mình nhiều hơn
        </span>

        <h1>
          Lắng nghe da.
          <br />
          Chạm vào
          <br />
          <em>điều tự nhiên.</em>
        </h1>

        <p>
          Mỗi làn da là một câu chuyện riêng. Tìm những sản phẩm và
          chu trình chăm sóc dành cho câu chuyện của bạn.
        </p>

        <Link className="primary" href="/products">
          Khám phá sản phẩm ↗
        </Link>
      </div>

      <button
        type="button"
        className="hero-arrow hero-arrow-prev"
        aria-label="Ảnh trước"
        onClick={() => changeSlide(-1)}
      >
        ‹
      </button>

      <button
        type="button"
        className="hero-arrow hero-arrow-next"
        aria-label="Ảnh tiếp theo"
        onClick={() => changeSlide(1)}
      >
        ›
      </button>

      <div className="hero-slider-controls">
        {slides.map((image, index) => (
          <button
            key={image}
            type="button"
            className={`hero-dot ${index === current ? "is-active" : ""}`}
            aria-label={`Chuyển đến ảnh ${index + 1}`}
            aria-current={index === current ? "true" : undefined}
            onClick={() => { setPaused(true); setStarted(true); setCurrent(index); }}
          />
        ))}
        {!reduceMotion && (
          <button type="button" className="hero-pause" onClick={() => setPaused(value => !value)}>
            {paused ? "Tự chuyển ảnh" : "Tạm dừng"}
          </button>
        )}

      </div>
    </section>
  );
}
