import { packager } from '@electron/packager';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
const directory = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const output = path.resolve(directory, '../build/electron');
await packager({
  dir: directory, out: output, name: 'Project Y Launcher', executableName: 'Project Y Launcher',
  platform: 'win32', arch: 'x64', electronVersion: '45.0.0', appVersion: '0.2.0', buildVersion: '0.2.0',
  overwrite: true, asar: true, prune: true,
  icon: path.join(directory, 'renderer/assets/app.ico'),
  extraResource: [path.join(directory, 'backend')],
  ignore: [/^\/backend(?:\/|$)/, /^\/test(?:\/|$)/, /^\/scripts(?:\/|$)/, /^\/dist(?:\/|$)/],
  win32metadata: { CompanyName: 'Project Y', FileDescription: 'Project Y Launcher', ProductName: 'Project Y Launcher' },
});
