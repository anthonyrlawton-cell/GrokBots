(function () {
  const canvas = document.getElementById("game");
  const ctx = canvas.getContext("2d");
  const pauseBtn = document.getElementById("pauseBtn");
  const startBtn = document.getElementById("startBtn");
  const menuBtns = document.getElementById("menuBtns");
  const resultBtns = document.getElementById("resultBtns");
  const game = createGame();
  AudioSys.init();
  game.muted = AudioSys.muted;
  game.touchMode = detectTouch();

  let last = performance.now();

  function detectTouch() {
    return window.matchMedia && window.matchMedia("(pointer: coarse)").matches;
  }

  function resize() {
    const scale = Math.min(window.innerWidth / CONST.CANVAS_W, window.innerHeight / CONST.CANVAS_H);
    canvas.style.width = Math.floor(CONST.CANVAS_W * scale) + "px";
    canvas.style.height = Math.floor(CONST.CANVAS_H * scale) + "px";
    const rect = canvas.getBoundingClientRect();
    const stage = document.getElementById("stage").getBoundingClientRect();
    function place(el, cx, cy, w, h) {
      el.style.left = rect.left - stage.left + (cx / CONST.CANVAS_W) * rect.width - w / 2 + "px";
      el.style.top = rect.top - stage.top + (cy / CONST.CANVAS_H) * rect.height - h / 2 + "px";
    }
    pauseBtn.style.left = rect.right - stage.left - 52 + "px";
    pauseBtn.style.top = rect.top - stage.top + 56 + "px";
    place(startBtn, CONST.CANVAS_W / 2, 408, 180, 56);
    const menu = pauseButtons();
    const menuEls = menuBtns.querySelectorAll("button");
    for (let i = 0; i < menuEls.length; i++) {
      place(menuEls[i], menu[i].x + menu[i].w / 2, menu[i].y + menu[i].h / 2, 160, 48);
    }
    const results = resultButtons();
    const resultEls = resultBtns.querySelectorAll("button");
    for (let i = 0; i < resultEls.length; i++) {
      place(resultEls[i], results[i].x + results[i].w / 2, results[i].y + results[i].h / 2, 160, 48);
    }
  }

  function canvasPoint(ev) {
    const rect = canvas.getBoundingClientRect();
    const src = ev.touches && ev.touches[0] ? ev.touches[0] : ev.changedTouches && ev.changedTouches[0] ? ev.changedTouches[0] : ev;
    return {
      x: ((src.clientX - rect.left) / rect.width) * CONST.CANVAS_W,
      y: ((src.clientY - rect.top) / rect.height) * CONST.CANVAS_H,
    };
  }

  function setPaused(paused) {
    if (game.screen !== "shift") return;
    game.paused = paused;
    if (paused) AudioSys.stopScrape();
  }

  function goTitle() {
    game.screen = "title";
    game.paused = false;
    game.lot = null;
    AudioSys.stopScrape();
  }

  function onPointerDown(ev) {
    ev.preventDefault();
    AudioSys.ensure();
    const p = canvasPoint(ev);
    if (ev.pointerType === "touch") game.touchMode = true;

    if (game.screen === "title") {
      if (hitRect(p, titleStartRect())) startShift(game);
      return;
    }

    if (game.screen === "results") {
      if (game.tally > 0) return;
      const buttons = resultButtons();
      for (let i = 0; i < buttons.length; i++) {
        if (hitRect(p, buttons[i])) {
          if (buttons[i].id === "retry") startShift(game);
          if (buttons[i].id === "title") goTitle();
        }
      }
      return;
    }

    if (game.screen === "shift") {
      if (game.paused) {
        const buttons = pauseButtons();
        for (let i = 0; i < buttons.length; i++) {
          if (hitRect(p, buttons[i])) {
            if (buttons[i].id === "resume") setPaused(false);
            if (buttons[i].id === "retry") startShift(game);
            if (buttons[i].id === "title") goTitle();
            if (buttons[i].id === "mute") {
              game.muted = AudioSys.toggleMute();
            }
          }
        }
        return;
      }
      if (hitRect(p, pauseButtonRect())) {
        setPaused(true);
        return;
      }
      if (p.x < CONST.CANVAS_W / 2 && game.countdown <= 0) {
        game.stick = { active: true, ox: p.x, oy: p.y, x: p.x, y: p.y, id: ev.pointerId };
      }
    }
  }

  function onPointerMove(ev) {
    if (!game.stick || !game.stick.active) return;
    if (ev.pointerId !== game.stick.id) return;
    const p = canvasPoint(ev);
    game.stick.x = p.x;
    game.stick.y = p.y;
  }

  function onPointerUp(ev) {
    if (game.stick && (ev.pointerId === game.stick.id || ev.pointerId == null)) {
      game.stick.active = false;
      game.stick = null;
    }
  }

  function onKey(ev, down) {
    const k = ev.key;
    if (["ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight", " ", "Spacebar"].indexOf(k) >= 0) ev.preventDefault();

    if (down && (k === "m" || k === "M")) {
      game.muted = AudioSys.toggleMute();
      return;
    }

    if (game.screen === "title" && down && (k === "Enter" || k === " ")) {
      startShift(game);
      return;
    }
    if (game.screen === "results" && down && (k === "Enter" || k === " ")) {
      if (game.tally <= 0) startShift(game);
      return;
    }

    if (game.screen === "shift" && down && (k === "p" || k === "P" || k === "Escape")) {
      setPaused(!game.paused);
      return;
    }

    const map = {
      w: "forward",
      W: "forward",
      ArrowUp: "forward",
      s: "reverse",
      S: "reverse",
      ArrowDown: "reverse",
      a: "left",
      A: "left",
      ArrowLeft: "left",
      d: "right",
      D: "right",
      ArrowRight: "right",
    };
    if (map[k]) game.keys[map[k]] = down;
  }

  window.addEventListener("resize", resize);
  window.addEventListener("orientationchange", resize);
  canvas.addEventListener("pointerdown", onPointerDown);
  window.addEventListener("pointermove", onPointerMove);
  window.addEventListener("pointerup", onPointerUp);
  window.addEventListener("pointercancel", onPointerUp);
  window.addEventListener("keydown", function (ev) {
    onKey(ev, true);
  });
  window.addEventListener("keyup", function (ev) {
    onKey(ev, false);
  });
  document.addEventListener("visibilitychange", function () {
    if (document.hidden && game.screen === "shift" && game.countdown <= 0) setPaused(true);
  });

  function frame(now) {
    let dt = (now - last) / 1000;
    last = now;
    if (dt > 0.05) dt = 0.05;
    if (dt < 0) dt = 0;
    updateGame(game, dt);
    drawGame(ctx, game, now);
    const showPause = game.screen === "shift" && !game.paused;
    pauseBtn.style.display = showPause ? "block" : "none";
    startBtn.style.display = game.screen === "title" ? "block" : "none";
    menuBtns.style.display = game.screen === "shift" && game.paused ? "block" : "none";
    resultBtns.style.display = game.screen === "results" && game.tally <= 0 ? "flex" : "none";
    const muteBtn = menuBtns.querySelector('[data-act="mute"]');
    if (muteBtn) muteBtn.textContent = game.muted ? "Unmute" : "Mute";
    requestAnimationFrame(frame);
  }

  pauseBtn.addEventListener("pointerdown", function (ev) {
    ev.preventDefault();
    ev.stopPropagation();
    if (game.screen === "shift" && !game.paused) setPaused(true);
  });
  startBtn.addEventListener("pointerdown", function (ev) {
    ev.preventDefault();
    ev.stopPropagation();
    AudioSys.ensure();
    if (game.screen === "title") startShift(game);
  });
  menuBtns.addEventListener("pointerdown", function (ev) {
    const act = ev.target && ev.target.getAttribute("data-act");
    if (!act) return;
    ev.preventDefault();
    ev.stopPropagation();
    if (act === "resume") setPaused(false);
    if (act === "retry") startShift(game);
    if (act === "title") goTitle();
    if (act === "mute") game.muted = AudioSys.toggleMute();
  });
  resultBtns.addEventListener("pointerdown", function (ev) {
    const act = ev.target && ev.target.getAttribute("data-act");
    if (!act) return;
    ev.preventDefault();
    ev.stopPropagation();
    if (act === "retry") startShift(game);
    if (act === "title") goTitle();
  });

  window.SMR = {
    snapshot: function () {
      return snapshot(game);
    },
    depths: function () {
      return game.lot ? game.lot.depth.map(function (row) { return row.slice(); }) : null;
    },
    tiles: function () {
      return game.lot ? game.lot.tiles : null;
    },
    setDepth: function (c, r, d) {
      if (game.lot) game.lot.depth[r][c] = d;
    },
    advance: function (seconds) {
      const step = 1 / 60;
      let left = seconds;
      while (left > 0) {
        const dt = left > step ? step : left;
        updateGame(game, dt);
        left -= dt;
      }
      drawGame(ctx, game, performance.now());
    },
    start: function () {
      startShift(game);
    },
    game: game,
  };

  resize();
  requestAnimationFrame(frame);
})();
