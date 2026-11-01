import { app, BrowserWindow, ipcMain, dialog, shell } from 'electron';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { Backend } from './backend.mjs';

const directory = path.dirname(fileURLToPath(import.meta.url));
const rendererFile = path.join(directory, 'renderer', 'index.html');
const rendererURL = pathToFileURL(rendererFile).href;
let window, backend, quitting = false;
app.setPath('userData', path.join(app.getPath('appData'), 'ProjectYLauncher'));
if (!app.requestSingleInstanceLock()) app.quit();
else {
  app.on('second-instance', () => { if (window) { if (window.isMinimized()) window.restore(); window.focus(); } });
  await app.whenReady();
  app.setAppUserModelId('dev.projecty.launcher');
  window = new BrowserWindow({
    width: 1280, height: 840, minWidth: 1080, minHeight: 740, backgroundColor: '#101316',
    title: 'Project Y Launcher', frame: false, show: false, autoHideMenuBar: true,
    icon: path.join(directory, 'renderer/assets/app.ico'),
    webPreferences: { preload: path.join(directory, 'preload.cjs'), nodeIntegration: false, contextIsolation: true, sandbox: true, webSecurity: true, webviewTag: false, spellcheck: false, devTools: !app.isPackaged },
  });
  window.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  window.webContents.on('will-navigate', event => event.preventDefault());
  window.webContents.session.setPermissionRequestHandler((_contents, _permission, callback) => callback(false));
  window.webContents.session.setPermissionCheckHandler(() => false);
  window.webContents.session.on('will-download', event => event.preventDefault());
  backend = new Backend(app.isPackaged ? path.join(process.resourcesPath, 'backend') : path.join(directory, 'backend'));
  backend.on('event', event => {
    if (window && !window.isDestroyed()) window.webContents.send('launcher:event', event);
    if (event.type === 'quit') { quitting = true; app.quit(); }
  });
  function trusted(event) { return event.sender === window.webContents && event.senderFrame === window.webContents.mainFrame && event.senderFrame.url === rendererURL; }
  ipcMain.handle('launcher:command', (event, { action, payload } = {}) => { if (!trusted(event)) throw new Error('Недопустимый отправитель'); return backend.command(action, payload); });
  ipcMain.handle('launcher:snapshot', event => { if (!trusted(event)) throw new Error('Недопустимый отправитель'); if (backend.closed) throw new Error('Не удалось запустить встроенное ядро лаунчера'); return backend.snapshot; });
  ipcMain.handle('launcher:folder', async event => {
    if (!trusted(event) || backend.snapshot?.busy) return null;
    const result = await dialog.showOpenDialog(window, { title: 'Папка Project Y', properties: ['openDirectory', 'createDirectory'] });
    return result.canceled ? null : result.filePaths[0];
  });
  ipcMain.handle('launcher:open-folder', async event => {
    if (!trusted(event)) return;
    const selected = backend.snapshot?.settings?.dataDirectory;
    if (selected && path.isAbsolute(selected)) { const error = await shell.openPath(selected); if (error) throw new Error('Папка ещё не создана. Сначала установите игру.'); }
  });
  ipcMain.on('launcher:window', (event, action) => {
    if (!trusted(event)) return;
    if (action === 'minimize') window.minimize();
    else if (action === 'maximize') window.isMaximized() ? window.unmaximize() : window.maximize();
    else if (action === 'close') window.close();
  });
  window.on('close', event => {
    if (!quitting && backend.snapshot?.busy && !backend.snapshot?.playing) {
      const choice = dialog.showMessageBoxSync(window, { type: 'question', title: 'Завершить операцию?', message: 'Загрузка будет остановлена. Проверенные файлы сохранятся для продолжения.', buttons: ['Продолжить загрузку', 'Закрыть лаунчер'], defaultId: 0, cancelId: 0 });
      if (choice === 0) { event.preventDefault(); return; }
    }
    quitting = true; backend.detach();
  });
  window.once('ready-to-show', () => window.show());
  await window.loadFile(rendererFile);
  app.on('window-all-closed', () => app.quit());
}
