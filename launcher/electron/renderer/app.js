const api = window.projecty;
const $ = id => document.getElementById(id);
let state = null, fatal = false, checked = '', toastTimer, terminal = null;
const labels = { check: 'Проверяем обновления', install: 'Устанавливаем Project Y', repair: 'Восстанавливаем игру', verify: 'Проверяем файлы', login: 'Вход через браузер', play: 'Подготавливаем запуск', settings: 'Сохраняем настройки', logout: 'Выходим из аккаунта', 'app-check': 'Проверяем лаунчер', 'app-install': 'Запускаем установщик' };
function toast(message, error = false) {
  $('toast').textContent = message; $('toast').classList.toggle('error', error); $('toast').hidden = false;
  clearTimeout(toastTimer); toastTimer = setTimeout(() => $('toast').hidden = true, error ? 12000 : 5500);
}
function status(title, detail = '') { $('status').textContent = title; $('status-detail').textContent = detail; }
async function command(action, payload = {}) {
  try { if (action !== 'cancel') { terminal = null; status(labels[action] || 'Подождите…'); } await api.command(action, payload); }
  catch (error) { status('Не удалось завершить операцию', error.message); toast(error.message, true); }
}
function navigate(page) {
  document.querySelectorAll('.page').forEach(section => section.hidden = section.id !== page);
  document.querySelectorAll('[data-page]').forEach(button => { const active = button.dataset.page === page; button.classList.toggle('active', active); if (active) button.setAttribute('aria-current', 'page'); else button.removeAttribute('aria-current'); });
  $('page-title').textContent = { 'game-page': 'Игра', 'news-page': 'Обновления', 'settings-page': 'Настройки' }[page];
}
function render(value) {
  state = value; if (!state) return;
  const { installed, available, busy, playing, settings, configured } = state;
  const update = installed && available && installed.id !== available.id;
  document.body.classList.toggle('working', busy);
  $('primary-label').textContent = installed ? update ? 'Обновить игру' : 'Играть' : 'Установить игру';
  $('primary').disabled = fatal || busy || (!installed && !configured);
  $('primary').title = !installed && !configured ? 'Издатель ещё не подключил канал загрузки' : '';
  $('cancel').hidden = !busy || playing;
  $('account').disabled = fatal || busy || !state.authConfigured;
  $('account').title = state.authConfigured ? '' : 'Издатель ещё не подключил вход Microsoft';
  $('account-name').textContent = state.account || (state.hasSession ? 'Аккаунт Microsoft' : 'Войти в Microsoft');
  $('account-description').textContent = state.account ? 'Minecraft Java Edition' : 'Вход для запуска игры';
  $('channel-tag').textContent = settings.channel.toUpperCase();
  $('launcher-version').textContent = state.version;
  const map = (available || installed)?.map;
  $('map-name').textContent = map ? `${map.id} · ${map.version}` : 'Project Y';
  if (document.activeElement !== $('data-directory')) $('data-directory').value = settings.dataDirectory;
  if (document.activeElement !== $('memory')) $('memory').value = settings.memoryMb;
  $('memory-label').textContent = `${Number($('memory').value) / 1024} ГБ`;
  if (document.activeElement !== $('channel')) $('channel').value = settings.channel;
  document.querySelectorAll('#settings-form input, #settings-form button, #settings-form select, [data-command], #app-update, #check, #choose-folder').forEach(element => element.disabled = fatal || busy);
  $('check').disabled = fatal || busy || !configured;
  document.querySelectorAll('[data-command="check"]').forEach(element => element.disabled = fatal || busy || !configured);
  $('app-update').querySelector('span').textContent = state.appUpdate ? `Установить ${state.appUpdate}` : 'Обновить лаунчер';
  if (available) {
    $('release-id').textContent = available.id; $('release-title').textContent = available.title;
    $('release-notes').textContent = available.notes; $('release-map').textContent = `Карта ${available.map.id} · ${available.map.version}`;
  } else {
    $('release-id').textContent = 'ОЖИДАНИЕ ВЫПУСКА'; $('release-title').textContent = 'Выпуски появятся здесь';
    $('release-notes').textContent = configured ? 'Проверьте обновления, чтобы получить информацию о доступном выпуске.' : 'Издатель ещё не подключил канал загрузки. После подключения здесь появятся доступная версия и список изменений.';
    $('release-map').textContent = '';
  }
  if (!busy) {
    $('progress').hidden = true;
    if (fatal) status('Ядро лаунчера недоступно', 'Проверьте комплект файлов приложения');
    else if (terminal) status(terminal.title, terminal.detail);
    else if (installed) status(update ? 'Доступна новая версия' : 'Можно готовиться к вылазке', `${installed.title} · Minecraft ${installed.minecraft}`);
    else status(configured ? 'Всё начинается с первой вылазки' : 'Канал загрузки ещё не подключён', configured ? 'Установите игру — лаунчер подготовит все файлы' : 'Ожидаем настройки издателя. Скачивание пока недоступно.');
  }
  const key = `${settings.channel}:${settings.dataDirectory}`;
  if (configured && !busy && checked !== key) { checked = key; command('check'); }
}
api.subscribe(event => {
  if (event.type === 'snapshot') render(event.data);
  else if (event.type === 'progress') {
    const p = event.data; status(p.phase, p.detail);
    $('progress').hidden = false;
    if (p.total > 0) { $('progress').value = p.done / p.total; $('progress').setAttribute('aria-valuetext', `${Math.round(p.done / p.total * 100)}%`); }
    else $('progress').removeAttribute('value');
    if (p.phase === 'Загрузка игры') $('status-detail').textContent = `${Math.floor(p.done / 1048576)} / ${Math.floor(p.total / 1048576)} МБ · ${p.detail}`;
  } else if (event.type === 'error') { terminal = { title: 'Не удалось завершить операцию', detail: event.data }; status(terminal.title, terminal.detail); toast(event.data, true); }
  else if (event.type === 'notice' || event.type === 'cancelled') { terminal = { title: event.data, detail: '' }; status(event.data); toast(event.data); }
  else if (event.type === 'backend-exit') { fatal = true; if (state) render({ ...state, busy: false }); else status('Ядро лаунчера недоступно', 'Проверьте комплект файлов приложения'); }
});
document.querySelectorAll('[data-window]').forEach(button => button.addEventListener('click', () => api.window(button.dataset.window)));
document.querySelectorAll('[data-page]').forEach(button => button.addEventListener('click', () => navigate(button.dataset.page)));
document.querySelectorAll('[data-command]').forEach(button => button.addEventListener('click', () => command(button.dataset.command)));
$('show-news').addEventListener('click', () => navigate('news-page'));
$('account').addEventListener('click', () => command('login'));
$('check').addEventListener('click', () => command('check'));
$('cancel').addEventListener('click', () => command('cancel'));
$('primary').addEventListener('click', () => { if (!state) return; command(!state.installed || (state.available && state.available.id !== state.installed.id) ? 'install' : state.hasSession ? 'play' : 'login'); });
$('memory').addEventListener('input', () => $('memory-label').textContent = `${Number($('memory').value) / 1024} ГБ`);
$('choose-folder').addEventListener('click', async () => { try { const folder = await api.chooseFolder(); if (folder) $('data-directory').value = folder; } catch (error) { toast(error.message, true); } });
$('open-folder').addEventListener('click', () => api.openFolder().catch(error => toast(error.message, true)));
$('app-update').addEventListener('click', () => command(state?.appUpdate ? 'app-install' : 'app-check'));
$('settings-form').addEventListener('submit', event => { event.preventDefault(); command('settings', { dataDirectory: $('data-directory').value.trim(), memoryMb: Number($('memory').value), channel: $('channel').value }); });
api.snapshot().then(value => { if (value) render(value); }).catch(error => { fatal = true; status('Ядро лаунчера недоступно', error.message); toast(error.message, true); });
