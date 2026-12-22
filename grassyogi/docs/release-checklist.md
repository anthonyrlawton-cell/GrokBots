# GrassYogi Release Checklist

This checklist separates automated engineering checks, actual Android phone testing, and Anthony Lawton's mandatory turf-content review.

## 1. Automated tests

- [ ] `cd grassyogi && npm test` passes with zero failed or skipped tests
- [ ] Diagnostic traces AC-01 through AC-08
- [ ] Calibration math and invalid-input handling AC-09 through AC-19
- [ ] Atlas completeness, diagram labels, and citations AC-27 through AC-29
- [ ] Phone viewport, touch targets, theme persistence, corrupt storage, and offline reload
- [ ] Splash art is bundled, shows **GrassYogi** and **Know thy turf.**, and dismisses immediately on tap or when the app is ready
- [ ] `npm run build` produces a static `dist/` with service worker precache, including `branding/splash-grasshopper-yogi.png`

## 2. Actual Android phone testing

These checks require a physical Android phone. Automated tests and the debug APK build do not replace them.

- [ ] Install the PWA from Chrome (**Add to Home Screen**) and launch it in airplane mode
- [ ] Install `GrassYogi-debug.apk` and launch it with the device offline
- [ ] Confirm the launch splash shows the grasshopper artwork with **GrassYogi** and **Know thy turf.** in the upper dark-green area, then dismisses immediately
- [ ] Walk Home, Diagnose, all four atlases, Field Checks, Search, and Calibration with gloves or damp hands
- [ ] Confirm live calibration inputs start blank and practice examples load only on request
- [ ] Save a sprayer profile, force-stop the app, relaunch offline, and apply the profile
- [ ] Toggle Light/Dark and confirm the theme survives restart
- [ ] Confirm outdoor readability in bright sun and that no screen requires horizontal scrolling

## 3. Anthony's mandatory turf-content review

Engineering build and internal field testing can proceed, but commercial release is blocked until Anthony Lawton reviews and signs off:

- [ ] All 42 turf entries and lookalike notes
- [ ] Diagnostic scoring weights, bands, and lab-escalation rules
- [ ] IPM / nonchemical next steps
- [ ] Calibration examples and safety callouts
- [ ] Source citations and diagram labeling
- [ ] Splash / branding art approval

Until that review is complete, treat GrassYogi as a pre-commercial field-testing build.
