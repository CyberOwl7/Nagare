#!/usr/bin/env node
// Session helper for repos where several sessions work in parallel, one branch each. Node, no dependencies.
//   start                                               restart the branch if its PR merged, fetch, print notes
//   save [--default] [--tag <tag>] "<message>" [paths]  stage paths, commit, push, open the branch's PR if none, list files left uncommitted
//   sync                                                merge in the latest default branch (ship runs it)
//   ship [--no-merge] "<title>" ["<description>"]        sync, push, open the PR, merge it, return to the default branch
'use strict';
const fs = require('fs');
const path = require('path');
const { spawnSync } = require('child_process');

const NOTES_FILES = ['NOTES.md', 'HANDOFF.md', 'docs/NOTES.md', 'docs/HANDOFF.md'];
const HANDOFF = 'docs/handoff';
const NOTES_LINES = 40; // `start` prints this much of the shared notes; the rest is read only when needed

function git(...args) {
  const r = spawnSync('git', args, { encoding: 'utf8' });
  return { ok: r.status === 0, code: r.status, out: (r.stdout || '').trim(), err: (r.stderr || '').trim() };
}
function die(msg) { console.error(msg); process.exit(1); }
function must(...args) {
  const r = git(...args);
  if (!r.ok) die(`git ${args[0]} failed:\n${r.err || r.out}`);
  return r.out;
}
const sleep = (s) => Atomics.wait(new Int32Array(new SharedArrayBuffer(4)), 0, 0, s * 1000);
const slug = (b) => b.replace(/[^A-Za-z0-9._-]/g, '-');
const pad = (n) => String(n).padStart(2, '0');
const today = () => { const d = new Date(); return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`; };
const noteSlug = (file) => (path.basename(file).match(/^\d{4}-\d{2}-\d{2}-(.+)\.md$/) || [])[1];
const branch = () => git('branch', '--show-current').out;

const top = git('rev-parse', '--show-toplevel');
if (!top.ok) die('not a git repository');
process.chdir(top.out);

function defaultBranch() {
  const local = git('symbolic-ref', '--short', 'refs/remotes/origin/HEAD').out;
  if (local.startsWith('origin/')) return local.slice('origin/'.length);
  const m = git('ls-remote', '--symref', 'origin', 'HEAD').out.match(/^ref: refs\/heads\/(\S+)\s+HEAD/m);
  return m ? m[1] : die('cannot find the default branch: is origin reachable?');
}

function push(...args) {
  for (let i = 0; ; i++) {
    const r = git('push', '-q', ...args);
    if (r.ok) return;
    if (i === 3 || /rejected|denied|forbidden|403|protected|declined/i.test(r.err)) die(`push failed:\n${r.err}`);
    sleep(2 ** (i + 1));
  }
}

// GitHub deletes merged branches, but a branch can also be deleted without merging (closed PR, cleanup). So a pushed
// branch that is gone from origin restarts only when the merge is confirmed: its last push is in the default branch
// (merge commit / fast-forward), its changes are already in the default branch (squash / rebase merge, checked offline), or
// GitHub lists a merged PR for it. Then only the commits made after the merged state are replayed onto the latest default
// branch. The last push is the upstream ref, or, if something pruned that ref, the commit `save` recorded in
// branch.<name>.kitpushed. Unconfirmed = nothing is rebased; `save` (strict) then stops instead of pushing merged work again.
function restartIfMerged(def, strict) {
  const b = branch();
  if (!b || b === def) return;
  const base = git('rev-parse', '-q', '--verify', '@{u}').out || git('config', `branch.${b}.kitpushed`).out;
  if (!base || !git('cat-file', '-e', `${base}^{commit}`).ok) return; // never pushed
  const ref = git('config', `branch.${b}.merge`).out || `refs/heads/${b}`;
  const r = git('ls-remote', '--exit-code', 'origin', ref);
  if (r.ok && r.out.split('\n').some((l) => l.endsWith(`\t${ref}`))) return;
  if (!r.ok && r.code !== 2) die(`cannot reach origin:\n${r.err}`);
  must('fetch', '-q', 'origin', def);
  const upTo = mergedUpTo(b, base);
  if (!upTo.sha) {
    const msg = `${b} is gone from origin, but ${upTo.why}: nothing was rebased, your commits are kept. ` +
      `If its PR did merge, run \`git rebase --onto origin/${def} <last merged commit>\`; if the branch should come back, run \`git push -u origin HEAD\`. Then save again.`;
    if (strict) die(`Not pushed. ${msg}`);
    console.log(msg);
    return;
  }
  // Forget the old push first, so a retry after a conflict or failed push can't replay merged commits again.
  git('config', '--unset', `branch.${b}.kitpushed`);
  git('branch', '--unset-upstream');
  const rb = git('rebase', '-q', '--autostash', '--onto', 'FETCH_HEAD', upTo.sha);
  if (!rb.ok) die(`Your branch's PR merged. Replaying new commits onto ${def} hit a conflict: resolve it and run \`git rebase --continue\` (don't abort), then save again.\n${rb.err || rb.out}`);
  console.log(`PR merged: restarted ${b} on the latest ${def}, keeping only unmerged commits.`);
}

