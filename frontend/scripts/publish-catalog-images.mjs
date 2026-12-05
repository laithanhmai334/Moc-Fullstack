import { createHash } from "node:crypto";
import { readdir, readFile } from "node:fs/promises";
import { setTimeout as delay } from "node:timers/promises";

const root = new URL("../public/images/products/", import.meta.url);
const config = /^cloudinary:\/\/([0-9]+):([A-Za-z0-9_-]+)@([a-z0-9_-]+)$/.exec(process.env.CLOUDINARY_URL?.trim() ?? "");
const release = process.env.CATALOG_IMAGE_RELEASE || "r1";
const assetName = /^(?:DEMO-COS-[0-9A-F]{16}|MOC-[A-Z]{2}-[0-9]{3})(?:-(?:detail|studio))?\.webp$/;

async function listAssets() {
  const cover = await readdir(root);
  const gallery = await readdir(new URL("gallery/", root));
  return [...cover, ...gallery.map(name => `gallery/${name}`)]
    .filter(path => assetName.test(path.split("/").at(-1)))
    .sort();
}

async function publish(path) {
  const [, key, secret, cloud] = config;
  const publicId = `moc/catalog/${release}/${path.slice(0, -5)}`;
  const bytes = await readFile(new URL(path, root));

  for (let attempt = 0; attempt < 3; attempt++) {
    const timestamp = Math.floor(Date.now() / 1000).toString();
    const signature = createHash("sha256")
      .update(`overwrite=false&public_id=${publicId}&timestamp=${timestamp}${secret}`)
      .digest("hex");
    const body = new FormData();
    body.set("file", new Blob([bytes], { type: "image/webp" }), path.split("/").at(-1));
    body.set("api_key", key);
    body.set("overwrite", "false");
    body.set("public_id", publicId);
    body.set("timestamp", timestamp);
    body.set("signature", signature);
    const response = await fetch(`https://api.cloudinary.com/v1_1/${cloud}/image/upload`, {
      method: "POST", body, redirect: "error", signal: AbortSignal.timeout(25000),
    });
    if (response.ok) {
      const result = await response.json();
      if (result.public_id !== publicId || result.format !== "webp") throw new Error(`Unexpected upload response for ${path}`);
      return;
    }
    await response.body?.cancel();
    if ((response.status !== 429 && response.status < 500) || attempt === 2) {
      throw new Error(`Upload failed for ${path} (HTTP ${response.status})`);
    }
    const retryAfter = Number(response.headers.get("retry-after") || 0);
    await delay(Math.max((attempt + 1) * 1000, Math.min(15000, retryAfter * 1000 || 0)));
  }
}

async function verify(path) {
  const cloud = config[3];
  const response = await fetch(`https://res.cloudinary.com/${cloud}/image/upload/v1/moc/catalog/${release}/${path}`, {
    method: "HEAD", redirect: "error", signal: AbortSignal.timeout(10000),
  });
  if (!response.ok || !response.headers.get("content-type")?.startsWith("image/webp")) {
    throw new Error(`CDN verification failed for ${path} (HTTP ${response.status})`);
  }
}

async function main() {
  if (!config) throw new Error("Set CLOUDINARY_URL in the server environment or an ignored .env file.");
  if (!/^r[0-9]+$/.test(release)) throw new Error("CATALOG_IMAGE_RELEASE must use a value such as r1.");
  const paths = await listAssets();
  if (!paths.length) throw new Error("No catalog images found.");

  for (let offset = 0; offset < paths.length; offset += 5) {
    await Promise.all(paths.slice(offset, offset + 5).map(publish));
  }
  console.log(`Cloudinary accepted ${paths.length} catalog images in release ${release}.`);
  for (let offset = 0; offset < paths.length; offset += 8) {
    await Promise.all(paths.slice(offset, offset + 8).map(verify));
  }
  console.log(`CDN verified ${paths.length} images. CATALOG_IMAGE_CLOUD=${config[3]}`);
}

main().catch(error => {
  console.error(`Catalog publish failed: ${error.message}`);
  process.exitCode = 1;
});
