const AudioSys = {
  ctx: null,
  muted: false,
  scrapeNode: null,
  scrapeGain: null,

  init: function () {
    this.muted = loadMute();
  },

  ensure: function () {
    if (this.ctx) return;
    const AC = window.AudioContext || window.webkitAudioContext;
    if (!AC) return;
    this.ctx = new AC();
  },

  setMuted: function (muted) {
    this.muted = muted;
    saveMute(muted);
    if (muted) this.stopScrape();
  },

  toggleMute: function () {
    this.setMuted(!this.muted);
    return this.muted;
  },

  beep: function (freq, dur, type, gain) {
    if (this.muted) return;
    this.ensure();
    if (!this.ctx) return;
    if (this.ctx.state === "suspended") this.ctx.resume();
    const t = this.ctx.currentTime;
    const osc = this.ctx.createOscillator();
    const g = this.ctx.createGain();
    osc.type = type || "square";
    osc.frequency.value = freq;
    g.gain.setValueAtTime(gain || 0.08, t);
    g.gain.exponentialRampToValueAtTime(0.001, t + dur);
    osc.connect(g);
    g.connect(this.ctx.destination);
    osc.start(t);
    osc.stop(t + dur);
  },

  horn: function () {
    this.beep(180, 0.35, "sawtooth", 0.1);
    this.beep(140, 0.45, "sawtooth", 0.08);
  },

  honk: function () {
    this.beep(220, 0.18, "square", 0.09);
    this.beep(165, 0.22, "square", 0.07);
  },

  fanfare: function () {
    this.beep(392, 0.15, "triangle", 0.1);
    const self = this;
    setTimeout(function () {
      self.beep(523, 0.15, "triangle", 0.1);
    }, 140);
    setTimeout(function () {
      self.beep(659, 0.28, "triangle", 0.1);
    }, 280);
  },

  buzzer: function () {
    this.beep(110, 0.5, "sawtooth", 0.1);
  },

  startScrape: function () {
    if (this.muted || this.scrapeNode) return;
    this.ensure();
    if (!this.ctx) return;
    if (this.ctx.state === "suspended") this.ctx.resume();
    const bufferSize = 2048;
    const node = this.ctx.createScriptProcessor(bufferSize, 1, 1);
    node.onaudioprocess = function (e) {
      const out = e.outputBuffer.getChannelData(0);
      for (let i = 0; i < bufferSize; i++) out[i] = (Math.random() * 2 - 1) * 0.25;
    };
    const g = this.ctx.createGain();
    g.gain.value = 0.04;
    const filter = this.ctx.createBiquadFilter();
    filter.type = "bandpass";
    filter.frequency.value = 1800;
    node.connect(filter);
    filter.connect(g);
    g.connect(this.ctx.destination);
    this.scrapeNode = node;
    this.scrapeGain = g;
  },

  stopScrape: function () {
    if (!this.scrapeNode) return;
    try {
      this.scrapeNode.disconnect();
      this.scrapeGain.disconnect();
    } catch (e) {}
    this.scrapeNode = null;
    this.scrapeGain = null;
  },
};

function loadMute() {
  try {
    const raw = localStorage.getItem(CONST.MUTE_KEY);
    if (raw === "1" || raw === "true") return true;
    if (raw === "0" || raw === "false") return false;
    if (raw) {
      const data = JSON.parse(raw);
      if (typeof data === "boolean") return data;
      if (data && typeof data.muted === "boolean") return data.muted;
    }
  } catch (e) {}
  return false;
}

function saveMute(muted) {
  try {
    localStorage.setItem(CONST.MUTE_KEY, muted ? "1" : "0");
  } catch (e) {}
}

function loadBest() {
  try {
    const raw = localStorage.getItem(CONST.BEST_KEY);
    if (raw == null) return { best: 0, memoryOnly: false };
    const data = JSON.parse(raw);
    const n = data && data.best;
    if (typeof n !== "number" || !isFinite(n)) return { best: 0, memoryOnly: false };
    return { best: n | 0, memoryOnly: false };
  } catch (e) {
    if (e && e.name === "SecurityError") return { best: 0, memoryOnly: true };
    return { best: 0, memoryOnly: false };
  }
}

function saveBest(best) {
  try {
    localStorage.setItem(CONST.BEST_KEY, JSON.stringify({ best: best | 0 }));
    return true;
  } catch (e) {
    return false;
  }
}
