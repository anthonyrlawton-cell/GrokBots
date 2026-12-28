import { expect, test } from "@playwright/test";

test.describe("GrassYogi phone UI", () => {
  test.use({ viewport: { width: 360, height: 800 } });

  test("AC-23 home shows identity, search, 6 modules, and field checks", async ({ page }) => {
    await page.goto("/");
    await expect(page.getByRole("heading", { name: "GrassYogi" })).toBeVisible();
    await expect(page.getByText("Know thy turf.")).toBeVisible();
    await expect(page.getByPlaceholder(/Search diseases/i)).toBeVisible();
    for (const name of ["Diagnose", "Diseases", "Insects", "Stress", "Weeds & Turf", "Calibration"]) {
      await expect(page.getByRole("link", { name: new RegExp(name) })).toBeVisible();
    }
    await expect(page.getByText("COMMON FIELD CHECKS")).toBeVisible();
    await expect(page.getByRole("link", { name: /Tug Test/i })).toBeVisible();
  });

  async function assertPhoneLayout(page: import("@playwright/test").Page) {
    const report = await page.evaluate(() => {
      const vw = window.innerWidth;
      const overflow = document.documentElement.scrollWidth - vw;
      const cards = [...document.querySelectorAll(".card")].map((card) => {
        const rect = card.getBoundingClientRect();
        return {
          overflow: card.scrollWidth - card.clientWidth,
          right: rect.right,
          left: rect.left,
        };
      });
      const nodes = [...document.querySelectorAll("a, button, input, select, textarea, [role='button']")];
      const tooSmall = nodes
        .map((el) => {
          const r = el.getBoundingClientRect();
          return { text: (el.textContent || el.getAttribute("aria-label") || "").trim().slice(0, 60), w: r.width, h: r.height };
        })
        .filter((x) => x.w > 0 && x.h > 0 && (x.w < 48 || x.h < 48));
      return { overflow, cards, tooSmall, vw };
    });
    expect(report.overflow).toBeLessThanOrEqual(0);
    expect(report.tooSmall).toEqual([]);
    for (const card of report.cards) {
      expect(card.overflow).toBeLessThanOrEqual(0);
      expect(card.left).toBeGreaterThanOrEqual(0);
      expect(card.right).toBeLessThanOrEqual(report.vw);
    }
  }

  test("AC-25 zero horizontal overflow and 48px touch targets at 360x800", async ({ page }) => {
    await page.goto("/");
    await assertPhoneLayout(page);
  });

  test("AC-25 layout and touch targets on calibration, entry, and about", async ({ page }) => {
    for (const path of ["/#/calibration/liquid", "/#/entry/DIS-01", "/#/about"]) {
      await page.goto(path);
      await assertPhoneLayout(page);
    }
  });

  test("AC-09 calibration live inputs start blank", async ({ page }) => {
    await page.goto("/#/calibration/liquid");
    await expect(page.locator("#usable-tank")).toHaveValue("");
    await expect(page.locator("#cal-rate")).toHaveValue("");
    await expect(page.locator("#job-area")).toHaveValue("");
    await expect(page.getByText("Finished Spray Volume ≠ Pesticide Dosage", { exact: true })).toBeVisible();
    await expect(page.getByText(/calibrated spray circuit only/)).toBeVisible();
  });

  test("AC-10/13-16 practice example and verbatim benchmarks", async ({ page }) => {
    await page.goto("/#/calibration/liquid");
    await page.getByRole("button", { name: "Load Practice Example" }).click();
    await expect(page.getByText(/PRACTICE EXAMPLE LOADED/)).toBeVisible();
    await expect(page.getByText("42 usable gal at 0.33 gal/1,000 sq ft ≈ 127,273 sq ft per tank")).toBeVisible();
    await page.getByRole("button", { name: "Clear to Blank" }).click();
    await expect(page.locator("#usable-tank")).toHaveValue("");

    await page.locator("#cal-rate").fill("0.33");
    await page.locator("#job-area").fill("30000");
    await expect(page.getByText("30,000 sq ft at 0.33 gal/1,000 sq ft = 9.9 gal finished spray volume")).toBeVisible();

    await page.locator("#usable-tank").fill("30");
    await page.locator("#job-area").fill("");
    await expect(page.getByText("30 usable gal at 0.33 gal/1,000 sq ft ≈ 90,909 sq ft per tank")).toBeVisible();

    await page.locator("#job-area").fill("100000");
    await expect(
      page.getByText("100,000 sq ft at 0.33 gal/1,000 sq ft = 33 gal, exceeding a 30-gal tank by 3 gal"),
    ).toBeVisible();
    await expect(page.getByText(/2 fills needed/)).toBeVisible();
  });

  test("AC-19 invalid calibration input hides outputs", async ({ page }) => {
    await page.goto("/#/calibration/liquid");
    await page.locator("#usable-tank").fill("42");
    await page.locator("#cal-rate").fill("0.33");
    await expect(page.getByText("127,273 sq ft per tank", { exact: true })).toBeVisible();
    await page.locator("#usable-tank").fill("-5");
    await expect(page.getByText("Enter a value greater than 0")).toBeVisible();
    await expect(page.getByText("127,273 sq ft per tank", { exact: true })).toHaveCount(0);
  });

  test("AC-01/02/05 diagnose results show bands, disclaimer, multi-stressor, no percents", async ({ page }) => {
    await page.goto("/#/diagnose");
    await page.getByRole("button", { name: "Irregular browning" }).click();
    await page.getByRole("button", { name: "Wilting / footprinting" }).click();
    await page.getByRole("button", { name: "2/8" }).click();
    await page.getByRole("button", { name: "Sunny dry slopes" }).click();
    await page.getByRole("button", { name: "3/8" }).click();
    await page.getByRole("button", { name: "Kentucky bluegrass" }).click();
    await page.getByRole("button", { name: "4/8" }).click();
    await page.getByRole("button", { name: "Summer heat" }).click();
    await page.getByRole("button", { name: "5/8" }).click();
    await page.getByRole("button", { name: "Prolonged drought / heat" }).click();
    await page.getByRole("button", { name: "6/8" }).click();
    await page.getByRole("button", { name: "Bone dry / hydrophobic" }).click();
    await page.getByRole("button", { name: "8/8" }).click();
    await page.getByRole("button", { name: "Soap flush: chinch bugs" }).click();
    await page.getByRole("button", { name: "View Screening Results" }).first().click();
    await expect(page.getByText(/Field screening only/)).toBeVisible();
    await expect(page.getByText("Hairy Chinch Bug")).toBeVisible();
    await expect(page.getByText("Drought Stress")).toBeVisible();
    await expect(page.getByText("High Plausibility").first()).toBeVisible();
    await expect(page.getByText(/Multiple Simultaneous Stressors Possible/)).toBeVisible();
    const text = await page.locator("body").innerText();
    expect(text).not.toMatch(/\d+\s*%/);
  });

  test("AC-03 insufficient evidence UI", async ({ page }) => {
    await page.goto("/#/diagnose");
    await page.getByRole("button", { name: "Irregular browning" }).click();
    await page.getByRole("button", { name: "View Screening Results" }).first().click();
    await expect(page.getByText("Insufficient Evidence", { exact: true })).toBeVisible();
    await expect(page.getByText(/Tug Test/)).toBeVisible();
  });

  test("AC-22 theme persists and corrupt profiles do not crash", async ({ page }) => {
    await page.goto("/");
    await page.getByRole("button", { name: "DARK" }).click();
    await expect(page.locator("html")).toHaveAttribute("data-theme", "dark");
    await page.reload();
    await expect(page.locator("html")).toHaveAttribute("data-theme", "dark");
    await page.evaluate(() => localStorage.setItem("grassyogi_profiles_v1", "{bad json"));
    await page.goto("/#/calibration/rigs");
    await expect(page.getByText(/Saved profiles were reset|No rigs saved yet/i).first()).toBeVisible();
  });

  test("AC-24 search hourglass and smoke ring", async ({ page }) => {
    await page.goto("/#/search");
    await page.locator("#global-search").fill("hourglass");
    await expect(page.getByRole("link", { name: /Dollar Spot/ })).toBeVisible();
    await page.locator("#global-search").fill("smoke ring");
    await expect(page.getByRole("link", { name: /Brown Patch/ })).toBeVisible();
  });

  test("AC-28 diagram badge on a disease entry", async ({ page }) => {
    await page.goto("/#/entry/DIS-01");
    await expect(page.locator(".badge.diagram")).toHaveText("Diagram (not a photo)");
    await expect(page.locator("svg.diagram-svg")).toBeVisible();
  });

  test("AC-20 offline reload still serves the shell", async ({ page, context }) => {
    await page.goto("/");
    await page.evaluate(async () => {
      const start = Date.now();
      while (Date.now() - start < 10000) {
        const reg = await navigator.serviceWorker.getRegistration();
        if (reg?.active) return;
        await new Promise((resolve) => setTimeout(resolve, 100));
      }
      throw new Error("Service worker did not become active");
    });
    await context.setOffline(true);
    await page.reload();
    const splash = page.locator("#splash");
    if (await splash.count()) await splash.click();
    await expect(page.getByRole("heading", { name: "GrassYogi" })).toBeVisible();
    await page.goto("/#/calibration/liquid");
    await expect(page.locator("#usable-tank")).toBeVisible();
    await context.setOffline(false);
  });

  test("splash shows clean art with wordmark and tagline, then dismisses", async ({ page }) => {
    await page.goto("/?splash=hold");
    await expect(page.locator("#splash")).toBeVisible();
    await expect(page.locator("#splash .splash-wordmark")).toHaveText("GrassYogi");
    await expect(page.locator("#splash .splash-tagline")).toHaveText("Know thy turf.");
    await expect(page.locator("#splash img")).toHaveAttribute("src", /splash-grasshopper-yogi/);
    await page.locator("#splash").click();
    await expect(page.locator("#splash")).toHaveCount(0);
    await expect(page.getByRole("heading", { name: "GrassYogi" })).toBeVisible();
  });

  test("splash auto-dismisses into Home without a tap", async ({ page }) => {
    await page.goto("/");
    await expect(page.locator("#splash")).toHaveCount(0);
    await expect(page.getByRole("heading", { name: "GrassYogi" })).toBeVisible();
  });

  test("splash fallback timeout dismisses even if hold is requested", async ({ page }) => {
    await page.goto("/?splash=hold");
    await expect(page.locator("#splash")).toBeVisible();
    await expect(page.locator("#splash")).toHaveCount(0, { timeout: 5000 });
    await expect(page.getByRole("heading", { name: "GrassYogi" })).toBeVisible();
  });

  test("app boots when navigator.serviceWorker is missing", async ({ page }) => {
    await page.addInitScript(() => {
      Object.defineProperty(Navigator.prototype, "serviceWorker", {
        configurable: true,
        get() {
          return undefined;
        },
      });
    });
    await page.goto("/");
    await expect(page.getByRole("heading", { name: "GrassYogi" })).toBeVisible();
    await expect(page.getByPlaceholder(/Search diseases/i)).toBeVisible();
  });

  test("app boots when service worker registration throws", async ({ page }) => {
    await page.addInitScript(() => {
      const original = navigator.serviceWorker;
      if (!original) return;
      Object.defineProperty(navigator, "serviceWorker", {
        configurable: true,
        value: {
          register() {
            throw new Error("service worker blocked in WebView");
          },
          getRegistration: original.getRegistration?.bind(original),
          getRegistrations: original.getRegistrations?.bind(original),
        },
      });
    });
    await page.goto("/");
    await expect(page.getByRole("heading", { name: "GrassYogi" })).toBeVisible();
  });

  test("native Android shell suppresses the web splash to avoid double-splash flicker", async ({ page }) => {
    await page.goto("/?native=1");
    await expect(page.locator("html")).toHaveAttribute("data-native-shell", "1");
    await expect(page.locator("#splash")).toHaveCount(0);
    await expect(page.getByRole("heading", { name: "GrassYogi" })).toBeVisible();
  });
});

