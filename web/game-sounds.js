import { lostLife } from "./potato.js";

const STREAK = [0, 2, 4, 7, 12];
const STREAK_GAP = 1500;
const COUNTDOWN = [0, 4, 9];

/** Compare consecutive TV snapshots. A reconnect starts with a silent baseline. */
export class GameSounds {
  constructor(player) {
    this.player = player;
    this.reset();
  }

  reset() {
    this.player.stopAll();
    this.phase = null;
    this.lastAnswer = this.lastMove = -Infinity;
    this.lastTick = Infinity;
  }

  navigate() {
    const now = performance.now();
    if (now - this.lastMove < 75) return;
    this.lastMove = now;
    this.player.play("menu-click");
  }

  update(previous, state, total) {
    const { phase, players } = state;
    const initial = !this.phase;
    const moved = this.phase !== phase;
    if (moved) {
      this.reset();
      this.phase = phase;
    }
    if (initial) {
      // Skip elapsed ticks, including the tick already visible on reconnection.
      if (state.remaining != null) this.lastTick = this.boundary(state.remaining);
      return;
    }
    if (moved) {
      if (phase === "playing") this.player.play("go");
      if (phase === "between" || phase === "finished") {
        if (state.timedOut) this.player.play("times-up");
        const complete = total > 0 && !(state.run && phase === "finished") && players.some(player => player.score === total);
        const result = complete ? "all-found" : state.newRecord ? "new-record" : "round-complete";
        this.player.play(result, 0, state.timedOut ? 1.1 : 0);
      }
      if (phase === "lobby" && state.tournament?.stage === "over") this.player.play("all-found");
      return;
    }
    if (phase === "lobby") {
      // The lobby snapshot only contains connected players.
      const change = players.length - previous.players.length;
      if (change) this.player.play(change > 0 ? "player-join" : "player-leave");
      if (state.selected && state.selected !== previous.selected) this.player.play("quiz-selected");
    }
    if (phase === "playing") {
      if (state.potato && state.potato.turn !== previous.potato?.turn) {
        this.lastTick = Infinity;
        if (lostLife(previous, state)) this.player.play("times-up");
      }
      // Rankings can change on every guess.
      const scores = new Map(previous.players.map(player => [player.id, player.score]));
      if (players.some(player => player.score > scores.get(player.id))) this.correct();
    }
  }

  correct() {
    const now = performance.now();
    const gap = now - this.lastAnswer;
    if (gap < 100) return;
    this.streak = gap > STREAK_GAP ? 0 : Math.min(this.streak + 1, STREAK.length - 1);
    this.lastAnswer = now;
    this.player.play("correct", STREAK[this.streak]);
  }

  // Use the visible clock. Count quarter seconds in the last second, halves from five.
  boundary(ms) {
    const step = this.phase !== "playing" || ms > 5000 ? 1000 : ms > 1000 ? 500 : 250;
    return Math.ceil(ms / step) * step;
  }

  tick(ms) {
    if (!ms || (this.phase !== "playing" && this.phase !== "countdown")) return;
    const left = this.boundary(ms);
    if (left >= this.lastTick) return;
    this.lastTick = left;
    if (this.phase === "countdown") {
      if (left <= 3000) this.player.play("tick", COUNTDOWN[3 - left / 1000]);
    } else if (left === 30000) {
      this.player.play("warning");
    } else if (left <= 10000) {
      this.player.play("tick", (10000 - left) / 1000);
    }
  }
}
