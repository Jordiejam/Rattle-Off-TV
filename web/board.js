import { colourOf, el } from "./ui.js";

const SVG = "http://www.w3.org/2000/svg";

/**
 * The blanks of a quiz, filled in as answers arrive. Lists and maps look different but are
 * used the same way: `showFound` during a round, `showReveal` at the end.
 */
class Board {
  constructor(quiz) {
    this.quiz = quiz;
    this.shown = new Map();
    this.claims = new Map();
  }

  /** `found` maps slot numbers to answers. Only flashes a slot if it's news. */
  showFound(found) {
    const fresh = Object.entries(found).filter(([slot]) => !this.shown.has(+slot));
    for (const [slot, answer] of fresh) this.fill(+slot, answer, "found");
    if (fresh.length > 0 && fresh.length <= 3) this.flash(+fresh.at(-1)[0]);
  }

  /** During a race: colours in who has each slot, without giving the answer away. */
  showClaimed(claimed) {
    const fresh = Object.entries(claimed).filter(([slot, finders]) => this.claims.get(+slot)?.length !== finders.length);
    for (const [slot, finders] of fresh) this.claim(+slot, finders);
    if (fresh.length > 0 && fresh.length <= 3) this.flash(+fresh.at(-1)[0]);
  }

  claim(slot, finders) {
    this.claims.set(slot, finders);
    this.paint(slot, finders.map((id) => this.colours.get(id)));
  }

  /** `viewerId` marks one player's hits and misses. Without it, slots show who got them. */
  showReveal(reveal, viewerId = null) {
    if (this.revealed) return;
    this.revealed = true;
    reveal.forEach(({ answer, foundBy }, slot) => {
      const hit = viewerId === null ? foundBy.length > 0 : foundBy.includes(viewerId);
      if (viewerId === null && hit) this.claim(slot, foundBy);
      this.fill(slot, answer, hit ? "found" : "missed");
    });
  }

  fill(slot, answer, look) {
    this.shown.set(slot, answer);
    this.draw(slot, answer, look);
  }
}

const SHORT_HINT = 14; // In letters
const ROOMY_HINT = 30; // Any longer and it has to shrink to fit an answer beside it

const longest = (texts) => Math.max(...texts.map((text) => text?.length ?? 0));

const hasPictures = (quiz) => quiz.slots.some((slot) => slot.picture);

const ZOOM_DELAY_MILLIS = 800;
const ZOOM_MILLIS = 2500;
const CREDIT_SIZE = 22; // In a picture 400 wide
const CREDIT_WIDTH = 380;
const LETTER_WIDTH = 0.6; // Of the text's size, on the generous side

/**
 * Swaps a close-up for the whole picture, seen at first from where the close-up was, then zooms out.
 * Both are 4:3. Zooming an inner drawing's view works in every browser and stays sharp.
 */
function zoomOut(closeUp, { picture, x, y, size, credit }) {
  const view = shape("svg", { width: 400, height: 300 });
  view.append(shape("image", { href: picture, width: 4, height: 3 }));
  const whole = shape("svg", { class: "picture", viewBox: "0 0 400 300" });
  whole.append(view);
  closeUp.replaceWith(whole);
  /** `left` is how much of the way there's still to go, from 1 to 0. */
  const look = (left) => {
    // Sizes shrink by the same proportion each moment, which looks like a steady pull back.
    const shown = size ** left;
    const along = size === 1 ? 0 : (1 - shown) / (1 - size);
    view.setAttribute("viewBox", [x * 4 * along, y * 3 * along, 4 * shown, 3 * shown].join(" "));
  };
  const finish = () => {
    look(0);
    if (credit) addCredit(whole, credit);
  };
  if (matchMedia("(prefers-reduced-motion: reduce)").matches) return finish();
  look(1);
  let start = null;
  const step = (now) => {
    start ??= now + ZOOM_DELAY_MILLIS;
    const done = Math.min(1, Math.max(0, (now - start) / ZOOM_MILLIS));
    if (done === 1) return finish();
    look(1 - done * done * (3 - 2 * done));
    requestAnimationFrame(step);
  };
  requestAnimationFrame(step);
}

