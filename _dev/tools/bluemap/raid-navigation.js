// BlueMap loads configured scripts after all map metadata has loaded.
(async () => {
  if (document.getElementById('projecty-locations')) return;
  const response = await fetch('assets/raid-locations.json', { cache: 'no-cache' });
  if (!response.ok) throw new Error(`Raid locations: HTTP ${response.status}`);
  const locations = await response.json();
  const bluemap = window.bluemap;
  const root = document.createElement('div');
  root.id = 'projecty-locations';
  const toggle = document.createElement('button');
  toggle.type = 'button';
  toggle.textContent = 'Локации';
  toggle.setAttribute('aria-expanded', 'false');
  toggle.setAttribute('aria-controls', 'projecty-location-list');
  const list = document.createElement('div');
  list.id = 'projecty-location-list';
  list.hidden = true;
  const status = document.createElement('div');
  status.setAttribute('role', 'status');
  list.append(status);
  const buttons = [];
  const close = () => { list.hidden = true; toggle.setAttribute('aria-expanded', 'false'); };
  toggle.addEventListener('click', () => {
    list.hidden = !list.hidden;
    toggle.setAttribute('aria-expanded', String(!list.hidden));
    for (const [button, location] of buttons) {
      button.setAttribute('aria-current', String(bluemap.mapViewer.map?.data.id === location.id));
    }
  });
  let switching = false;
  for (const location of locations) {
    const button = document.createElement('button');
    button.type = 'button';
    button.textContent = location.label;
    button.disabled = !bluemap.mapsMap.has(location.id);
    buttons.push([button, location]);
    button.addEventListener('click', async () => {
      if (switching) return;
      switching = true;
      status.textContent = '';
      root.setAttribute('aria-busy', 'true');
      try {
        if (location.view) {
          history.replaceState(undefined, '', '#' + location.view);
          if (!await bluemap.loadPageAddress()) throw new Error('Invalid map view: ' + location.view);
        } else {
          await bluemap.switchMap(location.id);
        }
        toggle.textContent = `Локации · ${location.label}`;
        close();
        toggle.focus();
      } catch (error) {
        status.textContent = 'Не удалось открыть локацию. Попробуйте ещё раз.';
        console.error('Raid location switch failed', error);
      } finally {
        switching = false;
        root.removeAttribute('aria-busy');
      }
    });
    list.append(button);
  }
  root.append(toggle, list);
  root.addEventListener('keydown', event => {
    if (event.key === 'Escape') { close(); toggle.focus(); }
  });
  document.addEventListener('pointerdown', event => { if (!root.contains(event.target)) close(); });
  document.body.append(root);
})().catch(error => console.error('Raid navigation failed to load', error));
