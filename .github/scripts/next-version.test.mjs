import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { test } from 'node:test';
import { bump, latestVersion, levelOf, nextLevel, versionCode } from './next-version.mjs';

const script = fileURLToPath(new URL('./next-version.mjs', import.meta.url));

const pull = (labels, overrides = {}) => ({
  merged_at: '2026-01-01T00:00:00Z',
  base: { ref: 'main' },
  labels: labels.map((name) => ({ name })),
  ...overrides,
});

test('the latest version is chosen by number and not alphabetically', () => {
  assert.equal(latestVersion(['v0.9.0', 'v0.10.0', 'v0.2.11']), '0.10.0');
});

test('tags that are not a full version are ignored', () => {
  assert.equal(latestVersion(['v2', 'v1.0.0-beta', 'vnext', 'v0.3.1']), '0.3.1');
  assert.equal(latestVersion(['vnext']), undefined);
});

test('release labels decide the level', () => {
  assert.equal(levelOf(['release:major']), 'major');
  assert.equal(levelOf(['release:minor']), 'minor');
  assert.equal(levelOf(['release:fix']), 'fix');
});

test('bug and dependencies count as fix', () => {
  assert.equal(levelOf(['bug']), 'fix');
  assert.equal(levelOf(['dependencies']), 'fix');
});

test('without known labels the level is minor', () => {
  assert.equal(levelOf([]), 'minor');
  assert.equal(levelOf(['documentation']), 'minor');
});

test('the highest label of a pull request wins', () => {
  assert.equal(levelOf(['bug', 'release:major']), 'major');
});

test('each level resets the parts below it', () => {
  assert.equal(bump('1.2.3', 'major'), '2.0.0');
  assert.equal(bump('1.2.3', 'minor'), '1.3.0');
  assert.equal(bump('1.2.3', 'fix'), '1.2.4');
});

test('the version code grows with the version and rejects parts above 999', () => {
  assert.equal(versionCode('0.1.0'), 1_000);
  assert.equal(versionCode('2.13.7'), 2_013_007);
  assert.throws(() => versionCode('1.1000.0'), /999/);
  assert.throws(() => versionCode('1.0.1000'), /999/);
});

test('several merges in one release use the highest level among them', () => {
  assert.equal(nextLevel([[pull(['bug'])], [pull(['release:major'])]], 'main'), 'major');
  assert.equal(nextLevel([[pull(['bug'])], [pull(['dependencies'])]], 'main'), 'fix');
});

test('a commit without a merged pull request to the base branch counts as minor', () => {
  assert.equal(nextLevel([[]], 'main'), 'minor');
  assert.equal(nextLevel([[pull(['bug'], { merged_at: null })]], 'main'), 'minor');
  assert.equal(nextLevel([[pull(['release:major'], { base: { ref: 'other' } })]], 'main'), 'minor');
});

test('the script starts at 0.1.0 and stays silent when there is nothing new', (t) => {
  const repository = mkdtempSync(join(tmpdir(), 'next-version-'));
  t.after(() => rmSync(repository, { recursive: true }));
  const git = (...args) => execFileSync('git', args, { cwd: repository });
  const run = () =>
    execFileSync(process.execPath, [script], {
      cwd: repository,
      encoding: 'utf8',
      env: { ...process.env, GITHUB_OUTPUT: '' },
    });

  git('init', '--quiet');
  git(
    '-c', 'user.name=test', '-c', 'user.email=test@example.org', '-c', 'commit.gpgsign=false',
    'commit', '--quiet', '--allow-empty', '-m', 'first',
  );
  assert.equal(run(), 'version=0.1.0\nversion_code=1000\n');

  git('-c', 'tag.gpgsign=false', 'tag', 'v0.1.0');
  assert.equal(run(), 'version=\n');
});
