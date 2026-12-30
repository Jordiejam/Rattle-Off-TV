const DIRECTIONS = { ArrowUp: [0, -1], ArrowDown: [0, 1], ArrowLeft: [-1, 0], ArrowRight: [1, 0] };

/** Remote control: arrows move to the nearest button, OK presses it, Back steps out. */
export class Remote {
  /**
   * `onMove` is called when a different button gets the focus, and `onBack` for Escape.
   * `turnPage` is given 1 for right or -1 for left, and returns whether it used the press.
   */
  constructor({ onMove, onBack, turnPage }) {
    this.onMove = onMove;
    this.turnPage = turnPage;
    addEventListener("keydown", (event) => {
      if (event.key === "Escape") onBack();
      if (!DIRECTIONS[event.key]) return;
      event.preventDefault();
      this.move(DIRECTIONS[event.key]);
    });
  }

  move([dx, dy]) {
    if (dx && this.turnPage(dx)) return this.onMove();
    const buttons = [...document.querySelectorAll("button:enabled")].filter((button) => button.offsetParent);
    const current = document.activeElement;
    if (!buttons.includes(current)) return buttons[0]?.focus();
    const from = current.getBoundingClientRect();
    const distance = (button) => {
      const to = button.getBoundingClientRect();
      const across = (to.left + to.right - from.left - from.right) / 2;
      const down = (to.top + to.bottom - from.top - from.bottom) / 2;
      const ahead = across * dx + down * dy;
      return ahead > 1 ? ahead + 3 * Math.abs(across * dy + down * dx) : Infinity;
    };
    const nearest = buttons.reduce((best, button) => (distance(button) < distance(best) ? button : best), current);
    if (nearest !== current) this.onMove();
    nearest.focus();
    nearest.scrollIntoView({ block: "nearest", behavior: "smooth" });
  }
}
