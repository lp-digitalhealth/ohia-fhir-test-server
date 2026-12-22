# Contributing

Thank you for helping. This page is the whole process: every change has an **issue**, a **branch**, and a **pull request** that links the issue. Nothing is committed to `main` directly.

How we make decisions and report results is in [`docs/working-together/WORKING_AGREEMENT.md`](docs/working-together/WORKING_AGREEMENT.md). Coding assistants follow the same rules as people.

## The flow

1. **Open an issue** using one of the templates (bug, change, or documentation), or pick up an existing one. Say what is wrong or wanted and how you will know it is done. Small typo fixes still get an issue; a one-line one is fine. An issue may be broad: a piece of planned work with a checklist of tasks is one issue, not one issue per task.
2. **Create a branch** from an up-to-date `main`, named `<type>/<issue-number>-<short-description>`:

   | Type | Use for | Example |
   |---|---|---|
   | `feat` | new behaviour | `feat/41-hie-custody-log` |
   | `fix` | a bug fix | `fix/52-uc04a-pdf-attachment` |
   | `docs` | documentation only | `docs/60-public-readme` |
   | `test` | tests only | `test/63-caddy-route-check` |
   | `refactor` | no behaviour change | `refactor/70-split-receive-service` |
   | `chore` | build, config, dependencies | `chore/71-pin-maven-image` |
   | `ci` | workflows | `ci/72-pr-policy` |

   Lowercase letters, digits and hyphens only.

   A coding assistant whose session assigns its branch name may use that branch as it is (`claude/<session-name>`). The pull request's title and description then carry the meaning the branch name does not.

   One pull request may do several related tasks, and may close more than one issue. Keep it to what a reviewer can read in one sitting; if the work grows past that, split it.
3. **Commit** in small steps. Write the subject in the imperative and say why in the body when it is not obvious ("Refuse a write to the EOB path", not "changes"). Keep secrets, tokens, server addresses and real patient data out of every commit.
4. **Open a pull request** against `main`, as a draft until it is ready. Fill in the template. The description must link at least one issue with `Closes #<n>`, or `Refs #<n>` when the issue stays open, as it does when the pull request ticks off part of a checklist. Say which checklist tasks it completes.
5. **Pass the checks.** The `PR policy` check fails if the branch name matches neither the pattern above nor `claude/<session-name>`, or the description links no existing issue. The `Build and test` workflow then runs the Java tests, starts the whole server the way `deploy/` installs it and runs the route checks and the tester's cases against it, and runs every end-to-end and browser check against a real HAPI. When a pull request changes only documentation (Markdown files, anything under `docs/`, the licence), those three jobs are skipped and show as such; `PR policy` still runs. Run the tests for what you changed yourself first (`cd facade && mvn test` for the Java service; `facade/e2e/run_all.sh` for the end-to-end checks).
6. **A maintainer reviews and squash-merges.** The branch is deleted on merge. Do not reuse a merged branch: start a new one from `main`.

## Rules

- **Never push to `main`.** It is protected. Never force-push a branch somebody else may have pulled.
- **Update the documents your change touches**, in the same pull request. The table in [`WORKING_AGREEMENT.md`](docs/working-together/WORKING_AGREEMENT.md#keeping-the-documents-honest) says which.
- **Synthetic data only.** Do not add real patient data anywhere.
- **CDT codes** are used under ADA permission for OHIA testing. Do not add new ones without the product owner's approval.
- **Design decisions** are made by the product owner. If your change needs one, say so in the issue and wait.
- **Say what you did not verify** in the pull request. A passing structural check is not conformance.

## Setting up a development machine

| To do | See |
|---|---|
| Build and test the Java service | [`facade/README.md`](facade/README.md) |
| Run the whole stack locally | [`deploy/README.md`](deploy/README.md) |
| Use the running server | [`docs/using-the-reference-server/`](docs/using-the-reference-server/README.md) |

## For maintainers: protecting `main`

Set these once under **Settings, Rules, Rulesets** (or **Branches, Branch protection rules**) for `main`:

- Require a pull request before merging, with at least one approval; dismiss stale approvals when new commits are pushed.
- Require the status checks **`PR policy`**, **`Unit tests`**, **`Whole server and tester cases`** and **`End-to-end and browser checks`** to pass (each appears in the list once it has run on a pull request).
- Require branches to be up to date before merging; require conversation resolution.
- Block force pushes and deletion; apply the rule to administrators too.
- Allow squash merging only; turn on **Automatically delete head branches**.
- Optionally, add a second ruleset that restricts which branch names can be created: pattern `^(feat|fix|docs|test|refactor|chore|ci)/[0-9]+-[a-z0-9-]+$` (a "branch name" restriction in Rulesets), with `claude/*` allowed beside it for assistant session branches. The `PR policy` check enforces the same on pull requests.
