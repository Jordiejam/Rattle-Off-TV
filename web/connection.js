const RETRY_AFTER = 1000;
const STALE_AFTER = 3000;

/** A live link to the game that repairs itself, since phones drop it whenever they lock. */
export class Connection {
  constructor(query, { onOpen = () => {}, onUpdate, onStatus = () => {} }) {
    this.url = `${location.protocol === "https:" ? "wss" : "ws"}://${location.host}/screen${query}`;
    this.onOpen = onOpen;
    this.onUpdate = onUpdate;
    this.onStatus = onStatus;
    this.connect();
    document.addEventListener("visibilitychange", () => this.checkAfterSleep());
  }

  connect() {
    clearTimeout(this.retry);
    const socket = new WebSocket(this.url);
    this.socket = socket;
    socket.onopen = () => {
      this.onStatus(true);
      this.onOpen();
    };
    socket.onmessage = (event) => this.socket === socket && this.onUpdate(JSON.parse(event.data));
    socket.onclose = () => {
      if (this.socket !== socket) return;
      this.onStatus(false);
      this.retry = setTimeout(() => this.connect(), RETRY_AFTER);
    };
  }

  /** A phone that slept can hold a socket that looks open but is dead, so start afresh. */
  checkAfterSleep() {
    if (document.hidden) {
      this.hiddenAt = Date.now();
    } else if (this.socket.readyState > WebSocket.OPEN || Date.now() - this.hiddenAt > STALE_AFTER) {
      this.restart();
    }
  }

  restart() {
    const old = this.socket;
    this.connect();
    old.close();
  }

  send(type, details = {}) {
    if (this.socket.readyState === WebSocket.OPEN) this.socket.send(JSON.stringify({ type, ...details }));
  }
}