/** Small print in the bottom right corner. A long credit shrinks to fit rather than being cut short. */
function addCredit(whole, credit) {
  const size = Math.min(CREDIT_SIZE, CREDIT_WIDTH / (credit.length * LETTER_WIDTH));
  const text = shape("text", { class: "credit", x: 390, y: 291, "font-size": size });
  text.textContent = credit;
  whole.append(text);
}

const TEXT_SIZES = [1, 0.9, 0.8, 0.7, 0.6, 0.5]; // Of the board's text, biggest first

/** Makes a row's answer, and any long clue beside it, as big as there's space for, on one line or two, rather than cutting them short. */
function fitInto(item) {
  const { paddingTop, paddingBottom } = getComputedStyle(item);
  const height = item.clientHeight - parseFloat(paddingTop) - parseFloat(paddingBottom);
  fit(item.querySelector(".answer"), height);
  const clue = item.querySelector(".long-hints .hint span");
  if (clue) fit(clue, height);
}

function fit(text, height) {
  // Letters in some fonts are taller than their line, so a little over is fine.
  const isCut = () => text.scrollHeight > text.clientHeight + parseFloat(getComputedStyle(text).fontSize) / 4;
  const fits = () => text.scrollWidth <= text.clientWidth && text.offsetHeight <= height && !isCut();
  TEXT_SIZES.some((size) => {
    text.style.setProperty("--fit", size);
    return [false, true].some((wraps) => {
      text.classList.toggle("wraps", wraps);
      return fits();
    });
  });
}

class ListBoard extends Board {
  constructor(quiz) {
    super(quiz);
    this.items = quiz.slots.map((slot, index) =>
      el("li", { className: "slot" },
        el("span", { className: "number", textContent: index + 1 }),
        slot.picture ? el("img", { className: "picture", src: slot.picture, alt: "" }) : null,
        slot.hint ? el("span", { className: "hint" }, el("span", { textContent: slot.hint })) : null,
        el("span", { className: "answer" })));
    this.node = el("ol", { className: "list-board" + (quiz.hintLabel ? " has-hints" : "") + (hasPictures(quiz) ? " has-pictures" : "") }, ...this.items);
    const longestHint = longest(quiz.slots.map((slot) => slot.hint));
    this.hasLongHints = longestHint > this.roomyHint;
    this.node.classList.toggle("long-hints", this.hasLongHints);
    // Short clues all get the same width, which lines the answers up.
    if (longestHint <= SHORT_HINT) this.node.style.setProperty("--clue", `calc(${longestHint}ch + 0.8em)`);
  }

  get roomyHint() {
    return ROOMY_HINT;
  }

  showReveal(reveal, viewerId) {
    if (this.revealed) return;
    super.showReveal(reveal, viewerId);
    reveal.forEach(({ whole }, slot) => whole && zoomOut(this.items[slot].querySelector(".picture"), whole));
  }

  draw(slot, answer, look) {
    const item = this.items[slot];
    const height = item.offsetHeight;
    item.classList.add(look);
    item.querySelector(".answer").replaceChildren(answer);
    if (this.hasLongHints) this.fitBoth(item, height);
  }

  /** Fits a long clue and its answer into a row without changing its height. */
  fitBoth(item, height) {
    item.style.height = `${height}px`;
    fitInto(item);
    // Only held while measuring, so that the row can still grow if the phone is turned.
    item.style.height = "";
    item.style.minHeight = `${height}px`;
  }

  /** Marks the clue being answered. */
  pick(slot) {
    this.items.forEach((item, index) => item.classList.toggle("picked", index === slot));
  }

  /** Splits the row evenly between everyone's colours. */
  paint(slot, colours) {
    const share = 100 / colours.length;
    const bands = colours.map((colour, index) => `${colour} ${index * share}% ${(index + 1) * share}%`);
    this.items[slot].style.background = `linear-gradient(100deg, ${bands.join(", ")})`;
    this.items[slot].classList.add("claimed");
  }