// { sha } = the commit up to which branch b is merged (base itself, or a merged PR's head), or { why } when that is not confirmed.
function mergedUpTo(b, base) {
  if (git('merge-base', '--is-ancestor', base, 'FETCH_HEAD').ok) return { sha: base };
  // squash / rebase merge, no gh needed: merging the last push into the default branch changes nothing = its changes are already there
  const mt = git('merge-tree', '--write-tree', 'FETCH_HEAD', base);
  if (mt.ok && mt.out.split('\n')[0] === git('rev-parse', 'FETCH_HEAD^{tree}').out) return { sha: base };
  // only this branch's PRs (gh fills in {owner}), so a merge older than the last 100 closed PRs is still found
  const r = gh('api', `repos/{owner}/{repo}/pulls?state=closed&head={owner}:${encodeURIComponent(b)}&per_page=100`, '--jq', '.[] | select(.merged_at != null) | "\\(.head.ref) \\(.head.sha)"');
  if (!r.ok) return { why: `its merge could not be confirmed (gh: ${r.err.split('\n')[0] || 'failed'})` };
  const heads = r.out.split('\n').map((l) => l.split(' ')).filter(([ref, sha]) => ref === b && sha && git('merge-base', '--is-ancestor', sha, 'HEAD').ok).map(([, sha]) => sha);
  const newest = heads.find((sha) => heads.every((o) => git('merge-base', '--is-ancestor', o, sha).ok));
  return newest ? { sha: newest } : { why: 'GitHub lists no merged PR for it (closed without merging, or the branch was deleted)' };
}

// First line of every handoff note on origin, labelled by the branch that owns it ("merged" if on the default branch).
// Copies of other branches' notes, including ones already folded in at a release, are skipped.
function summaries(def, own) {
  const refs = git('for-each-ref', '--format=%(refname:short)', 'refs/remotes/origin').out.split('\n')
    .filter((r) => r.startsWith('origin/') && r !== 'origin/HEAD');
  const onDefault = new Set(git('ls-tree', '-r', '--name-only', `origin/${def}`, '--', HANDOFF).out.split('\n'));
  const lines = [];
  const seen = new Set();
  const grep = refs.length ? git('grep', '-n', '-I', '', ...refs, '--', HANDOFF).out : '';
  for (const line of grep.split('\n')) {
    const m = line.match(/^origin\/([^:]+):([^:]+):1:(.*)$/);
    if (!m) continue;
    const [, ref, file, summary] = m;
    const s = noteSlug(file);
    if (!s || s === own || seen.has(file)) continue;
    const label = onDefault.has(file) ? 'merged' : slug(ref) === s ? ref : null;
    if (!label) continue;
    seen.add(file);
    lines.push(`${label}: ${summary.trim()} (${file})`);
  }
  return lines.length ? lines : ['(none)'];
}

