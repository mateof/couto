import { execFileSync } from 'node:child_process';
import { appendFileSync } from 'node:fs';
import { pathToFileURL } from 'node:url';

const FIRST_VERSION = '0.1.0';
const LEVELS = ['fix', 'minor', 'major'];
const LEVEL_BY_LABEL = {
  'release:major': 'major',
  'release:minor': 'minor',
  'release:fix': 'fix',
  bug: 'fix',
  dependencies: 'fix',
};

const highest = (levels) => levels.reduce((a, b) => (LEVELS.indexOf(b) > LEVELS.indexOf(a) ? b : a));

const parse = (version) => version.split('.').map(Number);

const compare = (a, b) => {
  const left = parse(a);
  const right = parse(b);
  const index = left.findIndex((part, i) => part !== right[i]);
  return index === -1 ? 0 : left[index] - right[index];
};

export function latestVersion(tags) {
  return tags
    .filter((tag) => /^v\d+\.\d+\.\d+$/.test(tag))
    .map((tag) => tag.slice(1))
    .sort(compare)
    .at(-1);
}

export function levelOf(labels) {
  const levels = labels.map((label) => LEVEL_BY_LABEL[label]).filter(Boolean);
  return levels.length > 0 ? highest(levels) : 'minor';
}

export function bump(version, level) {
  const [major, minor, fix] = parse(version);
  if (level === 'major') return `${major + 1}.0.0`;
  if (level === 'minor') return `${major}.${minor + 1}.0`;
  return `${major}.${minor}.${fix + 1}`;
}

export function versionCode(version) {
  const [major, minor, fix] = parse(version);
  if (minor > 999 || fix > 999) {
    throw new Error(`${version}: minor and fix cannot go above 999`);
  }
  return major * 1_000_000 + minor * 1_000 + fix;
}

export function nextLevel(pullsByCommit, baseBranch) {
  const levels = pullsByCommit.map((pulls) => {
    const merged = pulls.filter((pull) => pull.merged_at && pull.base.ref === baseBranch);
    return merged.length > 0
      ? highest(merged.map((pull) => levelOf(pull.labels.map((label) => label.name))))
      : 'minor';
  });
  return highest(levels);
}

const git = (...args) =>
  execFileSync('git', args, { encoding: 'utf8' }).split('\n').filter(Boolean);

async function associatedPulls(repository, sha, token) {
  const url = `https://api.github.com/repos/${repository}/commits/${sha}/pulls?per_page=100`;
  const response = await fetch(url, {
    headers: { accept: 'application/vnd.github+json', authorization: `Bearer ${token}` },
  });
  if (!response.ok) {
    throw new Error(`Could not read the pull requests of ${sha}: HTTP ${response.status}`);
  }
  return response.json();
}

async function plan({ repository, baseBranch, token }) {
  const previous = latestVersion(git('tag', '--list', 'v*'));
  if (!previous) return FIRST_VERSION;

  const commits = git('rev-list', `v${previous}..HEAD`);
  if (commits.length === 0) return null;

  const pullsByCommit = [];
  for (const sha of commits) {
    pullsByCommit.push(await associatedPulls(repository, sha, token));
  }
  return bump(previous, nextLevel(pullsByCommit, baseBranch));
}

async function main() {
  const version = await plan({
    repository: process.env.GITHUB_REPOSITORY,
    baseBranch: process.env.GITHUB_REF_NAME,
    token: process.env.GITHUB_TOKEN,
  });
  const outputs = version
    ? [`version=${version}`, `version_code=${versionCode(version)}`]
    : ['version='];
  console.log(outputs.join('\n'));
  if (process.env.GITHUB_OUTPUT) {
    appendFileSync(process.env.GITHUB_OUTPUT, `${outputs.join('\n')}\n`);
  }
}

if (import.meta.url === pathToFileURL(process.argv[1]).href) {
  await main();
}
