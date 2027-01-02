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
const CREDIT = "Jane Smith, CC BY 2.0";
const closeUp = (answer, credit) => ({ answer, picture: "logos/001.webp", whole: { picture: "logos/001-whole.svg", x: 0.36, y: 0.08, size: 0.28, credit } });
const QUIZZES = {
  name: "Tests",
  quizzes: [
    { title: "Plain", category: "Tests", subcategory: "One", seconds: 60, slots: names("Alpha", "Bravo") },
    { title: "Clues", category: "Tests", subcategory: "Two", pickClue: true, slots: [{ answer: "Alpha", hint: "First" }, { answer: "Bravo", hint: "Second" }] },
    { title: "Long", category: "Tests", subcategory: "Two", targets: [2, 3], slots: names("Alpha", "Bravo", "Charlie", "Delta") },
    { title: "Trio", category: "Tests", subcategory: "Two", slots: names("Alpha", "Bravo", "Charlie") },
    { title: "Paged", category: "Tests", subcategory: "Two", slots: names(...Array.from({ length: 70 }, (_, index) => `Answer ${index + 1}`)) },
    { title: "Lit map", category: "Tests", subcategory: "Two", draw: 2, map: { width: 100, height: 100, land: "M0,0H90V90H0Z" }, slots: ["Alpha", "Bravo", "Charlie"].map((answer, index) => ({ answer, x: 20 + index * 25, y: 50, ...(index && { shape: `M${10 + index * 25},40h20v20h-20Z` }) })) },
    { title: "Close-ups", category: "Tests", subcategory: "Two", slots: [closeUp("Alpha", CREDIT), closeUp("Bravo", "Long name ".repeat(9)), ...Array.from({ length: 18 }, (_, index) => closeUp(`Plain ${index + 1}`))] },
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
async function openOnTv(...names) {
  const back = tv.locator("#back");
  while (await back.isVisible()) await back.click();
  for (const name of names) await tv.locator(".quiz", { has: tv.locator(`strong:text-is("${name}")`) }).click();
}

async function pickOnTv(subcategory, title) {
  await openOnTv("Tests", subcategory, title);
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

test("left and right on the remote turn a long list's pages", async () => {
  const ann = await phone("Ann");
  await pickOnTv("Two", "Paged");
  await start(ann);
  await says(tv, ".page-label", "1–60 of 70");
  await answer(ann, "Answer 65");
  await says(tv, ".page-label", "61–70 of 70");
  await tv.keyboard.press("ArrowLeft");
  await says(tv, ".page-label", "1–60 of 70");
  await answer(ann, "Answer 66");
  await says(tv, "#round-count", "2 / 70");
  await says(tv, ".page-label", "1–60 of 70");
  await tv.keyboard.press("Escape");
  await tv.keyboard.press("Escape");
  await tv.locator("#again").waitFor();
  await tv.keyboard.press("ArrowRight");
  await says(tv, ".page-label", "61–70 of 70");
  assert.equal(await focused(), "again");
  await tv.waitForTimeout(7500);
  await says(tv, ".page-label", "61–70 of 70");
  if (process.env.SHOT) await tv.screenshot({ path: process.env.SHOT });
  await tv.keyboard.press("ArrowDown");
  assert.equal(await focused(), "another");
  await finish();
});

test("a picture's credit waits until it has zoomed out", async () => {
  const ann = await phone("Ann");
  await pickOnTv("Two", "Close-ups");
  await start(ann);
  assert.doesNotMatch(await tv.content(), /Jane Smith/);
  await ann.click("#give-up");
  await tv.locator("svg.picture").first().waitFor();
  assert.equal(await tv.locator(".credit").count(), 0);
  for (const page of [tv, ann]) {
    await says(page, ".credit", CREDIT);
    assert.equal(await page.locator(".credit").count(), 2);
    for (const slot of [0, 1]) {
      const picture = await page.locator("svg.picture").nth(slot).boundingBox();
      const credit = await page.locator(".credit").nth(slot).boundingBox();
      assert.ok(credit.x >= picture.x && credit.x + credit.width <= picture.x + picture.width, "It fits across the picture");
    }
  }
  if (process.env.SHOT) await tv.screenshot({ path: process.env.SHOT });
  await finish();
});

test("in a race the TV keeps answers back, and the end says who won", async () => {
  const ann = await phone("Ann");
  const bob = await phone("Bob", "2");
  await pickOnTv("One", "Plain");
  await tv.locator("#settings .option", { hasText: "First to it" }).click();
  await tv.locator('#settings [aria-checked="false"]', { hasText: "First to it" }).waitFor();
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
  // The same quiz keeps the setting, so put it back.
  await tv.locator("#settings .option", { hasText: "First to it" }).click();
  await tv.locator('#settings [aria-checked="true"]', { hasText: "First to it" }).waitFor();
});

test("in first to it answers go for everyone, and the TV shows them", async () => {
  const ann = await phone("Ann");
  await pickOnTv("One", "Plain");
  assert.equal(await tv.locator("#settings .option", { hasText: "First to it" }).isVisible(), false);
  const bob = await phone("Bob", "2");
  await tv.locator('#settings [aria-checked="true"]', { hasText: "First to it" }).waitFor();
  await start(ann, bob);
  await answer(ann, "alpha");
  for (const page of [tv, ann, bob]) await says(page, ".slot.claimed.found", "Alpha");
  await says(tv, "#round-count", "1 of 2 gone");
  await bob.locator("#guess").pressSequentially("alpha");
  await says(bob, "#feedback", "Ann got that first");
  assert.equal(await bob.inputValue("#guess"), "");
  await answer(bob, "bravo");
  await says(tv, "#verdict", "Ann wins");
  await says(bob, "#verdict", "You came 2nd with 1");
  assert.equal(await tv.locator("#record").isVisible(), false);
  await finish();
});

test("in first to it whoever can't be caught has won, and the round ends when one other is left", async () => {
  const ann = await phone("Ann");
  const bob = await phone("Bob", "2");
  const cat = await phone("Cat", "3");
  await pickOnTv("Two", "Trio");
  await start(ann, bob, cat);
  await answer(ann, "alpha");
  await answer(ann, "bravo");
  await ann.locator('#guess[placeholder^="You’ve won"]:disabled').waitFor();
  await says(tv, "#strip", "★");
  // Two can still play, so one vote doesn't end it.
  await cat.click("#give-up");
  await says(bob, "#give-up", "Give up (1 of 2 want to give up)");
  await bob.click("#give-up");
  await says(tv, "#verdict", "Ann wins");
  await finish();
});

test("giving up in company is a vote, and you can play on until everyone agrees", async () => {
  const ann = await phone("Ann");
  const bob = await phone("Bob", "2");
  await pickOnTv("Two", "Trio");
  await start(ann, bob);
  await ann.click("#give-up");
  await says(ann, "#give-up", "Keep playing (1 of 2 want to give up)");
  await says(bob, "#give-up", "Give up (1 of 2 want to give up)");
  await tv.locator("#strip, #racers").getByText("⚑").first().waitFor();
  if (process.env.SHOT) {
    await tv.screenshot({ path: `${process.env.SHOT}-tv.png` });
    await bob.screenshot({ path: `${process.env.SHOT}-phone.png` });
  }
  await answer(ann, "alpha");
  await says(ann, "#count", "1 / 3");
  await ann.click("#give-up");
  await ann.locator('#give-up:text-is("Give up")').waitFor();
  await bob.click("#give-up");
  await says(ann, "#give-up", "1 of 2");
  await ann.click("#give-up");
  await says(tv, "#verdict", "Ann wins");
  await finish();
});

test("in first to it with a target, everything named goes up but everyone names their own", async () => {
  const ann = await phone("Ann");
  const bob = await phone("Bob", "2");
  await pickOnTv("Two", "Long");
  await tv.locator('#settings [aria-checked="true"]', { hasText: "First to it" }).waitFor();
  await start(ann, bob);
  await answer(ann, "charlie");
  for (const page of [tv, ann, bob]) await says(page, ".slot.claimed.found", "Charlie");
  assert.deepEqual([await tv.locator("#board .slot").count(), await bob.locator("#board .slot").count()], [4, 4]);
  await bob.locator("#guess").pressSequentially("charlie");
  await says(bob, "#feedback", "Ann got that first");
  await says(bob, "#count", "0 / 2");
  await answer(bob, "alpha");
  await answer(bob, "bravo");
  await says(tv, "#strip", "Bob");
  await answer(ann, "delta");
  await says(tv, "#verdict", "Bob wins");
  await finish();
});

test("in first to it a clue someone else answers moves you on", async () => {
  const ann = await phone("Ann");
  const bob = await phone("Bob", "2");
  await pickOnTv("Two", "Clues");
  await start(ann, bob);
  await says(bob, "#picked-clue", "First");
  await answer(ann, "alpha");
  await says(bob, "#picked-clue", "Second");
  await answer(bob, "bravo");
  await says(tv, "#verdict", "Ann wins");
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

test("in hot potato you can only type on your turn", async () => {
  const ann = await phone("Ann");
  const bob = await phone("Bob", "2");
  await pickOnTv("Two", "Long");
  await tv.locator("#settings .option", { hasText: "Hot potato" }).click();
  await tv.locator('#settings [aria-checked="true"]', { hasText: "Hot potato" }).waitFor();
  await start(ann, bob);
  const [first, second] = (await ann.locator("#potato h2").textContent()) === "Your turn!" ? [ann, bob] : [bob, ann];
  await second.locator('#guess[placeholder="Wait for your turn"]').waitFor();
  await second.locator("#guess").pressSequentially("bravo");
  assert.equal(await second.inputValue("#guess"), "");
  await answer(first, "alpha");
  await says(tv, "#potato .said", "Alpha");
  await says(second, "#potato h2", "Your turn!");
  assert.equal(await tv.locator("#potato .said li").count(), 1);
  // The box kept its focus, so the keyboard is still there to type with.
  await second.keyboard.type("bravo");
  await says(tv, "#potato .said", "Bravo");
  await says(first, "#potato h2", "Your turn!");
  await second.click("#give-up");
  await says(first, "#verdict", "You won with 2 points");
  await finish();
});

test("a category deals a new prompt every round", async () => {
  const ann = await phone("Ann");
  await openOnTv("Name 5");
  await tv.click('.quiz[data-key="deal-tools"]');
  await tv.locator("#settings .option", { hasText: "Level" }).click();
  await tv.locator('#settings [aria-checked="true"]', { hasText: "Hard" }).waitFor();
  await start(ann);
  const first = await tv.locator("#round-title").textContent();
  assert.match(first, /^Name 5 [a-z]/);
  await says(ann, "#round-title", first);
  await answer(ann, "qqqqqqqqq");
  await says(ann, "#feedback", "Not on the list");
  await tv.keyboard.press("Escape");
  await tv.keyboard.press("Escape");
  // Straight into the next one.
  await tv.click("#again");
  await tv.locator("#countdown-title").waitFor();
  assert.notEqual(await tv.locator("#countdown-title").textContent(), first);
  await ann.locator("#guess").waitFor();
  await tv.keyboard.press("Escape");
  await tv.keyboard.press("Escape");
  await tv.click("#another");
  await tv.locator('.quiz.chosen[data-key="deal-tools"]').waitFor();
  await tv.click('.quiz[data-key="Pick one yourself"]');
  await tv.locator('.quiz', { hasText: "Cocktails" }).waitFor();
  assert.deepEqual(errors, []);
});

test("unlimited prompts roll on by themselves until someone stops", async () => {
  const ann = await phone("Ann");
  await openOnTv("Name 5");
  await tv.click('.quiz[data-key="deal-tools"]');
  await tv.locator("#settings .option", { hasText: "Unlimited" }).click();
  await tv.locator('#settings [aria-checked="true"]', { hasText: "Unlimited" }).waitFor();
  await start(ann);
  const title = () => tv.locator("#round-title").textContent();
  const first = await title();
  await ann.click("#skip-prompt");
  await tv.waitForFunction((old) => document.getElementById("round-title").textContent !== old, first);
  assert.equal(await tv.locator("#countdown-title").isVisible(), false);
  assert.ok(await ann.evaluate(() => document.activeElement.id === "guess"));
  const second = await title();
  await tv.click("#skip");
  await tv.waitForFunction((old) => document.getElementById("round-title").textContent !== old, second);
  await ann.click("#end-run");
  await says(ann, "#verdict", "No prompts finished");
  await says(tv, "#record", "2 skipped");
  await tv.click("#another");
  assert.deepEqual(errors, []);
});

test("a team plays on one phone, and each member keeps the score", async () => {
  const page = await open("/?player=");
  await page.setViewportSize({ width: 390, height: 800 });
  await page.click("#team-new");
  await page.fill("#team-name", "Crew");
  await page.fill("#team-add", "Dot");
  await page.press("#team-add", "Enter");
  await page.click('#team-form button:text-is("Join as a team")');
  await says(page, "#team-note", "at least two");
  // Someone typed but not added still counts.
  await page.fill("#team-add", "Eve");
  await page.click('#team-form button:text-is("Join as a team")');
  await says(page, "#lobby-note", "Dot and Eve, pick a quiz");
  await pickOnTv("One", "Plain");
  const fay = await phone("Fay", "2");
  await says(tv, "#lobby-note", "Teams play alone");
  assert.equal(await tv.locator("#start").isDisabled(), true);
  await fay.click('[data-view="lobby"] .leave');
  await tv.locator("#start:enabled").waitFor();
  await start(page);
  await answer(page, "alpha");
  await page.click("#give-up");
  await says(tv, "#verdict", "Crew got 1 of 2");
  await tv.click("#another");
  await page.click('[data-view="lobby"] .leave');
  // Members are people like any other, and the team is there to tap.
  await says(page, "#teams button", "Crew");
  await page.click('#people button:text-is("Eve")');
  await page.click("#records-open");
  await says(page, "#records-list .racer", "With Crew");
  await says(page, "#records-list .racer", "1 / 2");
  assert.equal(await page.locator("#records-list", { hasText: "My best" }).count(), 0);
  await page.click('#records button:text-is("Close")');
  assert.equal(await page.locator("#records").isVisible(), false);
  assert.deepEqual(errors, []);
});

test("a tournament goes from vetoes to a champion", async () => {
  const ann = await phone("Ann");
  assert.equal(await tv.locator("#tournament-open").isVisible(), false);
  const bob = await phone("Bob", "2");
  await tv.click("#tournament-open");
  await says(bob, "#tournament-note", "Ann is setting it up");
  assert.equal(await bob.locator("#tournament-go").isVisible(), false);
  await ann.click('#tournament-rules button:text-is("By answers")');
  await tv.locator('#tournament-rules [aria-pressed="true"]', { hasText: "By answers" }).waitFor();
  await tv.click("#tournament-go");
  // What one person vetoes, another can't.
  await ann.click('.choice:has-text("Books")');
  await says(tv, "#tournament-people", "vetoed Books");
  assert.equal(await bob.locator('.choice:has-text("Books")').isDisabled(), true);
  await bob.click('.choice:has-text("Brands")');
  await ann.fill("#tournament-find", "tests");
  await ann.click('[aria-label="Hot potato: Long"]');
  await says(ann, "#tournament-note", "Waiting for Bob");
  await bob.fill("#tournament-find", "tests");
  await bob.locator('.pick.taken', { hasText: "Long" }).waitFor();
  assert.equal(await tv.locator("#tournament").getByText("Long").count(), 0);
  await bob.click('[aria-label="Pick: Plain"]');
  for (const last of [false, true]) {
    await tv.locator("#tournament-lineup .next").waitFor();
    const isPotato = (await tv.locator("#tournament-lineup .next").textContent()).includes("hot potato");
    await tv.click("#tournament-go");
    if (isPotato) {
      await ann.locator("#potato").waitFor();
      // Whoever starts, it goes in on Ann's turn, and Bob dropping out leaves her the winner.
      if ((await ann.locator("#potato h2").textContent()) !== "Your turn!") await answer(bob, "bravo");
      await answer(ann, "alpha");
      await says(tv, "#potato .said", "Alpha");
      await bob.click("#give-up");
    } else {
      await ann.locator("#guess").waitFor();
      await answer(ann, "alpha");
      await says(ann, "#count", "1 / 2");
      await answer(bob, "zulu");
      await ann.click("#give-up");
      await bob.click("#give-up");
      await says(tv, "#racers", "+50");
    }
    assert.equal(await tv.locator("#again").isVisible(), false);
    await says(tv, "#another", last ? "Final standings" : "Standings");
    await tv.click("#another");
    if (last) break;
    // Someone who leaves can come back to where they were.
    await bob.click("#tournament .leave");
    await says(tv, "#tournament-people", "away");
    await bob.fill("#name", "Bob");
    await bob.click("#join button.primary");
    await bob.locator("#tournament-lineup .next").waitFor();
  }
  await says(tv, "#tournament-title", "Ann is the champion!");
  await says(ann, "#tournament-note", "You finished with");
  await tv.click("#tournament-end");
  await tv.locator("#shelf").waitFor();
  assert.deepEqual(errors, []);
});

test("a map lights up only the places that were drawn", async () => {
  const ann = await phone("Ann");
  await pickOnTv("Two", "Lit map");
  await start(ann);
  const lit = (page) => page.locator(".map.lit :is(.area, circle)");
  assert.deepEqual([await lit(tv).count(), await lit(ann).count()], [2, 2]);
  await ann.click("#give-up");
  await tv.locator(".map text.missed").first().waitFor();
  assert.equal(await tv.locator(".map text.missed").count(), 2);
  await finish();
});
