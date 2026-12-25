import { spawn } from 'node:child_process';
import { join } from 'node:path';

export function runPython(script, extraEnv = {}) {
  const python = process.env.SIRIUS_PYTHON || join(import.meta.dirname, '.venv',
    process.platform === 'win32' ? 'Scripts/python.exe' : 'bin/python');
  const env = {};
  for (const key of ['PATH', 'SystemRoot', 'TEMP', 'TMP', 'HOME', 'USERPROFILE', 'LOCALAPPDATA']) {
    if (process.env[key]) env[key] = process.env[key];
  }
  return spawn(python, ['-X', 'utf8', '-u', script], {
    cwd: import.meta.dirname, windowsHide: true, env: { ...env, ...extraEnv },
  });
}