  /** Never scrolls to it: the phone stays wherever its player left it. */
  flash(slot) {
    this.items[slot].animate([{ background: "var(--accent)" }, {}], 900);
  }
}

const TV_ROWS = 15;
const SNUG_ROWS = 17; // Only when it saves turning a page
const LONG_HINT = 7; // In letters: "$2.94bn" is fine beside an answer, an actor's name needs room
const TV_ROOMY_HINT = 18; // The results leave less width than a phone has
const LONG_ANSWER = 26;
const PICTURE_ROWS = 4;
const PICTURE_COLUMNS = 5;
const PAGE_MILLIS = 7000;
const BROWSE_MILLIS = 10000; // How long a page picked with the remote stays put during a round
const BIG_ROWS = 12; // With no more than this, there's height for bigger text

/** A list that never scrolls: it fits the TV, turning pages when there's too much to read at once. */
class PagedListBoard extends ListBoard {
  constructor(quiz) {
    super(quiz);
    this.list = this.node;
    this.list.classList.add("paged");
    this.pageLabel = el("p", { className: "page-label" });
    this.node = el("div", { className: "paged-board" }, this.list, this.pageLabel);
    const longestHint = longest(quiz.slots.map((slot) => slot.hint));
    this.arrange(hasPictures(quiz) ? PICTURE_COLUMNS : longestHint > LONG_HINT ? 2 : longestHint > 0 ? 3 : 4);
  }

  arrange(columnsAllowed) {
    const total = this.items.length;
    this.columnsAllowed = columnsAllowed;
    const rows = hasPictures(this.quiz) ? PICTURE_ROWS : total > TV_ROWS * columnsAllowed && total <= SNUG_ROWS * columnsAllowed ? SNUG_ROWS : TV_ROWS;
    this.pageSize = Math.min(total, rows * columnsAllowed);
    const columns = hasPictures(this.quiz) ? columnsAllowed : Math.max(total > 6 ? 2 : 1, Math.ceil(this.pageSize / rows));
    const rowsShown = Math.ceil(this.pageSize / columns);
    this.list.style.setProperty("--rows", rowsShown);
    this.list.style.setProperty("--columns", columns);
    this.list.classList.toggle("big", !hasPictures(this.quiz) && rowsShown <= BIG_ROWS && longest(this.quiz.slots.map((slot) => slot.hint)) <= SHORT_HINT);
    this.list.classList.toggle("narrow", columns > 2);
    this.pages = Math.ceil(total / this.pageSize);
    this.pageLabel.hidden = this.pages === 1;
    this.turnTo(0);
  }

  turnTo(page) {
    this.page = page;
    this.items.forEach((item, index) => (item.hidden = Math.floor(index / this.pageSize) !== page));
    const first = page * this.pageSize + 1;
    this.fitText();
    this.pageLabel.textContent = `‹ ${first}–${Math.min(first + this.pageSize - 1, this.items.length)} of ${this.items.length} ›`;
  }

  /** Turns on or back by hand. The results then stop turning by themselves. Returns whether there's a page to turn to. */
  browse(step) {
    if (this.pages === 1) return false;
    clearInterval(this.turning);
    this.browsedAt = performance.now();
    this.turnTo((this.page + step + this.pages) % this.pages);
    return true;
  }

  /** Goes to the page `slot` is on, unless someone has just turned to another. */
  follow(slot) {
    if (performance.now() - this.browsedAt < BROWSE_MILLIS) return;
    this.turnTo(Math.floor(slot / this.pageSize));
  }

  flash(slot) {
    this.follow(slot);
    super.flash(slot);
  }

  pick(slot) {
    super.pick(slot);
    if (slot !== null) this.follow(slot);
  }

  get roomyHint() {
    return TV_ROOMY_HINT;
  }

  /** Rows here are sized by the grid, so there's only the text to fit. */
  fitBoth() {}

  fitText() {
    for (const item of this.items) {
      if (!item.hidden && item.querySelector(".answer").textContent) fitInto(item);
    }
  }

