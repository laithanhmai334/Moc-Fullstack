"use client";
import { useEffect, useRef, useState } from "react";
import { EditorContent, useEditor, useEditorState } from "@tiptap/react";
import StarterKit from "@tiptap/starter-kit";
import Image from "@tiptap/extension-image";
import { TextStyle, FontFamily, FontSize } from "@tiptap/extension-text-style";
import TextAlign from "@tiptap/extension-text-align";
import { api, message } from "@/lib/api";
import {
  FONT_NAMES,
  FONT_SIZES,
  plainToHtml,
  sanitizeDescription,
} from "./descriptionHtml";
export function ProductDescriptionEditor({
  initialValue = "",
  initialFormat = "plain",
  disabled = false,
  onUploading,
}: {
  initialValue?: string;
  initialFormat?: string;
  disabled?: boolean;
  onUploading?: (value: boolean) => void;
}) {
  const initial = useRef({ initialValue, initialFormat });
  const [html, setHtml] = useState(
    initialFormat === "html" ? initialValue : plainToHtml(initialValue),
  );
  const [error, setError] = useState("");
  const [uploading, setUploading] = useState(false);
  const fileInput = useRef<HTMLInputElement>(null);
  const editor = useEditor({
    immediatelyRender: false,
    extensions: [
      StarterKit.configure({
        heading: { levels: [2, 3] },
        link: { openOnClick: false },
      }),
      Image.configure({ allowBase64: false }),
      TextStyle,
      FontFamily,
      FontSize,
      TextAlign.configure({ types: ["heading", "paragraph"] }),
    ],
    content: "",
    editorProps: {
      attributes: { class: "moc-rich-content", "aria-label": "Mô tả sản phẩm" },
    },
    onUpdate: ({ editor }) => setHtml(editor.getHTML()),
  });
  useEffect(() => {
    if (!editor) return;
    const value = initial.current;
    editor.commands.setContent(
      value.initialFormat === "html"
        ? sanitizeDescription(value.initialValue)
        : plainToHtml(value.initialValue),
      { emitUpdate: false },
    );
    setHtml(editor.getHTML());
  }, [editor]);
  useEffect(() => {
    editor?.setEditable(!disabled && !uploading);
  }, [editor, disabled, uploading]);
  useEditorState({ editor, selector: (context) => context.editor?.state });
  const blocked = disabled || uploading || !editor;
  async function uploadImage(file: File) {
    if (blocked || !editor) return;
    if (
      !["image/jpeg", "image/png"].includes(file.type) ||
      file.size > 5 * 1024 * 1024
    ) {
      setError("Chọn ảnh JPEG/PNG tối đa 5 MiB");
      return;
    }
    setUploading(true);
    onUploading?.(true);
    setError("");
    try {
      const csrf = await api<{ token: string }>("/auth/csrf");
      const body = new FormData();
      body.append("file", file);
      const response = await fetch("/api/admin/product-images", {
        method: "POST",
        credentials: "same-origin",
        headers: { "X-XSRF-TOKEN": csrf.token },
        body,
      });
      const result = await response
        .json()
        .catch(() => ({ message: "Không đọc được phản hồi upload" }));
      if (!response.ok) throw new Error(result.message || "Không tải được ảnh");
      if (!editor.isDestroyed)
        editor
          .chain()
          .focus()
          .setImage({ src: result.imageUrl, alt: "Ảnh minh họa sản phẩm" })
          .run();
    } catch (e) {
      setError(message(e));
    } finally {
      setUploading(false);
      onUploading?.(false);
    }
  }
  function link() {
    if (!editor) return;
    const url = window.prompt(
      "Liên kết HTTPS",
      editor.getAttributes("link").href || "",
    );
    if (url === null) return;
    if (!url.trim()) {
      editor.chain().focus().unsetLink().run();
      return;
    }
    if (!/^https?:\/\//i.test(url)) {
      setError("Liên kết phải bắt đầu bằng http:// hoặc https://");
      return;
    }
    editor.chain().focus().setLink({ href: url.trim() }).run();
  }
  return (
    <div className="moc-rich-editor">
      <span>Mô tả sản phẩm</span>
      <div
        className="moc-rich-toolbar"
        role="toolbar"
        aria-label="Định dạng mô tả"
      >
        <select
          aria-label="Font chữ"
          disabled={blocked}
          value={editor?.getAttributes("textStyle").fontFamily || ""}
          onChange={(e) => {
            const v = e.target.value;
            if (v) editor?.chain().focus().setFontFamily(v).run();
            else editor?.chain().focus().unsetFontFamily().run();
          }}
        >
          <option value="">Font mặc định</option>
          {FONT_NAMES.map((x) => (
            <option key={x}>{x}</option>
          ))}
        </select>
        <select
          aria-label="Cỡ chữ"
          disabled={blocked}
          value={editor?.getAttributes("textStyle").fontSize || ""}
          onChange={(e) => {
            const v = e.target.value;
            if (v) editor?.chain().focus().setFontSize(v).run();
            else editor?.chain().focus().unsetFontSize().run();
          }}
        >
          <option value="">Cỡ mặc định</option>
          {FONT_SIZES.map((x) => (
            <option key={x}>{x}</option>
          ))}
        </select>
        <button
          type="button"
          disabled={blocked}
          aria-pressed={editor?.isActive("bold") || false}
          onClick={() => editor?.chain().focus().toggleBold().run()}
        >
          Đậm
        </button>
        <button
          type="button"
          disabled={blocked}
          aria-pressed={editor?.isActive("italic") || false}
          onClick={() => editor?.chain().focus().toggleItalic().run()}
        >
          Nghiêng
        </button>
        <button
          type="button"
          disabled={blocked}
          aria-pressed={editor?.isActive("underline") || false}
          onClick={() => editor?.chain().focus().toggleUnderline().run()}
        >
          Gạch chân
        </button>
        <button
          type="button"
          disabled={blocked}
          onClick={() =>
            editor?.chain().focus().toggleHeading({ level: 2 }).run()
          }
        >
          Tiêu đề
        </button>
        <button
          type="button"
          disabled={blocked}
          onClick={() => editor?.chain().focus().toggleBulletList().run()}
        >
          • Danh sách
        </button>
        <button
          type="button"
          disabled={blocked}
          onClick={() => editor?.chain().focus().toggleOrderedList().run()}
        >
          1. Danh sách
        </button>
        {(["left", "center", "right"] as const).map((value, index) => (
          <button
            key={value}
            type="button"
            disabled={blocked}
            onClick={() => editor?.chain().focus().setTextAlign(value).run()}
          >
            {["Trái", "Giữa", "Phải"][index]}
          </button>
        ))}
        <button type="button" disabled={blocked} onClick={link}>
          Liên kết
        </button>
        <button
          type="button"
          disabled={blocked}
          onClick={() => fileInput.current?.click()}
        >
          Chèn ảnh
        </button>
        <button
          type="button"
          disabled={blocked}
          onClick={() =>
            editor?.chain().focus().unsetAllMarks().clearNodes().run()
          }
        >
          Bỏ định dạng
        </button>
        <button
          type="button"
          disabled={blocked}
          onClick={() => editor?.chain().focus().undo().run()}
        >
          Hoàn tác
        </button>
        <button
          type="button"
          disabled={blocked}
          onClick={() => editor?.chain().focus().redo().run()}
        >
          Làm lại
        </button>
      </div>
      <input
        ref={fileInput}
        type="file"
        accept="image/jpeg,image/png"
        hidden
        disabled={blocked}
        onChange={(e) => {
          const file = e.target.files?.[0];
          if (file) void uploadImage(file);
          e.target.value = "";
        }}
      />
      <EditorContent editor={editor} />
      {!editor && <p role="status">Đang mở trình soạn thảo…</p>}
      <input type="hidden" name="description" value={html} />
      <input type="hidden" name="descriptionFormat" value="html" />
      <small>
        {html.length.toLocaleString("vi-VN")} / 20.000 ký tự HTML · Enter: đoạn
        mới · Shift+Enter: xuống dòng
      </small>
      {uploading && <p role="status">Đang tải ảnh…</p>}
      {html.length > 20000 && (
        <p className="error" role="alert">
          Mô tả vượt giới hạn. Vui lòng rút gọn trước khi lưu.
        </p>
      )}
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
    </div>
  );
}
