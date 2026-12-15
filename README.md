# inboxish

**AI email triage for Gmail that you host yourself on GitHub Actions for free.**

Every hour inboxish sorts new mail into five labels, writes reply drafts for
mail that needs an answer, and each morning emails you a one-page brief: who's
waiting on you, today's calendar, deadlines, packages and an FYI skim. Once a week
it rolls your newsletters into a single digest and ranks the senders you never open,
so you can unsubscribe, mute or clear them out in a couple of taps.

It covers roughly what SaneBox / Superhuman-style tools charge $7-30/month for.
Running costs: **$0** for GitHub Actions on a public repo, $0 for the Gmail and
Calendar APIs, and typically **$1-5/month** of Claude usage with a hard cap you set
(or $0 in rules-only mode).

| Morning brief | Dashboard |
|---|---|
| ![brief](docs/screenshots/brief.png) | ![dashboard](docs/screenshots/dashboard-overview.png) |

## What it does

- **Five labels:** `Inboxish/Needs me`, `FYI`, `Newsletter`, `Receipt`, `Junk-ish`.
  "Needs me" mail older than 30 days goes to `Historical Action` instead, and each run
  moves Needs me mail there once it's that old (`triage.needs_me_max_age_days`).
  By default inboxish only labels mail. Auto-archive is opt-in per category, and
  "Needs me" mail is never archived.
- **Learns from you:** move a message to the right label in Gmail (on your phone too)
  and inboxish learns that sender. Two senders from the same company teach it the
  whole domain.
