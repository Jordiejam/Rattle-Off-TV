import { test } from "node:test";
import assert from "node:assert/strict";
import { GameSounds } from "../web/game-sounds.js";
import { SoundPlayer } from "../web/sound-player.js";

function game() {
  const played = [];
  const sounds = new GameSounds({ play: (...args) => played.push(args), stopAll() {} });
  let previous;
  function update(phase, scores = [0], flags = {}) {
    const players = scores.map((score, id) => ({ id, score, connected: true })).sort((a, b) => b.score - a.score);
    const state = { phase, players, ...flags };
    sounds.update(previous, state, 12);
    previous = state;
  }
  return { played, update, sounds };
}

test("lobby, selection and reconnect snapshots", () => {
  const { played, update, sounds } = game();
  update("lobby", []);
  update("lobby");
  update("lobby", [0], { selected: "abc" });
  update("lobby", []);
  sounds.reset();
  update("playing", [7], { remaining: 9600 });
  sounds.tick(9500);
  update("playing", [7]);
  assert.deepEqual(played, [["player-join"], ["quiz-selected"], ["player-leave"]]);
});

test("ticks follow the clock, never replay or continue after cancellation", () => {
  const { played, update, sounds } = game();
  update("lobby");
  update("countdown");
  for (const ms of [3000, 2990, 1990, 2010, 980, 0]) sounds.tick(ms);
  update("playing");
  for (const ms of [30100, 30000, 29800, 10000, 5000, 4500, 250]) sounds.tick(ms);
  update("lobby");
  sounds.tick(100);
  assert.deepEqual(played.map(([clip]) => clip), ["tick", "tick", "tick", "go", "warning", "tick", "tick", "tick", "tick"]);
});

test("rapid multiplayer answers share a capped streak, with a quiet gap to reset", t => {
  let now = 0;
  t.mock.method(performance, "now", () => now);
  const { played, update } = game();
  update("playing", [0, 0]);
  update("playing", [0, 1]);
  update("playing", [1, 1]);
  for (let score = 2; score <= 6; score++) {
    now += 200;
    update("playing", [score, 1]);
  }
  now += 2000;
  update("playing", [6, 2]);
  assert.deepEqual(played.map(([, pitch]) => pitch), [0, 2, 4, 7, 12, 12, 0]);
});

test("one celebration per finish and a buzzer only for an expired clock", () => {
  const { played, update } = game();
  for (const [score, flags] of [[12, { newRecord: true }], [7, { newRecord: true }], [3, { timedOut: true }]]) {
    update("playing");
    update("finished", [score], flags);
    update("finished", [score], flags);
  }
  assert.deepEqual(played.map(([clip]) => clip), ["all-found", "go", "new-record", "go", "times-up", "round-complete"]);
});

test("mute and theme changes stop voices and stale decodes cannot replace current clips", async t => {
  const { AudioContext } = globalThis;
  t.after(() => { globalThis.AudioContext = AudioContext; });
  const voices = new Set();
  let release;
  const late = new Promise(resolve => { release = resolve; });
  globalThis.AudioContext = class {
    state = "running";
    createGain() { return { gain: {}, connect() {} }; }
    decodeAudioData(url) { return url.includes("standard") ? late : url; }
    createBufferSource() {
      return { playbackRate: {}, connect() {}, start() { voices.add(this); }, stop() { voices.delete(this); } };
    }
  };
  t.mock.method(globalThis, "fetch", async url => ({ ok: true, arrayBuffer: () => url }));
  const player = new SoundPlayer();
  player.setMuted(false);
  player.setVolume(70);
  const flush = () => new Promise(resolve => setImmediate(resolve));
  player.setTheme("standard");
  await flush();
  player.setTheme("marbles");
  release("old");
  await flush();
  for (let i = 0; i < 9; i++) player.play("correct");
  assert.equal(voices.size, 6);
  for (const voice of voices) assert.match(voice.buffer, /marbles/);
  player.setMuted(true);
  player.play("correct");
  assert.equal(voices.size, 0);
  player.setMuted(false);
  player.play("tick");
  player.setTheme("standard");
  assert.equal(voices.size, 0);
});

test("each hot potato turn ticks afresh, and losing a life sounds", () => {
  const { played, update, sounds } = game();
  const potato = (turn, lives) => ({ remaining: 5000, potato: { turn, lives: { 0: lives, 1: 2 } } });
  update("countdown", [0, 0], potato(1, 2));
  update("playing", [0, 0], potato(1, 2));
  sounds.tick(900);
  update("playing", [0, 0], potato(2, 1));
  sounds.tick(4900);
  assert.deepEqual(played.map(([clip]) => clip), ["go", "tick", "times-up", "tick"]);
});
