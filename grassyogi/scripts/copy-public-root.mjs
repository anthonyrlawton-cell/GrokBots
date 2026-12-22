import { copyFileSync, cpSync, existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";

const root = new URL("..", import.meta.url).pathname;
const dist = join(root, "dist");
mkdirSync(join(dist, "icons"), { recursive: true });
if (existsSync(join(root, "public", "manifest.webmanifest"))) {
  copyFileSync(join(root, "public", "manifest.webmanifest"), join(dist, "manifest.webmanifest"));
}
if (existsSync(join(root, "icons"))) {
  cpSync(join(root, "icons"), join(dist, "icons"), { recursive: true });
}
if (existsSync(join(root, "branding"))) {
  mkdirSync(join(dist, "branding"), { recursive: true });
  cpSync(join(root, "branding"), join(dist, "branding"), { recursive: true });
}
const indexPath = join(dist, "index.html");
if (existsSync(indexPath)) {
  const html = readFileSync(indexPath, "utf8").replaceAll(" crossorigin", "");
  writeFileSync(indexPath, html);
}
console.log("Copied manifest, icons, and branding into dist");
