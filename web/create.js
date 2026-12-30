import { Connection } from "./connection.js";
import { joinAs, keepPlayer, memory } from "./player.js";
import { applyTheme, followDevice } from "./theme.js";
import { $, el } from "./ui.js";

followDevice();
keepPlayer();

const instructions = (topic) => `Make a "name them all" quiz about: ${topic}

Players see the numbered blanks, with an optional hint beside each one, and type as many answers as they can before time runs out.

Reply with only JSON in exactly this format:
{
  "title": "Short title",
  "category": "One or two words, such as Sport",
  "subcategory": "A narrower group within the category, such as NBA",
  "difficulty": "easy, medium or hard",
  "seconds": 600,
  "answerLabel": "What each answer is, such as Player or Country",
  "hintLabel": "What the hints show, such as Points per game",
  "source": "Where the facts came from, and the date they were correct",
  "slots": [
    { "answer": "LeBron James", "accept": ["LeBron", "James"], "hint": "27.0" }
  ]
}

Rules:
- Look the facts up in a reliable source if you can. Never guess: if you can't find something, make the list shorter.
- Put the answers in ranked order if there is a ranking, otherwise alphabetical.
- "accept" is for other names people would reasonably type: surnames, nicknames, abbreviations. Capitals, accents, punctuation and small typos are already handled.
- If people on the list share a surname, accept it for each of them, and typing it will fill them all. Never accept any other name that would fit two answers.
- "hint" must not give the answer away. Leave out "hint" and "hintLabel" if there is nothing useful to show.
- Leave out "subcategory" if the category is narrow enough already.
- "difficulty" is how hard it would be for most people to get most of the answers.
- Allow about 6 seconds per answer, between 60 and 1200 seconds overall.
- At most 300 answers.`;

/** The modern clipboard only works on secure pages, and a TV on your Wi-Fi isn't one. */
function copy(text) {
  const box = el("textarea", { value: text, readOnly: true });
  document.body.append(box);
  box.select();
  const copied = document.execCommand("copy");
  box.remove();
  return copied;
}

$("ask").onsubmit = (event) => {
  event.preventDefault();
  const text = instructions($("topic").value.trim());
  if (copy(text)) {
    $("copied").textContent = "Copied. Now paste it into an AI chat.";
  } else {
    $("copied").replaceChildren("Couldn't copy, so select and copy this:", el("textarea", { value: text, rows: 8, readOnly: true }));
  }
};

const isZip = (file) => /zip/.test(file.type) || /\.zip$/i.test(file.name);

/** Takes pasted text or a chosen file, and gives a list of replies: one, or one for each pack in a zip. */
async function add(quizzes) {
  try {
    const zipped = typeof quizzes !== "string" && isZip(quizzes);
    // Read first, because a file can fail to open, for example if it's only in the cloud.
    const body = typeof quizzes === "string" ? quizzes : zipped ? await quizzes.arrayBuffer() : await quizzes.text();
    const response = await fetch(zipped ? "/zip" : "/quizzes", {
      method: "POST",
      headers: { "Content-Type": zipped ? "application/zip" : "application/json" },
      body,
    });
    if (!response.ok) throw new Error(await response.text());
    return [await response.json()].flat();
  } catch (error) {
    return [{ problems: [`Couldn't save it: ${error.message}`] }];
  }
}

const describe = ({ title, isPack, total }) => `${title} (${total} ${isPack ? "quiz" : "answer"}${total === 1 ? "" : isPack ? "zes" : "s"})`;

function outcome({ added, ignored = [], problems = [] }) {
  if (problems.length) return [el("ul", { className: "problems" }, ...problems.map((text) => el("li", { textContent: text })))];
  return [
    el("p", { className: "saved", textContent: `Added ${describe(added)}.` }),
    ignored.length ? el("p", { className: "quiet", textContent: `These short names fit more than one answer, so they won't count: ${ignored.join(", ")}` }) : "",
  ];
}

$("save").onsubmit = async (event) => {
  event.preventDefault();
  const [reply] = await add($("reply").value);
  if (reply.added) $("reply").value = "";
  $("outcome").replaceChildren(...outcome(reply));
};

$("packs").onchange = async () => {
  const files = [...$("packs").files];
  $("packs-outcome").replaceChildren();
  for (const file of files) {
    for (const reply of await add(file)) {
      if (reply.problems?.length) $("packs-outcome").append(el("p", { textContent: reply.file || !isZip(file) ? `${reply.file ?? file.name} wasn't added:` : `There was a problem with ${file.name}:` }));
      $("packs-outcome").append(...outcome(reply));
    }
  }
  // So that choosing the same file again still counts as a change.
  $("packs").value = "";
};

// Anyone already playing stays in the game while they're here.
const connection = new Connection("", {
  onOpen: () => memory.get("token") && joinAs(connection),
  onUpdate(update) {
    if (update.type === "theme") applyTheme(update.id);
    if (update.type === "joined") memory.set("token", update.token);
    if (update.type !== "library") return;
    const rows = update.additions.map(row);
    $("mine").replaceChildren(...(rows.length ? rows : [el("li", { className: "quiet", textContent: "Nothing yet." })]));
  },
});

function row(addition) {
  const remove = el("button", { textContent: "Delete" });
  remove.onclick = () => confirm(`Delete ${describe(addition)}?`) && fetch(`/quizzes/${encodeURIComponent(addition.id)}`, { method: "DELETE" });
  return el("li", {}, el("span", { textContent: describe(addition) }), remove);
}
