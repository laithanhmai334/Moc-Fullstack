import type { NextConfig } from "next";
const config: NextConfig = {
  poweredByHeader: false,
  allowedDevOrigins: (process.env.NEXT_ALLOWED_DEV_ORIGINS ?? "chivalric-overrigorously-bev.ngrok-free.dev")
    .split(",").map(origin => origin.trim()).filter(Boolean),
  async headers() {
    return [{ source: "/:path*", headers: [
      { key: "Content-Security-Policy", value: "frame-ancestors 'none'; object-src 'none'; base-uri 'self'" },
      { key: "X-Content-Type-Options", value: "nosniff" },
      { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
      { key: "Permissions-Policy", value: "geolocation=(), microphone=(), camera=(self)" },
    ] }];
  },
  async redirects() {
    const cloud = process.env.CATALOG_IMAGE_CLOUD;
    if (!cloud) return [];
    const release = process.env.CATALOG_IMAGE_RELEASE || "r1";
    if (!/^[a-z0-9_-]+$/.test(cloud) || !/^r[0-9]+$/.test(release)) {
      throw new Error("Invalid Cloudinary catalog configuration");
    }
    const cdn = `https://res.cloudinary.com/${cloud}/image/upload/v1/moc/catalog/${release}`;
    const sku = "(?:DEMO-COS-[0-9A-F]{16}|MOC-[A-Z]{2}-[0-9]{3})";
    return [
      { source: `/images/products/:file(${sku}\\.webp)`, destination: `${cdn}/:file`, permanent: false },
      { source: `/images/products/gallery/:file(${sku}-(?:detail|studio)\\.webp)`, destination: `${cdn}/gallery/:file`, permanent: false },
    ];
  },
  async rewrites() {
    return {
      fallback: [
        {
          source: "/api/:path*",
          destination: `${process.env.API_INTERNAL_URL || "http://localhost:8080"}/api/:path*`,
        },
      ],
    };
  },
};
export default config;
