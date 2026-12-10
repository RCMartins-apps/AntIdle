# Quiet CI handoff and GitHub auto-merge

The owner prefers blocker/failure/completion updates rather than repeated waiting
messages. Higher-priority platform progress requirements may still apply. GitHub
native auto-merge can remove the need to keep a Codex turn running while CI runs.

## Verified repository settings — 2026-11-12

- Repository: RCMartins-apps/AntIdle; default branch main.
- `allow_auto_merge: true`; squash is the only enabled merge method.
- The active [Main ruleset](https://github.com/RCMartins-apps/AntIdle/rules/27087827)
  targets the default branch with no exclusions. The branch reports protected=true.
- Requires a PR and both `test` and `changes / classify` from GitHub Actions
  (integration 15368), with up-to-date branches required. No bypass actors; the
  current user cannot bypass. Approval count is zero and code-owner/last-push
  approvals are not required. Deletions and force pushes are blocked; linear
  history is required. Repository squash-only settings remain authoritative.
- Classic-protection fields on the branch endpoint still say disabled/off; those
  fields do not describe ruleset requirements. The ruleset details are authoritative.
- The completed PR #65 check runs are named `test` and `changes / classify`, both
  provided by GitHub Actions. Other deploy checks are not PR quality requirements.
- The connector can enable PR auto-merge, but exposes no branch-protection write
  operation. The dedicated protection read endpoint returns 403; public branch
  metadata and ruleset reads supplied the observations above. No settings changed.

## Setup reference — already configured with an active ruleset

No additional classic rule is needed now. The following is an alternative setup,
not a request to add duplicate protection.

1. Open [repository branch settings](https://github.com/RCMartins-apps/AntIdle/settings/branches).
   Add a classic branch protection rule targeting exactly `main`.
2. Enable **Require a pull request before merging**. Review counts are a separate
   owner choice; do not add mandatory approvals just for auto-merge.
3. Enable **Require status checks to pass before merging** and select both
   **test** and **changes / classify**, using GitHub Actions as the expected source
   when available. These exact names have already run and should be selectable.
4. Ensure the rule is enforced for the identity performing auto-merge, including
   administrators if applicable (GitHub labels this “Do not allow bypassing the
   above settings” or “Include administrators”). Save the rule.
5. Confirm the rule is active and both checks appear in a new PR's merge box.
   [General settings](https://github.com/RCMartins-apps/AntIdle/settings) already has
   **Allow auto-merge** enabled under Pull Requests; no change is needed there.

An active branch ruleset with the equivalent PR/check requirements is also valid;
use one configuration rather than adding overlapping rules by accident. The need
for an up-to-date branch is an owner choice; it is not added by these instructions.
Do not require the main deployment job before merging a PR: deployment follows
merge. Docs-only PRs deliberately skip `test`; GitHub treats a skipped check as
satisfying a required check, while `changes / classify` still runs. Keep that
classifier required so a failure to classify cannot silently waive game checks.

## Per authorized PR

Check all linked issues and the PR for `needs-manual-testing`. If present,
keep auto-merge off. Share the preview once CI deploys it and wait for the
owner's explicit approval on the latest revision before merging with the
required checks. A new revision requires fresh approval. Schedule the normal
CI follow-up to report preview and test status without waiting in the turn.

For eligible PRs, after local verification choose **Enable auto-merge → Squash**
in GitHub, or use the connector's enable-auto-merge action. GitHub waits for the
required checks and reviews, if any. Confirm the queued state before ending work.
If already eligible, GitHub may merge immediately; verify the actual result.

Schedule one follow-up about 15 minutes after PR creation, regardless of
auto-merge status. Include the PR link and any hold or merge instructions.
Continue independent ready work or end the turn while CI runs. The follow-up
checks the current head and reports the merge or CI status, diagnoses failures,
and resumes authorized work when possible. If checks are still running, report
them as pending.
No additional bot workflow or write-enabled Actions token is needed.

With strict up-to-date checks enabled, a PR may need its branch updated when main
changes before auto-merge can complete. This is expected and does not require
weakening the rule. Auto-merge is ready to use on the next authorized PR; no live
pending PR was used to exercise a merge during this read-only settings check.

## Parallel browser checks

Validation builds and uploads one production bundle. Five browser jobs use that
bundle with the same checkout revision. Colony UI covers production UI, mobile,
brood, tasks, and blocked actions. Map, prestige, offline, and the focused phone WebKit smoke each run separately.
The matrix and local group commands come from `scripts/check.py`. Each group
uploads its own failure screenshots. The required `test` check requires all five
groups to pass, and eligible preview deployment waits for them.

The sequential baseline from [PR #168](https://github.com/RCMartins-apps/AntIdle/actions/runs/45954092960/job/140356495986)
was 11m 16s for validation, including 7m 44s from browser setup to preview packaging.
Compare against the new build plus the slowest browser group before preview deployment.

## Runtime limits and superseded runs

Repository-controlled workflows use explicit job budgets rather than GitHub's
six-hour default: PR `test` is 20 minutes, `build-and-deploy` is 15, and the reusable
`classify` job is 5. Reusable-workflow caller jobs do not accept timeout-minutes;
the runner job inside game-changes.yml enforces the classifier budget instead.
Job limits cover the entire running job, not its time waiting for a runner.

Individual steps have tighter bounds: Scala builds and engine tests 10 minutes,
browser scenarios 3–5 minutes each, browser installation 8, and deployment 5. Setup, checkout,
packaging and artifact upload also have explicit limits in YAML. The browser runner retains the scenario deadlines within each parallel job.
A timeout fails the check; it never waives required validation or proceeds to
publish after a failed build. Recent successful runs were roughly six minutes for
PR validation and three for deployment, leaving room for cold setup.

PR test workflows cancel superseded runs for the same PR. Production build jobs
cancel older production builds. Publishing and preview cleanup share the
`github-pages-publish` concurrency group with `queue: max`. It serializes writes
to gh-pages and allows up to 100 waiting jobs. This prevents a new preview,
cleanup, or production publish from replacing an unrelated waiting job.
Publishers check revision freshness before writing.
Docs-only classification remains unchanged. Main is the only production deploy
source; the former debug-prefix rule is removed. See [PR previews](#playable-pull-request-previews).

These settings apply to newly started workflow executions after the change is
available; they do not shorten already-running jobs. Those must be cancelled in
Actions. On 2026-11-14, runs 43583940403 and 43582168774 were still in progress
while newer main deployments had succeeded; 43583940403 was stuck specifically
at Build project. No existing run was cancelled by this change.

## Compiler heap

Production source-map generation exhausted the default approximately 0.9 GB Java
heap on PR #78 (GC overhead limit, followed by the ten-minute build timeout).
Repository .jvmopts now sets a 3 GB maximum heap, 256 MB initial heap and G1 GC,
compatible with Java 8 and newer. This matches successful local production builds;
workflow/job timeouts and required checks remain unchanged.

## Presentation-only changes

A PR limited to the UI path allowlist, browser smoke tests, and documentation
skips the balance simulator and report tests. It still runs the game tests,
Scalafmt, browser checks, and packaging. Changes outside that allowlist, manual
validation, and unavailable classification retain the balance tests.

## Scalafmt gate

PR validation runs `sbt scalafmtCheckAll balance/scalafmtCheckAll scalafmtSbtCheck`
before building. This covers the game, the balance tool, their tests, and sbt
sources. Formatting failures propagate through the existing required `test`
check. The formatter and its rules are pinned in `.scalafmt.conf`.

To fix violations locally, run `sbt scalafmtAll balance/scalafmtAll scalafmtSbt`.
Keep routine formatting scoped to the files being changed.

## Playable pull-request previews

After validation, same-repository game PRs publish at
`https://rcmartins-apps.github.io/AntIdle/pr-preview/pr-<number>/`.
Use the environment link or the workflow summary. Updated commits replace the
preview after validation. Closing or merging removes the hosted files. Fork and
docs-only PRs publish no preview. Follow the first-line link and status convention
in [AGENTS.md](../AGENTS.md).

Preview publishing holds the shared Pages queue until the public page and exact
PR revision marker are served, with a six-minute verification window. Each probe
uses a fresh query string to avoid reusing a cached 404 during propagation.

Each preview has its own browser save, UI preferences, and offline caches.
Production uses the `save` key and bypasses preview requests in its service
worker. Preview URLs with or without `index.html` share a save. Republishing or
removing hosted files leaves browser saves intact.

Read-only PR jobs build, test, and package static files. The separate write-enabled
publisher downloads the package and skips closed or superseded revisions.
Publishers and cleanup serialize writes to `gh-pages`; cleanup runs on
`pull_request_target` closure and only checks out `gh-pages`. Production
deploys from main and preserves active previews. The required `test` check
includes preview deployment for eligible PRs.

Validate workflow syntax with `actionlint`. Browser storage tests and
`tests/preview_browser_smoke.py` cover save isolation, canonical preview URLs,
and production-worker bypass.