  showFound(found) {
    super.showFound(found);
    this.fitText();
  }

  showReveal(reveal, viewerId) {
    super.showReveal(reveal, viewerId);
    // The results leave less width, and only now is it known how long the answers are.
    if (longest(reveal.map(({ answer }) => answer)) > LONG_ANSWER && this.columnsAllowed > 2 && !hasPictures(this.quiz)) this.arrange(2);
    this.fitText();
    if (this.pages > 1) this.turning ??= setInterval(() => this.turnTo((this.page + 1) % this.pages), PAGE_MILLIS);
  }

  dispose() {
    clearInterval(this.turning);
  }
}

/** Text sizes: areas need theirs smaller, to fit names inside countries. */
const DOT_LABEL = 30;
const AREA_LABEL = 23;
/** What to try in turn for a name with no clear spot: its size, and how much of it can go to one side of the dot. */
const CENTRED = [0.5];
const NUDGED = [0.5, 0.3, 0.7, 0.15, 0.85];
const FALLBACKS = [[1, CENTRED], [1, NUDGED], [0.9, NUDGED], [0.8, NUDGED], [0.7, NUDGED], [0.6, NUDGED]];
const BOX_MARGIN = 5;
const LINE_HEIGHT = 0.95;
const DOT = 11;
const STRIPE = 9;
const WIDE = 20;

/** Map colours that change between light and dark. Any other colour is used as it is. */
const THEMED = { text: "var(--text)", water: "var(--water)" };

