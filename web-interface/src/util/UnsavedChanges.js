/*
 * Back and Forward have moved in the history when a page learns of it. This listener has to be registered before
 * the one of the router, which is why index.js imports this file first.
 */
let question = null;
let here = null;
let returning = false;

const index = () => window.history.state && Number.isInteger(window.history.state.idx) ? window.history.state.idx : null;

window.addEventListener("popstate", (e) => {
  if (returning) {
    returning = false;
    e.stopImmediatePropagation();
    return;
  }

  if (question !== null && !confirm(question)) {
    const there = index();
    e.stopImmediatePropagation();
    returning = true;
    window.history.go(here !== null && there !== null && there !== here ? here - there : 1);
  }
});

export function askBeforeLeaving(text) {
  question = text;
  here = index();

  return () => {
    question = null;
  };
}
