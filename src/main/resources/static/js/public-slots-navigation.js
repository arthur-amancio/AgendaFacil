/* Progressive enhancement: GET and native fragment links work without this script. */
(() => {
  const jumpToSlots = () => {
    if (location.hash !== '#horarios-disponiveis') return;
    const target = document.getElementById('horarios-disponiveis');
    if (!target) return;
    // Focus only when the URL explicitly requests this section; do not use smooth motion.
    requestAnimationFrame(() => {
      if (location.hash !== '#horarios-disponiveis') return;
      // User focus has priority over a delayed fragment adjustment (including text entry
      // immediately after a validation error). Never steal focus from another control.
      const active = document.activeElement;
      if (active && active !== document.body && active !== document.documentElement && active !== target) return;
      target.focus({ preventScroll: true });
      target.scrollIntoView({ block: 'start', inline: 'nearest', behavior: 'instant' });
    });
  };

  // Defer to pageshow so native navigation, CSS and the final page layout have settled.
  window.addEventListener('pageshow', event => {
    if (!event.persisted && performance.getEntriesByType('navigation')[0]?.type !== 'back_forward') jumpToSlots();
  });
  window.addEventListener('hashchange', jumpToSlots);
})();
