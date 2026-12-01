# StreamNet Backend – Wartung

Alle Befehle auf dem Server, im Ordner `/opt/appdata/streamnet-backend`:

```
cd /opt/appdata/streamnet-backend
```

## Was automatisch passiert

Das Backend räumt selbst auf: fünf Minuten nach dem Start und danach alle sechs Stunden. Es löscht nur Zeilen, die niemand mehr nutzen kann:

- Logins, die widerrufen oder abgelaufen sind, seit mehr als **7 Tagen**
- TV-Kopplungscodes, Discord-Logins und Passwort-Reset-Tokens, die seit mehr als **1 Tag** abgelaufen sind

Gültige Logins, Geräte, Ereignisse, Snapshots und Accounts fasst die Automatik nie an.

Prüfen, ob und was gelöscht wurde:

```
docker compose logs streamnet-backend --since 24h | grep -i maintenance
```

Abschalten: in der `.env` `MAINTENANCE_ENABLED=false` setzen, dann `docker compose up -d`.

## Von Hand aufräumen (Geräte, Ereignisse, verwaiste Profildaten)

Das Skript `db-cleanup.js` ist **immer erst ein Trockenlauf** und ändert nichts. Alle Zahlen im Trockenlauf sind genau die des echten Laufs.

**1. Trockenlauf**

```
docker compose exec streamnet-backend node scripts/db-cleanup.js --only=devices,events,orphans
```

**2. Backup** (vor jedem `--apply`)

```
docker compose exec -T postgres sh -lc 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --format=custom' > backups/streamnet-$(date +%Y%m%d-%H%M%S).dump
```

**3. Ausführen**

```
docker compose exec streamnet-backend node scripts/db-cleanup.js --only=devices,events,orphans --apply
```

| Schritt | Was entfernt wird |
|---|---|
| `sessions` | tote Logins (macht auch die Automatik) |
| `pairing` | abgelaufene Kopplungen und Tokens (macht auch die Automatik) |
| `devices` | Geräte, die seit 30 Tagen nichts gemeldet haben, samt Ereignissen |
| `events` | alte App-Start-Ereignisse; je Gerät bleibt das neueste |
| `orphans` | Daten gelöschter Profile in den Cloud-Snapshots (neue Revision und Audit-Eintrag je Account) |
| `accounts` | inaktive Accounts, **nur auf ausdrücklichen Wunsch** |

Ohne `--only` laufen `sessions`, `pairing`, `devices`, `events` und `orphans`, aber **nie** `accounts`.

Fristen ändern (Standard in Klammern): `--session-days=7`, `--device-days=30`, `--event-days=7`, `--account-days=90`.

### Inaktive Accounts löschen

Das ist endgültig und löscht den Account mit allen Daten. Erst der Trockenlauf, er listet nur ID-Anfänge, Anlegedatum und letzten Sync:

```
docker compose exec streamnet-backend node scripts/db-cleanup.js --only=accounts
```

Ein Account zählt nur dann als inaktiv, wenn er seit `--account-days` weder Gerätemeldung noch Login, Sync oder Wiedergabe hatte. Accounts, die auf einer alten App-Version laufen und deshalb kein Gerät melden, sind trotzdem aktiv und werden **nicht** erfasst, solange sie synchronisieren. Nach einem Backup:

```
docker compose exec streamnet-backend node scripts/db-cleanup.js --only=accounts --apply
```

## Dateien verkleinern (optional)

Gelöschte Zeilen gibt PostgreSQL nur zur Wiederverwendung frei. Die Dateien schrumpfen erst nach `VACUUM FULL`. Das sperrt die Tabelle kurz (bei diesen Größen Sekunden), am besten zu einer ruhigen Zeit:

```
docker compose exec postgres psql -U streamnet -d streamnet -c "vacuum full account_sessions"
docker compose exec postgres psql -U streamnet -d streamnet -c "vacuum full app_usage_events"
```

Größe der Tabellen ansehen:

```
docker compose exec postgres psql -U streamnet -d streamnet -c "select relname, pg_size_pretty(pg_total_relation_size(relid)) from pg_catalog.pg_statio_user_tables order by pg_total_relation_size(relid) desc limit 8"
```

## Messen

Zahlen zu Snapshots, Pushes und auffälligen Accounts, ohne etwas zu ändern:

```
docker compose exec streamnet-backend node scripts/sync-stats.js
```

Dasselbe, laufend aktualisiert, zeigen im Admin-Panel die Rubriken „Sync Stats“ und „Version Stats“.

## Wie oft?

- Automatik: nichts zu tun.
- `db-cleanup.js`: alle paar Wochen, zuerst als Trockenlauf. Sind die Zahlen klein, ist nichts nötig.