class MapBoard extends Board {
  constructor(quiz) {
    super(quiz);
    this.outlines = [];
    // With a map that lights up, nobody knows where yet, until the round starts.
    const places = quiz.slots.filter((slot) => slot.x != null);
    const { width, height, paths, land, art = [], ink, insets = [], cells = [], sideList = false } = quiz.map;
    this.svg = shape("svg", { viewBox: `0 0 ${width} ${height}`, class: "map" });
    this.svg.style.setProperty("--map-width", width);
    this.svg.style.setProperty("--map-height", height);
    this.svg.classList.toggle("printed", art.length > 0 && !cells.length && !quiz.lightsUp);
    this.svg.classList.toggle("inked", Boolean(ink));
    this.svg.classList.toggle("lit", quiz.lightsUp);
    if (ink) this.svg.style.setProperty("--ink", ink);
    if (land) this.svg.append(shape("path", { d: land, class: "land" }));
    this.svg.append(...art.map(({ color, path, stroke, width: strokeWidth }) => shape("path", {
      d: path,
      fill: color,
      ...(stroke ? { stroke, "stroke-width": strokeWidth ?? 1, "stroke-linecap": "round", "stroke-linejoin": "round" } : {}),
    })));
    this.insets = insets.map((inset) => inset.box);
    for (const { box, from, land: zoomed } of insets) {
      this.svg.append(shape("rect", { ...box, class: "inset" }));
      if (zoomed) this.svg.append(shape("path", { d: zoomed, class: "land" }));
      this.outlines.push(shape("rect", { ...from, class: "zoomed" }));
    }
    for (const path of paths) {
      const line = shape("polyline", { points: path.points.join(" "), "stroke-width": path.width });
      line.style.stroke = THEMED[path.color] ?? path.color;
      this.svg.append(line);
    }
    // Optional reference cells (e.g. the 118 periodic table boxes) with text drawn above markers.
    this.cellLabels = [];
    this.cellLabelLayer = shape("g", { class: "cell-labels" });
    if (cells.length) {
      for (const cell of cells) {
        this.svg.append(shape("rect", { x: cell.x, y: cell.y, width: cell.width, height: cell.height, rx: 3, ry: 3, class: cell.dashed ? "cell bridge" : "cell" }));
        const group = shape("g", { class: cell.dashed ? "cell-text bridge" : "cell-text" });
        if (cell.sub) {
          const sub = shape("text", { x: cell.x + 4, y: cell.y + 4, class: "cell-sub" });
          sub.append(cell.sub);
          group.append(sub);
        }
        const label = shape("text", { x: cell.x + cell.width / 2, y: cell.y + cell.height * (cell.sub ? 0.62 : 0.5), class: cell.dashed ? "cell-label bridge" : "cell-label" });
        label.append(cell.label);
        group.append(label);
        this.cellLabelLayer.append(group);
        this.cellLabels.push({ cell, group });
      }
    }
    this.markers = places.map((slot) =>
      slot.shape ? shape("path", { d: slot.shape, class: art.length && !cells.length && !quiz.lightsUp ? "space" : "area" }) : shape("circle", { cx: slot.x, cy: slot.y, r: DOT }));
    this.markerCells = places.map((slot) =>
      this.cellLabels.find(({ cell }) => slot.x >= cell.x && slot.x <= cell.x + cell.width && slot.y >= cell.y && slot.y <= cell.y + cell.height)?.group ?? null);
    this.markerCells.forEach((group) => group?.classList.add("lit"));
    this.dots = places.filter((slot) => !slot.shape);
    // Names shouldn't hide the places that are still lit either.
    this.crowd = quiz.lightsUp ? places : this.dots;
    this.size = !quiz.lightsUp && this.dots.length === places.length ? DOT_LABEL : AREA_LABEL;
    this.labels = shape("g", {});
    this.calloutLayer = shape("g", { class: "callouts" });
    this.callouts = places.map((slot) => (slot.callout ? this.buildCallout(slot) : null));
    this.callouts.forEach((entry) => entry && this.calloutLayer.append(entry.group));
    // Areas go underneath, or they'd hide the dots of tiny places inside them.
    this.svg.append(...this.markers.filter((_, index) => places[index].shape));
    this.svg.append(...this.markers.filter((_, index) => !places[index].shape), ...this.outlines, this.cellLabelLayer, this.labels, this.calloutLayer);
    this.boxes = [];
    // Broad strokes such as a river are fine to write over. Lines are better avoided.
    this.lines = paths.filter((path) => path.width < WIDE).flatMap((path) => alongPath(path.points));
    this.sideList = sideList ? places.map((slot, index) => {
      const row = el("li", { className: "slot" },
        slot.hint ? el("span", { className: "hint", textContent: slot.hint }) : el("span", { className: "number", textContent: index + 1 }),
        el("span", { className: "answer" }));
      const cell = this.cellLabels.find(({ cell: c }) => slot.x >= c.x && slot.x <= c.x + c.width && slot.y >= c.y && slot.y <= c.y + c.height)?.cell;
      if (cell?.sub && /^\d+$/.test(cell.sub)) row.style.order = cell.sub;
      return row;
    }) : null;
    this.node = this.sideList
      ? el("div", { className: "map-board has-side-list" }, this.svg, el("ol", { className: "side-list" }, ...this.sideList))
      : el("div", { className: "map-board" }, this.svg);
  }

  buildCallout(slot) {
    const { x: lx, y: ly, elbow, side } = slot.callout;
    const left = side === "left";
    const group = shape("g", { class: "callout lit" });
    const line = shape("polyline", { points: `${slot.x},${slot.y} ${elbow},${ly} ${lx + (left ? 12 : -12)},${ly}`, class: "leader-line" });
    const ring = shape("circle", { cx: slot.x, cy: slot.y, r: 5.5, class: "leader-ring" });
    const dot = shape("circle", { cx: slot.x, cy: slot.y, r: 2.5, class: "leader-dot" });
    const text = shape("text", { x: lx, y: ly, "text-anchor": left ? "end" : "start", class: "callout-label" });
    text.append("?");
    group.append(line, ring, dot, text);
    return { group, text };
  }

