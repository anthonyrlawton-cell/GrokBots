import { mountApp } from "./ui/app";
import "./styles.css";

function dismissSplash(): void {
  document.getElementById("splash")?.remove();
}

const splash = document.getElementById("splash");
const holdSplash = new URLSearchParams(location.search).get("splash") === "hold";
splash?.addEventListener("click", dismissSplash);
splash?.addEventListener("keydown", (event) => {
  if (event.key === "Enter" || event.key === " ") {
    event.preventDefault();
    dismissSplash();
  }
});

mountApp(document.getElementById("app")!);

if (!holdSplash) {
  dismissSplash();
}

function registerServiceWorker(): void {
  if (!("serviceWorker" in navigator) || location.protocol === "file:") return;
  navigator.serviceWorker.register("./sw.js").catch(() => {
    /* bundled assets still run if registration is unavailable */
  });
}

if (document.readyState === "complete") registerServiceWorker();
else window.addEventListener("load", registerServiceWorker);
