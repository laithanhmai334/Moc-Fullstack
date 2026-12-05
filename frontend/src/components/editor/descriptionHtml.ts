import DOMPurify from "dompurify";
export const FONT_NAMES = ["Arial", "Georgia", "Times New Roman", "sans-serif"];
export const FONT_SIZES = ["12px", "14px", "16px", "18px", "24px", "32px"];
export function plainToHtml(text: string) {
  const escaped = text
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
  return escaped
    .split(/\r?\n\r?\n/)
    .map((p) => `<p>${p.replace(/\r?\n/g, "<br>")}</p>`)
    .join("");
}
export function sanitizeDescription(html: string) {
  if (typeof window === "undefined") return "";
  const safe = DOMPurify.sanitize(html, {
    ALLOWED_TAGS: [
      "p",
      "br",
      "strong",
      "b",
      "em",
      "i",
      "u",
      "s",
      "h2",
      "h3",
      "ul",
      "ol",
      "li",
      "blockquote",
      "span",
      "a",
      "img",
    ],
    ALLOWED_ATTR: ["href", "src", "alt", "title", "style", "rel"],
  });
  const doc = new DOMParser().parseFromString(safe, "text/html");
  for (const el of Array.from(doc.body.querySelectorAll<HTMLElement>("*"))) {
    const family = el.style.fontFamily.replace(/["']/g, "");
    const size = el.style.fontSize,
      align = el.style.textAlign;
    el.removeAttribute("style");
    if (FONT_NAMES.includes(family)) el.style.fontFamily = family;
    if (FONT_SIZES.includes(size)) el.style.fontSize = size;
    if (["left", "center", "right", "justify"].includes(align))
      el.style.textAlign = align;
    if (el.tagName === "IMG") {
      const src = el.getAttribute("src") || "";
      if (
        !/^\/api\/product-images\/[0-9a-f-]{36}\.png$/.test(src) &&
        !/^\/images\/[A-Za-z0-9_./-]+$/.test(src) &&
        !/^https:\/\/res\.cloudinary\.com\/[a-z0-9_-]+\/image\/upload\/v[0-9]+\/moc\/products\/[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\.png$/.test(src)
      )
        el.remove();
      else if (src.includes("..")) el.remove();
    }
    if (el.tagName === "A") {
      if (!/^(https?:\/\/|mailto:)/i.test(el.getAttribute("href") || ""))
        el.removeAttribute("href");
      el.setAttribute("rel", "noopener noreferrer nofollow");
    }
  }
  return doc.body.innerHTML;
}
