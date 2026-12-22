import { cpSync, mkdirSync, rmSync, existsSync } from "node:fs";
import { join } from "node:path";

const root = new URL("..", import.meta.url).pathname;
const dist = join(root, "dist");
const dest = join(root, "android", "app", "src", "main", "assets", "www");
if (!existsSync(dist)) {
  throw new Error("dist/ missing — run npm run build first");
}
rmSync(dest, { recursive: true, force: true });
mkdirSync(dest, { recursive: true });
cpSync(dist, dest, { recursive: true });
console.log("Copied offline web build into Android assets");
