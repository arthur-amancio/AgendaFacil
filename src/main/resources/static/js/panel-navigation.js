(() => {
  const menu = document.querySelector('.panel-menu-disclosure');
  if (!menu || !window.matchMedia) return;

  const desktop = window.matchMedia('(min-width: 901px)');
  const syncMenu = () => { menu.open = desktop.matches; };
  syncMenu();
  desktop.addEventListener('change', syncMenu);
})();