  draw(slot, answer, look) {
    const isNew = !this.markers[slot].classList.contains("found");
    this.markers[slot].classList.add(look);
    this.markerCells[slot]?.classList.add(look);
    if (this.sideList) {
      const row = this.sideList[slot];
      row.classList.add(look);
      row.querySelector(".answer").replaceChildren(answer);
      return;
    }
    const callout = this.callouts[slot];
    if (callout) {
      callout.group.classList.add(look);
      callout.text.textContent = answer;
      return;
    }
    if (!isNew) return;
    const box = boxOf(this.quiz.slots[slot].shape);
    const spot = box ? fitted(box, answer) : this.clearestSpot(this.quiz.slots[slot], answer);
    this.boxes.push(spot);
    const size = spot.size ?? this.size;
    const x = { start: spot.x, middle: spot.x + spot.width / 2, end: spot.x + spot.width }[spot.anchor];
    const label = shape("text", { "font-size": size, "text-anchor": spot.anchor, class: look });
    if (spot.turned) label.setAttribute("transform", `rotate(-90 ${x} ${spot.y + spot.height / 2})`);
    spot.rows.forEach((row, index) => {
      const line = shape("tspan", { x, y: spot.y + size * (0.8 + index * LINE_HEIGHT) });
      line.append(row);
      label.append(line);
    });
    this.labels.append(label);
  }

  /** The spot that covers the least. Names only move off centre or shrink when they'd run into another. */
  clearestSpot(slot, answer) {
    // Names in a zoomed-in box stay in it.
    const home = this.insets.find((box) => contains(box, { x: slot.x, y: slot.y, width: 0, height: 0 })) ?? { x: 0, y: 0, ...this.quiz.map };
    const cheapest = (spots) => spots.reduce((best, spot) => (this.cost(spot, home, slot) < this.cost(best, home, slot) ? spot : best));
    const tries = [];
    for (const [shrink, shares] of FALLBACKS) {
      const spot = cheapest(this.spotsAround(slot, answer, this.size * shrink, shares));
      if (!this.boxes.some((box) => overlap(spot, box))) return spot;
      tries.push(spot);
    }
    return cheapest(tries);
  }

  /** Each side of the dot, on one line or two. */
  spotsAround({ x, y, shape: area }, answer, size, shares) {
    // A name belongs inside its area, but may step out when the middle is taken.
    const gaps = area ? [0, size] : [DOT + 5];
    const choices = [[answer], inTwo(answer)].filter(Boolean).flatMap((rows) => gaps.map((gap) => [rows, gap]));
    return choices.flatMap(([rows, gap]) => {
      const width = Math.max(...rows.map(widthOf)) * size;
      const height = rows.length * size * LINE_HEIGHT;
      const near = gap * 0.7;
      return [
        ...(area ? [[x - width / 2, y - height / 2, "middle"]] : []),
        ...shares.flatMap((share) => [
          [x + gap, y - height * share, "start"], [x - gap - width, y - height * share, "end"],
          [x - width * share, y - gap - height, "middle"], [x - width * share, y + gap, "middle"],
        ]),
        [x + near, y - near - height, "start"], [x + near, y + near, "start"],
        [x - near - width, y - near - height, "end"], [x - near - width, y + near, "end"],
      ].map(([left, top, anchor]) => ({ x: left, y: top, width, height, anchor, rows, size }));
    });
  }

  cost(spot, home, slot) {
    const outside = !contains(home, spot);
    const taken = [...this.boxes, ...this.insets.filter((box) => box !== home)];
    const labels = taken.reduce((sum, box) => sum + overlap(spot, box), 0);
    // Covering a dot is worst, but crowding one leaves no room for its own name later.
    const dots = this.crowd.filter((dot) => dot !== slot || !dot.shape).reduce((sum, dot) => sum + overlap(spot, around(dot, DOT)) * 40 + overlap(spot, around(dot, this.size)), 0);
    const lines = this.lines.filter(([x, y]) =>
      x > spot.x && x < spot.x + spot.width && y > spot.y && y < spot.y + spot.height).length;
    return (outside ? 1e6 : 0) + labels * 20 + dots + lines * 60;
  }

