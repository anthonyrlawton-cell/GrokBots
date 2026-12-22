import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import {
  SPLASH_FALLBACK_MS,
  isNativeShell,
  shouldHoldSplash,
  shouldRegisterServiceWorker,
  splashFallbackMs,
} from "../src/splash";

const root = resolve(__dirname, "..");

describe("splash and Android WebView boot helpers", () => {
  it("keeps a brief guaranteed splash fallback", () => {
    expect(SPLASH_FALLBACK_MS).toBeGreaterThan(0);
    expect(SPLASH_FALLBACK_MS).toBeLessThanOrEqual(2000);
    expect(splashFallbackMs("")).toBe(SPLASH_FALLBACK_MS);
    expect(splashFallbackMs("?splash=hold")).toBeGreaterThan(SPLASH_FALLBACK_MS);
  });

  it("detects the Android WebView shell from host, UA, or query", () => {
    expect(isNativeShell({ hostname: "appassets.androidplatform.net" })).toBe(true);
    expect(isNativeShell({ userAgent: "Mozilla/5.0 GrassYogiNative/1.0" })).toBe(true);
    expect(isNativeShell({ search: "?native=1" })).toBe(true);
    expect(isNativeShell({ hostname: "127.0.0.1", search: "", userAgent: "Chrome" })).toBe(false);
  });

  it("holds the web splash only when splash=hold is requested", () => {
    expect(shouldHoldSplash("?splash=hold")).toBe(true);
    expect(shouldHoldSplash("")).toBe(false);
    expect(shouldHoldSplash("?native=1")).toBe(false);
  });

  it("skips service worker registration when the API is missing, on file://, or in the APK WebView", () => {
    expect(shouldRegisterServiceWorker({ hasServiceWorker: false, protocol: "https:" })).toBe(false);
    expect(shouldRegisterServiceWorker({ hasServiceWorker: true, protocol: "file:" })).toBe(false);
    expect(
      shouldRegisterServiceWorker({
        hasServiceWorker: true,
        protocol: "https:",
        hostname: "appassets.androidplatform.net",
      }),
    ).toBe(false);
    expect(
      shouldRegisterServiceWorker({
        hasServiceWorker: true,
        protocol: "https:",
        hostname: "127.0.0.1",
        userAgent: "Chrome",
      }),
    ).toBe(true);
  });
});

describe("built dist and Android integration", () => {
  it("production index keeps a classic splash fallback and a module bundle", () => {
    const html = readFileSync(resolve(root, "dist/index.html"), "utf8");
    expect(html).toContain('id="splash"');
    expect(html).toContain("setTimeout(dismiss, hold ? 3000 : 1500)");
    expect(html).toContain('data-native-shell');
    expect(html).toMatch(/<script type="module"[^>]*src="\.\/assets\/index-[^"]+\.js"><\/script>/);
    expect(html).not.toContain("file:///android_asset");
  });

  it("Android wrapper loads local assets through WebViewAssetLoader instead of file://", () => {
    const activity = readFileSync(
      resolve(root, "android/app/src/main/java/com/grassyogi/app/MainActivity.java"),
      "utf8",
    );
    const gradle = readFileSync(resolve(root, "android/app/build.gradle"), "utf8");
    expect(activity).toContain("WebViewAssetLoader");
    expect(activity).toContain("https://appassets.androidplatform.net/assets/www/index.html");
    expect(activity).toContain("appassets.androidplatform.net");
    expect(activity).toContain("shouldInterceptRequest");
    expect(activity).toContain("SPLASH_FALLBACK_MS");
    expect(activity).toContain("setOnClickListener");
    expect(activity).toContain("GrassYogiNative");
    expect(activity).not.toContain("file:///android_asset/www/index.html");
    expect(gradle).toContain("androidx.webkit:webkit");
  });

  it("offline interceptor maps web asset MIME types used by the Vite build", () => {
    const activity = readFileSync(
      resolve(root, "android/app/src/main/java/com/grassyogi/app/MainActivity.java"),
      "utf8",
    );
    expect(activity).toContain('return "text/javascript"');
    expect(activity).toContain('return "text/css"');
    expect(activity).toContain('return "text/html"');
    expect(activity).toContain("return notFound()");
  });
});
