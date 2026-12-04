import { cp, mkdir, rm, writeFile } from "node:fs/promises";
import path from "node:path";

const root = process.cwd();
const source = path.join(root, "src", "main", "resources", "public");
const output = path.join(root, "dist");
const apiBaseUrl = (process.env.RENDER_BACKEND_URL || "").trim().replace(/\/+$/, "");

if (apiBaseUrl && !/^https?:\/\//i.test(apiBaseUrl)) {
  throw new Error("RENDER_BACKEND_URL must start with http:// or https://");
}

await rm(output, { recursive: true, force: true });
await mkdir(output, { recursive: true });
await cp(source, output, { recursive: true });

const escapedApiBaseUrl = JSON.stringify(apiBaseUrl).replace(/</g, "\\u003c");
await writeFile(
  path.join(output, "config.js"),
  `window.PATENTPULSE_CONFIG = { apiBaseUrl: ${escapedApiBaseUrl} };\n`,
  "utf8"
);