function start() {
  const def = defaultBranch();
  restartIfMerged(def);
  must('fetch', '-q', '--prune', 'origin', '+refs/heads/*:refs/remotes/origin/*');
  const b = branch();
  const own = b && b !== def ? slug(b) : null;
  const out = [`default: ${def}, branch: ${b || '(detached)'}`];
  if (!own) out.push('On the default branch: create a branch before committing.');
  else {
    const frag = `changelog.d/${own}.md`;
    const mine = fs.existsSync(HANDOFF) && fs.readdirSync(HANDOFF).find((f) => noteSlug(f) === own);
    out.push(`fragment: ${frag}${fs.existsSync(frag) ? '' : ' (create with: node scripts/changelog.cjs new)'}`);
    out.push(`note: ${HANDOFF}/${mine || `${today()}-${own}.md (create)`}`);
  }
  const notes = NOTES_FILES.find((f) => fs.existsSync(f));
  if (notes) {
    const lines = fs.readFileSync(notes, 'utf8').trim().split(/\r?\n/);
    out.push('', `=== ${notes} ===`, ...lines.slice(0, NOTES_LINES));
    if (lines.length > NOTES_LINES) out.push(`(${lines.length - NOTES_LINES} more lines in ${notes}: read them only if the task needs them)`);
  }
  out.push('', '=== handoff notes on other branches ===', ...summaries(def, own));
  console.log(out.join('\n'));
}

function save(argv) {
  let allowDefault = false;
  let tag = null;
  const pos = [];
  for (let i = 0; i < argv.length; i++) {
    if (argv[i] === '--default') allowDefault = true;
    else if (argv[i] === '--tag') tag = argv[++i] || die('--tag needs a value');
    else pos.push(argv[i]);
  }
  const [msg, ...paths] = pos;
  if (!msg) die('usage: node scripts/session.cjs save [--default] [--tag <tag>] "<message>" [paths...]');
  const def = defaultBranch();
  const b = branch() || die('detached HEAD: check out a branch first');
  if (b === def && !allowDefault) die(`On ${def}: create a branch first (pass --default only when asked to push to ${def}).`);
  const missing = paths.filter((p) => !fs.existsSync(p) && !git('ls-files', '--', p).out);
  if (missing.length) console.log(`Skipped (no such file): ${missing.join(' ')}`);
  const present = paths.filter((p) => !missing.includes(p));
  if (present.length) must('add', '--', ...present);
  if (!git('diff', '--cached', '--quiet').ok) must('commit', '-q', '-m', msg);
  restartIfMerged(def, true);
  push('-u', 'origin', 'HEAD');
  git('config', `branch.${b}.kitpushed`, must('rev-parse', 'HEAD'));
  if (tag) { must('tag', tag); push('origin', `refs/tags/${tag}`); }
  console.log(`${b} @ ${must('rev-parse', '--short', 'HEAD')}: pushed${tag ? `, tag ${tag}` : ''}`);
  // Every saved branch has a PR: the first save opens it (its message becomes the title), later ones reuse it.
  if (b !== def) {
    const pr = openPr(b, def, msg, []);
    console.log(pr.url ? `PR ${pr.url} ${pr.created ? 'opened' : 'is open'}.` : `PR not opened: ${pr.err}`);
  }
  const left = git('status', '-s').out;
  if (left) console.log(`Not committed (stage what you missed; add the rest to .gitignore):\n${left}`);
}

function sync() {
  const def = defaultBranch();
  must('fetch', '-q', 'origin', def);
  for (let attempt = 0; ; attempt++) {
    const r = git('merge', '-q', '--no-edit', 'FETCH_HEAD');
    if (r.ok) { console.log(`Merged the latest ${def}.`); return; }
    if (attempt || !/untracked working tree files would be overwritten/.test(r.err)) die(`merge failed:\n${r.err || r.out}`);
    // Untracked files identical to the incoming ones (e.g. a hand-copied CLAUDE.md) are safe to remove.
    const blocked = [...r.err.matchAll(/^\t(.+)$/gm)].map((m) => m[1].trim());
    const differ = blocked.filter((f) => git('show', `FETCH_HEAD:${f}`).out !== fs.readFileSync(f, 'utf8').trim());
    if (differ.length) die(`merge blocked by untracked files that differ from ${def}:\n${differ.join('\n')}`);
    blocked.forEach((f) => fs.unlinkSync(f));
  }
}

