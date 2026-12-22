/** Brief splash fallback so launch can never hang if a callback is missed. */
export const SPLASH_FALLBACK_MS = 1500;

export interface NativeShellHints {
  hostname?: string;
  search?: string;
  userAgent?: string;
}

export function isNativeShell(hints: NativeShellHints = currentHints()): boolean {
  const hostname = hints.hostname ?? "";
  const search = hints.search ?? "";
  const userAgent = hints.userAgent ?? "";
  if (hostname === "appassets.androidplatform.net") return true;
  if (/GrassYogiNative/i.test(userAgent)) return true;
  try {
    return new URLSearchParams(search.startsWith("?") ? search.slice(1) : search).get("native") === "1";
  } catch {
    return /(?:^|[?&])native=1(?:&|$)/.test(search);
  }
}

export function shouldHoldSplash(search = currentHints().search ?? ""): boolean {
  try {
    return new URLSearchParams(search.startsWith("?") ? search.slice(1) : search).get("splash") === "hold";
  } catch {
    return /(?:^|[?&])splash=hold(?:&|$)/.test(search);
  }
}

export function shouldRegisterServiceWorker(hints: NativeShellHints & { protocol?: string; hasServiceWorker?: boolean } = {}): boolean {
  const protocol = hints.protocol ?? (typeof location !== "undefined" ? location.protocol : "");
  const hasServiceWorker =
    hints.hasServiceWorker ??
    (typeof navigator !== "undefined" && "serviceWorker" in navigator && !!navigator.serviceWorker);
  if (!hasServiceWorker) return false;
  if (protocol === "file:") return false;
  if (isNativeShell(hints.hostname || hints.search || hints.userAgent ? hints : currentHints())) return false;
  return true;
}

export function dismissSplash(doc: Document | undefined = typeof document !== "undefined" ? document : undefined): void {
  doc?.getElementById("splash")?.remove();
}

export function bindSplashControls(doc: Document | undefined = typeof document !== "undefined" ? document : undefined): void {
  const splash = doc?.getElementById("splash");
  if (!splash) return;
  splash.addEventListener("click", () => dismissSplash(doc));
  splash.addEventListener("keydown", (event) => {
    if (event.key === "Enter" || event.key === " ") {
      event.preventDefault();
      dismissSplash(doc);
    }
  });
}

export function splashFallbackMs(search = currentHints().search ?? ""): number {
  return shouldHoldSplash(search) ? 3000 : SPLASH_FALLBACK_MS;
}

export function scheduleSplashFallback(
  timeoutMs = splashFallbackMs(),
  schedule: (fn: () => void, ms: number) => unknown = (fn, ms) => setTimeout(fn, ms),
): void {
  schedule(() => dismissSplash(), timeoutMs);
}

export function notifyNativeReady(): void {
  try {
    const bridge = (globalThis as { GrassYogiAndroid?: { onAppReady?: () => void } }).GrassYogiAndroid;
    bridge?.onAppReady?.();
  } catch {
    /* Native bridge is absent in the browser PWA. */
  }
}

export function registerServiceWorkerSafely(): void {
  try {
    if (isNativeShell()) {
      unregisterNativeServiceWorkers();
      return;
    }
    if (!shouldRegisterServiceWorker()) return;
    const register = () => {
      try {
        navigator.serviceWorker.register("./sw.js").catch(() => {
          /* bundled assets still run if registration is unavailable */
        });
      } catch {
        /* Some WebViews expose serviceWorker but throw on register. */
      }
    };
    if (document.readyState === "complete") register();
    else window.addEventListener("load", register);
  } catch {
    /* Missing or blocked service workers must not stop boot. */
  }
}

function unregisterNativeServiceWorkers(): void {
  try {
    if (!("serviceWorker" in navigator) || !navigator.serviceWorker?.getRegistrations) return;
    navigator.serviceWorker
      .getRegistrations()
      .then((regs) => {
        for (const reg of regs) reg.unregister();
      })
      .catch(() => {
        /* ignore */
      });
  } catch {
    /* ignore */
  }
}

function currentHints(): NativeShellHints {
  if (typeof location === "undefined") return {};
  return {
    hostname: location.hostname,
    search: location.search,
    userAgent: typeof navigator !== "undefined" ? navigator.userAgent : "",
  };
}