  /** One colour fills the place. Several share it in stripes, which show up whatever its shape. */
  paint(slot, colours) {
    const marker = this.markers[slot];
    marker.style.setProperty("--claim", colours.length === 1 ? colours[0] : `url(#${this.stripes(colours)})`);
    marker.classList.add("claimed");
    this.markerCells[slot]?.classList.add("claimed");
    const callout = this.callouts[slot];
    if (callout) {
      callout.group.style.setProperty("--claim", colours[0]);
      callout.group.classList.add("claimed");
    }
    const row = this.sideList?.[slot];
    if (row) {
      const share = 100 / colours.length;
      const bands = colours.map((colour, index) => `${colour} ${index * share}% ${(index + 1) * share}%`);
      row.style.background = `linear-gradient(100deg, ${bands.join(", ")})`;
      row.classList.add("claimed");
    }
  }

  stripes(colours) {
    const id = `stripes${colours.join("").replace(/\W/g, "")}`;
    if (!this.svg.getElementById(id)) {
      const pattern = shape("pattern", { id, width: STRIPE * colours.length, height: STRIPE, patternUnits: "userSpaceOnUse", patternTransform: "rotate(45)" });
      pattern.append(...colours.map((colour, index) => shape("rect", { x: index * STRIPE, width: STRIPE, height: STRIPE, style: `fill: ${colour}` })));
      this.svg.prepend(pattern);
    }
    return id;
  }

  showClaimed(claimed) {
    this.svg.classList.add("race");
    super.showClaimed(claimed);
  }

  showReveal(reveal, viewerId = null) {
    this.svg.classList.toggle("race", viewerId === null);
    super.showReveal(reveal, viewerId);
  }

  settle() {
    this.node.scrollTo((this.svg.clientWidth - this.node.clientWidth) / 2, (this.svg.clientHeight - this.node.clientHeight) / 2);
  }

  flash(slot) {
    this.markers[slot].animate(this.quiz.slots[slot].shape ? [{ fillOpacity: 1 }, {}] : [{ r: DOT * 3 }, { r: DOT }], 700);
    this.sideList?.[slot]?.animate([{ background: "var(--accent)" }, {}], 900);
  }
}

function shape(tag, attributes) {
  const node = document.createElementNS(SVG, tag);
  for (const [name, value] of Object.entries(attributes)) node.setAttribute(name, value);
  return node;
}

/** Splits a name into two rows as evenly as its words allow. */
function inTwo(text) {
  const spaces = [...text.matchAll(/ /g)].map((match) => match.index);
  if (!spaces.length) return null;
  const middle = spaces.reduce((best, at) => (Math.abs(at - text.length / 2) < Math.abs(best - text.length / 2) ? at : best));
  return [text.slice(0, middle), text.slice(middle + 1)];
}

/** The box an area makes if it's a plain one, drawn like "M0,0H100V50H0Z". */
function boxOf(path) {
  const corners = path?.match(/^M([\d.]+),([\d.]+)H([\d.]+)V([\d.]+)H\1Z$/)?.slice(1).map(Number);
  if (!corners) return null;
  const [left, top, right, bottom] = corners;
  return { x: left, y: top, width: right - left, height: bottom - top };
}

/** The largest way to write a name inside a box, on its side if that's what it takes. */
function fitted(box, answer) {
  const across = box.width - BOX_MARGIN * 2;
  const down = box.height - BOX_MARGIN * 2;
  const fits = everySplit(answer.split(" ")).flatMap((rows) => {
    const longestRow = Math.max(...rows.map(widthOf));
    const size = (width, height) => Math.min(DOT_LABEL, width / longestRow, height / (rows.length * LINE_HEIGHT));
    return [{ rows, longestRow, size: size(across, down) }, { rows, longestRow, size: size(down, across), turned: true }];
  });
  const { rows, longestRow, size, turned } = fits.reduce((best, fit) => (fit.size > best.size ? fit : best));
  const width = longestRow * size;
  const height = rows.length * size * LINE_HEIGHT;
  return { x: box.x + (box.width - width) / 2, y: box.y + (box.height - height) / 2, width, height, anchor: "middle", rows, size, turned };
}

