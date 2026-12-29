/* Plays the game through the real pages, with one browser window as the TV and others as phones. */
import { spawn } from "node:child_process";
import { mkdtempSync } from "node:fs";
import { createRequire } from "node:module";
import { tmpdir } from "node:os";
import { join, resolve } from "node:path";
import { after, before, beforeEach, test } from "node:test";
import assert from "node:assert/strict";

const { chromium } = createRequire(import.meta.url)("playwright");
const app = resolve(import.meta.dirname, "..");
const PORT = 8123;
const HOME = `http://localhost:${PORT}`;
const WAIT = 8000;

const names = (...answers) => answers.map((answer) => ({ answer }));
const QUIZZES = {
  name: "Tests",
  quizzes: [
    { title: "Plain", category: "Tests", subcategory: "One", seconds: 60, slots: names("Alpha", "Bravo") },
    { title: "Clues", category: "Tests", subcategory: "Two", pickClue: true, slots: [{ answer: "Alpha", hint: "First" }, { answer: "Bravo", hint: "Second" }] },
    { title: "Long", category: "Tests", subcategory: "Two", targets: [2, 3], slots: names("Alpha", "Bravo", "Charlie", "Delta") },
  ],
};

let server;
let browser;
let context;
let tv;
let errors;

before(async () => {
  // Its own folder, so that it neither finds nor leaves any scores.
  server = spawn(join(app, "desktop/build/install/desktop/bin/desktop"), {
    cwd: mkdtempSync(join(tmpdir(), "rattle-")),
    env: { ...process.env, PORT, JAVA_OPTS: `-Drattleoff.web=${join(app, "web")}` },
    stdio: "ignore",
  });
  const giveUpAt = Date.now() + 30_000;
  while (!(await fetch(`${HOME}/join`).catch(() => null))) {
    assert.ok(Date.now() < giveUpAt, "The game didn't start. Run ./gradlew :desktop:installDist first.");
    await new Promise((done) => setTimeout(done, 200));
  }
  await fetch(`${HOME}/quizzes`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(QUIZZES) });
  browser = await chromium.launch();
});

after(async () => {
  await browser?.close();
  server?.kill();
});

beforeEach(async () => {
  await context?.close();
  context = await browser.newContext({ viewport: { width: 1280, height: 720 } });
  context.setDefaultTimeout(WAIT);
  errors = [];
  tv = await open("/tv");
  await tv.locator(".quiz").first().waitFor();
});

async function open(path) {
  const page = await context.newPage();
  page.on("pageerror", (error) => errors.push(error.message));
  page.on("dialog", (dialog) => dialog.accept());
  await page.goto(HOME + path);
  return page;
}

async function phone(name, player = "") {
  const page = await open(`/?player=${player}`);
  await page.setViewportSize({ width: 390, height: 800 });
  await page.fill("#name", name);
  await page.click("#join button.primary");
  await page.locator("#greeting", { hasText: name }).waitFor();
  return page;
}

/** Picks a quiz with the TV's own buttons. */
async function pickOnTv(subcategory, title) {
  const back = tv.locator("#back");
  while (await back.isVisible()) await back.click();
  for (const name of ["Tests", subcategory, title]) await tv.locator(".quiz", { has: tv.locator(`strong:text-is("${name}")`) }).click();
  await tv.locator("#picked", { hasText: title }).waitFor();
}

async function start(...phones) {
  await tv.click("#start");
  for (const page of phones) await page.locator("#guess").waitFor();
}

async function answer(page, text) {
  await page.fill("#guess", text);
  await page.press("#guess", "Enter");
}

const says = (page, selector, text) => page.locator(selector, { hasText: text }).first().waitFor();
const focused = () => tv.evaluate(() => document.activeElement.id || document.activeElement.dataset.key);
const finish = async () => {
  await tv.click("#another");
  await tv.locator("#shelf").waitFor();
  assert.deepEqual(errors, []);
};