function gh(...args) {
  const r = spawnSync('gh', args, { encoding: 'utf8' });
  return { ok: r.status === 0, out: (r.stdout || '').trim(), err: (r.stderr || (r.error && r.error.message) || '').trim() };
}

// GitHub's REST API (cloud sessions block GraphQL, which `gh pr` uses). {owner}/{repo} come from the origin remote.
// The branch's open PR, or a new one: { n, url, created } or { err }.
function openPr(b, def, title, desc) {
  // gh fills {owner} only in the path, not in a `head=` query, so filter by branch here: an unrelated open PR must never match.
  const list = gh('api', 'repos/{owner}/{repo}/pulls?state=open&per_page=100', '--jq', '.[] | "\\(.number) \\(.head.ref) \\(.html_url)"');
  if (!list.ok) return { err: list.err.split('\n')[0] || 'gh failed' };
  const open = list.out.split('\n').map((l) => l.split(' ')).find(([, ref]) => ref === b);
  if (open) return { n: open[0], url: open[2], created: false };
  const note = fs.existsSync(HANDOFF) && fs.readdirSync(HANDOFF).find((f) => noteSlug(f) === slug(b));
  const body = [desc.join(' '), note ? `Handoff note: \`${HANDOFF}/${note}\`` : ''].filter(Boolean).join('\n\n') || title;
  const c = gh('api', 'repos/{owner}/{repo}/pulls', '-f', `title=${title}`, '-f', `head=${b}`, '-f', `base=${def}`, '-f', `body=${body}`,
    '--jq', '"\\(.number) \\(.html_url)"');
  if (!c.ok) return { err: c.err.split('\n')[0] || 'gh failed' };
  const [n, url] = c.out.split(' ');
  return { n, url, created: true };
}

function ship(argv) {
  const noMerge = argv.includes('--no-merge');
  const [title, ...desc] = argv.filter((a) => a !== '--no-merge');
  if (!title) die('usage: node scripts/session.cjs ship [--no-merge] "<title>" ["<description>"]');
  const def = defaultBranch();
  const b = branch() || die('detached HEAD: check out a branch first');
  if (b === def) die(`On ${def}: nothing to ship.`);
  if (git('status', '--porcelain', '--untracked-files=no').out) die('Uncommitted changes: save them first.');
  restartIfMerged(def, true);   // as in save: never push already-merged work again to a recreated branch
  sync();
  push('-u', 'origin', 'HEAD');
  git('config', `branch.${b}.kitpushed`, must('rev-parse', 'HEAD'));
  const pr = openPr(b, def, title, desc);
  if (!pr.url) die(`Pushed ${b}, but could not open the PR: ${pr.err}`);
  const { n, url } = pr;
  if (noMerge) { console.log(`PR ${url} is open.`); return; }
  let why = '';
  for (const method of ['squash', 'merge', 'rebase']) { // the first one the repo allows
    const m = gh('api', '-X', 'PUT', `repos/{owner}/{repo}/pulls/${n}/merge`, '-f', `merge_method=${method}`, '--jq', '.sha');
    if (m.ok) {
      must('fetch', '-q', 'origin', `+refs/heads/${def}:refs/remotes/origin/${def}`);
      must('checkout', '-q', '-B', def, `origin/${def}`);
      git('branch', '-D', b);
      git('config', '--remove-section', `branch.${b}`);
      console.log(`Merged ${url}; now on ${def} @ ${must('rev-parse', '--short', 'HEAD')}.`);
      return;
    }
    why = m.err.split('\n')[0];
    if (!/not allowed|405/i.test(m.err)) break;
  }
  die(`PR ${url} is open but not merged: ${why}`);
}

const [cmd, ...rest] = process.argv.slice(2);
if (cmd === 'start') start();
else if (cmd === 'save') save(rest);
else if (cmd === 'sync') sync();
else if (cmd === 'ship') ship(rest);
else die('usage: node scripts/session.cjs start | save [--default] [--tag <tag>] "<message>" [paths...] | sync | ship [--no-merge] "<title>" ["<description>"]');
