# StreamNet Backend – Wartung

Alle Befehle laufen auf dem Server im Ordner `/opt/appdata/streamnet-backend`:

```
cd /opt/appdata/streamnet-backend
```

Inhalt: [Automatik](#was-automatisch-passiert) · [Admin-Panel](#im-admin-panel-rubrik-wartung) · [Skript `db-cleanup.js`](#von-hand-aufräumen-db-cleanupjs) · [Alle Optionen](#alle-optionen) · [Alle Schritte](#alle-schritte) · [Rezepte](#rezepte) · [Panel-Buttons vs. Skript](#panel-buttons-und-skript) · [Backup](#backup-und-wiederherstellen) · [Dateien verkleinern](#dateien-verkleinern-optional) · [Messen](#messen) · [Updates und Migrationen](#updates-und-migrationen) · [Zahlen im Panel](#warum-zahlen-im-panel-verschieden-sind)

## Was automatisch passiert

Das Backend räumt selbst auf: fünf Minuten nach dem Start und danach alle sechs Stunden. Welche Arten von Zeilen dabei entfernt werden, wählst du im Admin-Panel unter **Wartung → Automatische Wartung**: je Art ein Schalter und, wo es passt, eine Frist. Jede Änderung wird sofort gespeichert und steht im Audit-Protokoll.

| Art | Entfernt | Standard |
|---|---|---|
| Tote Logins | Logins, die widerrufen oder abgelaufen sind, seit mehr als N Tagen | an, 7 Tage |
| Abgelaufene Einmal-Codes | TV-Kopplungscodes, Discord-Logins und Passwort-Reset-Tokens, die seit mehr als **1 Tag** abgelaufen sind | an |
| Lange stille Geräte | Geräte, die seit N Tagen nichts gemeldet haben, samt Live-Status und Ereignissen | aus, 30 Tage |
| Ersetzte Geräte | Geräte, die seit N Tagen still sind, obwohl ein neueres Gerät derselben Art desselben Accounts aktiv ist | aus, 3 Tage |
| Alte App-Start-Ereignisse | Ereignisse älter als N Tage; je Gerät bleibt das neueste | aus, 7 Tage |

Gültige Logins, Snapshots, Profildaten und Accounts fasst die Automatik nie an, auch wenn alles eingeschaltet ist. „Verwaiste Profildaten“ und „Inaktive Accounts löschen“ gibt es dort bewusst nicht. Logins und Einmal-Codes werden in kleinen Stücken gelöscht (2000 Zeilen je Befehl, höchstens 50 Stücke je Tabelle und Lauf), Geräte und Ereignisse mit denselben Schritten und Regeln wie auf der Seite „Schritte wählen“. Nur ein Lauf gleichzeitig arbeitet.

Die „Einmal-Codes“ sind **nicht** die Anmeldung eines Fernsehers. Ein Kopplungscode ist nur während der Kopplung gültig (10 Minuten) und wird danach nie mehr gelesen. Die Anmeldung, die der Fernseher dabei erhält, ist eine Zeile bei den Logins, und die entfernt keine Automatik, solange sie gültig ist.

Prüfen, ob und was gelöscht wurde (es steht nur dann eine Zeile im Log, wenn etwas gelöscht wurde):

```
docker compose logs streamnet-backend --since 24h | grep -i maintenance
```

Abschalten: im Admin-Panel unter **Wartung** den Schalter „Automatische Wartung“ ausstellen. Er und die Auswahl der Arten werden gespeichert, gelten auch nach einem Neustart und haben Vorrang vor der `.env`. Solange dort noch nie geschaltet wurde, entscheidet `MAINTENANCE_ENABLED=false` (dann `docker compose up -d`). Standard ist an.

## Im Admin-Panel (Rubrik „Wartung“)

Alles, was das Skript kann, gibt es auch in der Seitenleiste unter **Wartung**, ohne Terminal:

- **Zustand und Backup:** Größe der Datenbank und Backup-Werkzeug.
- **Automatische Wartung:** Hauptschalter, letzter und nächster Lauf (der letzte Lauf gilt seit dem Start des Backends) und je Art von Zeilen ein Schalter mit Frist.
- **Aufräumen:** alle acht Schritte des Skripts als Auswahl, mit den Fristen als Zahlenfelder. „Probelauf“ zeigt die Zahlen, ändert nichts und ist dasselbe wie der Trockenlauf des Skripts. „Ausführen“ ist erst nach einem Probelauf mit **denselben** Einstellungen möglich und fragt noch einmal nach.
- **Gefährlicher Schritt** („Inaktive Accounts löschen“) ist nie vorgewählt. Zum Ausführen muss `ACCOUNTS LÖSCHEN` eingetippt werden. Das prüft auch das Backend, nicht nur die Seite.
- **Tabellen:** Größe und Zeilenzahl je Tabelle mit einem Knopf „VACUUM FULL“ pro Tabelle, dazu „VACUUM“ und „VACUUM FULL“ für die ganze Datenbank.
- **Backup:** „Backup herunterladen“ erstellt mit `pg_dump` (Format `custom`, wie der Befehl unten) eine Datei und lädt sie herunter. Sie enthält alle Daten, auch Passwort-Hashes und Logins: sicher aufbewahren. Das Backup-Werkzeug steckt ab Backend 2.6.050 im Image; ist es nicht vorhanden, zeigt die Seite das an.
- **Verlauf:** die letzten Läufe von dieser Seite (Aufräumen, VACUUM FULL, Backup) mit Admin und Ergebnis. Probeläufe werden nicht protokolliert. Jeder echte Lauf steht auch im Audit-Protokoll.

Es läuft immer nur eine Wartung gleichzeitig (auch zusammen mit der Automatik und dem Skript); ein zweiter Versuch bekommt „Gerade läuft schon eine andere Wartung“. Die Regeln der Schritte sind dieselben wie im Skript, beide benutzen denselben Code (`src/db-cleanup.js`).

## Von Hand aufräumen (`db-cleanup.js`)

Das Skript ist **immer erst ein Trockenlauf** und ändert nichts. Alle Schritte laufen in einer Transaktion, die am Ende zurückgenommen wird, die Zahlen des Trockenlaufs sind also genau die des echten Laufs. Das Skript gibt nur Zahlen und ID-Anfänge aus, nie E-Mails oder Inhalte.

**1. Trockenlauf**

```
docker compose exec streamnet-backend node scripts/db-cleanup.js --only=devices,events
```

**2. Backup** (vor jedem `--apply`, siehe [Backup](#backup-und-wiederherstellen))

```
docker compose exec -T postgres sh -lc 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --format=custom' > backups/streamnet-$(date +%Y%m%d-%H%M%S).dump
```

**3. Ausführen** (derselbe Befehl plus `--apply`)

```
docker compose exec streamnet-backend node scripts/db-cleanup.js --only=devices,events --apply
```

Ein Schritt, der einen Fehler hat, wird für sich zurückgenommen, die anderen laufen weiter; das Skript endet dann mit Fehlercode 1.

## Alle Optionen

| Option | Bedeutung | Standard |
|---|---|---|
| `--apply` | Änderungen wirklich speichern. Ohne die Option ist es ein Trockenlauf. | aus |
| `--only=a,b,c` | Nur diese Schritte ausführen (Komma ohne Leerzeichen). | `sessions,pairing,devices,superseded,events` |
| `--session-days=N` | Logins zählen als tot, wenn sie seit mehr als N Tagen widerrufen oder abgelaufen sind. | 7 |
| `--device-days=N` | Geräte entfernen, die seit mehr als N Tagen nichts gemeldet haben. | 30 |
| `--superseded-days=N` | Geräte als ersetzt entfernen, die seit mehr als N Tagen still sind, während ein neueres Gerät derselben Art aktiv ist. | 3 |
| `--event-days=N` | App-Start-Ereignisse entfernen, die älter als N Tage sind (das neueste je Gerät bleibt). | 7 |
| `--orphan-days=N` | Nur mit `--only=orphans`: Profildaten entfernen, die seit mindestens N Tagen als gelöscht markiert und unberührt sind. | 30 |
| `--account-days=N` | Accounts gelten als inaktiv nach N Tagen ohne jede Aktivität. | 90 |

Die Zahlen müssen ganze Zahlen ab 1 sein. Ein unbekannter Schrittname bricht sofort ab, bevor etwas angefasst wird.

## Alle Schritte

| Schritt | Was entfernt wird | Standard | Auch durch Automatik |
|---|---|---|---|
| `sessions` | tote Logins (widerrufen oder abgelaufen, älter als `--session-days`) | ja | wählbar (Standard an) |
| `pairing` | abgelaufene Einmal-Codes: TV-Kopplungscodes, Discord-Logins, Passwort-Reset-Tokens (älter als 1 Tag). Nicht die Anmeldung eines Fernsehers. | ja | wählbar (Standard an) |
| `devices` | Geräte, die länger als `--device-days` nichts gemeldet haben, samt Live-Status und Ereignissen | ja | wählbar |
| `superseded` | Geräte, die länger als `--superseded-days` still sind, obwohl ein neueres Gerät desselben Accounts, derselben Plattform, Art und Herkunft (sideload/play) aktiv ist. Eine Neuinstallation legt eine neue Geräte-Id an, der alte Eintrag bleibt sonst stehen und zählt doppelt (auch in „Version Stats“). | ja | wählbar |
| `events` | alte App-Start-Ereignisse; je Gerät bleibt das neueste | ja | wählbar |
| `orphans` | Daten gelöschter Profile in den Cloud-Snapshots, nur wenn die App das Profil als gelöscht markiert hat und seit `--orphan-days` nichts mehr daran geschrieben wurde (neue Revision und Audit-Eintrag je Account) | **nein** | nein |
| `accounts` | inaktive Accounts samt allen Daten | **nein** | nein |

`orphans` und `accounts` laufen nie von allein und nie ohne ausdrückliches `--only=`.

### Was es bewusst nicht gibt: Logins abmelden

Kein Schritt meldet **gültige** Logins ab, auch keine „doppelten“. Ein Gerät hält genau einen gültigen Login und erneuert ihn bei jeder Nutzung. Zwei gültige Logins mit gleichem Client, gleicher Browser-Kennung und gleicher IP lassen sich deshalb nicht von zwei echten Geräten unterscheiden: zwei Browser hinter demselben Router, ein Fernseher, der nur selten läuft. Ein früherer Schritt `duplicates` hat am 02.12.2026 um 06:39 genau so 145 Logins von 48 Accounts abgemeldet. 126 davon waren älter als 7 Tage, aber noch gültig, also selten benutzte Geräte, überwiegend Web-Browser und TV-Kopplungen. Die Nutzer mussten sich neu anmelden. Der Schritt wurde in Backend 2.6.054 entfernt. Entfernt werden nur Logins, die schon widerrufen oder abgelaufen sind (`sessions` und die Automatik).

### `accounts` genauer

Das ist endgültig und löscht den Account mit allen Daten. Der Trockenlauf listet nur ID-Anfänge, Anlegedatum und letzten Sync:

```
docker compose exec streamnet-backend node scripts/db-cleanup.js --only=accounts
```

Ein Account zählt nur dann als inaktiv, wenn er seit `--account-days` weder Gerätemeldung noch Login, Sync oder Wiedergabe hatte. Accounts auf einer alten App-Version, die deshalb kein Gerät melden, sind trotzdem aktiv und werden **nicht** erfasst, solange sie synchronisieren. Nach einem Backup:

```
docker compose exec streamnet-backend node scripts/db-cleanup.js --only=accounts --apply
```

Jede Löschung steht im Audit-Protokoll.

## Rezepte

Immer erst ohne `--apply` ausführen, dann Backup, dann mit `--apply`.

**Regelmäßig (alle paar Wochen)**: alles Standardmäßige

```
docker compose exec streamnet-backend node scripts/db-cleanup.js
```

**Nur Geräte und Ereignisse, mit den Standardfristen**

```
docker compose exec streamnet-backend node scripts/db-cleanup.js --only=devices,events
```

**Strenger: Geräte nach 7 Tagen, Ereignisse nach 1 Tag**

```
docker compose exec streamnet-backend node scripts/db-cleanup.js --only=devices,events --device-days=7 --event-days=1
```

Vorsicht bei `--device-days` mit sehr kleinen Zahlen: Geräte, die nur einmal pro Woche benutzt werden, verschwinden dann aus der Geräteliste und aus „Version Stats“, bis sie sich wieder melden. Beim Test auf der Kopie vom 01.12. wären es mit `--device-days=1` 285 Geräteeinträge gewesen. Das schadet den Geräten nicht (sie erscheinen beim nächsten Start neu), macht aber die Zahlen der Panel-Karten leer.

**Nur verwaiste Profildaten** (nie im Standardlauf)

```
docker compose exec streamnet-backend node scripts/db-cleanup.js --only=orphans --orphan-days=30
```

Entfernt werden nur Daten von Profilen, die in der App gelöscht wurden (die Löschmarkierung `profileDeletedAtById` steht im Snapshot) und an denen seit mindestens 30 Tagen nichts mehr geschrieben wurde. Daten ohne Löschmarkierung bleiben immer: ein Gerät kann ein Profil aus der Liste verloren haben, und dann sind Live-TV-Gruppen und Einstellungen genau diese Daten. Der Trockenlauf nennt, wie viele Profile aus diesem Grund bleiben. Einzelne Reste ohne Markierung lassen sich im Account-Bereich von Hand entfernen.

## Panel-Buttons und Skript

Im Account-Bereich „Danger Zone“ gibt es zwei Buttons für **einen** Account. Das Skript macht dasselbe für **alle** Accounts, aber vorsichtiger:

| Panel-Button (ein Account) | Entsprechung im Skript (alle Accounts) |
|---|---|
| „Offline-Geräte entfernen“ löscht jedes Gerät, das gerade nicht online ist (kein Lebenszeichen seit 90 Sekunden) | `devices` mit `--device-days=N`. Die engste Frist ist 1 Tag; eine Entsprechung für „sofort“ gibt es bewusst nicht. |
| „Alte Ereignisse bereinigen“ löscht alte Ereignisse (je Gerät bleibt das neueste), meldet aber niemanden ab | `events` mit `--event-days=1` |

Der Grund für die Frist: Bei allen Accounts auf einmal „alle Offline-Geräte“ zu löschen, leert die Geräteliste, „Version Stats“ und die Geräte-Chips bis sich alle Geräte neu melden.

## Backup und Wiederherstellen

Am einfachsten im Admin-Panel unter **Wartung → Backup herunterladen**. Oder auf dem Server per Befehl (Dateien liegen in `backups/`):

```
docker compose exec -T postgres sh -lc 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --format=custom' > backups/streamnet-$(date +%Y%m%d-%H%M%S).dump
```

Wiederherstellen (überschreibt die Datenbank; Backend vorher stoppen):

```
docker compose stop streamnet-backend
docker compose exec -T postgres sh -lc 'pg_restore -U "$POSTGRES_USER" -d "$POSTGRES_DB" --clean --if-exists --no-owner' < backups/DATEINAME.dump
docker compose start streamnet-backend
```

Alte Backups bleiben liegen; räume sie von Hand auf, wenn der Platz knapp wird.

## Dateien verkleinern (optional)

Gelöschte Zeilen gibt PostgreSQL nur zur Wiederverwendung frei. Die Dateien schrumpfen erst nach `VACUUM FULL`. Das sperrt die Tabelle kurz (bei diesen Größen Sekunden), am besten zu einer ruhigen Zeit. Im Admin-Panel gibt es dafür unter **Wartung → Größe und VACUUM** einen Knopf je Tabelle und zwei Knöpfe für die **ganze Datenbank** (`VACUUM` und `VACUUM FULL`), oder per Befehl:

```
docker compose exec postgres psql -U streamnet -d streamnet -c "vacuum full account_sessions"
docker compose exec postgres psql -U streamnet -d streamnet -c "vacuum full app_usage_events"
```

Für die ganze Datenbank, ohne Tabelle:

```
docker compose exec postgres psql -U streamnet -d streamnet -c "vacuum (analyze)"
docker compose exec postgres psql -U streamnet -d streamnet -c "vacuum full"
```

`vacuum (analyze)` sperrt nichts und macht freien Platz wieder nutzbar. `vacuum full` schreibt nacheinander jede Tabelle neu und sperrt sie dabei jeweils kurz. An einer Kopie der Datenbank mit 21 MB: 0,4 s bzw. 2,5 s, Zeilen und Inhalte unverändert, 21 MB → 19 MB. Beides löscht keine Daten.

Größe der Tabellen ansehen:

```
docker compose exec postgres psql -U streamnet -d streamnet -c "select relname, pg_size_pretty(pg_total_relation_size(relid)) from pg_catalog.pg_statio_user_tables order by pg_total_relation_size(relid) desc limit 8"
```

## Messen

Zahlen zu Snapshots, Pushes und auffälligen Accounts, ohne etwas zu ändern. Es werden nur Größen und Anzahlen ausgegeben, nie Inhalte oder E-Mails (Accounts nur mit dem Anfang ihrer ID):

```
docker compose exec streamnet-backend node scripts/sync-stats.js
```

Das Skript hat fünf Teile; mit `--only=` (Komma ohne Leerzeichen) wählst du einzelne:

| Teil | Was gemessen wird |
|---|---|
| `snapshots` | Größe der Snapshots (Median, p90, p99, Maximum), Snapshots über 1 MB, Revisionen je Account |
| `sections` | die größten Abschnitte der Snapshots, summiert über alle Accounts |
| `compression` | was gzip einem Push sparen würde (rechnet jeden Snapshot einmal durch, der aufwendigste Teil bei vielen Accounts) |
| `tables` | Zeilen, Accounts und Größe von Wiedergabeverlauf, Gesehen-Markierungen, Geräteliste und App-Start-Ereignissen, dazu `watch_state` nach Typ |
| `pushes` | Pushes der letzten 7 Tage (angenommen, ohne Änderung, Konflikte) und die 10 Accounts mit den meisten Pushes der letzten 24 Stunden (braucht die Migrationen 015 und 016) |

```
docker compose exec streamnet-backend node scripts/sync-stats.js --only=pushes,tables
```

Im Admin-Panel gibt es dieselben fünf Messungen unter **Wartung → Messen** als Schalter mit „Messung starten“; ein fehlgeschlagener Teil wird für sich gemeldet, die anderen laufen weiter. Laufend aktualisiert zeigen die Rubriken „Sync Stats“ und „Version Stats“ die wichtigsten Zahlen.

## Updates und Migrationen

Neue Backend-Version einspielen:

```
docker compose pull && docker compose up -d
```

Der Container wendet Datenbank-Migrationen **nicht** von allein an. Enthält ein Update eine Migration (im `CHANGELOG.md` genannt), danach einmal:

```
docker compose exec streamnet-backend npm run migrate
```

Danach im Browser Strg+F5, damit das Panel neu geladen wird.

## Warum Zahlen im Panel verschieden sind

Im Dashboard stehen drei Zahlen zu Geräten, die sich bewusst unterscheiden:

| Wo | Beispiel | Was gezählt wird |
|---|---|---|
| Balken „Aktive Geräte pro Tag“ | 37, 42, 62, 65, 37, 43, 11 | Geräte, die an **diesem Tag** aktiv waren. Ein Gerät, das an mehreren Tagen läuft, steht in jedem dieser Balken. |
| Kreis „Genutzte Geräte“ | 112 | **verschiedene** Geräte im ganzen Zeitraum, jedes nur einmal |
| Versionsstand „In der Geräteliste · 30 Tage“ | 39 | Geräte, die **jetzt in der Geräteliste** stehen und sich in den letzten 30 Tagen gemeldet haben |

- Die Balken und der Kreis kommen aus dem Aktivitätsverlauf. Er bleibt erhalten, auch wenn ein Gerät später aus der Geräteliste entfernt wird. Die Summe der Balken ist deshalb größer als der Kreis. Der heutige Tag ist noch nicht vorbei, sein Balken ist kleiner.
- Der Versionsstand liest nur die Geräteliste, weil nur dort die App-Version steht. Geräte, die entfernt wurden („Offline-Geräte entfernen“, Schritt `devices`), fehlen dort, bis sie sich wieder melden. Das passiert beim nächsten Start der App von selbst. Beispiel vom 02.12.: 112 Geräte im Kreis, 39 davon noch in der Liste, 73 entfernt.
- Deshalb ist die Massen-Bereinigung der Geräteliste mit sehr kurzen Fristen nicht zu empfehlen, solange du die Versionszahlen nutzt: Die Karte sieht danach leer aus, ohne dass etwas Echtes fehlt.
- Webplayer-Browser zählen als eigenes Gerät, und löscht ein Browser seine Daten, entsteht eine neue Kennung. Das erhöht die Zahlen im Verlauf.

Tage im Diagramm sind UTC-Tage (der Tag beginnt um 01:00 Uhr MEZ bzw. 02:00 Uhr MESZ).

**Geräte unter „Unbekannt“** sind Geräte, die weder in der Geräteliste noch in einem App-Start-Ereignis bekannt sind. Seit Migration 017 speichert der Verlauf Plattform und Gerätetyp, sodass entfernte Geräte nicht mehr dort landen.

## Wie oft?

- Automatik: nichts zu tun.
- `db-cleanup.js`: alle paar Wochen, zuerst als Trockenlauf. Sind die Zahlen klein, ist nichts nötig.
- `VACUUM FULL`: nur wenn die Datenbank spürbar gewachsen ist.
