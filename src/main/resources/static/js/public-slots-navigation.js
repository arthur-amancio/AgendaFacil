/* Progressive enhancement: GET and native fragment links work without this script. */
(() => {
  const jumpToSlots = () => {
    if (location.hash !== '#horarios-disponiveis') return;
    const target = document.getElementById('horarios-disponiveis');
    if (!target) return;
    // Focus only when the URL explicitly requests this section; do not use smooth motion.
    requestAnimationFrame(() => {
      if (location.hash !== '#horarios-disponiveis') return;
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