- **Topic tags:** extra labels on top of the five categories, such as
  *Purchases*, *Deliveries*, *Tickets & Events*, *Travel*, *Bills & Payments* and
  *Account Security*, plus any you define (say, *Home Projects*, or one per address
  your mail is sent to, like a shop's support inbox). One email can carry
  several; the category and "Needs me" flag work as before.
- **Reply drafts:** for "Needs me" mail that asks something, a reply draft is waiting
  in Gmail Drafts. It is **never sent** for you.
- **Morning brief:** replies owed (with summaries), today's calendar, deadlines in
  the next 7 days, packages out for delivery, an FYI skim, and AI spend so far.
  It goes out at a time you choose, in your timezone, DST-safe.
- **Weekly digest:** newsletters grouped by sender, AI "worth your time" highlights,
  and "cut your inbox by ~N emails a month": your noisiest senders, ranked by how
  often you actually open them, with Unsubscribe and Clear out links.
- **Handled:** the dashboard's Action items page lists Needs me and Historical Action
  conversations; mark one Handled (or put the Handled label on it in Gmail) and the whole
  conversation is closed out: labeled Handled and archived. Reopen it any time.
- **Weekly archive:** once a week, mail with the labels you pick that arrived 3-10 days ago
  leaves the Inbox (it stays under its label), so you still see it for a few days first.
- **Waiting on reply:** sent mail that asks something and gets no answer in 3 days
  gets the `Waiting on` label and shows in the brief and on the dashboard. A reply,
  or your own follow-up, clears it.
- **Support mode:** list your support addresses (say, a shop's support@) and that
  mail gets its own dashboard page with an overdue badge, phone pushes when it
  arrives and when it's overdue, and reply drafts written from that site's FAQ and
  signature.
- **Security alerts:** new sign-ins, password changes and unusual-activity mail is
  never archived, tops the brief, and pushes to your phone. Alarming mail from an
  unknown sender is flagged "check it's genuine".
- **Phone pushes:** free, through the [ntfy](https://ntfy.sh) app; no account. Off
  until you set a topic.
- **Package tracker:** the dashboard's Packages page lists shipments from the last 45
  days, grouped by tracking number, with links to the carrier's tracking page.
- **Backlog cleanup:** a one-off bulk archive of Inbox mail older than N days
  (starred, Needs me, Historical Action and Waiting on stay). Try it as a dry run first.
- **Mute:** put the `Inboxish/Mute` label on any email (works in the Gmail app) and
  that sender's mail skips your inbox from then on, archived or sent to Trash as you
  choose. Remove the label to undo.
- **Archive by topic:** besides per-category auto-archive, archive whole topic tags
  (say, *Fashion & Beauty*) with `triage.archive_tags`.
- **Colored labels:** inboxish's labels get colors (red for *Needs me*, light tints for
  topic tags). Colors you pick in Gmail are kept.
- **Local dashboard:** every decision with one-click fixes, learned rules, drafts,
  runs and spend, plus an unsubscribe page with one-click Unsubscribe, Keep, Mute and
  Delete all buttons, and a Top senders page (by sender or by company) to see who
  emails you most. *Keep* takes a sender off the suggestions and asks again after
  6 months. It runs on `127.0.0.1` only.
- **Cheap by design:** your rules and the built-in heuristics handle most mail for
  free. Only uncertain mail goes to Claude, in batches, on the cheapest model, under
  a monthly budget cap.

## Try it in one minute (no accounts needed)

```bash
git clone https://github.com/pr777x/mischief-playground && cd mischief-playground
python3 -m venv .venv && . .venv/bin/activate
pip install -e ".[dashboard]"
inboxish demo --open
```

The demo triages a fake inbox with a fake model, writes a sample brief and digest
to `out/demo/`, and opens the dashboard.

## Set it up for real

See **[docs/SETUP.md](docs/SETUP.md)** (about 15 minutes):

1. Create a Google OAuth client (Desktop app) and publish it, so tokens don't expire weekly.
2. `inboxish auth --client-secrets client_secret.json --print-secrets`, then add the values as GitHub secrets.
3. `inboxish state keygen` and add the result as the `INBOXISH_STATE_KEY` secret.
4. Optional: add an `ANTHROPIC_API_KEY` secret.
5. Merge to `main`, set the repo variable `INBOXISH_ENABLED=true`, and run the workflow once as a dry run.

## How it works

```
 hourly at :47 (GitHub Actions)
 ┌──────────────────────────────────────────────────────────────────────┐
 │ restore encrypted state ─► decrypt                                   │
 │ 1. learn: did you move any Inboxish/* label in Gmail? → sender rule  │
 │ 2. fetch new inbox mail (not seen before, not already labeled)       │
 │ 3. classify:  learned rules → your rules → VIPs → heuristics         │
 │               └─ unsure or "needs me"? → Claude (batched, budgeted)  │
 │ 4. label (+ archive if you enabled it and it's confident)            │
 │ 5. draft replies for "needs me" questions (Gmail Drafts, never sent) │
 │ 6. brief due? digest due? → email yourself                           │
 │ encrypt ─► cache + artifact (for the local dashboard)                │
 └──────────────────────────────────────────────────────────────────────┘
```

## Commands

| Command | What it does |
|---|---|
| `inboxish demo` | Fake inbox, sample brief/digest, dashboard. No accounts. |
| `inboxish init` | Write a commented `config.yaml`. |
| `inboxish auth --client-secrets FILE [--print-secrets]` | One-time Google sign-in. |
| `inboxish run [--dry-run] [--no-llm] [--lookback-days N]` | Triage now; send the brief/digest if due. |
| `inboxish brief [--open \| --send]` | Preview (default) or send the brief now. |
| `inboxish digest [--open \| --send]` | Preview or send the weekly digest now. |
| `inboxish dashboard [--pull OWNER/REPO] [--open]` | Local dashboard; `--pull` fetches the encrypted cloud state. |
| `inboxish doctor` | Check config, Google sign-in, Gmail access, Claude access, state. |
| `inboxish stats` | Last 7 days by category, corrections, spend. |
| `inboxish rules list\|add\|remove\|export` | Manage learned rules (e.g. `rules add @vendor.com junk`). |
| `inboxish state keygen\|encrypt\|decrypt\|pull` | Encrypted state helpers. |

## Configuration

Run `inboxish init` for the full commented example
([`src/inboxish/templates/config.example.yaml`](src/inboxish/templates/config.example.yaml)).
The settings you'll most likely change:

```yaml
timezone: America/New_York
vip_senders: ["boss@company.com", "*@family.example"]
rules:
  - { name: GitHub, from: "notifications@github.com", category: fyi }
triage:
  archive: { junk: true }        # after you trust it
brief: { time: "07:00" }
drafts: { about_me: "I run product at a small startup; short and direct.", signature: "- Alex" }
llm: { monthly_budget_usd: 5 }
```

On GitHub the config is read from the `INBOXISH_CONFIG` secret, so your VIPs and
rules stay private even though the repo is public.

## Safety and privacy

- **Never deletes on its own, never sends to anyone but you.** The only email inboxish
  sends is the brief or digest to your own address. Replies are drafts. Archiving is
  off until you enable it, never applies to "Needs me" or to anything that needs a
  reply, and archived mail keeps its label in *All Mail*. Mail only goes to Trash
  (which Gmail empties after 30 days) for senders you muted with `mute.action: trash`
  or when you press **Delete all**; nothing is ever permanently deleted.
- **Public repo, private data.** Logs contain counts only, never subjects, senders or
  bodies. State (senders, subjects, one-line summaries) is encrypted with a key that
  lives only in your secrets and on your machine before it is cached or uploaded. The
  workflow never runs for pull requests.
- **Email is untrusted input.** Claude is told to treat email content as data, and an
  email can't fake the boundaries between emails in a batch. The worst a malicious
  email can do is mislabel itself or shape a draft that you review before sending:
  when Claude's label disagrees with the free rule-based guess, that message is never
  archived, and bulk mail that Claude calls "needs me" gets no paid draft. Links are
  stripped from Claude's summaries, every value in the brief, digest and dashboard is
  HTML-escaped, and unsubscribe links are limited to `https:` and `mailto:`. The
  dashboard's one-click unsubscribe only runs when you press it, only to `https:`
  links on the public internet (never your home network), and never follows redirects.
- **Check who a draft is addressed to.** Drafts reply to the sender, or to the
  address in the email's `Reply-To` header if it has one, just as Gmail's own Reply
  button does. A spoofed `Reply-To` would show up in the draft's *To* line, so glance
  at it before you press Send.
- **What goes to Anthropic:** for mail the rules are unsure about, the sender, subject
  and first ~4,000 characters of the body. For drafts, the recent thread. Nothing else
  leaves GitHub or Google. Set `llm.enabled: false` for zero AI.
- **Scopes:** `gmail.modify` (can't permanently delete) and `calendar.readonly`.

## Costs

| | Cost |
|---|---|
| GitHub Actions, public repo, hourly (or every 15 minutes with an outside timer) | $0 |
| Gmail + Calendar API | $0 |
| Claude classification (Haiku 5.5, only unsure mail, batched) | ~$0.10-0.50/month at 100 emails/day |
| Claude reply drafts (Opus 5.5, max 3 per run) | ~$1-4/month depending on how much mail needs replies |
| Hard cap | `llm.monthly_budget_usd` (default $5): after that, rules only until the 1st |

To spend less: `drafts.enabled: false`, or `llm.draft_model: claude-sonnet-5-5` (about
half the cost), or `llm.enabled: false` (free). Prices are in
`src/inboxish/config.py` and can be overridden in config.

> Private repo instead? GitHub's free tier includes 2,000 Actions minutes a month. A
> 15-minute schedule uses about 2,900, so change the cron to `*/30` (about 1,450) to
> stay free.

## Development

```bash
pip install -e ".[dev]"
python -m pytest -q          # 250+ tests, no network
```

Layout: `src/inboxish/` holds `pipeline.py` (a triage run), `classify/rules.py`
(free layer), `llm.py` (Claude), `providers/` (Gmail, Calendar, in-memory fakes),
`brief.py` / `digest.py` / `templates/`, `store.py` (SQLite), `state.py`
(encryption), `web/` (dashboard) and `cli.py`.
