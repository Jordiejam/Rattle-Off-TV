const CLIPS = [
  "player-join", "player-leave", "menu-click", "quiz-selected", "tick", "go",
  "correct", "warning", "times-up", "round-complete", "new-record", "all-found",
];
const MAX_VOICES = 6;

/** One decoded set for the TV. A missing clip must never interrupt the game. */
export class SoundPlayer {
  constructor() {
    this.voices = new Set();
    this.buffers = new Map();
    this.muted = true;
    try {
      this.context = new AudioContext();
      this.output = this.context.createGain();
      this.output.connect(this.context.destination);
    } catch (error) {
      console.warn("TV audio unavailable", error);
    }
  }

  resume() {
    if (this.context?.state === "suspended") this.context.resume().catch(() => {});
  }

  setTheme(theme) {
    if (!this.output || theme === this.theme) return;
    this.theme = theme;
    this.loading?.abort();
    this.stopAll();
    this.buffers.clear();
    this.loading = new AbortController();
    for (const clip of CLIPS) this.load(clip, this.loading.signal);
  }

  async load(clip, signal) {
    try {
      const response = await fetch(`/web/sounds/${this.theme}/${clip}.mp3`, { signal });
      if (!response.ok) throw new Error(response.statusText);
      const buffer = await this.context.decodeAudioData(await response.arrayBuffer());
      if (!signal.aborted) this.buffers.set(clip, buffer);
    } catch (error) {
      if (!signal.aborted) console.warn("Cannot load sound", clip, error);
    }
  }

  setVolume(percent) {
    if (this.output) this.output.gain.value = percent / 100;
    if (!percent) this.stopAll();
  }

  setMuted(muted) {
    this.muted = muted;
    if (muted) this.stopAll();
  }

  play(clip, semitones = 0, delay = 0) {
    const buffer = this.buffers.get(clip);
    if (!buffer || this.muted || !this.output.gain.value || this.context.state !== "running") return;
    if (this.voices.size >= MAX_VOICES) this.stop(this.voices.values().next().value);
    const voice = this.context.createBufferSource();
    voice.buffer = buffer;
    voice.playbackRate.value = 2 ** (semitones / 12);
    voice.connect(this.output);
    voice.onended = () => this.voices.delete(voice);
    this.voices.add(voice);
    voice.start(this.context.currentTime + delay);
  }

  stop(voice) {
    this.voices.delete(voice);
    voice.stop();
  }

  stopAll() {
    for (const voice of this.voices) this.stop(voice);
  }
}