/** Every way to share words out over rows, fewest rows first. */
function everySplit(words) {
  const splits = words.length === 1 ? [] : everySplit(words.slice(1)).flatMap(([first, ...rest]) =>
    [[`${words[0]} ${first}`, ...rest], [words[0], first, ...rest]]);
  return words.length === 1 ? [words] : splits.sort((a, b) => a.length - b.length);
}

const pen = document.createElement("canvas").getContext("2d");

/** How wide a name is when its letters are 1 high. */
function widthOf(text) {
  pen.font = `700 100px ${getComputedStyle(document.body).fontFamily}`;
  return pen.measureText(text).width / 100;
}

/** Points every few steps along a path, for spotting what a label would cover. */
function alongPath(points) {
  return points.slice(1).flatMap(([x, y], index) => {
    const [fromX, fromY] = points[index];
    const steps = Math.ceil(Math.hypot(x - fromX, y - fromY) / 8);
    return Array.from({ length: steps }, (_, step) => [fromX + ((x - fromX) * step) / steps, fromY + ((y - fromY) * step) / steps]);
  });
}

const contains = (outer, { x, y, width, height }) =>
  x >= outer.x && y >= outer.y && x + width <= outer.x + outer.width && y + height <= outer.y + outer.height;

const around = ({ x, y }, reach) => ({ x: x - reach, y: y - reach, width: reach * 2, height: reach * 2 });

function overlap(a, b) {
  const across = Math.min(a.x + a.width, b.x + b.width) - Math.max(a.x, b.x);
  const down = Math.min(a.y + a.height, b.y + b.height) - Math.max(a.y, b.y);
  return across > 0 && down > 0 ? across * down : 0;
}

/** Keeps the right board on show in `holder` as quizzes and rounds come and go. */
export class BoardHolder {
  constructor(holder, { paged = false } = {}) {
    this.holder = holder;
    this.paged = paged;
  }

  /** Clears the blanks, ready for a new round of `quiz`. */
  reset(quiz) {
    // A phone that reconnects is sent the same quiz again, and shouldn't lose its place on the map.
    const { scrollLeft = 0, scrollTop = 0 } = quiz.title === this.quiz?.title ? this.board.node : {};
    this.quiz = quiz;
    this.board?.dispose?.();
    const List = this.paged ? PagedListBoard : ListBoard;
    this.board = quiz.map ? new MapBoard(quiz) : new List(quiz);
    this.holder.replaceChildren(this.board.node);
    this.board.node.scrollTo(scrollLeft, scrollTop);
  }

  /** Call once the board is on screen, so a map can open on its centre. */
  settle() {
    this.board.settle?.();
  }

  /** Which clue is being answered, or null, in a quiz where players pick one. */
  pick(slot) {
    this.board.pick(slot);
  }

  /** Turns `step` pages. Returns false when there's only one. */
  browse(step) {
    return this.board?.browse?.(step) ?? false;
  }

  /** The blank that `node` is part of, or -1. */
  slotOf(node) {
    return this.board.items.indexOf(node.closest(".slot"));
  }

  show(state, viewerId) {
    // With a target or in hot potato, there's a row at the end for each thing named, which can be more than the blanks after a race.
    if (state.reveal && (this.quiz.target || this.quiz.potato) && !this.board.revealed) {
      this.reset({ ...this.quiz, slots: state.reveal.map(() => ({})) });
      if (!state.reveal.length) this.holder.replaceChildren();
    }
    // When nobody can use anyone else's, there's a blank for everything they could name between them.
    if (!state.reveal && this.quiz.target && !this.quiz.potato && state.options.firstToIt) {
      const wanted = Math.max(this.quiz.target * state.players.length, Object.keys(state.found).length);
      if (this.quiz.slots.length < wanted) this.reset({ ...this.quiz, slots: Array.from({ length: wanted }, () => ({})) });
    }
    this.board.colours = new Map(state.players.map((player) => [player.id, colourOf(player)]));
    if (state.reveal) return this.board.showReveal(state.reveal, viewerId);
    this.board.node.classList.toggle("first-to-it", state.options.firstToIt);
    this.board.showClaimed(state.claimed);
    this.board.showFound(state.found);
  }
}