test("the TV's lists can be browsed with the remote", async () => {
  const ann = await phone("Ann");
  await pickOnTv("One", "Plain");
  assert.equal(await ann.inputValue("#quiz"), "pack-tests-plain");
  assert.equal(await focused(), "start");
  // Back goes up a level each time, on to whatever was just left.
  await tv.keyboard.press("Escape");
  assert.equal(await focused(), "One");
  await tv.keyboard.press("ArrowRight");
  assert.equal(await focused(), "Two");
  await tv.keyboard.press("Enter");
  await says(tv, "#shelf-title", "Two");
  await tv.keyboard.press("Escape");
  await tv.keyboard.press("Escape");
  assert.equal(await focused(), "Tests");
  assert.equal(await tv.locator("#back").isVisible(), false);
  assert.equal(await tv.locator('.quiz.chosen[data-key="Tests"]').count(), 1);
  // A quiz picked on the phone opens on the TV.
  await ann.selectOption("#quiz", "pack-tests-long");
  await tv.locator('.quiz.chosen[data-key="pack-tests-long"]').waitFor();
  // Themes and the leaderboard take the list's place, and give it back.
  await tv.click("#themes");
  assert.equal(await tv.locator("#start").isVisible(), false);
  await tv.click('[data-key="marbles"]');
  await tv.locator('html[data-theme="marbles"]').waitFor();
  await ann.locator('html[data-theme="marbles"]').waitFor({ state: "attached" });
  await tv.locator('.quiz.chosen[data-key="marbles"]').waitFor();
  await tv.click('[data-key="standard"]');
  await tv.keyboard.press("Escape");
  assert.equal(await focused(), "themes");
  await tv.click("#leaderboard");
  await says(tv, "#shelf", "Most wins");
  await tv.click("#back");
  assert.equal(await focused(), "leaderboard");
  assert.deepEqual(errors, []);
});

test("playing alone, the TV follows what's typed", async () => {
  const ann = await phone("Ann");
  await pickOnTv("One", "Plain");
  await start(ann);
  await answer(ann, "zulu");
  await says(tv, "#guess-reply", "Not on the list");
  await says(ann, "#feedback", "Not on the list");
  // A right answer goes in without pressing enter, and leaves what was typed after it.
  await ann.fill("#guess", "");
  await ann.locator("#guess").pressSequentially("alpha", { delay: 20 });
  await says(ann, "#feedback", "Alpha");
  assert.equal(await ann.inputValue("#guess"), "");
  await says(tv, "#round-count", "1 / 2");
  await answer(ann, "alpha");
  await says(ann, "#feedback", "Already got Alpha");
  await answer(ann, "bravo");
  await says(tv, "#verdict", "Every single one!");
  await says(tv, "#record", "New best score");
  await says(ann, "#verdict", "2 of 2");
  await says(ann, "#record", "New best score");
  await finish();
});

test("in a race the TV keeps answers back, and the end says who won", async () => {
  const ann = await phone("Ann");
  const bob = await phone("Bob", "2");
  await pickOnTv("One", "Plain");
  await start(ann, bob);
  await answer(bob, "alpha");
  await tv.locator(".slot.claimed").waitFor();
  assert.equal(await tv.locator("#board").getByText("Alpha").count(), 0);
  await answer(bob, "bravo");
  await ann.click("#give-up");
  await says(tv, "#verdict", "Bob wins");
  await says(bob, "#verdict", "You won with 2");
  await says(ann, "#verdict", "You came 2nd with 0");
  await finish();
});

test("with clues to pick, an answer counts for the one picked", async () => {
  const ann = await phone("Ann");
  await pickOnTv("Two", "Clues");
  await start(ann);
  await says(ann, "#picked-clue", "First");
  await ann.click("#skip");
  await says(ann, "#picked-clue", "Second");
  await answer(ann, "alpha");
  await says(ann, "#feedback", "Not alpha");
  await ann.locator(".slot", { hasText: "First" }).click();
  await says(ann, "#picked-clue", "First");
  // With a real keyboard.
  await ann.press("#guess", "ArrowDown");
  await says(ann, "#picked-clue", "Second");
  await ann.press("#guess", "ArrowUp");
  await says(ann, "#picked-clue", "First");
  await ann.press("#guess", "Escape");
  assert.equal(await ann.inputValue("#guess"), "");
  await answer(ann, "alpha");
  await says(ann, "#feedback", "Alpha");
  // On to the next one by itself.
  await says(ann, "#picked-clue", "Second");
  await tv.locator(".slot.picked", { hasText: "Second" }).waitFor();
  await answer(ann, "bravo");
  await says(tv, "#verdict", "Every single one!");
  await finish();
});

test("in hot potato an answer waits for its turn", async () => {
  const ann = await phone("Ann");
  const bob = await phone("Bob", "2");
  await pickOnTv("Two", "Long");
  await tv.locator("#settings .option", { hasText: "Hot potato" }).click();
  await tv.locator('#settings [aria-checked="true"]', { hasText: "Hot potato" }).waitFor();
  await start(ann, bob);
  const [first, second] = (await ann.locator("#potato h2").textContent()) === "Your turn!" ? [ann, bob] : [bob, ann];
  await answer(second, "bravo");
  await answer(first, "alpha");
  await says(tv, "#potato .said", "Alpha");
  // It went in as soon as the potato arrived.
  await says(tv, "#potato .said", "Bravo");
  await says(first, "#potato h2", "Your turn!");
  await second.click("#give-up");
  await says(first, "#verdict", "You won with 2 points");
  await finish();
});
