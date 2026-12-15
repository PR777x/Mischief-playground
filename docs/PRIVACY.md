# inboxish privacy policy

inboxish is a personal, self-hosted tool. Each copy is set up and run by one person
for their own Gmail account. There is no company, server or database behind it that
collects anyone's data.

## What it accesses

- **Gmail** (`gmail.modify` scope): reads incoming mail to sort it, adds labels,
  optionally archives mail the owner chose to archive, moves mail to Trash only for
  senders the owner muted or chose to clear out, creates reply drafts (never sends
  them), and sends the morning brief and weekly digest only to the owner's own
  address. It cannot permanently delete mail.
- **Google Calendar** (`calendar.readonly` scope): reads upcoming events for the
  morning brief. It never changes the calendar.

## Where data goes

- Sorting decisions, senders, subjects and one-line summaries are kept in a small
  database that is encrypted with a key only the owner holds, and stored in the
  owner's own GitHub account (GitHub Actions cache and artifacts, kept for 2 days).
- If the owner turns on AI features, the sender, subject and start of the body of
  some emails (and the recent thread for reply drafts) are sent to the Anthropic API
  using the owner's own API key, under Anthropic's API terms.
- If the owner turns on phone pushes (`notify.ntfy_topic`), each push (who an email
  is from and, unless `notify.include_subject` is off, its subject) is sent through
  the ntfy service (ntfy.sh, or the server the owner sets) to the owner's phone.
  Pushes are off by default.
- Nothing is sold, shared or used for advertising. No data goes anywhere else.

## Google API Services User Data Policy

inboxish's use of information received from Google APIs adheres to the
[Google API Services User Data Policy](https://developers.google.com/terms/api-services-user-data-policy),
including the Limited Use requirements.

## Removing access and data

Revoke access at any time at <https://myaccount.google.com/permissions>. Deleting the
GitHub repository, or its Actions caches and artifacts, deletes the stored state.

## Contact

Questions: open an issue in this repository.
