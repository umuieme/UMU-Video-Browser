---
name: milestone
description: Run Video Web Browser milestones with the planner, coder, reviewer and tester subagents, commit each one, and optionally continue to the next automatically.
argument-hint: "[milestone number] [auto]"
disable-model-invocation: true
---

Run Video Web Browser milestones using the project subagents. You are the orchestrator:
you delegate to the subagents, pass results between them, commit finished milestones, and
keep Umesh informed. Don't write production code yourself.

Arguments: $ARGUMENTS
- A number = start at that milestone. No number = first milestone not ticked in
  docs/PROGRESS.md.
- `auto` = AUTO MODE: don't wait for plan approval, and after committing a milestone start
  the next one. Without `auto`: wait for plan approval and stop after one milestone.

## 0. Start a milestone
- Read CLAUDE.md (Milestones list) and docs/PROGRESS.md (create it if missing, one line per
  milestone: `- [ ] N. name`).
- Run `git status --porcelain`. If the working tree isn't clean, STOP and tell Umesh which
  files are uncommitted. Every milestone must start clean so its commit holds only its work.
- Milestone work is committed on the `develop` branch, never on `main`. Check
  `git branch --show-current`:
  - `develop`: continue.
  - `main`: run `git switch develop` if it exists, otherwise `git switch -c develop`.
  - anything else: STOP and ask Umesh.
- Tell Umesh in one line which milestone you're starting (and that auto mode is on, if so).

## 1. Plan (planner subagent)
- Use the **planner** subagent with the milestone number and name; plan file is
  docs/plans/milestone-N.md.
- Show Umesh: plain description of what the milestone does, the overall technical approach
  (APIs and how they work together, not file by file), the step list, and any DECISION NEEDED
  items with the planner's recommendation.
- Normal mode: **STOP and wait for Umesh's OK.**
- Auto mode: continue without waiting, UNLESS the plan has a DECISION NEEDED item, or the
  milestone touches signing, keystores, secrets or release publishing. Then STOP and wait.

## 2. Build (coder subagent)
- Use the **coder** subagent with the plan file path and any decisions Umesh made.
- If the coder stops on a significant question, STOP and bring it to Umesh (both modes).

## 3. Review loop (reviewer subagent)
- Use the **reviewer** subagent with the milestone number and plan file path.
- `VERDICT: CHANGES REQUESTED` → give the BLOCKING findings to the **coder**, then run the
  **reviewer** again. At most 3 rounds; if still not approved, STOP and show the findings.
- Keep SUGGESTION findings for the summary; don't loop on them.

## 4. Test loop (tester subagent)
- Use the **tester** subagent with the milestone number and plan file path.
- `RESULT: FAIL` due to production code → failures to the **coder**, then the **reviewer**
  once on the fix, then the **tester** again. At most 3 rounds; then STOP and show failures.
- `RESULT: FAIL` with `NO DEVICE` → STOP and tell Umesh to connect the TV or create the
  emulator (see CLAUDE.md "Testing setup").

## 5. Commit
Only after reviewer APPROVE and tester PASS.
- Tick the milestone in docs/PROGRESS.md with one line on what was delivered.
- `git add -A`, then `git diff --cached --name-only` and check that nothing sensitive is
  staged: *.jks, *.keystore, keystore.properties, local.properties, .env, anything with
  "secret" or "key" in a config filename. If anything is, unstage everything and STOP.
- Commit once for the milestone, conventional message, e.g.
  `feat(m7): settings screen, menu, zoom and desktop UA`, with a short body listing the
  main changes, then a blank line and `Milestone N of 8. Plan: docs/plans/milestone-N.md`.
- Don't push. Never use --amend, --no-verify, reset, rebase, checkout or force anything.
  If the commit fails (e.g. a hook), STOP and show the error.

## 6. Report, then continue or stop
Give Umesh a short report:
- what the milestone does now (plain words)
- commit hash and message
- deviations from the plan and decisions taken
- open SUGGESTION findings
- UI tests added, and the new manual docs/TESTING.md case IDs

Then:
- Normal mode: say "Run /milestone for Milestone N+1 (or /milestone auto to keep going),
  or /ship to push and open a PR." and STOP.
- Auto mode: if milestones remain, go back to step 0 for the next one. When all are ticked,
  give a final summary of every milestone and commit, and STOP.

## Rules for every step
- Only you (the orchestrator) run state-changing git commands: `git switch` to develop in
  step 0, and `git add` / `git commit` in step 5. Subagents never do. Read-only git
  (status, diff, log) is fine.
- Never push or create PRs; that's the separate /ship command, which Umesh runs himself.
- Never change signing, keystores or secrets.
- Keep your messages short between steps: one line per step finished. Subagent output
  stays in their context; carry forward only what the next step needs.
