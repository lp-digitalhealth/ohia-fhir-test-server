# Update the live server

For the **organizer**. Run these on the server (your cloud VM). One script does the work, in five commands. It stops at the first problem and says so. Nothing needs to be typed in: it reads the server's address and token from `deploy/.env`.

**Before you start**
- The pull requests you want for `ohia-test-data`, `ohia-facade-tester` and `ohia-fhir-test-server` must be merged. The server takes what is on `main`.
- Choose a time when no team is testing. The server is away for some seconds during the backup, and for some minutes during the update.
- Read this page on GitHub. The server still has the old page.

## 1. Get the script

```bash
cd ~/ohia-fhir-test-server && git fetch origin main && git show origin/main:deploy/live_update.sh > ~/live_update.sh
```

This changes nothing on the running server.

## 2. Make a backup

```bash
bash ~/live_update.sh backup
```

It should end with `THE BACKUP IS MADE`. The backup is in `~/ohia-backup`: the database, the server's own files with its private key, the settings, the partner list and the list of receipts. **It holds the server's tokens. Never share it.**

## 3. Try the update on a copy

```bash
bash ~/live_update.sh copy
```

This takes several minutes. It starts the new version beside the live server, with the data of your backup. The copy answers only on this machine, knows no partner and sends no notices. The script checks that the old receipts are the same, loads the test data, gives the bridge a package and runs five tester cases.

It should end with `THE COPY PASSED`. If it says `STOP` or shows an error, the live server is untouched: keep the output, and do not go on.

Remove the copy, whether it passed or not. This does not touch the live server:

```bash
bash ~/live_update.sh copy-remove
```

## 4. Update the live server

```bash
bash ~/live_update.sh update
```

It installs exactly the version that the copy tried. It also:
- makes the two secrets that the medical practice (UC08) and the 360X bridge need, if they are missing, and shows neither;
- registers the server's own bridge, so that the page may push a referral to it. Your other partners stay as they are;
- checks the routes and the old receipts, and loads the test data again;
- pushes the medical practice's referral to the bridge, and looks for it on the FHIR server. If somebody already answered that referral, it sends a new one instead;
- runs the five tester cases.

It should end with `THE UPDATE IS DONE`. If your connection breaks, run the same command again.

| Tester case | Steps that should pass |
|---|---:|
| `baseline` | 15 of 15 |
| `patient-access` | 15 of 15 |
| `payer-notice` | 7 of 7 |
| `hie-referral` | 7 of 7 |
| `closing-loop` | 9 of 9 |

`payer-notice`, `hie-referral` and `closing-loop` store test records on the server. `hie-referral` overwrites the UC03 sample records. `arex-callback` is left out: it needs a public receiver. The reports are in `~/tester-results/`. They hide the token, so they are safe to share for diagnosis; they do name your server.

Then open the page and look at **Medical practice (EHR)** and at the receipts. When all is well for some days, delete `~/ohia-backup`, and `~/ohia-backup.part` if it is there.

## If something fails

| What you see | What to do |
|---|---|
| `STOP: ...` | The text says what is wrong. Before "Build the new version" in step 4, the running server is untouched |
| `STOP: a copy needs about 3 GB of free memory` | Do not go on without a copy. Ask, with the numbers that it shows |
| A data load answers 502 | The server could not fetch the data. Run the same command again |
| The backup stopped half-way, and the page is away | `cd ~/ohia-fhir-test-server/deploy && docker compose start facade` |

**Go back to the version you had.** The data stays:

```bash
bash ~/live_update.sh back
```

**Only if the data itself is damaged,** put the backup back. Everything stored after the backup is lost. It asks first. If your connection breaks, run it again: until it is done, the server is down:

```bash
bash ~/live_update.sh restore
```

## Optional: try the newest test data

GitHub already does this every Monday on a temporary server and opens an issue if it fails (the "Newest test data" workflow). Do it here only to see the newest data on your own server. The server's code does not change.

```bash
cd ~/ohia-fhir-test-server/deploy
set -a; . ./.env; set +a
./load_data.sh latest
```

The `PASS` lines are the main check: the server refuses a set whose files are missing, malformed or fail their digests. Then run the tester's cases again and open the page to see that the screens still look right. The tester's `patient-access` case reads the data you loaded; the other cases mostly send the tester's own samples.

If something fails, keep the output: the data and the server no longer agree.

**Go back to the tested version when you finish:**

```bash
cd ~/ohia-fhir-test-server/deploy
./load_data.sh
```

A record that exists only in the newest data stays in the FHIR database after you go back.

Not covered by `latest`: the prior-authorization sample, the closed-referral sample, the UC03 sample sent through Connie, and the practice records. They always use the tested version. Pressing a **Load** button on the page also loads the tested version.
