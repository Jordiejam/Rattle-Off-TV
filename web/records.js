import { $, clockText, el, placeRow, pointsText, tableSection, triesText } from "./ui.js";

/** Opens the page of everything this player has scored in, with what they got in teams kept apart. */
export function showMyRecords(records, isTeam) {
  $("records-title").textContent = isTeam ? "Our records" : "My records";
  $("records-list").replaceChildren(...(records.length ? records.map((record) => section(record, isTeam)) : [el("p", { className: "quiet", textContent: "Finish a round with a timer and it’ll show here." })]));
  if (!$("records").open) $("records").showModal();
  $("records").scrollTo(0, 0);
}

function section({ title, setup, most, own, tries, teams }, isTeam) {
  const best = Math.max(own?.score ?? 0, ...teams.map(({ score }) => score));
  const row = (name, { score, millis }, ...more) => placeRow({
    place: "",
    name,
    note: [clockText(millis), ...more].join(", "),
    score: most ? `${score} / ${most}` : pointsText(score),
    colour: "var(--accent)",
    progress: score / (most ?? best),
  });
  return tableSection(setup.clues ? title : `${title} (no clues)`, [
    ...(own ? [row(isTeam ? "Our best" : "My best", own, triesText(tries))] : []),
    ...teams.map((team) => row(`With ${team.name}`, team)),
  ]);
}
