# Skill của dự án Mộc

Codex đọc các skill của dự án từ [`.agents/skills/`](skills/). Gõ `$` và tên skill trong Codex để gọi.
Khi làm giao diện storefront, áp dụng [hướng dẫn của Mộc](../SKILL.md).

| Nguồn | Phiên bản | Nội dung |
| --- | --- | --- |
| [`Leonxlnx/taste-skill`](https://github.com/Leonxlnx/taste-skill) | [`952435f63ace`](https://github.com/Leonxlnx/taste-skill/tree/952435f63acece7d2fcb4b4d3c1786c1c43603e0) | [`design-taste-frontend`](skills/design-taste-frontend/SKILL.md) và tài nguyên đi kèm |
| [`VoltAgent/awesome-design-md`](https://github.com/VoltAgent/awesome-design-md) | [`dd50aa800805`](https://github.com/VoltAgent/awesome-design-md/tree/dd50aa80080529ed23ef8e5a908e3fbd298ce625) | 134 mẫu [`DESIGN.md`](../docs/design-references/awesome-design-md/design-md/) để tham khảo |
| [`google-labs-code/stitch-skills`](https://github.com/google-labs-code/stitch-skills) | [`15545974e710`](https://github.com/google-labs-code/stitch-skills/tree/15545974e710467808243266def9f8e6184a3678) | 16 skill Stitch |
| [`Graphify-Labs/graphify`](https://github.com/Graphify-Labs/graphify) | [`32836e2b92d7`](https://github.com/Graphify-Labs/graphify/tree/32836e2b92d7e5e65f709f6d920e4c13af5e59f6) | [`graphify`](skills/graphify/SKILL.md) dành cho Codex |
| [`mattpocock/skills`](https://github.com/mattpocock/skills) | [`72188b29f453`](https://github.com/mattpocock/skills/tree/72188b29f453b07d5759c56e303e1542cb1cea92) | [`grill-me`](skills/grill-me/SKILL.md) |
| [`emilkowalski/skills`](https://github.com/emilkowalski/skills) | [`f2a50de0df80`](https://github.com/emilkowalski/skills/tree/f2a50de0df80919bea4a498af1c7d2b38bce5ebf) | 21 skill |

Bản $grill-me gộp hướng dẫn từ skill grilling để gọi trực tiếp trong Codex.
Các tên có tiền tố `stitch::` dùng `stitch-` để phù hợp với định dạng tên Agent Skills. Ví dụ, gọi `$stitch-code-to-design`.

Các thao tác Stitch gọi dịch vụ Google cần [Stitch MCP và `STITCH_API_KEY`](https://github.com/google-labs-code/stitch-skills).
Để gọi CLI Graphify qua `uv` khi cần, dùng `uvx --from graphifyy==0.9.126 graphify --help`.
Giấy phép đi kèm nằm trong [`skill-licenses/`](skill-licenses/) và [thư mục mẫu thiết kế](../docs/design-references/awesome-design-md/).
