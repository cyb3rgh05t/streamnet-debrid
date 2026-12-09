-- The Resend webhook (admin panel, Einstellungen > E-Mail): Resend reports what became of every mail (delivered,
-- bounced, marked as spam ...). One row for the webhook that was created at Resend, with its signing secret encrypted
-- (src/secret-box.js), and the received events. An event is stored once per delivery id, so Resend's retries do not
-- count twice. Nothing is removed automatically: an admin clears the events in the panel when wanted.
create table if not exists resend_webhook (
  id smallint primary key default 1 check (id = 1),
  webhook_id text not null,
  signing_secret_enc text not null,
  endpoint text not null,
  events text[] not null,
  created_at timestamptz not null default now()
);

create table if not exists mail_events (
  id text primary key,
  event_type text not null,
  email_id text,
  recipient text,
  subject text,
  detail text,
  occurred_at timestamptz not null,
  received_at timestamptz not null default now()
);

create index if not exists mail_events_received_idx on mail_events (received_at desc);
create index if not exists mail_events_type_idx on mail_events (event_type, occurred_at desc);
