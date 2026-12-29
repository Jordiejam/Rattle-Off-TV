import { colourOf, el, guessReply } from "./ui.js";

const POTATO = `<svg class="potato" viewBox="0 0 120 100" aria-hidden="true"><path d="M18 58C10 34 34 10 62 12c30 2 50 22 44 46-5 22-28 32-50 30-20-1-33-12-38-30Z" fill="#c98f4e"/>
  <path d="M30 40c6-12 18-18 30-18" stroke="#e5b67a" stroke-width="6" stroke-linecap="round" fill="none"/>
  <g fill="#8a5a28"><ellipse cx="52" cy="48" rx="4" ry="3"/><ellipse cx="80" cy="38" rx="4" ry="3"/><ellipse cx="74" cy="66" rx="4" ry="3"/><ellipse cx="40" cy="66" rx="3" ry="2.5"/></g></svg>`;
const HEART = `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 21C5 15 2 12 2 8a5 5 0 0 1 10-1.5A5 5 0 0 1 22 8c0 4-3 7-10 13Z"/></svg>`;
const LIVES = 2;

export const secondsText = (left) => String(Math.ceil(left / 1000));

/** A heart for each life, hollow once it's lost. */
export function hearts(lives) {
  const node = el("span", { className: "hearts", innerHTML: HEART.repeat(LIVES), role: "img", ariaLabel: `${lives} ${lives === 1 ? "life" : "lives"} left` });
  [...node.children].forEach((heart, index) => heart.classList.toggle("gone", index >= lives));
  return node;
}

/** Whoever has lost a life since the `previous` state, if anyone. */
export const lostLife = (previous, state) => state.players.find(({ id }) => state.potato.lives[id] < previous?.potato?.lives[id]);

/** The TV during hot potato: everyone's lives and points, who has the potato, and what's been said. */
export class PotatoTable {
  constructor(holder) {
    this.seats = el("ul", { className: "seats" });
    this.title = el("h3");
    this.typed = el("span");
    this.reply = el("strong");
    this.news = el("p", { className: "news quiet" });
    this.clock = el("p", { className: "clock" });
    this.said = el("ul");
    this.now = el("div", { className: "now", innerHTML: POTATO });
    this.now.append(el("div", {}, this.title, el("p", { className: "typing" }, this.typed, this.reply), this.news), this.clock);
    holder.append(this.seats, this.now, el("div", { className: "said" }, el("h4", { textContent: "Already said" }), this.said));
  }

  show(previous, state) {
    const { potato, players } = state;
    const holding = players.find(({ id }) => id === potato.holder);
    if (previous?.potato?.turn !== potato.turn) {
      this.clear();
      this.news.textContent = newsOf(previous, state);
    }
    this.seats.classList.toggle("crowded", players.length > 4);
    this.seats.replaceChildren(...players.map((player) => {
      const lives = potato.lives[player.id];
      const seat = el("li", { className: player === holding ? "on" : lives ? "" : "out" },
        el("b", { textContent: player.name }), el("strong", { textContent: player.score }),
        lives ? hearts(lives) : el("span", { className: "quiet", textContent: lives === 0 ? "Out" : "Next game" }));
      seat.style.setProperty("--colour", colourOf(player));
      return seat;
    }));
    this.now.style.setProperty("--colour", colourOf(holding));
    this.title.textContent = `${holding.name} has the potato`;
    this.said.replaceChildren(...potato.said.map((answer) => el("li", { textContent: answer })));
  }

  /** What the holder is typing. */
  showGuess(update) {
    // The phone empties its box after an answer, which shouldn't take the reply away.
    if (!update.text.trim() && this.reply.textContent) return;
    this.typed.textContent = update.text;
    this.reply.textContent = update.outcome !== "miss" || update.entry === "enter" ? guessReply(update, true) : "";
    this.reply.className = update.outcome;
  }

  clear() {
    this.typed.textContent = this.reply.textContent = this.news.textContent = "";
  }
}

/** How the last turn went. */
function newsOf(previous, state) {
  if (!previous?.potato || previous.phase !== "playing") return "";
  const loser = lostLife(previous, state);
  if (loser) return state.potato.lives[loser.id] ? `${loser.name} ran out of time and lost a life` : `${loser.name} is out`;
  const before = previous.players.find(({ id }) => id === previous.potato.holder);
  const points = state.players.find(({ id }) => id === before.id).score - before.score;
  return state.potato.saidCount > previous.potato.saidCount ? `${before.name} got ${points} for ${state.potato.said[0]}` : "";
}

/** The phone during hot potato. It keeps its height, so the box stays put as turns come and go. */
export class PotatoTurn {
  constructor(holder, said) {
    this.holder = holder;
    this.said = said.querySelector("ul");
    this.title = el("h2");
    holder.innerHTML = POTATO;
    holder.append(this.title);
  }

  show({ potato, players }, me) {
    this.holder.classList.toggle("mine", potato.holder === me);
    const holding = players.find(({ id }) => id === potato.holder);
    this.title.textContent = potato.lives[me] === 0 ? "You’re out" : potato.holder === me ? "Your turn!" : `${potato.next === me ? "You’re next after" : "Potato:"} ${holding.name}`;
    this.said.replaceChildren(...potato.said.map((answer) => el("li", { textContent: answer })));
  }
}
