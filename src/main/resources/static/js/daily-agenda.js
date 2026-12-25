(() => {
  const agenda = document.getElementById('daily-agenda');
  if (!agenda) return;

  // Full-page date links retain the chosen date in the URL and land on the
  // agenda itself, so a changed day never leaves the barber at the page top.
  if (window.location.hash === '#daily-agenda') {
    agenda.focus({ preventScroll: true });
    agenda.scrollIntoView({ block: 'start' });
  }

  document.querySelectorAll('.daily-navigation a[href*="/panel"]').forEach((link) => {
    const url = new URL(link.href, window.location.origin);
    if (url.pathname === '/panel' && link.textContent.trim()) {
      url.hash = 'daily-agenda';
      link.href = `${url.pathname}${url.search}${url.hash}`;
    }
  });
})();
