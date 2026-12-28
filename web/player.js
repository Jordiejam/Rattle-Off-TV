/** Who this browser is playing as, remembered between visits. `?player=2` gives one browser several players. */
const slot = new URLSearchParams(location.search).get("player") ?? "";

export const memory = {
  get: (key) => localStorage.getItem(key + slot),
  set: (key, value) => localStorage.setItem(key + slot, value),
  forget: (key) => localStorage.removeItem(key + slot),
};

/** Takes this player's place in the game, or a new one if they haven't got one. */
export const joinAs = (connection) => connection.send("join", { name: memory.get("name") ?? "", token: memory.get("token") });

/** Links between the pages have to say which player they're for. */
export const keepPlayer = () => document.querySelectorAll('a[href^="/"]').forEach((link) => (link.search = location.search));
