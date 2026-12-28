import { mountApp } from "./ui/app";
import {
  bindSplashControls,
  dismissSplash,
  isNativeShell,
  notifyNativeReady,
  registerServiceWorkerSafely,
  scheduleSplashFallback,
  shouldHoldSplash,
} from "./splash";
import "./styles.css";

bindSplashControls();
scheduleSplashFallback();

try {
  const root = document.getElementById("app");
  if (root) mountApp(root);
} catch (error) {
  console.error("GrassYogi failed to mount", error);
}

if (isNativeShell() || !shouldHoldSplash()) {
  dismissSplash();
}

notifyNativeReady();
registerServiceWorkerSafely();
