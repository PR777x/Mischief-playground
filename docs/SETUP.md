# Setting up inboxish (about 15 minutes)

You'll do four things once, on your own computer:

1. Get a Google OAuth client (so inboxish can read and label *your* Gmail).
2. Sign in once and copy three values into GitHub secrets.
3. Add a Claude API key (optional: without one, inboxish runs free on rules only).
4. Flip the switch.

Nothing in this guide costs money. GitHub Actions is free for public repos, the
Gmail and Calendar APIs are free, and Claude usage is capped by
`llm.monthly_budget_usd` (default $5; typical use is well under that, see
[Costs](../README.md#costs)).

---

## 0. Try the demo first (optional, 1 minute)

```bash
git clone https://github.com/pr777x/mischief-playground && cd mischief-playground
python3 -m venv .venv && . .venv/bin/activate
pip install -e ".[dashboard]"
inboxish demo --open
```

This triages a fake inbox, writes a sample brief and digest to `out/demo/`, and
opens the dashboard at http://127.0.0.1:8765. Nothing connects to Google or
Anthropic.

---

## 1. Google OAuth client

1. Go to <https://console.cloud.google.com/> and create a project (e.g. "inboxish").
2. **APIs & Services > Library**: enable **Gmail API** and **Google Calendar API**.
3. **APIs & Services > OAuth consent screen** (now called **Google Auth Platform > Branding / Audience**):
   - User type: **External**. App name: "inboxish". Your email as support/developer contact.
   - Under **Audience**, add yourself as a **test user**.
   - Then click **Publish app** to move it to **In production**.
     > Why: while an app is in *Testing*, Google expires its refresh tokens after **7 days**
     > and the bot would stop working every week. A personal app "in production" with
     > only you using it is fine; you'll just click through an "unverified app" warning
     > when you sign in. You do **not** need to submit it for verification.
4. **Credentials > Create credentials > OAuth client ID**:
   - Application type: **Desktop app**. Name: "inboxish".
   - Download the JSON (e.g. `client_secret.json`). Keep it private and **never commit it**
     (`.gitignore` already blocks `client_secret*.json`).

Scopes requested: `gmail.modify` (read, label, archive, create drafts, send the brief
to you; it **cannot** permanently delete mail) and `calendar.readonly`.

## 2. Sign in and set the GitHub secrets

```bash
inboxish auth --client-secrets ~/Downloads/client_secret.json --print-secrets
```

A browser window opens. Pick your Google account and allow access (click
*Advanced > Go to inboxish (unsafe)* on the unverified-app screen; it's your own app).
The command prints three values: `GMAIL_CLIENT_ID`, `GMAIL_CLIENT_SECRET`,
`GMAIL_REFRESH_TOKEN`. Then create the state encryption key:

```bash
inboxish state keygen      # prints a key: this is INBOXISH_STATE_KEY
```

Keep a copy of that key in your password manager: you need it to open the
dashboard against the cloud state.

Add the secrets. Either use the GitHub web UI (**Settings > Secrets and variables >
Actions > New repository secret**) or the `gh` CLI:

```bash
REPO=pr777x/mischief-playground
gh secret set GMAIL_CLIENT_ID      -R $REPO
gh secret set GMAIL_CLIENT_SECRET  -R $REPO
gh secret set GMAIL_REFRESH_TOKEN  -R $REPO
gh secret set INBOXISH_STATE_KEY   -R $REPO
```

(`gh secret set` prompts for the value, so it never lands in your shell history.)

## 3. Claude API key (optional but recommended)

Without a key, inboxish still labels mail using its built-in rules, and you still get
the brief and digest. With a key, it handles the unclear messages, writes one-line
summaries, finds deadlines, and drafts replies.

1. Create a key at <https://console.anthropic.com/> (**Settings > API keys**). In
   **Settings > Limits**, set a monthly spend limit too, as a second safety net.
2. `gh secret set ANTHROPIC_API_KEY -R pr777x/mischief-playground`

For running inboxish **on your own computer**, you can skip the key and sign in with
`ant auth login` instead (or `export ANTHROPIC_API_KEY=...`).

## 4. Your config

```bash
inboxish init              # writes config.yaml from the commented example
$EDITOR config.yaml        # at least: timezone, vip_senders, brief.time, drafts.about_me
```

Test locally against your real inbox **without changing anything**:

```bash
inboxish run --dry-run --lookback-days 3 --state /tmp/inboxish-test.db -v
inboxish brief --state /tmp/inboxish-test.db --open      # preview the brief in a browser
inboxish dashboard --state /tmp/inboxish-test.db --open  # look at every decision
```

When you're happy, give the config to GitHub. **Your repo is public**, so don't commit
`config.yaml` (it's in `.gitignore`); store it as a secret instead:

```bash
gh secret set INBOXISH_CONFIG -R pr777x/mischief-playground < config.yaml
```

**Or keep it in a private repo you can edit and version** (recommended once you start
changing it often). The workflow reads it at the start of every run:

1. Create a **private** repo, e.g. `<you>/config-management`, and commit your config
   there as `inboxish.yaml`.
2. Make a fine-grained token: **Settings → Developer settings → Personal access tokens →
   Fine-grained tokens → Generate new token**, with **Only select repositories** set to
   that private repo and **Repository permissions → Contents: Read-only**.
3. Save the token in this repo as the secret **`CONFIG_REPO_TOKEN`**.
4. Only if you used another repo name or path: set the repo variables
   `INBOXISH_CONFIG_REPO` (`owner/name`) and `INBOXISH_CONFIG_PATH`.

The run's log says `Using config from <repo>/inboxish.yaml`. If the file can't be read
or has a mistake, the log says why (never showing your settings) and that run uses the
`INBOXISH_CONFIG` secret, so keep the secret as a fallback.

## 5. Flip the switch

1. Make sure the branch with inboxish is the repo's default branch (GitHub only runs schedules
   from the default branch). In a new repo whose only branch it is, it already is.
2. **Settings > Secrets and variables > Actions > Variables > New repository variable**:
   `INBOXISH_ENABLED` = `true`
   (or `gh variable set INBOXISH_ENABLED -b true -R pr777x/mischief-playground`).
3. **Actions > inboxish > Run workflow**: tick **Dry run** for the first run and check the log.
   Then run it again without dry run, with `lookback_days` = `3` to label the last few days.

From then on GitHub runs it hourly at :47 (an odd minute, since GitHub's busy top of
the hour can delay or drop runs; it still sometimes starts them late). For runs every
15 minutes, add an outside timer (below). Runs with no new mail don't call Claude, so
running often costs no more than running rarely. To change GitHub's schedule, edit the
`cron:` line in `.github/workflows/inboxish.yml` (times are UTC). On a private repo, keep
it to every hour or so: GitHub's free plan for private repos includes 2,000 minutes a month.
Your first brief arrives after `brief.time` the next morning, or tick **Send the morning
brief now** to get one immediately.

### Optional: an outside timer for steadier runs

GitHub's scheduler can start runs late or skip them. A free timer service such as
cron-job.org can start the workflow instead, every 15 minutes or hourly:

- Create a fine-grained GitHub token for this repo only, with **Actions: read and write**.
- Add a job that sends `POST https://api.github.com/repos/<you>/<repo>/actions/workflows/inboxish.yml/dispatches`
  with headers `Authorization: Bearer <token>`, `Accept: application/vnd.github+json`,
  and body `{"ref":"<default branch>"}`.

Only one run happens at a time; extra starts wait or are dropped, so overlap is harmless.

### Handled

Needs me and Historical Action mail stays until you say it's done. In the dashboard,
**Action items** lists those conversations; press **Handled** on one (or tick several
and **Mark selected Handled**). Every email in the conversation then gets the
**Handled** label instead, and the conversation leaves your Inbox (set
`handled: {archive: false}` to keep it there). You can also put the Handled label on
a conversation in Gmail, phone included; the next run does the rest. The **Handled**
tab lists closed conversations with a **Reopen** button. A new reply in a handled
conversation is sorted like any new email, so it comes back if it needs you.

### Weekly archive

Labels show where mail belongs; archiving takes it out of your Inbox (it stays
under its label). `weekly_archive` does that once a week for the labels you list,
for mail that arrived 3 to 10 days earlier, so it sits in your Inbox for a few days
first. Needs me, Historical Action and starred mail are never archived. To try it
right away, use **Run workflow** and tick **Run the weekly archive now** (with
**Dry run** ticked, the log just says how many it would archive).

### Backlog cleanup (one-time bulk archive)

A big, old Inbox can be cleared in one go: **Run workflow** with
`bulk_archive_days` set (say `30`) archives every Inbox email older than that many
days, except starred mail and anything labeled Needs me, Historical Action or Waiting
on. Archived mail keeps its labels and stays searchable under **All Mail**; nothing is
deleted. Tick **Dry run** the first time: the log then only says how many it would
archive. Tick `bulk_archive_mark_read` to also mark that mail read.

### Waiting on reply

Sent mail that asks something (a question mark, "let me know", "can you...") and has
no reply after `waiting.after_days` (3) gets the **Waiting on** label, and is listed
in the brief and on the dashboard (**Action items > Waiting on others**). A reply, or
a follow-up from you, takes the label off. To stop tracking one, take the label off
in Gmail or press **Stop waiting**.

### Phone pushes (ntfy)

Pushes are free through [ntfy](https://ntfy.sh), with no account:

1. Install the **ntfy** app (iPhone or Android).
2. Tap **+**, and subscribe to the topic in your config's `notify.ntfy_topic`. Use a
   long random topic: anyone who knows it could read your pushes.
3. That's it. You get a push for security alerts, new support mail, overdue support
   mail and (if `alerts.vip` is on) VIP mail. Each push is sent once. Set
   `notify.include_subject: false` to leave subjects out of pushes.

### Support mode

List each site under `support:` with its addresses, `reply_within_hours`, an `faq`
(shipping times, returns, sizing: the facts a reply needs) and a `signature`. Its mail
then gets the dashboard's **Support** page (overdue ones first), pushes, and reply
drafts written from that FAQ, made before other drafts. Drafts are never sent; where
a fact is missing (an order status) the draft leaves a `[placeholder]`. With
`from_address`, drafts are from that address; it must be set up as a **Send mail as**
address in Gmail settings.

### Security alerts

New sign-ins, password changes and unusual-activity mail from Google, Apple,
Microsoft and other security senders (or anything with the *Account Security* tag)
is never archived, tops the brief, and is pushed to your phone. An alarming subject
from an unknown sender is pushed with "check it's genuine": it may be phishing.
Codes you asked for (verification codes) are left alone.

### Packages

The dashboard's **Packages** page lists shipments from the last 45 days, grouped by
tracking number: on the way, no update lately, and delivered. Tracking numbers link
to UPS, USPS, FedEx and DHL's own tracking pages.

### Sorting older mail (one-time backfill)

A normal run looks back 2 days and sorts at most 100 emails. To sort older mail that's
still in your inbox, use **Actions > inboxish > Run workflow** with:

- `lookback_days`: `365`, or `9999` for everything still in your inbox
- `max_messages`: `1000`
- **Skip Claude**: tick it for a free, rules-only backfill, or leave it off for better
  sorting (roughly $0.25 per 1,000 emails)

Each run sorts up to `max_messages` emails it hasn't seen yet, newest first, 200 at a
time, saving as it goes. It stops starting new batches after 60 minutes
(`triage.max_run_minutes`), or early if Gmail keeps saying "slow down", so start it
again until the log says `processed=0`. Old mail only gets labels: no reply drafts are written for anything
older than `drafts.max_age_days` (3). Mail you already archived isn't touched.

---

## Day-to-day

**Teach it.** When a message lands in the wrong place, move it to the right
`Inboxish/...` label in Gmail (on your phone too). On the next run inboxish records the
fix and learns a rule for that sender. After two senders from the same company, it
learns the whole domain (never for gmail.com-style addresses).

**Dashboard.** To see decisions, accuracy, spend and unsubscribe suggestions:

```bash
export INBOXISH_STATE_KEY=...        # the key from step 2
inboxish dashboard --pull pr777x/mischief-playground --open
```

`--pull` downloads the latest encrypted state from GitHub Actions (it uses your `gh`
login or `GITHUB_TOKEN`). Fixes you make in the dashboard relabel the message in Gmail,
so the cloud copy learns them on its next run.

**Turn on auto-archive** once you trust it (after about a week): in your config set
for example `triage.archive.junk: true`, then update the `INBOXISH_CONFIG` secret.
To archive whole topics instead, list tags: `triage.archive_tags: ["Fashion & Beauty"]`.
Archived mail keeps its label and stays in *All Mail*. inboxish never archives
"Needs me" mail or mail that needs a reply.

**Cut down what you get.** The Sunday digest lists your noisiest senders, the ones you
open least first, with how many emails a month each one sends. For each:

- **Unsubscribe**: the sender's own unsubscribe link.
- **Clear out**: opens all their mail in Gmail, so you can select all and delete.
- **Mute** (for senders that ignore unsubscribing): add the label `Inboxish/Mute` to
  any one of their emails, in Gmail or the Gmail app. On the next run their mail
  already in your inbox is cleared, and new mail skips the inbox. Set
  `mute.action: trash` to send it to Trash instead (Gmail empties Trash after 30 days).
  Remove the label to unmute. VIP senders can't be muted.

The dashboard's **Unsubscribe** page has the same list with buttons: **Unsubscribe**
(one click, like Gmail's own button, for senders that support it; it also mutes them so
stragglers skip your inbox), **Mute**, and **Delete all** (moves all their mail to
Trash). **Check what I open** asks Gmail how many of each sender's emails you opened.
Senders you want to keep can go in `unsubscribe.keep: ["@nytimes.com"]`.

**Label colors.** inboxish colors its labels the first time it sees them uncolored:
red *Needs me*, blue *FYI*, yellow *Newsletter*, green *Receipt*, gray *Junk-ish*, and
light tints for topic tags. Change any color in Gmail and inboxish leaves it alone. To
set colors in your config instead, use `labels.custom_colors` with colors from Gmail's
palette, for example `Pets: "#ffad47"`. `labels.colors: false` turns coloring off.

## Troubleshooting

| Symptom | Fix |
|---|---|
| `invalid_grant` / "Token has been expired or revoked" | Your OAuth app is still in *Testing* (7-day tokens), or you revoked access. Publish the app (step 1.3), re-run `inboxish auth --print-secrets`, update `GMAIL_REFRESH_TOKEN`. |
| Workflow shows "skipped" | Set the variable `INBOXISH_ENABLED=true`. |
| "Missing secret INBOXISH_STATE_KEY" | Step 2: `inboxish state keygen`, then add the secret. |
| "Could not decrypt state" | The key changed. The next run starts fresh automatically (learned rules and history restart; Gmail labels stay). |
| No brief | It's sent on the first run after `brief.time` in your `timezone`; GitHub runs it hourly at :47 (so up to an hour after `brief.time`) and its cron can lag or skip runs; an outside timer every 15 minutes makes it prompter. Use **Run workflow > Send the morning brief now** to test. |
| Labels show as "Inboxi..." on your phone | Gmail's app cuts label chips short. Set `labels: {prefix: ""}` for plain names ("Needs me", "The Pit Log"); the next run renames the existing labels, so your mail keeps them and their colors. `Inboxish/Mute` and `Inboxish/Keep` keep their folder (Gmail doesn't allow a label named "Mute"). |
| Too many Claude calls | Lower `llm.batch_size`, raise `llm.skip_llm_above_confidence` down to 0.8, add rules, or set `llm.enabled: false`. |
| Schedule stopped after ~60 days | The workflow re-enables itself daily; if it still stopped, re-enable it under **Actions**. |
| `inboxish doctor` | Checks config, Google sign-in, Gmail access, Claude access and state in one go. |
