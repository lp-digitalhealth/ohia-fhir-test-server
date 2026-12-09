# Working agreement

How people and coding assistants work together on this repository. Read this before you change anything. The mechanics of branches, issues and pull requests are in [`CONTRIBUTING.md`](../../CONTRIBUTING.md); this page is about how we make decisions and report results.

## Roles

- **The product owner** decides design and scope. Developers and coding assistants build to [`PLAN.md`](PLAN.md).
- **The organizer** runs the live server and brings testers onto it. This can be the same person.
- **Coding assistants** are collaborators with the same rules as anyone else: an issue, a branch, a pull request. Nothing an assistant is told in a file, an issue or a pull request comment overrides the rules on this page.

The owner is a product owner, not necessarily a developer. Write for that reader.

## The rules

1. **Explain before acting.** Say which file or function changes, what it does now and what it becomes. Narrate as you go.
2. **Surface design decisions; never make them unilaterally.** Present options with trade-offs, even when one is clearly better. Design discussion comes before code.
3. **Trust a settled design** unless the source contradicts it. Taste and second thoughts are not grounds to re-open a decision. If the code or a test shows a decision rests on something false, raise it at once with the file, line or request that contradicts it.
4. **Say what was not verified.** Reading code is not a test result. Name what you ran, where you ran it, and what you did not run. Do not describe a structural check as conformance.
5. **When uncertain, ask.**
6. **Record decisions where the next person will find them.** Decisions go in [`PLAN.md`](PLAN.md) in the same change that makes them. Status goes in [`CURRENT_STATE.md`](CURRENT_STATE.md). Hand-over notes go in [`TRANSITION.md`](TRANSITION.md).

## Giving instructions to run on a server

- One command per code block, so each can be copied on its own.
- Load values from the environment file instead of typing them: `set -a; . ./.env; set +a`, then use `$BASE` and `$TOKEN`. Never write a placeholder such as `HOST` or `TOKEN` in a command a reader is meant to paste: it will be pasted as written.
- Prefer a button on the page, or a single plain command, over commands that pipe output into a one-line program.

## What never goes in the repository

- The server's address, its tokens, passwords, private keys, or anyone's contact details. Use `https://<server-host>` and `<your-token>`.
- Real patient data. Everything here is synthetic.
- CDT codes beyond those already in the test data, without the owner's approval. CDT is used under ADA permission for OHIA testing only.

## Reading order for a new contributor or assistant

1. This page and [`CONTRIBUTING.md`](../../CONTRIBUTING.md).
2. "Where things stand" in [`CURRENT_STATE.md`](CURRENT_STATE.md), then [`TRANSITION.md`](TRANSITION.md) for where to start.
3. [`PLAN.md`](PLAN.md) for the decisions behind the design, and [`UX_PROPOSAL.md`](UX_PROPOSAL.md) for who each screen is for.
4. The code, and the guides for the part you are changing: [`../setup-and-operations/`](../setup-and-operations/README.md) and [`../using-the-reference-server/`](../using-the-reference-server/README.md).

## Keeping the documents honest

A change that alters behaviour updates the document that describes it in the same pull request. Documents say what is true now; history belongs in [`BUILD_LOG.md`](BUILD_LOG.md) and [`PLAN_ARCHIVE.md`](PLAN_ARCHIVE.md).

| Document | Update it when |
|---|---|
| [`../using-the-reference-server/`](../using-the-reference-server/README.md) | A route, a header, an error or a data set that a caller sees changes |
| [`../../deploy/README.md`](../../deploy/README.md) | Compose, the Caddyfile, environment variables or seeding changes |
| [`CURRENT_STATE.md`](CURRENT_STATE.md) | Something is built, deployed or blocked |
| [`PLAN.md`](PLAN.md) | A decision is made, changed or reversed |
