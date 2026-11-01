const { contextBridge, ipcRenderer } = require('electron');
contextBridge.exposeInMainWorld('projecty', {
  command: (action, payload = {}) => ipcRenderer.invoke('launcher:command', { action, payload }),
  snapshot: () => ipcRenderer.invoke('launcher:snapshot'),
  chooseFolder: () => ipcRenderer.invoke('launcher:folder'),
  openFolder: () => ipcRenderer.invoke('launcher:open-folder'),
  window: action => ipcRenderer.send('launcher:window', action),
  subscribe: callback => {
    const listener = (_event, data) => callback(data);
    ipcRenderer.on('launcher:event', listener);
    return () => ipcRenderer.removeListener('launcher:event', listener);
  },
});
