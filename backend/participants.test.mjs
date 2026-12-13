import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { createHash } from 'node:crypto';
import { once } from 'node:events';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { DatabaseSync } from 'node:sqlite';
import test from 'node:test';

test('lazy avatars preserve catalog visibility, authentication and the legacy response', { timeout: 15000 }, async t => {
  const dir = mkdtempSync(join(tmpdir(), 'sirius-catalog-'));
  const path = join(dir, 'test.sqlite');
  const server = spawn(process.execPath, ['server.mjs'], {
    cwd: import.meta.dirname, windowsHide: true,
    env: { HOST: '127.0.0.1', PORT: '0', SIRIUS_DB_PATH: path },
  });
  t.after(async () => {
    if (server.exitCode === null && server.signalCode === null) {
      const closed = once(server, 'close');
      server.kill();
      await closed;
    }
    rmSync(dir, { recursive: true, force: true });
  });
  const [line] = await once(server.stdout, 'data');
  const base = line.toString().match(/http:\/\/localhost:(\d+)/)[1];
  const url = `http://127.0.0.1:${base}/api/v1/participants`;
  const db = new DatabaseSync(path);
  const jpeg = Buffer.from([255, 216, 255, 217]);
  const [me, visible, missing, incomplete, deleted] = ['a', 'b', 'c', 'd', 'e'].map(c => c.repeat(32));
  try {
    for (const id of [me, visible, missing, incomplete, deleted]) {
      db.prepare("INSERT INTO users VALUES(?,?,'','','',?,'','')").run(id, id + '@example.org', id === deleted ? 'deleted' : 'active');
      db.prepare(`INSERT INTO profiles(user_id,full_name,avatar_data,completed,updated_at)
        VALUES(?,?,?,?,'')`).run(id, id, id === missing ? null : jpeg, id === incomplete ? 0 : 1);
    }
    db.prepare("INSERT INTO sessions VALUES(?,?,?,'')").run(createHash('sha256').update('test').digest('hex'), me, Date.now() + 60000);
  } finally { db.close(); }
  const auth = { headers: { Authorization: 'Bearer test' } };
  const legacy = await (await fetch(url, auth)).json();
  assert.equal(legacy.participants[0].avatarBase64, jpeg.toString('base64'));
  const result = await (await fetch(url + '?avatars=lazy', auth)).json();
  assert.deepEqual(result.participants.map(p => [p.id, p.hasAvatar]), [[visible, true], [missing, false]]);
  assert.ok(result.participants.every(p => !('avatarBase64' in p)));
  const avatar = id => url + '/' + id + '/avatar';
  assert.equal((await fetch(avatar(visible))).status, 401);
  for (const id of [me, missing, incomplete, deleted]) assert.equal((await fetch(avatar(id), auth)).status, 404);
  const response = await fetch(avatar(visible), auth);
  assert.equal(response.headers.get('content-type'), 'image/jpeg');
  assert.deepEqual(Buffer.from(await response.arrayBuffer()), jpeg);
});
