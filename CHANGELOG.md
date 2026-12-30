# Changelog

Alle erwähnenswerten Änderungen an diesem Projekt werden in dieser Datei dokumentiert.

## [Unreleased]

## [2.6.076] - 2026-12-30

- Android, Quellenliste: **Die Anzeige „x/y Addons geprüft“ zeigt immer die echte Anzahl.** Kam die Quellenliste aus dem Zwischenspeicher, meldete die Suche pauschal „1/1“ statt der Zahl der Quellen (Streaming-Addons, Telegram, Usenet). Zusammen mit IPTV VOD stand dann „2/2“, bei einer frischen Suche „3/3“. Das war nur die Anzeige, geprüft wurden immer alle Quellen.
- Android, Anmeldung: **Der Wechsel auf einen anderen Account übernimmt keine Addons und Einstellungen des vorherigen Accounts mehr.** Nur das Abmelden leerte den lokalen Speicher. Meldete sich ein anderer Account direkt an (Cloud-Login per Code oder E-Mail), blieben dessen Addons und Einstellungen lokal liegen, galten als neuer als die Cloud-Daten und wurden in den neuen Account hochgeladen. Ändert sich die Account-ID, werden jetzt die lokalen Einstellungen geleert und Trakt abgemeldet, bevor die Cloud-Daten des neuen Accounts geladen werden. Addons, die schon in einen Account hochgeladen wurden, müssen einmal von Hand entfernt werden. Nicht auf einem Gerät mit zwei Accounts geprüft.

## [Backend 2.6.139] - 2026-12-29

- Backend, Anmeldung: **Ein Login, dessen Erneuerung unterwegs verloren ging, meldet sich nicht mehr ab.** Jede Erneuerung (`/auth-refresh`) widerruft den alten Token und gibt einen neuen aus. Kam die Antwort nie an (Netzfehler, App beendet, TV ausgeschaltet), hielt das Gerät nur noch den widerrufenen Token, und der nächste Versuch endete mit 401 und Abmeldung. Der alte Token gilt jetzt noch 120 Sekunden und wird mit einer weiteren Erneuerung beantwortet. Die Dauer steht im Admin-Panel unter Einstellungen → Server-Werte („Schonfrist alter Login-Token“, 0 bis 600 Sekunden, 0 = aus); sie gilt sofort, ohne Neustart und ohne `.env`. Von einem Admin oder durch ein Passwort-Zurücksetzen widerrufene Logins bleiben tot, auch über einen älteren Token. Neue Spalten `account_sessions.replaced_by` und `server_settings.refresh_reuse_grace_seconds` (Migration `028_session_rotation.sql`). Ein abgelehnter Token steht jetzt mit Grund (`unknown`, `expired`, `revoked`, `rotated`) im Log („Refresh token rejected“), damit sich eine unerwartete Abmeldung künftig nachvollziehen lässt. Ausgangspunkt: Beim Account comnau@gmail.com endeten zwei TV-Logins kurz nach einer Erneuerung, ohne dass der Server sie widerrufen hatte.

## [Web 2.6.057] - 2026-12-29

- Web, Anmeldung: **Mehrere Tabs melden sich nicht mehr gegenseitig ab.** Erneuerten zwei Tabs den gemeinsamen Login gleichzeitig, wurde der zweite abgelehnt und löschte den Login für alle Tabs. Ein Tab übernimmt jetzt zuerst den Login, den ein anderer Tab schon gespeichert hat, und fragt den Server nur, wenn niemand sonst erneuert hat.

## [Web 2.6.056] - 2026-12-28

- Web-Player, IPTV: **Playlist, Sender, EPG und VOD-Katalog laden wieder immer.** Die Anfragen an den IPTV-Anbieter wurden nach einem Fehler (401, 403, 429, 5xx), nach mehr als 30 Anfragen pro Minute oder nach 5 Sekunden Wartezeit mit „IPTV provider requests are temporarily paused“ abgelehnt, auch bei „TV jetzt aktualisieren“. Jetzt werden sie nur noch eingereiht (höchstens 2 gleichzeitig, 500 ms Abstand) und nie mehr abgelehnt. Das Limit des serverseitigen Proxys (Fallbacks „proxy“) bleibt unverändert. Nicht im Browser gegen einen echten Anbieter geprüft.

## [2.6.075] - 2026-12-25

- Android, Home (TV): **Der Billboard-Badge wechselt jetzt zusammen mit dem Hero.** Bisher schaltete er beim Blättern sofort um, noch bevor der Hero-Titel wechselte, und verschwand dann beim Wechsel, um wieder einzublenden. Er richtet sich jetzt nach dem Titel, den der Hero gerade zeigt, und blendet mit dessen Text aus und ein. Auf dem TV noch nicht angesehen.

## [2.6.074] - 2026-12-25

- Android, Wiedergabe: **Behoben: Release-Build 2.6.073 stürzte beim Abspielen ab** (`VerifyError` in der R8-verkleinerten `PlayerScreen`, die riesige Funktion überschritt die Registergrenze des Verifiers). `PlayerScreen` ist jetzt `@NonRestartableComposable`, wodurch der Restart-Code entfällt und die Klasse sauber verifiziert (lokal mit R8-Build und `dex2oat verify` geprüft: 0 Fehler).

## [2.6.073] - 2026-12-24 (Backend 2.6.138, Web 2.6.055)

- Android, Home (TV): **Der Hero-Text wechselt weich statt hart.** Wenn ein anderer Titel den Hero übernimmt (beim Blättern durch das Billboard, bei der automatischen Weiterschaltung, beim Wechsel zwischen Billboard und normalen Zeilen oder von Zeile zu Zeile), blenden Logo, Metadaten, Beschreibung und Badge kurz aus (160 ms), warten wie der Hintergrund, bis der Fokus zur Ruhe gekommen ist, und blenden mit dem neuen Titel zusammen mit dem Hintergrund wieder ein (520 ms). Beim schnellen Durchblättern flackert der Text dadurch nicht mehr bei jeder Zeile. Das Logo blendet beim Laden weich ein (220 ms), statt aufzuploppen. Auf dem TV noch nicht angesehen.

- Web-Player 2.6.055: **Manuelle Titelsuche in der IPTV-Playlist, wie in der App.** In der Quellenauswahl gibt es bei einer Xtream-Playlist den Knopf „In IPTV-Playlist suchen“: Titel eintippen, wie ihn die Playlist nennt, den richtigen Eintrag mit „Verknüpfen“ wählen. Die Verknüpfung gilt für diesen Titel und dieses Profil, wird im Browser gemerkt und in der Cloud gespeichert (`iptvManualVodLinksByProfile`), also auch in der Android-App und in jedem anderen Browser. Verknüpfte Einträge stehen als „Von dir verknüpft“ in der Liste und müssen nicht mehr vom automatischen Abgleich gefunden werden. Typprüfung und Tests sauber; im Browser noch nicht angesehen.
- Backend 2.6.138: **Der Cloud-Stand führt die manuellen IPTV-Verknüpfungen aller Geräte zusammen.** Pro Titel gewinnt für dieselbe Playlist die neuere Verknüpfung, Verknüpfungen anderer Playlists bleiben, und ein Gerät, das noch nicht synchronisiert hat, löscht die der anderen nicht. Der Abschnitt gehört zu den profilbezogenen Daten (wird beim Löschen eines Profils mit entfernt). Keine Migration nötig.
- Android, Quellen: **Die manuellen IPTV-Verknüpfungen werden mit der Cloud abgeglichen** (Konto-Snapshot, pro Profil), so gelten sie auch im Web-Player und auf anderen Geräten, und umgekehrt.
- Android, Dialoge: **Alle Buttons in Dialogen und Popups sehen jetzt aus wie im „App schließen?“-Dialog:** Akzent-Umriss mit gedämpftem Text, gefüllt mit der Akzentfarbe, sobald der Button den Fokus hat. Am Handy und Tablet ist die Hauptaktion gefüllt, die übrigen sind umrandet (die Buttons sind dort etwas höher). Betrifft u. a. die Eingabeformulare der Einstellungen (Usenet, Addons, Playlists), Cloud-Anmeldung, Kopplung, Trakt/MDBList/Discord, Update, Profil- und PIN-Dialoge, Trennen-/Löschen-Abfragen (rot), Katalog-Pakete, Home-Server-Bibliotheken, Wiedergabefehler, Programmdetails und die IPTV-Suche. Die Symbole in einigen Buttons entfallen.

- Android, Quellen: **Manuelle Titelsuche in der IPTV-Playlist (Xtream-VOD).** Findet die App für einen Film oder eine Serie keine Quelle, weil die Playlist den Titel anders nennt, steht im Quellen-Dialog unter „IPTV VOD“ die Zeile „Klicken, um in deiner IPTV-Playlist zu suchen“. Man tippt den Titel, wie ihn die Playlist nennt, wählt den richtigen Eintrag, und StreamNet merkt ihn sich pro Profil und Titel (nach TMDB- oder IMDb-ID). Verknüpfte Einträge stehen danach zuerst in der Liste, mit dem Hinweis „Von dir verknüpft“, und müssen nicht mehr vom automatischen Abgleich gefunden werden. Bei Serien gilt die Verknüpfung für die ganze Serie; die Folge wird über Staffel und Folge in dieser Serie gesucht. Aus ARVIO übernommen und auf die eine Xtream-Playlist angepasst; auf einer echten Playlist noch nicht ausprobiert.

## [2.6.072] - 2026-12-24

- Android, Home (TV): **Billboard ruhiger.** Das Grund-Badge („Merkliste“ / „Beliebt“) sitzt jetzt ganz rechts in der Logo-Zeile. Das Hero-Logo blitzt nicht mehr als Titeltext auf (Text nur, wenn es kein Logo gibt oder es nicht lädt), und das Vorladen der Logos passt jetzt zur richtigen Zeile (das Billboard verschob die Zeilen um eins). Die Billboard-Slides werden vorab geladen. Auf dem TV noch nicht geprüft.
- Android, Home: **Leichter Staffel-Check für „Weiter schauen“** (aus ARVIO #1167 übernommen, auf die eigene Struktur angepasst). Die Prüfung, ob eine nächste Folge schon erschienen ist, lädt nur noch die Folgenliste der Staffel statt der ganzen Serie. Gilt für alle Quellen.
- Android, Wiedergabe: **Heimserver-Sitzungen (Jellyfin/Emby/Plex) werden gemeldet.** Start, Fortschritt und Ende der Wiedergabe gehen an den Heimserver, damit dort der Fortschritt stimmt (aus ARVIO #1189/#1190 übernommen). Noch nicht gegen einen echten Heimserver geprüft, nur mit Tests.
- Android, MDBList: **Verlauf wird nur einmal gelesen.** Filme, Folgen und Serienfortschritt kommen aus einer gemeinsamen Abfrage von `/sync/watched` statt aus dreien, ohne HTTP-Cache. Der Stand liegt auf dem Gerät und wird beim nächsten Start mit einem einzigen `last_activities`-Aufruf bestätigt; nur bei Änderungen wird neu gelesen. Eigene Markierungen und fertig geschaute Titel erzwingen eine Neuprüfung. Bei Fehlern bleibt der letzte Verlauf stehen.
- Android, Trakt/MDBList: **Fortschritt pro Serie wird auf dem Gerät gemerkt.** Trakt: Antwort von `shows/{id}/progress/watched` bis 60 Minuten, gebunden an Serien-Datensatz und Konto-Aktivität. MDBList: „Als Nächstes“ pro Serie bis 6 Stunden, gebunden an deren Verlauf; ein fehlgeschlagener TMDB-Zugriff wird nicht gemerkt. Nach einem Trakt-Limit (429) pausieren die Serien-Abfragen (60 s, verdoppelt bis 30 min, Retry-After gilt) und die zuletzt gemerkte Antwort wird gezeigt. Auf echten Konten noch nicht geprüft; löscht man die Dateien `mdblist_watched_*`, `mdblist_up_next_*`, `trakt_show_progress_*`, wird alles neu gelesen.

## [Web 2.6.054] - 2026-12-24

- Web-Player, Einstellungen → TV: **„TV jetzt aktualisieren“ lädt die Playlist wirklich neu.** Der Knopf holte bisher nur die bis zu 6 Stunden gespeicherte Kopie, deshalb passierte scheinbar nichts. Jetzt werden Playlist, Xtream-Antworten und der VOD-Katalog neu geladen (auch über die Aktualisieren-Knöpfe in Live TV), danach erscheint „TV aktualisiert: N Sender“. Liefert der Anbieter nichts, bleibt die alte Liste stehen und der Fehler wird gemeldet.
- Web-Player, IPTV-VOD: **Bessere Treffer im VOD-Katalog.** Der Titelvergleich folgt jetzt den Regeln der Android-App: Akzente, Umlaut-Schreibweisen („Müller“ = „Mueller“), „&“, führendes „The“ und ein Jahr am Titelende zählen nicht; ein Titel wie „2012“ bleibt gültig. Serien mit oder ohne Titelzusatz werden bei passendem Jahr erkannt, eine weggelassene Fortsetzungsnummer bei Filmen ebenfalls. Ein Titeltreffer mit widersprüchlicher TMDB- oder IMDb-ID wird verworfen. Ein fehlgeschlagener Katalog-Download wird nicht mehr 30 Minuten als leerer Katalog gemerkt.

## [Backend 2.6.137] - 2026-12-24

- Backend: **Die Vorseite `/panels` ist ruhiger.** Der Schimmer hinter den Logos ist weg, und beim Überfahren einer Karte reagiert nur noch der „Öffnen“-Knopf (er füllt sich mit der Akzentfarbe); Logo, Titel und Text der Karte sind nicht mehr anklickbar. Mit der Tastatur bleibt die Karte fokussierbar. Keine Migration nötig.

## [Backend 2.6.136] - 2026-12-23

- Backend, Admin-Panel: **Neue Einstellungsgruppe „Usenet“** (kontoweit) in den Remote-Config-Einstellungen für neue Konten und einzeln pro Konto: „Usenet-Releases in Quellen“, niedrigste und höchste Auflösung, bevorzugte Quelle, Sprache, kleinste und größte Datei, CAM/TS ausblenden und Sortierung. Anbieter- und Indexer-Zugangsdaten sind Text und werden in der App eingerichtet (sie werden dort mit der Cloud abgeglichen und im Admin-Panel geschwärzt). Keine Migration nötig.

## [2.6.071] - 2026-12-23

- Android, Quellen: **Usenet (NNTP) als neue Quelle** (Einstellungen → Quellen → Usenet, auf dem Handy unter „Quellen“). Eigenen Usenet-Anbieter (optional mit Backup-/Block-Account) und mindestens einen Newznab-Indexer eintragen; Filme und Folgen zeigen dann Usenet-Releases unter „Quellen“, StreamNet streamt sie direkt vom Anbieter, ohne den ganzen Download abzuwarten. Spielt einfache Video-Posts und unkomprimierte (stored) RAR-Sets; passwortgeschützte oder komprimierte Archive und fehlende Artikel werden mit einer klaren Meldung angezeigt. Qualitätsfilter (Auflösung, Größe, Quelle, Sprache, CAM/TS ausblenden, Sortierung). Die Sprache steht standardmäßig auf „Automatisch“ und folgt der Standard-Audiosprache des Profils (bei Auto/Original der App-Sprache, bei „Keine“ kein Filter); gibt es dann kein passendes Release, zeigt Usenet alles. Aus ARVIO übernommen; auf einem echten Anbieter noch nicht geprüft, nur mit den mitgelieferten Tests.
- Android, Quellen: **Die Usenet-Einstellungen werden mit der Cloud abgeglichen** (Anbieter, Indexer und Qualität, wie die anderen kontoweiten Einstellungen pro Feld mit Zeitstempel) und lassen sich im Admin-Panel als Remote-Config und pro Konto setzen. Ein Gerät ohne eigene Einrichtung übernimmt die Werte; ein bereits eingerichtetes Gerät wird nie von einem leeren, nicht gestempelten Stand überschrieben. Zugangsdaten liegen damit auch im Cloud-Snapshot.
- Android, Einstellungen: **Nach der Usenet-Seite geht es in derselben Rubrik weiter** (statt in „Oberfläche“), und der D-Pad-Fokus ist auf der Usenet-Seite sichtbar (Zurück-Pfeil mit Akzentrahmen, Start auf der ersten Zeile).
- Android, Einstellungen: **Handy und Tablet haben jetzt dieselben 17 Rubriken wie der TV** – gleiche Gruppen (Profil, Wiedergabe, Quellen, System), gleiche Reihenfolge, gleiche Namen und Symbole. Jede Rubrik ist eine eigene Seite mit denselben Zeilen wie am TV (neu: Profile, Discord, Sprache, Untertitel, KI-Untertitel, Offline, Netzwerk, Info & Updates; Usenet öffnet seine eigene Seite).
- Android, Offline: **Downloads senden die Header der Quelle** (Referer, User-Agent, Token) wie der Player und lösen die Quelle vor dem Download neu auf, damit abgelaufene oder geschützte Links nicht fehlschlagen. Vor dem Start wird der freie Speicher geprüft („Nicht genug freier Speicher“).
- Android, Offline: **Ohne Verbindung öffnet die App direkt die gespeicherten Titel**, wenn welche vorhanden sind. Ein mit PIN geschütztes Profil geht weiter zuerst zur Profilauswahl.
- Android, Live TV: **Der Guide hält höchstens 1 Tag Vergangenheit** (bisher 2 Tage), da kein Catchup angeboten wird. Das spart Speicher und Arbeit beim Einlesen großer EPG-Dateien.

## [2.6.070] - 2026-12-23

- Android, Home (TV): **Home-Billboard überarbeitet.** „Weiter schauen“ ist aus dem Billboard entfernt, es mischt nur noch Merkliste und Beliebt („Billboard-Inhalte“: Gemischt, Nur Merkliste, Nur Beliebt; ein früher gewähltes „Nur Weiter schauen“ gilt als Gemischt). Die Slides werden bei jedem App-Start aus den ersten 12 Titeln jeder Quelle neu gemischt. Der Grund steht als Akzent-Badge mit Icon neben dem Hero-Logo, die Leiste zeigt nur Pfeile und Punkte. Den Akzent-Rahmen hat sie nur mit Fokus auf dem Billboard. Das Billboard läuft auch bei Fokus in der Navigationsleiste weiter. Auf dem TV noch nicht geprüft.
- Android, Merkliste (TV): **Neues Aussehen nach dem ARVIO-Upstream.** Tabs als Text mit Akzentbalken, Titelanzahl, Typ-Filter, Sortieren, Suche und Aktualisieren rechts daneben, darunter ein Hero mit Logo, Fakten und Beschreibung des fokussierten Titels. Die Quellen stehen als Chip-Reihe über dem Raster statt in einer Spalte links, das Raster nutzt die volle Breite, und das Titelbild liegt hinter der ganzen Seite. Suche und Sortierung sind jetzt auf Deutsch. Auf dem TV noch nicht geprüft.

## [Backend 2.6.135] - 2026-12-23

- Backend: **Die Billboard-Einstellung „Billboard-Inhalte“ kennt „Nur Weiter schauen“ nicht mehr** (Gemischt, Nur Merkliste, Nur Beliebt). Die App-Einstellungen im Admin-Panel (Remote-Config und Einzel-Configs) sind so geordnet wie in der TV-App: Oberfläche, Wiedergabe, Sprache & Region, Untertitel, KI-Untertitel, Live TV, Netzwerk (Trailer-Einstellungen in „Wiedergabe“, Werte und Standardwerte unverändert).
- Backend: **Die Vorseite `/panels` hat zwei neue Karten, „Web-Player“ und „Cloud-Konto erstellen“,** in einem Bereich „Für Nutzer“. Die vier Panels (Cloud, IPTV, NZBStreamer, Komandorr) stehen darunter unter „Verwaltung“. Neu gestaltet mit Akzent-Schimmer, Schatten und Hover-Effekt. Keine Migration nötig.

## [Backend 2.6.134] - 2026-12-22

- Backend, Admin-Panel (Wartung → Messen): **Die Messergebnisse lassen sich exportieren.** Nach einer Messung gibt es die Knöpfe „Export JSON“ (alle Werte, wie sie der Server liefert) und „Export CSV“ (Semikolon-getrennt mit BOM, öffnet in Excel direkt mit Umlauten und Spalten). Der Export enthält genau, was die Seite anzeigt, nichts zusätzlich. Nach dem Export verschwinden die Ergebnisse von der Seite wieder, die nächste Messung beginnt sauber.

## [Backend 2.6.133] - 2026-12-22

- Backend, Admin-Panel (Wartung): **„Inaktive Accounts löschen“ ist jetzt abgesichert.** Die Frist darf nicht mehr unter 30 Tagen liegen (Eingabefeld, Server und Skript `db-cleanup.js` lehnen kleinere Werte ab), damit ein Tippfehler nicht Nutzer löscht, die nur ein oder zwei Wochen pausiert haben. Der Probelauf listet jeden betroffenen Account jetzt mit E-Mail-Adresse, Anlegedatum und letztem Sync (bis 100 Einträge) statt nur mit einem ID-Anfang. Anlass: Ein Lauf mit 10 statt 90 Tagen hat 47 Accounts gelöscht.

## [2.6.069] - 2026-12-22

- Android, Player: **Eine in den Details gewählte Quelle startet jetzt mit ihren Format-Hinweisen und der Quellenliste.** Extensionslose HLS-Links der Addons (Hinweis „HLS“ im Namen oder in der Beschreibung) werden als HLS geöffnet statt als Datei, und bei einer kaputten Quelle wechselt der Player sofort zur nächsten, statt auf die eigene Quellensuche zu warten. Bei „Format nicht erkannt“ gibt es keinen zweiten Versuch mit derselben Quelle mehr, wenn andere zur Auswahl stehen (spart bis zu 45 Sekunden). Aus ARVIO übernommen und angepasst.
- Android, Cloud-Sync: **Abgleich mit der Cloud läuft nicht mehr im Main-Thread und mit Hintergrund-Priorität.** Download, Auswerten und Anwenden des Snapshots sowie der Upload konkurrieren damit auf schwachen TV-Boxen nicht mehr mit Bild, Ton und Player (weniger Ruckler beim Live-Streamen, wenn ein anderes Gerät desselben Profils synct).
- Android, Live TV: **Ein anderes Gerät desselben Profils schaltet nicht mehr deinen laufenden Sender um.** Solange Live TV offen ist, bleibt die lokale Sitzung (zuletzt gespielter Sender, Kategorie) bei einem Cloud-Abgleich unangetastet; nach dem Verlassen von Live TV gilt wieder der zuletzt auf einem anderen Gerät gesehene Stand.
- Android, Live TV: Beim Start wird der Guide-Index aus SQLite nicht mehr mit der gekürzten Warm-Cache-Kopie überschrieben.

- Android, Live TV: **XZ-komprimierte EPG-Guides (`.xml.xz`) werden unterstützt**, zusätzlich zu `.gz` (aus ARVIO übernommen).
- Android, Player: **Spulen in MKV-Dateien ohne Index (Cues) springt nicht mehr auf 0:00 zurück**; MP3/AAC/AMR-Streams ohne Index lassen sich ebenfalls spulen.
- Android, Trailer: **YouTube-Trailer bleiben seltener schwarz** (aktualisierter Android-VR-Client, einmaliger Neuversuch mit frischer Sitzung).
- Android, Weiter schauen: Zeitstempel werden als Zeitpunkte verglichen, nicht als Text; dadurch wird bei verschiedenen Zeitzonen-Versätzen die richtige Folge gewählt.
- Android, TV: Absturz „FocusRequester is not initialized“ beim Wechsel in Listen behoben.
- Android, Sammlungen: Titel laden sechs statt zwei gleichzeitig (schnellere erste Seite).
- Android, Quellen: Der Cache für aufgelöste Streams unterscheidet nun nach Anfrage-Headern, damit eine Quelle keine abgelaufenen Zugangs-Header einer anderen verwendet.
- Android, Einstellungen (Handy): Zurück aus der Kategorienliste führt zur TV-Quellen-Seite, und Taps auf leere Flächen einer Unterseite erreichen die Liste dahinter nicht mehr.

## [Backend 2.6.132] - 2026-12-22

- Backend, Admin-Panel: **Die App-Einstellungen (Remote-Config und Einzel-Configs) sind so geordnet wie in der TV-App:** Oberfläche, Wiedergabe, Sprache & Region, Untertitel, KI-Untertitel, Live TV, Netzwerk. Die Trailer-Einstellungen stehen jetzt in „Wiedergabe“, „Spoiler unscharf“ unter „Oberfläche“, „Zuerst besten Treffer suchen“ bei „Untertitel“, „Hinweise für Hörgeschädigte entfernen“ bei „KI-Untertitel“ und die Ladestatistik unter „Netzwerk“. Werte und Standardwerte bleiben gleich. Keine Migration nötig.

## [2.6.068] - 2026-12-22

- Android, Home (TV): **Neues „Für dich“-Billboard (Einstellungen → Oberfläche → „Home-Billboard“, standardmäßig aus).** Ein großes Banner oben auf Home, das Weiter schauen, Merkliste und Beliebtes mischt und mit Links und Rechts blätterbar ist; die Position zeigt eine Leiste mit Grund („Weiter schauen“, „Merkliste“, „Heute beliebt“) und Punkten. Der Rahmen der Leiste ist am Billboard akzentfarben, sonst normal; steht der Fokus in der Navigationsleiste, bleiben nur die Punkte. Es blättert nach 8 Sekunden von selbst weiter, auch bei Fokus in der Navigationsleiste. „Billboard-Inhalte“ wählt zwischen Gemischt, Nur Weiter schauen, Nur Merkliste und Nur Beliebt (zu wenige Titel: Rückfall auf Gemischt). Beides wird pro Profil mit der Cloud abgeglichen. Auf dem TV geprüft: Aufbau, Blättern, Leiste; das Autoscroll und die Auswahl der Inhalte sind noch nicht auf dem TV geprüft.
- Android, Details (TV): **In der Episodenreihe ist die vorherige Folge links angeschnitten**, wie auf Home. Der Fokusrahmen bleibt auf der ersten sichtbaren Karte.
- Android, Home: **Weniger Netzwerk und Cache-Schreiben im Hintergrund.** Der minütliche Cloud-Abgleich lädt den Stand nur noch, wenn er sich geändert hat (`/account-sync-revision`); Home- und Weiter-schauen-Cache werden nur geschrieben, wenn sich der Inhalt ändert; Trakt wird für „Weiter schauen“ höchstens alle 20 Minuten gefragt, wenn sich dort nichts getan hat; Verlaufsereignisse und der Launcher-Abgleich werden zusammengefasst. Ältere Backends ohne diesen Endpunkt laden weiter wie bisher.

## [Backend 2.6.131] - 2026-12-22

- Backend: **Neue Profil-Einstellungen „Home-Billboard“ und „Billboard-Inhalte“** (Gemischt, Nur Weiter schauen, Nur Merkliste, Nur Beliebt) im Katalog unter „Home & Oberfläche“. Sie sind pro Konto im Admin-Panel einstellbar und füllen die Remote-Config für neue Konten. Keine Migration nötig.

## [Backend 2.6.130] - 2026-12-22

- Backend: **Registrierung mit Bestätigung: neue Seite „Prüfe dein E-Mail-Postfach“.** Bisher erschien nach „Konto erstellen“ ein Dialog mit „Webplayer öffnen“, „Android-App herunterladen“ und Screenshots, obwohl das Konto noch gar nicht existierte (es entsteht erst mit dem Klick auf den Link in der Mail). Jetzt kommt eine eigene Seite mit Cloud-Logo, der Adresse, drei Schritten (Mail öffnen, Link klicken, danach anmelden) und einem Hinweis auf den Spam-Ordner. Beim TV-Koppeln steht der Schritt mit dem Code dabei. Dieselbe Seite erscheint, wenn man sich mit einer noch unbestätigten Adresse anmeldet. Die Seite nach dem Klick auf den Link in der Mail („E-Mail bestätigt“) zeigt jetzt das Cloud-Logo, den Sprachumschalter (EN | DE, dieselbe Pill wie auf der Anmeldeseite; die Wahl wird gespeichert und gilt für alle StreamNet-Seiten) und die Buttons „Web-Player öffnen“ und „Android-App herunterladen“; bei einem abgelaufenen oder ungültigen Link gibt es die Buttons nicht. Außerdem erschienen die Links und Screenshots auch in Fehlerdialogen („Konto konnte nicht erstellt werden“), weil `hidden` von der Layout-Regel überstimmt wurde; das ist behoben. Wird das Konto sofort angelegt (ohne Mail-Dienst), bleibt alles wie bisher. Auf allen Seiten ist jetzt Deutsch die Standardsprache (die Anmeldeseite richtete sich bisher nach der Browsersprache); gespeichert ist die Wahl unter `streamnet:lang`. Keine Migration nötig.

## [Web 2.6.053] - 2026-12-22

- Web-Player: **Sprachumschalter auf der Anmeldeseite.** Oben rechts steht dieselbe Pill (EN | DE) wie auf der StreamNet-Cloud-Anmeldeseite; Deutsch ist Standard. Bisher ließ sich die Sprache erst nach der Anmeldung in den Einstellungen ändern. Der Chip „TV-Kopplung“ und der Platzhalter „E-Mail“ waren auf Englisch noch deutsch und folgen jetzt der Sprache. Die Überschrift heißt jetzt „StreamNet Cloud Portal“ (ohne Bindestriche, ebenso „StreamNet Konto erstellen“), und die Anmeldemaske zeigt statt des Titeltexts das StreamNet-Cloud-Logo (bei „Konto erstellen“ und „Passwort zurücksetzen“ steht der Titel darunter). Typprüfung und Tests sauber, im Browser (lokaler Dev-Server) geprüft.

## [2.6.067] - 2026-12-21

- Android, Quellen: **Es startet keine falsche Folge mehr, wenn es für eine Folge noch kein passendes Release gibt** (z. B. noch nicht auf Deutsch erschienen). Bei Serien, die keine Anime sind, fragt die App den Addon nicht mehr über den Anime-Weg an, der bei fehlender Folge Releases anderer Staffeln lieferte. Releases, deren Name eindeutig eine andere Staffel oder Folge nennt, werden zusätzlich verworfen.
- Android, Player: **Gibt es für eine Serienfolge keine Quelle, geht der Player zurück zu den Details** und zeigt dort den Hinweis „Für diese Folge gibt es noch keine Quelle. Möglicherweise existiert noch kein Release in deiner Sprache.“ Der Fehlerdialog erscheint dabei nicht mehr. Das gilt auch bei Auto-Play zur nächsten Folge.
- Android, Player: **Die Quellensuche zählt IPTV-VOD und Heimserver mit** („Quellensuche – 1/2 Quellen abgefragt“ statt nur Addons) und aktualisiert Zähler und Fortschritt auch, wenn VOD oder Heimserver zwischen zwei Addon-Antworten fertig werden.
- Android, Player: **IPTV-VOD wird bei Auto-Play zur nächsten Folge nicht mehr übergangen.** Die bevorzugte Quelle der Vorfolge ließ die Wartezeit auf VOD bisher ganz entfallen; jetzt wartet der Player bis zu 2 Sekunden, sonst bis zu 5 Sekunden. Im Diagnose-Log steht zusätzlich die Quellenliste zum Zeitpunkt der Auswahl.

## [Backend 2.6.129] - 2026-12-21

- Backend, Admin-Panel: **Neuer Schalter „Trailer im Kino-Modus“ unter Trailer.** Zusammen mit „Trailer in Karten“ ergibt er die drei Trailer-Darstellungen der App (Karte, Hintergrund, Kino). „Trailer in Karten“ hat einen erklärenden Hinweis.

## [Web 2.6.052] - 2026-12-21

- Web: **Der Web-Player kennt die Einstellung „Trailer im Kino-Modus“ und behält sie beim Speichern.** Eine eigene Einstellung im Web-Player gibt es dafür nicht; der Wert wird nur mit der Cloud abgeglichen, damit er beim Speichern nicht verloren geht.

## [2.6.066] - 2026-12-21

- Android, Home (TV): **Die Einstellung „Trailer in Karten“ ist jetzt „Trailer-Darstellung“ mit drei Varianten.** *Karte* spielt den Trailer in der fokussierten Karte, *Hintergrund* hinter dem Home statt des Hintergrundbilds (Reihen und Titel bleiben sichtbar, Pfeiltasten navigieren normal) und *Kino* im Vollbild, bis eine Taste gedrückt wird. Zurück beendet den Kino-Trailer jetzt ebenfalls. Vorher blendete der Hero-Modus immer alles aus, und Zurück ging nicht. Die Beschreibungen der Trailer-Einstellungen sind verständlicher. Die Auswahl wird mit der Cloud abgeglichen und steht im Admin-Panel unter Trailer (Karte = „Trailer in Karten“ an, Kino = „Trailer im Kino-Modus“ an). Auf dem Emulator geprüft, auf dem TV nicht.
 YouTube liefert Trailern ohne Echtheits-Token nur noch das erste Videostück und sperrt den Rest, deshalb musste bisher der eingebettete YouTube-Player einspringen. Die App holt sich jetzt eine anonyme Besucher-Kennung und fragt zusätzlich als „visionOS“-Client an. Dieser liefert einen HLS-Stream, der vollständig ausgeliefert wird. Karten, Hero und Vollbild laufen damit wieder mit dem richtigen Zuschnitt, sofortigem Start und ohne Pause-Symbol oder Titelleiste. Der eingebettete Player bleibt als Rückfall, falls YouTube auch das nicht ausliefert. Auf dem Emulator geprüft, auf dem TV nicht.

## [Backend 2.6.128] - 2026-12-21

- Backend, Admin-Panel: **Die Status-Karten haben Icons.** Die Kacheln oben im Dashboard (Accounts, Snapshots, Geräte online, Gültige Logins, Events, Datenbank) zeigen ihre Symbole jetzt auch dort; sie waren dort bisher ausgeblendet. Die Versions-Karten (Backend, Web, Android) und die Abschnitte „System & Laufzeit“, „Cloud-Daten & Aktivität“ und „Speicher & Auslastung“ haben ebenfalls ein Icon. Alle Statistik-Kacheln (Version Stats, Sync Stats, IPTV-Panel, Accounts, Webhook, Passwort-Resets, Remote Config) wählen ihr Icon automatisch nach der Beschriftung, in der Farbe der Kachel.

## [2.6.065] - 2026-12-21

- Android, Player: **Nach dem Ende einer Folge ohne Nachfolger schließt sich der Player.** Bei der letzten Folge, bei einer noch nicht erschienenen oder unbekannten nächsten Folge und bei ausgeschaltetem Auto-Play blieb der Player auf einem schwarzen Bild stehen. Jetzt geht es wie bei Filmen zurück zu den Details.
- Android, Start: **Die App startet schneller.** Mehrere Sync- und Analyse-Dienste werden nicht mehr vor dem ersten Bild aufgebaut, sondern erst im Hintergrund. Auf dem Emulator war der Kaltstart etwa 5 bis 11 Prozent kürzer; auf einem schwachen TV nicht gemessen.
- Android, Start: **Das Baseline-Profil deckt mehr Code ab.** Es enthält jetzt auch die neueren Bildschirme und Dialoge, damit sie nach einem Update schneller anlaufen.

## [2.6.064] - 2026-12-19

- Android, Trailer: **Trailer starten schneller.** Der YouTube-Player lädt schon kurz vor Ablauf der eingestellten Wartezeit im Hintergrund, die Suche nach einem Direktstream läuft parallel, und das Bild blendet danach sofort samt Ton ein statt nach 4,5 Sekunden Verzögerung. Dabei kann YouTubes Pause-Symbol kurz im Bild aufblitzen.

## [2.6.063] - 2026-12-19

- Android, Trailer: **Trailer laufen wieder auf Home und in den Details.** YouTube liefert Trailer nicht mehr als direkten Videostream aus, deshalb blieb das Bild schwarz oder auf dem Fanart stehen. Die App spielt sie jetzt bei Bedarf über YouTubes eingebetteten Player. Das Video füllt Karte und Vollbild im richtigen Seitenverhältnis, YouTubes Titel- und Pause-Anzeigen bleiben ausgeblendet, und der Ton beginnt erst, wenn das Bild sichtbar ist (auf Home gilt weiter „Trailer-Ton“). Dafür startet ein Trailer nach etwa 4 Sekunden Ladekreis. Endet er, schließt sich die Vollbild-Ansicht in den Details von selbst; startet er nicht, kommt die Meldung „Trailer nicht verfügbar“.
- Android, Einstellungen: **Die Symbole sind in der Akzentfarbe.** Gilt für alle Zeilen, Konten, Navigationseinträge und die Listen für Live-TV, Widgets und Erweiterungen; Warnsymbole bleiben rot.
- Android, Home: **Die Live-TV-Reihe ist heller.** Sendungsbild und Senderbild werden weniger abgedunkelt, der Text bleibt lesbar.
- Android, Quellen: **Heimserver stehen vor den Addons.** Die Reihenfolge ist IPTV VOD, Heimserver (Plex, Emby, Jellyfin), Smart Play, danach die Addons; sie gilt für Liste, Reiter und die automatische Quellenwahl im Player. Der Heimserver zählt jetzt auch bei „x/y Addons geprüft“ mit.
- Android, Plex: **Doppelte Quellen sind weg.** Bei HEVC-10-Bit-MKV-Dateien gibt es zwei Wege (Kompatibel über HLS und Direct Play), die gleich aussahen; sie sind jetzt mit „Compatible (HLS)“ und „Direct Play“ beschriftet. Dieselbe Datei aus zwei Mediatheken wird nur noch einmal gezeigt.

## [2.6.062] - 2026-12-18

- Android, TV: **Dialoge und Popups haben jetzt den Navigationston.** Dialoge sind eigene Fenster, deren Tasten den Ton-Handler der App nie erreichten, deshalb war es dort still. Hoch, Runter, Links, Rechts und OK klicken jetzt auch in den Heimserver-, Konto- und Eingabedialogen, im App-Schließen-, Update-, PIN- und Profil-Dialog und in den Menüs (z. B. Kanal-Menü). Es gilt dieselbe Einstellung „Navigationston“. Auf dem TV nicht gehört.
- Android, Dialoge: **Der Akzent-Glow im Hintergrund ist auch beim App-Schließen-, Cloud-Setup- und Quellen-Suchfenster entfernt.** Die Personen-Karte nutzt den normalen App-Hintergrund statt eines festen lila Verlaufs.

## [2.6.061] - 2026-12-18

- Android, Details: **Regie und Team stehen in einer eigenen Reihe.** „Besetzung“ zeigt nur noch Darsteller, darunter folgt „Regie & Team“ mit Regie, Drehbuch, Produktion, Musik und Kamera (eine Kachel pro Person mit ihren Rollen, bis zu 12). Die Reihe lässt sich per D-Pad und auf dem Handy bedienen, und ein Klick öffnet die Personen-Karte. Besetzung und Team kommen aus derselben TMDB-Abfrage.
- Android, Details: **„Fortsetzen“ springt nach dem Schauen auf die nächste Episode.** Beim Zurückkommen vom Player blieb der Button auf der zuletzt gespielten Episode stehen, auch wenn sie fertig geschaut war. Eine fertige Episode wird jetzt nicht mehr festgehalten, und das Ziel wird nach dem Player-Ausstieg einmal neu berechnet, sobald Cloud-Verlauf und „nächste Episode“ gespeichert sind.
- Android, Live-TV (Netflix-Layout, TV): **Kategorie-Pillen und Kanal-Kacheln scrollen nicht mehr doppelt.** Compose scrollte beim Fokuswechsel zusätzlich mit einer Feder auf eine feste Position. Dadurch sprang die aktive Kategorie beim Wechsel von den Kanälen nach oben, und die Kacheln schwangen beim Anhalten vor und zurück. Beide Reihen positionieren sich jetzt nur noch selbst. Auf dem TV nicht geprüft.
- Android: **Der Cloud-Hinweis (Sitzung verloren, nicht erreichbar, Verbindung wird wiederhergestellt) sitzt unten mittig** wie die anderen Meldungen, mit demselben Abstand zur unteren Leiste, statt rechts unten.
- Telegram-Changelog: **Fettdruck und Links werden korrekt dargestellt.** `**fett**` erschien mit Sternchen; es wird jetzt zu Telegram-Fettdruck, `[Text](URL)` zu einem Link, und lange Zeilen werden nur noch an Satzenden geteilt, nie mitten in Fett oder Code.

## [2.6.060] - 2026-12-18

- Android, Heimserver: **Plex, Emby und Jellyfin haben jeweils eine eigene Anmeldung.** „Server hinzufügen“ und „Mit Code verbinden“ fragen zuerst den Servertyp ab (mit Logo) und zeigen danach einen Dialog mit passenden Feldern und Hilfetext. Passt die URL nicht zum gewählten Typ, kommt eine klare Meldung. Die Code-Anmeldung gibt es für Plex und Jellyfin, Emby unterstützt sie nicht.
- Android, Plex: **Anmeldung mit Benutzername und Passwort.** Neben dem X-Plex-Token kann man sich mit dem Plex-Konto anmelden; bei geteilten Servern wird automatisch der Server-Token aus der Kontoliste verwendet. Lehnt der Server die Anmeldung ab (401/403), wird das jetzt gemeldet, statt „verbunden“ ohne Mediatheken anzuzeigen. Konten mit Zwei-Faktor-Authentifizierung bekommen einen Hinweis auf Token oder Code.
- Android, Heimserver: **Mediatheken sind nach dem Verbinden sofort da** (PIN, URL und Token). Vorher wurden sie nur im Hintergrund geladen, sodass die Kataloge zunächst 0 Mediatheken sahen, und „Verbindung testen“ konnte geladene Mediatheken leeren. Im Dialog „Mediatheken verwalten“ gibt es „Mediatheken neu laden“, und „Neu laden“ und „Fertig“ sind per D-Pad erreichbar.
- Android, Plex: **Verbindungsaufbau robuster.** Adressen werden mit kurzen Timeouts geprüft (6 s statt 30 s), lokale Server haben zusätzlich `http://IP:Port` als Rückfall, und schlägt die System-DNS für plex.tv oder plex.direct fehl, wird per DNS-over-HTTPS (Cloudflare, Google) nachgefragt. Der Plex-Token steht nicht mehr in der URL der Ressourcenabfrage.
- Android, Einstellungen: **Discord hat eine eigene Rubrik unter „Konten“.** Trakt, MDBList, Simkl, Discord und die Heimserver zeigen ihre Logos.
- Android, Dialoge: **Einheitliches Design.** Der Akzent-Verlauf im Hintergrund und die kleinen Striche vor den Feldnamen sind weg, Feldnamen stehen in der Akzentfarbe, und alle Dialoge nutzen dieselbe Hintergrundfarbe, denselben Eckradius und denselben Akzentrahmen.

## [2.6.059] - 2026-12-15

- Android, Live-TV (Netflix, TV): **Kategorie-Pillen scrollen mit dem D-Pad ruhig und erreichen alle Pillen.** Die Zeile scrollt nur noch, wenn die fokussierte Pille den Rand verlassen würde, und dann nur um das fehlende Stück (vorher sprang sie bei Links/Rechts zum Anfang). Pillen rechts außerhalb des Bildes werden vor dem Fokuswechsel eingescrollt und sind damit erreichbar; die Ränder werden korrekt berechnet.

## [Backend 2.6.124] - 2026-12-14

- Backend, Admin-Panel: **Das Dashboard lässt sich auch auf Touch-Geräten per Drag & Drop umsortieren.** Auf Touch beginnt das Ziehen nur am Griff (⋮⋮) der Karte oder Box; der Rest scrollt wie gewohnt. Der Griff hat `touch-action: none`, ist auf Geräten mit grobem Zeiger größer und lässt keine Textauswahl zu. Mit der Maus ändert sich nichts. Keine Migration nötig, im Browser mit Strg+F5 neu laden.

## [2.6.058] - 2026-12-14

- Android, Live-TV (klassisch und Netflix, TV): **Kategorien und Kanäle lassen sich im Anordnungsmodus verschieben.** Im Long-Press-Menü gibt es „Anordnen…“ (statt „Nach oben/unten“ bzw. „Nach links/rechts“, „Ganz nach oben/links“ bleibt). Danach bleibt der Fokus auf dem Element, das D-Pad verschiebt es (Hoch/Links = nach vorn, Runter/Rechts = nach hinten, auch bei gehaltener Taste), OK oder Zurück beendet den Modus. Unten steht ein Hinweis.
- Android, Live-TV (Touch, Vollbild): **Die Senderliste (Knopf „SENDER“) lässt sich scrollen.** Sie ist ein Blatt mit den Kategorien als Chips und einer scrollbaren Liste (Logo, Sendung, Fortschritt); ein Tipp spielt den Sender, das X schließt. Vorher war es die D-Pad-Ansicht, die auf dem Handy abgeschnitten war und nicht auf Berührung reagierte.
- Android, Home: **Ein TV-Favorit von Home startet jetzt immer seinen Sender in Live TV.** Vorher blieb manchmal der alte Sender stehen, wenn Live TV schon einmal offen war (wiederhergestellter Zustand) oder ein anderer Anbieter gewählt war. Ein Aufruf mit Kanal stellt keinen alten Zustand mehr her und setzt den Anbieterfilter auf „Alle“.
- Android, Live-TV (Netflix-Layout): **Die Kategorie-Chips springen beim Wechsel zwischen Kategorien und Kanälen nicht mehr seitlich.** Runter lässt die Leiste stehen, Hoch bringt den Fokus auf die Kategorie zurück, bei der man weggegangen ist (vorher auf die gewählte, mit einem Sprung).
- Android, Live-TV (klassisches Layout, TV): **Die Kanalliste scrollt mit gehaltenem D-Pad flüssiger und springt nicht mehr.** Die fokussierte Zeile bewegt den Fokus selbst (statt über den ganzen Screen), die Nachbarzeile ist am Rand des Bildausschnitts schon aufgebaut, bei gehaltener Taste scrollt die Liste ohne Animation, und nach dem Nachladen eines neuen Kanalfensters bleibt der Fokus auf der Zeile, auf der man war (vorher sprang er auf die oberste sichtbare). Nur die fokussierte Zeile ist markiert. Auf einem Emulator mit D-Pad-Eingaben geprüft, auf dem Shield nicht.

## [Backend 2.6.127] - 2026-12-17

- Backend: **„Hoch“ bei den Sync Stats braucht jetzt zwei Stunden.** Bisher reichte eine einzige Stunde mit 40 oder mehr Pushes, auch wenn jemand nur eine Einstellung ausprobiert hat (z. B. ein Account mit 61 Pushes in einer Stunde und sonst 5 pro Stunde). Jetzt gilt „hoch“ erst, wenn mindestens zwei Stunden der letzten 24 über 40 liegen; „sehr hoch“ (ab 120 in einer Stunde) bleibt auch bei einer einzigen Stunde bestehen. In der Tabelle zeigt der Tooltip der Spitze, wie viele Stunden über 40 lagen. Gilt auch für das Konsolen-Werkzeug `scripts/sync-stats.js`. Keine Migration nötig.

## [Backend 2.6.126] - 2026-12-17

- Backend: **Sync-Tabelle übersichtlicher (Dashboard und Sync Stats).** Die „Geändert“-Chips haben jetzt eine eigene Spalte neben den Geräten, statt unter den Geräte-Chips zu stehen. Die Zahlen stehen rechtsbündig unter ihren Überschriften mit gleich breiten Ziffern, Nullen sind gedämpft, und auffällige Werte (hohe Spitze pro Stunde, Konflikte) sind farbig. Keine Migration nötig.

## [Backend 2.6.125] - 2026-12-16

- Backend: **Sync Stats nennt das geänderte Feld.** Bei „Geändert“ stand bisher nur der Abschnitt (z. B. „IPTV“). Jetzt steht für IPTV-Einstellungen und Profil-Einstellungen auch das Feld dabei, z. B. „IPTV: tvSession“ (nur der Name, nie der Inhalt). So zeigt sich bei zwei Geräten, die sich gegenseitig überschreiben, welche Einstellung sie hin- und herschieben. Pro Account werden jetzt bis zu sechs Einträge gezeigt. Gilt für neue Pushes, ältere Einträge bleiben wie sie waren. Keine Migration nötig.

## [Backend 2.6.124] - 2026-12-15

- Backend: **Zahnrad-Icon für „Einstellungen“.** Der Eintrag in der Sidebar hat jetzt dasselbe Zahnrad wie die Überschrift der Einstellungen-Seite. Keine Migration nötig.

## [Backend 2.6.123] - 2026-12-11

- Backend: **Remote Config: neu angelegter Home-Katalog zeigt Typ und Inhalt sofort.** Eine gerade hinzugefügte Reihe stand auf „Typ unbekannt“ und „Wird geladen…“, bis man die Seite aktualisiert hat, weil die Zeile nach dem Laden der Listen-Infos nicht neu gezeichnet wurde. Das passiert jetzt von selbst (nicht, solange man gerade in einem Feld der neuen Reihen tippt). Außerdem klarer benannt: „Eigene oder umgebaute Franchises“ (Art: „Eigenes Franchise“ oder „App-Franchise, Liste umgebaut“) und „Kleine Anpassungen an App-Collections“ (z. B. einzelne Titel ergänzt, anderes Cover). Keine Migration nötig.

## [Backend 2.6.122] - 2026-12-11

- Backend: **Remote Config in einzelne Karten unterteilt.** Statt einer großen Box hat die Seite jetzt eine Karte für Status und Bereichsauswahl und darunter je Bereich eigene Karten: Übersicht (Kennzahlen, Tabellen), Collections (Bereich, Liste, Formular), Home-Kataloge (Standard-Reihen, „Bei bestehenden Accounts anpassen“), Playlists und Add-ons (Default, Weitere, Accounts), App-Einstellungen und Anleitung. Eine leere Karte wird ausgeblendet. Keine Migration nötig.

## [Backend 2.6.121] - 2026-12-11

- Backend: **Sync Stats, Version Stats und Remote Config-Übersicht in je zwei Karten.** Oben stehen die Kennzahlen, darunter in einer eigenen Karte die Tabelle(n). Bei Version Stats bleibt der Erklärungstext zu den Kennzahlen in der oberen Karte. Eine Tabellen-Karte ohne sichtbare Tabelle wird ausgeblendet. Keine Migration nötig.

## [Backend 2.6.120] - 2026-12-11

- Backend: **Einstellungen-Karten mit dünnem Rand.** Die Karten auf der Seite Einstellungen hatten links einen dicken farbigen Rand. Der ist weg; sie haben jetzt einen dünnen Rand in der normalen Linienfarbe (`#3a3a3a`). Die anderen Seiten bleiben unverändert. Keine Migration nötig.

## [Backend 2.6.119] - 2026-12-11

- Backend: **Neues StreamNet-Cloud-Logo.** Das Logo im Admin-Panel und in den E-Mails ist das neue; die Mail-Variante (PNG) ist auf 840 Pixel Breite verkleinert, damit sie klein bleibt. Keine Migration nötig. Auf `/panels` öffnen die Karten das Panel jetzt in einem neuen Tab.

## [Backend 2.6.118] - 2026-12-11

- Backend: **Einheitliches Design in allen drei Panels.** Der Hintergrund (Viewport) ist `#141414`, der Inhalt liegt in einem `#1f1f1f`-Container, die Karten darin sind `#141414`. Das gilt für das Admin-Panel, NZBStreamer und Komandorr. Die Kopfzeile (Breadcrumb und Status) steht über dem Container statt darin, im Admin-Panel wie in Komandorr. Alle drei laden dieselbe Schrift (Inter, mitgeliefert statt vom System abhängig) und nutzen die Lucide-Icons. Der „Anmelden“-Button ist jetzt in der Akzentfarbe. Das Datum steht als „© 2014 – 2026“ (mit Leerzeichen), darunter „Developed with ♥ by cyb3rgh05t“ auf den Login-Seiten, `/panels` und der Startseite; die Mails zeigen das Datum ebenfalls mit Leerzeichen. Keine Migration nötig.

## [Backend 2.6.117] - 2026-12-11

- Backend: **IPTV-Panel auf `/panels` und dunklere Karten.** Die Vorseite hat eine vierte Karte „IPTV-Panel“ mit dem StreamNet-TV-Logo (2×2-Raster). Außerdem sind die Karten im Admin-Panel jetzt dunkler (`#141414`) auf einem `#1f1f1f`-Arbeitsbereich, wie im NZBStreamer. Auf `/panels` und im Komandorr-Theme „streamnet“ gilt dieselbe Aufteilung. Keine Migration nötig.

## [Backend 2.6.116] - 2026-12-11

- Backend: **Vorseite `/panels` mit App-Icon und Club-Logo.** Das Favicon ist jetzt das App-Icon (`streamnet-icon.svg`), und oben auf der Seite steht das StreamNet-Club-Logo statt der kleinen Überschrift „StreamNet“. Keine Migration nötig.

## [Backend 2.6.115] - 2026-12-11

- Backend: **Neue Vorseite unter `/panels`.** Eine Seite mit drei Karten (StreamNet Cloud, NZBStreamer, Komandorr), die auf `https://auth.mystreamnet.club/admin/`, `https://nzbstreamer.mystreamnet.club/admin/` und `https://komandorr.mystreamnet.club/` verlinken. Sie braucht keine Anmeldung und keine Daten vom Server (`public/panels.html`, auch mit `/panels/` erreichbar); die Logos der beiden anderen Panels liegen unter `/assets/panel-nzbstreamer.svg` und `/assets/panel-komandorr.svg`. Die Adressen stehen in den drei Links der Datei. Keine Migration nötig.

## [Backend 2.6.114] - 2026-12-11

- Backend, Admin-Panel: **Die senkrechten Striche neben den Menüpunkten der Seitenleiste sind entfernt.** Keine Migration nötig, im Browser mit Strg+F5 neu laden.

## [Backend 2.6.113] - 2026-12-11

- Backend, Admin-Panel: **Login und Seitenleiste im Stil von Komandorr.** Login: Logo und Satz „Geschützter Zugriff …“ stehen über der Karte; in der Karte stehen Benutzername und Passwort mit Symbol im Feld, ein Auge zum Anzeigen des Passworts und ein schlichter „Anmelden“-Knopf mit Schloss; darunter „© 2014–2026“. Die Überschriften „Control Room“ und „Admin Dashboard“ entfallen. Seitenleiste: Die Menüpunkte sind in Rubriken gruppiert (Übersicht, Cloud, Statistik, System). Die Rubrik-Überschriften stehen in der Akzentfarbe, ohne Symbol und ohne Auf-/Zuklappen, die Punkte darunter sind immer sichtbar. Keine Migration nötig, im Browser mit Strg+F5 neu laden.

## [Backend 2.6.112] - 2026-12-11

- Backend, Admin-Panel, Remote Config: **Die Franchise-Tabelle der Übersicht zeigt jetzt echte Film- und Serienzahlen.** Bisher standen dort nur die von Hand eingetragenen Titel, bei Franchises aus TMDB-Collections oder MDBList-Listen also 0. Jetzt werden die Filme der TMDB-Collections (neu: `GET /admin-api/catalog-config/collection-info`, braucht den TMDB-Schlüssel aus den Einstellungen) und die Filme und Serien der MDBList-Listen dazugezählt. Lässt sich eine Quelle nicht lesen, steht die Zahl mit „+“ („mindestens“) und einem Hinweis beim Überfahren. Außerdem sehen die Kacheln der Übersicht und die Eingabefelder der Remote-Config-Seite jetzt aus wie auf den anderen Seiten (gleiche Kacheln, keine eigenen Amber-Rahmen mehr an den Feldern). Keine Migration nötig, im Browser mit Strg+F5 neu laden.

## [Backend 2.6.111] - 2026-12-11

- Backend, Admin-Panel: **Version Stats und IPTV-Panel sind wieder je eine Seite.** Die Reiter sind weg: Version Stats zeigt „Wer hat nicht die aktuelle Version?“ und die Web-Player-Nutzung untereinander, das IPTV-Panel zeigt Aktuelle Verbindungen, Höchststände, Gerade gesehen und Womit geschaut wird untereinander. Der Bereich „Verlauf“ (24-Stunden-Diagramm) im IPTV-Panel ist entfernt. Die Messung läuft unverändert weiter, die Höchststände und „Spitze 24 Stunden“ stehen weiter in den Kacheln. Keine Migration nötig, im Browser mit Strg+F5 neu laden.

## [Backend 2.6.110] - 2026-12-11

- Backend, Admin-Panel: **Keine Farbverläufe mehr in den Karten.** Kacheln und Boxen auf Dashboard, Sync Stats, Version Stats, IPTV-Panel, Einstellungen, E-Mails, Wartung und Accounts haben jetzt eine flache Fläche statt des getönten Verlaufs; die farbigen Ränder, Beschriftungen und Zahlen bleiben. Ebenfalls entfernt: die farbigen Viertelkreise in der Ecke der Dashboard-Kacheln und Versionskarten, der Verlauf in den Warn- und Fehler-Bannern und im aktiven Menüpunkt. Keine Migration nötig, im Browser mit Strg+F5 neu laden.

## [Backend 2.6.109] - 2026-12-11

- Backend, Cloud-Konto-Seite und Admin-Panel: **Glow entfernt, Jahr auf der Konto-Seite.** Auf der Konto-Seite (`index.html`) steht unter der Karte jetzt „© 2014–2026“ (zählt automatisch weiter). Entfernt sind die leuchtenden Effekte: der Amber-Schein im Seitenhintergrund und im linken Bereich der Konto-Seite, der Verlauf in der Rückmeldungs-Karte, im Admin-Login der Amber-Schein in den Ecken, der Schein um das Logo und der leuchtende Schatten unter dem Anmelden-Knopf. Farbige Kacheln und Rahmen der Statistik-Seiten sind unverändert. Keine Migration nötig, im Browser mit Strg+F5 neu laden.

## [Backend 2.6.108] - 2026-12-11

- Backend, Admin-Panel: **Einheitliche Seitenbreite, ruhige Seitenleiste und die Farben des Nimbus-Panels.**
  - Ursache für die unterschiedlich breiten Seiten: Die Sprechblasen der „i“-Hinweise waren unsichtbar, aber vorhanden und ragten über den Rand. Seiten mit vielen Hinweisen (Dashboard, Accounts, Sync, Versionen, IPTV) ließen sich deshalb seitwärts verschieben, und die Seitenleiste wanderte mit. Die Blasen werden jetzt erst beim Überfahren gezeichnet, nichts kann die Seite mehr verbreitern, und der Platz für die Bildlaufleiste ist immer reserviert, damit kurze und lange Seiten gleich breit sind.
  - Seitenleiste fest 240 Pixel, Inhalt höchstens 1600 Pixel breit und mittig (wie im Nimbus-Panel).
  - Farben aus dem Nimbus-Panel (`app.css`): neutrales Grau statt Braun, gleiches Amber, Grün/Rot/Blau/Violett von dort; abgerundete Karten (12 px), Menü-Eintrag mit Amber-Verlauf, Tabellenkopf und Haupt-Knopf wie dort. Kleine Blau-Töne in einzelnen Anzeigen sind noch die alten.
  - Login: Zeile „© 2014–2026“ (das Jahr zählt automatisch weiter), der Anmelden-Knopf ist größer (46 statt 30 Pixel), Hintergrund mit Amber-Schein wie im Nimbus-Login.
  Keine Migration nötig, im Browser mit Strg+F5 neu laden.

## [Backend 2.6.107] - 2026-12-11

- Backend: **Logo-Dateien umbenannt, Mail-Logo neu erzeugt.** Die Dateien unter `public/assets` heißen jetzt einheitlich `streamnet-cloud-logo`, `streamnet-cloud-icon` und `streamnet-app-logo` (vorher ohne Bindestrich); alle Verweise (Panel, Cloud-Konto-Seite, Mails, `/assets`-Liste im Server, Doku, Tests) sind angepasst. Das PNG für die Mails war nach der Überarbeitung 12115 × 1126 Pixel groß (220 KB); es ist jetzt auf 840 × 78 Pixel verkleinert (18 KB, dreifach so scharf wie die angezeigten 280 Pixel) und ohne den leeren Rand oben. Die alten Adressen `/assets/streamnetcloud-*.…` gibt es nicht mehr; bereits versendete Mails zeigen das Logo deshalb nicht mehr. Keine Migration nötig.

## [Backend 2.6.106] - 2026-12-11

- Backend, E-Mails: **Mail-Fuß aufgeräumt.** Der Satz „Diese Nachricht kommt von StreamNet Cloud, weil zu deinem Account eine App-Version unter … angemeldet war.“ ist aus der Mail an alte Apps (Test und Versand) entfernt. Die letzte Zeile aller Mails lautet jetzt „© 2014–2026“ (das Jahr zählt automatisch weiter) statt „StreamNet Cloud“. Die Fußzeilen der Passwort- und Bestätigungsmail („Du bekommst diese Mail, weil …“) bleiben. Keine Migration nötig.

## [Web 2.6.051] - 2026-12-17

- Web-Player: **Live-TV-Umschalten löst nicht mehr bei jedem Kanal einen Cloud-Upload aus.** Jeder Kanalwechsel schrieb die Live-TV-Sitzung in die Einstellungen und schickte nach 1,2 Sekunden den kompletten Stand in die Cloud (bei Accounts wie `fighty@gmx.net` etwa alle 9 Sekunden, jedes Mal 280 KB). Ändert sich nur die Live-TV-Sitzung, geht der Upload jetzt höchstens alle 5 Minuten raus, wie schon in der Android-App; beim Verlassen oder Verstecken der Seite sofort. Jede andere Änderung wird weiter nach 1,2 Sekunden hochgeladen. Typprüfung und Tests sauber, im Browser nicht ausprobiert.

## [Web 2.6.050] - 2026-12-11

- Web-Player: **Ein abgelaufener IPTV-VOD-Katalog blockiert die Quellensuche nicht mehr.** Nach 30 Minuten wurde der Katalog (Filme und Serien) beim nächsten Öffnen eines Titels komplett neu geladen, und die Suche wartete darauf. Jetzt wird der vorhandene Katalog sofort benutzt und im Hintergrund erneuert. Nur beim allerersten Laden muss weiter gewartet werden. Typprüfung und Tests sauber, im Browser nicht ausprobiert.

## [2.6.057] - 2026-12-11

- IPTV-VOD: **Ein abgelaufener Katalog blockiert die VOD-Suche nicht mehr.** Der Film- und Serienkatalog gilt 6 Stunden. Danach lud die nächste Suche (Quellensuche und IPTV-only-Modus) ihn erst komplett neu, bei großen Anbietern 15 bis 28 Sekunden, und die Quellen kamen entsprechend spät. Jetzt wird der vorhandene Katalog sofort verwendet und im Hintergrund erneuert (höchstens alle 5 Minuten). Nur wenn noch gar kein Katalog gespeichert ist, wird wie bisher gewartet. Kompiliert, bestehende Tests laufen; auf einem Gerät noch nicht ausprobiert.

## [2.6.057] - 2026-12-11

- Android, Live-TV (Netflix-Layout): **Am Ende der Kategorie-Leiste stehen keine ausgeblendeten Kategorien mehr** (wie schon in der Touch-Leiste seit 2.6.055). Ausgeblendete Gruppen blendest du über die Einstellungen wieder ein.
- Android, Live-TV (Netflix-Layout): **Ein Klick auf eine Kategorie bringt den Fokus in die Kanalreihe**, sobald die Kanäle der Kategorie geladen sind (wie in der klassischen Seitenleiste). Bei einer leeren Kategorie bleibt der Fokus auf dem Chip.
- Android, Home: **Kommen neue Einträge vorne in eine Reihe (Weiterschauen, Zuletzt gesehen Filme/Serien), zeigt die Reihe wieder das erste Element.** Vorher blieb sie auf dem bisher ersten Eintrag stehen, die neuen lagen links außerhalb und waren nur durch Zurückscrollen zu sehen. Gilt für Reihen, die gerade nicht den Fokus haben, und auf dem Handy. Gebaut, auf einem Gerät nicht ausprobiert.

## [2.6.056] - 2026-12-10

- Wiedergabe: **Autoplay wartet bis zu 5 Sekunden auf IPTV-VOD.** Ist die VOD-Suche eingeschaltet und läuft noch, startet Autoplay nicht mehr sofort mit der ersten Addon-Quelle, sondern wartet höchstens 5 Sekunden auf das VOD-Ergebnis (bisher ca. 1,75 s). Kommt VOD früher oder ist die Suche früher ohne Treffer fertig, geht es sofort weiter. Gibt es VOD, wird es wie bisher allen Addon-Quellen vorgezogen. Eine ausdrücklich gewählte Quelle (z. B. beim Weiterschauen) wird nicht aufgehalten. Die Quellenliste war schon vorher VOD-zuerst und bleibt unverändert. Kompiliert, bestehende Autoplay-Tests laufen; auf einem Gerät noch nicht ausprobiert.

## [Backend 2.6.105] - 2026-12-10

- Backend, Admin-Panel: **„Mail an alte Apps“ merkt sich deinen Text.** Version, Betreff und Text werden beim Tippen automatisch auf dem Server gespeichert (nach kurzer Pause, Hinweis „Entwurf gespeichert.“) und sind nach Neuladen oder auf einem anderen Gerät wieder da. Neuer Button „Standardtext wiederherstellen“ verwirft den Entwurf. Gespeichert wird nur dieser eine Entwurf (in `catalog_config`), versendete Mails und Empfänger bleiben unverändert. Keine Migration nötig, es wird nichts gelöscht.

## [Web 2.6.049] - 2026-12-10

- Web-Player: **Der Wiedergabefortschritt geht beim Abspielen nur noch alle 5 Minuten in die Cloud** (vorher jede Minute), wie in der Android-App. Pause, Schließen, Wechsel in den Hintergrund und das Ende eines Titels speichern weiter sofort. Grund: Jeder Upload schickt den ganzen Cloud-Stand (bei einem Account etwa 150 KB); ein Titel, der nachts weiterläuft, erzeugte so 60 Uploads pro Stunde (im Dump vom 10.12. 104 Pushes in 8 Stunden von einem einzigen Handy-Browser). Es sind jetzt etwa 12 pro Stunde. Im Absturzfall (Tab geschlossen ohne Abschluss) kann die gemerkte Stelle bis zu 5 statt 1 Minute zurückliegen. Typprüfung und Tests sauber, im Browser nicht ausprobiert.

## [Backend 2.6.104] - 2026-12-10

- Backend, Admin-Panel: **Sync Stats zeigt den Web-Player in der Geräteliste.** Bei Accounts, die nur über den Web-Player syncen, stand in der Spalte „Geräte“ nur ein „—“. Jetzt erscheint dort ein Web-Chip mit der Version, einmal pro Version (ein Browser-Profil ist kein Gerät, deshalb wird nicht nach Gerätetyp getrennt). Version Stats ist unverändert. Keine Migration nötig, es werden keine Daten verändert.

## [Backend 2.6.103] - 2026-12-10

- Backend, Admin-Panel: **„Mail an alte Apps“ zeigt jetzt, wer die Mail bekommen würde.** Unter der Zeile „9 Accounts würden die Mail bekommen …“ steht eine Tabelle mit Empfänger, Version(en) und Zahl der Geräte, alphabetisch. Es ist genau die Liste, an die „An alle senden“ schickt. Sie ändert sich live mit dem Feld „Versionen unter“. Keine Migration nötig, es werden keine Daten verändert.

## [Backend 2.6.102] - 2026-12-10

- Backend, Admin-Panel: **Neuer Reiter „Gesendete Mails“ auf der Seite „E-Mails“: wer die Mails bekommt und wer nicht.** Jede Mail, von der Resend dem Server berichtet hat, steht mit Zeit, Empfänger, Betreff und Ergebnis in der Liste: „Angekommen“, „Unterwegs“, „Verzögert“ oder nicht angekommen („Abgelehnt“, „Gesperrt“, „Fehlgeschlagen“, „Als Spam markiert“, bei Problemen mit dem Grund darunter). Pro Mail zählt das Endergebnis: Schlechtes gewinnt vor „Zugestellt“ (eine Spam-Meldung nach der Zustellung bleibt ein Problem), „erst verzögert, dann zugestellt“ gilt als angekommen. Oben filtern die Knöpfe „Alle / Angekommen / Nicht angekommen / Unterwegs“ (mit Zahlen), darunter sucht ein Feld nach dem Empfänger, und die Liste hat Seiten zu 25. Neue Route `GET /admin-api/mail/sent`. Es erscheinen nur Mails, die gesendet wurden, nachdem der Webhook eingerichtet war; die Meldungen bleiben wie bisher gespeichert, bis du sie löschst. Keine Migration nötig, es werden keine Daten verändert.

## [Backend 2.6.101] - 2026-12-09

- Backend, Admin-Panel: **Die Problem-Liste unter E-Mails › Zustellung ist übersichtlicher.** Die langen Texte von Resend liefen vorher als eine Zeile aus der Karte heraus. Jetzt hat jede Spalte eine feste Breite, „Was“ ist eine farbige Plakette (rot: abgelehnt, als Spam markiert, fehlgeschlagen; orange: unterdrückt, verzögert), die Adresse steht fett, die Zeit gedämpft. Der Grund bricht auf höchstens zwei Zeilen um (der volle Text steht beim Darüberfahren), und die Art des Fehlers (z. B. „Transient · ContentRejected“) steht als kleine Marke davor. Keine Migration nötig, es werden keine Daten verändert.

## [Backend 2.6.100] - 2026-12-09

- Backend, Admin-Panel: **Die Statistik-Karten auf der Seite „Accounts“ sitzen jetzt in einer Box** („Übersicht · Accounts im Überblick“) mit dem Akzentrand wie auf den anderen Seiten; vorher standen sie lose über der Liste. Keine Migration nötig, es werden keine Daten verändert.

## [Backend 2.6.099] - 2026-12-09

- Backend, Admin-Panel: **Alle Seiten haben denselben Kopf mit „Stand“-Plakette.** Neben „Aktualisieren“ steht auf Dashboard, Accounts, Remote Config, Sync Stats, Version Stats, IPTV-Panel, Wartung, E-Mails, Einstellungen und Audit-Protokoll jetzt dieselbe Plakette „Stand HH:MM:SS“: wann die Daten der Seite zuletzt geladen wurden (beim Öffnen, bei „Aktualisieren“ und bei der automatischen Auffrischung der Accounts). Das Dashboard hatte „Aktualisiert HH:MM“, jetzt gilt für alle dasselbe Format; beim IPTV-Panel steht „aktualisiert jede Minute“ als Tooltip an der Plakette. Die Einstellungen haben dafür einen „Aktualisieren“-Knopf bekommen.
- Backend, Admin-Panel: **Das neue Cloud-Logo in der Seitenleiste** (und auf der Anmeldeseite des Panels) statt des alten App-Logos, etwas größer. Keine Migration nötig, es werden keine Daten verändert.

## [Backend 2.6.098] - 2026-12-09

- Backend, Admin-Panel: **Einheitliche Kopfzeile auf „Accounts“, „Remote Config“ und „Audit-Protokoll“.** Wie bei Sync Stats, Version Stats, IPTV-Panel und den übrigen Seiten stehen oben jetzt das Symbol, der Seitentitel mit Info-Hinweis (die Beschreibung ist ein Tooltip) und rechts „Aktualisieren“; beim Audit-Protokoll daneben „Protokoll leeren“. Die Texte, die vorher als Überschrift („ZENTRALE KONFIGURATION“, „Letzte Änderungen“), Einleitung und Hinweiszeile standen, sind in den Tooltip gewandert. Die Liste mit Suche und Tabelle (Accounts, Audit) sitzt darunter in einer eigenen Karte, die Statistik-Karten der Accounts-Seite stehen direkt unter der Kopfzeile.
- Backend, Admin-Panel: **Version Stats: Erklärungen als Tooltips statt Fließtext.** Die Karten „Accounts gesamt“, „Version bekannt“, „Version unbekannt“, „Geräte mit bekannter Version“ und „Accounts mit veralteten Geräten“ zeigen die Erklärung jetzt wie die übrigen Karten hinter einem „i“ an der Beschriftung. Keine Migration nötig, es werden keine Daten verändert.

## [Backend 2.6.097] - 2026-12-09

- Backend, Admin-Panel: **Die Seite „Accounts“ hat Statistik-Karten** über der Liste (im Stil der anderen Seiten, mit Info-Hinweisen): Accounts gesamt, Neu (7 Tage, klein dahinter die letzten 24 Stunden), Online jetzt (Accounts mit einem Gerät, das sich in den letzten 90 Sekunden gemeldet hat), Aktiv 24 Std. und Aktiv 7 Tage (Cloud-Stand aktualisiert oder Gerät gemeldet, mit Anteil an allen Accounts), Nie synchronisiert, Unbestätigt (Registrierungen mit noch gültigem Link, noch keine Konten) und Passwort-Resets der letzten 7 Tage. Die Zahlen zählen immer alle Accounts, unabhängig von Suche und Online-Filter; sie laden mit der Liste, mit „Aktualisieren“ und bei jeder Auffrischung der Online-Anzeige. Neue Route `GET /admin-api/account-stats`. Die Karten „Unbestätigt“ und „Passwort-Resets“ erscheinen erst, wenn die Migrationen 025 und 027 gelaufen sind. Es werden keine Daten gelöscht oder verändert, keine Migration nötig.

## [Backend 2.6.096] - 2026-12-09

- Backend, Admin-Panel: **Neuer Reiter „Passwort-Resets“ auf der Seite „E-Mails“.** Jede Anfrage „Passwort vergessen“ wird gespeichert: wann, für welche Adresse und was daraus wurde (Passwort gesetzt, Link noch offen, Link abgelaufen, Unbekannte Adresse = oft ein Tippfehler, Mail nicht gesendet). Oben stehen die Zahlen (24 Stunden, 7 Tage, offen, gesetzt ...), darunter die letzten 50 Anfragen. Der Verlauf enthält keine Links oder Tokens. Er wird **nie automatisch gelöscht** (die Wartung fasst ihn nicht an), nur mit „Verlauf löschen“ im Panel (mit Rückfrage und Eintrag im Audit-Protokoll). Löscht jemand sein Konto, verschwinden dessen Einträge (und seine Zustellmeldungen) mit, damit die Zusage „Konto und Daten werden gelöscht“ stimmt. Die Anfragen der letzten Stunden vor dem Update übernimmt die Migration aus den vorhandenen Reset-Links. Fehler beim Protokollieren stoppen nie einen Passwort-Reset.
- Backend, Admin-Panel: **Die 30-Tage-Aufbewahrung der Zustellmeldungen ist entfernt.** Die Meldungen von Resend bleiben, bis du sie in der Karte „Zustellung“ mit „Meldungen löschen“ löschst (Rückfrage, Audit-Eintrag).
- Backend, Admin-Panel: Behebt ein verirrtes „+“ zwischen den Reitern der Seite „E-Mails“.
- **Migration nötig:** `027_password_reset_log.sql` (`npm run migrate`). Alle 359 Tests laufen gegen eine echte Postgres-16-Datenbank, das Protokoll (Anfrage, Abschluss, Löschen des Kontos) ist dort mit echten Zeilen geprüft.

## [Backend 2.6.095] - 2026-12-09

- Backend, Admin-Panel: **Die Karte mit Resend-Schlüssel und Absender ist wieder unter Einstellungen** (Reiter „Verbindungen“, jetzt „E-Mail-Versand (Resend)“). Die Seite „E-Mails“ hat nur noch die Reiter „Zustellung“ und „Mail an alte Apps“ und verweist auf die Einstellungen. Es werden keine Daten gelöscht oder verändert, es ist keine Migration nötig.

## [Backend 2.6.094] - 2026-12-09

- Backend, Admin-Panel: **Neue Seite „E-Mails“** in der Seitenleiste, zwischen „Wartung“ und „Einstellungen“. Alles rund um Mails ist dort an einem Ort, in drei Reitern: „Zustellung“ (Resend-Webhook, Zahlen der letzten 7 Tage, letzte Probleme), „Absender & Schlüssel“ (Resend-Schlüssel und Absender, vorher „Passwort-Mails“) und „Mail an alte Apps“. Die drei Karten sind aus den Einstellungen hierher umgezogen und funktionieren unverändert; die Einstellungen haben dafür den Reiter „E-Mail“ verloren und verlinken unter „Weitere Seiten“ auf die neue Seite. Die Seite hat oben einen „Aktualisieren“-Knopf und merkt sich den gewählten Reiter. Keine Migration nötig.## [Web 2.6.048] - 2026-12-09

- Web-Player: **Das Cloud-Schloss ist da** (wie in der Android-App, 2.6.053). Es sitzt neben dem Profilbild, am Handy im Kopf der Seite. Geschlossen und grün: angemeldet, die Live-Verbindung (Server-Sent Events) steht. Geschlossen und gelb: angemeldet, die Verbindung wird (neu) aufgebaut. Offen und rot: angemeldet, aber die Verbindung ist dreimal hintereinander gescheitert. Offen und grau: kein Cloud-Konto in Gebrauch. Ein Klick (Tipp) zeigt den Text dazu, auch als Tooltip. Ein einzelner Verbindungsabbruch färbt es nur gelb, nicht rot. Typprüfung sauber, die Zuordnung ist per Test geprüft; im Browser nicht angesehen.

## [Backend 2.6.093] - 2026-12-09

- Backend, E-Mail: **Zustellberichte von Resend (Webhook).** Unter Einstellungen > E-Mail gibt es die Karte „Zustellung (Resend-Webhook)“: „Webhook anlegen“ richtet ihn bei Resend ein (`POST /webhooks`, Ereignisse: gesendet, zugestellt, verzögert, abgelehnt, als Spam markiert, fehlgeschlagen, unterdrückt), „Bei Resend prüfen“ fragt den Stand dort ab, „Webhook entfernen“ löscht ihn bei Resend und hier. Resend ruft `POST /webhooks/resend` auf; jede Meldung wird an ihrer Signatur geprüft (Svix: HMAC-SHA256 über `id.zeitstempel.body`, fünf Minuten Toleranz), ohne gültige Signatur gibt es 401 und nichts wird gespeichert. Das Signatur-Geheimnis liegt verschlüsselt in der Datenbank und wird nie an den Browser geschickt. Pro Meldung wird nur Art, Empfänger, Betreff, Grund und Zeit gespeichert, doppelte Zustellversuche von Resend zählen einmal, die Meldungen bleiben gespeichert, bis du sie in der Karte löschst („Meldungen löschen“). Die Karte zeigt die Zahlen der letzten 7 Tage und die letzten Probleme (abgelehnt, Spam, fehlgeschlagen, unterdrückt, verzögert) mit Empfänger und Grund, also z. B. eine Adresse mit Tippfehler. Der Resend-Schlüssel braucht dafür volle Rechte (ein reiner Sende-Schlüssel darf keine Webhooks anlegen), `PUBLIC_BASE_URL` muss https sein.
- **Migration nötig:** `026_resend_webhook.sql` (nach dem Update `npm run migrate`). Danach im Panel „Webhook anlegen“ klicken.
- Backend, E-Mail: **Die Mails zeigen die StreamNet-Logos.** Kopf: das Cloud-Logo, Fuß: das Club-Logo, als PNG (Mailprogramme zeigen kein SVG) unter `/assets/streamnet-cloud-logo.png` und `/assets/streamnet-club-logo.png`. Die Bilder kommen von der eigenen Adresse (`PUBLIC_BASE_URL`); ohne Adresse bleibt der Text-Schriftzug. Das gilt für alle drei Mails, auch die Passwort-zurücksetzen-Mail (die schon das neue Layout hatte, jetzt mit Logo).
- Backend, Cloud-Konto-Seite (`index.html`): **neues Logo und Favicon.** Statt des Club-Logos steht das Cloud-Logo (`streamnet-cloud-logo.svg`) im Kopf der Karte, das Favicon ist `streamnet-cloud-icon.svg`. Das Club-Logo steht jetzt oben auf der Seite in einer Reihe mit der Sprachwahl EN/DE; am Handy (unter 480 px) steht es mittig darüber, die Sprachwahl darunter über die ganze Breite. Das neue Cloud-Logo hat die Schrift „CLOUD“ jetzt als Umriss statt als Text, damit es auf Geräten ohne die Schrift Nulshock gleich aussieht. `/assets/` liefert dafür die neuen Dateien aus (Liste der erlaubten Dateien erweitert).
- Screenshots: **Alle Bilder im Ordner `screenshots/` sind vereinheitlicht** (WebP, Qualität 84): mobile 720×1600, tablet, tv und web je 1600×900 (die Bilder mit anderem Seitenverhältnis stehen mittig auf einem weichgezeichneten Hintergrund, dünne Rahmenlinien an den Rändern wurden abgeschnitten). Dateien heißen jetzt einheitlich `<gerät>-<profile|home|home2|live|vod|vod2>.webp`; `README.md` und die Kontoseite verweisen darauf. Die Ordner sind von rund 60 MB auf 2,3 MB geschrumpft.

## [Backend 2.6.092] - 2026-12-09

- Backend, Cloud-Konto: **Neue Konten müssen ihre E-Mail-Adresse bestätigen.** Eine Registrierung (Web-Seite, Web-Player, App, TV-Kopplung) legt noch kein Konto an, sondern nur einen offenen Eintrag (Adresse, Passwort-Hash, Link-Hash) und schickt eine Mail mit einem Bestätigungslink. Erst der Klick auf den Link (`GET /verify-email`) erzeugt das Konto; der Link gilt 72 Stunden und ist einmal nutzbar. Wer sich vorher mit richtigem Passwort anmeldet, bekommt „E-Mail noch nicht bestätigt“ (höchstens alle 60 Sekunden wird ein neuer Link verschickt); falsches Passwort oder unbekannte Adresse bleiben ein normales 401. Eine erneute Registrierung ersetzt den alten Versuch und entwertet den alten Link. Unbestätigte Einträge räumt die Wartung automatisch ab (Schritt „Abgelaufene Einmal-Codes“, ca. 4 Tage nach der Registrierung; Anzeige „unbestätigte Registrierungen“). Die bestehenden Konten bleiben unberührt. Ist kein Resend-Schlüssel hinterlegt oder fehlt die Tabelle noch, wird das Konto wie bisher sofort angelegt, so sperrt ein Update niemanden aus. Das Token steht nie im Log. Ältere Apps zeigen „Bitte bestätige deine E-Mail-Adresse“.
- Backend, E-Mail: **Alle Mails haben ein gemeinsames HTML-Layout** (dunkle Karte, Akzent in Bernstein, Knopf, Vorschautext, englischer Block zuerst, dann deutsch) mit Nur-Text-Teil für Mailprogramme ohne HTML. Betroffen: Passwort zurücksetzen, E-Mail bestätigen und die Mail an Nutzer alter App-Versionen (der Text aus dem Admin-Panel wird ins Layout gesetzt).
- **Migration nötig:** `025_pending_signups.sql`, nach dem Update `docker compose exec streamnet-backend npm run migrate`. Alle 348 Tests laufen gegen eine echte Postgres-16-Datenbank durch; Mail-Layout im Browser (Desktop und 390 px) angesehen, Ablauf mit einem Resend-Ersatz durchgespielt.

## [Web 2.6.047] - 2026-12-09

- Web-Player: **Registrierung mit E-Mail-Bestätigung.** Nach „Konto erstellen“ zeigt der Player, dass eine Bestätigungsmail unterwegs ist; bei der Anmeldung mit unbestätigter Adresse steht ein passender Hinweis statt einer Fehlermeldung (die Fehler-Toasts für diese Fälle entfallen). Gehört zu Backend 2.6.092.

## [2.6.055] - 2026-12-09

- Android, Live-TV (Touch): **Am Ende der Kategorie-Leiste stehen keine ausgeblendeten Kategorien mehr.** Die Leiste zeigt nur noch die sichtbaren; ausgeblendete Gruppen blendest du über die Einstellungen wieder ein.
- Android, Live-TV (klassisches Layout, TV): **Die Kanalliste folgt dem D-Pad beim Halten der Taste flüssiger.** Die feste Pause von 16 ms vor jedem Fokuswechsel entfällt, und bei schnell aufeinanderfolgenden Tastendrücken läuft die Scroll-Animation nur 60 statt 110 ms, damit die Liste dem Fokus nicht hinterherhängt. Gebaut, auf einem Gerät nicht gemessen.

## [2.6.054] - 2026-12-09

- Android, Cloud: **Registrierung mit E-Mail-Bestätigung.** Nach dem Erstellen eines Kontos bzw. bei der Anmeldung mit unbestätigter Adresse zeigt die App einen neutralen Hinweis (Akzentrand, Titel „E-Mail bestätigen“, EN/DE) statt eines Fehlers. Gehört zu Backend 2.6.092; mit älterem Server unverändert. Per Unit-Test geprüft (Zuordnung der Meldungen), gebaut, auf einem Gerät nicht ausprobiert.

## [2.6.053] - 2026-12-08

- Android, Cloud: **Ein Schloss neben dem Profilbild zeigt, ob die App mit der Cloud verbunden ist.** Geschlossen und grün: angemeldet und die Live-Verbindung steht. Geschlossen und gelb: angemeldet, die Verbindung wird gerade (neu) aufgebaut. Offen und grau: kein Cloud-Konto im Gebrauch (nie angemeldet oder bewusst abgemeldet). Offen und rot: die Cloud sollte laufen, tut es aber nicht (Anmeldung abgelaufen oder Server nicht erreichbar). Es steht in der oberen Leiste (TV, Tablet, Suche, Merkliste, Einstellungen, Details, Live-TV, Downloads) und im Kopf der Startseite auf dem Handy; dort sagt ein Tipp auf das Schloss in Worten, was es bedeutet. Im selfHosted-Build, der keine Live-Verbindung hält, zählt die gespeicherte Anmeldung als „verbunden“. Der Zustand wird einmal oben in der App berechnet (derselbe wie für den Cloud-Hinweis aus 2.6.047) und an alle Leisten weitergegeben. Die Zuordnung ist per Unit-Test geprüft, die Darstellung gebaut, aber auf einem Gerät nicht angesehen.

## [2.6.052] - 2026-12-08

- Android, Cloud: **Die App sagt dem Server jetzt, welche Version sie ist.** Anrufe an die StreamNet-Cloud (Anmeldung, Token-Erneuerung, Sync) tragen den User-Agent `StreamNet/<Version> (Android)` statt der Browser-Kennung (`Mozilla/5.0 … Chrome`). Alles andere (TMDB, Addons, IPTV, Player) behält seine bisherige Kennung. Damit kann der Server Versionen unterscheiden, z. B. für die Mindestversion im Admin-Panel; bisher ging das nicht, weil die App bei der Anmeldung gar keine Version mitschickte. Wirkt erst ab dieser Version, ältere Apps bleiben nicht erkennbar. Per Unit-Test geprüft, auf einem Gerät nicht ausprobiert.

## [2.6.051] - 2026-12-08

- Android, Live TV: **Zu „The Fast and the Furious“ lief weiter das Bild des Films von 1954 statt dem von 2001.** Beide heißen auf TMDB gleich, kamen mit demselben Punktestand an, und danach entschied nur die Beliebtheit (bei der Suche stand der alte Film vorn). Bei gleichem Titel und gleicher Art (Film) entscheidet jetzt zuerst die Beschreibung aus der Programmvorschau: Teilen mindestens zwei Wörter mit dem TMDB-Text (hier „Polizei“, „Brian“, „Dominic“), gewinnt dieser Treffer. Gilt nur für Filme, Serien behalten ihre Regel (neueste zuerst), und ohne passende Beschreibung bleibt alles wie vorher. Die Log-Zeile „Ranked …“ nennt jetzt je Treffer die Beliebtheit (`p…`). Per Unit-Test geprüft, auf einem Gerät nicht ausprobiert.

## [2.6.050] - 2026-12-08

- Android, Live TV: **Zu „The Fast and the Furious“ lief manchmal das Bild eines anderen Films der Reihe.** Beim Suchen des Sendungsbilds wurden Artikel und „&“ gleichgesetzt: „The Fast and the Furious“ (2001) und „Fast & Furious“ (2009) ergaben denselben Suchtext, beide bekamen die volle Punktzahl, und die beliebtere Fassung gewann, solange der Sender kein Jahr mitliefert. Jetzt gibt die genaue Schreibweise (mit Artikel) einen kleinen Vorsprung; er entscheidet nur zwischen sonst gleichwertigen Treffern und schlägt weder Film/Serie (Laufzeit) noch die Beschreibung. Per Unit-Test geprüft, auf einem Gerät nicht ausprobiert. Liefert der Sender ein Jahr, wurde schon vorher nach dem Jahr gefiltert.

## [2.6.049] - 2026-12-08

- Android, Cloud: **Die Änderung aus 2.6.048 griff nicht, jetzt greift sie.** Der Dump vom 08.12. zeigt, dass Geräte mit 2.6.048 (z. B. ein Handy) nach jedem Wiedergabe-Push eine Sekunde später einen zweiten Upload derselben Größe schicken, den der Server mit „unverändert“ beantwortet. Grund: Der Server speichert den Snapshot normalisiert (er wirft z. B. die doppelte `catalogs`-Liste weg, gespeichert ca. 118 KB, hochgeladen ca. 220 KB), der Vergleich „Cloud-Stand = unser Stand“ konnte deshalb nie zutreffen. Jetzt überspringt die App den Upload auch dann, wenn die Cloud noch genau auf der Revision steht, die unser letzter Upload erzeugt hat, und der Inhalt derselbe ist. Hat ein anderes Gerät etwas geändert (neue Revision), oder ist der letzte Upload fehlgeschlagen, wird weiter hochgeladen; „Cloud-Sync erzwingen“ lädt immer hoch. Gebaut und per Unit-Test geprüft; auf einem Gerät nicht ausprobiert.

## [Backend 2.6.091] - 2026-12-09

- Backend, Sicherheit: **Abhängigkeiten aktualisiert, `npm audit` meldet jetzt 0 Lücken (vorher 3: 1 mittel, 2 hoch).** Betroffen waren fastify (5.12.1 → 5.12.8, u. a. Umgehung der Authentifizierung über fehlerhafte URLs in „nicht gefunden“-Handlern, Umgehung der Prüfung von Anfragen), fast-uri und fast-copy. Es sind nur Patch- und Minor-Updates innerhalb der erlaubten Versionen, `package.json` bleibt unverändert, nur die `package-lock.json` ändert sich. Alle 332 Tests laufen durch (die 4 Datenbank-Tests prüft der CI-Lauf). Keine Migration nötig; nach `docker compose pull && up -d` ist der neue Stand aktiv, weil das Image beim Bauen aus der Lock-Datei installiert.

## [Backend 2.6.090] - 2026-12-09

- Backend, Admin-Panel: **Behebt den fehlgeschlagenen Testlauf von 2.6.089.** Der gewählte Reiter (Einstellungen, IPTV-Panel, Wartung, Version Stats) wurde im `localStorage` gemerkt, der Test `public-localization` erlaubt dort aber nur die Reihenfolge der Dashboard-Karten. Der Reiter steht jetzt im `sessionStorage`: Er bleibt beim Neuladen der Seite erhalten, beim nächsten Öffnen des Panels startet wieder der erste Reiter. Sonst keine Änderung, keine Migration nötig.

## [Backend 2.6.089] - 2026-12-09

- Backend, Admin-Panel: **Version Stats hat Reiter und die Karten der Einstellungen-Seite (Akzentrand).** Die Reiter: „Apps“ und „Web-Player“. Der zuletzt gewählte Reiter wird gemerkt. Sync Stats behält sein bisheriges Layout (eine Karte mit Kennzahlen und Tabelle).
- Backend, Admin-Panel: **„Sync Stats“ und „Version Stats“ stehen in der Seitenleiste jetzt direkt unter „Remote Config“** (vorher direkt unter „Accounts“). Keine Migration nötig.

## [Backend 2.6.088] - 2026-12-09

- Backend, Admin-Panel: **Die Wartungsseite ist übersichtlicher und passt zur Einstellungen-Seite.** Statt sechs langer Karten untereinander gibt es fünf Reiter: „Zustand & Automatik“ (Zustand und Backup, Automatische Wartung), „Aufräumen“, „Messen“, „Tabellen & VACUUM“ und „Verlauf“. Der zuletzt gewählte Reiter wird gemerkt. Die Karten haben den Akzentrand der Einstellungen-Seite.
- Backend, Admin-Panel: **„Wartung“ steht in der Seitenleiste jetzt zwischen „IPTV-Panel“ und „Einstellungen“** (vorher zwischen „Version Stats“ und „Remote Config“). Keine Migration nötig.

## [Backend 2.6.087] - 2026-12-09

- Backend, Admin-Panel: **Die IPTV-Panel-Seite ist übersichtlicher und passt zur Einstellungen-Seite.** Statt fünf langer Karten untereinander gibt es drei Reiter: „Übersicht“ (Aktuelle Verbindungen, Höchststände), „Wer schaut was“ (Gerade gesehen, Womit geschaut wird) und „Verlauf“. Der zuletzt gewählte Reiter wird gemerkt. Die Karten haben den Akzentrand der Einstellungen-Seite, die Kacheln behalten ihre Farben. Der Zeitstempel („Stand 08:03:11 · aktualisiert jede Minute“) steht jetzt als Plakette neben „Aktualisieren“ statt als eigene Zeile; Hinweise wie „Panel nicht eingerichtet“ oder Fehler erscheinen weiter als Meldung. Die sechs Höchststände stehen in zwei Reihen zu je drei statt vier plus zwei. Keine Migration nötig.

## [Backend 2.6.086] - 2026-12-09

- Backend, Admin-Panel: **Die Einstellungen-Seite ist übersichtlicher.** Statt sechs langer Karten untereinander gibt es vier Reiter: „Verbindungen“ (IPTV-Panel, TMDB), „E-Mail“ (Passwort-Mails, Mail an Accounts mit alter App), „Server & App“ (Server-Werte, Mindestversion) und „Weitere Seiten“. Der zuletzt gewählte Reiter wird gemerkt. Die Felder stehen in zwei Spalten nebeneinander, die Knöpfe durch eine Linie abgesetzt unter dem Formular. Jede Karte hat einen Akzentrand und eine Akzent-Überschrift, die Reiter füllen sich beim Auswählen mit der Akzentfarbe des Panels, und rechts neben dem Titel zeigt eine Plakette den Zustand auf einen Blick: „Aktiv“, „Nicht eingerichtet“, „Kein Schlüssel“, „1 im Panel“ oder „Sperre unter 2.6.060“. Funktionen und Speichern unverändert. Keine Migration nötig.

## [Backend 2.6.085] - 2026-12-08

- Backend, Admin-Panel: **Wartung, „Größe und VACUUM“: Die beiden Info-Symbole stehen jetzt direkt hinter dem Knopf, den sie erklären.** Vorher saßen beide hinter der Überschrift, und man musste raten, welches zu „VACUUM“ und welches zu „VACUUM FULL“ gehört. Jeder Knopf hat nun sein eigenes Symbol mit seinem eigenen Text. Das dritte Symbol hinter der Überschrift gilt für die Tabelle darunter. Nur Darstellung, keine Migration nötig.

## [Backend 2.6.084] - 2026-12-08

- Backend, Admin-Panel: **Alle Knöpfe haben jetzt die kompakte Größe der „Aktualisiert“-Anzeige im Dashboard** (30 px hoch, Schrift 11 px, kleinerer Innenabstand, gleiche Rundung). Vorher waren sie 42 px hoch (die VACUUM-Knöpfe 44 px, andere 32 oder 34 px) mit 16 px Schrift. Das gilt für alle Seiten: Aktualisieren, Speichern, Backup, Wartung, Einstellungen, Audit-Protokoll und Seitenwechsel. Der Menü-Knopf der Handy-Ansicht bleibt zum Antippen groß. Nur Darstellung, keine Migration nötig.

## [Backend 2.6.083] - 2026-12-08

- Backend, Admin-Panel: **Der Knopf „Anordnung zurücksetzen“ im Dashboard ist jetzt ein schlichter Symbol-Knopf.** Statt einer breiten Beschriftung neben „Aktualisieren“ gibt es ein quadratisches Pfeil-Symbol (gegen den Uhrzeigersinn) in der Höhe der übrigen Knöpfe, mit einem kleinen Punkt als Hinweis, dass die Anordnung geändert ist. Er erscheint wie bisher nur, wenn man Karten umsortiert hat, trägt den Hinweistext als Tooltip und bestätigt das Zurücksetzen mit einer kurzen Meldung. Funktion unverändert. Keine Migration nötig.

## [Backend 2.6.082] - 2026-12-08

- Backend, Admin-Panel: **Die Karte „Server-Konfiguration (.env)“ unter Einstellungen ist entfernt.** Sie zeigte nur, welche `.env`-Werte gesetzt sind, und nichts davon ließ sich dort ändern. Mit ihr entfallen die Route `GET /admin-api/settings/overview` und die zugehörigen Dateien. Die Karten zum Ändern (Server-Werte, Passwort-Mails, TMDB, Mindestversion, Mail an alte Apps) bleiben. Keine Migration nötig.

## [Backend 2.6.081] - 2026-12-08

- Backend, Admin-Panel: **Alles, was sich aus der `.env` ins Panel verschieben lässt, steht jetzt unter Einstellungen in der neuen Karte „Server-Werte“:** erlaubte Web-Adressen (CORS), Laufzeit der Zugangs-Tokens (60 bis 86 400 Sekunden), Laufzeit der Login-Sitzung (1 bis 365 Tage), Gültigkeit des Passwort-Links (5 bis 1440 Minuten) und die Log-Stufe (error, warn, info, debug, trace). Ein im Panel gespeicherter Wert hat Vorrang vor der `.env`; „Panel-Werte entfernen“ bringt die `.env` oder den Standard zurück. Jede Zeile zeigt, woher der Wert gerade kommt. Die Werte werden geprüft, damit ein Tippfehler niemanden aussperrt: Adressen nur als `https://host` (ohne Pfad, ohne `*`), Zahlen nur in den genannten Grenzen. Die Änderungen gelten ohne Neustart: die Log-Stufe und die Adressen innerhalb von höchstens 30 Sekunden bzw. sofort nach dem Speichern, die Laufzeiten für neu ausgestellte Tokens und Links. Im Audit-Protokoll steht, was geändert wurde (Schlüssel nur mit Namen, die übrigen Werte mit Inhalt). In der Übersicht „Server-Konfiguration (.env)“ sind diese fünf Einträge jetzt als „Im Admin-Panel“ markiert. Nicht ins Panel gehören `PUBLIC_BASE_URL`, `PORT`, `DATABASE_URL`, `JWT_SECRET` und die `LOG_FILE`-Einstellungen: Sie werden gebraucht, bevor es eine Datenbank gibt, oder sind zu gefährlich für den Browser. **Neue Migration `024_server_settings_more.sql`:** nach dem Update `npm run migrate` ausführen; bis dahin gelten die `.env`-Werte, und die schon im Panel gespeicherten Schlüssel und der Absender bleiben erhalten.
- Backend: Die Log-Ziele (Konsole, Datei) filtern nicht mehr selbst nach der Stufe, sondern der Logger. Dadurch lässt sich die Stufe im Betrieb in beide Richtungen ändern (auch auf `debug`). Mit der Stufe aus der `.env` ändert sich nichts.

## [Backend 2.6.080] - 2026-12-08

- Backend, Admin-Panel: **Mail an Accounts mit alter App.** Neue Karte unter Einstellungen („Mail an Accounts mit alter App“): Man gibt eine Version ein (Vorgabe `2.6.031`), schreibt Betreff und Text (z. B. mit dem Downloader-Code) und sieht vorab, wie viele Accounts und Geräte betroffen sind (Android-Gerät mit kleinerer Version, in den letzten 30 Tagen gemeldet, ersetzte Geräte zählen nicht). Gedacht für 2.6.029 und 2.6.030, die sich nicht selbst aktualisieren können und keine Meldung vom Server anzeigen. Jeder Account bekommt eine eigene Mail (niemand sieht fremde Adressen), nur Text, über Resend; es gibt eine Testmail an eine frei wählbare Adresse. Schutz: Der Platzhalter `[CODE HIER EINTRAGEN]` im Standardtext muss ersetzt werden, sonst wird nicht gesendet; vor dem Senden fragt das Panel mit der Empfängerzahl nach, der Server prüft diese Zahl erneut; höchstens 500 Empfänger und eine Minute Pause zwischen zwei Sendungen. Das Audit-Protokoll hält nur Zahlen und die Version fest, keine Adressen. Voraussetzung: Resend-Schlüssel und Absender sind unter Einstellungen eingetragen. Keine Migration nötig.
- Backend, Admin-Panel: **Die Mindestversion-Karte sagt jetzt, was sie kann.** Sie erkennt die App an ihrem User-Agent `StreamNet/<Version> (Android)`. Das schicken Apps erst ab 2.6.052 bei Anmeldung und Token-Erneuerung; ältere Versionen (auch 2.6.029 und 2.6.030) senden dort eine Browser-Kennung, werden nicht erkannt und also nicht gesperrt. In 2.6.079 stand das nicht dabei und die angezeigte Zahl der „gesperrten“ Geräte war zu hoch. Jetzt zählt sie nur Geräte ab 2.6.052 unterhalb der Mindestversion, und die Karte weist auf die Grenze und die Mail hin.

## [Backend 2.6.079] - 2026-12-08

- Backend, Admin-Panel: **Mindestversion für die Android-App.** Unter Einstellungen steht jetzt die Karte „Mindestversion (Android)“: Man trägt eine Version ein (z. B. `2.6.031`) und einen Text (z. B. mit dem Downloader-Code). Apps darunter dürfen sich nicht mehr anmelden und ihre Sitzung nicht mehr erneuern (`/auth-login`, `/auth-refresh`, `/cloud-auth-email` antworten mit 403 und dem Text, Code `app_update_required`). Die App sieht den Text beim Anmelden; eine abgelehnte Erneuerung beendet ihre Cloud-Sitzung. Gedacht für 2.6.029 und 2.6.030: Diese Versionen können sich nicht selbst aktualisieren und haben keinen Platz für Meldungen vom Server, schicken aber ihre Version im User-Agent (`StreamNet/2.6.029 (Android TV)`). Alles andere (Sync, Wiedergabe-Verlauf, Web-Player, das Panel) bleibt unberührt, die App läuft lokal weiter und die Daten in der Cloud bleiben erhalten. Ausgeliefert ist die Sperre aus: ohne Eintrag wird nichts blockiert, und ein Datenbankfehler sperrt niemanden. Vor dem Speichern zeigt das Panel, wie viele Geräte und Accounts betroffen wären (Meldung in den letzten 30 Tagen), und fragt nach; die Änderung steht im Audit-Protokoll. **Neue Migration `023_app_policy.sql`:** nach dem Update `npm run migrate` ausführen. Nicht auf einem echten Gerät ausprobiert: Wie die alte App die Ablehnung darstellt, ist aus dem Code der App 2.6.029 abgeleitet.

## [Backend 2.6.078] - 2026-12-08

- Backend, Admin-Panel: **Mehr Farbe bei Statuskarten und Marken.** Die Karten auf Dashboard, Sync Stats, IPTV-Panel, Version Stats und Remote Config tragen jetzt je eine Farbe (Rand oben, Verlauf, Zahl und Beschriftung) statt durchgehend Gold: Blau, Violett, Türkis, Rosa, Orange, Grün. Wo ein Wert eine Bedeutung hat, zeigt die Farbe sie: „Davon ohne Änderung“ ist grün, ab 40 % orange; Konflikte (409) sind grün bei 0, blau bei einzelnen, rot ab 5 % der Pushes; „Davon veraltet“ und „Accounts mit veralteten Geräten“ sind grün bei 0, sonst orange. Im IPTV-Panel haben Live, Filme und Serien feste Farben, ebenso App (Gold), gesamt (Blau) und VOD (Violett) bei den Rekorden und Spitzen. Die Gerätemarken sind nach Art gefärbt (TV blau, Handy türkis, Tablet violett, Web orange, Android grün), in Sync Stats, in der Version-Stats-Tabelle und in der Geräteliste eines Accounts; dort auch Plattform, Profil und letztes Ereignis. Keine Migration nötig.

## [Backend 2.6.077] - 2026-12-07

- Backend, Admin-Panel, Sync Stats: **Die Marken „Geändert“ sind lesbarer.** Sie standen vorher ohne Abstand zwischen den Geräte-Marken und zeigten rohe Feldnamen (`localContinueWatchingByProfile`). Jetzt stehen sie in einer eigenen Zeile mit der Überschrift „Geändert“, schlichter gestaltet und mit deutschen Namen (z. B. „Weiterschauen“, „Kataloge“, „Änderungszeiten“). Der echte Feldname steht weiter im Tooltip. Keine Migration nötig.

## [Backend 2.6.076] - 2026-12-07

- Backend, Admin-Panel, Sync Stats: **Man sieht jetzt, was die Pushes eines Accounts verändern.** Jeder angenommene Push merkt sich die Namen der Snapshot-Abschnitte, die er geändert hat (z. B. `catalogsByProfile`, `iptvByProfile`; nur Namen, nie Inhalte, höchstens 8). Die Tabelle „Sync-Gesundheit“ zeigt je Account die häufigsten als Marke („catalogsByProfile ×40“). Steht derselbe Abschnitt bei sehr vielen Pushes, überschreiben sich zwei Geräte gegenseitig. Anlass: Am 06.12. zwischen 20:00 und 20:10 pushten drei Geräte eines Accounts im Minutentakt, jedes Mal wurde der gespeicherte Stand geändert (ein Gerät schickte 302 KB, die anderen 304 KB); aus dem gespeicherten Stand allein ließ sich nicht erkennen, worum sie stritten. **Neue Migration `022_sync_push_changed_keys.sql`:** nach dem Update `npm run migrate` ausführen. Vor der Migration werden Pushes wie bisher ohne diese Angabe protokolliert.

## [Backend 2.6.075] - 2026-12-07

- Backend, Admin-Panel: **Neuer Rekord für VOD** auf der Seite „IPTV-Panel“: die meisten Filme und Serienfolgen gleichzeitig (Live-Sender zählen nicht mit), mit Datum, dazu „Spitze 24 Stunden: VOD“. Die **Migration `021_iptv_panel_peak_vod.sql`** startet den Rekord aus den noch gespeicherten Messwerten der letzten 30 Tage, er ist nach dem Update also nicht leer. Danach `npm run migrate` ausführen.

## [Backend 2.6.074] - 2026-12-06

- Backend: Der Cloud-Snapshot behält jetzt bis zu **200** statt 50 Weiterschauen-Einträge je Profil (die Apps zeigen weiterhin ihre neuesten 50). Die Grenze ist nur noch ein Sicherheitsnetz gegen einen ständig wachsenden Snapshot; gesehene Titel werden vorher entfernt und belegen keine Plätze. Die Server-Tabelle `watch_history` hatte nie eine Grenze.
- Backend, Admin-Panel: **Reste gelöschter Profile in der Server-Tabelle der Wiedergabe lassen sich entfernen.** Die Tabelle `watch_history` kennt keine Profilliste, ein gelöschtes Profil ließ dort seine Einträge zurück (bei einem echten Account ein zweites Profil mit einem Eintrag, das es im Snapshot längst nicht mehr gab). Die Karte „Verwaiste Profildaten“ in der Danger Zone zeigt jetzt auch solche Einträge an und entfernt sie mit („Daten entfernen“, neue Route `POST /admin-api/accounts/:id/watch-history/remove-orphans`, im Audit-Protokoll als „Reste gelöschter Profile (Wiedergabe) entfernt“). Als verwaist gilt nur eine Profil-Id, die nicht im Snapshot steht; Einträge ohne Profil und die alte Kennung „default“ bleiben unberührt, und ohne Profil im Snapshot wird nichts entfernt.
- Backend: Beim Löschen eines Profils im Panel, bei „Verwaiste Profildaten entfernen“ und im automatischen Wartungsschritt „Verwaiste Profile“ werden dessen Einträge in `watch_history` ab jetzt mit gelöscht (Anzahl im Audit-Protokoll als `removedHistory`). Keine Migration nötig.

## [Backend 2.6.073] - 2026-12-06

- Backend: **Fertig gesehene Titel verdrängten gültige ältere Einträge aus der Weiterschauen-Liste im Cloud-Snapshot.** Die Liste ist auf 50 Einträge begrenzt, und die Löschmarken (2.6.072) wurden erst nach dem Kürzen angewendet. Bei einem echten Account (Dump vom 06.12.) waren 39 von 50 Plätzen mit längst gesehenen oder entfernten Titeln belegt, ältere angefangene Titel (z. B. Reacher, Lupin, Tulsa King, The Holdovers) waren aus dem Snapshot herausgefallen. Der Server entfernt gelöschte Einträge jetzt vor dem Kürzen auf 50.
- Backend, Admin-Panel: Die Weiterschauen-Liste im Reiter „Wiedergabe“ zeigte nur den Cloud-Snapshot. Die App baut ihre Startseite aber aus dem Snapshot **und** der Server-Tabelle `watch_history`. Das Panel führt jetzt beide zusammen (pro Profil, gesehene und entfernte Einträge ausgeblendet, eine Serie nur einmal mit ihrer neuesten Folge). Beim genannten Account sind es damit 20 statt der bisherigen, größtenteils veralteten Einträge.

## [2.6.048] - 2026-12-07

- Android, Cloud: **Die App lädt keinen unveränderten Stand mehr hoch.** Jede Änderungsmeldung (Profil, Wiedergabe, Katalog usw.) löste einen erzwungenen Push aus, der die Prüfung „gleicher Inhalt wie beim letzten Upload“ umging. Der Push-Weg der Änderungsmeldungen (`CloudSyncCoordinator`) überspringt den Upload jetzt, wenn der gerade geladene Cloud-Stand schon genau diesen Inhalt hat (Vergleich ohne `updatedAt` und `revision`, wie beim Server) und der letzte Push nicht fehlgeschlagen ist. Jede geänderte Einstellung, Liste oder Profil-Angabe wird also weiter hochgeladen. Der ausdrückliche Knopf „Cloud-Sync erzwingen“, Profilaktionen und Abmelden laden weiter immer hoch. Grenzen: Vor jedem Push wird weiterhin der Server-Stand geladen (nur der Upload entfällt), und der erste Push nach einem Abruf geht noch durch (der Server antwortet dann „unverändert“). Gebaut und die Skip-Regel per Unit-Test geprüft; auf einem Gerät nicht ausprobiert.

## [2.6.047] - 2026-12-06

- Android, Cloud: **Die App sagt jetzt, wenn die Cloud nicht verbunden ist.** Lehnt der Server die gespeicherte Anmeldung ab (Sitzung widerrufen oder abgelaufen), zeigt die App eine Meldung („Cloud getrennt: Die Anmeldung ist abgelaufen. In den Einstellungen erneut anmelden.“) und blendet beim Start so lange einen Hinweis ein, bis man sich wieder anmeldet. Das Merkmal wird gespeichert (`cloud_session_state`), ein bewusstes Abmelden löst es nicht aus. Dazu kommen ein Hinweis „Cloud nicht erreichbar“, wenn die Prüfung beim Start scheitert, und „Verbindung zur Cloud wird neu aufgebaut“, wenn die Echtzeitverbindung länger als 20 Sekunden fehlt; nach der Wiederkehr erscheint „Cloud wieder verbunden“. Der Hinweis steht unten rechts, nicht im Player und nicht auf der Anmeldeseite.
- Android, Cloud: Nach einer erneuten Anmeldung im laufenden Betrieb laden die offenen Bildschirme (Weiterschauen, Merkliste, Kataloge, Einstellungen) den gerade geholten Cloud-Stand sofort neu, statt erst nach einem Neustart oder Resume.
- Android, Cloud: Scheitert die Sitzungsprüfung beim App-Start (z. B. weil der Server kurz nicht antwortet), versucht die App es jetzt selbst wieder (nach 15 s, dann verdoppelt bis 5 Minuten) und startet den Sync, sobald es klappt. Vorher blieb der Sync bis zum nächsten App-Start aus. Gebaut und die Auswahlregel der Meldung per Unit-Test geprüft; auf einem Gerät nicht ausprobiert.

## [Backend 2.6.072] - 2026-12-06

- Backend: **Fertig gesehene Titel blieben in der Cloud-Weiterschauen-Liste stehen.** Wer einen Film zu Ende schaut, entfernt ihn in der App aus seiner Liste und schreibt eine Löschmarke (`dismissedContinueWatchingByProfile`). Der Server führt die Listen der Geräte aber als Vereinigung zusammen (damit z. B. der Web-Player nichts von Android Gelöschtes überschreibt) und hat die Löschmarke nie angewendet, der alte Eintrag blieb also für immer im Snapshot. Die App selbst blendet ihn dank der Löschmarke aus, das Admin-Panel zeigte ihn trotzdem (z. B. „Resident Evil“ bei 86 %, obwohl gesehen). Der Server wendet jetzt dieselbe Regel an wie die App: Ein Eintrag fällt weg, wenn er zu oder nach seiner letzten Änderung gelöscht wurde (genauer Schlüssel wie `movie:1` oder `tv:1:2:3`, oder die ganze Serie `tv:1`). Wird ein Titel danach erneut angeschaut, kommt er zurück. Bereinigt wird beim nächsten Push des Accounts; die Löschmarke selbst bleibt.
- Backend, Admin-Panel: Die Weiterschauen-Liste im Reiter „Wiedergabe“ blendet gelöschte Einträge schon jetzt aus (auch in noch nicht bereinigten Snapshots) und zeigt jede Serie nur einmal mit ihrer neuesten Folge, wie die App. Vorher standen z. B. vier Folgen derselben Serie untereinander.

## [Backend 2.6.071] - 2026-12-06

- Backend, Admin-Panel: Hinweise über dem Seiteninhalt sind jetzt eine eigene Meldungskarte mit Symbol, Titel und Text statt einer einfachen Textzeile (Warnung gelb, Fehler rot, ruhiger Status ohne Rahmen). Auf der IPTV-Seite erscheint „IPTV-Panel nicht eingerichtet“ bzw. „Die Abfrage ist ausgeschaltet“ als Warnung mit dem Knopf „Zugang einrichten“, ein Panel-Fehler als Fehlermeldung.

## [Backend 2.6.070] - 2026-12-06

- Backend, Admin-Panel: **TMDB-Schlüssel, Resend-Schlüssel und E-Mail-Absender lassen sich jetzt in „Einstellungen“ ändern**, ohne die `.env` anzufassen und ohne Neustart. Ein im Panel gespeicherter Wert hat Vorrang vor der `.env`-Variable (`TMDB_API_KEY`, `RESEND_API_KEY`, `EMAIL_FROM`); ohne Panel-Wert gilt die `.env` wie bisher. Die Karten zeigen, woher der Wert kommt („Aus dem Admin-Panel“, „Aus der .env“, „Standardwert“), mit „Schlüssel testen“ (fragt TMDB bzw. Resend, ob der Schlüssel akzeptiert wird) und „Panel-Werte entfernen“ (dann gilt wieder die `.env`).
- Backend: Die Schlüssel werden wie der IPTV-Zugang verschlüsselt gespeichert (AES-256-GCM, Schlüssel aus `JWT_SECRET`), nie an den Browser geschickt (nur die letzten vier Zeichen), nie geloggt und stehen weder in Fehlermeldungen noch im Audit-Protokoll. Der Absender wird geprüft (`name@domain.de` oder `Name <name@domain.de>`, keine Zeilenumbrüche). Passwort-Mails und die TMDB-Titelsuche der „Zuletzt gesehen“-Listen lesen den Wert bei Bedarf (30 Sekunden zwischengespeichert, nach dem Speichern sofort neu). **Neue Migration `020_server_settings.sql`:** nach dem Update `npm run migrate` ausführen. Neue Routen: `GET` und `PUT /admin-api/settings/server`, `POST /admin-api/settings/server/test`.
- Backend, Admin-Panel: In der Übersicht der Server-Konfiguration stehen diese drei Werte jetzt als „Im Admin-Panel“ änderbar.
- Backend, Admin-Panel: Abstände zwischen den Karten der Seiten „IPTV-Panel“ und „Einstellungen“ ergänzt (sie lagen aneinander).

## [Backend 2.6.069] - 2026-12-06

- Backend, Admin-Panel: **IPTV-Panel-Seite neu aufgebaut**, mit mehr Akzentfarbe (auch in „Version Stats“ und „Sync Stats“). Neue Karten: „Höchststände“ (Rekord der App und gesamt gleichzeitig mit Datum, dazu die Spitzen der letzten 24 Stunden), „Gerade gesehen“ mit den laufenden **Filmen** und **Serien** (Folgen zählen für ihre Serie, darunter die laufenden Folgen) sowie den Live-Sendern, jeweils mit der Zahl der Zuschauer über die App, und „Womit geschaut wird“ (App-Versionen, andere Programme).
- Backend, Admin-Panel: Die Kachel „Geräte online (Cloud)“ steht jetzt auch auf der IPTV-Seite, mit derselben Zahl wie auf dem Dashboard. Sie ist nicht gleich der Zahl im Panel: eine geöffnete App streamt nicht unbedingt, ein Gerät kann mehrere Verbindungen haben, und ältere App-Versionen melden keinen Heartbeat.
- Backend, Admin-Panel: Die Zahlen der Sync-Gesundheit stehen nicht mehr als lose Zeile, sondern als Kacheln mit Tooltips.
- Backend, Admin-Panel: **Neue Rubrik „Einstellungen“.** Hier stehen jetzt die Zugangsdaten des IPTV-Panels (von der IPTV-Seite hierher verschoben), Verweise auf Wartung, Remote Config und Audit-Protokoll und eine Übersicht der Server-Konfiguration (`.env`): welche Variablen gesetzt sind (Geheimnisse nur als „gesetzt“, nie der Wert), der Standardwert, und ob sich der Wert schon im Panel ändern lässt oder nur in der `.env` (neue Route `GET /admin-api/settings/overview`).
- Backend, Tests: `npm test` startet die Testdateien nacheinander (`--test-concurrency=1`). Gegen eine echte Datenbank blockierten sich die Wartungstests über die gemeinsame Wartungssperre und schlugen gelegentlich fehl.
- Backend: Der Rekord bleibt erhalten: Neue Tabelle `iptv_panel_peaks` (**Migration `019_iptv_panel_peaks.sql`**, danach `npm run migrate`). „Zugang entfernen“ löscht nur noch die Zugangsdaten, nicht mehr die Messwerte und Rekorde, damit ein getauschter Schlüssel nichts verliert.

## [Backend 2.6.068] - 2026-12-06

- Backend, Admin-Panel: **Neue Seite „IPTV-Panel“** mit den Verbindungen im IPTV-Panel (Xtream-Panel mit Admin-API): Live, Filme und Serien jetzt, und wie viele davon über die StreamNet-App laufen. Die App wird am User-Agent `StreamNet/<Version>` erkannt, dazu kommen die Zahl der Leitungen, die Verteilung der App-Versionen, die meistgesehenen Streams und die anderen Programme (TiviMate, XCIPTV, Browser …). Der Web-Player meldet sich nur mit der allgemeinen VLC-Kennung und wird deshalb als Schätzung gezeigt.
- Backend, Admin-Panel: Im Bereich „Einstellungen“ der Seite werden Panel-Adresse, Zugangscode und API-Schlüssel eingetragen, mit „Verbindung testen“ und „Zugang entfernen“. Zugangscode und Schlüssel sind nur schreibbar: Sie werden mit AES-256-GCM verschlüsselt gespeichert (Schlüssel aus `JWT_SECRET` abgeleitet), nie an den Browser geschickt (angezeigt werden nur die letzten vier Zeichen des Schlüssels), nie geloggt und kommen in keiner Fehlermeldung oder im Audit-Protokoll vor. Ändert sich `JWT_SECRET`, müssen beide neu eingetragen werden; die Seite weist darauf hin.
- Backend: Ist die Abfrage eingeschaltet, fragt der Server das Panel einmal pro Minute ab (`live_connections`, in Seiten zu 1000) und speichert nur Zahlen (Tabelle `iptv_panel_samples`, 30 Tage, ohne Leitungen, Benutzernamen und IP-Adressen). Daraus entsteht der 24-Stunden-Verlauf mit der Spitze. Fehler des Panels (nicht erreichbar, Zeitüberschreitung, Rate-Limit 429, Zugang abgelehnt) erscheinen als lesbare Meldung. **Neue Migration `018_iptv_panel.sql`:** nach dem Update `npm run migrate` ausführen. Neue Routen: `GET /admin-api/iptv-panel`, `POST …/refresh`, `PUT …/settings`, `POST …/test`, `POST …/clear`; Einstellungen und Entfernen stehen im Audit-Protokoll (Kategorie Konfiguration).

## [Backend 2.6.067] - 2026-12-06

- Backend, Admin-Panel, Audit-Protokoll: **Neu aufgebaut und aussagekräftiger**, im Rubrik „Audit-Protokoll“ und im Reiter „Protokoll“ eines Accounts. Jede Zeile hat eine Art als Markierung (Account, Global, Konfiguration, Wartung), die Aktion mit dem Admin, wer oder was betroffen ist, eine lesbare Zusammenfassung aus den Details (zum Beispiel „Tote Logins: 1.252 · Einmal-Codes: 39“, „VACUUM FULL ganze Datenbank: 21,3 MB → 19,7 MB“, „Einstellung trailerDelaySeconds“, „TV 2.6.031 · Handy 2.6.043“) und die Revision nur dort, wo sich Cloud-Daten geändert haben (statt „0 → 0“). Ein Klick auf eine Zeile zeigt Operation, Admin, Grund und die gespeicherten Details. Oben gibt es Filter nach Art und eine Suche (Account, Admin, Aktion, Grund).
- Backend, Admin-Panel, Audit-Protokoll: **Globale Aktionen stehen nur noch einmal da.** Eine Aktion für alle Accounts schreibt je Account eine Zeile (gleiche `batchId`); in der Kopie vom 06.12. waren das 1.299 Zeilen für 177 Aktionen (zum Beispiel „Global: Katalog verteilt“ 292-mal). Das Protokoll fasst sie jetzt zu einem Eintrag mit „N Accounts“ zusammen. `GET /admin-api/audits` nimmt dafür `category` (`account`, `global`, `config`, `maintenance`) und `q` und liefert `group_count`. Gespeichert wird weiterhin eine Zeile je Account, nichts geht verloren.
- Backend, Admin-Panel, Account, Reiter „Geräte“: Geräte lassen sich **einzeln und mehrere auf einmal entfernen** (Häkchen je Zeile, „Ausgewählte entfernen“, Knopf „Entfernen“ je Zeile) und mit **„Ersetzte Geräte entfernen“**: Das Panel zeigt zuerst, welche Geräte betroffen wären (Probelauf, `dry_run`), und entfernt sie erst nach Bestätigung. Entfernt werden nur Live-Status und Start-Ereignisse; Logins, Profile und Verlauf bleiben, ein laufendes Gerät erscheint beim nächsten Start wieder. Neue Routen `POST /admin-api/accounts/:id/devices/remove` (höchstens 200) und `.../devices/superseded`.
- Backend: **Jede Geräte-Entfernung eines Accounts steht jetzt im Audit-Protokoll** (Geräte entfernt, Ersetzte Geräte entfernt, Offline-Geräte entfernt, Alte Geräte-Ereignisse bereinigt), mit Art und Version der Geräte, aber ohne die vollständige Geräte-Id. Bisher wurden diese Aktionen nicht protokolliert.
- Backend, Admin-Panel: In „Version Stats“ fehlte der Abstand zwischen der Karte „Wer hat nicht die aktuelle Version?“ und der Karte „Nutzung des Web-Players“.
- Nach `docker compose pull && docker compose up -d` braucht es keine Migration. Strg+F5 im Browser.

## [Backend 2.6.066] - 2026-12-06

- Backend, Admin-Panel: **Der Web-Player steht nicht mehr in den Geräte-Listen, sondern hat eine eigene Statistik.** Ein „Gerät“ ist dort ein Browser-Profil: Die Kennung liegt im Browser, ein privates Fenster, gelöschte Browserdaten oder ein zweiter Browser erzeugen eine neue, und ein Browser lädt beim nächsten Besuch von selbst die neueste Version. „Veraltet“ hatte dort keine Bedeutung (in der Kopie vom 06.12. standen 16 Web-Profile mit 2.6.043 in der Liste). Geändert: Web ist weg aus „Version Stats“ (Veraltet, Verteilung, Zähler, „Ohne Geräte-Meldung“), aus den Geräte-Chips der Sync Stats und aus der Geräteliste im Account; dort steht stattdessen eine Zeile „Web-Player: N Browser-Profile gemeldet, zuletzt gesehen …“.
- Backend, Admin-Panel, Version Stats: Neue Karte **„Nutzung des Web-Players“**: Browser-Profile aktiv heute, in 7 und in 30 Tagen (mit Zahl der Accounts), Accounts, die nur den Web-Player nutzen, und die Verteilung der zuletzt gemeldeten Versionen. Die Zahlen kommen aus dem Aktivitätsverlauf, der auch nach dem Aufräumen der Geräteliste bleibt: in der Kopie vom 06.12. waren es 141 Browser-Profile von 81 Accounts in 30 Tagen, die Geräteliste kannte nur noch 31. Accounts ohne jede Meldung („Version unbekannt“) bleiben getrennt von Accounts mit nur Web-Player.
- Nur die Anzeige ändert sich. Die Kennung im Browser, der Live-Status des Web-Players und der Sync (Geräte-Id bei Pushes) bleiben wie sie sind; die Wartungsschritte räumen Web-Einträge wie bisher auf.
- Nach `docker compose pull && docker compose up -d` braucht es keine Migration. Strg+F5 im Browser.

## [Backend 2.6.065] - 2026-12-06

- Backend, Admin-Panel: Die meisten Erklärungstexte stehen jetzt als Tooltip hinter einem kleinen „i“ neben der Überschrift ihrer Karte, nicht mehr als Fließtext (Dashboard, Sync Stats, Version Stats, Wartung, Account-Bereiche). Texte, die der Code erst später füllt, werden mitgeführt. Sichtbar bleiben Meldungen, die der Admin lesen muss: der Zustand von „Probelauf/Ausführen“, Hinweise bei fehlendem `pg_dump` und die Ergebnisse. Die Erklärungen der Remote-Config-Felder sind unverändert.
- Backend, Admin-Panel, Account: Die Kachel „Watch History“ (Zeilen der Server-Tabelle `watch_history`, nicht das, was die App anzeigt) ist durch **„Merkliste“** ersetzt: Titel auf der Merkliste über alle Profile, aus dem Cloud-Snapshot. Weiterschauen und Gesehen stehen weiter im Tab „Wiedergabe“. Auf dem Dashboard heißt die Zahl jetzt „Weiterschauen-Einträge (Server-Tabelle)“.
- Backend, Admin-Panel, Wartung: Die Karte „Zustand und Backup“ nutzt jetzt dieselben Kacheln wie die Automatik (Größe mit Tabellenzahl, Backup-Werkzeug mit Version) statt der auseinandergezogenen Zeilen.

## [Backend 2.6.064] - 2026-12-06

- Backend, Wartung: **Die automatische Wartung ist jetzt wählbar.** Unter Wartung → „Automatische Wartung“ gibt es einen Hauptschalter, die Anzeige von letztem und nächstem Lauf und je Art von Zeilen einen Schalter mit eigener Frist: tote Logins (an, 7 Tage), abgelaufene Einmal-Codes (an), lange stille Geräte (aus, 30 Tage), ersetzte Geräte (aus, 3 Tage) und alte App-Start-Ereignisse (aus, 7 Tage). Jede Änderung wird sofort gespeichert (in `catalog_config`, keine Migration), steht im Audit-Protokoll und gilt nach einem Neustart. Ältere gespeicherte Stände ohne Auswahl behalten das bisherige Verhalten (Logins und Codes an). Verwaiste Profildaten und Account-Löschung gibt es dort bewusst nicht. Die Karte ist neu aufgebaut: „Zustand und Backup“ und „Automatische Wartung“ sind getrennte Karten, die Schritte mit sichtbarer Erklärung.
- Backend, Wartung, Geräte: Neuer Schritt **„Ersetzte Geräte“** (`--only=superseded`, `--superseded-days`, Standard 3 Tage). Eine Neuinstallation oder gelöschte App-Daten legen eine neue Geräte-Id an, der alte Eintrag bleibt still zurück und zählte bisher mit, auch in „Version Stats“ und in den Geräte-Chips der Sync Stats (zum Beispiel dieselbe TV-App einmal mit 2.6.043 und einmal mit 2.6.046). Als ersetzt gilt ein Eintrag, der seit der Frist still ist, während ein neueres Gerät desselben Accounts mit gleicher Plattform, gleichem Gerätetyp und gleicher Herkunft aktiv ist. Das Gerät erscheint beim nächsten App-Start von selbst wieder. Es wird nur der Live-Status und die zugehörigen Start-Ereignisse entfernt.
- Backend, Admin-Panel, Version Stats und Sync Stats: Ersetzte Geräte zählen nicht mehr mit (Kachel „Davon veraltet“, Verteilung der Versionen, Liste „Veraltet“, Chips „Alte App“), unabhängig davon, ob sie schon entfernt wurden. Der Hinweis nennt, wie viele ausgeblendet sind. Gemessen an der Kopie vom 06.12.: Der eigene Account zeigte bisher TV-Einträge mit 2.6.043, 2.6.045 und 2.6.046 nebeneinander.
- Backend, Wartung: „TV-Kopplungen“ heißt jetzt **„Einmal-Codes“** (TV-Kopplungscodes, Discord-Logins, Passwort-Reset-Tokens), mit der Erklärung, dass das nicht die Anmeldung eines Fernsehers ist. Diese Zeilen werden nur während der Kopplung gelesen (10 Minuten); die Anmeldung, die der Fernseher dabei erhält, ist eine Zeile bei den Logins und wird von keiner Wartung entfernt, solange sie gültig ist. In der Kopie vom 06.12. sind seit dem 03.12. keine Logins mehr ohne Nachfolger widerrufen worden. Ein Fernseher verliert seine Anmeldung nur, wenn er 30 Tage nicht gestartet wurde (Ablauf des Logins) oder ein Admin „Alle Sitzungen abmelden“ nutzt.
- Nach `docker compose pull && docker compose up -d` braucht es keine Migration. Strg+F5 im Browser.

## [Backend 2.6.063] - 2026-12-05

- Backend, Admin-Panel: Dashboard-Karten und -Boxen lassen sich per Drag & Drop umsortieren (Maus und Touch). Jede Box hat oben einen sichtbaren Griff (⋮⋮), jede Karte unten rechts; gezogen werden kann auch an der Überschrift. Die Reihenfolge wird im Browser gespeichert (nur `dashboardOrderKey` in `localStorage`), „Anordnung zurücksetzen“ stellt die Standardreihenfolge wieder her.
- Backend, Admin-Panel, Wartung: Neuer Schalter für die automatische Wartung. Er wird in `catalog_config` gespeichert (kein neues Migrationsskript), gilt auch nach einem Neustart und hat Vorrang vor `MAINTENANCE_ENABLED`. Die Umschaltung steht im Audit-Protokoll (`POST /admin-api/maintenance/automatic`); ausgeschaltet zeigt die Statuskarte „Aus“ und keinen nächsten Lauf.
- Backend, Admin-Panel: Erklärungen (automatische Wartung, Wartungsschritte, Drag-&-Drop-Hinweis) stehen nicht mehr als Fließtext da, sondern als Tooltip hinter einem kleinen „i“ (Hover oder Tastaturfokus).
- Backend, Admin-Panel: Geräteaktivität zusätzlich mit 14 Tagen und „Gesamt“ (ab Beginn der Aufzeichnung, höchstens 365 Tage). Ab mehr als 31 Tagen wird das Diagramm kompakter, mit weniger Datumsbeschriftungen.

## [Backend 2.6.062] - 2026-12-05

- Backend, Admin-Panel: Der Inhaltsbereich war auf 1500 px begrenzt und mittig zentriert, auf breiten Bildschirmen blieb links und rechts Platz frei. Er nutzt jetzt die ganze Breite neben der Seitenleiste; Innenabstände und die Handy-Ansicht bleiben unverändert. Nur das CSS geändert, nicht im Browser angesehen.

## [Backend 2.6.061] - 2026-12-05

- Backend, Admin-Panel: Audit-Einträge ohne betroffenen Account (Wartung, Katalog u. Ä.) zeigen jetzt den ausführenden Admin, z. B. „Admin: name@example.com“, statt „Ohne Account“ aus 2.6.060. „Ohne Account“ bleibt nur als Rückfall, falls die Admin-E-Mail fehlt. Das Dashboard lädt dafür die Admin-E-Mail des Eintrags mit; die Audit-Tabelle lieferte sie schon. Nur im Code geprüft, nicht im Browser angesehen.

## [Backend 2.6.060] - 2026-12-05

- Backend, Admin-Panel: Im Dashboard stand bei Wartungsaktionen (VACUUM, Backup, Wartungsläufe) fälschlich „Account entfernt“, in der Audit-Tabelle „Gelöscht“. Diese Aktionen werden ohne Account protokolliert; das Dashboard hat jeden Eintrag ohne E-Mail als gelöschten Account angezeigt. Jetzt steht dort „Ohne Account“; „Account entfernt“ bzw. „Gelöscht“ erscheint nur noch, wenn der Eintrag eine Account-Id hat und der Account nicht mehr existiert. Das Dashboard liefert dafür die `account_id` des Eintrags mit. Nur im Code geprüft, nicht im Browser angesehen.

## [Backend 2.6.059] - 2026-12-05

- Backend, Docker-Image: Der Build von 2.6.058 schlug fehl, weil `node:24-alpine` auf einem Alpine ohne das Paket `postgresql16-client` aufbaut. Das Image nutzt jetzt `node:24-alpine3.22`, das den Client 16 noch enthält. Er muss zum Server `postgres:16` passen, sonst lassen sich die `pg_dump`-Backups der Wartungsseite nicht mit dem `pg_restore` des Servers einspielen. Gebaut wurde das Image lokal nicht (kein Docker); Tag und Paket sind gegen Docker Hub und das Alpine-Paketverzeichnis geprüft. Der Inhalt von 2.6.058 (Sync-Messung mit Account-Namen und Stufe, VACUUM-Buttons) ist unverändert.

## [Backend 2.6.058] - 2026-12-05

- Backend, Admin-Panel, Wartung: Die Messung „Sync-Pushes“ zeigt in der Tabelle der Accounts mit den meisten Pushes jetzt wie das Dashboard den Account-Namen (E-Mail, ohne E-Mail die Kurz-ID) und eine neue Spalte „Stufe“ mit dem Badge normal, hoch (ab 40 Pushes pro Stunde) oder sehr hoch (ab 120). Die Namen liefert nur die Admin-Route; `scripts/sync-stats.js` gibt weiter nur die ersten acht ID-Zeichen aus. Dazu ein Test.
- Backend, Admin-Panel, Wartung: Die Buttons „Ganze Datenbank: VACUUM“ und „VACUUM FULL“ waren zu eng und sahen nicht wie Buttons aus. Sie haben jetzt mehr Höhe und Innenabstand, einen deutlicheren Rand und Hintergrund und 18 px Abstand zur Tabelle darunter. Nur im Code angepasst, nicht im Browser angesehen.

## [Web 2.6.046] - 2026-12-05

- Web: Versionsnummer an die Android-App (2.6.046) angeglichen; keine inhaltlichen Änderungen.

## [2.6.046] - 2026-12-05

- Android, Menüs (Home, Details, Watchlist, Live TV): Hielt man OK zum Öffnen eines Menüs gedrückt, kamen die restlichen Tastenwiederholungen und das Loslassen im Menü an und lösten dort die erste Zeile aus. Auf der Serienseite markierte ein langer Druck auf eine Staffel diese still als gesehen, auf einer Episode wäre „Abspielen“ ausgelöst worden. Das Menü ignoriert jetzt einen OK-Druck, der nicht im Menü begonnen hat; zusätzlich verschluckt die Detailseite den Rest des gehaltenen OK. Auf dem Emulator (API 34) geprüft: Menü bleibt nach dem Loslassen offen, es werden keine „gesehen“-Ereignisse geschrieben. Auf der Shield nicht geprüft; ob dabei auch die Beschreibung der Serie mit aufging, ließ sich nicht nachstellen.
- Android, Live TV (Netflix-Layout): Beim Wechsel zwischen Kategorie-Chips und Senderreihe sollen sich die Reihen nicht mehr verschieben. Die Senderreihe fokussiert beim Zurückkehren die zuletzt verlassene Karte statt zum laufenden Sender zurückzuspringen; die Chipreihe schiebt den aktiven Chip nicht mehr in den ersten Slot, solange er sichtbar ist. Nur nach dem Code beurteilt, nicht auf dem Gerät gesehen.

## [2.6.045] - 2026-12-04

- Android, Live TV (Netflix-Layout): Der Wechsel zwischen Kategorie-Chips und Senderliste ist deutlich flüssiger. Zwei Ursachen: Beim Wechsel zur Liste sprang der Fokus erst auf den ersten Slot, obwohl die Liste ihre Ruheposition woanders hat; dabei wurden pro Tastendruck vier Karten (mit je zwei bis drei Bild-Painter) verworfen und neu aufgebaut. Jetzt bekommt die schon vorhandene Karte direkt den Fokus. Außerdem wurde bei jedem Wechsel die Fokus-Zone in den ViewModel-Zustand geschrieben, was den ganzen Live-TV-Screen zweimal neu komponierte; im Netflix-Layout (stellt immer die Senderliste wieder her) wird sie nur noch einmal gespeichert. Auf der Shield gemessen (Release, Tastendrücke per `adb`): 0–9 % ruckelnde Frames statt 17–39 %, p99 13–25 ms statt 120–150 ms (je Lauf bleibt ein einzelner Ausreißer von 57 bzw. 150 ms). Links/Rechts in der Liste unverändert (11–14 %). Das Aussehen wurde nicht per Bild geprüft.
- Android, Live TV (klassisches Layout): Die Kategorieliste zeigt keine eigene Rubrik „Ausgeblendet" mehr; ausgeblendete Kategorien lassen sich weiter in den Einstellungen wieder einblenden (im Netflix-Layout bleiben sie als Chips am Ende). Das Programmraster ist leichter: Der Titel einer Zelle wird nur noch bei Zellen am Rand des sichtbaren Bereichs neu vermessen; Skalierung und Transparenz einer Zelle liegen in einer Zeichenebene (abgedunkelte Zellen brauchen keinen Offscreen-Puffer mehr) und lösen keine Neukomposition pro Frame aus; das Heranscrollen dauert 140 ms (Tween) statt der Standard-Feder; im EPG-Modus beobachten die Zeilen das Zeitfenster nicht mehr, das dort ohnehin ignoriert wird. Auf der Shield gemessen: 7–13 % ruckelnde Frames statt 23–29 % bei Links/Rechts-Sprüngen im Raster, p95 17–19 ms statt 36–40 ms, p99 48–69 ms statt 121–125 ms. Der erste Sprung von der Senderliste ins Raster kostet nach der Installation weiter etwa 285–320 ms (mit voll kompilierter App 91 ms), siehe nächster Punkt.
- Android, Updates: Die App legt dem Update die Baseline-Profile bei. Ein per Sideload installiertes Update läuft sonst interpretiert, bis Android es im Leerlauf kompiliert; auf der Shield (Android 11) lief das erste Öffnen von Live TV dadurch mit 83–93 % ruckelnden Frames und einem Median von 125–150 ms, mit Profil bei der Installation mit 31–34 % und 11 ms (Kaltstart 700–740 ms statt 892–965 ms). Der Release-Workflow veröffentlicht dafür `…api28-30.dm` und `…api31plus.dm` neben der APK; der Updater lädt die passende Datei (best effort), schreibt sie als `base.dm` in die Installations-Session und installiert bei einer Ablehnung durch Android ohne sie noch einmal. Geprüft ist die Annahme der Datei mit `adb install-multiple` auf der Shield; der Weg durch die In-App-Installation, der neue Workflow-Schritt und andere Android-Versionen als 11 sind nicht geprüft. Bei einer Handinstallation der APK greift das nicht.
- Android, Quellenliste: Das Scrollen mit der Fernbedienung gleitet jetzt (110 ms) und hält die fokussierte Zeile mit etwas Abstand zum Rand, statt in ganzen Zeilen zu springen; der Quellen-Vorabruf startet erst, wenn der Fokus 250 ms ruht, nicht bei jedem Schritt. Auf der Shield gemessen (28 Schritte nach unten/oben): 11–13 % ruckelnde Frames statt 35–37 %, p99 19–21 ms (gleich viele ruckelnde Frames bei dreimal so vielen gezeichneten Frames).
- Android, Serien-/Detailseite: Die Zeilen unter dem Kopfbereich (Staffeln, Episoden, Besetzung usw.) werden vorab komponiert und bleiben um den Sichtbereich herum im Speicher. Das erste Herunterscrollen kostete vorher bis zu 33 ms Layout in einem Frame, jetzt 11–13 ms. Gemessen: Herunterscrollen 4–9 % ruckelnd statt 14 % (p99 20 ms statt 77 ms), Hinaufscrollen 5–6 % statt 8,5 %, Staffelwechsel mit OK 12 % statt 21 % (p99 117 ms statt 133 ms; die Neuberechnung der Episodenleiste dauert dabei weiterhin 60–75 ms). Direkt nach einer Installation baut Android den Shader-Cache neu auf; die ersten Sekunden nach einem Update können deshalb einzelne 15–30-ms-Frames enthalten.
- Offen: Langdruck und Scrollen auf den Detail-Seiten sind nur teilweise geprüft (Staffelwechsel mit OK weiter bei p99 117 ms); ob gehaltenes OK auf Staffel und Episode das Menü öffnet, ließ sich mit `adb` nicht belegen.

## [2.6.044] - 2026-12-03

- Android, Home: „Weiter ansehen" springt nach dem Aufbau nicht mehr um. Die Reparatur der Metadaten ersetzt Poster und Backdrop nicht mehr, sondern füllt nur fehlende Felder (vorher wurden bei Filmen und Serien nach etwa 4 s die Cover getauscht). Die Episodenzahl („Noch N Episoden") gehört jetzt zur Prüfung, welche Karten nachgeladen werden; vorher bekamen nur Karten das Badge, bei denen Trakt die Zahl schon mitlieferte, Serien mit sonst vollständigen Daten nie. Gefundene Zahlen werden pro Karte gemerkt und bei späteren Listen ohne Zahl wieder eingesetzt. Auf der Shield geprüft: „Tracker" zeigt „Noch 8 Episoden", Bilder und Badges bleiben zwischen 16 s und 61 s nach dem Start unverändert.
- Android, Live TV (Programmraster): Der Titel einer Zelle hat jetzt 10 dp Innenabstand und, wenn er am linken Rand des Rasters klebt, 8 dp Abstand zum Rand; der Favoriten-Stern in der Senderzeile hat 12 dp Luft zum rechten Ende. Der Scroll-Offset wird im Layout statt in der Komposition gelesen (Titel-Position, NOW-Linie); der Fokus-Zustand pro Zeile ändert nur noch die betroffene Zeile.
- Android, Live TV (klassisches Layout): Im Hero-Infofeld steht das Senderlogo jetzt rechts, ohne Kachel dahinter, und die Zeile mit der Kategorie („Movies", „Docs" …) über dem Sendernamen entfällt. Die Senderzeile links hat auf beiden Seiten denselben Eckenradius wie die Programmzellen (6 dp). Die Einstellung „Kanalnummern" ist unberührt: Die Nummer erscheint wie bisher nur in der Senderzeile, das Hero-Feld hat nie eine gezeigt.
- Android, Live TV: Wird OK in der Senderliste (klassisches Layout) gehalten, öffnet das Menü; das Loslassen löst danach keinen Klick mehr aus.
- Android, Baseline-Profil: Regeln für Live TV, Player, Profil, Login, Offline und `player/` ergänzt (Live TV hatte 0 Treffer). Auf der Shield mit gleichem Build verglichen: p90 beim Öffnen von Live TV 48–73 ms statt 89–150 ms, der Anteil ruckelnder Frames blieb bei 30–36 %.
- Gemessen auf der Shield (Release 2.6.044, nur mit Hilfe von `adb`-Tastendrücken): Das Raster im klassischen Live TV ruckelt weiter bei Links/Rechts-Sprüngen (38–43 % statt 50–53 %, p99 57–81 ms). Ursache ist das Recompose pro Schritt (17–25 ms), ein größerer Umbau steht noch aus. Netflix-Layout, Mediathek, Details und Player sind unauffällig. Nicht geprüft: Long-Press auf Staffel/Episode (mit `adb` nicht auslösbar), Suche mit Eingabe.

## [Backend 2.6.057] - 2026-12-03

- Backend, Cloud-Sync: **Ein Push ohne Revisionsprüfung kann keine Profile mehr löschen.** Ein Push ohne `expectedRevision` ist nicht auf dem neuesten Snapshot aufgebaut (eine offline zwischengespeicherte Kopie des Web-Players, eine alte App). Der Server hat die Profilliste daraus unverändert übernommen: Kannte das Gerät ein Profil nicht, verschwand es aus der Liste, und Live-TV-Gruppen und Einstellungen blieben als „verwaiste“ Daten zurück, die der Wartungsschritt „Verwaiste Profildaten“ (bis 2.6.056 standardmäßig an) dann endgültig löschte. Das ließ sich mit der echten Merge-Funktion nachstellen und passt zu den gemeldeten Symptomen (Kategorien weg, Einstellungen anders). Jetzt kommt ein in einem solchen Push fehlendes Profil samt seinen Profil-Daten zurück, außer eine Löschmarkierung (`profileDeletedAtById`, schreiben die Apps und das Admin-Panel) sagt, dass es mit Absicht gelöscht wurde. Pushes mit Revisionsprüfung (alle Android-Pushes, der normale Web-Weg) bleiben maßgeblich und dürfen Profile weiter entfernen. Mit Tests (Merge-Funktion) und einem Lauf gegen den echten Server mit einer Datenbank-Kopie geprüft.
- Backend, Admin-Panel: In „Sync Stats“ und „Auffällige Syncs“ trägt ein Account mit einer Android-App vor 2.6.040 die Markierung „Alte App: Live-TV-Stand alle 21 s“. Diese Apps laden den Live-TV-Stand nach jedem Senderwechsel hoch, bis zu alle 21 Sekunden; erst ab 2.6.040 höchstens alle 5 Minuten. Gemessen an der Kopie vom 03.12.: 7 Accounts mit einer solchen App machten in 24 Stunden 73 % aller Pushes (1.618 von 2.230) und 70 % des Uploads. Dagegen hilft nur ein App-Update.
- Nach `docker compose pull && docker compose up -d` braucht es keine Migration. Strg+F5 im Browser.

## [Backend 2.6.056] - 2026-12-03

- Backend, Wartung: **„Verwaiste Profildaten“ ist vorsichtiger und standardmäßig aus.** Der Schritt entfernte bisher alle Profil-Daten (Live-TV-Gruppen, Einstellungen, Playlists), deren Profil in der Profilliste fehlte, sofort und bei jedem Lauf. Fehlte ein Profil dort nur wegen eines Sync-Fehlers eines Geräts, waren seine Daten damit weg. Jetzt gilt: Der Schritt ist weder im Skript noch im Panel vorausgewählt (`orphans` läuft nur mit `--only=orphans` bzw. eingeschaltetem Schalter), und er entfernt nur Profile, die die App als gelöscht markiert hat (`profileDeletedAtById`) und an denen seit mindestens **30 Tagen** nichts mehr geschrieben wurde (`--orphan-days`, im Panel „Tage gelöscht“). Daten ohne Löschmarkierung bleiben immer; der Probelauf nennt, wie viele Profile aus diesem Grund bleiben. Die automatische Wartung fasst Snapshots weiterhin nicht an. Der Knopf „Verwaiste Profildaten entfernen“ im Account-Bereich bleibt für den bewussten Einzelfall unverändert. Getestet gegen eine echte Datenbank und eine Kopie der Produktionsdaten (dort nichts betroffen).
- Admin-Panel: Die Toast-Meldungen oben rechts sind noch durchsichtiger (der Hintergrund lässt die Seite durchscheinen, bleibt aber unscharf und lesbar).
- Nach `docker compose pull && docker compose up -d` braucht es keine Migration. Strg+F5 im Browser.

## [Backend 2.6.055] - 2026-12-03

- Backend, Wartung: **VACUUM für die ganze Datenbank.** Unter Wartung → Größe und VACUUM gibt es zwei neue Knöpfe: „Ganze Datenbank: VACUUM“ (`vacuum (analyze)`, sperrt nichts) und „Ganze Datenbank: VACUUM FULL“ (schreibt jede Tabelle neu, jede ist dabei kurz gesperrt). Die Knöpfe je Tabelle bleiben. `POST /admin-api/maintenance/vacuum` nimmt dafür `table` (leer = ganze Datenbank) und `mode` (`full` oder `plain`, Standard `full`; anderes ergibt 400). Größe vorher und nachher stehen in der Meldung, im Verlauf und im Audit-Protokoll (`maintenance_vacuum`, jetzt mit Modus). An einer Kopie der echten Datenbank (21 MB) gemessen: 0,4 s bzw. 2,5 s, Zeilenzahlen und Inhalte unverändert, 21 MB → 19 MB. MAINTENANCE.md nennt die Befehle für die ganze Datenbank.
- Nach `docker compose pull && docker compose up -d` braucht es keine Migration. Strg+F5 im Browser.

## [Backend 2.6.054] - 2026-12-03

- Backend, Wartung: Der Schritt **„Doppelte gültige Logins“** ist aus `scripts/db-cleanup.js` und aus der Rubrik Wartung **entfernt**. Er hat am 02.12.2026 um 06:39 in einer einzigen Aktion 145 gültige Logins von 48 Accounts abgemeldet; 126 davon waren älter als 7 Tage, aber noch gültig, also selten benutzte Geräte (überwiegend Web-Browser und TV-Kopplungen), und die Nutzer mussten sich neu anmelden. Ein Gerät hält genau einen gültigen Login, deshalb lässt sich ein „doppelter“ nicht von einem zweiten echten Gerät unterscheiden (gleicher Client, gleiche Browser-Kennung, gleiche IP). Kein Schritt meldet jetzt noch gültige Logins ab; entfernt werden nur Logins, die schon widerrufen oder abgelaufen sind. Ein Test gegen eine echte Datenbank stellt das sicher (drei gleich aussehende gültige Logins, einer wochenlang unbenutzt, bleiben bei allen Schritten erhalten). `--only=duplicates` meldet jetzt „Unbekannter Schritt“.
- Nicht betroffen: Die automatische Wartung (`src/maintenance.js`) löscht nur Logins, die schon widerrufen oder abgelaufen und seit mehr als 7 Tagen tot sind, dazu abgelaufene Kopplungen und Tokens. Das kann niemanden abmelden. Der Knopf „Ereignisse & Logins bereinigen“ im Account-Bereich (Danger Zone → Erweitert) hatte dieselbe Regel und konnte ebenfalls echte Geräte abmelden. Er heißt jetzt „Alte Ereignisse bereinigen“ und löscht nur noch App-Start-Ereignisse (je Gerät bleibt das neueste); Logins fasst er nicht mehr an. Die Route `POST /admin-api/accounts/:id/devices/cleanup` liefert deshalb nur noch `removed_events`. „Alle Sitzungen abmelden“ ist unverändert und meldet absichtlich ab.
- Nach `docker compose pull && docker compose up -d` braucht es keine Migration. Strg+F5 im Browser.

## [Backend 2.6.053] - 2026-12-02

- Backend, Admin-Panel: Fix für den Account-Bereich „Danger Zone → Erweitert“. Die Rubrik **Wartung** (2.6.050) benutzte denselben CSS-Klassennamen `maintenance-actions` wie dieser Bereich und hat dessen Anordnung verschoben (Text und Knöpfe lagen nebeneinander und versetzt). Die neue Rubrik heißt jetzt `maint-actions`; beide Seiten sehen wieder aus wie vorher. Nach dem Update Strg+F5.

## [Backend 2.6.052] - 2026-12-02

- Backend, Admin-Panel: Die Toasts erscheinen jetzt **oben rechts** statt unten rechts und haben einen **halbtransparenten Farbhintergrund** (grün, gelb, rot, grau) über einem leicht unscharfen Seitenhintergrund. Sie gleiten von rechts herein. Der Container steckt jetzt direkt in der Seite und nicht mehr im Dashboard, gilt also überall, auch auf dem Anmeldebildschirm.
- Backend, Admin-Panel (Wartung): Nach „Ausführen“ verschwindet die Ergebnisliste von der Seite. Die Zahlen stehen stattdessen im Toast („Wartung ausgeführt: Doppelte gültige Logins: 1“, oder „es gab nichts zu entfernen“), und im Verlauf weiter unten und im Audit-Protokoll. Die Liste des Probelaufs bleibt stehen, bis ausgeführt wird.
- Nach `docker compose pull && docker compose up -d` braucht es keine Migration. Strg+F5 im Browser.

## [Backend 2.6.051] - 2026-12-02

- Backend, Admin-Panel: Die Karten im Versionsstand (Dashboard und „Version Stats“) sind neu geordnet und beschriftet, weil sie nicht zu den Account-Zahlen passten: Die **obere Reihe zählt Accounts** („Accounts gesamt“, „Version bekannt“ = Accounts, von denen sich in 30 Tagen ein Gerät gemeldet hat, „Version unbekannt“ = Accounts ohne Gerätemeldung), die **untere Reihe zählt Geräte** („Geräte mit bekannter Version“, „Davon auf aktueller Version“, „Davon veraltet“) und die Accounts mit veralteten Geräten. Jede Karte hat einen kurzen Erklärsatz. Seltene Zahlen (Geräte mit unbekannter Version, neuer als das Release, über 30 Tage still) stehen nur noch als Zeile „Zusätzlich: …“, wenn sie nicht 0 sind. Der Erklärtext unter „Version Stats“ beschreibt, woher die Zahlen kommen und warum Accounts „Version unbekannt“ sein können (sehr alte App ohne Live-Status, oder Eintrag entfernt und kommt beim nächsten App-Start zurück).
- Dafür liefert `/admin-api/version-status` jetzt zusätzlich `totals.accountsTotal` (alle Accounts).
- Nach `docker compose pull && docker compose up -d` braucht es keine Migration. Strg+F5 im Browser.

## [Backend 2.6.050] - 2026-12-02

- Backend, Admin-Panel: Neue Rubrik **Wartung** in der Seitenleiste. Sie bringt alles, was das Skript `db-cleanup.js` kann, als Knöpfe ins Panel:
  - **Aufräumen:** alle sieben Schritte (tote Logins, abgelaufene Kopplungen und Tokens, lange stille Geräte, alte App-Start-Ereignisse, verwaiste Profildaten, doppelte gültige Logins, inaktive Accounts) als Auswahl mit den Fristen als Zahlenfeldern. „Probelauf“ zeigt die Zahlen und ändert nichts. „Ausführen“ geht erst nach einem Probelauf mit denselben Einstellungen und fragt nach. Die beiden gefährlichen Schritte (doppelte Logins abmelden, inaktive Accounts löschen) sind nie vorgewählt und verlangen das Eintippen von `LOGINS ABMELDEN` bzw. `ACCOUNTS LÖSCHEN`; das erzwingt auch das Backend.
  - **Zustand:** Größe der Datenbank, Status der Automatik, ihr letzter Lauf (seit dem Start) und der nächste.
  - **Tabellen:** Größe und Zeilen je Tabelle mit „VACUUM FULL“ pro Tabelle.
  - **Backup:** „Backup herunterladen“ erstellt mit `pg_dump` (Format `custom`) eine Datei und lädt sie herunter. Dafür steckt `pg_dump` (PostgreSQL 16) jetzt im Backend-Image; die Datei wird zuerst fertig geschrieben, damit ein fehlgeschlagener Dump als Fehler erscheint und nie als abgeschnittener Download.
  - **Verlauf:** die letzten Läufe von dieser Seite mit Admin und Ergebnis; jeder echte Lauf, jedes VACUUM und jedes Backup steht auch im Audit-Protokoll.
  - Es läuft immer nur eine Wartung gleichzeitig, auch zusammen mit der Automatik und dem Skript.
  - **Messen:** Panel und Skript können jetzt dasselbe. Die Seite **Wartung** hat einen Bereich „Messen“ mit den fünf Messungen von `scripts/sync-stats.js` als Schalter (Snapshot-Größen, größte Abschnitte, gzip-Kompression, Zeilen-Tabellen, Sync-Pushes mit den auffälligsten Accounts) und „Messung starten“. Es wird nur gelesen und nur Größen und Anzahlen angezeigt, Accounts nur mit dem Anfang ihrer ID. Das Skript bekommt dazu `--only=snapshots,sections,compression,tables,pushes`, um einzelne Teile zu wählen. Beide benutzen denselben Code (`src/sync-stats.js`), auf einer Kopie der echten Daten (Dump vom 02.12.) sind die Zahlen identisch zu denen des bisherigen Skripts; die Ausgabe des Skripts ist nur anders formatiert (Zahlen mit deutschen Tausenderpunkten, Tabellen in Spalten). Die gzip-Rechnung läuft jetzt asynchron und blockiert den Server nicht.
- Backend, Wartung: Die Schritte liegen jetzt in einem gemeinsamen Modul (`src/db-cleanup.js`), das das Skript und das Panel benutzen. Die Ausgabe des Skripts bleibt gleich. Neu: Fristen sind auf 1 bis 3650 Tage begrenzt.
- Geprüft an einer Kopie der echten Daten (Dump vom 02.12.): neues Image, Login, Probelauf aller Schritte, Ausführen ohne und mit falschem Bestätigungswort, VACUUM FULL, Backup-Download (die Datei ließ sich in eine leere Datenbank zurückspielen, Zeilenzahlen gleich), Löschen eines künstlichen inaktiven Accounts (genau dieser eine, mit Audit-Eintrag), dazu die Echt-Datenbank-Tests.
- Backend, Admin-Panel: Die Geräte-Zahlen im Dashboard sind besser beschriftet. Unter dem Diagramm „Aktive Geräte pro Tag“ steht jetzt, was ein Balken und was der Kreis zählt, mit beiden Zahlen (Summe der Balken und verschiedene Geräte). Der Kreis sagt „verschiedene Geräte in den letzten N Tagen, jedes nur einmal gezählt“, der Tooltip eines Balkens „N Geräte an diesem Tag aktiv“. Die Karte im Versionsstand heißt „In der Geräteliste · 30 Tage“ mit dem Zusatz „ohne entfernte Geräte“, „Über 30 Tage nicht gesehen“ trägt den Zusatz „noch in der Liste, aber still“, und der Hinweistext unter „Version Stats“ erklärt, warum diese Zahl kleiner sein kann als die im Kreis (entfernte Geräte fehlen dort, bis sie sich wieder melden). In `MAINTENANCE.md` steht dazu eine Tabelle mit Beispielzahlen.
- Nach `docker compose pull && docker compose up -d` braucht es keine Migration. Strg+F5 im Browser.

## [Backend 2.6.049] - 2026-12-02

- Backend, Wartung: `scripts/db-cleanup.js` hat einen neuen Schritt `duplicates`, der doppelte gültige Logins bei allen Accounts auf einmal abmeldet (gleicher Account, Client, Gerätetyp, Browser-Kennung und IP, der neueste bleibt). Das ist dieselbe Regel wie der Button „Ereignisse & Logins bereinigen“ im Account-Bereich. Der Schritt läuft nie von allein, sondern nur mit `--only=duplicates`, und wie alles im Skript zuerst als Trockenlauf. Auf einer Kopie der echten Daten (Stand 01.12.) fand der Probelauf 209 doppelte von 543 gültigen Logins in 57 Accounts, änderte im Trockenlauf nichts, meldete sie mit `--apply` ab, und ein zweiter Lauf fand 0.
- Doku: `backend-cloud/MAINTENANCE.md` neu gegliedert: alle Optionen und Schritte als Tabellen, Rezepte, Vergleich der Panel-Buttons mit dem Skript, Backup und Wiederherstellen, Updates und Migrationen sowie eine Erklärung, warum „Genutzte Geräte“ und „Aktive Geräte · 30 Tage“ unterschiedliche Zahlen zeigen.

## [Backend 2.6.048] - 2026-12-01

- Backend, Admin-Panel: Alle Rückmeldungen laufen jetzt über ein einheitliches Toast-System mit drei Arten: grün „Erfolg“, gelb „Warnung“ und rot „Fehler“ (dazu grau „Hinweis“ für reine Erklärungen). Toasts stapeln sich unten rechts (höchstens vier), lassen sich mit × schließen, bleiben beim Überfahren oder Fokussieren stehen und verschwinden von selbst (Erfolg nach 5 s, Warnung nach 9 s, Fehler nach 12 s). Dieselbe Meldung mehrfach hintereinander erscheint einmal mit Zähler („×2“). Fehler werden Screenreadern als Alarm gemeldet, alles andere als Status.
  - Warnung statt Fehler gibt es für Eingaben, die nicht passen (zum Beispiel eine TMDB-ID mit Buchstaben), für einen Snapshot, der parallel geändert wurde (HTTP 409), für den Live-Status, der sich nicht aktualisieren ließ, und für Konten-Löschungen, die mittendrin abgebrochen wurden.
  - Das Ergebnis eines Speicherns oder Löschens (Einzel-Änderung, globale Änderung, App-Einstellungen, Remote Config) erscheint nur noch als Toast und nicht mehr zusätzlich als Zeile unter dem Formular. „Wird gespeichert…“ bleibt als Fortschritt am Formular stehen, und ein Abbruch im Bestätigungsdialog hinterlässt keine Meldung mehr.
  - Anmeldefehler und Fehler im Bestätigungsdialog bleiben bewusst am jeweiligen Feld.
- Backend, Admin-Panel: Das Diagramm „Genutzte Geräte“ behält jetzt die Einordnung (Plattform und Gerätetyp) auch nach dem Entfernen eines Geräts aus der Geräteliste. Bisher landeten solche Geräte unter „Unbekannt“.
  - Neue Migration `017_device_activity_device_type.sql`: Die Tagesaktivität speichert Plattform und Gerätetyp. Die Migration füllt auch die bisherigen Zeilen nach, zuerst aus der Geräteliste, dann aus dem neuesten App-Start-Ereignis desselben Geräts. Sie ist wiederholbar. An einer Kopie der echten Daten (Dump vom 01.12.) sank „Unbekannt“ im 7-Tage-Fenster von 21 auf 6 von 123 Geräten; die übrigen sind weder in der Geräteliste noch in den Ereignissen bekannt.
  - Nach `docker compose pull && docker compose up -d` einmal `docker compose exec streamnet-backend npm run migrate` ausführen. Bis dahin läuft der Live-Status wie bisher weiter und das Diagramm nutzt nur die Geräteliste, ein Heartbeat schlägt also nie fehl, nur weil die Migration noch fehlt.
  - Der Heartbeat schreibt die Einordnung nur, wenn sie sich ändert; der 30-Sekunden-Takt schreibt also keine zusätzlichen Zeilen.

## [Backend 2.6.047] - 2026-12-01

- Backend, Admin-Panel: In den Tabellen von Dashboard („Auffällige Syncs“), „Sync Stats“ und „Version Stats“ (beide Reiter) gibt es keine Spalte „Öffnen“ mehr. Stattdessen ist die ganze Zeile klickbar und öffnet den Account, genau wie in der Account-Liste: Hand-Cursor, Hervorhebung beim Überfahren, der Name wird beim Überfahren akzentfarben, und mit der Tastatur geht es per Tab und Enter oder Leertaste. Die E-Mail steht dafür fett wie in der Account-Liste.

## [Backend 2.6.046] - 2026-12-01

- Backend, Admin-Panel: Im Account-Bereich „Wiedergabe“ stehen unter „Weiterschauen“ und „Gesehen“ keine Beschreibungstexte mehr, nur noch die Überschrift mit der Anzahl. Fehlt der `TMDB_API_KEY` im Backend, weist die Liste weiterhin selbst darauf hin.

## [Backend 2.6.045] - 2026-12-01

- Backend, Wartung: Das Backend räumt jetzt selbst auf (`src/maintenance.js`): fünf Minuten nach dem Start und danach alle sechs Stunden. Es kennt bewusst nur vier Arten von Zeilen, die niemand mehr nutzen kann: Logins, die widerrufen oder abgelaufen sind und seit mehr als sieben Tagen tot sind, sowie TV-Kopplungscodes, Discord-Logins und Passwort-Reset-Tokens, die seit mehr als einem Tag abgelaufen sind. Geräte, Ereignisse, Snapshots und Accounts fasst die Automatik nie an; das bleibt dem Skript `db-cleanup.js` auf Zuruf.
  - Warum das sicher ist: Eine Erneuerung des Logins verlangt „nicht widerrufen und nicht abgelaufen“, das Panel zählt und listet nur gültige Logins, und jede Abfrage der Kopplungen und Tokens verlangt „noch nicht abgelaufen“. Fehlt eine Zeile, antwortet das Backend genauso wie bei einer abgelaufenen. Die Bedingung steht zusätzlich noch einmal direkt am Löschbefehl, sodass eine Zeile, die sich zwischendurch geändert hat, nicht gelöscht wird.
  - Es wird in kleinen Stücken gelöscht (2000 Zeilen je Befehl, höchstens 50 Stücke je Tabelle und Lauf), damit keine Tabelle lange gesperrt ist. Eine Sperre in der Datenbank sorgt dafür, dass nur ein Lauf gleichzeitig arbeitet. Ein Fehler wird nur protokolliert und stört den Server nicht. Gelöscht wird nur, wenn etwas zu löschen war, dann steht eine Zeile mit den Anzahlen im Log.
  - Abschaltbar mit `MAINTENANCE_ENABLED=false` in der `.env`; Standard ist an.
  - Die Bedingungen teilt sich die Automatik mit `db-cleanup.js`, beide sind also immer einer Meinung, was „tot“ heißt.
  - Geprüft: fünf Tests mit einer nachgebauten Datenbank (Tabellen, Stückelung, Sperre, Fehler, Zeitplan) und ein Test gegen ein echtes PostgreSQL mit Grenzfällen, der mit `TEST_DATABASE_URL=... npm test` läuft: gültige Logins, vor einem Tag widerrufene, vor sechs Tagen abgelaufene, noch offene Kopplungen und Tokens bleiben; vor acht Tagen widerrufene oder abgelaufene Logins und seit zwei Tagen abgelaufene Kopplungen und Tokens gehen; Geräte, Ereignisse, Snapshot und Account bleiben unberührt. Bewusst eingebaute Fehler (Frist auf 0, Frist ohne Prüfung, die gültige Logins mitlöschen würde) lassen diesen Test scheitern. An einer Kopie echter Daten (Dump vom 01.12.) entfernte ein Lauf in 0,2 Sekunden 45.225 Logins, 1.478 TV-Kopplungen, 24 Discord-Logins und 17 Tokens, ließ die 546 gültigen Logins und alle Geräte, Ereignisse und Accounts unverändert, und ein zweiter Lauf fand nichts mehr.

## [Backend 2.6.044] - 2026-12-01

- Backend, Wartung: Neues Skript `scripts/db-cleanup.js` räumt Daten auf, die nichts mehr liest. Ohne `--apply` ist es ein Trockenlauf, der genau die Zahlen des echten Laufs zeigt (alle Schritte laufen in einer Transaktion, die zurückgerollt wird); mit `--apply` wird gespeichert. Es zeigt nur Zahlen und kurze ID-Anfänge, keine E-Mails. Aufruf: `docker compose exec streamnet-backend node scripts/db-cleanup.js [--apply] [--only=...]`.
  - `sessions`: widerrufene oder abgelaufene Logins, die seit mehr als 7 Tagen tot sind (`--session-days`). Jede Token-Erneuerung hinterlässt einen toten Eintrag, ein Gerät kommt auf mehrere pro Tag. Ein toter Login kann nie wieder genutzt werden; gültige Logins werden nicht angefasst.
  - `pairing`: seit einem Tag abgelaufene TV-Kopplungscodes, Discord-Logins und Passwort-Reset-Tokens.
  - `devices`: Geräte ohne Meldung seit 30 Tagen (`--device-days`) samt ihrer App-Start-Ereignisse, einschließlich Geräten ohne Live-Status.
  - `events`: App-Start-Ereignisse, die älter als 7 Tage sind (`--event-days`); je Gerät bleibt das neueste.
  - `orphans`: Daten gelöschter Profile in den Cloud-Snapshots, genau wie „Verwaiste Profildaten entfernen“ im Panel, mit Zeilensperre, Revisionserhöhung und Audit-Eintrag je Account. Die Profile selbst bleiben unberührt.
  - `accounts` (nur auf ausdrücklichen Wunsch, `--only=accounts`): Accounts, die seit 90 Tagen (`--account-days`) weder Gerätemeldung noch Login, Sync oder Wiedergabe hatten, samt allen Daten und Audit-Eintrag.
  - An einer Kopie echter Daten (Dump vom 01.12.) getestet: Trockenlauf und Ausführung lieferten dieselben Zahlen, ein zweiter Lauf fand nichts mehr, gültige Logins, Profile und Accounts blieben unverändert, und der Account-Schritt löschte inklusive aller abhängigen Zeilen ohne Waisen.

## [2.6.043] - 2026-12-01

- Android: Die Versionsnummer folgt wieder der Nummer von Web-Player und Backend (2.6.043). Funktional ändert sich in der App nichts gegenüber 2.6.042.

## [Web 2.6.043] - 2026-12-01

- Web-Player: Die Versionsnummer folgt wieder der Nummer von App und Backend (2.6.043). Funktional ändert sich im Web-Player nichts gegenüber 2.6.042.

## [Backend 2.6.043] - 2026-12-01

- Backend, Admin-Panel: Die Plakette unten in der Seitenleiste zeigte immer „Version 1.0.042“, weil die Nummer fest im HTML stand. Jetzt fragt das Panel die laufende Backend-Version beim Öffnen und nach der Anmeldung ab (neuer, leichter Endpunkt `GET /admin-api/info`, nur für Admins, mit Test) und zeigt sie an.
- Backend, Admin-Panel: Die Karte „Versionsstand“ (Dashboard und „Version Stats“) war zu eng. Jetzt gibt es mehr Luft zwischen Überschrift, Kacheln, Versions-Chips und Tabelle (größere Kacheln mit mehr Innenabstand, 14 px Abstand dazwischen, großzügigere Tabellenzeilen). Auch die Sync-Tabelle hat mehr Abstand zwischen den Geräte-Chips.
- Backend, Admin-Panel: In der Tabelle „Veraltet“ erzeugten Accounts mit vielen Geräten eine Wand aus Chips. Gleiche Geräte (gleicher Typ und gleiche Version) werden jetzt zu einem Chip mit Anzahl zusammengefasst („TV 2.6.041 −1 ×2“), und es werden höchstens sechs Chips gezeigt, der Rest steht als „+N weitere“ (der Mauszeiger zeigt die Einträge).

## [Backend 2.6.042] - 2026-12-01

- Backend: Die Versionsnummer folgt jetzt der App und dem Web-Player und springt von 1.0.082 auf 2.6.042 (dieselbe Nummer wie das Android-Release). Funktional ändert sich dadurch nichts; die älteren Nummern 1.0.x sind kleiner und gelten weiter als älter.
- Backend, Admin-Panel: Auf dem Dashboard waren die Abstände zwischen den Karten uneinheitlich (zwei Karten hatten zusätzlich 20 px Außenabstand). Jetzt sind alle Abstände gleich groß. Außerdem stehen die sechs Zahlen-Kacheln („Accounts“ bis „Datenbank“) auf einer Linie: „Geräte online“ und „Gültige Logins“ sind Knöpfe und hatten ihren Inhalt senkrecht zentriert, die anderen Kacheln oben beginnend.
- Backend, Admin-Panel: Die Seitenleiste hat zwei neue Rubriken, „Sync Stats“ und „Version Stats“. Dort liegen jetzt die großen Karten, die bisher auf dem Dashboard standen, jeweils mit eigenem „Aktualisieren“-Knopf (drehendes Symbol wie überall). Die geöffnete Rubrik bleibt nach einem Neuladen erhalten, und „Öffnen“ in den Tabellen springt weiterhin in den Account.
  - „Sync Stats“: die komplette Sync-Gesundheit der letzten 24 Stunden mit allen Zahlen und den zehn Accounts mit den meisten Pushes.
  - „Version Stats“: der komplette Versionsstand mit den Reitern „Veraltet“ und „Ohne Geräte-Meldung“ samt Tabellen.
- Backend, Admin-Panel, Dashboard: Statt der vollen Sync-Gesundheit zeigt das Dashboard nur noch die Karte „Auffällige Syncs“ mit den Accounts, die als „hoch“ oder „sehr hoch“ eingestuft sind. Ist keiner auffällig, steht dort, dass alles im grünen Bereich liegt. „Alle Sync Stats“ führt zur Rubrik.
- Backend, Admin-Panel, Dashboard: Vom Versionsstand bleibt auf dem Dashboard nur die Übersicht, nämlich acht gleich große Kacheln (aktuelle Versionen, aktive Geräte, auf aktueller Version, veraltet, Accounts mit veralteten Geräten, unbekannt, neuer als das Release, lange nicht gesehen) und darunter die Verteilung der Versionen je Plattform (Android vor Web). Statt der losen Zahlenliste, die sich ungleichmäßig verteilte, sind die Zahlen jetzt ausgerichtet, mit Prozent und „von …“ neben dem Wert. „Alle Version Stats“ führt zur Rubrik. Keine Änderung an den Endpunkten.

## [Web 2.6.042] - 2026-12-01

- Web-Player: Die Versionsnummer folgt jetzt der App und springt von 1.0.100 auf 2.6.042 (dieselbe Nummer wie das Android-Release). Funktional ändert sich nichts. Die Admin-Karte „Versionsstand“ zeigt Web-Geräte mit einer 1.0.x-Version danach als veraltet, bis die Seite einmal neu geladen wurde. Hinweis im Admin-Panel „Web-Player ab 1.0.092“ gilt weiter, denn 2.6.042 ist neuer.

## [Backend 1.0.082] - 2026-12-01

- Backend, Admin-Panel: Neue Karte „Versionsstand · Wer hat nicht die aktuelle Version?“ im Dashboard (Endpunkt `GET /admin-api/version-status`, nur für Admins). Sie vergleicht die Version jedes Geräts mit dem aktuellen Stand: Android gegen das veröffentlichte APK-Release auf GitHub, Web gegen den laufenden Web-Player (dieselben Abfragen wie die Versionskarten oben, jetzt 30 Sekunden zwischengespeichert, damit ein Dashboard-Aufruf GitHub nicht doppelt fragt). Die Version eines Geräts ist die, die es zuletzt im Live-Status gemeldet hat; berücksichtigt werden Geräte, die sich in den letzten 30 Tagen gemeldet haben.
  - Oben stehen die Zahlen: aktive Geräte, davon auf aktueller Version und veraltet (mit Prozent), Accounts mit veralteten Geräten, Geräte mit unbekannter Version, Geräte neuer als das Release (zum Beispiel Entwicklungs-Builds) und Geräte, die seit über 30 Tagen nicht mehr gesehen wurden. Darunter zeigt eine Verteilung je Plattform, welche Version wie oft läuft (grün aktuell, amber veraltet, gestrichelt unbekannt).
  - Reiter „Veraltet“: jeder Account mit mindestens einem veralteten Gerät, dazu die einzelnen Geräte als Chips (Typ, Version und bei gleicher Hauptversion, wie viele Versionen hinter dem Release, zum Beispiel „TV 2.6.031 −11“). Der Mauszeiger zeigt zuletzt gesehen und die Variante (sideload/play). Mit „Öffnen“ springt man in den Account. Es sind die ersten 100 Accounts, sortiert nach Zahl der veralteten Geräte.
  - Reiter „Ohne Geräte-Meldung“: Accounts, deren Geräte sich nie mit Live-Status gemeldet haben (zum Beispiel sehr alte App-Versionen). Ihre Version ist unbekannt; dazu steht der letzte Sync.
  - Lässt sich die aktuelle Version einer Plattform nicht abrufen, zählen deren Geräte als „unbekannt“ und die Karte nennt es. Zusätze wie „-debug“ ändern die Einstufung nicht. Mit 6 neuen Tests (Versionsvergleich, Einstufung je Plattform, Auswertung, Route); in der Demo-Vorschau geprüft, nicht gegen die echte Datenbank.

## [Web 1.0.100] - 2026-12-01

- Web-Player, Cloud-Sync: Der Web-Player schickt bei jedem Sync-Push jetzt seine Geräte-Id mit (dieselbe feste Id pro Browser, die schon für den Live-Gerätestatus genutzt wird, nur jetzt aus einem gemeinsamen Modul). Bisher stand jeder Web-Push im Admin-Panel und in `sync-stats.js` als „ohne Geräte-Id“, sodass sich Web-Pushes nicht von sehr alten Apps unterscheiden ließen. Ändert sich im Sync-Verhalten sonst nichts: Das Ereignis des Backends trägt die Id, der Web-Player ignoriert eigene Ereignisse noch nicht gesondert (ein eigener Push löst schon heute keinen Refresh aus, weil seine Revision danach bekannt ist). Typecheck und 144 Web-Tests grün; nicht im Browser geprüft.

## [Backend 1.0.081] - 2026-12-01

- Backend, Admin-Panel: In der Account-Ansicht gibt es jetzt oben rechts einen Knopf „Aktualisieren“ (mit drehendem Symbol, wie im Dashboard und in den Accounts). Er lädt den Account neu und behält den geöffneten Bereich bei, z. B. „Add-ons“ oder „Geräte“.
- Backend, Admin-Panel: Die Scrollbars passen jetzt zum dunklen Design (schmal, abgerundet, Amber-Ton) statt des hellen Browser-Standards, zum Beispiel unter dem Diagramm „Aktive Geräte pro Tag“ und in Tabellen. Ursache: In `admin.css` fehlte die Zeile `::-webkit-scrollbar {`, wodurch die vorhandenen Scrollbar-Regeln nie griffen. Für Firefox gelten die Standard-Eigenschaften `scrollbar-width` und `scrollbar-color`.
- Backend, Admin-Panel: Suche und Filter der Account-Liste bleiben nicht mehr hängen. Der Filter über die Karte „Geräte online“ und der Suchtext gelten nur für den einen Besuch der Liste: Wer einen Account öffnet und zurückgeht oder in einen anderen Bereich wechselt, sieht beim nächsten Mal wieder alle Accounts. Bisher wurde nur der Suchtext beim Öffnen geleert, der Filter „Geräte online“ blieb aktiv.

## [Backend 1.0.080] - 2026-12-01

- Backend, Admin-Panel: „Öffnen“ in der Karte „Sync-Gesundheit“ funktionierte nicht, wenn man es vom Dashboard aus anklickte: Der Account wurde geladen, aber das Dashboard blieb stehen. Beim Öffnen eines Accounts wird das Dashboard jetzt ausgeblendet und „Accounts“ in der Navigation markiert (das betrifft auch die „Öffnen“-Knöpfe in der Remote Config). Ein Fehler beim Laden erscheint als Hinweis.
- Backend, Admin-Panel: Die Spalte „Geräte“ in der Sync-Gesundheit zeigt die Geräte jetzt als kompakte Chips (Gerätetyp plus App-Version, z. B. „TV 2.6.041“, „Handy 2.6.038“, „Web 1.0.097“) statt als Textzeile; Pushes ohne Geräte-Id stehen als gestrichelter Chip dazu. Dafür liefert `GET /admin-api/sync-health` die Geräte als Objekte (`platform`, `deviceType`, `version`) statt als Text.

## [Backend 1.0.079] - 2026-12-01

- Backend, Admin-Panel: Neue Karte „Sync-Gesundheit · letzte 24 Stunden“ im Dashboard (Endpunkt `GET /admin-api/sync-health`, nur für Admins). Sie zeigt die Pushes der letzten 24 Stunden (davon ohne Änderung, Konflikte, Upload gesamt, Anteil der 10 häufigsten Accounts) und eine Tabelle der zehn Accounts mit den meisten Pushes: Einstufung, Pushes, Spitze pro Stunde, Upload und die App-Versionen der zuletzt genutzten Geräte, dazu ein Knopf zum Öffnen des Accounts. Damit entfällt das Starten von `sync-stats.js` per SSH für den Überblick. Die Einstufung („hoch“ ab 40, „sehr hoch“ ab 120 Pushes in der geschäftigsten Stunde) ist ein Richtwert, kein Beleg für einen Fehler. Ohne die Migrationen 015/016 zeigt die Karte einen Hinweis statt Daten. Tests: 217 Backend-Tests grün, in der Demo-Vorschau geprüft; nicht gegen die echte Datenbank.
- Backend, Admin-Panel: Die Karte „Geräteaktivität“ im Dashboard hat neben den Tagesbalken jetzt einen Donut „Genutzte Geräte“ (Android TV, Android Handy, Android Tablet, Web, Unbekannt) mit Anzahl und Anteil. Er folgt der Auswahl 7/30 Tage und zählt jedes Gerät im Zeitraum einmal. Die Zuordnung kommt aus der Geräteliste; Geräte, die dort entfernt wurden („Offline-Geräte entfernen“), erscheinen unter „Unbekannt“. Endpunkt `GET /admin-api/device-activity` liefert dafür zusätzlich `mix`.
- Backend, Messung: `scripts/sync-stats.js` zeigt statt „pro Std.“ (Pushes geteilt durch die Spanne zwischen erstem und letztem Push, bei Ausbrüchen irreführend) jetzt die „Spitze/Std.“, also die meisten Pushes in einer vollen Stunde. Neu ist außerdem ein Abschnitt „Kompression der Snapshots“: er komprimiert jeden gespeicherten Snapshot mit gzip und zeigt Größe und Anteil, damit sich messen lässt, ob komprimierte Uploads etwas bringen würden (nur Größen, keine Inhalte).

## [Web 1.0.099] - 2026-12-01

- Web-Player, Cloud-Sync: Ein Wiedergabe-Kreislauf ist behoben, der den Account `c13f4770` am 30.11. in 34 Minuten über 5000 Cloud-Pushes erzeugen ließ (etwa 2,5 pro Sekunde, alle ohne Geräte-Id, also vom Web-Player; der letzte Push kam 3 Sekunden nach dem letzten Web-Lebenszeichen). Der Tracking-Effekt des Players hing von `addons` ab, und der Store liefert bei jedem Cloud-Refresh eine neue Liste. Jeder Neustart des Effekts speicherte beim Aufräumen den Fortschritt noch einmal (die 60-Sekunden-Drosselung gilt für erzwungene Speicherungen nicht, und die zuletzt gespeicherte Position war pro Effekt-Lauf neu), das löste über das Ereignis des Backends den nächsten Refresh aus. Jetzt liest der Effekt `addons` und die Toast-Funktion über Refs und startet dadurch nicht mehr neu, die zuletzt gespeicherte Position überlebt einen Neustart, und eine erzwungene Speicherung unter 90 % Fortschritt findet höchstens alle 5 Sekunden statt (das Ende eines Titels wird weiterhin immer gespeichert). Die Ursache ist aus dem Code und den Messdaten abgeleitet, nicht in einem echten Player nachgestellt. Typecheck und 144 Web-Tests grün; nicht im Browser mit Wiedergabe geprüft.

## [Backend 1.0.078] - 2026-12-01

- Admin-Panel, Account „Wiedergabe“ > Gesehen: Unter den Zahlen pro Profil stehen jetzt die zuletzt gesehenen Filme und Serien (je bis zu 12, neueste zuerst) mit Poster, Titel, Erscheinungsdatum und dem Zeitpunkt, wann sie zuletzt als gesehen markiert wurden; bei Serien die zuletzt gesehene Folge und die Zahl gesehener Folgen. Die Daten kommen aus den Gesehen-Markierungen im Cloud-Snapshot und deren Änderungszeiten, genau wie die Startseiten-Reihen der App (neue Route `/admin-api/accounts/:id/recently-watched`). Die App speichert keine Titel, deshalb werden Titel und Poster bei TMDB nachgeschlagen und im Speicher zwischengespeichert. Dafür gibt es die neue optionale Umgebungsvariable `TMDB_API_KEY` (v3-Key oder v4-Token, in die `.env` des Servers eintragen, siehe `.env.example`); ohne sie zeigt die Liste die TMDB-IDs und das Panel weist darauf hin. Mit Tests für Auswertung, TMDB-Abruf und Route.

## [Web 1.0.098] - 2026-12-01

- Web-Player, Detailseite einer Serie: Angefangene Folgen zeigen jetzt einen Fortschrittsbalken am Vorschaubild und „Fortsetzen mm:ss“ in der Zeile darunter; ein Klick auf die Folge spielt ab der gespeicherten Position weiter (vorher begann jede Folge von vorn, nur der Einstieg über „Weiterschauen“ auf der Startseite setzte fort). „Folge abspielen“ im Kontextmenü startet weiterhin von vorn. Die Positionen kommen aus dem Cloud-Verlauf (eine Zeile je angefangener Folge). Typen und Tests laufen; im Browser nicht geprüft.
- Web-Player, Karten: Serien zeigen unter dem Titel keine Minutenangabe mehr (Beispiel „· 43 Min.“ bei „Bull“). Es war die typische Folgenlänge, und sie stand nur an Karten, deren Laufzeit schon geladen war, bei Filmen gab es sie nie.
- Web-Player, Weiterschauen: Ein gestarteter VOD-Stream erscheint jetzt schon nach 1 Sekunde Wiedergabe in „Weiterschauen“ (vorher 10 Sekunden). Der erste Speicherversuch bei Position 0 verbraucht außerdem nicht mehr das 60-Sekunden-Fenster, die erste echte Position wird sofort gespeichert.

## [2.6.042] - 2026-12-01

- Android, IPTV VOD: Filme und Serien vom IPTV-Anbieter melden sich beim Panel jetzt mit demselben User-Agent wie Live TV (`StreamNet/<Version> VLC/3.0.20 LibVLC/3.0.20`) statt mit dem Browser-String `Mozilla/5.0 … Chrome/120`. Ursache: VOD läuft über den allgemeinen Player, dessen Standard ein Browser-User-Agent ist (sinnvoll für Addon- und Debrid-Streams, die bleiben unverändert). Ein eigener User-Agent aus den Einstellungen hat weiterhin Vorrang. Kompiliert; nicht gegen ein echtes Panel geprüft.
- Android, Weiterschauen: Ein gestarteter VOD-Stream erscheint schon nach 1 Sekunde Wiedergabe in „Weiterschauen“ (Anzeigeschwelle vorher 10 Sekunden). Der Player speichert die erste Position erst ab Sekunde 1 und nicht mehr bei 0, damit dieser Versuch nicht das 60-Sekunden-Speicherfenster verbraucht. Unit-Tests laufen; nicht auf einem Gerät geprüft.

## [Backend 1.0.077] - 2026-11-30

- Admin-Panel, Account „Wiedergabe“ (vorher „Verlauf“): Der Block „Verlauf“ ist entfernt. Er zeigte die Tabelle `watch_history`, also den Fortschritts-Stand angefangener Titel (inklusive Resten mit 0 %), nicht fertig gesehene Titel: Beim Fertigsehen löscht die App den Eintrag dort. Das war irreführend und doppelte „Weiterschauen“. Stattdessen zeigt der neue Block „Gesehen“ pro Profil, wie viele Filme und Folgen als gesehen markiert sind. Mehr geht nicht, weil die App nur ID-Markierungen ohne Titel und Datum in den Cloud-Snapshot schreibt (die Tabelle `watch_state` bleibt im Cloud-Modus leer, der Schreibweg der App ist dort abgeschaltet). Die Admin-API `/admin-api/accounts/:id/watch-history` bleibt bestehen, wird vom Panel aber nicht mehr aufgerufen.

## [2.6.041] - 2026-11-29

- Android, Einstellungen (IPTV): „Sendernummern anzeigen“ steht jetzt direkt unter „Senderreihenfolge“ (TV) und ist auch auf Handy und Tablet vorhanden (dort fehlte die Zeile bisher). Kompiliert; nicht auf einem Gerät geprüft.

## [2.6.040] - 2026-11-29

- Android, Cloud-Sync (Live TV): Der Live-TV-Stand (zuletzt gesehener Sender und Verlauf der Sender) wird bei laufender Nutzung höchstens alle 5 Minuten hochgeladen, nach 5 Sekunden Ruhe; vorher bei jedem Senderwechsel nach 5 Sekunden Ruhe. Grund: Die Messung zeigt einen TV-Account mit 651 Cloud-Pushes in knapp 4 Stunden (etwa alle 21 Sekunden, ein einziges Gerät, App 2.6.031); der zuletzt gestempelte Teil des Snapshots war genau dieser Live-TV-Stand. Jeder Push lädt den ganzen Snapshot (im Median 208 KB) hoch und weckt alle anderen Geräte zu einem Download. Beim Verlassen von Live TV geht der Stand weiterhin sofort (nach 5 Sekunden) hoch. Folge: Ein anderes Gerät sieht den zuletzt gesehenen Sender bei laufender Nutzung bis zu 5 Minuten später. Der lokale Stand ist davon nicht betroffen und wird beim nächsten Push mitgeschickt. Unit-Test `IptvVodAvailabilityTest` grün; nicht auf einem Gerät geprüft.

## [Backend 1.0.076] - 2026-11-29

- Admin-Panel, Profil-Einstellungen: Neue Einstellung „Sendernummern anzeigen“ unter Live TV (passend zu Android 2.6.039).

## [2.6.039] - 2026-11-29

- Android Handy/Tablet, Live TV: Die Kategorie-Pillen haben jetzt das Langdruck-Menü wie im Netflix-Layout (an den Anfang, nach links, nach rechts, ausblenden). Ausgeblendete Kategorien erscheinen am Ende der Leiste mit durchgestrichenem Auge; ein Tipp darauf blendet sie wieder ein. Zuvor ließ sich auf Touch-Geräten keine Kategorie verschieben, ausblenden oder wieder einblenden. Kompiliert; nicht auf einem Gerät geprüft.

- Android TV, Live TV: Neue Einstellung „Sendernummern anzeigen“ (Einstellungen > TV, pro Profil, wird mit der Cloud synchronisiert und steht im Admin-Panel unter Live TV). Ist sie an, steht vor jedem Sender in der klassischen Liste und auf den Netflix-Karten die Sendernummer des Anbieters, sonst die Listenposition. Das Eintippen von Ziffern auf der Fernbedienung nutzt dann dieselbe Nummer. Standard ist aus.
- Android TV, Live TV: „Zuletzt gesehen“ bleibt jetzt zeitlich sortiert, auch wenn die Senderreihenfolge auf „Sendernummer“ oder „Alphabetisch“ steht (vorher wurde sie dort mitsortiert).
- Android TV, Live TV: Das Umschalten im Vollbild (hoch/runter) überspringt jetzt ausgeblendete Sender und folgt der eingestellten Senderreihenfolge sowie deinen verschobenen Sendern (vorher lief es in Anbieterreihenfolge über alle Sender). Kompiliert; nicht auf einem Gerät geprüft. Bei sehr großen Playlists (über 10.000 Sender) wird weiterhin nur der geladene Ausschnitt sortiert.

## [2.6.038] - 2026-11-28

- Android, Merkliste: „Meine Merkliste“ ist jetzt wie im Web aufgebaut: ein gemeinsames Grid aus Filmen und Serien statt zwei getrennter Reihen, mit Titelbereich (Überschrift und Anzahl der Titel; bei Mediatheken mit kleiner Zeile darüber), den Tabs oben und Filter-Pillen „Alle / Filme / Serien“ sowie Suche und Aktualisieren. Die Tastensteuerung entspricht der der Heimserver-/Trakt-Mediathek (Pfeiltasten durch das Grid, OK öffnet, langes OK entfernt den Titel). Der Titelbereich erscheint auch bei Heimserver-, Trakt- und Simkl-Mediatheken. Ist „Meine Merkliste“ die einzige Quelle, wird der gleichnamige Tab ausgeblendet (die Überschrift zeigt es schon) und die Navigation springt direkt zu den Filtern. Kompiliert; nicht auf einem Gerät geprüft.
- Android, Merkliste: Beim Aktualisieren dreht sich jetzt das Aktualisieren-Symbol in der Akzentfarbe und das Grid wird abgedunkelt mit Spinner, mindestens 0,7 Sekunden lang (vorher war bei vorhandenen Titeln nichts zu sehen). Gilt für Meine Merkliste, Trakt/Simkl und Heimserver.
- Android, Merkliste: Im Tab „Alle“ sind Filme und Serien jetzt nach Erscheinungsdatum sortiert (neueste zuerst, Titel ohne Datum zuletzt) statt erst alle Filme, dann alle Serien. Die Beschriftungen „Film“ und „TV-Serie“ unter den Karten (wenn kein Datum bekannt ist) erscheinen in der Akzentfarbe. Nach dem Öffnen eines Titels und dem Zurückgehen bleiben Tab, Filter, Suche und die Position im Grid erhalten (vorher sprang sie zurück). Kompiliert und die Sortierung per Test geprüft; nicht auf einem Gerät geprüft.
- Android, Such-/Texteingabe-Dialog: Die D-Pad-Steuerung funktioniert wieder (Runter zu den Buttons, Links/Rechts, Hoch zurück ins Feld; vorher holte sich das Eingabefeld den Fokus sofort zurück), und nach dem Schließen reagiert die Merkliste wieder auf die Fernbedienung. Ergibt eine Suche keinen Treffer, wird sie zurückgesetzt (inklusive Filter „Alle“), es erscheint kurz „Keine passenden Titel“ und die komplette Liste wird wieder angezeigt.
- Android, Such-/Texteingabe-Dialog: Der Dialog hat jetzt den Stil der übrigen App-Dialoge (gleiche Panel-Farben, Rundung, Rahmen in der Akzentfarbe, auch beim Aktionsmenü und beim Sortier-Dialog der Mediathek) und nutzt überall die Akzentfarbe statt festem Pink; Abbrechen/Bestätigen sind einheitlich gestaltet.

## [Web 1.0.097] - 2026-11-28

- Web-Player, Startseite: Die Senderlogos der TV-Reihen füllen ihre Fläche jetzt fest aus (absolut positioniert, eingepasst) statt von Prozent-Höhen abzuhängen; dadurch werden auch hohe Logos wie „Sky Atlantic“ vollständig angezeigt. In einer Testseite mit den echten Styles geprüft (hohes Quadrat-Logo bleibt komplett sichtbar und mittig); die Startseite selbst nicht.

## [Web 1.0.096] - 2026-11-28

- Web-Player, Startseite: Die Senderlogos der TV-Reihen werden jetzt vollständig und mittig in der Karte angezeigt; breite oder hohe Logos wurden unten abgeschnitten.

## [2.6.037] - 2026-11-28

- Android, Menüs bei langem Druck: Alle Aktionsmenüs (Startseite, Serien-Details mit Folgen und Staffeln, Merkliste, Live TV) nutzen jetzt denselben Dialog im neuen Stil, mit zentriertem Titel (und bei Folgen/Staffeln/Filmen der Zeile darunter). Vorher gab es je Bildschirm eine eigene Variante. In den Serien-Details öffnet sich das Menü auf dem TV jetzt schon nach etwa 0,5 Sekunden gehaltenem OK (vorher erst beim Loslassen nach 0,9 Sekunden), die Menütaste funktioniert weiter. Auf dem Handy sind die Menüs jetzt ebenfalls dieser Dialog statt des Bottom-Sheets.
- Android TV, Merkliste: Beim Öffnen liegt der Fokus jetzt je nach Inhalt richtig: Ist nichts gespeichert und gibt es keine weitere Quelle, bleibt er auf der Navigation oben. Ist etwas gespeichert, springt er auf das erste Element. Ist ein Heimserver (oder Trakt/Simkl) verbunden, liegt er auf den Tabs. Sobald du eine Taste drückst, ändert sich der Fokus nicht mehr von selbst. Kompiliert; nicht auf einem Gerät geprüft.

## [Web 1.0.095] - 2026-11-28

- Web-Player, Startseite: Die Senderlogos der TV-Reihen sitzen jetzt mittig in der Karte statt oben.

## [Web 1.0.094] - 2026-11-28

- Web-Player, Startseite: „TV-Favoriten“ und „Zuletzt gesehene Sender“ erscheinen jetzt auch im Web als Reihen auf der Startseite (vorher gab es sie nur in den Katalog-Einstellungen). Sie folgen dem Schalter und der Position aus den Katalog-Einstellungen, zeigen Logo, Sendernamen und die laufende Sendung (bis zu 30 Sender, ausgeblendete Sender fehlen) und spielen den Sender beim Klick ab. Ohne gespeicherte Sender oder Playlist bleibt die Reihe weg; die Senderliste wird dafür bei Bedarf im Hintergrund geladen.
- Web-Player, Home-Kataloge: Eine im Adminpanel neu angelegte zusätzliche Home-Reihe erscheint jetzt direkt nach der dort gewählten Reihe, wie in der Android-App. Vorher wurde sie bei Accounts mit gespeicherter Katalogliste ans Ende gehängt.

## [2.6.036] - 2026-11-28

- Android, Live TV (Netflix- und Klassisch-Layout): Kategorien und Sender lassen sich jetzt per langem Druck (Touch, OK lange halten oder Menütaste) verschieben und ausblenden. Im Netflix-Layout öffnen die Kategorie-Chips dafür ein Menü (ganz nach oben, hoch, runter, ausblenden; ausgeblendete Kategorien erscheinen am Ende der Leiste und lassen sich wieder einblenden), im Klassisch-Layout gab es das für Kategorien schon. Neu für Sender (beide Layouts, auch die Touch-Ansicht): Das Menü bei langem Druck bietet Favorit, Quelle wählen, ganz nach oben/hoch/runter innerhalb der Kategorie und „Sender ausblenden“. Ausgeblendete Sender verschwinden aus allen Kategorien und der Suche und stehen in der neuen Kategorie „Ausgeblendete Sender“ zum Einblenden bereit; die eigene Reihenfolge gilt in allen Kategorien außer „Zuletzt gesehen“ und Sender-weit (ein nach oben geschobener Sender steht überall weiter vorn). Im Netflix-Layout heißen die Einträge „Nach links/rechts“. Das Menü ist in beiden Layouts derselbe Dialog (Zurück schließt ihn). Beides wird pro Profil gespeichert und über die Cloud synchronisiert (zusammen mit den Kategorie-Einstellungen, der Stand mit dem neueren Zeitstempel gewinnt). Vorher schaltete langes Drücken auf einem Sender nur den Favoriten um oder öffnete die Quellenwahl; beides steckt jetzt im Menü.
- Android, Live TV: Die zuletzt gesehene Kategorie wird beim Start wieder hergestellt, auch mit eingeschalteten Spezialkategorien. Vorher fiel die App auf „Alle Sender“ zurück, wenn die gespeicherte Kategorie im ersten, noch unvollständigen Kategorie-Baum fehlte; jetzt wartet sie (höchstens 8 Sekunden) auf die vollständige Senderliste. Das gleiche gilt nach einem Layout-Wechsel in den Einstellungen. Ein Klick in den Menü-, Quellenwahl- und Chip-Elementen reicht jetzt (vorher musste man doppelt klicken, weil es zwei Fokusziele gab).
- Android, Einstellungen, Heimserver: „Verbindung testen“ und „Alle trennen“ sind auf dem TV ausgegraut, solange kein Server verbunden ist.
- Android, Einstellungen: Die fünf Live-TV-Optionen (Layout, Titel- und Beschreibungsgröße für Netflix und Klassisch) sind von „Oberfläche“ in den Bereich „TV“ umgezogen und stehen dort unter den Playlist-Optionen. Unit-Tests (`IptvChannelPreferencesTest`, `SettingsNavigationOrderTest`, `CloudSyncRepositoryAddonMergeTest`) grün; nicht auf einem Gerät geprüft.

## [Web 1.0.093] - 2026-11-28

- Web-Player, Live TV: Sender lassen sich per Rechtsklick, langem Druck (Touch) oder Menütaste ausblenden, mit Favorit umschalten und in allen Kategorien außer „Zuletzt angesehen“ nach oben/unten verschieben. Zusätzlich gibt es im Detailbereich eine Schaltfläche „Sender ausblenden“ und die Kategorie „Ausgeblendete Sender“ zum Einblenden. Die Einstellungen werden wie in der Android-App (ab 2.6.036) über die Cloud synchronisiert; beim Speichern aus dem Web wird dafür auch der Zeitstempel der Gruppen-Einstellungen gesetzt, damit die App die Änderung übernimmt. Typecheck und Web-Tests grün; nicht im Browser geprüft.

## [2.6.035] - 2026-11-28

- Android, Home-Kataloge: Zusätzliche Home-Reihen, die der Admin für alle anlegt, können jetzt auch eine Trakt-Liste sein (bisher nur MDBList). Die Reihe erscheint auf der Startseite wie eine selbst hinzugefügte Trakt-Liste und folgt der Position, dem Namen und dem Schalter aus der zentralen Konfiguration. Reihen ohne Angabe der Quelle bleiben MDBList; ein Eintrag mit unbekannter Quelle oder einem Link, der nicht zur Quelle passt, wird ignoriert. Benötigt Backend 1.0.075. Unit-Test `CatalogConfigRepositoryTest` grün; nicht auf einem Gerät geprüft.

## [Web 1.0.092] - 2026-11-28

- Web-Player, Home-Kataloge: Zusätzliche Home-Reihen aus der zentralen Konfiguration können jetzt auch eine Trakt-Liste sein (bisher nur MDBList). Reihen ohne Quelle bleiben MDBList, ungültige oder unbekannte Quellen werden ignoriert. Benötigt Backend 1.0.075. Typecheck und Web-Tests grün; nicht im Browser mit echten Daten geprüft.

## [Backend 1.0.075] - 2026-11-28

- Backend, Cloud-Sync: Ein Push, der den gespeicherten Snapshot inhaltlich nicht ändert (nach dem Zusammenführen ist er bis auf den Zeitstempel `updatedAt` identisch), schreibt keine neue Revision mehr und weckt die anderen Geräte nicht mehr auf. Die Antwort bleibt `accepted: true` (zusätzlich `unchanged: true`, mit der unveränderten Revision), Apps und Web brauchen dafür kein Update. Hintergrund: Die Messung zeigt Accounts mit 70 bis 170 Pushes pro Stunde, und jeder Push erzeugte bisher eine Revision plus ein Ereignis, auf das jedes andere Gerät den ganzen Snapshot (im Median 220 KB) herunterlud. Der gespeicherte `updatedAt` bleibt bei solchen Pushes auf dem alten Wert; die Android-App nutzt ihn nur intern für Zeitvergleiche. Nicht geprüft: auf echten Geräten.
- Backend, Admin-Panel: In Remote Config sind weniger, dafür eindeutige Aktionen übrig. Ausgeblendet (nur in der Oberfläche; das Backend und bestehende Audit-Einträge bleiben unverändert): „Katalog an alle Accounts verteilen“ (MDBList-Listen legst du besser oben unter „Zusätzliche Home-Kataloge für alle“ an, das gilt auch für Neuinstallationen und lässt sich zurücknehmen; ein verteilter Katalog ließ sich nicht mehr entfernen), „Katalog ein-/ausblenden“ und „Katalog ausblenden / entfernen“ (das macht der zentrale Schalter bei „Reihen der App“ und wirkt auch bei Neuinstallationen), „Alle Playlists entfernen“ und „Alle Add-ons entfernen“ (löschten auch die eigenen Playlists und Add-ons der Nutzer, obwohl der Tab das Gegenteil verspricht) sowie „Entfernen“ bei der StreamNet-TV-Playlist und beim OpenSubtitles-Default (beide legt die App selbst wieder an). Trakt-Listen und Add-on-Kataloge lassen sich damit nicht mehr zentral verteilen. Hinweistexte in den Tabs und in der Anleitung angepasst. Außerdem mehr Abstand zwischen Speichern-Button, Statusmeldung und dem Abschnitt „Bei bestehenden Accounts anpassen“. Geprüft in der Demo-Vorschau (Home-Kataloge, Playlists, Add-ons); nicht gegen die echte Datenbank.
- Backend, Admin-Panel: Zusätzliche Home-Kataloge für alle können jetzt aus einer MDBList- oder einer Trakt-Liste kommen. Im Formular gibt es dafür die Auswahl „Quelle“; für Trakt entfällt die Wahl „Filme/Serien“ (Trakt-Listen enthalten beides). Der Trakt-Link wird geprüft und vereinheitlicht (`https://trakt.tv/users/{name}/lists/{liste}` oder `https://trakt.tv/lists/{id}`); die gespeicherten Reihen haben ein neues Feld `source` (`mdblist` oder `trakt`, ohne Angabe wie bisher MDBList), ältere Apps und Web-Versionen ignorieren Trakt-Reihen. Das ersetzt die ausgeblendete Aktion „Katalog verteilen“ für Trakt-Listen und gilt, anders als diese, auch bei Neuinstallationen und lässt sich wieder entfernen. Add-on-Kataloge müssen nicht zentral verteilt werden: Die App legt für jedes installierte, aktive Add-on dessen Kataloge ohnehin selbst an. Tests: 206 Backend-Tests grün, in der Demo-Vorschau geprüft; nicht gegen die echte Datenbank.
- Backend, Messung: Migration 016 ergänzt `sync_push_log` um die Geräte-Id und das Ergebnis `unchanged`. `scripts/sync-stats.js` zeigt je Account zusätzlich leere Pushes und die Anzahl der Geräte, die gepusht haben. Vor dem Neustart `npm run migrate` ausführen; ohne Migration läuft der Sync normal weiter, nur die neuen Messwerte fehlen.

## [2.6.034] - 2026-11-27

- Android, Handy im Hochformat: Der TMDB-Hintergrund auf der Profilauswahl, dem Ladescreen und der Cloud-Verbindung zeigt jetzt das Poster (2:3) statt des 16:9-Hintergrunds. Vorher wurde das Querformat-Bild auf dem Hochformat-Display auf einen schmalen, stark vergrößerten Ausschnitt (z. B. ein Gesicht) beschnitten. Im Querformat und auf dem TV bleibt der bisherige Hintergrund. Außerdem ist die Profilauswahl auf dem Handy im Querformat kompakter (kleineres Logo, Kacheln und Abstände) und scrollt im Notfall, damit „Profile verwalten“ nicht mehr unten abgeschnitten wird. Kompiliert; nicht auf einem Gerät geprüft.

## [Web 1.0.091] - 2026-11-27

- Web-Player, Profilauswahl: Hinter den Profilen läuft jetzt wie in den Apps der TMDB-Hintergrund mit den aktuellen Film- und Serien-Trends (je fünf, abwechselnd, Wechsel alle 5 Sekunden mit Überblendung, gleiche Abdunkelung wie in der App). Bei „Bewegung reduzieren“ im System bleibt das erste Bild stehen; schlägt TMDB fehl, bleibt der bisherige Hintergrund.
- Web-Player, Profilauswahl auf Touch/Handy: Im Hochformat wird statt des beschnittenen 16:9-Bilds das Poster (2:3) als Hintergrund verwendet. Die Profil-Kacheln sind quadratisch (feste Seitenverhältnisse), gleichmäßig zentriert und etwas größer, lange Namen werden gekürzt, die Safe-Areas werden beachtet. Im Querformat auf dem Handy passt der ganze Screen ohne Scrollen. Geprüft im Browser bei 390×844, 844×390 und 1366×768 mit einem Test-Account ohne echte Cloud-Daten; nicht auf einem echten Handy oder mit fünf Profilen.

## [Backend 1.0.074] - 2026-11-27

- Backend, Sync-Ereignisse: Jedes Ereignis über `/account-sync-events` trägt jetzt `kind` (`snapshot` oder `watch_history`) und passende `changedAreas`. Vorher meldete selbst ein normaler Snapshot-Push „continue_watching“, und jede Fortschritts-Speicherung (`POST /watch-history`, alle 60 s während der Wiedergabe) ließ alle Geräte des Accounts den kompletten Snapshot (im Median 224 KB) herunterladen, obwohl er sich nicht geändert hatte. `POST` und `DELETE /watch-history` nehmen zusätzlich den Header `X-Source-Device-Id` an, damit das sendende Gerät sein eigenes Echo erkennt. Ältere Apps und Web-Versionen funktionieren unverändert weiter.
- Backend, neuer Endpunkt `GET /account-sync-revision` liefert nur die aktuelle Revision des Snapshots, ohne ihn zu übertragen. Nicht geprüft: auf echten Geräten.

## [2.6.033] - 2026-11-27

- Android, Cloud-Sync: Ein Fortschritt von einem anderen Gerät (Continue Watching) aktualisiert jetzt nur noch die Continue-Watching-Liste (kleine Abfrage), statt den ganzen Cloud-Snapshot herunterzuladen und anzuwenden. Dadurch erscheint er auf dem zweiten Gerät wenige Sekunden nach dem Speichern auf dem ersten (alle 60 s während der Wiedergabe, bei Pause und Ende sofort), und die 5-Minuten-Verzögerung aus 2.6.032 entfällt für diese Liste. Das eigene Gerät ignoriert sein Echo. Benötigt Backend 1.0.074; mit einem älteren Backend verhält sich die App wie bisher. Nicht geprüft: auf einem Gerät.

## [Web 1.0.090] - 2026-11-27

- Web-Player, Cloud-Sync: Der Abgleich alle 10 Sekunden fragt zuerst nur die Revision ab und lädt den Snapshot nur, wenn er sich geändert hat (vorher jedes Mal komplett, bei geöffnetem Tab über 1 MB pro Minute). Eigene Änderungen lösen kein erneutes Laden mehr aus. Benötigt Backend 1.0.074; bei einem älteren Backend bleibt das alte Verhalten. Nicht geprüft: im Browser.

## [Backend 1.0.073] - 2026-11-27

- Backend, Messung: `scripts/sync-stats.js` zeigt jetzt zusätzlich die zehn Accounts mit den meisten Cloud-Pushes der letzten 24 Stunden (Kurz-ID, Anzahl, Pushes pro Stunde, Konflikte, Upload und Zeitspanne), um Accounts mit ungewöhnlich vielen Schreibvorgängen zu finden. Nur Zahlen, keine E-Mails oder Inhalte. Nicht geprüft: Lauf gegen die echte Datenbank.

## [Backend 1.0.072] - 2026-11-27

- Backend, Cloud-Sync: Die alte Gesamtliste `catalogs` im Snapshot (rund 38 % aller gespeicherten Snapshot-Daten, Messung auf 134 Accounts) wird beim Speichern entfernt, sobald jedes Profil einen eigenen Eintrag in `catalogsByProfile` hat. Apps und Web-Player lesen sie nur als Rückfall für Profile ohne diesen Eintrag; Snapshots, die dieses Kriterium nicht erfüllen, behalten sie. Bestehende Snapshots werden beim nächsten Push des Accounts kleiner, jeder Download (Pull, Revisionsabgleich) wird um etwa ein Drittel kleiner. Nicht geprüft: auf echten Geräten.

## [2.6.032] - 2026-11-27

- Android, Cloud-Sync: Während der Wiedergabe wird der Fortschritt nicht mehr jede Minute als kompletter Cloud-Snapshot hochgeladen. Er wird lokal gespeichert und geht bei Pause, Ende oder spätestens alle 5 Minuten mit hoch. Vorher löste jede Fortschritts-Speicherung (alle 60 s, bei Pause und bei Sprüngen) einen Voll-Push samt Voll-Download aus und weckte alle anderen Geräte des Accounts zu einem Pull; einzelne Accounts kamen so auf über 50.000 Schreibvorgänge. Weiterschauen auf einem zweiten Gerät sieht den Stand dadurch bei laufender Wiedergabe bis zu 5 Minuten später (bei Pause und Ende sofort). Nicht geprüft: auf einem Gerät.

## [Backend 1.0.071] - 2026-11-27

- Backend, Messung für den Sync-Umbau: Neue Tabelle `sync_push_log` (Migration 015) zählt jeden Cloud-Push mit Größe und Ergebnis (angenommen oder Revisionskonflikt 409), ohne den Sync zu verzögern oder zu stören; Einträge älter als 14 Tage werden automatisch entfernt. Das neue Skript `backend-cloud/scripts/sync-stats.js` gibt Snapshot-Größen (Median, p90, p99, Maximum), die größten Abschnitte im Snapshot, die Größe der Zeilen-Tabellen und die Konfliktquote der letzten 7 Tage aus, nur Zahlen ohne Inhalte. Start auf dem Server: `docker compose exec streamnet-backend node scripts/sync-stats.js`. Vorher `npm run migrate` ausführen. Nicht geprüft: Lauf gegen die echte Datenbank.

## [2.6.031] - 2026-11-26

- Android, Update: Die In-App-Aktualisierung schlug seit 2.6.029 mit „Abstract classes can't be instantiated! … com.arflix.tv.updater.h“ fehl. R8 hatte die GitHub-Release-Klassen des Update-Checks mit anderen Klassen zusammengelegt bzw. entfernt, sodass Gson die Antwort nicht mehr lesen konnte. Die beiden Klassen sind jetzt per Keep-Regel geschützt; im R8-Mapping von `sideloadStaging` bleiben sie mit unverändertem Namen erhalten. Betroffen sind 2.6.029 und 2.6.030: Diese Versionen können sich nicht selbst aktualisieren und müssen 2.6.031 einmal manuell installieren. Nicht geprüft: Update auf einem Gerät.

## [Backend 1.0.070] - 2026-11-26

- Backend, Admin-Panel: Neuer Tab „App-Einstellungen“ in Remote Config mit denselben Einstellungen wie im Account-Tab „Einstellungen“. Gesetzte Werte lassen sich als Default für neue Accounts speichern (der erste Cloud-Abgleich eines neuen Accounts übernimmt sie; was das Gerät selbst geändert hat, bleibt) und per Vorschau und Bestätigung bei allen bestehenden Accounts und Profilen setzen (Audit-Eintrag pro Account). Dafür sind keine App-Updates nötig; die Geräte übernehmen die Werte über die Feld-Zeitstempel beim nächsten Abgleich. Nicht geprüft: auf einem Gerät mit einem neu angelegten Account.
- Backend, Admin-Panel: Die Einstellungen (pro Account und in Remote Config) enthalten jetzt auch die Live-TV-Playlist-Einstellungen: Senderreihenfolge, „Nur IPTV-Provider-Quellen“, „IPTV-VOD-Streams“ und Spezialkategorien. Wie in der App lassen sich die beiden IPTV-Schalter nur bei Profilen mit aktivem Streaming-Add-on ausschalten; ohne Add-on sind sie im Account gesperrt und werden bei globalen Änderungen und Defaults für neue Accounts übersprungen. Außerdem mehr Abstand unter den Buttons im Tab „App-Einstellungen“.

## [Backend 1.0.069] - 2026-11-26

- Backend, Admin-Panel: Auswahlfelder sind jetzt klickbare Karten statt Dropdowns: Profil, Aktion und Add-on/Playlist beim Entfernen im Account sowie die Aktion und der Bereich (Franchises, Streamingdienste, Jahrzehnte, Genres) in Remote Config. Das Account-Formular ist in „Profil auswählen“ und „Aktion auswählen“ getrennt, die Schritte werden fortlaufend nummeriert. Die Karten der Playlists und Add-ons haben gleiche Größe, die Buttons stehen unten.
- Backend, Admin-Panel: Das Panel bleibt nach einem Reload auf derselben Seite (Bereich, geöffneter Account, Tab, Remote-Config-Tab). Badges sind farbig (Aktiv grün, Deaktiviert rot, Profil blau, Version violett, Default gold, Geändert orange); „Standard“ heißt in Remote Config jetzt „Default“, geänderte Collections sind in der Liste hervorgehoben. Die Revision steht oben rechts in der Snapshot-Kachel, die Kennzahlen in der Remote-Config-Übersicht sind gleichmäßig ausgerichtet, und die Abstände zwischen Hinweis-Box, Tabs und Textfeldern sind größer.

## [2.6.030] - 2026-11-26

- Android, Collections: Jahrzehnte und alle übrigen Collections laden ihre Titel jetzt wie Streamingdienste und Genres beim Scrollen nach, statt bei 96 (MDBList), 120 (Add-on) bzw. 72 Titeln pro Quelle aufzuhören. Franchises müssen ihre Liste vor dem Sortieren nach Erscheinungsdatum komplett auflösen; dort ist das Limit für eine öffentliche MDBList von 96 auf 500 Titel gestiegen. Das Limit von 30 für „Einzelne Filme / Serien“, die Add-on-Quellen der Franchises (120) und TMDB-Collections (72) bleiben unverändert. `CollectionOrderingTest` grün. Nicht geprüft: auf einem Gerät.

## [Backend 1.0.068] - 2026-11-26

- CI, Aufräum-Workflow: „Cleanup Old Releases“ nutzt kein `Nats-ji/delete-old-releases` mehr. Die Action konnte Tags mit führenden Nullen (`2.6.029`) nicht als Version lesen, behielt nur wenige alte Tags und hätte bei abgeschaltetem Dry-Run die neuesten Releases gelöscht. Ein eigenes Skript vergleicht die Versionen jetzt numerisch, behält die neuesten `keep-count` Releases, ignoriert Drafts, Prereleases (ohne Haken) und Tags, die nicht `x.y.z` sind, und bricht ab, falls das neueste Release gelöscht würde. Die Inputs für „ältere Minor-Versionen behalten“ sind entfernt. Mit den 196 Tags des letzten Laufs geprüft: Neueste `2.6.029`, behalten werden die fünf neuesten. Nicht geprüft: Lauf in GitHub Actions.
- Backend, Admin-Panel: Die Konfigurationsformulare in Remote Config (Playlists, Add-ons, Home-Kataloge) und in den einzelnen Accounts sind übersichtlicher aufgebaut. Zusammengehörige Felder stehen nebeneinander (Playlist-Typ und Name, Xtream-Benutzername und -Passwort). Der Hinweis zu „Weitere Playlists/Add-ons“ und sein Button teilen sich eine Zeile. Die Spalte „Prüfen & bestätigen“ bleibt beim Scrollen sichtbar, die Abschnitte sind durch Trennlinien klarer gegliedert und die Hinweistexte kompakter.
- Backend, Admin-Panel mobil und auf Tablets: Die Zwei-Spalten-Ansichten (Collections, Home-Kataloge, Account-Editor) stapeln sich jetzt ab 1100 px statt ab 800 px, weil die Seitenleiste Platz braucht; dadurch laufen Felder und Buttons nicht mehr über den Bildschirmrand. Außerdem behoben: Einstellungs-Tab eines Accounts (Zeilen mit Auswahl und Schalter), abgeschnittene Kennzahlen-Kacheln, lange Konto-IDs und das Cover-Vorschaubild bei schmalen Bildschirmen; Schalter-Gruppen und Kennzahlen stapeln auf dem Handy.

## [2.6.029] - 2026-11-25

- Android, Performance: Im Release-Build werden `Log.v/d/i` und `AppLogger.v/d/i` samt String-Aufbau von R8 entfernt (Warnungen und Fehler bleiben). Die Compose-Stability-Config markiert die Live-TV-Kategoriebaum-Klassen und `Bitmap` als stabil; dadurch sind `SettingsUiState` (Einstellungen) und `LiveCategoryTree`/`EnrichedChannels` (Live-TV-Seitenleiste) überspringbar. Der redundante Blur-Effekt im Player-Ladebildschirm ist entfernt (der Radial-Gradient glüht bereits weich).
- Entwicklung: Compose-Compiler-Reports per `-PcomposeReports` (nach `app/build/compose-reports`). Neues Modul `benchmark` mit Macrobenchmarks für Kaltstart, D-pad-Frame-Timing auf Home und Details sowie Baseline-Profil-Erzeugung (siehe `benchmark/README.md`). Nicht geprüft: Läufe auf einem Gerät.

## [2.6.028] - 2026-11-25

- Android, D-pad-Scrolling: Die Scroll-Animation für Home, Details, Watchlist und Live-TV ist von einem pro Tastendruck neu startenden Tween auf eine gedämpfte Spring umgestellt, die die Geschwindigkeit zwischen Tastendrücken übernimmt (kein Stop-and-go mehr beim Halten der Taste; die übernommene Geschwindigkeit ist begrenzt, damit nichts über das Ziel hinausschwingt). Die horizontale Repeat-Drosselung auf Home und Details ist von 80 auf 60 ms gesenkt.
- Android, Details und Serien: Beim Runterscrollen zu noch nicht gemessenen Reihen wird die Strecke jetzt geschätzt, animiert und der Rest nachgezogen, statt hart zu springen. Die Staffel-Reihe nutzt dieselbe Animation. Halten von Hoch/Runter bewegt den Fokus jetzt gedrosselt (230 ms) durch die Reihen, statt nach einer Reihe zu stoppen; beim Halten springt der Fokus nicht in die oder aus der Top-Bar.
- Android, Baseline-Profil: Wildcard-Regeln für Home, Details, Watchlist, Suche, Collections, Komponenten, Navigation, Skin, Theme, Motion und Startup ergänzt. Das Profil wurde nicht neu auf einem Gerät gemessen. Android-UI-Tests grün, Debug- und ART-Profil-Build laufen durch. Nicht geprüft: Gefühl und Bildrate auf einem Gerät.

## [2.6.027] - 2026-11-25

- Android: Das Plugin-System (CloudStream-Erweiterungen und Scraper, nur in der Sideload-Variante vorhanden) ist komplett entfernt. Der Dump zeigte: kein einziger Account hatte Plugin-Repositories oder Scraper eingetragen. Entfernt wurden der Einstellungs-Eintrag „Plugins“ (TV und Touch), die Plugin-Laufzeit samt Stubs für Sideload und Play, der Plugin-Speicher, die Plugin-Quellen in der Quellenauswahl („Plugins: …“-Ladehinweis) und der Cloud-Sync der Felder `pluginRepositories`, `pluginScrapers`, `pluginsEnabled`. Entfernt sind auch die nur dafür genutzten Bibliotheken (QuickJS, CloudStream-Library, Jackson, NiceHttp, Conscrypt, Rhino, re2j, crypto-js), das Build-Flag `FEATURE_PLUGINS_ENABLED`, die zugehörigen R8-Regeln und 44 Texte. Das Sideload-APK wird dadurch kleiner. Ältere App-Versionen schreiben die drei Felder weiter in den Snapshot; die neue Version ignoriert sie, sie bleiben dort aber liegen. Die Quellensuche über Stremio-Add-ons, Home-Server und IPTV-VOD ist unverändert. Android-Tests: 961 grün; minifizierte Builds (Sideload und Play) bauen durch. Nicht geprüft: auf einem Gerät.

- Android, Touch-Einstellungen: Das Hauptmenü hat jetzt dieselbe Gruppen- und Reihenfolge wie die TV-Seitenleiste: Profil (Darstellung, Cloud-Konto, Tracking-Integrationen, Discord), Wiedergabe (Wiedergabe & Steuerung, Sprachen, Audio & Untertitel), Quellen (TV, Add-ons, Kataloge, Home-Server) und System (Einstellungs-Sperre, PIN, App-Version, Datenschutz). Inhalte der Unterseiten sind unverändert; die Sprachen-Schnellauswahl bleibt direkt im Menü. Nicht geprüft: Aussehen auf einem Gerät.

## [2.6.026] - 2026-11-25

- CI, Android: Version 2.6.025 enthält keine Code-Änderung gegenüber 2.6.024; sie wurde nur gesetzt, um den an Maven-Central-Limits (HTTP 429) gescheiterten Build von 2.6.024 neu zu starten.

- Android, IPTV-only-Modus: In den Serien-Details werden nur noch die Episoden angezeigt, die der IPTV-Anbieter tatsächlich hat. Beim Öffnen einer Serie wird sie gegen den Anbieter-Katalog geprüft (zuerst mit den zwischengespeicherten Daten, dann mit dem Netz) und die Episodenliste der Staffel auf das gekürzt, was der Anbieter anbietet. Die Prüfung nutzt dieselbe Zuordnungsregel wie die Wiedergabe (`matchEpisodes`), eine angezeigte Episode ist also eine, die der Resolver auch abspielen kann. Der Fokus-Start (nächste ungesehene Episode) wird auf die gekürzte Liste umgerechnet. Staffeln, von denen der Anbieter nichts hat, bleiben auswählbar, sind aber abgedunkelt und zeigen weiter die vollständige TMDB-Liste (eine leere Liste würde sonst auch die Staffelauswahl ausblenden).
  - Sicherheitsregeln: Gefiltert wird nur im IPTV-only-Modus (bei einem anderen aktiven VOD-Add-on könnte eine Episode von dort kommen), nur bei sicherer Serien-Zuordnung (TMDB-ID, IMDb-ID oder kanonischer Titel mit Konfidenz ≥ 0,90) und nur, wenn eine Episodenliste gelesen werden konnte. In allen anderen Fällen, auch bei Fehlern, bleibt die Liste unverändert. Bei mehreren Anbieter-Einträgen derselben Serie (Staffeln auf mehrere Einträge verteilt) gilt die Vereinigung. Anime mit umgeordneten Staffeln werden nicht gefiltert.
  - Bewusst nicht geändert: „Als gesehen markieren“ und die Staffelfortschritte (Trakt) arbeiten weiter mit der vollen TMDB-Liste; Autoplay der nächsten Episode im Player und Weiterschauen prüfen den Anbieter weiterhin erst beim Abspielen. Hat der Anbieter einzelne Episoden nur als Film-VOD (Fallback), werden diese in der Liste ebenfalls ausgeblendet, wenn die Serie selbst im Serien-Katalog gefunden wird. Neue Unit-Tests (962 Android-Tests grün). Nicht geprüft: auf einem Gerät oder mit einem echten Anbieter.

- CI, Android-Build: Der Release-Build wird bis zu dreimal versucht (Pause 45 s, 90 s). Der Build von 2.6.024 scheiterte nicht am Code, sondern weil Maven Central dem Runner mit HTTP 429 („Too Many Requests“) Abhängigkeiten verweigerte (kotlinx-coroutines-slf4j, tmdb-java, json u. a.). Die bisherige Wiederholung deckte nur die Plugin-Auflösung ab. Ein neuer Versuch lädt nur noch nach, was fehlt.

## [Backend 1.0.067] - 2026-11-24

- CI, Backend: Fix für den fehlgeschlagenen Build von 1.0.066. Der Test „dashboard online shortcut…“ führt den Klick-Handler des Online-Filters isoliert aus; seit der Änderung der Account-Suche ruft der Handler `clearAccountSearch()` auf, das im Test fehlte (`clearAccountSearch is not defined`). Der Test stellt es jetzt bereit und prüft zusätzlich, dass die Suche geleert wird. Außerdem erkennt er das Handler-Muster auch bei Windows-Zeilenenden; unter Windows schlug er bisher aus diesem Grund immer fehl, was den echten Fehler verdeckte. Backend-Tests: 193 von 193. Die Anwendung selbst ist unverändert.

## [Backend 1.0.066] - 2026-11-24

- Adminpanel, Verlauf: „Weiterschauen“ zeigt jetzt wie der Verlauf ein Badge „Film“ oder „Serie“. In beiden Karten sind diese Badges in der Akzentfarbe.

- Adminpanel, Accounts: Wer in der Account-Suche einen Treffer anklickt, hat danach keinen Suchtext mehr im Feld. Vorher blieb er stehen und ließ bei anderen Filtern (z. B. „Geräte online“ vom Dashboard) keine Treffer übrig. Der Online-Filter leert die Suche ebenfalls. Im Demo-Server geprüft.

## [Backend 1.0.065] - 2026-11-24

- Adminpanel, Danger Zone (Erweitert): Die beiden Geräte-Aktionen sind verständlicher. „Offline-Verlauf zurücksetzen“ heißt jetzt „Offline-Geräte entfernen“ (es ging nie um den Wiedergabeverlauf, sondern um Geräte, die seit mehr als 90 Sekunden nicht online waren). „Geräte & Sessions bereinigen“ heißt „Ereignisse & Logins bereinigen“. Jede Aktion hat eine eigene Überschrift mit Erklärung, was gelöscht wird und was bleibt, einen Hinweis auf das Risiko bei zwei Geräten mit gleicher Browser-Kennung und IP und ausführlichere Bestätigungsdialoge. Das Verhalten der Aktionen ist unverändert. Im Demo-Server geprüft.

- Adminpanel, Accounts: Der Filter „Geräte online“ (vom Dashboard) wird zurückgesetzt, sobald man in der Account-Suche tippt. Vorher blieb er aktiv und versteckte Treffer, die nicht online waren; der Hinweis „Nur online …“ ließ sich nur über „Filter entfernen“ löschen. Im Demo-Server geprüft.

- Adminpanel, Verlauf: „Weiterschauen“ und „Verlauf“ sind jetzt zwei getrennte Karten mit je einer Kurzerklärung (Quelle, Aufgabe), Eintragszähler und eigener Paginierung (12 pro Seite; vorher war „Weiterschauen“ auf die 40 neuesten begrenzt). Einträge gelöschter Profile tragen den Hinweis „Gelöschtes Profil“ statt einer rohen ID, dazu ein Hinweis mit Verweis auf die Danger Zone. Poster: Die Erkennung akzeptiert Pfade und volle TMDB-Adressen; im echten Dump waren 549 von 627 Postern des Verlaufs volle Adressen. Im Demo-Server geprüft.

- Adminpanel, Danger Zone: Neuer Abschnitt „Verwaiste Profildaten“ (nur sichtbar, wenn es welche gibt) mit Button „Verwaiste Daten entfernen“ und Bestätigung. Er entfernt aus dem Snapshot die Reste gelöschter Profile (Weiterschauen, „dismissed“-Liste, Gesehen-Listen, Trakt/MDBList, Kataloge, Zeitstempel usw.). Bestehende Profile und vorhandene Lösch-Vermerke bleiben unverändert. Neue Operation `cleanup_orphan_profiles` (Protokoll: „Verwaiste Profildaten entfernt“); die Kontoübersicht liefert `orphanProfiles`.

- Backend, Profil löschen: Der Admin-Befehl entfernte bisher nur 8 von über 20 profilbezogenen Bereichen und schrieb keinen Lösch-Vermerk. Dadurch blieben Weiterschauen, „dismissed“-Liste, Gesehen-Listen, Trakt/MDBList, versteckte Kataloge, Host-Overrides, Avatar-Bild und alle Zeitstempel des Profils im Snapshot, und ein Gerät mit dem Profil hätte es zurückbringen können. Jetzt werden alle Bereiche entfernt, der Vermerk `profileDeletedAtById` gesetzt (wie in der App) und ein aktives gelöschtes Profil durch das erste verbleibende ersetzt. Gegen den echten Dump geprüft: 20 von 134 Accounts hatten Reste (31 Profile, 27 ohne Lösch-Vermerk), die Bereinigung ändert dort keine bestehenden Profile und spart zusammen rund 1 MB. Nicht bereinigt wird die Tabelle `watch_history`: 6 von 627 Einträgen gehören zu gelöschten Profilen. Neue Tests.

## [2.6.024] - 2026-11-24

- Android, Profil löschen: Reste gelöschter Profile werden jetzt aus dem Cloud-Snapshot entfernt. Bisher blieben Weiterschauen, „dismissed“-Liste, Gesehen-Listen, Trakt-/MDBList-Zuordnung, Kataloge, Playlists und Zeitstempel eines gelöschten Profils für immer im Snapshot, weil der Abgleich die Profil-IDs aus Server- und Gerätestand vereinigt. Neu räumt `pruneDeletedProfileState` als letzter Schritt des Push-Abgleichs und beim Löschen auf, aber nur für ein Profil, das einen Lösch-Vermerk hat **und** nicht mehr in der Profilliste steht. Ein Profil, das nur in einer veralteten Liste fehlt, bleibt unberührt; die Vermerke selbst bleiben bestehen. Die „dismissed“-Liste (entfernte Weiterschauen-Titel) wird bewusst nicht nach Alter gekürzt, weil entfernte Titel sonst wieder auftauchen könnten. Neue Unit-Tests (956 Android-Tests grün). Nicht geprüft: auf einem Gerät.

## [Backend 1.0.064] - 2026-11-24

- Adminpanel, Einstellungen: Die Auswahlfelder sind jetzt die eigenen Dropdowns der Oberfläche statt der nativen Browser-Liste (Akzentfarbe, abgerundete Liste, gewählter Eintrag hervorgehoben, Bedienung mit Tastatur). Der doppelte Rahmen bei aktivem Feld ist weg: Es bleibt nur der Akzent-Rahmen, der zusätzliche Leuchtring entfällt bei allen Dropdowns im Adminpanel. Schrift und Höhe sind an die Zeilen angepasst, lange Einträge werden gekürzt statt umgebrochen.

- Adminpanel, Verlauf: Poster fehlten bei fast allen Einträgen. Android speichert `posterPath` als volle TMDB-Adresse (`https://image.tmdb.org/t/p/w780/…`), das Panel akzeptierte nur reine Pfade (`/abc.jpg`). Beide Formen werden jetzt erkannt und als kleines Poster geladen; nur Adressen von `image.tmdb.org` sind erlaubt. Ohne Poster oder bei Ladefehler erscheint ein dezenter leerer Rahmen statt einer Lücke. Im Demo-Server geprüft (Adresse und Pfad ergeben die richtige URL); nicht geprüft: echte Poster von TMDB im Browser, da der Test-Browser externe Bilder blockiert.

## [Web 1.0.089] - 2026-11-24

- Web, Live-TV-Audioumwandlung (`/api/transcode/audio`): Der Wechsel auf die AAC-Umwandlung (wenn der Browser keinen Ton decodiert) startet schneller. ffmpeg analysierte den Live-Eingang bisher 5 s lang; bei Echtzeit-Eingang entspricht das der Wartezeit bis zum ersten Byte. Mit 2 s Analyse und 2 MB Probe-Größe: im Test mit einem Echtzeit-Teststream (H.264 1080p, AAC-LC 48 kHz) 5,2 s auf 1,8 s bis zum ersten Byte, A/V-Versatz unverändert (−0,04 s). Getestet wurde auch eine aggressivere Variante mit `nobuffer`/`muxdelay 0`; sie ergab einen A/V-Versatz von 1,4 bis 2 s und wurde deshalb verworfen. Nur der Pfad für Nicht-HLS-Eingänge (Live-TS über Pipe) ist geändert; der HLS-Pfad nicht. Nicht geprüft: mit echten Provider-Streams und im Browser.

- Web, Proxy (Live TV, Untertitel): Das Anfrage-Limit des Proxys galt bisher für alle Nutzer zusammen. Die Route las nur den Netlify-Header `x-nf-client-connection-ip`; hinter Cloudflare/Traefik fehlt er, daher teilten sich alle Besucher einen Topf von 180 Anfragen pro Minute. Ein Livestream braucht je Segment und Playlist-Aktualisierung schon einen Teil davon, dazu kommen Senderlogos, EPG und Untertitel – bei mehreren Zuschauern drohten Fehler 429 („Proxy request limit reached“) und damit Buffern oder Senderwechsel durch die Fehlerbehandlung. Jetzt zählt das Limit pro Client (`cf-connecting-ip`, dann `x-nf-client-connection-ip`, `x-real-ip`, erster `x-forwarded-for`-Eintrag); signierte Relay-Segmente und -Playlists haben einen eigenen Topf von 900 pro Minute und Client. Neue Tests; Web-Tests 139 von 139, `tsc` ohne Fehler. Nicht geprüft: auf dem Server mit echten Streams. Ob dies dein Buffern erklärt, ist offen: Im Log von dir steht kein Fehler 429.

## [Backend 1.0.063] - 2026-11-24

- Adminpanel, Einstellungen: Die Karten einer Zeile sind jetzt gleich hoch (vorher passte sich jede Karte ihrem Inhalt an). Die Einträge stehen weiter oben in der Karte. Im Demo-Server geprüft.

- Adminpanel: „Standard“ als Zustandsanzeige heißt jetzt „Default“ und steht in einem Badge (Akzentfarbe, abgerundet). Betrifft die App-Einstellungen eines Accounts (der Hinweis steht jetzt neben dem Namen und bricht nicht mehr unter den Text um), die Franchise-/Collection-Liste in der Remote Config und die Statuszeile unter den MDBList-Listen („Default · 100 Filme …“). Beschriftungen wie „Standard der App“ und „Auf Standard zurücksetzen“ bleiben unverändert. Im Demo-Server geprüft.

## [Backend 1.0.062] - 2026-11-24

- Adminpanel, Einzel-Account: Neuer Tab „Verlauf“ (zwischen Add-ons und Einstellungen) mit „Weiterschauen“ und dem Wiedergabeverlauf des Accounts. Pro Karte: Poster, Titel, Staffel/Folge, Fortschrittsbalken in Prozent, Position von Dauer, Zeitpunkt der letzten Wiedergabe; beim Verlauf zusätzlich Serie/Film. Bei mehreren Profilen lässt sich nach Profil filtern („Alle Profile“ zeigt den Profilnamen an der Karte). „Weiterschauen“ stammt aus dem Cloud-Snapshot (höchstens die 40 neuesten), der Verlauf kommt aus der Datenbank, neueste zuerst, 25 pro Seite mit Seitenwechsel. Der Tab funktioniert auch ohne Snapshot (dann ohne „Weiterschauen“).

- Backend: Neue Route `GET /admin-api/accounts/:accountId/watch-history` (Admin-Token nötig; `limit` bis 100, `offset`, optional `profile_id`) liefert nur Anzeigefelder (Titel, Staffel/Folge, Fortschritt, Position, Dauer, Poster, Zeitpunkt), keine Stream-Schlüssel und keine Rohdaten. Neue Tests. Im Demo-Server geprüft (Profilfilter, Seitenwechsel). Nicht geprüft: gegen die echte Datenbank.

- Adminpanel, Einzel-Account: Die Tabs stehen jetzt in der Reihenfolge Übersicht, Geräte, Playlists, Add-ons, Verlauf, Einstellungen, Snapshot, Protokoll, Danger Zone. „Rohdaten“ heißt wieder „Snapshot“, „Aktionen“ heißt „Danger Zone“ (auch die Überschrift im Tab).

- Adminpanel, Einstellungen: Mehr Einstellungen aus der Ferne. Neu für den ganzen Account (gelten für alle Profile und Geräte): Profilauswahl überspringen, Dolby-Vision-Kompatibilität und DNS-Anbieter (System, Cloudflare, Google, AdGuard). Neu pro Profil: reines Schwarz (OLED), Akzent-Verlauf im Hintergrund, Untertitel vorladen, Hinweise für Hörgeschädigte entfernen, KI-Untertitel (aktiv, automatisch wählen, besten Treffer suchen, Modell), Inhalts- und App-Sprache (Deutsch/Englisch), Streaming-Region (Automatisch oder eines der 22 Länder der App) und Standard-Tonspur (die Sprachliste der App). Die Seite ist in „Für den ganzen Account“ und „Pro Profil“ (mit Profilauswahl) gegliedert. Bewusst nicht enthalten: Zugangsdaten und Schlüssel (z. B. der KI-Untertitel-Schlüssel), Server-Adressen, Standard-Untertitelsprache (eigene Abgleichlogik der App) und der Benutzer-Agent.

- Backend: Neue Operation `set_account_setting` schreibt account-weite Einstellungen oben im Snapshot und setzt den Zeitstempel `g:<Feld>`, über den die Geräte sie übernehmen; Werte werden gegen den Katalog geprüft (Protokoll: „Account-Einstellung geändert“). Neue Tests. Im Demo-Server geprüft. Nicht geprüft: Übernahme auf einem echten Gerät.

- Adminpanel, Einstellungen: OLED, Akzent-Verlauf, Untertitel vorladen, Hinweise für Hörgeschädigte und die neue Gruppe „KI-Untertitel“ stehen jetzt unter „Pro Profil“; „Für den ganzen Account“ enthält nur noch Profilauswahl überspringen, Dolby-Vision-Kompatibilität und DNS-Anbieter. Geräte mit einer App vor dieser Version kennen die Profilwerte noch nicht und ignorieren sie.

- Backend: `backend-cloud/.env.example` mit Platzhalter-Domains (`mydomain.com`) aktualisiert.

## [Web 1.0.088] - 2026-11-24

- Web: OLED-Hintergrund, Hinweise für Hörgeschädigte und die KI-Untertitel-Schalter (aktiv, automatisch wählen) werden pro Profil gelesen und geschrieben (wie Android); der Wert oben im Snapshot gilt nur noch als Ersatz für Profile ohne eigenen Wert. Das Web schreibt das KI-Modell nicht mehr in den Snapshot, weil dessen Auswahl („Aus/Groq/Gemini“) nicht zu den Modellnamen der App passt. Neuer Test; Web-Tests 137 von 137, `tsc` ohne Fehler.

## [2.6.023] - 2026-11-24

- Android: Diese Einstellungen gelten jetzt pro Profil statt pro Gerät: reines Schwarz (OLED), Akzent-Verlauf im Hintergrund, Untertitel vorladen, Hinweise für Hörgeschädigte entfernen und die KI-Untertitel-Optionen (aktiv, automatisch wählen, besten Treffer suchen, Modell). Ein Profil kann also OLED an haben, ein anderes im selben Account aus. Bisherige Werte bleiben erhalten: Solange ein Profil keinen eigenen Wert gespeichert hat, gilt der bisherige geräteweite Wert; erst eine Änderung speichert ihn für dieses Profil. Der Cloud-Abgleich überträgt die Werte pro Profil (`profileSettingsById`) mit Zeitstempel pro Feld; die Felder oben im Snapshot spiegeln das aktive Profil nur noch für ältere App-Versionen und werden von der neuen App nur als Ersatz gelesen, wenn das Profil in der Cloud noch keinen eigenen Wert hat. Bewusst weiter account- bzw. geräteweit: Profilauswahl überspringen, DNS-Anbieter, Benutzer-Agent, Dolby-Vision-Kompatibilität und der KI-API-Schlüssel. Add-ons (Installation pro Account, Ein/Aus pro Profil) und Plugins (gemeinsam) sind unverändert. Neue Unit-Tests (Profil-Wert vor Altwert, Profile bleiben getrennt); 954 Android-Tests grün. Nicht geprüft: auf einem echten Gerät oder Emulator, Zusammenspiel mit einer älteren App-Version im selben Account.

## [Backend 1.0.061] - 2026-11-24

- Adminpanel, Einzel-Account: Fix für 1.0.060. Der Tab „Einstellungen“ blieb leer, weil die Server-Antwort für einen Account die Einstellungsliste nicht enthielt (nur der Demo-Server lieferte sie). Die Antwort enthält sie jetzt; ein neuer Test prüft das an der echten Route (ohne den Fix rot). Fehlt die Liste trotzdem, zeigt die Oberfläche einen Hinweis statt einer leeren Seite.

## [Web 1.0.087] - 2026-11-24

- Web, Live-TV-Programmführer: Beim Laden der Programmdaten ist nur der Spinner in der Akzentfarbe; der Text daneben hat jetzt eine normale, helle Farbe.

- Web, neue Accounts: Der vorbelegte StreamNet-TV-Server ist jetzt `https://xyzxyz.streamnet.live` statt `https://xui.streamnet.live` (Config, Dockerfile, Workflow, README, Compose). Ursache: Im Web-Standard stand seit September `xui`; im Datenbank-Dump hatten alle zuerst im Web angelegten Accounts `xui`, alle zuerst auf Android genutzten `xyzxyz`. `xui` bleibt in den Relay-Listen, damit bestehende Accounts weiter laufen. Bestehende Accounts: siehe Backend-Skript unten.

- Web und Server-Konfiguration: Die `NEXT_PUBLIC_`-Variablen sind weg. Der Server liest `SELF_HOSTED`, `STREAMNET_TV_XTREAM_URL`, `STREAMNET_MEDIA_RESOLVER_URL`, `TRAKT_CLIENT_ID` und `SIMKL_CLIENT_ID` bei jeder Anfrage aus seiner Umgebung (`.env`) und übergibt sie der Seite; eine Änderung braucht einen Neustart, keinen Rebuild. Vorher waren sie beim Image-Build fest eingebaut, sodass Host und Resolver in der laufenden `.env` keine Wirkung hatten. Build-Informationen heißen jetzt `BUILD_STAMP` und `APK_VERSION`. Die Werte aus den GitHub-Variablen bleiben als Image-Standard erhalten, ein Wert in der Server-`.env` überschreibt sie (ein leeres `TRAKT_CLIENT_ID=` ebenfalls). Alte `NEXT_PUBLIC_*`-Zeilen in der `.env` werden ignoriert. Die Seite wird dadurch bei jeder Anfrage neu gerendert. Der tote Netlify-Proxy-Pfad in den TMDB- und Simkl-Routen (`ARVIO_APP_ANON_KEY`, `ARVIO_BUILD_APP_ANON_KEY`, `SUPABASE_ANON_KEY`, `NETLIFY_BACKEND_URL`, `APP_ANON_KEY`) ist entfernt; er lief nur ohne `SELF_HOSTED=true`. `ARVIO_RESOLVER_URL` bleibt (optionaler eigener Resolver). Tests: Web 136 von 136, `tsc` ohne Fehler, Produktions-Build und Laufzeit-Werte geprüft. Nicht geprüft: Docker-Build, GitHub-Workflow, Trakt/Simkl im Browser.

## [Backend 1.0.060] - 2026-11-24

- Adminpanel, Einzel-Account: Neuer Tab „Einstellungen“ (App-Optionen aus der Ferne) statt Rohdaten. Pro Profil (Auswahl oben) stehen Schalter und Auswahlfelder in Gruppen bereit: Wiedergabe (nächste Episode, Autoplay, Mindestqualität, Bildwiederholrate, Lautstärke-Verstärkung, Specials, Spoiler unscharf), Untertitel (Größe, Farbe, Stil, Position, gestaltet, Sprachfilter), Home & Oberfläche (Kartenformat, Akzentfarbe, Uhrzeit, flüssigeres Scrollen, Beschreibung, Budget, Altersfreigabe, Bewertungen, Ladestatistik), Trailer (automatisch, Ton, in Karten, Verzögerung) und Live TV (Layout, Schriftgrößen). Jede Änderung wird sofort gespeichert (Revisionsprüfung, Audit-Protokoll „Profileinstellung geändert“); Geräte übernehmen sie über den Zeitstempel pro Feld beim nächsten Abgleich. „Standard“ zeigt, dass für das Profil noch nichts gespeichert ist. Der bisherige Snapshot-Tab heißt jetzt „Rohdaten“ und steht ganz hinten; er bleibt unverändert nutzbar.

- Backend: Der Katalog der änderbaren Einstellungen (`src/profile-settings-catalog.js`) liefert Beschriftungen und erlaubte Werte an die Oberfläche und prüft sie serverseitig: Ein ungültiger Wert (z. B. Untertitelgröße „Gigantic“ oder ein Text statt Ja/Nein) wird mit 400 abgelehnt, damit kein Wert in die Cloud gelangt, den die App nicht kennt. Felder außerhalb des Katalogs werden wie bisher durchgereicht. Neue Tests; im Demo-Server (Schalter, Auswahl, Ablehnung ungültiger Werte) geprüft. Nicht geprüft: Übernahme auf einem echten Gerät.

- Backend, Wartung: Neues Skript `npm run migrate:streamnet-host -- --from <alter Host> --to <neue URL>` stellt die StreamNet-TV-Playlist aller Accounts per Shell (SSH) um, mit derselben Regel wie die globale Admin-Aktion „Host ändern“ (Zugangsdaten bleiben, Host-Override wird gesetzt, nur Profile auf dem alten Host). Ohne `--apply` nur Vorschau (nur Hosts, keine Zugangsdaten); mit `--apply` ist `HOST_MIGRATION_BACKUP_CONFIRMED=1` nötig. Eine Transaktion, bricht bei gleichzeitiger Änderung ab. Gegen eine Kopie des Produktions-Dumps geprüft: Vorschau und Anwendung 21 Accounts (22 Profile), zweiter Lauf 0. Nicht umgestellt werden bewusst eigene Playlists und die Alt-Felder `iptvM3uUrl`/`iptvEpgUrl` auf Konto-Ebene (wie im Admin-Panel). Neuer Test.

- CI, Android-Build: Die Schritte „Compile and test“ und „Build release APK“ lösen die Gradle-Plugins vorher bis zu dreimal neu auf, falls der Runner das KSP-Plugin kurzzeitig nicht findet.

## [2.6.022] - 2026-11-23

- Android TV, Scrollen: „Flüssigeres Scrollen“ ist jetzt standardmäßig an (Home, Merkliste, Einstellungen; gespeicherte Profilwerte bleiben, vorher waren Cloud-Sync und App uneinheitlich). Die Animation von Home-Reihen und Postern nutzt einen kurzen Übergang (150–180 ms, bei gehaltener Taste 115 ms) statt der weichen Feder, die etwa 0,6 s zum Ausschwingen brauchte und bei jedem Tastendruck neu startete; die vorgesehenen Dauern wurden bisher ignoriert. Das gilt auch für die Kategorie-Chips im Live-TV. Beschreibung der Einstellung angepasst. Messung auf dem Emulator (gleiche Tastenfolge, `dumpsys gfxinfo`): ruckelnde Frames 3,7 % → 1,2–1,7 %, 99. Perzentil 40 ms → 23–38 ms. Nicht geprüft: auf echter TV-Hardware.
- Android TV, Collections/Franchise/Genres: Geht man mit der Pfeil-nach-oben-Taste bis zur ersten Kartenreihe, scrollt die Liste jetzt ganz nach oben, sodass die Tabs (Timeline/Filme/Serien) sofort sichtbar sind. Vorher blieben sie versteckt, bis man ein weiteres Mal nach oben drückte. Auf dem Emulator geprüft (vier Reihen runter, vier hoch).
- Android TV, Details: Der Wechsel zwischen den Aktionsbuttons und den Reihen darunter (Staffeln, Episoden, Besetzung, Mehr davon) ist jetzt fließend. Beim Verlassen der Buttons blendet der Kopf (Logo, Infos, Beschreibung, Buttons) in 200 ms aus, und die Reihen gleiten an ihre neue Position statt in einem Schritt hochzuspringen; beim Zurückgehen läuft es umgekehrt. Auf dem Emulator geprüft (Film-Details, runter und hoch); Zwischenbilder sichtbar, Endlayout unverändert. Nicht geprüft: Serien-Details mit Staffeln/Episoden und echte TV-Hardware.
- Android, Home-Beschreibung: Der Standard ist jetzt „Ellipsis“ (gekürzter Text mit …) statt „Auto-Scroll“, solange für das Profil noch kein Wert gespeichert ist (Einstellungen, Home und Cloud-Sync einheitlich). Wer die Einstellung schon gewählt hat, behält sie. Profile, die sie nie geändert haben, bekommen ebenfalls den neuen Standard.
- Dokumentation: `PERFORMANCE.md` hat einen neuen Abschnitt „Android 2.6.022 Smoothness Work“ mit Änderungen, Emulator-Messungen (gfxinfo, Perfetto), Befunden (Service-Video im Hero, Vollbild-Zeichnen) und den offenen Punkten für den Test auf echten Geräten.
- Tests: 950 von 950.

## [Web 1.0.086] - 2026-11-23

- Web, Live-TV-Programmführer: Neben dem Lade-Spinner steht jetzt der Text „Programmdaten werden geladen …“ (englisch „Loading guide data …“), solange die Programmdaten eines Senders noch geladen werden. Tests: `tsc` ohne Fehler. Nicht geprüft: im Browser.

## [2.6.021] - 2026-11-23

- Android TV, Tipps auf Home: Beim Schließen eines Tipps wird er jetzt in einem Schritt durch den nächsten ersetzt, statt kurz zu verschwinden. Dadurch springt Home nicht mehr und lädt nicht mehr hart neu. Der Fokus bleibt auf dem Tipp, bis der letzte geschlossen ist, sodass man alle Tipps nacheinander mit OK schließen kann, ohne jedes Mal wieder hochzuscrollen. Nach dem letzten Tipp scrollt Home wieder ganz nach oben, die erste Reihe ist nicht mehr halb abgeschnitten. Wiederholtes OK während des Wechsels wird ignoriert. Tests: Home-Unit-Tests grün, Debug-Build erfolgreich. Nicht geprüft: auf dem Emulator/TV (kein Login verfügbar).

## [Web 1.0.085] - 2026-11-22

- Web, Live-TV-Programmführer: Solange die Programmdaten eines Senders noch geladen werden, zeigt die Zeile jetzt einen Lade-Spinner statt „Keine Programmdaten“ (ebenso im Detailbereich). „Keine Programmdaten“ erscheint erst, wenn die Abfrage für den Sender abgeschlossen ist und wirklich nichts geliefert hat, auch nach einem Fehler. Der Store merkt sich dafür pro Konto, Profil und Playlist, welche Sender schon abgefragt wurden (`iptvGuideSettled`). Tests: Web 134 von 134, `tsc` ohne Fehler. Nicht geprüft: im Browser mit echten EPG-Daten.

## [Web 1.0.084] - 2026-11-22

- Web, Streaming-Fehler (502): Der StreamNet-Server leitet Streams jetzt auf die IP `50.7.28.82` weiter. Diese IP stand nicht in der Relay-Liste, deshalb lehnten sowohl der App-Proxy (`/api/proxy`) als auch der Resolver-Worker den Weg mit 502 ab. Die IP ist in der Web-Relay-Liste, in der Resolver-Worker-Liste (`ALLOWED_MEDIA_HOSTS`, Code-Standard und README) und im Worker-Test ergänzt.
- Web und Resolver-Worker, dauerhafte Lösung ohne IP-Pflege: Der Relay signiert (HMAC-SHA256) jede URL, die er in eine Playlist schreibt. Signierte URLs dürfen auch auf Hosts liegen, die nicht in der Liste stehen; Weiterleitungen eines erlaubten oder signierten Starts dürfen zu beliebigen öffentlichen Adressen führen (private/interne Adressen bleiben gesperrt). Unsignierte oder gefälschte URLs auf fremden Hosts werden weiter abgelehnt, es ist also kein offener Proxy. Der Schlüssel ist `PROXY_SIGNING_KEY` und muss in der Web-Umgebung und als Worker-Secret (`wrangler secret put PROXY_SIGNING_KEY`) identisch gesetzt sein; ohne Schlüssel gilt nur die Host-Liste wie bisher. Neue Tests in Web und Worker. Tests: Web 134 von 134, Worker 10 von 10. Nicht geprüft: Wiedergabe im Browser gegen den echten Server.

## [Backend 1.0.059] - 2026-11-22

- Adminpanel, Einzel-Account: Die Tabs „Playlists“ und „Add-ons“ zeigen jetzt Karten statt nur eines Formulars. Playlists: Name, ID, Profil, Aktiv/Deaktiviert, „Standard der App“ (StreamNet TV), Server (nur der Host-Name), Import (Live-TV/Filme/Serien) und „Host überschrieben“. Add-ons: Name, ID, Aktiv/Deaktiviert, Version, in wie vielen Profilen, Quelle (Host-Name), „Standard der App“. Die Aktionen sitzen als Knöpfe auf den Karten (Host ändern, Host zurücksetzen, Entfernen, Aktualisieren) oder als „Playlist hinzufügen“ / „Add-on hinzufügen“; das Aktionsformular öffnet erst auf Klick, mit vorgewähltem Profil und Eintrag, und lässt sich mit „Schließen“ wieder ausblenden.
- Backend: Die Account-Zusammenfassung (`GET /admin-api/accounts/:id`) liefert dafür je Playlist `host`, `hostOverride` und die Import-Schalter und je Add-on `version`, `host` und `profileCount`. Zugangsdaten und Pfade bleiben draußen, es wird nur der Host-Name übertragen. Der Demo-Server nutzt jetzt dieselbe Zusammenfassung.
- Tests: 178 von 179 Backend-Tests ohne Fehler; der eine Fehler ist der bekannte, nur unter Windows. Im Demo-Server geprüft: Karten, vorgewählte Aktionen, Formular auf Klick. Nicht geprüft: gegen die echte Datenbank.

## [Web 1.0.083] - 2026-11-22

- Web, Tipps: Der Button „Alles klar!“ ist jetzt ein schlanker Button mit Akzent-Rahmen statt eines runden Icon-Knopfs. „Alle Tipps ausblenden“ ist entfernt.
- Tests: 133 von 133 Web-Tests und `tsc` ohne Fehler. Nicht geprüft: der Button im Browser.

## [2.6.020] - 2026-11-22

- Android, IPTV-only-Filter: Eine Serie, die die Suche anzeigt, wird jetzt auch in der Quellensuche gefunden, wenn der Anbieter sie mit Untertitel führt (z. B. „Supernatural: Zur Hölle mit dem Bösen (2005)“ für TMDB „Supernatural“). Die Quellensuche für Serien nutzt dieselbe Regel wie der Suchfilter: Titel mit Untertitel passen nur, wenn beide Seiten ein kompatibles Jahr nennen (so passt „Star Trek“ weiter nicht zu „Star Trek: Picard“). Vorher verlangte sie den exakten Titel, sodass Treffer in der Suche ohne Quellen blieben. Neuer Test.
- Android, Tipps auf Home: Nach der Installation (und einmalig auch bei Bestandsnutzern) erscheint unter der ersten Home-Reihe ein breiter, schließbarer Tipp im App-Design (halbtransparenter Akzent-Hintergrund, Label „TIPP“, Titel, Text), immer nur einer: Home-Reihen ausblenden/hinzufügen/umsortieren, Add-ons hinzufügen, Live-TV/Playlist einrichten, Cloud-Sync auf allen Geräten. Der Add-on-Tipp erscheint nur ohne eigene Add-ons, der Live-TV-Tipp nur ohne Playlist. „Alles klar!“ blendet den Tipp aus und zeigt den nächsten; geschlossene Tipps kommen nicht wieder. TV: Mit Pfeil nach unten von der ersten Reihe landet der Fokus auf dem Tipp, OK drückt „Alles klar!“, Pfeil hoch/runter verlässt ihn (Pfeil hoch von der Reihe unter dem Tipp hält zuerst auf dem Tipp an), die Zurück-Taste schließt ihn. Handy: „Alles klar!“, Schließen-Knopf; „Alle Tipps ausblenden“ gibt es nicht mehr.
- Android, Cloud nicht erreichbar: Kann die Cloud nach der Profilauswahl nicht gelesen werden (offline, Zeitüberschreitung), erscheint ein Dialog im App-Design mit „Erneut versuchen“, „Playlist einrichten“ und „Später“, statt dass die Playlist-Weiterleitung stumm ausbleibt.
- Android, Playlist-Einrichtung beim ersten Start: Auch mit Cloud-Konto öffnet die Profilauswahl einmal pro Profil die TV-Einstellungen mit dem StreamNet-TV-Formular, wenn danach keine aktive Playlist da ist. Vorher war die Weiterleitung bei verbundener Cloud ganz abgeschaltet, nur der Weg „Cloud überspringen“ führte zur Playlist. Mit Cloud wird erst nach einem abgeschlossenen Cloud-Abgleich entschieden (bis zu 10 Sekunden): Kommt die Playlist aus einem Backup oder von einem anderen Gerät zurück, erscheint die Weiterleitung nicht.
- Tests: 950 von 950 Android-Tests, darunter neue Tests für die Playlist-Entscheidung, die Tipp-Auswahl und die Titelregel der Serien-Quellensuche. Auf dem Emulator (TV-Profil) mit der Fernbedienung geprüft: Tipp-Banner, Fokus und Scrollen. Nicht geprüft: neues Cloud-Konto, Cloud-Dialog, Handy-Ansicht und die Serien-Quellensuche mit dem echten Anbieter.

## [Web 1.0.082] - 2026-11-22

- Web, Tipps auf Home: Der Tipp sitzt jetzt als breiter Streifen unter der ersten Home-Reihe (statt als Karte unten rechts), mit halbtransparentem Akzent-Hintergrund, Label „TIPP“, Titel und Text. Der Button heißt „Alles klar!“ und blendet den Tipp aus, danach erscheint der nächste; vorher führte er in die Einstellungen. Dazu ein Schließen-Knopf und „Alle Tipps ausblenden“.
- Tests: 133 von 133 Web-Tests und `tsc` ohne Fehler. Nicht geprüft: der Streifen im Browser.

## [Web 1.0.081] - 2026-11-22

- Web, Tipps auf Home: Nach dem Start (und einmalig auch bei bestehenden Nutzern) erscheint ein schließbarer Tipp, immer nur einer: Home-Reihen ausblenden/hinzufügen/umsortieren, Add-ons hinzufügen, Live-TV/Playlist einrichten, Cloud-Sync auf allen Geräten. Der Add-on-Tipp erscheint nur ohne eigene Add-ons, der Live-TV-Tipp nur ohne Playlist. Geschlossene Tipps kommen nicht wieder, „Alle Tipps ausblenden“ schaltet sie ab. Die Karte erscheint erst, wenn Home geladen ist.
- Tests: 133 von 133 Web-Tests und `tsc` ohne Fehler, darunter 2 neue Tests für die Tipp-Auswahl.

## [Backend 1.0.058] - 2026-11-22

- Adminpanel, Playlists und Add-ons: Das Formular „Änderung an alle Accounts senden“ erscheint erst, wenn eine Aktion oder „Playlist hinzufügen“ / „Add-on hinzufügen“ angeklickt wurde, und lässt sich mit „Schließen“ wieder ausblenden. Die Standard-Playlist (StreamNet TV) und das Standard-Add-on (OpenSubtitles v3) der App stehen getrennt von „Weitere Playlists“ / „Weitere Add-ons“, die an alle Accounts verteilt werden. Die Erklärung zu OpenSubtitles nennt jetzt, warum es nicht bei jedem Account in der Cloud steht (erst nach dem ersten Sync; Accounts ohne Eintrag nutzen es trotzdem als eingebaute Quelle).
- Adminpanel/Backend, OpenSubtitles: Die Web-ID `org.stremio.opensubtitlesv3` zählt als dasselbe Add-on wie `opensubtitles`: in der Bestandszahl, in der Liste „Accounts ohne …“ sowie beim globalen Bearbeiten und Entfernen. Neuer Test.
- Adminpanel: Checkboxen, Radiobuttons und Fortschrittsbalken nutzen die Akzentfarbe.
- Adminpanel, Löschen: Alle Löschaktionen (Konto, mehrere Konten, Profil, Playlist/Add-on je Account, globales Entfernen, Franchise/Collection, Offline-Verlauf, Audit-Protokoll) fragen zweimal per Dialog nach. Es muss weder „LÖSCHEN“, „ALLE ACCOUNTS“ oder eine E-Mail eingetippt noch ein Kommentar angegeben werden.
- Backend: `DELETE /admin-api/accounts/:id` verlangt keinen Änderungsgrund mehr (ohne Angabe wird „Ohne Kommentar“ protokolliert). Der Server prüft die globale Bestätigung weiterhin, die Oberfläche sendet sie nach den beiden Dialogen selbst.
- Tests: Backend 178 von 179 (bekannter Fehler nur unter Windows). Geprüft im Demo-Server: Formular ein-/ausblenden, getrennte Bereiche, Akzentfarbe, Zwei-Schritt-Dialog. Nicht geprüft: das echte Löschen und die globale Vorschau gegen die Datenbank (der Demo-Server blockiert diese Aktionen).

## [Web 1.0.080] - 2026-11-22

- Web, erster Start: Hat ein Profil nach dem Öffnen und der ersten Synchronisation noch keine aktive Playlist (keine aktivierte Playlist mit URL), öffnet die App direkt Einstellungen → TV (IPTV) mit dem STREAMNET-TV-Formular und einem Hinweis. Das passiert nur einmal pro Konto und Profil, damit kein Dauer-Redirect entsteht.
- Einstellungen können jetzt von außen auf einen bestimmten Tab geöffnet werden.
- Tests: 131 von 131 Web-Tests und `tsc` ohne Fehler, darunter 3 neue Tests. Nicht geprüft: der Ablauf im Browser mit einem echten neuen Konto.

## [Backend 1.0.057] - 2026-11-22

- Adminpanel, Playlists und Add-ons: Die Bestandskarte zeigt „N von M Accounts in der Cloud“ und erklärt, dass die App die StreamNet-TV-Playlist selbst anlegt und sie nicht löschbar ist; gezählt werden nur Accounts mit Cloud-Snapshot, Geräte ohne Cloud-Konto oder ohne Sync sind nicht sichtbar.
- Adminpanel, Accounts ohne App-Eintrag: Pro App-Eintrag (StreamNet TV, OpenSubtitles v3) gibt es eine ausklappbare Liste der Accounts, in deren Snapshot er fehlt, mit E-Mail und letztem Geräte-Kontakt; Konten, bei denen nie ein Gerät gemeldet wurde, stehen oben. „Öffnen“ springt zum Account. Mehrere Konten lassen sich auswählen („Alle ohne Gerät auswählen“, nichts ist vorausgewählt) und löschen, mit Bestätigung durch Eintippen von „LÖSCHEN“, Pflichtgrund und Audit-Eintrag je Konto.
- Backend: `GET /admin-api/global` liefert dafür `missingAccounts` je App-Eintrag (höchstens 300) und liest E-Mail, Erstelldatum und letzten Geräte-Kontakt (`device_presence`) mit.
- Tests: 177 von 178 Backend-Tests ohne Fehler, darunter ein neuer Test für die Lückenliste; der eine Fehler ist der bekannte, nur unter Windows. Nicht geprüft: das echte Löschen mehrerer Konten gegen die Datenbank (nur der Bestätigungsdialog im Demo-Server).

## [2.6.019] - 2026-11-21

- Android-Version: `2.6.019` / Code `520`.
- Android, zentrale Konfiguration, neue Collections: Der Admin kann jetzt für alle Geräte neue Streamingdienste (über TMDB-Anbieter-IDs und optional MDBList-Listen, mit Cover, Intro-Video und Land der Verfügbarkeit) und neue Jahrzehnte (über MDBList-Listen, mit Cover) hinzufügen. Sie erscheinen hinter dem letzten bestehenden Dienst bzw. Jahrzehnt. Ältere App-Versionen ignorieren die neuen Felder.
- Android, zentrale Konfiguration, Name, Cover und Intro: Der Admin kann Name, Cover und Intro-Video jeder Collection ändern. Bei Film- und Serien-Genres gilt ein dort gesetzter Name oder ein Cover vor den Werten der Vodwisharr-API; ohne Eintrag bleibt es bei den API-Werten (Name in der App-Sprache, Hintergrundbild mit Farbfilter).
- Android-Validierung: 946 Unit-Tests ohne Fehler, darunter neue Tests für neue Dienste und Jahrzehnte, Namen, Intros und Cover sowie der Vertrag zu den Intro-Videos der 13 Dienste (`standard-intros.txt`). Nicht geprüft: die App auf Emulator oder Gerät mit den neuen Admin-Funktionen (nur per Unit-Test), der reine IPTV-Modus, echte TV-Hardware.
- Web 1.0.079 und Backend 1.0.056 gehören dazu.

## [Web 1.0.079] - 2026-11-21

- Web-Version: `1.0.079`.
- Web, zentrale Konfiguration: Gleiche neue Funktionen wie in der App: neue Streamingdienste und Jahrzehnte aus dem Admin sowie geänderter Name, Cover und Intro-Video jeder Collection. Bei Film- und Serien-Genres gewinnt ein im Admin gesetztes Cover vor dem Hintergrundbild der Genre-API.
- Tests: 128 Web-Tests ohne Fehler, darunter ein neuer Test für neue Dienste, Jahrzehnte, Namen, Intros und Cover; Typprüfung ohne Fehler. Nicht geprüft: Build und Darstellung im Browser.
- Android und Backend: siehe 2.6.019 und Backend 1.0.056.

## [Backend 1.0.056] - 2026-11-21

- Adminpanel, Remote Config neu geordnet: Tabs Übersicht, Collections, Home-Kataloge, Playlists, Add-ons und Anleitung. „Einzelaktionen“ gibt es nicht mehr: Die Katalog-Aktionen stehen im Tab Home-Kataloge, Playlists und Add-ons haben je einen eigenen Tab mit Bestandsübersicht (z. B. „StreamNet TV · 84 von 116 Accounts“) und Schnellaktionen. Die Listen zeigen nur Einträge der App (StreamNet-TV-Playlist, OpenSubtitles, vorinstallierte Kataloge), keine, die Nutzer selbst installiert haben.
- Adminpanel, Übersicht: Die Tabelle „Weitere Änderungen gegenüber der App“ hat die Spalte „Aktion“ in jeder Zeile. Statt „Feste Titel“ steht dort „Einzelne Filme / Serien“ mit Anzahl und Art; TMDB-Collections (Filmreihe mit mehreren Filmen) sind von einzelnen Filmen und Serien unterscheidbar.
- Adminpanel, Collections: Die Zusammensetzung zeigt auch, was die App selbst liefert (z. B. „TMDB-Streaming-Anbieter 8“, „beliebte Filme dieses TMDB-Genres“). Name, Cover und Intro-Video sind für jede Collection änderbar; neben jedem Standardwert steht „Kopieren“. Bei Streamingdiensten ist das Intro sichtbar und per Link ansehbar. Ein Button legt je nach Bereich eine neue Franchise, einen neuen Streamingdienst oder ein neues Jahrzehnt an.
- Adminpanel, Genres: Name und Cover der Film- und Serien-Genres liefert die App normalerweise von der Vodwisharr-API. Ein Eintrag im Admin ersetzt diese Werte für alle Geräte; leer lassen heißt weiter API.
- Adminpanel, Home-Kataloge: Aufgeteilt in Reihen mit MDBList-Liste, Reihen mit Collections und persönliche Reihen; pro Liste Status („Standard“ oder „Geändert“, Inhalt der Liste), „Standard“ zum Zurücksetzen und „Standard kopieren“. Die Anleitung nutzt die volle Breite und die Tabelle läuft nicht mehr über.
- Adminpanel, Account-Seite: Tabs Übersicht, Geräte, Playlists, Add-ons, Snapshot, Protokoll und Aktionen statt einer langen Seite. Nach einer Aktion bleibt der Tab, ein anderer Account startet auf der Übersicht; ohne Snapshot entfallen Playlists, Add-ons und Snapshot.
- Backend, Schema der zentralen Konfiguration: Neue Felder `intros`, `titles` und `newCollections` (Gruppe `SERVICE` oder `DECADE`) in `overrides`, mit Prüfung (https-Links, Namenslänge, eindeutige IDs, Land mit 2 Buchstaben, Jahrzehnte nur mit MDBList-Liste). Neue Vertragsdatei `standard-intros.txt`; die Standards liefern zusätzlich Intro-Video und Streaming-Anbieter. Die Migration ist nicht nötig.
- Entfernt: Die fünf alten Pro-Account-Operationen `set_catalog_source`, `set_catalog_slug`, `add_catalog_item`, `remove_catalog_item` und `set_catalog_addon` samt Code im Admin, Hilfsfunktionen und Tests. Die zentrale Konfiguration ersetzt sie. „Alte Austausche bei Accounts zurücksetzen“ entfernt jetzt zusätzlich pro Account ergänzte Titel; die Protokolleinträge alter Aktionen bleiben lesbar.
- Tests: 176 von 177 Backend-Tests ohne Fehler; der eine Fehler ist der bekannte, nur unter Windows (Test „dashboard online shortcut …“). Nicht geprüft: das Admin-Panel gegen die echte Datenbank (nur im Demo-Server gesehen, Screenshots waren dort veraltet).
- Android und Web: siehe 2.6.019 und Web 1.0.079.

## [2.6.018] - 2026-11-19

- Android-Version: `2.6.018` / Code `519`.
- Android, Marvel, DC und Star Wars ohne Addon: Die drei Collections laufen jetzt über feste Titellisten (Filme, Serien, Timeline) statt über die eigenen Addons. Die Listen sind in der App eingebaut und lassen sich im Admin ändern. Das Marvel-Addon, sein Rückfall und die Star-Wars-Liste von MDBList entfallen; DC behält zusätzlich die MDBList-Serienliste.
- Android, Marvel-Timeline: Serien erscheinen pro Staffel mehrfach („What If…? – Staffel 1/2/3“), jede Zeile mit eigenem Namen. Die Tabs Filme und Serien zeigen jeden Titel einmal. „I Am Groot“ hatte die falsche TMDB-ID (`226976`), richtig ist `232125`.
- Android, Franchise-Tabs: Eine feste Titelliste wird nicht mehr bei 72 Titeln abgeschnitten (Marvel hat 120 Filme, bisher kamen nur 72 an). Star Wars hat jetzt Inhalt in den Tabs Filme und Serien. Eine gemischte MDBList-Liste (Filme und Serien) bringt im Filme-Tab nur Filme und im Serien-Tab nur Serien, wie im Web.
- Android, zentrale Konfiguration für alle Geräte (auch Neuinstallationen und Geräte ohne Cloud-Konto): Die App lädt beim Start und danach alle 10 Minuten `GET /catalog-config` vom Backend, ohne Anmeldung. Der Admin kann damit Cover, TMDB-Collections, MDBList-Listen und feste Titel jeder Collection ändern, eigene Franchises anlegen, Home-Reihen für alle ein- oder ausblenden, den MDBList-Link einer Reihe tauschen und eigene Reihen hinzufügen. Ohne Verbindung gelten die zuletzt geladenen oder die eingebauten Werte. Eine Änderung kommt nach spätestens ca. 15 Minuten an, ohne App-Update.
- Android, IPTV-Modus: Im normalen Modus wird alles gezeigt; nur im reinen IPTV-Modus gilt der Anbieterfilter, jetzt auch in der Marvel-Timeline (vorher war sie davon ausgenommen).
- Android-Validierung: 944 Unit-Tests ohne Fehler, davon einer übersprungen, darunter neue Tests für die zentrale Konfiguration, die Tab-Trennung und den Vertrag mit Web und Backend. Auf dem Emulator im normalen Modus gesehen: Marvel- und Star-Wars-Tabs, Staffel-Einträge der Marvel-Timeline, eine eigene Franchise mit Cover, ein ausgetauschtes Cover und eine ausgetauschte Quelle (mit einer lokal eingespielten Testkonfiguration). Nicht geprüft: der reine IPTV-Modus, ausgeblendete und eigene Home-Reihen auf dem Gerät (nur per Test), echte TV-Hardware.
- Backend 1.0.052 bis 1.0.055 und Web 1.0.078 gehören dazu. Das Backend braucht die Migration `npm run migrate` (Tabelle `catalog_config`), sonst gelten überall die eingebauten Werte.

## [Web 1.0.078] - 2026-11-19

- Web-Version: `1.0.078`.
- Web, Marvel, DC und Star Wars: Gleiche festen Titellisten wie in der App (Filme, Serien, Timeline) statt der Addon-Kataloge. Die Marvel-Timeline zeigt Serien pro Staffel mehrfach mit eigenem Namen, Filme- und Serien-Tab jeden Titel einmal; „I Am Groot“ mit der richtigen ID `232125`. Star Wars hat Inhalt in den Tabs Filme und Serien.
- Web, zentrale Konfiguration: Das Web lädt `GET /catalog-config` (alle 10 Minuten, ohne Anmeldung) und wendet Cover, TMDB-Collections, MDBList-Listen, feste Titel, eigene Franchises und die Home-Reihen aus dem Admin an, auch bei neuen Nutzern. Die zuletzt geladene Fassung bleibt im Browser gespeichert; ohne Verbindung gelten die eingebauten Werte.
- Tests: 127 Web-Tests ohne Fehler, darunter der gemeinsame Vertragstest mit der Android-App und neue Tests für die zentrale Konfiguration; Typprüfung ohne Fehler. Nicht geprüft: Build und Darstellung im Browser; die Tab-Trennung nur über den Code und die bestehenden Tests.
- Android und Backend: siehe 2.6.018 und Backend 1.0.055.

## [Backend 1.0.055] - 2026-11-19

- Fix, Marvel-Timeline: „I Am Groot“ hatte die falsche TMDB-ID (`tv:226976`, kam aus dem Addon), richtig ist `tv:232125`. Korrigiert in der gelieferten Standardliste (`franchise-lists.seed.json`, `standard-catalogs.txt`) und in den Quellen von Android und Web. Wurde im Admin schon eine eigene Marvel-Liste gespeichert, muss die ID dort von Hand getauscht werden.
- Adminpanel, Collections: Die Titel, die eine Franchise fest in der App trägt (z. B. die Serie „Harry Potter“, `tv:224377`, und „Die Ringe der Macht“, `tv:84773`), sind jetzt als „Feste Titel“ ersetzbar und entfernbar. Das Feld zeigt den geltenden Wert, darunter steht der Standard. Gespeichert wird in `overrides.sources.<Collection>.curated`; ein leeres Feld entfernt die Titel, ein Wert gleich dem Standard wird nicht gespeichert. Ersetzt die bisherigen „Zusätzlichen Titel“ (schon gespeicherte wirken weiter).
- Adminpanel, Home-Reihen: Statt Haken gibt es Schalter (Toggles); die Reihentitel stehen in der Akzentfarbe. Beschriftungen haben mehr Abstand zu ihren Feldern, Hinweiszeilen sitzen direkt unter dem Feld, der Speichern-Knopf hat Abstand zum Kommentarfeld; leere Hinweiszeilen verschwinden.
- Backend-Suite: 177 von 178 Tests erfolgreich, der eine fehlschlagende (`admin-account-filter`) schlägt nur unter Windows wegen der Zeilenenden fehl. Oberfläche im Browser mit dem Vorschau-Server (Demo-Modus) geprüft. Android und Web (Quelltext, nicht veröffentlicht): „Feste Titel“ werden angewendet und per Test geprüft.

## [Backend 1.0.054] - 2026-11-19

- Adminpanel, Remote Config → Home-Reihen: Alle Home-Reihen der App stehen mit einem Haken (für alle Geräte anzeigen oder überall ausblenden), dem geltenden MDBList-Link und darunter dem Standard der App. Neu: eigene Home-Reihen für alle (Titel, MDBList-Liste, Inhalt Filme / Serien / gemischt, Position nach einer bestehenden Reihe), auch für Neuinstallationen. Ausgeblendete Reihen und eigene Reihen stehen in der Übersicht unter „Weitere Abweichungen“.
- Adminpanel, Collections: Über dem Formular steht pro Collection, woraus der Filme-Tab und der Serien-Tab bestehen (eigene Liste, TMDB-Collections, MDBList-Listen mit Anzahl Filme / Serien, fest in der App eingebaute Titel, zusätzliche Titel). Damit ist sichtbar, woher die Serien von Harry Potter („Harry Potter: Die Serie“) und Herr der Ringe („Die Ringe der Macht“) kommen: sie sind als feste Titel in der App eingebaut und standen bisher nirgends im Admin.
- Adminpanel, Einzelaktionen: Fünf Aktionen entfallen aus der Auswahl, weil Collections und Home-Reihen sie zentral für alle abdecken: „Home-Reihe: MDBList-Liste austauschen“, „Collection: MDBList-Liste austauschen“, „Collection: Addon-Quelle austauschen“, „Franchise: Film oder Serie ergänzen“ und „Franchise: ergänzten Titel wieder entfernen“. Bereits bei Accounts gespeicherte Werte bleiben und wirken weiter. „Austauschte Listen auf Standard zurücksetzen“ heißt jetzt „Alte Austausche bei Accounts zurücksetzen (zentrale Werte gelten wieder)“.
- `GET /catalog-config` liefert zusätzlich `overrides.hidden` und `overrides.newRows`. Collection-Kopf und Reihen der App (`collection_rail_*`) sind jetzt ebenfalls in der Standardliste des Admin enthalten.
- Backend-Suite: 176 von 177 Tests erfolgreich, der eine fehlschlagende (`admin-account-filter`) schlägt nur unter Windows wegen der Zeilenenden fehl. Oberfläche im Browser mit dem Vorschau-Server (Demo-Modus) geprüft. Android und Web (Quelltext, nicht veröffentlicht): ausgeblendete und eigene Home-Reihen werden angewendet und per Test geprüft, auf dem Emulator nicht mehr (er hing beim Test); Franchise-Collections lösen ihre festen Titellisten ohne Kürzung auf (Marvel hat 120 Filme, bisher wurden 72 geladen).

## [Backend 1.0.053] - 2026-11-19

- Adminpanel, Remote Config → Collections: Die Quellen einer Collection stehen jetzt als Zeilen statt als Textfeld mit Kommas. Jede MDBList-Liste zeigt Name, Typ (Filme / Serien / Filme + Serien) und Anzahl der Titel, TMDB-Collections sind als „nur Filme“ gekennzeichnet. Listen lassen sich ersetzen (Feld ändern), entfernen und hinzufügen (`user/liste` oder ein mdblist.com-Link). Bei den zusätzlichen Titeln zeigt eine Zeile unter dem Feld, wie viele Filme (`movie:`) und Serien (`tv:`) es sind.
- Neu: `GET /admin-api/catalog-config/list-info?slugs=…` liest Name und Inhalt öffentlicher MDBList-Listen (6 Stunden im Speicher gehalten); ist MDBList nicht erreichbar, bleibt der Typ „unbekannt“.
- Die Apps rufen `GET /catalog-config` ohne Login ab; auch Installationen ohne Cloud-Konto bekommen die zentralen Werte, solange die App eine Backend-Adresse hat.
- Backend-Suite: 175 von 176 Tests erfolgreich, der eine fehlschlagende (`admin-account-filter`) schlägt nur unter Windows wegen der Zeilenenden fehl. Android (Quelltext, noch nicht veröffentlicht): Eine gemischte MDBList-Liste zeigt im Filme-Tab nur Filme und im Serien-Tab nur Serien wie im Web.

## [Backend 1.0.052] - 2026-11-19

- Neu: Zentrale Katalog-Konfiguration für alle Geräte, auch Neuinstallationen und neue Accounts (bisher wirkten die Remote-Config-Aktionen nur auf bestehende Accounts). Öffentlicher Endpunkt `GET /catalog-config` (5 Minuten Cache), Admin-Endpunkte `GET /admin-api/catalog-config`, `PUT`/`DELETE /admin-api/catalog-config/franchises/:id` und `PUT /admin-api/catalog-config/overrides`. Gespeichert wird in der neuen Tabelle `catalog_config` (Migration `014_catalog_config.sql`). Ohne die Tabelle antwortet `GET /catalog-config` mit den eingebauten Werten statt mit einem Fehler; Speichern im Admin geht erst nach der Migration.
- Admin, Remote Config neu aufgebaut: Übersicht (was gilt gerade für alle), Collections (alle Franchises, Streamingdienste, Jahrzehnte und Genres mit dem aktuell geltenden Wert und darunter dem Standard der App für Cover, TMDB-Collections und MDBList-Listen; zusätzliche Titel für Franchises; Zurücksetzen auf Standard), Home-Reihen (MDBList-Liste je Reihe) und Einzelaktionen (die bisherigen Aktionen für bestehende Accounts, Hinweis, dass sie neue Accounts nicht erreichen). Neue Franchises lassen sich anlegen, ändern, erweitern und löschen; Marvel, DC und Star Wars haben Listen für Filme, Serien und Timeline (Titel dürfen in der Timeline mehrfach vorkommen, z. B. eine Zeile pro Staffel).
- Die Admin-Seite darf Bilder von https-Adressen laden (Cover-Vorschau); sonstige Quellen bleiben gesperrt.
- Gelieferte Standardwerte: `franchise-lists.seed.json`, `standard-catalogs.txt` und `standard-covers.txt` liegen als Kopien in `backend-cloud/src`; ein Test vergleicht sie mit `catalog-contract/`.
- Nach dem Deploy einmal die Migration ausführen: `docker compose exec streamnet-backend npm run migrate`.
- Backend-Suite: 174 von 175 Tests erfolgreich, der eine fehlschlagende (`admin-account-filter`, „dashboard online shortcut …“) schlägt nur unter Windows wegen der Zeilenenden fehl. Oberfläche im Browser mit dem Vorschau-Server (Demo-Modus) geprüft, nicht gegen eine echte Datenbank.

## [Backend 1.0.051] - 2026-11-18

- Adminpanel, Remote Config: Die Katalog-Aktionen im Dropdown heißen jetzt so, wie sie wirken, statt irreführend „global entfernen / ausblenden“ o. Ä.: „Katalog an alle Accounts verteilen (neu / aktualisieren)“, „Katalog: Titel bei allen Accounts ändern“, „Katalog: bei allen Accounts ein- / ausblenden“, „Eigenen Katalog bei allen Accounts löschen (Standard-Kataloge: nur ausblenden)“, „Home-Reihe / Collection: MDBList-Liste austauschen“, „Collection: Addon-Quelle austauschen (nur Marvel / DC / Star Wars)“, „Austauschte Listen auf Standard zurücksetzen“, „Veraltetes bereinigen (Netzwerk-, Studio-, Featured-Collections)“ und „Franchise: ergänzten Titel wieder entfernen“. Das Verhalten der Aktionen ist unverändert.
- Adminpanel, Protokoll: Die Katalog-Aktionen für Listen, Addon-Quelle, Zurücksetzen, Bereinigen und Franchise-Titel erscheinen jetzt mit lesbarem Namen statt mit dem internen Namen; die übrigen Katalog-Texte sind an die neuen Namen angepasst.
- Backend-Suite: 165 von 166 Tests erfolgreich, der eine fehlschlagende (`admin-account-filter`) schlägt nur unter Windows wegen der Zeilenenden fehl. Oberfläche im Browser nicht angesehen. Keine neue Datenbankmigration. Android und Web unverändert.

## [2.6.017] - 2026-11-18

- Android-Version: `2.6.017` / Code `518`.
- Android, Standard-Kataloge bereinigt: Streamingdienste und Franchises nutzen keine Quellen mehr, die ein Addon voraussetzen, das der Nutzer erst selbst installieren müsste (`aio-metadata`, `ultra.max`, „Streaming Catalogs“). Die App installiert solche Addons ohnehin nicht, die Quellen lieferten daher nichts. Die Collections laufen jetzt über TMDB, MDBList, feste Listen und die eigenen Addons für Marvel, DC und Star Wars. Eigene Addons und eigene Kataloge der Nutzer bleiben unberührt. Bestehende Installationen übernehmen die neuen Standards beim Start.
- Android, Standard-Kataloge: Die ältere zweite Definition der Collections in `MediaRepository` ist entfernt; Quellen und Beschreibungen stehen jetzt nur noch im Manifest (`CollectionTemplateManifest`). Das Ergebnis (Quellen, Reihenfolge, Titel) wurde vor und nach dem Umbau gegen eine gemeinsame Vertragsdatei verglichen und ist unverändert.
- Android, „Featured“: Die vier Collections „Latest/Trending Movies/Shows“ sind entfernt; sie hatten keine Reihe auf Home. Geräte mit gespeicherten Einträgen verwerfen sie beim Start.
- Android, Marvel: Fällt das Marvel-Addon aus oder liefert es nichts, zeigt die Collection ersatzweise eine feste Liste (50 Titel, Reihenfolge des Kinouniversums); die Timeline nutzt die eingebaute Liste mit Phasen. Antwortet das Addon, wird nichts dazugemischt.
- Android, neue Einstellung „Streaming-Region“ (Einstellungen → Sprache, TV und Mobil): Das Land, nach dem das Angebot der Streamingdienste ermittelt wird. Bisher war es fest `US`. Standard ist „Automatisch“ (Land der Inhaltssprache, z. B. de-DE → DE); wählbar sind 22 Länder. Hat ein Dienst dort keine Titel (z. B. Peacock oder Starz außerhalb der USA), zeigt die Collection ersatzweise den US-Katalog. Die Region wird pro Profil gespeichert und über die Cloud mit App und Web synchronisiert; fehlt sie in einem älteren Stand, bleibt die lokale Wahl.
- Android, Home: Die Collection-Reihe heißt „Streaming Services“ wie im Web (deutsch weiter „Streamingdienste“).
- Android, Herr der Ringe: Die Collection enthält jetzt auch die Serie „Die Ringe der Macht“. Im reinen IPTV-Modus erscheint sie wie jeder Titel nur, wenn der Anbieter sie im Katalog hat.
- Android, Home-Hero: Genre, Datum und Laufzeit stehen immer in einer Zeile. Passen zwei Genres nicht neben Datum und Laufzeit, wird nur das erste gezeigt (Beispiel: „Action & Abenteuer“ statt „Action & Abenteuer / Sci-Fi & Fantasy“, die „45m“ in die zweite Zeile schob). Auf dem Emulator mit „Die Ringe der Macht“ und „Die Odyssee“ geprüft.
- Neu: Vertragstest `catalog-contract/standard-catalogs.txt`. Android (`StandardCatalogContractTest`) und Web (`catalog-contract.test.cjs`) rendern jeden Standardkatalog in eine Zeile und vergleichen mit derselben Datei; Abweichungen zwischen App und Web fallen damit in den Tests auf.
- Android-Validierung: 941 Unit-Tests ohne Fehler, davon einer übersprungen, darunter neue Tests für Region, Marvel-Rückfall und den Vertragstest. Nicht geprüft: die Einstellung „Streaming-Region“ und der Sync in der Oberfläche, ein Marvel-Ausfall in der echten Oberfläche (nur per Test), Geräte mit alten gespeicherten Einträgen und echte TV-Hardware.
- Web 1.0.077 und Backend 1.0.050 erscheinen mit dieser Version.

## [Web 1.0.077] - 2026-11-18

- Web-Version: `1.0.077`.
- Web, Standard-Kataloge: Gleiche Quellen wie in der Android-App. Die Fremd-Addon-Quellen (`aio-metadata`) sind entfernt; Disney+, Harry Potter und Herr der Ringe haben die bisher nur in der App vorhandenen Listen bekommen, Marvel hat wie in der App nur sein Addon plus eine Ersatzliste, die nur bei einem Ausfall greift. Die Addon-Typen von Marvel, DC und Star Wars entsprechen den echten Manifesten (`Marvel`, `DC`, `StarWars`).
- Web, Herr der Ringe: Die Collection enthält jetzt auch die Serie „Die Ringe der Macht“.
- Web, neue Einstellung „Streaming-Region“ (Einstellungen → Sprache & Audio) mit derselben Länderliste wie die App, Standard „Automatisch“ (Land der Sprache). Dienste ohne Titel in der Region zeigen den US-Katalog. Der Wert wird mit der App synchronisiert. Auf bereits geladene Collections wirkt eine Änderung erst beim nächsten Laden.
- Web, Franchises ohne Timeline (z. B. Harry Potter, Herr der Ringe) werden nach Erscheinungsdatum sortiert wie in der App; eine feste Liste mit einem Spin-off schaltet sie nicht mehr auf Beliebtheit um.
- Tests: 124 Web-Tests ohne Fehler, darunter der gemeinsame Vertragstest mit der Android-App, die Region und der Sync-Wert; Typprüfung ohne Fehler. Nicht geprüft: Build und Darstellung im Browser.
- Backend und Android: siehe 1.0.050 und 2.6.017.

## [Backend 1.0.050] - 2026-11-18

- Adminpanel, Remote Config: Die gestrichenen „Featured“-Collections (`collection_featured_*`) erscheinen nicht mehr in der Liste der Standard-Kataloge. Die Aktion „Obsolete Kataloge bereinigen“ entfernt sie jetzt zusammen mit den Netzwerk- und Studio-Collections aus den Accounts; der Hinweistext nennt das. Das Backend speichert den Profil-Block unverändert, das neue Feld „Streaming-Region“ der App braucht keine Änderung.
- Backend-Suite: 165 von 166 Tests erfolgreich, der eine fehlschlagende (`admin-account-filter`) schlägt nur unter Windows wegen der Zeilenenden fehl. Oberfläche im Browser nicht angesehen. Keine neue Datenbankmigration.

## [2.6.016] - 2026-11-18

- Android-Version: `2.6.016` / Code `517`.
- Android, Suche und Home im reinen IPTV-Modus: Titel, die im Anbieterkatalog vorhanden sind, wurden teils nicht gefunden (Beispiel: die Serie „Supernatural“). Der Anbieter nennt sie „Supernatural: Zur Hölle mit dem Bösen (2005)“, TMDB „Supernatural“; der Abgleich verglich nur den ganzen Titel. Im geprüften Anbieterkatalog hat keine der 2606 Serien eine TMDB- oder IMDb-ID, der Abgleich hängt daher am Titel und Jahr. Neu:
  - Der Haupttitel vor dem Untertitel („Titel: Untertitel“ oder „Titel – Untertitel“) wird verglichen, in beide Richtungen. Das gilt nur, wenn beide Seiten ein Jahr haben, das höchstens 1 abweicht, und eine vorhandene ID nicht widerspricht. „Alien“ trifft damit nicht „Alien: Romulus“. Haupttitel unter 4 Zeichen zählen nicht.
  - Der TMDB-Originaltitel wird zusätzlich zum lokalisierten Titel verglichen (z. B. „Tote Mädchen lügen nicht“ gegen „13 Reasons Why (2017)“). Er kommt aus den TMDB-Listen und braucht keine zusätzliche Abfrage; `MediaItem` hat dafür das neue optionale Feld `originalTitle`. Titel in Schriften, die zu nichts normalisieren, werden ignoriert.
  - Gleiche Regeln für Suche, Home-Reihen und Discover. Grenze: Heißt ein Titel beim Anbieter komplett anders (eigene Übersetzung, Zusatzwörter) und ist auch der Originaltitel anders, wird er weiter nicht gefunden.
- Android-Validierung: 935 Unit-Tests ohne Fehler, davon einer übersprungen, darunter neue Tests für Untertitel, Originaltitel und Falschtreffer. Auf dem Emulator erscheint „Supernatural“ nach dem Untertitel-Fix in der Suche; der Originaltitel-Fall wurde nur per Test geprüft. Nicht geprüft: echte TV-Hardware.
- Media3 bleibt unverändert auf 1.10.1. Die Untersuchung zum Rauschen bei VOD-Ton (Google TV Streamer) ist offen und in dieser Version nicht geändert.
- Backend und Web unverändert.

## [Backend 1.0.049] - 2026-11-17

- Adminpanel, Remote Config → Standard-Kataloge: Jeder Eintrag der Auswahl nennt jetzt die Collection (z. B. „Netflix · movie · mdblist.88328 · aio-metadata (94 Accounts)“ bzw. „Harry Potter · thebirdod/harry-potter-collection (125 Accounts)“), damit gleiche Katalog-IDs oder Listen in mehreren Collections eindeutig sind. Reine Anzeige im Admin (`admin.js`); keine Änderung an Daten, Endpunkten oder Prüfungen. Backend-Suite 165 von 166 Tests erfolgreich, der eine fehlschlagende (`admin-account-filter`) schlägt nur unter Windows wegen der Zeilenenden fehl. Oberfläche im Browser nicht angesehen. Keine neue Datenbankmigration.

## [Web 1.0.076] - 2026-11-17

- Web-Version: `1.0.076`.
- Katalog-Überschreibungen aus dem Admin (Remote Config) gelten jetzt auch im Web, mit denselben Regeln wie in der Android-App: MDBList-Listen-URL einer Home-Reihe, MDBList-Slugs und Addon-Kataloge (Katalog-ID, optional Addon-ID und Manifest-URL) einer Collection nur bei verwalteten Katalogen (`remoteManaged`), im Admin ergänzte Franchise-Titel (`remoteExtraRefs`, höchstens 30, Format `tv:ID`/`movie:ID`) immer. Ungültige Werte (falscher Host, kein `https`, ungültige Zeichen) fallen auf den eingebauten Standard zurück. Ergänzte Titel stehen als eigene Quelle hinter den eingebauten und ändern die Sortierung der Franchise nicht (Release-Datum bleibt). Die Felder bleiben beim Speichern in den Cloud-Daten erhalten.
- Tests: 118 Web-Tests ohne Fehler, davon 3 neu (ergänzte Titel, Ersetzen und Rückfall bei ungültigen Werten, Erhalt nach dem Speichern); Typprüfung ohne Fehler. Nicht geprüft: Build und Darstellung im Browser, sowie ob ein ergänzter Titel im Web einen eigenen Tab erzeugt (der Tab-Mechanismus der Android-App wurde nicht übernommen).
- Backend und Android unverändert.

## [2.6.015] - 2026-11-17

- Android-Version: `2.6.015` / Code `516`.
- Android TV, Details: Die vollständige Beschreibung öffnete sich beim Zurückscrollen nach oben von selbst wieder, nachdem man sie einmal gelesen und geschlossen hatte. Ursache war der Öffnen-Zähler, der den Hero-Bereich überlebt; beim neuen Aufbau galt der alte Stand als neue Anfrage. Jetzt öffnet nur noch eine neue Anfrage den Dialog. Auf dem Emulator nachgestellt und geprüft.
- Android Home, nur IPTV: Jahrzehnte sowie Film- und Serien-Genres werden jetzt auch im reinen IPTV-Modus gezeigt (bisher nur Streamingdienste und Filmreihen). Jede Kachel wird gegen die VOD-Bibliothek des Anbieters geprüft; Studios und Netzwerke bleiben ausgeblendet. Das erhöht die TMDB-Abfragen beim ersten Aufbau.
- Android Home, nur IPTV: Solange die VOD-Bibliothek lädt, zeigt Home einen Hinweis „VOD-Bibliothek wird geprüft…“ (mittig, mit Akzentrahmen und Spinner; TV und Touch). Nach dem Laden springt der Fokus auf die erste Reihe (Continue Watching, TV-Favoriten oder die erste sichtbare Reihe), solange noch nicht navigiert wurde; die Reihenliste scrollt dorthin. Vorher blieb der Fokus auf „Kommende Filme“, weil beim Laden Reihen davor eingefügt wurden. Nicht auf einem TV geprüft; nur der Hinweis und das Hero waren auf dem Emulator zu sehen.
- Android Home, nur IPTV: Logos in Karten und Hero wurden teils nicht vorgeladen, weil die Reihennummern in der gefilterten Anzeige nicht zur ungefilterten Liste im ViewModel passten. Das Vorladen nutzt jetzt die angezeigte Liste. Auf dem Emulator erschienen die Logos; ein vollständiges Ausbleiben ließ sich dort nicht nachstellen.
- Android, Admin-Überschreibungen (Remote Config): Die App wertet jetzt aus, was das Adminpanel seit Backend 1.0.044 schreibt: MDBList-Listen-URL einer Home-Reihe (`remoteSourceUrl`), MDBList-Slugs (`remoteSlugOverrides`) und Addon-Kataloge einer Collection (`remoteAddonOverrides`) bei verwalteten Katalogen sowie im Admin ergänzte Franchise-Titel (`remoteExtraRefs`, höchstens 30). Werte werden streng geprüft (https, Host `mdblist.com`, Zeichen- und Formatprüfung); Ungültiges fällt auf die eingebaute Quelle zurück. Ergänzte Titel erzeugen den Filme- bzw. Serien-Tab nur, wenn es Titel dieses Typs gibt.
- Android-Validierung: 932 Unit-Tests ohne Fehler, davon einer übersprungen. Das Kompilieren und der Debug-Build laufen durch. Nicht geprüft: Fokus und Logos auf echter TV-Hardware und eine Admin-Überschreibung Ende-zu-Ende mit einem Cloud-Konto.
- Backend und Web unverändert.

## [Backend 1.0.048] - 2026-11-17

- Adminpanel, Remote Config → Kataloge: Neue Aktion „Collection: Addon-Katalog ändern“. Sie ersetzt bei Collections (Streaming-Dienste, Genres, Franchises usw.) eine eingebaute Addon-Quelle, z. B. `aio-metadata` / `movie` / `mdblist.88328`. Gewählt wird die Quelle (Typ und Katalog-ID), geändert werden die Katalog-ID (Pflicht) sowie optional Addon-ID und eine Manifest-URL, mit der die App den Katalog direkt aus diesem Addon lädt. Eingaben werden streng geprüft (ID-Zeichen, Typ in Kleinbuchstaben, Manifest nur als `https`-Link ohne Zugangsdaten und mit `manifest.json` am Ende). Die Quelle wird über ihren eingebauten Schlüssel `Typ|Katalog-ID` erkannt, nicht über die Position; eine zweite Änderung derselben Quelle passt den vorhandenen Eintrag an (`remoteAddonOverrides`, setzt wie die Listen-Änderungen `remoteManaged`). „Standard-Liste: Überschreibung entfernen“ entfernt auch diese Überschreibung. Die Liste der MDBList-Änderungen zeigt weiterhin nur MDBList-Quellen. Das wirkt erst mit einer App-Version, die `remoteAddonOverrides` auswertet (noch nicht veröffentlicht). Nicht geprüft: ob eine neue Katalog-ID im Addon tatsächlich existiert (bei Nutzern ohne das Addon bleibt die Quelle wie bisher leer).
- Adminpanel, Remote Config → Kataloge: Neue Aktionen „Franchise: Film oder Serie ergänzen“ und „Franchise: ergänzten Titel entfernen“ für die Franchise-Collections (`collection_franchise_*`, z. B. Herr der Ringe). Eingabe ist ein TMDB-Link (`https://www.themoviedb.org/tv/84773-…`) oder `tv:84773` bzw. `movie:120`; gespeichert wird `tv:84773` im Katalog-Eintrag als `remoteExtraRefs` (höchstens 30 je Collection, ohne `remoteManaged`, damit Titel und Sichtbarkeit der Collection unberührt bleiben). Die Auswahl listet die Franchises, die Details zeigen bereits ergänzte Titel mit Account-Anzahl. Die ergänzten Titel hängt die App als zusätzliche Quelle an die eingebauten an und sortiert sie wie die übrigen Titel. Das wirkt erst mit einer App-Version, die `remoteExtraRefs` auswertet (noch nicht veröffentlicht); ältere Apps ignorieren das Feld. Titelnamen zeigt das Admin nicht an, weil TMDB automatische Seitenabrufe blockiert; angezeigt wird die ID.
- Adminpanel, Remote Config → Kataloge: Neue Aktion „Veraltete Kataloge und Listen bereinigen“. Sie entfernt aus allen Accounts die Netzwerk- und Studio-Collections (`collection_network_*`, `collection_studio_*`; die App liefert sie seit dem 02.09.2026 nicht mehr aus und verwirft sie beim Start selbst) samt zugehöriger Einträge in den Ausblend-Listen sowie die ersetzte Liste `kingkearney/dc-universe` aus Collections, die noch mindestens eine andere Liste haben. Eine Collection wird nie geleert. Alle anderen Kataloge, Titel, Ausblend-Einstellungen und Überschreibungen bleiben unverändert; `remoteManaged` wird nicht gesetzt, damit die App Titel und Sichtbarkeit weiter selbst verwaltet. Vorschau mit Anzahl, Bestätigung mit „ALLE ACCOUNTS“ und Audit pro Account wie bei den anderen globalen Aktionen; eine erneute Vorschau danach zeigt 0 Änderungen.
- Eine App-Version vor 2.5.050 bzw. vor dem 02.09.2026 würde diese Einträge beim nächsten Abgleich wieder anlegen. Die aktuelle App ist nicht betroffen. Ein neuer Test deckt Entfernen, Erhalt der übrigen Kataloge, die nie leere Collection und die Wiederholung ab, ein weiterer das Ergänzen, Auflisten und Entfernen von Franchise-Titeln samt abgelehnter Eingaben, ein dritter das Ändern, Verketten, Auflisten und Zurücksetzen von Addon-Katalogen; Backend-Suite 165 von 166 Tests erfolgreich, der eine fehlschlagende (`admin-account-filter`) schlägt nur unter Windows wegen der Zeilenenden fehl. Oberfläche im Browser nicht angesehen. Keine neue Datenbankmigration; Android und Web unverändert.

## [Backend 1.0.047] - 2026-11-17

- Adminpanel, Remote Config → Standard-Kataloge: Listen heißen jetzt einheitlich „MDBList-Liste“. Die Eingabe akzeptiert wahlweise die volle URL (`https://mdblist.com/lists/user/liste`) oder den Kurzslug `user/liste` und normalisiert beides auf `user/liste`; die Anzeige verwendet immer die Kurzform. Das Zielfeld ist dadurch für Home-Reihen und Collections gleich. Die gespeicherten Formate in der App bleiben unverändert (Home-Reihen mit URL, Collections mit Slug).
- Neuer Endpunkt `GET /admin-api/global/mdblist-titles?slugs=…`: liest den Titel der MDBList-Seite (Ergebnis 24 Stunden zwischengespeichert, höchstens 5 parallele Abfragen) und zeigt in der Auswahl den Listennamen statt nur des Slugs. Nicht erreichbare Listen fallen auf den Slug zurück.
- Der Slug wird strenger geprüft: Pfadsegmente wie `../evil` werden abgelehnt (Backend und Snapshot-Prüfung). Neue Tests dafür; Backend-Suite 162 von 163 Tests erfolgreich, der eine fehlschlagende (`admin-account-filter`) schlägt nur unter Windows wegen der Zeilenenden fehl. Oberfläche im Browser nicht angesehen. Keine neue Datenbankmigration; Android und Web unverändert.

## [Backend 1.0.046] - 2026-11-17

- Adminpanel, Remote Config → Standard-Kataloge, Darstellung: Die Auswahl ist nach „Home-Reihen“ und je Collection gruppiert und zeigt kurze Werte ohne `https://mdblist.com/lists/` mit der Anzahl der Accounts. Unter der Auswahl zeigt ein Panel den gewählten Katalog mit allen vorkommenden Werten und ihrer Account-Anzahl (z. B. bei „Top 10 Movies Today“ die aktuelle und die ältere URL) und weist darauf hin, dass die Änderung alle Werte ersetzt. Im Browser nicht angesehen.
- Die Auflistung blendet Netzwerk- und Studio-Collections (`collection_network_*`, `collection_studio_*`) aus. Die App liefert sie seit dem 02.09.2026 nicht mehr aus; Accounts, die noch eines halten (z. B. `collection_network_disneyplus`), wurden zuletzt von einer alten App-Version geschrieben. Ein Test deckt das ab. Backend-Suite: 160 von 161 Tests erfolgreich; der eine fehlschlagende (`admin-account-filter`) schlägt nur unter Windows wegen der Zeilenenden fehl. Keine neue Datenbankmigration; Android und Web unverändert.

## [Backend 1.0.045] - 2026-11-17

- Adminpanel, Remote Config → Standard-Kataloge (Korrektur zu 1.0.044): Collection-Quellen wurden nach ihrer Position in der Quellenliste unterschieden. Diese Reihenfolge ist je Account und App-Version verschieden, deshalb erschienen dieselben Listen mehrfach (z. B. Harry Potter an Position 4 und 5, DC dreimal), und eine Änderung hätte bei einem Account mit anderer Reihenfolge die falsche Quelle getroffen. Quellen werden jetzt über ihren aktuellen MDBList-Slug erkannt: `set_catalog_slug` nimmt `fromSlug` und den neuen Slug und ersetzt jede passende Quelle im Katalog; jede Liste erscheint nur einmal je Katalog. Die Überschreibung steht als `remoteSlugOverrides` (bisheriger Slug → neuer Slug, bei einer zweiten Änderung wird der vorhandene Eintrag angepasst) im Katalog; das Feld `remoteCollectionSources` aus 1.0.044 entfällt und wird beim Schreiben entfernt (es wurde noch von keiner App-Version gelesen).
- Die Liste der Home-Reihen ist auf die 10 MDBList-Reihen beschränkt, die die App ausliefert (Trending Movies/Shows/Anime, Top 10 Movies/Shows, Top Movies This Week, Upcoming Movies/Series, Just Added, K-Dramas). Ältere App-Versionen hatten weitere Reihen gespeichert, die die aktuelle App nicht mehr kennt; sie erscheinen nicht mehr (eine Änderung dort hätte nichts bewirkt). Collections werden nur mit IDs `collection_*` aufgeführt. Die Auswahl zeigt zusätzlich die Katalog-ID, weil „Disney+“ als Streaming-Dienst und als Netzwerk getrennt existiert.
- Nicht editierbar bleiben Film- und Serien-Genres (TMDB-Genre-IDs) und Streaming-Dienste und weitere Collections (Addon-Katalog-IDs von `aio-metadata` bzw. Manifest-URLs); dafür ist ein späterer Schritt vorgesehen. Kommt dieselbe Liste in mehreren Katalogen vor (Disney+ als Dienst und Netzwerk, Star Wars, DC), muss sie je Katalog geändert werden. Eine App-Version, die die Überschreibungen auswertet, ist noch nicht veröffentlicht; bis dahin bleiben Änderungen für Nutzer wirkungslos. Backend-Tests in den globalen Routen: 31 von 31 erfolgreich, zusätzlich mit einem echten Snapshot-Payload auf die Auflistung geprüft; unter Windows schlägt weiter der unabhängige Test `admin-account-filter` wegen der Zeilenenden fehl. Keine neue Datenbankmigration; Android und Web unverändert.

## [Backend 1.0.044] - 2026-11-17

- Adminpanel, Dashboard: Beim Klick auf „Aktualisieren“ verschwanden kurz alle Karten. Die Versionskarten für Web und Android wurden auf „—“ zurückgesetzt, und das Geräteaktivitäts-Diagramm wurde geleert, bevor die neuen Daten da waren. Beides bleibt jetzt stehen, bis die Antwort eintrifft; das Diagramm wird in einem Schritt ersetzt (auch beim Wechsel zwischen 7 und 30 Tagen). Platzhalter erscheinen nur noch beim ersten Laden. Im Browser nicht angesehen.
- Adminpanel, Remote Config → Kataloge: Drei neue Aktionen für die in der App eingebauten MDBList-Kataloge: „Standard-Reihe: MDBList-URL ändern“ (die 11 Home-Reihen), „Standard-Collection: MDBList-Slug ändern“ (Collection-Quellen mit MDBList-Slug, z. B. die Jahrzehnte-Listen) und „Standard-Liste: Überschreibung entfernen“. Die Auswahl zeigt den aktuellen Wert und die Anzahl der Accounts, bei abweichenden Werten auch das. Neuer Endpunkt `GET /admin-api/global/default-catalogs` liest die Liste aus den vorhandenen Account-Daten (kein eigenes Verzeichnis im Backend). Vorschau, Bestätigung mit „ALLE ACCOUNTS“ und Audit pro Account wie bei den anderen globalen Aktionen. URL muss `https://mdblist.com/lists/{user}/{liste}` sein, Slug `user/liste`.
- Die Änderung steht als `remoteSourceUrl` bzw. `remoteCollectionSources` im Katalog-Eintrag des Accounts (mit `remoteManaged`). Eine App-Version, die diese Felder auswertet, ist noch nicht veröffentlicht (kommt mit einer der nächsten Android-Versionen); bis dahin bleibt die Änderung für Nutzer wirkungslos, ältere Apps ignorieren die Felder. Die Web-App wertet sie noch nicht aus. Wirkt nur für Accounts mit Cloud-Konto. „Überschreibung entfernen“ wirkt in der App erst beim nächsten Abgleich; bis dahin zeigt das Admin noch den geänderten Wert. Eine Überschreibung setzt `remoteManaged`, dadurch behält die App Titel und Sichtbarkeit dieses Katalogs.
- Nicht geprüft: ob die App `isPreinstalled` für die eingebauten Kataloge in den Cloud-Daten tatsächlich als `true` hochlädt (davon hängt ab, ob die Liste gefüllt ist), und die neue Oberfläche im Browser. 3 neue Backend-Tests (Ändern, Auflisten, Zurücksetzen, Eingabeprüfung), 160 von 161 Tests erfolgreich; der eine fehlschlagende (`admin-account-filter`) schlägt nur unter Windows wegen der Zeilenenden fehl. Keine neue Datenbankmigration; Android und Web unverändert.

## [2.6.014] - 2026-11-15

- Android-Version: `2.6.014` / Code `515`.
- Android Live TV, Standbild bei laufendem Ton (Meldung eines Nutzers im Vollbild, kann auch im Mini-Player auftreten, weil beide denselben Player nutzen): Der bestehende Wächter prüfte nur den Zustand „Puffern“; im Zustand „Bereit“ mit stehendem Bild griff nichts. Neu prüft die App einmal pro Sekunde, ob die Zahl der gerenderten Bilder steigt, solange Ton und Video laufen. Steht sie 6 Sekunden still, lädt die App den Sender neu (wie das Zappen weg und zurück), höchstens zweimal pro Sender. Ausgenommen sind Pause, Puffern, Catchup, Streams ohne Ton oder Video und Streams mit unter 5 Bildern pro Sekunde (Radio mit Standbild). Beim Auslösen schreibt die App `[IPTV] Video frozen while audio plays` mit Zähler, Codec und Auflösung ins Log. Das behebt das Symptom, nicht die Ursache: Ist die Bildfläche beim Wechsel zwischen Mini-Player und Vollbild schuld, reicht ein Neuladen möglicherweise nicht.
- Android Live TV, Messung beim Kanalwechsel: Nach jedem Wechsel schreibt die App `[IPTV-Zap] first frame … ms after prepare (ready after … ms)` mit Codec und Auflösung ins Log, um langsamen Stream-Start von langsamem Video-Start zu unterscheiden. Nur Logging, kein geändertes Verhalten. Eine Ursache für „Kanäle laden nach“ wurde noch nicht gefunden, es liegt kein Log vor; geprüft wurde, dass bei StreamNet-TV-URLs vor dem Start keine Netzwerkabfrage läuft und der Puffer nach 1 Sekunde startet. Vermutung ohne Beleg: Konten mit nur einer erlaubten Verbindung blockieren beim schnellen Zappen kurz, solange die alte Verbindung noch offen ist.
- Android-Validierung: 925 Unit-Tests ohne Fehler, davon einer übersprungen. Das Kompilieren und der Debug-Build laufen durch. Nicht geprüft: der Video-Wächter auf echter TV-Hardware (der Fehler ließ sich nicht am Emulator nachstellen; Fehlalarme sind möglich und kosten einen Neustart des Streams mit kurzem Ladekreis) und die Zap-Messung auf einem Gerät.
- Backend und Web unverändert.

## [2.6.013] - 2026-11-15

- Android-Version: `2.6.013` / Code `514`.
- Android Live TV, Netflix-Layout: Die aktive Kategorie-Pille steht beim Öffnen des Screens, nach Rückkehr aus Vollbild oder Einstellungen und beim Kategoriewechsel immer im ersten Slot (vorher nur, wenn sie gar nicht sichtbar war). Beim Verlassen der Pills-Zeile scrollt sie zur aktiven Pille zurück; beim Verlassen nach unten erst nach 450 ms, weil das gleichzeitig mit dem Sprung der Rail die Pills springen ließ. Solange eine Pille den Fokus hat, scrollt nichts zurück. Die Suche-Pille (links der ersten Kategorie) steht dabei außerhalb des Bildes und ist mit Links erreichbar.
- Android Details-Seite (TV), Scrollen zwischen Staffeln, Episoden, Besetzung usw.: Die Seite sprang statt zu scrollen (harter Schnitt, danach 96 dp Einschieben). Sie scrollt jetzt in 170 ms um die fehlende Strecke, auch nach oben (aus den zuletzt gemessenen Zeilenhöhen berechnet) und zurück zu den Action-Buttons in 220 ms. Zwei Fehler dabei gefunden und behoben: Der Scroll-Effekt hing an der Inhaltshöhe und wurde beim Ein- und Ausblenden der Logo-Kopfzeile abgebrochen und neu gestartet (Ruckeln); und die Strecke enthielt versehentlich den oberen Listenrand (12 px), sodass jede Animation 12 px zu früh endete und danach hart nachsprang. Der Frame-Verlauf wurde am Emulator mit einer Serie mit vielen Staffeln gemessen: gleichmäßig, Ende exakt bei Offset 0, keine Rückwärtsbewegung.
- Android Live TV, klassisches Layout: Bei Neuinstallationen ist „Klassisch“ der Standard. Bestandsnutzer behalten das Netflix-Layout: Beim ersten Start dieser Version wird einmalig gespeichert, ob die App frisch installiert (Klassisch) oder aktualisiert wurde (Netflix); eine ausdrücklich gespeicherte Wahl hat immer Vorrang. Die Cloud-Normalisierung nutzt denselben Standard. Ohne Wahl wird der Standard des Geräts in die Cloud exportiert, ein zweites Gerät ohne eigene Wahl kann ihn dadurch übernehmen.
- Android, neue Einstellung „Akzent-Verlauf im Hintergrund (TV)“ (Oberfläche, Standard aus): Der allgemeine TV-Hintergrund bekommt unten einen Anstieg in der Akzentfarbe, und die dunklen Verläufe der Hero-Bereiche (links und unten auf Home, Details und im IPTV-Hero) erscheinen in einem dunklen Ton der Akzentfarbe statt Schwarz. Bei aktivem „OLED Schwarzer Hintergrund“ bleibt alles schwarz. Die Einstellung wird wie OLED und Akzentfarbe per Cloud-Sync (Feld `accentGradientBackground`, per-Feld-Zeitstempel) synchronisiert; das Backend speichert den Payload ohne Feldliste, die Web-App lässt das Feld unverändert, hat aber keinen Schalter dafür.
- Android Live TV, klassisches Layout, EPG-Raster: Die Trennlinien unter der Zeitleiste und zwischen Kanalspalte und Programmbalken (45 % bzw. 78 % Deckkraft) sind auf 16 % gedämpft; die gemeinsamen Linienfarben bleiben unverändert, weil andere Layouts sie nutzen.
- Android-Validierung: 925 Unit-Tests ohne Fehler, davon einer übersprungen. Auf dem Emulator geprüft (Debug-Build): Klassisch-Standard nach Neuinstallation, Schalter „Akzent-Verlauf“ inklusive getönter Hero-Bereiche auf Home, gedämpfte EPG-Linien, Scroll-Verlauf der Details-Seite. Nicht geprüft: echte TV-Hardware, der Update-Pfad des Layout-Standards (nur per Unit-Test der Entscheidung), die Details-Seite mit aktivem Akzent-Verlauf, das 450-ms-Zurückscrollen der Pills nach „Runter“, die Wechsel zwischen den Hero-Kopfzeilen und Buttons auf den Details (die Kopfzeile erscheint weiter sofort), und die Intensität des Akzent-Verlaufs (feste Stärke). Ein gemeldetes Standbild bei laufendem Ton im Live-TV-Vollbild ist noch nicht behoben; eine Überwachung dafür wird erst nach einem Test auf dem TV nachgereicht.
- Backend: siehe Backend 1.0.043. Web unverändert.

## [Backend 1.0.043] - 2026-11-15

- Adminpanel: Globale Katalog-Aktionen (entfernen, hinzufügen, umbenennen, aktivieren) werden nicht mehr durch unbeteiligte Cloud-Pushes zwischen Vorschau und Bestätigung mit HTTP 409 („Accounts wurden zwischenzeitlich geändert“) blockiert. Bisher verglich der Server die Revisionsnummern aller Accounts; jeder Sync-Push eines beliebigen Geräts erhöhte eine davon.
- Die Vorschau bindet Katalog-Aktionen jetzt an die Account-Liste, die betroffenen Katalog-IDs je Profil, deren Sichtbarkeit und die Auflösbarkeit der Vorlage. Ändert sich einer dieser Teile, bleibt es beim 409 und die Vorschau muss neu geladen werden; kein automatisches Wiederholen. Andere globale Aktionen (Addons, Playlists) vergleichen den Inhaltsbestand der Accounts (Addon-, Playlist- und Katalog-IDs) statt der Revisionen. Host-Änderungen unverändert (seit 1.0.042).
- Speichern verwendet weiter die neuesten gesperrten Snapshots und Revisionen; andere synchronisierte Daten bleiben erhalten. Zwei neue und ein angepasster Test in `admin-global-routes.test.js` (28 Tests dort erfolgreich). In der gesamten Backend-Suite schlägt unter Windows ein Test fehl (`admin-account-filter`, Dashboard-Online-Shortcut), er schlug auch vor dieser Änderung fehl und hängt wahrscheinlich an Windows-Zeilenenden; auf Linux nicht geprüft. Keine neue Datenbankmigration; Android und Web unverändert.

## [2.6.012] - 2026-11-13

- Android-Version: `2.6.012` / Code `513`.
- Android IPTV-only-Modus, Verfügbarkeitsprüfung: `XtreamVodAvailability.contains()` durchsuchte bei jeder Anfrage alle ~23.500 Schlüssel linear und kompilierte dabei pro Aufruf zwei Regex. Das lief für die Home-Reihen hunderte Male auf dem Haupt-Thread. Jetzt baut die Klasse einmal einen Hash-Index (TMDB-ID, IMDb-ID, Titel je Medientyp) und die Regex sind vorkompiliert. Ein Zufalls-Äquivalenztest (4.000 Titel gegen die alte Einzelprüfung) sichert, dass der Index dieselben Treffer liefert.
- Android IPTV-only-Modus, Aufbau der Schlüssel: `getXtreamVodAvailability` läuft auf `Dispatchers.Default` statt auf dem Haupt-Thread, merkt sich das Ergebnis pro Katalog und ausgeschlossene Kategorien und baut es per Mutex nur einmal, auch wenn mehrere Aufrufer gleichzeitig kommen (ohne Mutex liefen zwei Aufbauten parallel und dauerten je ~3 s).
- Android IPTV-only-Modus, Startseite: Die Zusammenführung des `uiState` (inklusive der IPTV-only-Projektion) läuft mit `conflate()` und `flowOn(Dispatchers.Default)` im Hintergrund. Die Collection-Suche startet nicht mehr neu, wenn sich Katalog und Verfügbarkeit nicht geändert haben, und merkt sich das Ergebnis pro Katalog und Verfügbarkeit; fehlgeschlagene Seiten werden nicht zwischengespeichert. Dieser Teil gilt für alle Modi, nicht nur IPTV-only.
- Android IPTV-Laden: Wurde ein Ladevorgang abgebrochen (z. B. weil die Zugangsdaten gespeichert wurden), fing `runCatching` die Abbruch-Exception ab, und der abgebrochene Vorgang fiel auf den M3U-Download zurück. Der echte Xtream-Ladevorgang musste dann auf das Parsen der kompletten M3U (inklusive ~23.000 VOD-Einträgen) warten. Die Kanalliste kam dadurch erst nach ~38 s statt nach unter einer Sekunde. Die Abbruch-Exception wird jetzt weitergeworfen; der M3U-Fallback bleibt für echte Xtream-Fehler erhalten.
- Android IPTV-EPG, doppelter Ladevorgang: Der Hintergrund-Worker `IptvRefreshWorker` (20 s nach dem App-Start) hielt das EPG für veraltet, weil gerade ein Ladevorgang aus den Einstellungen lief, und startete nach dessen Ende einen kompletten zweiten (Kurz-EPG-Sweep mit 18-s-Limit, `xmltv.php`, ~25 s). Der Worker wartet jetzt auf einen laufenden Ladevorgang (`awaitRunningLoad`) und prüft danach die Frische. Der 4-Stunden-Refresh ist unverändert. Der Abbruch- und der Worker-Fix liegen im allgemeinen Ladepfad und gelten auch ohne IPTV-only-Modus.
- Android-Validierung: 923 Unit-Tests ohne Fehler, davon einer übersprungen (letzter Lauf vor dem Worker-Fix). Auf dem Emulator geprüft (Debug-Build, Logs): 0 Haupt-Thread-Stalls statt 6, abgebrochene Requests 63 → 26, Kanalliste nach dem Speichern der Zugangsdaten nach ~0,3 s statt ~38 s, nur noch ein `loadSnapshot`, ein `xmltv.php` und ein VOD-Download, Worker beendet sich nach laufendem Ladevorgang ohne Neuladen. Nicht geprüft: echte TV-Hardware (der Emulator ist schneller), Verhalten im normalen Modus ohne IPTV-only und mit reiner M3U-Playlist (Abbruch-Fix greift dort nicht, es gibt keinen Xtream-Umweg), und warum `custom_rows_ready` in einem Lauf 19 s statt 8 s brauchte (Netz oder Collection-Suche unklar). Das EPG selbst braucht weiter ~26 s im Hintergrund (18-s-Limit des Kurz-EPG, danach XMLTV); die Kanalliste ist davon unabhängig sofort da.
- Backend und Web unverändert.

## [2.6.011] - 2026-11-12

- Android-Version: `2.6.011` / Code `512`.
- Android Live TV, klassisches Layout, Doppelklick: Ein Kanal startete erst nach zwei OK-Drücken. `ChannelRow` hatte `.focusable()` direkt vor `.combinedClickable(...)`; seit dem Compose-Update (2.6.000) behandelt das zusätzliche Fokusziel den ersten Druck nur als Fokuswechsel. Dasselbe Muster wie bei den Netflix-Karten (2.6.001) und den Collection-Chips (2.6.002), diese Stelle war damals nicht geprüft worden. Das redundante `.focusable()` ist entfernt (jede Zeile hatte außerdem zwei Fokus-Stopps). Die übrigen `.focusable()`-Stellen im Live-TV-Bereich fangen OK selbst im `onKeyEvent` ab und sind nicht betroffen.
- Android Live TV, klassisches Layout, Sidebar: Die Kategorien-Sidebar wird komplett ausgeblendet (Breite 0, die EPG-Tabelle nutzt die volle Breite), sobald der Fokus in der Kanalliste oder der EPG-Tabelle liegt, und klappt mit Links oder Zurück wieder auf. OK auf eine Kategorie (eine Unterkategorie, nicht die Gruppen-Zeilen „Alle“ oder Länder) springt, sobald deren Kanäle geladen sind, in die Kanalliste. Die Breite wird ohne Animation umgeschaltet, weil eine Animation die ganze EPG-Tabelle pro Frame neu layouten würde. Der Sprung wartet 150 ms und wiederholt die Fokus-Anfrage bis zu sechsmal, bis der Fokus die Sidebar wirklich verlassen hat; schafft er es nicht, bleibt die Sidebar offen. Die Sidebar fordert sich im eingeklappten Zustand den Fokus nicht mehr zurück (das hatte sie sofort wieder aufklappen lassen). Eine zuerst getestete schmale 52-dp-Symbolleiste passte nicht zu den Zeilen-Abständen und zeigte nur den Hintergrund der aktiven Zeile als dünnen Balken, deshalb wird die Sidebar ganz ausgeblendet. Dieses Einklappen war im April 2026 schon einmal entfernt worden (Commit `8dc9a6f2`, Grund nicht dokumentiert); wer es nicht will, setzt `sidebarExpanded` in `LiveTvScreen.kt` wieder auf `!useTouchRail`.
- Android Live TV, klassisches Layout, Liste: Der laufende Kanal hat jetzt einen dauerhaften Marker (Akzentbalken links, Play-Symbol, Name in Akzentfarbe), unabhängig von der Fokus-Hervorhebung, die dem fokussierten Kanal folgt. Hoch auf dem ersten Kanal einer Kategorie springt nicht mehr in die Kategorien-Sidebar, sondern bleibt stehen; liegen vor dem Fenster noch Kanäle, werden sie nachgeladen. Das Scrollen in der EPG-Tabelle bewegt die Liste per kurzer Animation um genau die fehlende Strecke statt eine Zeile ohne Animation an den Rand zu setzen (das sah wie ein Sprung aus). Die Fokus-Anfrage läuft dabei parallel zum Scrollen (bis zu 10 Versuche statt 4), damit ein schneller OK-Druck nicht auf der Zeile davor landet.
- Android Live TV, klassisches Layout, Vorschau: Beim Kanalwechsel erschien kein Ladekreis. Der Puffer-Zustand wurde in 2.6.006 nur für die Touch-Rail an den Mini-Player weitergereicht, das klassische Layout auf TV fehlte. Die TV-Vorschau zeigt jetzt wie das Netflix-Layout 72 % Abdunklung und einen 44-dp-Ladekreis.
- Android Live TV, Netflix-Layout: Beim Runter-Druck von den Pills in die Kanal-Rail scrollt die Pills-Zeile nicht mehr automatisch auf die gewählte Kategorie zurück (diese Animation lief gleichzeitig mit dem Sprung der Rail und ließ die Pills springen). Beim Verlassen nach oben (Hero-Karte, Top-Leiste) bleibt das Zurückscrollen bestehen, weil der gewählte Pill dort für die Fokus-Anfrage komponiert sein muss. Beim Zurückkehren mit Hoch holt die Zeile den gewählten Pill wie bisher in den ersten Slot.
- Android Live TV, klassisches Layout, Optik der Kanalkachel: Die rechten Ecken sind weniger stark abgerundet (6 dp wie die Programmzellen daneben, links bleiben es 14 dp). Der laufende Kanal hat einen deutlich stärkeren Akzent-Hintergrund (Verlauf von 42 % zu 14 %; vorher nur ein schwacher Schimmer, der nur sichtbar war, solange die Zeile auch fokussiert war).
- Android-Validierung: 922 Unit-Tests ohne Fehler, davon einer übersprungen. Auf einem Gerät geprüft (vom Nutzer, Debug-Build, TV): Doppelklick behoben, Sidebar klappt zu und auf, Scrollen und der Sprung in die Kategorien sehen gut aus, die weniger abgerundeten Ecken sehen gut aus. Nicht geprüft: das vollständige Ausblenden der Sidebar (nach dem Test mit der schmalen Leiste geändert; insbesondere dass der Fokus beim Aufklappen wieder auf der gewählten Kategorie landet), der stärkere Hintergrund des laufenden Kanals, der Ladekreis in der klassischen Vorschau nach dem letzten Build, das Netflix-Pills-Verhalten über längere Zeit, Verhalten bei sehr großen Kategorien mit nachgeladenen Fenstern beim Hochscrollen, und schwache TV-Geräte (Scrollen, Breitenwechsel der EPG-Tabelle).
- Backend und Web unverändert.

## [2.6.010] - 2026-11-12

- Android-Version: `2.6.010` / Code `511`.
- Android Live TV, klassisches Layout, Doppelklick: Ein Kanal startete erst nach zwei OK-Drücken. `ChannelRow` hatte `.focusable()` direkt vor `.combinedClickable(...)`; seit dem Compose-Update (2.6.000) behandelt das zusätzliche Fokusziel den ersten Druck nur als Fokuswechsel. Dasselbe Muster wie bei den Netflix-Karten (2.6.001) und den Collection-Chips (2.6.002), diese Stelle war damals nicht geprüft worden. Das redundante `.focusable()` ist entfernt (jede Zeile hatte außerdem zwei Fokus-Stopps). Die übrigen `.focusable()`-Stellen im Live-TV-Bereich fangen OK selbst im `onKeyEvent` ab und sind nicht betroffen.
- Android Live TV, klassisches Layout, Sidebar: Die Kategorien-Sidebar wird komplett ausgeblendet (Breite 0, die EPG-Tabelle nutzt die volle Breite), sobald der Fokus in der Kanalliste oder der EPG-Tabelle liegt, und klappt mit Links oder Zurück wieder auf. OK auf eine Kategorie (eine Unterkategorie, nicht die Gruppen-Zeilen „Alle“ oder Länder) springt, sobald deren Kanäle geladen sind, in die Kanalliste. Die Breite wird ohne Animation umgeschaltet, weil eine Animation die ganze EPG-Tabelle pro Frame neu layouten würde. Der Sprung wartet 150 ms und wiederholt die Fokus-Anfrage bis zu sechsmal, bis der Fokus die Sidebar wirklich verlassen hat; schafft er es nicht, bleibt die Sidebar offen. Die Sidebar fordert sich im eingeklappten Zustand den Fokus nicht mehr zurück (das hatte sie sofort wieder aufklappen lassen). Eine zuerst getestete schmale 52-dp-Symbolleiste passte nicht zu den Zeilen-Abständen und zeigte nur den Hintergrund der aktiven Zeile als dünnen Balken, deshalb wird die Sidebar ganz ausgeblendet. Dieses Einklappen war im April 2026 schon einmal entfernt worden (Commit `8dc9a6f2`, Grund nicht dokumentiert); wer es nicht will, setzt `sidebarExpanded` in `LiveTvScreen.kt` wieder auf `!useTouchRail`.
- Android Live TV, klassisches Layout, Liste: Der laufende Kanal hat jetzt einen dauerhaften Marker (Akzentbalken links, Play-Symbol, Name in Akzentfarbe), unabhängig von der Fokus-Hervorhebung, die dem fokussierten Kanal folgt. Hoch auf dem ersten Kanal einer Kategorie springt nicht mehr in die Kategorien-Sidebar, sondern bleibt stehen; liegen vor dem Fenster noch Kanäle, werden sie nachgeladen. Das Scrollen in der EPG-Tabelle bewegt die Liste per kurzer Animation um genau die fehlende Strecke statt eine Zeile ohne Animation an den Rand zu setzen (das sah wie ein Sprung aus). Die Fokus-Anfrage läuft dabei parallel zum Scrollen (bis zu 10 Versuche statt 4), damit ein schneller OK-Druck nicht auf der Zeile davor landet.
- Android Live TV, klassisches Layout, Vorschau: Beim Kanalwechsel erschien kein Ladekreis. Der Puffer-Zustand wurde in 2.6.006 nur für die Touch-Rail an den Mini-Player weitergereicht, das klassische Layout auf TV fehlte. Die TV-Vorschau zeigt jetzt wie das Netflix-Layout 72 % Abdunklung und einen 44-dp-Ladekreis.
- Android Live TV, Netflix-Layout: Beim Runter-Druck von den Pills in die Kanal-Rail scrollt die Pills-Zeile nicht mehr automatisch auf die gewählte Kategorie zurück (diese Animation lief gleichzeitig mit dem Sprung der Rail und ließ die Pills springen). Beim Verlassen nach oben (Hero-Karte, Top-Leiste) bleibt das Zurückscrollen bestehen, weil der gewählte Pill dort für die Fokus-Anfrage komponiert sein muss. Beim Zurückkehren mit Hoch holt die Zeile den gewählten Pill wie bisher in den ersten Slot.
- Android-Validierung: 922 Unit-Tests ohne Fehler, davon einer übersprungen. Auf einem Gerät geprüft (vom Nutzer, Debug-Build, TV): Doppelklick behoben, Sidebar klappt zu und auf, Scrollen und der Sprung in die Kategorien sehen gut aus. Nicht geprüft: das vollständige Ausblenden der Sidebar (nach dem Test mit der schmalen Leiste geändert; insbesondere dass der Fokus beim Aufklappen wieder auf der gewählten Kategorie landet), der Ladekreis in der klassischen Vorschau nach dem letzten Build, das Netflix-Pills-Verhalten über längere Zeit, Verhalten bei sehr großen Kategorien mit nachgeladenen Fenstern beim Hochscrollen, und schwache TV-Geräte (Scrollen, Breitenwechsel der EPG-Tabelle).
- Backend und Web unverändert.

## [2.6.009] - 2026-11-11

- Android-Version: `2.6.009` / Code `510`.
- Android Cloud-Abgleich, zwei Geräte mit demselben Konto: Der Live-TV-Stand (letzter Kanal, Kategorie, Fokus-Zone, zuletzt gesehene Kanäle) wurde bei jeder Änderung hochgeladen, auch beim reinen Blättern durch die Senderliste. Jeder Upload löste auf dem anderen Gerät einen Abruf des gesamten Account-Stands aus (bis 1 MB), bei zwei aktiven Geräten also einen ständigen Austausch in beide Richtungen. Das Ruckeln, das ein Nutzer mit zwei Geräten gemeldet hat, passt dazu; die Ursache ist aber nicht bewiesen.
  - Kategorie- und Fokus-Zonen-Wechsel bleiben jetzt lokal (der Neustart-Wiederherstellung dient die lokale Speicherung) und gehen beim nächsten Upload aus anderem Anlass mit.
  - Ändert sich der abgespielte Kanal oder die Liste der zuletzt gesehenen Kanäle, wird nach 5 Sekunden Ruhe einmal hochgeladen. Schnelles Zappen ergibt einen Upload statt einen pro Kanal.
  - Jede Installation sendet beim Upload eine zufällige Geräte-ID (`sourceDeviceId`, das Backend lieferte das Feld schon aus, die App hat nie eine gesendet). Meldungen des Servers mit der eigenen ID werden ignoriert, die App ruft den eigenen Stand nicht erneut ab. Der 60-Sekunden-Abgleich bleibt als Auffangnetz. Im Build-Typ `selfHosted` ist der Echtzeit-Abgleich ohnehin aus.
- Android-Validierung: 922 Unit-Tests ohne Fehler, davon einer übersprungen (neu: `tvSessionNeedsCloudSync`). Auf dem Emulator (ein Gerät, Debug-Build, rund 22 Sekunden Log) geprüft: Die Geräte-ID wird gesendet und vom Server zurückgemeldet, die eigene Meldung wird erkannt (`Ignoring echo of own push`), danach folgt kein Abruf mehr. Nicht geprüft: Verhalten mit zwei Geräten, ob das gemeldete Ruckeln dadurch verschwindet, ob in dem Log durch die Senderliste geblättert wurde und die Wartezeit von 5 Sekunden.
- Bekannte Nebenwirkungen: Wird die App binnen 5 Sekunden nach einem Kanalwechsel beendet, geht diese Änderung erst mit dem nächsten Upload in die Cloud (lokal ist sie gespeichert). Ein Upload aus anderem Anlass kann auf einem anderen Gerät einen älteren Kategorie-Stand in die lokale Speicherung schreiben; die laufende Oberfläche bleibt laut Code unberührt, der Neustart könnte aber die zuvor benutzte Kategorie öffnen. Beides nicht auf einem Gerät geprüft.
- Backend und Web unverändert.

## [2.6.008] - 2026-11-10

- Android-Version: `2.6.008` / Code `509`.
- Android IPTV-VOD, Filmsuche: Filme, bei denen der Anbieter eine Sequel-Nummer im Titel führt, wurden nicht gefunden (Anbieter `Pacific Rim 2: Uprising`, TMDB `Pacific Rim: Uprising`). Der Titelvergleich akzeptiert jetzt eine Zahl mitten im Titel, die auf genau einer Seite fehlt. `The Equalizer 2` passt weiter nicht auf `The Equalizer`, `Rocky 2 Rematch` nicht auf `Rocky 3 Rematch`, `Pacific Rim (2013)` nicht auf Uprising. Gilt nur für Filme, nicht für Serien.
- Android IPTV-Cache: Der Cloud-Abgleich (lief im Log etwa alle 3 Sekunden) verwarf bei jedem Durchlauf den VOD-Katalog im Speicher, den Titelindex und den Treffer-Cache, auch wenn sich nichts geändert hatte. Die nächste Suche musste den Katalog (4,5 MB) neu lesen und den Index neu aufbauen (4 bis 5 Sekunden, auf schwachen TVs vermutlich mehr). Der Import vergleicht jetzt die Einstellungen vor und nach dem Abgleich (Playlists, URLs, Favoriten, versteckte Gruppen, Reihenfolge, Kategorie-Ausschlüsse, Zugang) und verwirft die Caches nur bei einer echten Änderung. Verschlüsselte Werte werden entschlüsselt verglichen. Bei einer Änderung verhält sich alles wie bisher.
- Android IPTV-Aktualität: Treffer-Cache, Serien-Katalog im Resolver, gefundene Episoden und Episodenlisten laufen nach 6 statt 24 Stunden ab, wie der VOD-Katalog. Live TV wird unverändert alle 4 Stunden im Hintergrund aktualisiert, der EPG-Cache bleibt bei 24 Stunden.
- Android IPTV-Aktualität: Der Zwischenspeicher der Episodenlisten im Arbeitsspeicher hatte keine Ablaufzeit (zusätzlich eine zweite Ebene darunter), eine neue Folge wäre in einer dauerhaft laufenden App erst nach einem Neustart aufgetaucht. Beide laufen jetzt ab.
- Android IPTV-Aktualität: Findet die Suche einen Film oder eine Serie nicht und ist der Katalog älter als 30 Minuten, wird er im Hintergrund neu geladen (höchstens einmal pro 30 Minuten, die laufende Suche wartet nicht). Fehlt eine Episode in einer bekannten Serie und ist deren Folgenliste älter als 30 Minuten, wird sie einmal neu geholt. Gilt nur bei eingeschaltetem IPTV-VOD, unabhängig von Streaming-Addons.
- Android Diagnose: Neue Logzeilen `[VOD] movie lookup …`, `[VOD] episode lookup …` (Ergebnis und Dauer, auch Timeouts), `[VOD] movie no match …` (mit den nächstliegenden Katalognamen), `[VOD-Cache] Lookup missed …`, `[VOD-Resolver] S…E… missing in series …` und `[IPTV] cloud import changed …`.
- Android-Validierung: 921 Unit-Tests ohne Fehler, davon einer übersprungen. Auf einem Gerät geprüft (Debug-Build, Log): Pacific Rim: Uprising wird gefunden (1 Treffer in 16 ms, vorher 0 nach 4 bis 5,5 s); bei mehreren Cloud-Abgleichen bleibt der Katalog im Speicher; ein Nicht-Treffer löst das Neuladen aus (`Primetime`, Download 3 s im Hintergrund). Nicht geprüft: dass ein neu beim Anbieter hinzugekommener Film oder eine neue Folge nach dem Neuladen auftaucht (der Katalog hatte vorher und nachher dieselbe Größe), der Pfad `S…E… missing in series` kam im Test nicht vor, und die Auswirkung des Neuladens auf schwachen TV-Geräten ist nicht gemessen.
- Backend und Web unverändert.

## [2.6.007] - 2026-11-10

- Android-Version: `2.6.007` / Code `508`.
- Android Quellensuche: IPTV-VOD-Streams fehlten manchmal in der Quellenliste, obwohl die Suche als abgeschlossen galt; erst Verlassen und erneutes Öffnen zeigte sie. Ursache: Jede Zwischenmeldung der Addons las zuerst die vorhandenen VOD-/Home-Server-Streams, wartete dann auf einen DataStore-Zugriff (`installedAddons.first()`) und schrieb danach die Liste zurück. Wurde der VOD-Lookup in diesem Fenster fertig, überschrieb die veraltete Liste seinen Stream, während der Zähler ihn schon als erledigt führte. Der DataStore-Zugriff läuft jetzt vor dem Lesen der Streams, sodass zwischen Lesen und Schreiben nichts mehr dazwischenkommt. Gilt für Filme und Serien.
- Android-Validierung: 920 Unit-Tests ohne Fehler, davon einer übersprungen. Nicht geprüft: Der Fehler ließ sich nicht gezielt nachstellen (reiner Timing-Fehler), die Behebung ist nur durch Code-Analyse und Kompilierung abgesichert. Möglich bleibt ein zweiter Auslöser: ein fehlgeschlagener oder leerer Katalog-Download ergibt still kein VOD-Ergebnis (Log: `[VOD-Cache] Downloaded 0 VOD streams`). Ebenfalls nicht geprüft: ob Streams der Plugin-Scraper durch spätere Addon-Zwischenmeldungen verworfen werden.
- Backend und Web unverändert.

## [2.6.006] - 2026-11-10

- Android-Version: `2.6.006` / Code `507`.
- Android Live TV (Mobile und Tablet): Der Miniplayer zeigte beim Streamstart und bei Zwischenpuffern keinen Ladekreis, nur Gradient und schwarzes Bild. `LiveTvScreen` kannte den Puffer-Zustand, reichte ihn aber nur an die TV-Layouts und den Vollbild-HUD weiter. `MiniPlayerRow` und `VideoCard` bekommen jetzt `isBuffering` und legen in allen drei Touch-Layouts (Phone kompakt, Phone quer, Tablet) einen Ladekreis über das Video. Das TV-Hero-Layout ist unverändert. Der Vollbild-Player für Filme und Serien (`PlayerScreen`) hat sein Lade-Overlay unabhängig vom Gerätetyp und wurde nicht angefasst.
- Android-Validierung: 920 Unit-Tests ohne Fehler, davon einer übersprungen; Staging-Build gebaut und auf dem Emulator installiert. Nicht geprüft: der Ladekreis selbst im Phone-/Tablet-Modus (kein UI-Test, nur Kompilierung), und auf echten Touch-Geräten.
- Backend und Web unverändert.

## [2.6.005] - 2026-11-08

- Android-Version: `2.6.005` / Code `506`.
- Android Live TV Fanart: Mehrere belegte Ursachen für falsche Serien- und Filmbilder behoben, jeweils mit echten TMDB-Daten nachgestellt.
  - Serien, die TMDB inzwischen anders nennt (`Hubert und Staller` heißt dort `Hubert ohne Staller`), wurden verworfen, und stattdessen erschien ein TV-Film mit passendem Titelanfang. Jetzt wird für bis zu drei Serien-Treffer, die ein Wort mit dem Titel teilen, die Aliasliste von TMDB geprüft und der Alias bei exakter Übereinstimmung akzeptiert. Der Aufruf läuft nur, wenn keine Serie zum Titel passt und die Sendung kein Film ist.
  - Die Beschreibung der Sendung konnte ein Reboot auf die Originalserie zurückziehen: Die S.W.A.T.-Folge `Entführt` (2017) nennt `Luca` und `Hondo`, beide Figuren stehen in der Übersicht der Serie von 1975. Zwei Treffer bei zwölf Wörtern gaben 58 Punkte und schlugen die Reihenfolge nach Neuheit. Schwache Beschreibungs-Treffer (unter 100 Punkten) werden jetzt ignoriert; starke entscheiden weiter zwischen Neuauflagen (Ghosts, Equalizer).
  - `Live` wurde überall im Titel gelöscht (`Live and Let Die` → `and Let Die`). Format-Tags (`Live`, `HD`, `4K`) gelten jetzt nur noch vor einem Trenner oder am Ende.
  - Zahlen, die kein Erscheinungsjahr sein können, bleiben im Titel (`Blade Runner 2049` wurde als Jahr 2049 gelesen und schloss jeden Treffer aus).
  - `Die Simpsons (Staffel 36)` hinterließ einen offenen Klammerrest `Die Simpsons (`.
  - Die Log-Zeile `Ranked ...` nennt zusätzlich die ersten drei Kandidaten und den Anfang der Beschreibung; neue Zeile `Alias match ...`.
- Android-Validierung: 920 Unit-Tests ohne Fehler, davon einer übersprungen. Der S.W.A.T.-Test scheitert ohne die Schwelle und läuft mit ihr durch. Auf dem Emulator geprüft: `Hubert und Staller` wählt jetzt die Serie statt des TV-Films, S.W.A.T. wählt die Serie von 2017 (eine andere Folge als die nachgestellte). Nicht geprüft: auf echter TV-Hardware, und wie viele weitere falsche Treffer es noch gibt. Nicht behoben: `Terra X: Die Macht der Götter` wählt die Serie `Terra X` von 1982.
- Backend und Web unverändert.

## [2.6.004] - 2026-11-08

- Android-Version: `2.6.004` / Code `505`.
- Android-Tests: Neuer Wächtertest `R8KeepRulesGuardTest`. Er scheitert, wenn eine App-Klasse mit Typparameter an Gsons `getParameterized` oder `TypeToken` übergeben wird, ohne dass `proguard-rules.pro` eine passende Keep-Regel hat (der Fehler aus 2.6.000), wenn die `XtreamDiskCache`-Regel abgeschwächt wird oder wenn ein pauschales Keep für `com.arflix.tv.**` oder `androidx.compose.**` zurückkehrt. In beide Richtungen geprüft: grün mit der Regel, rot ohne sie. Der Test liest nur Text und führt R8 nicht aus; er beweist nicht, dass jeder andere gespeicherte Typ die Minifizierung übersteht.
- Android-Build: Die Test-Tasks deklarieren `proguard-rules.pro` und `src` als Eingaben, damit der Wächter nach einer reinen Regeländerung nicht als aktuell übersprungen wird.
- Dokumentation: `PERFORMANCE.md`, Punkte 1 und 2 der offenen Liste aktualisiert.
- Android-Validierung: 915 Unit-Tests ohne Fehler, davon einer übersprungen. Auf dem Emulator mit dem minifizierten Staging-Build geprüft: Wiedergabe über ein Stremio-Addon (1080p HEVC, Start in 2,5 s) und Cloud-Sync (Push und Pull erfolgreich). Nicht geprüft: Trakt, Plugins (CloudStream, QuickJS), Discord, Telegram, die Xtream-VOD-Wiedergabe und echte TV-Hardware.
- Backend und Web unverändert.

## [2.6.003] - 2026-11-08

- Android-Version: `2.6.003` / Code `504`.
- Android-Abhängigkeiten: Bibliotheken auf die neuesten mit AGP 8.13.2 und compileSdk 36 kompatiblen Versionen angehoben: Coil `2.5.0` → `2.7.0`, Lifecycle `2.7.0` → `2.10.0`, Activity `1.10.0` → `1.12.4`, Core KTX `1.12.0` → `1.17.0`, DataStore `1.0.0` → `1.2.1`, WorkManager `2.9.0` → `2.11.2`, ProfileInstaller `1.3.1` → `1.4.1`. Unverändert bleiben Coroutines (`1.7.3`, per `force` festgehalten, Grund undokumentiert), Navigation Compose, Hilt Navigation Compose, Media3, Ktor, Retrofit, OkHttp, jsoup und Sentry.
- Dokumentation: `PERFORMANCE.md` um die TV-Performance-Arbeiten ab 2.6.000, die drei behobenen Regressionen und eine Liste der offenen Punkte ergänzt.
- Android-Validierung: 911 Unit-Tests ohne Fehler, davon einer übersprungen; beide Flavors kompilieren, der Staging-Build mit R8 baut. Auf dem Emulator geprüft: Start, Home-Reihen, Collection-Tab-Wechsel mit einem Klick, Live-TV-Sender startet mit einem Klick. Nicht geprüft: VOD-Wiedergabe, Trakt und Cloud-Sync, Plugins, Discord, Telegram und Verhaltensänderungen von Coil 2.7 über diese Bildschirme hinaus. Auf echter TV-Hardware nicht geprüft.
- Backend und Web unverändert.

## [2.6.002] - 2026-11-08

- Android-Version: `2.6.002` / Code `503`.
- Android Collections (Franchise, Studios, Streamingdienste): Fix für 2.6.000. Die Tabs `Timeline`, `Filme` und `Serien` brauchten zwei OK-Klicks, bis die Liste wechselte. Der Tab-Chip hatte zusätzlich zu `clickable` ein eigenes `focusable()`; mit dem neuen Compose-BOM fing dieses zweite Fokusziel den ersten Klick ab. Das überflüssige `focusable()` ist entfernt.
- Android-Validierung: Staging-Build auf dem Emulator geprüft: In der Netflix-Collection wechselt ein einziger OK-Druck auf `Serie` sofort die Liste von Filmen auf Serien. Die Unit-Tests wurden für diese Änderung nicht erneut ausgeführt (letzter Lauf mit 2.6.001: 911 Tests ohne Fehler). Der Timeline-Tab ist nicht geprüft (die Netflix-Collection hat keinen). Echte TV-Hardware nicht geprüft.
- Backend und Web unverändert.

## [2.6.001] - 2026-11-07

- Android-Version: `2.6.001` / Code `502`.
- Android Home: Fix für 2.6.000. Im IPTV-only-Modus fehlten alle Reihen außer den Live-TV-Reihen, weil die R8-Regeln aus 2.6.000 bei `XtreamDiskCache<T>` den Typparameter entfernten. Gson warf `requires 0 type arguments, but got 1`, die VOD-Bibliothek des Anbieters (rund 23.400 Titel) wurde nie geladen, und der Filter blendete alles aus. Eine gezielte Keep-Regel stellt das wieder her; der Bestand lädt wieder und Home, Collection-Reihen und Collection-Grid erscheinen wie zuvor, gefiltert auf den IPTV-VOD-Bestand.
- Android Home: Schlägt das Laden des IPTV-VOD-Bestands fehl oder liefert es leer, bleibt ein bereits geladener Bestand erhalten, statt alle Reihen auszublenden. Fehler und Anzahl werden mit `[IPTV-VOD]` geloggt.
- Android Live TV (Netflix-Layout): Fix für 2.6.000. Der erste OK-Klick auf eine andere Senderkarte startete den Stream nicht, erst der zweite. Die Karte hatte zusätzlich zu `combinedClickable` ein eigenes `focusable()`; mit dem neuen Compose-BOM fing dieses zweite Fokusziel den ersten Klick ab. Das überflüssige `focusable()` ist entfernt.
- Android-Validierung: Staging-Build auf dem Emulator geprüft: VOD-Bestand lädt (23.426 Einträge), Home-Reihen und Streamingdienste-Reihe erscheinen, Collection-Grid öffnet, ein Klick auf eine Senderkarte startet den Stream sofort. Nicht geprüft: Zweitklick-Verhalten auf echter TV-Hardware, VOD-Wiedergabe, Trakt/Cloud-Sync, Plugins, Discord, Telegram. Ähnliche Muster (`focusable()` plus `clickable`) in Collection-Kacheln, Skip-Intro und Varianten-Auswahl sind unverändert.
- Backend und Web unverändert.

## [2.6.000] - 2026-11-07

- Android-Version: `2.6.000` / Code `501`.
- Android-Performance (TV): Die R8-Keep-Regeln sind eingegrenzt. Die pauschalen Regeln für `androidx.compose.**` und `com.arflix.tv.**` entfallen; erhalten bleiben nur Felder und No-Arg-Konstruktoren für Gson, `domain.model` für Moshi-Reflection, WorkManager-Worker, die Discord-JNI-Bridge, Hilt-EntryPoints und die Retrofit-Regeln für R8 Full Mode. Media3 und TDLib bleiben vollständig erhalten (Reflection/JNI). Die Release-DEX schrumpft von rund 49,6 MB auf rund 27 MB.
- Android-Performance (TV): Die TV-Listen (`TvLazyRow`, `TvLazyColumn`, `TvLazyVerticalGrid`) sind durch die Standard-Lazy-Listen ersetzt, `tv-foundation` ist entfernt. Beim Fokuswechsel scrollen diese Listen jetzt minimal statt mit dem TV-Pivot; Details-Seite, Stream-Auswahl, Personen-Dialog und Collection-Grid sind betroffen.
- Android-Abhängigkeiten: Compose-BOM von `2024.06.00` auf `2026.06.01`. Neuere Versionen (`2026.08.00` und höher, Compose 1.12) verlangen AGP 9.1 und sind mit dem aktuellen AGP 8.13.2 nicht baubar. Anpassungen: `basicMarquee(repeatDelayMillis)` und `HorizontalPager(beyondViewportPageCount)`.
- Android-Home (TV): Die Scrollposition der Karten-Reihen wird über `derivedStateOf` gelesen, damit die Reihe nicht mehr bei jedem Frame der Scroll-Animation neu komponiert wird. Der Home-Hintergrund wird höchstens in 1920×1080 dekodiert (vorher volle Bildschirmgröße, auf 4K-TVs rund 33 MB pro Bild).
- Android-Validierung: 911 Unit-Tests ohne Fehler, davon einer übersprungen; Release- und Staging-Build erfolgreich. Auf dem Emulator geprüft: Start, Home-Reihen, Details-Seite, Live TV mit Video und EPG, Settings. Nicht geprüft: Collection-Grid, Suche, Mediathek, VOD-Wiedergabe, Trakt/Cloud-Sync, Plugins, Discord, Telegram. Es wurde weder Frame-Timing noch Startzeit auf echter TV-Hardware gemessen; eine Beschleunigung ist nicht belegt.
- Backend und Web unverändert.

## [2.5.099] - 2026-11-07

- Android-Version: `2.5.099` / Code `500`.
- Android-Suche: Teilbegriffe werden gefunden (`rea` → `Reacher`). TMDB matcht nur ganze Wörter, daher gleicht die Suche zusätzlich Wortanfänge (in Reihenfolge, ohne Akzente/Satzzeichen) mit einem Titelpool ab: die rund 200 beliebtesten Filme und 200 beliebtesten Serien (beim Öffnen der Suche vorgeladen, 30 Minuten gecacht) plus alle in der Sitzung geladenen Titel. Seltene Titel brauchen weiter das ganze Wort.
- Android-Suche: Reihenfolge der Ergebnisse jetzt Filme, Serien, `Suche (N)`, danach die Personenzeilen (vorher zuerst Personen).
- Android TV-Profilerstellung: Das Namensfeld zeigt den D-Pad-Fokus jetzt in Akzentfarbe (2 dp Rahmen und leichte Tönung). Zuvor lag der Fokus auf dem umschließenden Rahmen, dessen Zustand nie ausgewertet wurde, sodass das Feld unverändert grau blieb.
- Android TV-Profilerstellung: Öffnet OK die Tastatur nicht sofort, wird sie nach 350 ms erzwungen angefordert. Auf dem Emulator erschien die Tastatur bereits vorher; ob das Problem auf echter TV-Hardware behoben ist, ist nicht geprüft.
- Android TV-Avatarwahl: Die vergrößerte fokussierte Kachel ganz links in jeder Reihe wird nicht mehr am Rand angeschnitten (mehr Innenabstand der Reihen).
- Android-Validierung: 911 Unit-Tests ohne Fehler, davon einer übersprungen; Fokusdarstellung und Avatar-Beschnitt auf dem Emulator geprüft. Die Präfix-Suche ist nur per Unit-Test des Matchings und einer TMDB-Abfrage belegt, nicht in der laufenden App; Tastatur nicht auf echter TV-Hardware geprüft.
- Backend und Web unverändert.

## [Web 1.0.075] - 2026-11-07

- Web-Version: `1.0.075`.
- Webplayer Live-TV: Der Provider leitet `xyzxyz.streamnet.live` auf `216.152.154.146` um; der Proxy lehnte diesen Redirect-Host ab (`blocked ... host not allowed`), daher 502 bei App-Relay und Resolver. Die IP steht jetzt auf der Relay-Liste von Web, Resolver-Worker (`ALLOWED_MEDIA_HOSTS`, wirkt erst nach dessen Deployment) und Audio-Transcode-Standard. Wer `STREAMNET_AUDIO_TRANSCODE_HOSTS` selbst setzt, muss die IP dort ebenfalls ergänzen. Die Prüfung auf öffentliche Adressen bleibt unverändert.
- Tests: 115 Web- und 8 Worker-Tests ohne Fehler. Kein Test gegen echte Kanäle.
- Backend und Android unverändert.

## [Web 1.0.074] - 2026-11-07

- Web-Version: `1.0.074`.
- Webplayer-Proxy: Ein 502 enthält jetzt einen unkritischen Grund (`blocked`, `redirect`, `upstream`, `unknown`) und ggf. den Netzwerkcode (z. B. `ECONNREFUSED`). Serverseitig steht eine Zeile `[proxy] <Grund> host=<Hostname>` im Log, nie Pfad, Token oder Zugangsdaten. Hintergrund: Bei Live-Streams scheitern App-Relay und Resolver mit 502, ohne dass die Ursache erkennbar war. Das Verhalten der Anfragen ändert sich nicht.
- Backend und Android unverändert.

## [2.5.098] - 2026-11-06

- Android-Version: `2.5.098` / Code `499`.
- Android TV-Klickton: OK/Enter spielen jetzt den Systemklick (einmal pro Druck). Im Player und im Live-TV-Vollbild klickt nur OK; sobald dort ein Menü (Quellen, Untertitel/Audio, Schnelleinstellungen, Nächste Episode; im Live-TV Guide, Quick-Zap, Einstellungen) offen ist, klingt auch die Navigation. Beschreibung der Einstellung angepasst.
- Android Live-TV (Netflix-Layout): Senderleiste und Kategorie-Pills verhalten sich wie die Home-Rails. Die fokussierte Karte sitzt im ersten Slot, die vorige lugt links aus dem Rand heraus, rechts laufen weitere Karten bis zum Bildschirmrand. Zuvor wurde die Leiste hart an 16 dp beschnitten und nur minimal gescrollt.
- Android-Validierung: 906 Unit-Tests ohne Fehler, davon einer übersprungen; Debug-APK gebaut. Rail-Verhalten nur auf dem Emulator geprüft, nicht auf echter TV-Hardware; der Klickton ist nicht hörbar geprüft.
- Backend und Web unverändert.

## [2.5.097] - 2026-11-05

- Android-Version: `2.5.097` / Code `498`.
- IPTV-User-Agent beginnt jetzt mit `StreamNet/2.5.097`, gefolgt von `VLC/3.0.20 LibVLC/3.0.20`. Die App-Version wird automatisch aus der jeweiligen Build-Version übernommen.
- Android-Unit-Tests erfolgreich.

## [Backend 1.0.042] - 2026-11-05

- Adminpanel: Globale Host-Änderungen werden nicht mehr durch unbeteiligte Cloud-Pushes oder Ablaufprüfungen zwischen Vorschau und Bestätigung mit HTTP 409 blockiert.
- Die Vorschau bindet Host und Playlist-ID an den Account-/Profilbestand, die betroffenen Playlists und die serverseitige Host-Vorgabe. Relevante Änderungen erfordern weiterhin eine neue Vorschau; kein automatisches Wiederholen. Andere globale Aktionen behalten ihre bisherige Konfliktprüfung.
- Speichern verwendet die neuesten gesperrten Snapshots und Revisionen; andere synchronisierte Daten bleiben erhalten. 94 gezielte Backend-Tests erfolgreich. Keine neue Datenbankmigration; Android und Web unverändert.

## [Backend 1.0.041] - 2026-11-05

- Adminpanel: Leere StreamNet-TV-Platzhalter blockieren globale und einzelne Host-Änderungen nicht mehr mit HTTP 400. Sie erhalten nur den Host-Override für die spätere Anmeldung; Zugangsdaten, Aktivierung und Optionen bleiben unverändert.
- Der Override bleibt bei späteren Geräte-Pushes erhalten und wird bei der Anmeldung auf die neuen Zugangsdaten angewendet. Fehlerhafte, nichtleere Xtream-Einträge brechen die Aktion weiterhin ausdrücklich ab.
- 81 gezielte Backend-Tests erfolgreich, einschließlich Vorschau, Speichern und Synchronisierung. Keine neue Datenbankmigration.

## [2.5.096] - 2026-11-05

- Android-Version: `2.5.096` / Code `497`.
- Streamnet TV HOST override.

## [2.5.095] - 2026-11-03

- Android-Version: `2.5.095` / Code `496`.
- Android TV: Der Beschreibungsdialog (`Mehr lesen`) setzt den Fokus beim Öffnen auf `Schließen`; Zurück schließt, Hoch/Runter scrollt den Text. Der Dialog ist jetzt ein eigenes Layout statt `AlertDialog`; Touch-Bedienung, Poster-Fallback und 8-Zeilen-Grenze bleiben durch Instrumentationstests abgedeckt.
- Android TV: Der fokussierte `Schließen`-Button hat einen 1,5 dp breiten Rahmen in Akzentfarbe (statt 1 dp); Füllung und Textfarbe bleiben unverändert.
- Android-Validierung: 903 Unit-Tests ohne Fehler, davon einer übersprungen; `DetailsSummaryTest` auf dem Emulator bestanden (Fokus auf `Schließen` geprüft); keine Prüfung auf echter TV-Hardware.
- Backend und Web unverändert.

## [Web 1.0.073] - 2026-11-03

- Web-Version: `1.0.073`.
- Webplayer Live-TV: Alle Subdomains von `streamnet.live` (z. B. Panel-Alias und Load-Balancer `lb1`) werden als StreamNet-Quelle erkannt und laufen über das App-Relay mit umgeschriebenen Segmenten. Zuvor wurde ein unbekannter Panelhost als Fremdanbieter behandelt (`rewrite=direct`), die Segmente gingen direkt an den Load-Balancer und scheiterten an CORS. `web` und `resolve` sowie Fremddomains bleiben ausgeschlossen; DNS-/Redirect-Prüfung unverändert.
- Audio-Transcode-Fallback und Resolver-Worker akzeptieren dieselben StreamNet-Subdomains (Worker-Änderung wirkt erst nach dessen separatem Deployment).
- Tests: Hostprüfung im Web und im Worker, 115 Web- und 8 Worker-Tests ohne Fehler. Kein Test gegen echte Kanäle.
- Android und Backend unverändert.

## [2.5.094] - 2026-11-02

- Android-Version: `2.5.094` / Code `495`.
- Android: Gleichzeitige TMDB-Logoabrufe teilen sich eine laufende Anfrage; Logo-Cache und vorgewärmte Suchlogos sind nach Inhaltssprache getrennt. Netzwerkfehler bleiben erneut abrufbar, die Fehlerbehandlung gilt weiterhin je Aufrufer.
- Android-Home: Fokus-Prefetch überspringt Live-TV-/Collection-Einträge; der objektbasierte Logoabruf schützt zusätzlich vor internen Hash-IDs als TMDB-IDs. Zwei Regressionstests decken die beobachteten Fehlanfragen und reguläre Serien ab.
- Android Live-TV: Guide-, Interaktions- und Playeraufbau in getrennte Composable-Kompilierungseinheiten aufgeteilt; Hauptmethode von 22.322 auf 4.260 DEX-Einheiten verkleinert. Im Emulator erfolgreich JIT-kompiliert statt wiederholt wegen der Instruktionsgrenze abgewiesen. Sechs Einstellungsabonnements zu einem profilbezogenen Flow zusammengeführt; gleiche Schlüssel, Defaults und Lifecycle-Bindung.
- Android Live-TV-Artwork: Beschreibungswertung nach dem Anteil unterscheidender Treffer an der EPG-Beschreibung gewichtet, damit wenige gemeinsame Themenwörter nicht allein die Serienzuordnung überstimmen. `For All Mankind` wird im geprüften Emulator-Fall als Serie von 2019 statt Dokumentarfilm erkannt; Gegenbeispiele für Equalizer und Ghosts bleiben getestet.
- Android Live-TV-Artwork: Punktierte Initialwörter wie `S.W.A.T.`/`SWAT`, `N.C.I.S.`/`NCIS` und `A.I.`/`AI` vor der Artikelbereinigung vereinheitlicht. Schreibvarianten, Film, ältere Serie und Spin-off bleiben durch Regressionstests getrennt; der konkret gemeldete S.W.A.T.-Fehlgriff ist im verfügbaren Laufzeitlog noch nicht enthalten.
- Android Live-TV-Videovorschau: Schwarze Ladeabdeckung mit zentriertem Senderlogo statt Farbverlauf, bis das erste Videobild gerendert wird. Ladeanzeige und Übergang zum Stream bleiben erhalten.
- Android-Validierung: 903 Tests ohne Fehler, davon einer übersprungen; Debug-APK erfolgreich gebaut. Live-TV-/EPG-Laufzeittest separat vom Initialwort- und Ladefarben-Fix; kein gemessener FPS-Vergleich und keine Prüfung auf echter TV-Hardware. Details: [Performance-Prüfung](PERFORMANCE.md).
- Backend und Web unverändert.

## [Backend 1.0.040] - 2026-11-02

- Dashboard: Unabhängige Übersichtsabfragen starten parallel zur Statistikabfrage. Zähler und Authentifizierung unverändert; die angezeigte Datenbankzeit umfasst alle vier Übersichtsabfragen.
- Container: Laufzeitbenutzer auf UID/GID `1000:1000` umgestellt. Vor Serverumstellung müssen vorhandene Host-Logdateien für diesen Benutzer schreibbar sein; PostgreSQL-Rechte bleiben unverändert. Anleitung im Backend-README.
- Lesbare Logs verwenden `Europe/Berlin` samt Zeitzonendaten und automatischer Sommer-/Winterzeit. Datenbank- und Sync-Zeitstempel unverändert.
- Keine neue Datenbankmigration. Backend 139/140 Tests erfolgreich; ausschließlich der bekannte Windows-/CRLF-Admin-Filter-Test schlägt fehl. Android unverändert.

## [Web 1.0.072] - 2026-11-02

- Identische laufende TMDB-Anfragen werden vor dem Parallelitätslimit zusammengeführt. Parameterreihenfolge und führende Pfad-Slashes erzeugen keine Doppelabrufe; verschiedene Sprachen und API-Keys bleiben getrennt. Keine zusätzliche dauerhafte Ergebnisspeicherung; Fehler bleiben erneut abrufbar.
- 114 Webtests und Produktionsbuild erfolgreich. Keine Android-Veröffentlichung.

## [2.5.093] - 2026-11-02

- Android-Version: `2.5.093` / Code `494`.
- Android-Quellenlisten: IPTV-VOD zuerst, danach Smart Play, anschließend Add-on-Reihenfolge. StreamNet NZB wird auch über die aktuelle Manifest-ID erkannt; reguläre NZB-Quellen behalten die vom Add-on gelieferte Reihenfolge statt einer lokalen Qualitäts-/Größensortierung. Gilt für Details und Quellenwechsel im Player; automatisches Abspielen überspringt Smart Play weiterhin.
- 22 gezielte Quellenreihenfolge-, Identitäts- und Autoplay-Tests erfolgreich.
- Backend und Web unverändert.

## [Backend 1.0.039] - 2026-11-02

- Backend: Admin-Host-Overrides für StreamNet TV bleiben bei späteren Geräte-Pushes erhalten, auch wenn eine Ablaufprüfung oder Playlist-Änderung einen neueren Listen-Zeitstempel erzeugt. Zugangsdaten und Optionen bleiben synchronisierbar. Explizites Zurücksetzen wird gegen veraltete Geräte geschützt; vorhandene Overrides werden ohne Datenbankmigration übernommen.
- 137 Backend-Tests erfolgreich; ein bestehender Admin-Filter-Test scheitert unter Windows an CRLF-Zeilenenden und bleibt unverändert.
- Keine neue Datenbankmigration. Android und Web unverändert.

## [2.5.092] - 2026-11-02

- Android-Version: `2.5.092` / Code `493`.
- Android Live-TV: Die EPG-Beschreibung fließt auf Home und in beiden Live-TV-Layouts in die gemeinsame Auswahl von Hintergrundbild und Logo ein. Mehrere unterscheidende Begriffe aus deutschen und englischen TMDB-Beschreibungen helfen bei gleichnamigen Filmen und Serien (z. B. Ghosts und Equalizer). Caches trennen unterschiedliche Sendungsbeschreibungen; ohne brauchbare Hinweise bleibt die bisherige Schätzung erhalten.
- Android Live-TV: Folgenangaben im EPG-Titel priorisieren Serien auch bei langen Sendeplätzen. Gleichnamige Serien werden nach Originaltitel und Originalsprache gruppiert, damit ein neueres lokales Remake nicht allein durch sein Startjahr gewinnt. Hintergrundbilder und Logos verwenden dieselbe Zuordnung; unsichere Treffer bleiben bestmöglich geschätzt.
- Android: Franchise-Filme und -Serien werden nach Veröffentlichungsdatum absteigend sortiert (neueste zuerst), Serien nach Erstausstrahlung. Timeline-Reihenfolgen bleiben unverändert; fehlende Datumsangaben stehen weiterhin am Ende.
- Android-Details: Beschreibungsdialog mit Film-/Serientitel und kleinem Poster; Symbol als Ersatz bei fehlendem oder nicht ladbarem Poster.
- Android-Details: Beschreibungsdialog und Mehr-lesen-Hinweis mit Profil-Akzenten, Titel-/Poster-Kopfbereich und neutral lesbarem Schließen-Button samt TV-Fokuszustand. Nur der Mehr-lesen-Hinweis wird bei Fokus hervorgehoben, nicht der gesamte Textblock.
- Android-Details: Beschreibung auf acht Zeilen begrenzen; bei Überlauf vollständigen Text per Touch oder TV-D-Pad in einem scrollbaren Dialog öffnen.
- Backend und Web unverändert.

## [Backend 1.0.038] - 2026-11-01

- Admin-Dashboard: Der Snapshot im Account-Detail ist jetzt ein durchsuchbarer, einklappbarer Baum mit Bereichs-Chips samt Anzahl, Namen und Typ der Listeneinträge, Trefferhervorhebung, „Alles auf-/zuklappen“ und farbigem `REDACTED`-Badge. „Rohes JSON“, Kopieren und Bearbeiten bleiben erhalten.
- Admin-Snapshot-Bearbeitung: Änderungen an Katalogen und den versteckten Katalog-Listen eines Profils setzen dessen `catalogsUpdatedAtByProfile`-Zeitstempel, damit Geräte sie beim nächsten Cloud-Pull übernehmen. Watchlist und Profilliste bleiben unverändert.
- Admin-Vorschau (`npm run preview:admin`) liefert realistische Demo-Snapshots. Drei neue Backend-Tests und drei Tests für die Snapshot-Ansicht erfolgreich; Asset-Version auf 1.0.038 angehoben.
- Keine neue Datenbankmigration. Migration 013 bleibt erforderlich; Android und Web unverändert.

## [2.5.091] - 2026-11-01

- Android-Version: `2.5.091` / Code `492`.
- Android: Wiedergabestand wird nach „Intro/Recap/Credits überspringen“ und generell wieder zuverlässig in die Cloud übernommen. Der Schutz gegen veraltete Pushes hat zuvor eigene frühere Speicherungen derselben Sitzung als Fremdschreibzugriff gewertet und alle weiteren Cloud-Speicherungen, auch die beim Verlassen, verworfen.
- Android: Zeitstempelvergleich für Fortsetzen (Details und Player) und der Schutz gegen veraltete Pushes berücksichtigen die geschätzte Abweichung zwischen Geräte- und Serveruhr.
- Fünf neue Unit-Tests für Zeitstempel- und Stale-Push-Logik erfolgreich; nicht auf einem Gerät geprüft.
- Backend und Web unverändert.

## [2.5.090] - 2026-10-31

- Android-Version: `2.5.090` / Code `491`.
- Android-TV: Android-Systemton bei D-Pad-Navigation, standardmäßig aktiviert und unter Darstellung gerätelokal abschaltbar. Kein Ton bei Touch-Bedienung oder Player-Steuerung; schnelle Wiederholungen werden begrenzt. System-Soundeffekte müssen am Gerät aktiviert sein.
- Navigationston-Einstellung wird nicht in die Cloud synchronisiert. Neun gezielte Unit-Tests und ein Systemton-Instrumentierungstest erfolgreich.
- Backend und Web unverändert.

## [2.5.089] - 2026-10-30

- Android-Version: `2.5.089` / Code `490`.
- Android-TV-Startseite: Home-Hero an der tatsächlichen CW-Rail-Position ausrichten; bei wenig Platz Synopsis dynamisch kürzen, damit sie weder Rail noch Navigation überlappt.
- Android-TV: Hero auf Home und Details ohne zusätzlichen Abstand unterhalb der sichtbaren Topbar (82 dp) beginnen lassen; Beschreibung und Buttons folgen mit unveränderten internen Abständen.
- 14 gezielte Layout-Regressionstests erfolgreich; Darstellung auf dem betroffenen TV noch gegenprüfen.
- Backend und Web unverändert.

## [2.5.088] - 2026-10-30

- Android-Version: `2.5.088` / Code `489`.
- Android-TV-Startseite: Hero-Inhalt dynamisch messen und unterhalb des Navigations-/Profilbereichs halten, auch wenn mehr Metadaten-Badges umbrechen.
- Android Touch-Dialog „App schließen?“: Text des umrandeten Schließen-Buttons in kontrastreichem neutralem Weiß statt nahezu schwarzem Text.
- Layout-Regressionstests und drei Touch-/D-Pad-Dialogtests erfolgreich.
- Backend und Web unverändert.

## [2.5.087] - 2026-10-30

- Android-Version: `2.5.087` / Code `488`.
- Android-Startseite: Release-Datum, Laufdauer, FSK und Budget im Hero als kompakte dunkle Badges mit dezentem Akzentrahmen; Metadaten umbrechen bei Platzmangel. Anbieterlogo, IMDb und Profil-Sichtbarkeitseinstellungen bleiben erhalten.
- Android-Detailscreens: Gleiche Metadaten-Badges auf TV, Smartphone und Tablet; auf schmalen Displays mit Zeilenumbruch statt horizontalem Scrollen. FSK und Film-Budget berücksichtigen weiterhin die Profil-Einstellungen.
- Android: Genre ebenfalls als Badge; Reihenfolge auf Home und in Details: Genre, Release-Datum, Laufdauer.
- Android-Home: Genre-IDs beim Nachladen und aus dem Detail-Cache übernehmen und bei Katalog-Aktualisierungen erhalten, damit das Genre-Badge auch bei unvollständigen Katalogeinträgen erscheint.
- Android: IMDb-Rating im Home-Hero und Detailkopf mit Badge nur um die Zahl; IMDb-Logo bleibt separat.
- Android-Home: Bereits geladene Hero-Metadaten bei Katalog- und Gesehen-Refresh erhalten; unvollständige CW-Zwischenstände und Platzhalterwerte lassen Badges nicht mehr kurz verschwinden.
- 60 gezielte Home-/CW-Regressionstests und sieben Metadaten-UI-Tests im Emulator erfolgreich; keine FPS-Messung auf einem echten Gerät.
- Backend und Web unverändert.

## [2.5.086] - 2026-10-30

- Android-Version: `2.5.086` / Code `487`.
- Android: „App schließen?“-Dialog verwendet auf Smartphone/Tablet touchfähige Material-Buttons mit 48-dp-Tippflächen; TV-Fokus und D-Pad-Bedienung bleiben erhalten.
- Android: Beim Zurückgehen aus dem Player nur noch auf die lokale Fortschritts-/Gesehen-Sicherung warten. History-, Tracking-, Cloud- und Launcher-Sync laufen geordnet außerhalb des Player-Lebenszyklus weiter; Profil-/Accountwechsel brechen alte Aufträge ab. Doppelte finale Speicherung und doppelte Cloud-Pushes vermieden; automatische Folgenwechsel behalten die vollständige Speicherbarriere.
- Fortsetzen berücksichtigt neuere lokale Zeitstempel statt einen älteren Cloud-Stand nach Zurückspulen zu bevorzugen. Verzögerte Nächste-Folge-Einträge überschreiben keine neueren lokalen Wiedergabestände.
- Debug-Build, 52 gezielte Playback-/History-/Fortsetzen-Tests und drei Touch-/D-Pad-Tests im Emulator erfolgreich. Player-Rückkehrzeit noch nicht auf einem echten Gerät gemessen.
- Backend und Web unverändert.

## [2.5.085] - 2026-10-30

- Android-Version: `2.5.085` / Code `486`.
- Android-Quellensuche: Größenparser verwechselt Bitraten wie „9.4 Mbps“ nicht mehr mit „9.4 MB“. Tatsächliche Paketgrößen wie „7.79 GB“ werden für Quellen-Badge, Sortierung und Player übernommen; Player-Fallback ebenfalls gegen Bitraten abgesichert.
- Sechs gezielte Metadaten-/Größenparser-Tests erfolgreich. Backend und Web unverändert.

## [Backend 1.0.037] - 2026-10-30

- Erneute Veröffentlichung mit aktualisierter Paket-, Sidebar- und Asset-Version; keine funktionalen Änderungen gegenüber Backend 1.0.036.
- Keine neue Datenbankmigration. Migration 013 bleibt erforderlich; Android und Web unverändert.

## [Backend 1.0.036] - 2026-10-30

- Geräteaktivitätsdiagramm startet wieder mit 7 Tagen; 30 Tage bleiben auswählbar.
- Technischen Erklärungstext unter dem Diagrammtitel entfernt. Tageszählung und UTC-Zeitzone unverändert.
- Keine neue Migration; Migration 013 aus Backend 1.0.035 bleibt erforderlich. Android und Web unverändert.

## [Backend 1.0.035] - 2026-10-30

- Backend-Admin: Balkendiagramm „Aktive Geräte pro Tag“ mit 7-/30-Tage-Auswahl, UTC-Tagesgrenzen und ausdrücklich markierter Demo-Vorschau. Migration 013 speichert pro Account, Installation und Tag einen Eintrag atomar mit dem Heartbeat; keine rückwirkend erfundenen Statistiken. Fehler- und Leerzustände sowie mobil horizontal scrollbar.
- Standardansicht des Diagramms: 30 Tage. Der heutige Tag ist noch unvollständig; die Werte zeigen täglich aktive Installationen, nicht gleichzeitig online befindliche Geräte.
- Mobile Navigation bis 720 Pixel über einen goldenen Hamburger-Button ein-/ausklappbar. Menüauswahl, Escape und Wechsel des Breakpoints schließen das Menü; Desktop-Sidebar bleibt sichtbar.
- Dashboard-Ergebnisse als abgesetzte Badges mit einheitlichen Abständen; erfolgreiche API-/Datenbankverbindung grün mit Statuspunkt. Sidebar-Versionsanzeige und Asset-Cache-Version aktualisiert.
- Deployment: Migration `013_device_activity_daily.sql` mit dem neuen Image vor dem Start des aktualisierten Backends anwenden. Android und Web unverändert.

## [2.5.084] - 2026-10-29

- Android-Version: `2.5.084` / Code `485`.
- Android Cloud-Anmeldung: QR-Hinweis auf „Scanne den QR-Code“ gekürzt. Pairing-Status wird in der aktuellen UI-Sprache aufgelöst statt vorab mit dem Anwendungskontext. QR-Größe berücksichtigt den verfügbaren Platz für Hinweis, Code und Wartestatus; bei sehr kleinen Ansichten bleibt das Panel scrollbar.
- Android-Kompilierung und vier gezielte Pairing-/Lokalisierungstests erfolgreich; noch nicht auf einem echten TV geprüft. Backend und Web unverändert.

## [2.5.083] - 2026-10-29

- Android-Version: `2.5.083` / Code `484`.
- Android-TV-/Google-TV-Launcher: Weiteransehen-Veröffentlichung synchronisiert, vorhandene Einträge anhand stabiler IDs aktualisiert und doppelte/veraltete Einträge beim Refresh bereinigt, statt bei jeder Aktualisierung alles neu anzulegen.
- Reihenfolge der systemweiten Watch-Next-Einträge durch einen gemeinsamen Zeitstempel mit absteigender Priorität korrigiert; doppelte Quelldaten werden vor dem Veröffentlichungslimit entfernt.
- Landschaftsbilder mit relativen TMDB-Pfaden korrekt aufgelöst. Fortsetzen-/Folgentexte verwenden dieselbe Aufbereitung wie die App; Fortschrittsdaten auch für die eigene Launcher-Reihe, nächste Folgen ohne falsche Abspielposition.
- Android-Kompilierung und 13 gezielte Launcher-/Weiteransehen-Tests erfolgreich. Darstellung und endgültige Sortierung bleiben launcherabhängig; noch nicht auf einer echten TV-Box geprüft.

## [Backend 1.0.034] - 2026-10-29

- Geräteübersicht zeigt nur Geräte mit Live-Heartbeat; alte App-Start-Einträge und Login-Sessions bleiben gespeichert, sind aber ausgeblendet. Geräteart, Plattform, Profil, Version und Event als vertikal ausgerichtete Badges; Installations-IDs und Aktionsspalte entfernt.
- Account-Aktionen auf „Alle Sitzungen abmelden“ und „Konto löschen“ reduziert. Bereinigungen unter „Erweitert“ mit Hinweis auf mögliche Login-Widerrufe; Aufklapp- und Gerätehistorie-Buttons im goldenen Theme.
- Dashboard: „Gesehen-Markierungen“ berücksichtigt Filme und einzelne Folgen sowohl aus Cloud-Snapshots als auch aus der separaten Watch-State-Tabelle, ohne Doppelzählung pro Account und Profil. Technische Sync-Daten zählen nicht mehr mit; funktioniert auch ohne Trakt.
- „Geräte online“ aktiviert den Account-Filter jetzt immer, statt ihn beim erneuten Aufruf auszuschalten. Veraltete Account-Antworten dürfen neuere Such-, Seiten- oder Filterergebnisse nicht mehr überschreiben.
- Keine neue Datenbankmigration erforderlich; bestehende Migration 012 für Live-Präsenz bleibt Voraussetzung. Android- und Web-Versionen unverändert.

## [2.5.082] - 2026-10-29

- Android-Version: `2.5.082` / Code `483`.
- Authentifizierter Live-Gerätestatus: Heartbeat alle 30 Sekunden, solange die App im Vordergrund und der Account angemeldet ist. Verwendet die bestehende Installations-ID unabhängig von Diagnose-Analytics; Hintergrundwechsel und Abmelden beenden laufende Meldungen.
- Android TV Live-TV-Vollbild: D-Pad Hoch/Runter schaltet bereits beim ersten Druck zum vorherigen/nächsten Sender, auch bei sichtbarer Player-Leiste. OK/Enter öffnet das ausgeblendete Overlay und bedient darin das fokussierte Element. Senderliste, EPG und Einstellungen behalten ihre Navigation.
- Voraussetzung für den Live-Gerätestatus: Backend 1.0.033 mit Datenbankmigration 012. Android-Kompilierung und gezielte Heartbeat-/TV-Steuerungstests erfolgreich; D-Pad-Verhalten noch nicht auf einem echten TV geprüft.

## [Backend 1.0.033] - 2026-10-29

- Authentifizierter Heartbeat-Endpunkt und neue Migration `012_device_presence.sql`: eine aktualisierte Präsenzzeile je Account und Installation statt fortlaufender Analytics-Events. Account-Identität stammt ausschließlich aus dem geprüften Access-Token, Zeitstempel vom Server.
- Dashboard, Account-Filter und Gerätedetails erkennen Online-Präsenz anhand der letzten 90 Sekunden. Sichtbare Admin-Seiten aktualisieren den Status alle 15 Sekunden, ohne offene Account-Editoren zurückzusetzen. Alte App-Start-Events und gültige Logins sind kein Online-Nachweis.
- Gerätehistorie zeigt zunächst den neuesten Eintrag je Plattform, Gerätetyp und Eintragsart. Ältere Einträge lassen sich über einen abgesetzten Button einblenden. Geräteübersicht oberhalb der Remote-Steuerung; verständliche Event-Namen und Audit-Profilnamen statt reiner IDs.
- Remote Config in Playlists, Add-ons und Kataloge aufgeteilt, mit getrennten Karten für Aktion, Einstellungen, Bestätigung und Geltungsbereich. Einzelne Accounts verwenden denselben Aufbau für ihre vorhandenen Playlist-/Add-on-Aktionen; der Snapshot-Editor steht separat darunter.
- Geräteentfernung und Offline-Bereinigung berücksichtigen Präsenzdaten; Account-Löschung entfernt sie per Cascade. Lokale Fake-Daten-Vorschau um Account-Details und globale Bestandsdaten erweitert.
- Deployment: Migration 012 vor den aktualisierten Clients anwenden. Ohne aktualisierte Android-/Web-Clients wird kein Live-Status gemeldet; nach Verbindungsabbruch dauert die Offline-Anzeige etwa 90–105 Sekunden.

## [Web 1.0.071] - 2026-10-29

- Authentifizierter Geräte-Heartbeat alle 30 Sekunden bei sichtbarem, angemeldetem Webplayer. Meldet die tatsächliche Web-Version und das gewählte Profil mit persistenter Browser-Installations-ID über den bestehenden Backend-Proxy.
- Versteckte Tabs, Abmelden und Unmount stoppen laufende Meldungen; Rückkehr in den sichtbaren Tab löst sofort einen neuen Heartbeat aus. Account-Wechsel, Abbruch und schnelle Sichtbarkeitswechsel sind abgesichert.
- Voraussetzung: Backend 1.0.033 mit Migration 012; Status ist unabhängig von Diagnose-Analytics und wird nach 90 Sekunden ohne Meldung offline.

## [Backend 1.0.032] - 2026-10-29

- Dashboard: Versionsübersicht an erster Stelle. Backend- und Web-Karten öffnen den passenden Changelog-Eintrag, die Android-Karte die Release-Notizen der angezeigten Version.
- Aktualisierungszeit und Refresh-Button in eine eigene Kopfzeile innerhalb der äußeren Dashboard-Karte verschoben, mit Titel und Beschreibung links sowie responsiven Bedienelementen rechts.
- Separaten Button zur Live-Versionsprüfung, Repository-Link und doppelte Versionszusammenfassung entfernt. Versionsabfragen bleiben beim Öffnen und über „Aktualisieren“ aktiv; Quellen und Fehler stehen direkt in den Karten.
- Android-Geräteversionsübersicht einschließlich ihrer Datenbankabfrage entfernt. Die veröffentlichte Android-Version bleibt erhalten.

## [Backend 1.0.031] - 2026-10-29

- Versionskarten ohne feste Web-/Android-Referenzwerte: Live-Abfrage des Webplayers unter web.streamnet.live und der zuletzt veröffentlichten Android-APK auf GitHub. Quellen werden automatisch beim Laden und manuell geprüft; Fehler werden pro Komponente angezeigt, ohne auf erfundene Versionsstände zurückzufallen.
- Android-Geräteversionen separat nach Version, Build und Verteilung mit Installationsanzahl und letzter Meldung innerhalb von 30 Tagen. Gemeldete Versionen sind kein Nachweis für aktuelle Online-Präsenz.
- Cloud-Schema-Karte entfernt; Backend, Web und Android nutzen drei Spalten. Speicherwerte mit passenden Einheiten und deutschem Dezimalkomma; Labels in den drei Dashboard-Infoboxen in Akzentfarbe.
- Verständliche deutsche Operationsnamen in Dashboard, Audit-Protokoll und Account-Details; globale Aktionen bleiben als solche gekennzeichnet.

## [Web 1.0.070] - 2026-10-29

- Neuer öffentlicher, nicht gecachter Endpunkt GET /api/version meldet die tatsächlich deployte Web-Paketversion und den optionalen öffentlichen Build-Zeitstempel. Ermöglicht die Live-Versionsanzeige im Backend-Admin-Dashboard.

## [Backend 1.0.030] - 2026-10-29

- Admin-Dashboard: Zusätzliche Systeminformationen mit Backend-Erreichbarkeit, Laufzeit, Datenbank-Abfragezeit, Node.js und Plattform; Cloud-Zähler für Profile, Wiedergabeverlauf, Wiedergabestände, neue Accounts und zuletzt aktualisierte Snapshots.
- Speicherübersicht mit Datenbankgröße, Prozess-RAM, JS-Heap, Host-RAM und durchschnittlicher Prozess-CPU seit Start. Neue Listen zeigen die letzten Registrierungen und Admin-Änderungen.
- Versionsübersicht liest die laufende Backend-Version und die angewendete Datenbankmigration aus. Web-/Android-Versionen bleiben ausdrücklich gekennzeichnete Referenzstände; Android-Referenz auf 2.5.081 / Build 482 aktualisiert.
- Authentifizierte Update-Prüfung auf Knopfdruck gegen öffentliche Versionsdateien auf GitHub main, mit Zeitlimit und Fehleranzeige pro Komponente. Die lokale Fake-Daten-Vorschau simuliert diese Prüfung.
- Farbverläufe und dekorative Eck-Bubbles außerhalb des Dashboards entfernt. Einheitliche Abstände zwischen M3U-/EPG- und Xtream-Feldern in Remote Config.

## [2.5.081] - 2026-10-29

- Android-Version: `2.5.081` / Code `482`.

- Android TV Cloud-Anmeldeseite (`CloudConnectScreen`): Auf einem als TV erkannten PC-Monitor (27 Zoll, wenige dp Höhe) wirkte die Seite gequetscht. Die Überschrift „Mit StreamNet Cloud verbinden“ hatte keine feste Zeilenhöhe, die zwei Zeilen klebten aneinander (jetzt 34 sp mit 42 sp Zeilenhöhe; Handy 26/32 sp). Der Hinweis unter dem QR-Code („Scanne den QR-Code oder öffne …“) war mit 14 sp und 70 % Weiß auf dem Hintergrundbild schlecht lesbar (jetzt 16 sp, mittelfett, 92 % Weiß). Die QR-Größe richtet sich nach der Bildschirmhöhe (34 %, zwischen 150 und 220 dp), damit QR-Code, Code und Hinweis auch auf kleinen Anzeigen vollständig sichtbar bleiben. Kompiliert und Tests grün; nicht visuell geprüft, weil der Emulator einen Touchscreen hat und deshalb nie das TV-Layout zeigt.

## [2.5.080] - 2026-10-29

- Android-Version: `2.5.080` / Code `481`.

- Android (Handy/Tablet): Der E-Mail-Dialog der Cloud-Anmeldung ist auf schmalen Bildschirmen aufgeräumt. Die drei Buttons nebeneinander wurden auf dem Handy abgeschnitten („Abb“, „Anmel“, „Erst“). Unter 460 dp Breite steht „Anmelden“ jetzt über die volle Breite, darunter „Abbrechen“ und „Erstellen“ nebeneinander; auf Tablet und TV bleibt die Zeile wie bisher. Der Dialog ist scrollbar und weicht der Bildschirmtastatur aus (`imePadding`).
- Android (Handy/Tablet): Nach der E-Mail-Eingabe springt der Fokus jetzt auf das Passwortfeld. Die Tastatur-Aktion der E-Mail war bisher Standard und tat nichts Sinnvolles; jetzt ist sie „Weiter“ (E-Mail-Tastatur) und setzt den Fokus auf Passwort, die Passwort-Aktion ist „Fertig“ und meldet an. Fokussiert man ein Feld per Antippen, folgt die Hervorhebung dem Feld (`onFocusChanged`). Im Emulator mit Hardware-Tastatur geprüft (Enter wechselt zum Passwort); die Bildschirmtastatur ließ sich dort nicht einblenden, nicht auf einem echten Handy getestet.

- Android IPTV (Cloud-Sync, Favoriten, versteckte Kategorien): Schlüssel der alten Standardliste `list_1` werden jetzt auf den StreamNet-TV-Eintrag (`streamnet_tv`) umgeschrieben. Hintergrund: Eine früher manuell eingetragene Liste auf dem StreamNet-Server wird in `streamnet_tv` zusammengeführt und ihre Id verschwindet aus den Playlists. Gespeicherte Favoriten-Kanäle (`list_1:xtream:<id>`), versteckte Kategorien und die Kategorie-Reihenfolge (`list_1|<Gruppe>`) zeigten danach ins Leere: Favoriten fehlten (im Test-Snapshot 2 von 14), und Kategorien, die der Nutzer versteckt hatte, erschienen wieder (z. B. „RTL+“). Neu: `legacyStreamNetPlaylistIds` behandelt `list_1` als veraltet, solange StreamNet TV eingerichtet ist und keine eigene Liste mehr diese Id nutzt (eine echte zweite Liste namens `list_1` bleibt unberührt). Die Umschreibung läuft beim Lesen, beim Export in den Cloud-Snapshot und beim Import (`migrateStreamNetChannelIds`, `migrateStreamNetGroupKeys`); Duplikate werden entfernt, die Cloud wird beim nächsten Abgleich bereinigt. Wirkung am Test-Snapshot (nachgerechnet): Favoriten 26 → 14, versteckte Kategorien 40 → 28. Achtung: Dadurch gelten zuvor wirkungslose Einstellungen wieder, etwa das Verstecken von „RTL+“. Tests in `StreamNetLegacyKeysTest`.

- Android Live TV (Netflix-Layout): Nach dem Wechsel in die Einstellungen und zurück zu Live TV blieben Kategorie und Sender nicht erhalten: Das Infofeld zeigte den ersten Sender der Kategorie, die Reihe stand am Anfang, nur die Vorschau spielte den richtigen Sender weiter (im Emulator nachgestellt). Ursache: Der Kategoriebaum ist bei jedem Besuch zunächst leer. Zwei Prüfungen in `LiveTvScreen` hielten das für „Kategorie bzw. Sender unbekannt“ und setzten die Auswahl zurück: (1) die Gültigkeitsprüfung der Kategorie (`LiveTvStartup.validatedCategoryId` lässt die Auswahl jetzt unberührt, solange der Baum nicht geladen ist) und (2) die Korrektur eines nicht gelisteten Fokus-Senders (läuft jetzt nur noch gegen das Fenster der gewählten Kategorie, wenn es geladen und nicht leer ist). Tests in `LiveTvStartupTest`. Nach dem Fix im Emulator geprüft: Kategorie „Magenta TV“ und Sender „RTL UHD“ bleiben nach dem Einstellungs-Besuch erhalten; nicht auf der Shield getestet.

## [Backend 1.0.029] - 2026-10-28

- Admin-Panel: Neue Dashboard-Startseite mit den bisherigen Account-Statuskarten und Versionskarten für Backend, Cloud-Schema, Web und Android. Accounts zeigt Suche und Tabelle; die Online-Karte öffnet die gefilterte Account-Liste.
- Einheitliches dunkles Admin-Theme mit schlichten äußeren Flächen, goldenen Verläufen auf inneren Karten, Akzent-Versionsnummern und überarbeiteter Sidebar mit Abmelden-Icon und Versions-Badge.
- Dashboard, Accounts und Remote Config verwenden einheitliche Refresh-Icons mit Ladeanimation und „Aktualisiere...“-Beschriftung. Größere Dashboard-Statuskarten ohne erneute Einblendanimation; kompakterer Audit-Kopfbereich.
- Lokale, datenbankfreie Admin-Vorschau mit Fake-Daten über `npm run preview:admin`; bindet ausschließlich an `127.0.0.1:4173`. Demo-Aktionen außerhalb der Übersicht, Suche und Audit-Liste sind deaktiviert.

## [Backend 1.0.028] - 2026-10-28

- Backend-Admin-Dashboard: Layout Theme Update.

## [2.5.079] - 2026-10-28

- Android-Version: `2.5.079` / Code `480`.

- Android Performance (Einstellungen, Live TV, Cloud-Sync): Drei sehr große Methoden wurden von ART gar nicht kompiliert und liefen dauerhaft interpretiert (Logcat: „Method exceeds compiler instruction limit“, Grenze 16.383 Code-Units): `SettingsScreen` (17.688), `LiveTvScreen` (24.179) und `CloudSyncRepository.applyCloudPayload` (30.864). Das erklärt das Stottern bei D-Pad und Scrollen in den Einstellungen und in Live TV auch in Release-Builds. `applyCloudPayload` ist in Teilfunktionen pro Datenbereich zerlegt (gleiche Reihenfolge und Logik). `SettingsScreen` und `LiveTvScreen` lagern große Layout- und Dialogblöcke über den neuen Helfer `SplitComposable` bzw. ein lokales Composable-Lambda in eigene Methoden aus. Gemessen im R8-Staging-Build per `dexdump`: `LiveTvScreen` 14.940, `SettingsScreen` und `applyCloudPayload` unter 8.000. Im Emulator-Logcat des Staging-Builds kommt die Meldung nicht mehr vor (vorher 41-mal), und der JIT kompiliert `SettingsScreen` und den Live-TV-Block. Nicht auf der Shield gemessen. Prüfen nach größeren Umbauten: Logcat nach „exceeds compiler instruction limit“ filtern.

- Android TV Einstellungen: Gedrückt gehaltene D-Pad-Tasten werden jetzt gedrosselt (Wiederholungen frühestens nach 80 ms horizontal bzw. 90 ms vertikal, wie schon in Home und Details). Vorher löste jede Tastenwiederholung eine komplette Neuberechnung des sehr großen Einstellungs-Bildschirms samt Scroll-Animation aus, was beim Halten von Hoch/Runter zu Stottern führen konnte. Der erste Tastendruck bleibt unverzögert.
- Android Baseline-Profil: Einstellungen (`ui/screens/settings`), `SettingsRows` und `ui/focus` sind jetzt per Wildcard-Regeln im Profil enthalten (vorher 0 Treffer, das Profil stammt von Mai). Wirkt nur in Release-/Staging-Builds; Debug-Builds nutzen kein Baseline-Profil. Nicht auf der Shield gemessen.

## [Backend 1.0.027] - 2026-10-27

- Backend-Admin-Dashboard: Die Anmeldung nutzt jetzt einen **Benutzernamen statt einer E-Mail-Adresse** (3–64 Zeichen: `a-z`, `0-9`, `.`, `_`, `-`; Anfang und Ende Buchstabe oder Ziffer; Groß-/Kleinschreibung egal). Eine E-Mail-Adresse wird beim Admin-Login nicht mehr akzeptiert. `POST /admin-api/login` erwartet `username` statt `email` und liefert `admin.username`. Das Skript `npm run create:admin` liest `STREAMNET_ADMIN_USERNAME` statt `STREAMNET_ADMIN_EMAIL` (Passwort jetzt mindestens 8 statt 14 Zeichen, ersetzen mit `STREAMNET_ADMIN_REPLACE_PASSWORD=1`). Keine Migration nötig: die Spalten `admin_accounts.email` und `email_normalized` speichern den Benutzernamen. Bereits mit E-Mail angelegte Admins können sich nicht mehr anmelden; neuen Admin mit Benutzernamen anlegen und den alten deaktivieren (Befehl im README). Neue Prüf-Funktion `src/admin-username.js`, Tests in `admin-login.test.js`. Server muss neu deployt werden.

- Backend-Admin-Dashboard: Die Login-Box ist zentriert (Logo, „CONTROL ROOM“, Titel und Hinweistext); die Felder bleiben linksbündig.

## [Backend 1.0.026] - 2026-10-27

- Cloud-Anmeldeseite (`backend-cloud/public/index.html`): „Passwort vergessen?“ ist kein großer Button mehr, sondern ein kleiner klickbarer Text-Link rechts direkt unter dem Passwort-Feld (Muted-Farbe, Akzent und Unterstreichung bei Hover/Fokus). Der Button unter „Konto erstellen“ entfällt; `id="forgot"` und die Reset-Logik bleiben unverändert. Der Bereich „Konto löschen“ ist neu gestaltet: statt eines kleinen Buttons eine Karte mit rotem Papierkorb-Symbol, Titel „Konto löschen“, Hinweis „Konto und Cloud-Daten dauerhaft entfernen.“ (neuer Text `auth.deleteHint`, Deutsch und Englisch) und Pfeil; die ganze Karte verlinkt weiter auf `/delete-account`.

- Backend-Admin-Panel: Der Host-Override der StreamNet-TV-Playlist (`streamNetHostOverride`) lässt sich jetzt wieder entfernen, **global** (Remote Config → „StreamNet TV: Host-Override entfernen (zurück auf App-Server)“, mit Vorschau und „ALLE ACCOUNTS“-Bestätigung) und **pro Account** (Account-Detail → „StreamNet TV: Host-Override entfernen“, wahlweise für „Alle Profile“ oder ein Profil). Operation `clear_streamnet_host_override`: Es wird nur das Feld entfernt; Zugangsdaten, Aktivierung, Importoptionen und die gespeicherten M3U-/EPG-Adressen bleiben. Ohne Override setzt die App StreamNet TV beim nächsten Laden auf ihren eingebauten Server zurück (das Backend kennt diesen Host nicht und schreibt die Adressen daher nicht um). Fehlerfälle pro Account: `streamnet_tv_not_configured` und `streamnet_tv_no_override`; global werden Accounts ohne Override als unverändert gezählt. Tests in `admin-snapshots.test.js`, Doku in `backend-cloud/README.md`. Server muss neu deployt werden.

## [2.5.078] - 2026-10-26

- Android-Version: `2.5.078` / Code `479`.

- Android TV Live-TV Netflix-Layout: Direkt nach dem App-Start zeigte der Bildschirm kurz „Keine Sender in dieser Kategorie“ statt eines Ladezustands. Die Kategorie-Chips samt Zahlen kommen aus dem Snapshot, die Senderliste der gewählten Kategorie wird aber erst danach asynchron aufgebaut; in dieser Lücke galt das Laden schon als beendet. Hat die Kategorie Sender (Zähler > 0) und fehlt nur noch das Fenster, zeigt die Senderreihe jetzt die Skeleton-Karten, das Infofeld „Sender werden geladen…“ und die Vorschau einen Lade-Spinner. Nach 10 Sekunden ohne Sender fällt es auf die normale Leer-Meldung zurück, damit ein dauerhaft leeres Fenster nicht ewig lädt.

- Android IPTV: Der User-Agent für IPTV-Playlists, EPG und Live-Wiedergabe enthält jetzt App-Name und Version: `VLC/3.0.20 LibVLC/3.0.20 StreamNet/<Version>` (z. B. `…StreamNet/2.5.078`; bei Debug-Builds mit Suffix `-debug`). Die VLC-Angaben bleiben vorn, damit Panels und Anbieter, die darauf prüfen, weiter funktionieren; in der Verbindungsübersicht des Xtream-Panels ist so erkennbar, welche App und Version verbunden ist. Ein in den Einstellungen gesetzter eigener User-Agent hat weiter Vorrang. Film-/Serien-Player und Addon-Anfragen behalten ihre bisherigen Browser-User-Agents.
- Android Wiedergabe: Der User-Agent wurde bei Live-TV doppelt gesendet („VLC/3.0.20 LibVLC/3.0.20, VLC/3.0.20 LibVLC/3.0.20“, sichtbar z. B. in der Verbindungsübersicht des Xtream-Panels). `OkHttpDataSource` hängt `setUserAgent()` zusätzlich an die Standard-Request-Header an; der User-Agent stand in beiden. Er steht jetzt nur noch in den Request-Properties (Live-TV und Film-/Serien-Player), und Header werden mit `mergeRequestHeaders` ohne Beachtung der Groß-/Kleinschreibung zusammengeführt. Dadurch ersetzt ein vom Kanal (IPTV-Header) oder vom Addon (`proxyHeaders`) gelieferter User-Agent den Standard, statt zusätzlich mitgesendet zu werden. Auch das Frame-Rate-Probing nutzt jetzt denselben User-Agent wie die Wiedergabe.

- Android StreamNet TV: Ein per Remote Config/Admin-Panel gesetzter Host (`streamNetHostOverride`) wird beim erneuten Eintragen der Zugangsdaten nicht mehr auf den im APK eingebauten Server zurückgesetzt. `activateStreamNetTvPlaylist` baute den Eintrag bisher immer mit dem eingebauten Host und ohne Override neu auf und schrieb das auch in die Cloud. Jetzt gilt: gesetzter Override-Host vor eingebautem Host, und der Override bleibt am Eintrag erhalten (`streamNetLoginHost`, `configuredStreamNetTvPlaylist(hostOverride)`). Bekannt und beabsichtigt (Test `configuredPresetMovesToChangedHostWithoutLosingCredentials`): Ein StreamNet-TV-Eintrag **ohne** Override folgt bei einem App-Update weiter dem im APK eingebauten Host; nur der Override schützt einen abweichenden Host.

- Android TV Live-TV Netflix-Layout: Die Senderkarten haben jetzt dieselbe Breite wie die Karten der Home-Reihen (210 dp statt 220 dp, Abstand 14 dp statt 12 dp). Das Layout hebt die globale TV-UI-Größe auf; die Home-Werte werden deshalb mit diesem Faktor skaliert, sodass die Karten auf dem Bildschirm genauso breit sind wie in Home. Geplante Chevrons am Reihenrand wurden verworfen.
- Android Navigation (obere Leiste, untere Leiste, Seitenleiste): „Start“/„Home“ heißt jetzt „Discover“ und „TV“ heißt „Live TV“ (neue Strings `nav_discover`, `nav_live_tv` in Deutsch und Englisch; `topbar_tv` entfällt). Andere Stellen, die „Home“ als Wort nutzen, bleiben unverändert.

## [2.5.077] - 2026-10-25

- Android-Version: `2.5.077` / Code `478`.

- Android Home: „Kommende Filme“ und „Kommende Serien“ (`coming_soon`, `upcoming_series`) erscheinen auch im IPTV-only-Modus wieder. Der Modus ist nach einer Neuinstallation standardmäßig aktiv (ohne VOD-Addon gilt er als an) und filtert jede Reihe auf Titel aus der Xtream-VOD-Bibliothek des Anbieters; unveröffentlichte Titel sind dort nie vorhanden, daher wurde die Reihe leer und entfernt. Beide Reihen sind jetzt vom Verfügbarkeitsfilter ausgenommen (`IPTV_ONLY_INFORMATIONAL_CATEGORY_IDS`), auch bevor die Verfügbarkeit geladen ist.

- Android Home: Ohne „Weiter ansehen“-Daten bleibt keine Platzhalter-Reihe mehr stehen. Ursache: `preserveLiveHomeRows` übernahm die Skeleton-Reihe des Ladezustands auch nach dem Laden der echten Reihen, und der Abruf entfernte sie bei leerem Ergebnis nie (nur `refreshContinueWatchingOnly` tat das); die Reihe schimmerte dauerhaft weiter. Jetzt wird eine reine Platzhalter-Reihe nur noch behalten, solange Trakt verbunden ist und noch Daten kommen können (`keepContinueWatchingPlaceholders`), und nach einem komplett leeren Abruf entfernt (`dropPlaceholderContinueWatching`). Kommen später doch Daten, wird die Reihe oben eingefügt.
- Android Einstellungen (Handy/Tablet): Das Ablaufdatum der Playlist („Ablauf: Unbegrenzt“ bzw. Datum) steht nicht mehr lose unter der Trennlinie, sondern als Akzent-Zeile direkt unter dem Untertitel der Playlist-Zeile, wie schon im TV-Layout (`MobileSettingsRow.footnote`).

- Android (TV, Handy, Tablet): Der StreamNet-TV-Dialog erscheint nicht mehr, wenn bereits eine andere Quelle eingerichtet ist (eigene aktive Playlist, M3U oder Stalker-Portal); er kommt nur noch, solange StreamNet TV keine Zugangsdaten hat und keine andere Quelle existiert (`shouldPromptStreamNetTv`).
- Android (TV, Handy, Tablet): Untere Navigationsleiste (Handy/Tablet): In den Einstellungen war zusätzlich „TV“ aktiv markiert. Die Leiste verglich per `contains` mit der kompletten Routenvorlage, in der das neue Argument `openStreamNetTv` „tv“ enthält. Der Vergleich nutzt jetzt nur den Routen-Basisnamen (`isBottomBarItemSelected`).
- Android (TV, Handy, Tablet): Der StreamNet-TV-Dialog heißt jetzt nur noch „StreamNet TV“ (statt „StreamNet TV personalisieren“) und erscheint immer automatisch, sobald der Bereich „TV“ der Einstellungen geöffnet wird und der StreamNet-TV-Eintrag noch keine Zugangsdaten hat (nicht nur bei der Ersteinrichtung). Nach „Abbrechen“ kommt er innerhalb desselben Besuchs nicht sofort zurück, beim erneuten Öffnen des Bereichs aber wieder, solange keine Zugangsdaten gespeichert sind.
- Android (TV, Handy, Tablet): Der StreamNet-TV-Dialog („StreamNet TV personalisieren“) ist neu gestaltet (`StreamNetTvLoginModal`): StreamNet-Logo, Titel und Hinweis im Kopf, abgerundete Felder mit Person-/Schloss-Symbol und Akzent-Fokus, „Aus Zwischenablage einfügen“ sowie einheitliche Buttons „Abbrechen“ und „Verbinden“ mit 3-dp-Akzentrahmen beim Fokus; Tastatursteuerung wie im Cloud-E-Mail-Dialog. Beim ersten Start ohne Cloud (TV-Einrichtung nach der Profilwahl) öffnet er sich in den TV-Einstellungen automatisch, sobald die Playlists geladen sind (Routenargument `openStreamNetTv`). Der E-Mail-Dialog der Cloud-Anmeldung nutzt jetzt denselben Hintergrund wie die übrigen Eingabedialoge (Akzent-Verlauf auf `surfaceRaised`).
- Android (TV, Handy, Tablet): Wurde die Cloud übersprungen und für das gewählte Profil ist noch keine IPTV-Quelle eingerichtet (weder M3U/Stalker noch aktive Playlist; der leere StreamNet-TV-Systemeintrag zählt nicht), öffnet die erste Profilauswahl statt der Startseite einmalig die TV-Einstellungen (Sektion „TV“/`iptv`), damit die StreamNet-TV-Daten eingegeben werden können und sich Home aufbauen kann. Der Hinweis wird pro Profil nur einmal angezeigt (`tvSetupPromptedKey`, lokal) und entfällt bei verbundener Cloud (die Cloud stellt die Quellen wieder her). „Zurück“ und der Home-Button führen aus diesen Einstellungen zur Startseite, auch wenn sie das erste Ziel im Navigationsstapel sind. Die Entscheidung liegt in `shouldPromptTvSetup`, die Quellenprüfung in `IptvConfig.hasConfiguredSource()`.

- Android (TV, Handy, Tablet): Der E-Mail-Dialog der Cloud-Anmeldung (Cloud-Seite und Einstellungen) ist neu gestaltet: Glas-Karte mit Akzentrand-Verlauf, StreamNet-Logo und Untertitel im Kopf, abgerundete Eingabefelder mit Symbolen und Akzent-Fokus, einheitliche Buttons mit Symbol (Abbrechen, Anmelden, Erstellen) mit 3-dp-Akzentrahmen beim Fokus sowie ein dezenter Datenschutz-Button. Der doppelte Rand ist behoben: Auf Touch-Geräten (auch im TV-Modus) zeichnete `ModalScrim` zusätzlich einen eigenen Rahmen mit anderem Eckenradius; der Dialog schaltet ihn jetzt über `showFrame = false` ab. Tastatursteuerung und Logik sind unverändert.
- Android (TV, Handy, Tablet): Die Cloud-Anmeldung hat jetzt eine eigene Seite vor der Profilauswahl (`CloudConnectScreen`, Route `cloud_connect`). Sie erscheint, solange keine Cloud verbunden ist und „Überspringen“ nicht gewählt wurde: „Überspringen“ merkt sich die Wahl dauerhaft auf dem Gerät (`CLOUD_CONNECT_DISMISSED_KEY`, nicht Cloud-synchronisiert), die Cloud lässt sich danach jederzeit in den Einstellungen verbinden; ein Hinweis auf der Seite erklärt das. Die Seite ist im Akzent-Theme gestaltet, zeigt das StreamNet-Logo und die rotierenden TMDB-Trend-Hintergründe wie die Profilauswahl; die Buttons sind größer mit Symbol, Akzentverlauf und deutlichem Fokusrahmen. Auf TV startet das Pairing automatisch und zeigt QR-Code und Code direkt auf der Seite (ohne Dialog), daneben „Mit E-Mail anmelden“ und „Überspringen“; bei abgelaufenem Code gibt es „Neuen Code anfordern“. Auf Handy und Tablet: E-Mail/Passwort und „Überspringen“. Nach erfolgreicher Anmeldung und Wiederherstellung der Cloud-Daten geht es zur Profilauswahl. Behoben: „Mit Code verbinden“ öffnete den E-Mail-Dialog bzw. der QR-Code fehlte. Ursache 1: Im Pairing-Dialog war der E-Mail-Button vorfokussiert und ein weiterer Enter-Druck löste ihn aus; der Dialog entfällt auf dieser Seite. Ursache 2: Der `SettingsViewModel` entscheidet über die echte Hardware (Handy/Tablet = direkter E-Mail-Login ohne Pairing-Session); war die Oberfläche manuell auf TV gestellt, öffnete `startCloudAuth()` sofort den E-Mail-Dialog und es gab keinen Code. Die Seite startet das Pairing jetzt mit `startCloudAuth(forcePairing = true)` passend zum gewählten UI-Modus. Fokus- und Hover-Rahmen der Buttons sind im Akzent (Primärbutton als getönte Glasfläche mit Akzentrand). Die Seite nutzt den bestehenden Cloud-Ablauf des `SettingsViewModel` und den E-Mail-Dialog der Einstellungen (jetzt `internal`). Der Button „StreamNet Cloud“ ist aus der Profilauswahl entfernt (die Cloud lässt sich weiter in den Einstellungen verbinden). Das Startziel wird in `resolveStartDestination` bestimmt und beim ersten Aufbau festgehalten, damit der Anmeldestatus das Startziel eines laufenden NavHosts nicht ändert.

## [Backend 1.0.025] - 2026-10-25

- Backend-Admin-Panel: Im Account-Detail gibt es die neue Aktion **StreamNet TV: Host ändern** (`change_streamnet_host`, `PATCH /admin-api/accounts/:accountId/snapshot`). Sie ändert den Server der StreamNet-TV-Playlist (`streamnet_tv`) nur für diesen einen Account, wahlweise für „Alle Profile“ oder ein einzelnes Profil, und nutzt dieselbe Host-Logik wie die globale Aktion `change_xtream_host`: Benutzername, Passwort, Aktivierung und Importoptionen bleiben erhalten, M3U-/EPG-Adressen werden neu aufgebaut, `streamNetHostOverride` wird gesetzt und Ablaufprüfungen zurückgesetzt. Die Änderung erzeugt wie jede Account-Mutation eine neue Cloud-Revision und einen Audit-Eintrag (inklusive neuem Host). Fehlerfälle: `streamnet_tv_not_configured` (Account/Profil hat keine StreamNet-TV-Playlist) und `streamnet_tv_host_unchanged` (Host bereits gesetzt). `applyAdminGlobalMutation` hat dafür den optionalen Parameter `onlyProfileId`. Tests in `admin-snapshots.test.js`, Doku in `backend-cloud/README.md`. Hinweis: Der Server muss neu deployt werden; die Android-App braucht dafür keine Änderung (sie unterstützt `streamNetHostOverride` bereits).

## [2.5.076] - 2026-10-25

- Android-Version: `2.5.076` / Code `477`.

- Android TV Live-TV Netflix-Layout: „Hoch“ aus der Senderreihe führt wieder zuverlässig zu den Kategorie-Chips, auch wenn der aktive Chip aus dem sichtbaren Bereich gescrollt wurde. Der Fokus-Anker hing nur am aktiven Chip, der dann nicht mehr existierte; die Chip-Reihe scrollt ihn jetzt zuerst zurück und fokussiert ihn dann. Verlässt der Fokus die Chip-Reihe, springt sie wieder zum aktiven Chip zurück.
- Android TV Live-TV Netflix-Layout: Nach einem Kategoriewechsel springt der Fokus beim Zurückgehen aus den Kategorien nicht mehr auf die erste Karte. Der Fokus-Anker blieb auf einem Sender der vorher geöffneten Kategorie stehen (die Korrektur im Screen pausiert nach einem Kategoriewechsel und lief danach nicht neu), die Senderreihe fand ihn nicht und fiel auf die erste Karte zurück. Der Fokus-Anker wird jetzt je Kategorie aufgelöst: laufender Sender, sofern er in der offenen Kategorie liegt (hat Vorrang vor der Scroll-Position), sonst der dort gemerkte, sonst der zuletzt fokussierte, sonst der erste.
- Android TV Live-TV Netflix-Layout: Kategorie und Sender gehen beim Betreten nicht mehr verloren (von Home, aus dem Vollbild, nach Einstellungen oder Layoutwechsel). Ursachen: (1) Eine vom klassischen Layout gespeicherte Kategorie (Land-/Genre-Unterpunkt wie „DE-news“) hat im Netflix-Layout keinen Chip, deshalb war keine Kategorie aktiv und der Fokus landete auf „Suche“; sie wird jetzt auf die passende Playlist-Gruppe des laufenden Senders oder „Alle Sender“ abgebildet. (2) Ein veraltetes Fokus-Signal zog den Fokus beim Betreten von der Senderreihe auf den Kategorie-Chip; Chips nehmen den Fokus jetzt nur noch für ein Signal, das nach ihrem Erscheinen kam. (3) Die aktive Kategorie wird beim Betreten ins Bild gescrollt (nur wenn sie nicht sichtbar ist, damit die Reihe beim Auswählen nicht springt). (4) Das Netflix-Layout stellt den Fokus immer auf den Sender, nicht auf die Kategorien. (5) Nach dem Vollbild geht der Fokus auf den laufenden Sender, wenn er in der offenen Kategorie liegt, sonst auf den zuletzt dort fokussierten.
- Android TV Live-TV Netflix-Layout: Fallback-Bild (Länderflagge bzw. Kategorie-Grafik) richtet sich nach der gewählten Kategorie statt nach dem geratenen Land des einzelnen Senders. In „Luxembourg“ zeigen Sender ohne Programmbild die LU-Flagge, auch wenn ihr eigener Gruppenname auf ein anderes Land hindeutet. Die Logik existierte schon (samt Tests), wurde im Netflix-Layout aber nicht verwendet.
- Android TV Live-TV Netflix-Layout: Das Vorschau-Video wird in eine SurfaceView statt in eine TextureView gerendert (wie im klassischen Mini-Player). Videobilder laufen damit unabhängig vom UI-Thread und ruckeln nicht mehr, wenn die Senderreihe scrollt. Bis zum ersten gerenderten Bild verdeckt weiter das Senderlogo auf dem Verlauf das Video. Hinweis: Die TextureView war mit 2.5.070 gegen grünes Flackern beim Wechsel zwischen Vollbild und Vorschau eingeführt worden (damals nicht bestätigt); tritt es wieder auf, ist das der Ansatzpunkt.
- Android TV Live-TV Netflix-Layout: Weniger Render-Last beim Scrollen. Bilder in Karten und Infofeld nutzen den Bild-Alpha-Parameter statt einer `graphicsLayer`-Transparenz und erzeugen damit keine Offscreen-Ebene pro Bild.
- Android TV Live-TV: Im Such-Dialog (beide Layouts) erscheint die Bildschirmtastatur wieder. Das Eingabefeld hatte neben dem eigentlichen Textfeld eine zusätzliche Fokusfläche; der Fokus landete dort statt im Textfeld, und ohne fokussiertes Textfeld startet Android TV keine Tastatur. Die zusätzliche Fokusfläche entfällt, die Tastatur wird angezeigt, sobald das Feld den Fokus bekommt (beim Öffnen und beim Zurückgehen aus der Trefferliste) und beim Wechsel in die Treffer ausgeblendet.

## [2.5.075] - 2026-10-24

- Android-Version: `2.5.075` / Code `476`.

- Android Quellensuche: Für „Lupin“ (TMDB 96677) weicht die Staffelzählung der Quellen von der App ab. Die Quellensuche fragt Staffel 1, Folge 1–5 als Quell-Staffel 1, Staffel 1, Folge 6–10 als Quell-Staffel 2 (Folge 1–5), Staffel 2 als Quell-Staffel 3 und Staffel 3 als Quell-Staffel 4 an. Nur die Suche wird umgerechnet, die App zeigt weiter ihre eigenen Staffeln und Folgen; Cache-Schlüssel und Telegram-Suche verwenden die umgerechneten Werte. Weitere Serien lassen sich über `SourceSeasonRemap` ergänzen.

## [2.5.074] - 2026-10-24

- Android-Version: `2.5.074` / Code `475`.

- Android TV Live-TV: Im Such-Dialog zeigt jeder Treffer statt der Senderkategorie („General“ ist das Genre aus der Playlist) das laufende Programm mit Zeitfenster und rechts das nächste Programm; die Programmdaten werden für die angezeigten Treffer aus dem Programmindex nachgeladen, ohne Daten bleibt das Genre stehen. Der Dialog ist am Bildschirm ausgerichtet: unter der oberen Leiste, mit Rand unten, nie breiter als 92 % und in der Höhe vom Platz begrenzt, die Trefferliste füllt den restlichen Platz.
- Android TV Live-TV (klassisches Layout): Aus der Senderliste kommt man zuverlässig mit einem Druck nach rechts in den Programmführer. Die Programmzellen sind erst fokussierbar, wenn die Zone gewechselt hat; der erste Versuch ging deshalb ins Leere, und ein zusätzlicher Rückfall auf die Senderzeile kollidierte mit dem Wiederholungsversuch. Der Rückfall entfällt, der Wiederholungsversuch läuft länger.
- Android TV Live-TV (klassisches Layout): Die Kachel hinter den Senderlogos und die aktiven Markierungsbalken links in Senderliste und Kategorieliste entfallen; aktive Einträge bleiben über Tönung und Akzentfarbe erkennbar.
- Android TV Live-TV (klassisches Layout): Die Senderliste wirkt weniger eckig: jede Zeile ist eine abgerundete Karte mit Abstand, fokussiert mit Akzentverlauf und Akzentring, aktiv mit Akzent-Tönung. Senderlogos haben stärker abgerundete Ecken, der Fortschrittsbalken ist rund und etwas dicker.
- Android TV Live-TV: Nach einem Abstecher in die Einstellungen (oder einem Layoutwechsel) bleiben Kategorie und Sender zwar erhalten, der D-Pad-Fokus ging aber verloren, weil die Startup-Markierungen als „bereits angewendet“ wiederhergestellt wurden, der Plattform-Fokus aber mit der alten Ansicht verschwand. Der Fokus wird jetzt einmal pro Besuch wieder auf die zuletzt aktive Zone (Kategorie oder Senderliste) gesetzt.
- Android TV Live-TV (klassisches Layout): Das Fanart im Infofeld ist ganz oben verankert statt mittig zugeschnitten; im flachen Infofeld sind jetzt Köpfe und Gesichter statt nur Oberkörper zu sehen.
- Android TV Live-TV Programmführer: Das „Jetzt hh:mm“-Badge beginnt jetzt an der „Jetzt“-Linie und läuft nach rechts. Vorher ragte es nach links über die Linie und wurde am Rand der Senderspalte abgeschnitten.
- Android TV Live-TV (klassisches Layout): Das LIVE-Badge im Mini-Player entfällt; „DANACH“ im Infofeld nutzt die Akzentfarbe des Themes.
- Android TV Live-TV (klassisches Layout): Von der Suche per D-Pad hoch in die obere Navigation und wieder runter kehrt der Fokus jetzt auf die Suche zurück, statt sofort zur nächsten Kategorie zu springen.
- Android TV Live-TV: Der Such-Dialog nutzt das Akzent-Theme (Akzentrahmen am Dialog, Eingabefeld mit Akzentrahmen und Akzent-Lupe, Akzent-Trennlinie, getönte Fokusfläche für Treffer).
- Android TV Live-TV Programmführer: Die vertikale „Jetzt“-Linie hat keinen Glow-Streifen mehr, und das laufende Programm zeigt keinen zusätzlichen Verlauf-Balken im Inneren mehr; Füllung und Akzentrahmen der Zelle bleiben.
- Android TV Live-TV (klassisches Layout): Das „/“ im Suchen-Button entfällt (es war nur ein Platzhalter-Hinweis ohne Funktion). Springt der Fokus mit D-Pad hoch in die obere Navigation, wird die Suche nicht mehr als fokussiert gezeichnet.
- Android TV Live-TV (klassisches Layout): Der Suchen-Button wirkte dauerhaft fokussiert, weil der Fokus-Fallback der Plattform ihn als ersten fokussierbaren Eintrag auswählte. Die Suche nimmt den Fokus jetzt nur noch an, wenn der Fokus bereits in der Seitenleiste liegt (D-Pad hoch von der ersten Kategorie) oder die Suche ausdrücklich angefordert wird. Der Button hat zudem denselben Stil wie die Kategoriezeilen (Höhe, Radius, transparent im Ruhezustand, erhöhte Fläche mit Akzentring nur bei Fokus).
- Android TV Live-TV: Das Theater-Fanart-Hintergrundbild entfällt in beiden Layouts (Netflix und klassisch); Live-TV nutzt den einfarbigen Live-TV-Hintergrund.
- Android TV Merkliste: Der Titel nimmt nur noch eine Zeile; ist er zu lang, wird er mit „…“ gekürzt und läuft beim fokussierten Titel automatisch horizontal durch (Marquee). Dadurch haben alle Karten die gleiche Höhe.
- Android TV Merkliste: Das Scrollen der Reihen verhält sich wie auf Home: der fokussierte Titel steht im ersten Slot und die Reihe läuft darunter durch; bei aktiviertem „Flüssiges Scrollen“ mit Federanimation, sonst ohne Animation (Standard „Aus“). Die Einstellung gilt pro Profil wie auf Home.
- Android TV Merkliste: D-Pad links/rechts ruckelt nicht mehr. Die Reihe wurde bei jedem Schritt neu ausgerichtet (nach rechts animiert, nach links als Sprung); jetzt scrollt sie nur noch, wenn die fokussierte Karte nicht vollständig sichtbar ist, und nur um die fehlende Strecke. Gleiches gilt für das Raster der Bibliotheken. Das Fanart-Hintergrundbild wechselt erst, wenn der Fokus kurz ruht.
- Android TV Merkliste: Ohne OLED-Schwarz-Hintergrund erscheint hinter der Merkliste das Fanart des fokussierten Titels (weich überblendet, abgedunkelt für gute Lesbarkeit). Gilt für „Meine Merkliste“ sowie Trakt-/Simkl-/Server-Bibliotheken; auf Touch-Geräten und mit OLED-Schwarz bleibt der Hintergrund unverändert.
- Android Merkliste: Auf Karten steht statt des Erscheinungsdatums nicht mehr „Film“ bzw. „TV-Serie“, wenn die Anreicherung noch nicht durch ist oder fehlschlägt. Das Erscheinungsdatum wird lokal mit dem Eintrag gespeichert und beim Neuaufbau des Caches (Cloud-Sync, Kaltstart) wiederverwendet; bereits angereicherte Details bleiben beim Cache-Neuladen erhalten.
- Android Merkliste: Ein angewendeter Cloud-Sync leert den Cache nicht mehr (der Leerzustand erschien nach der Rückkehr aus den Details); der Cache wird neu aus dem Speicher geladen. Leere Cache-Meldungen werden zusätzlich gegen den Speicher geprüft, sodass nur eine wirklich leere Merkliste den Leerzustand zeigt.
- Android Home: Der Fokus-Anker (Titel je Reihe) überlebt den Besuch der Detailseite. Nach dem Anspielen eines Titels in „Weiterschauen“ liegt der Fokus nach der Rückkehr wieder auf demselben Titel, auch wenn die Reihe neu sortiert wurde oder die Folge gewechselt hat.

## [2.5.073] - 2026-10-24

- Android Home: „Favorite TV“ und „Recently Watched TV“ werden ausschließlich aus lokalen IPTV-Caches gebaut und warten nicht mehr auf die Initialisierung des Watched-Status (Trakt/Cloud-Netzwerkaufrufe). Die „Recently Watched“-Reihen werden parallel dazu geladen; das minütliche EPG-Update überschreibt sie nicht mehr.
- Android IPTV: Cache-Lesezugriffe (`getCachedSnapshotOrNull`, `warmupFromCacheOnly`) warten nicht mehr hinter einem laufenden Playlist-/EPG-Download (`loadSnapshot`), sondern nutzen den bereits geladenen Speicher-Cache. Betrifft Home-TV-Reihen und das Öffnen von Live-TV direkt nach dem App-Start.
- Android Live-TV Netflix-Layout: Die lokale TV-UI-Größe (90/85/80 %) wirkt hier nicht mehr; das Layout behält seine Proportionen wie bei 100 % und lässt keine großen Leerflächen mehr. Übrige Bildschirme bleiben skaliert.
- Android Live-TV Netflix-Layout: Solange die Senderliste noch nicht geladen ist, zeigt die Senderreihe animierte, nicht fokussierbare Skeleton-Karten, und das Infofeld meldet „Sender werden geladen…“ statt „Keine Sender in dieser Kategorie“.

- Android-Version: `2.5.073` / Code `474`.

## [Web 1.0.069] - 2026-10-24

- Web Startseite: Hero-Backdrop ausgewogen aufgehellt, überlagerte schwarze Verläufe reduziert und den zusätzlichen inneren Schatten entfernt. Textschutz links und der weiche Übergang zu den Rails bleiben auf Desktop und Mobilgeräten erhalten.

## [Backend 1.0.024] - 2026-10-19

- Backend Remote Config: Global neu hinzugefügte Kataloge werden pro Profil vorne in die gespeicherte Reihenfolge eingefügt und erscheinen nach dem Sync direkt unter „Weiterschauen“ (ohne CW ganz oben). Aktualisierungen bereits vorhandener Kataloge behalten deren Position; die Reihenfolge der übrigen Kataloge bleibt erhalten.

## [2.5.072] - 2026-10-19

- Neue Katalog-Rails stehen direkt unter „Weiterschauen“ (CW), vor bestehenden TV-Rails. Neu entdeckte Add-on-/Server-Rails werden in Android und neue Server-Rails im Web ebenfalls vorne in die gespeicherte Katalogreihenfolge eingefügt; bestehende Rails behalten ihre relative Reihenfolge.
- Android Home-Rails: Beim seitenweisen Nachladen erscheinen drei animierte, nicht fokussierbare Skeleton-Karten am Rail-Ende sowie ein Akzent-Ladeindikator mit „Weitere Titel werden geladen…“, im TV- und Touch-UI. Vorhandene Karten und der Fokus bleiben erhalten. „URL hinzufügen“ übernimmt bei ausgefülltem Feld denselben Akzentstil wie „Suche“.
- Katalog-Sync Web → Android: Web exportiert Android-kompatible Titel und Quelltypen; Android importiert auch ältere Web-Einträge mit `name` und kleingeschriebenen Typen. Trakt- und MDBList-URLs werden im Web anhand ihrer Quelle erkannt, statt alle hinzugefügten Listen als MDBList zu speichern.
- Web Trakt-URL-Kataloge: Öffentliche Listen nutzen wie die Trakt-Anbindung direkte Browser-Anfragen mit Server-Proxy-Fallback statt ausschließlich des Proxys; Filme und Serien werden mit explizitem 100er-API-Limit angefragt. Home-Rails unterscheiden Ladefehler mit Wiederholen-Aktion von tatsächlich leeren Listen.
- Android TV Katalogverwaltung: Ausgeblendete URL-Kataloge bleiben samt URL und Reihenfolge gespeichert und können über das Augen-Symbol wieder aktiviert werden. Das Lesen der Startseiten-Kataloge entfernt keine ausgeblendeten Einträge mehr aus der Speicherung oder dem Cloud-Sync. Eigene einzelne URL-Kataloge erhalten einen separaten Löschbutton mit Bestätigung. Web-Sync überträgt Ausblenden, Wiedereinblenden und Löschen getrennt; im Web gelöschte URL-Kataloge werden nicht durch die Android-Legacy-Wiederherstellung zurückgeholt.
- Android Schließen-Dialog: „Abbrechen“ und „Schließen“ verwenden denselben neutralen Button-Stil mit Akzentrahmen und erhalten bei Fokus eine solide Akzentfläche mit kontrastreicher Beschriftung.
- Android Katalogsuche: Such- und URL-Eingabe verwenden den gemeinsamen App-Eingabedialog mit Theme-Oberfläche, Akzentrahmen und TV-/Touch-Bedienung. Die URL-Eingabe bietet „In Katalog-URL einfügen“ für die Zwischenablage; die bisherigen Bestätigungstexte und die Sperre leerer Eingaben bleiben erhalten. Bei fokussierten Suchtreffern erhält „Hinzufügen“ eine solide Akzentfläche mit kontrastreicher Beschriftung, sowohl im kompakten als auch im breiten Layout.

## [Web 1.0.068] - 2026-10-19

- Neue Katalog-Rails stehen direkt unter „Weiterschauen“ (CW), vor bestehenden TV-Rails. Neu entdeckte Add-on-/Server-Rails werden in Android und neue Server-Rails im Web ebenfalls vorne in die gespeicherte Katalogreihenfolge eingefügt; bestehende Rails behalten ihre relative Reihenfolge.
- Android Home-Rails: Beim seitenweisen Nachladen erscheinen drei animierte, nicht fokussierbare Skeleton-Karten am Rail-Ende sowie ein Akzent-Ladeindikator mit „Weitere Titel werden geladen…“, im TV- und Touch-UI. Vorhandene Karten und der Fokus bleiben erhalten. „URL hinzufügen“ übernimmt bei ausgefülltem Feld denselben Akzentstil wie „Suche“.
- Katalog-Sync Web → Android: Web exportiert Android-kompatible Titel und Quelltypen; Android importiert auch ältere Web-Einträge mit `name` und kleingeschriebenen Typen. Trakt- und MDBList-URLs werden im Web anhand ihrer Quelle erkannt, statt alle hinzugefügten Listen als MDBList zu speichern.
- Web Trakt-URL-Kataloge: Öffentliche Listen nutzen wie die Trakt-Anbindung direkte Browser-Anfragen mit Server-Proxy-Fallback statt ausschließlich des Proxys; Filme und Serien werden mit explizitem 100er-API-Limit angefragt. Home-Rails unterscheiden Ladefehler mit Wiederholen-Aktion von tatsächlich leeren Listen.

## [2.5.071] - 2026-10-19

- Android IPTV Artwork Nachkorrektur: Der Screenshot-Fall „The Blacklist“ wurde mit echten TMDB-Treffern und dem Bild der gleichnamigen arabischen Serie reproduziert. Originaltitel und Relevanz der Originaltitel-Familie haben jetzt Vorrang vor dem Jahr; „neueste Fassung“ gilt innerhalb derselben Familie. Bloße Wortüberschneidungen oder Teilwörter reichen nicht mehr für ein Sendungsbild. Diagnose-Logs enthalten ausgewählten Titel, Originaltitel, ID und Jahr.
- Android IPTV Artwork: Gleichnamige Serien innerhalb derselben Originaltitel-Familie bevorzugen ohne Jahresangabe die neueste Fassung, etwa „The Equalizer“ von 2021 statt 1985. Explizite Jahresangaben bleiben bei Suche und Caching erhalten. Fehlende Bilder oder Logos führen nicht mehr zum Wechsel auf eine andere TMDB-Fassung.
- Android IPTV-only: Suche und VOD-Wiedergabe verwenden dieselbe Titel- und Jahresprüfung. Bekannte IDs haben Vorrang vor lokalisierten Titeln; widersprüchliche IDs werden beim Titel-Fallback ausgeschlossen. Serien-Bindings sind nach Identität statt zusätzlich nach gemeinsamem Titel getrennt; Serienjahre werden von Details und Player bis zum Resolver weitergegeben. Alte Auflösungs-Caches werden nicht weiterverwendet.

- Android-Version: `2.5.071` / Code `472`.

## [2.5.070] - 2026-10-18

- Android Home Scrollen: „Flüssiges Scrollen“ verwendet in Home und Settings einheitlich „Aus“ als Standard, solange kein Profilwert gespeichert ist. Bei „Aus“ erfolgen horizontale und vertikale Home-Positionswechsel ohne Scrollanimation; „Ein“ behält die bestehenden Animationen. Gespeicherte Profilwerte und Cloud-Sync bleiben unverändert; Regressionstests prüfen Standardwerte, Profiltrennung und laufende Einstellungsänderungen.
- Android Live-TV Netflix-Layout: Videoausgabe beim Wechsel zwischen Vollbild und Vorschau entkoppelt. Die Vollbild-PlayerView gibt den Player beim Verlassen sofort frei und wird beim Entfernen explizit getrennt; die Vorschau übernimmt erst nach Ende der Ausblendanimation statt nach festen 120 ms. Media3 verwaltet den TextureView-Lebenszyklus, und die Vorschau bleibt bis zur ersten gerenderten Frame-Meldung verdeckt. Regressionstests prüfen die Freigabe während Ein-/Ausblendung und schnellen Richtungswechseln; die Bestätigung gegen grünes Flackern auf Shield-Hardware steht noch aus.
- Android TV Darstellung: Lokale UI-Größe mit 100 % (Standard), 90 %, 85 % und 80 % unter Darstellung ergänzt. Die Auswahl durchläuft alle vier Stufen und kehrt danach auf 100 % zurück. Dichte und logische Bildschirmmaße werden gemeinsam angepasst, ohne die Video-Bildfläche zu verkleinern oder die Android-Schriftvergrößerung zurückzusetzen. Die Auswahl liegt in einem separaten Geräte-Display-Speicher ohne Profil-/Cloud-Sync; Mobile bleibt unverändert. Umschalten ist direkt wirksam und jederzeit rückstellbar.
- Android TV Hero-Skalierung: Home-Hero und Beginn der Home-Reihen richten sich bei kleineren UI-Größen gemeinsam nach der ursprünglichen Komposition, statt nach unten zu rutschen. Der zusätzliche Platz wird für weitere sichtbare Reihen verwendet. TV-Details folgt weiterhin derselben tatsächlich gemessenen Home-Hero-Referenz. Die bisherige Darstellung bei 100 % bleibt erhalten; Regressionstests prüfen alle vier Größen und den Abstand zwischen Hero und erster Reihe.
- Android Skip-Segmente: TheIntroDB auf `/v4/media` umgestellt, bevor v2/v3 am 18. Januar 2027 abgeschaltet werden. Anfragen behalten TMDB-ID sowie TMDB-Staffel-/Episodennummern bei; die TVDB-Identität der v4-Antwort erfordert keinen ID-Umbau. Tests prüfen den konfigurierten v4-Endpunkt, die erzeugte Anfrage und die Segmentlisten der v4-Antwort. Andere Skip-Anbieter bleiben unverändert.
- Android IPTV Artwork: Bei bekannter EPG-Sendedauer unter 75 Minuten werden gleichnamige Serien gegenüber Filmen bevorzugt, ab 75 Minuten bleibt der Film-Vorrang bestehen. Unbekannte oder ungültige Laufzeiten erzwingen keinen Medientyp. Backdrop-, Logo- und Kandidaten-Caches unterscheiden diese drei Suchkontexte, damit ein ohne Laufzeit ausgewählter Film nicht als Artwork einer später erkannten Serienfolge wiederverwendet wird. Das gemeinsame Lade-Limit bleibt erhalten.
- Android IPTV Diagnose: TMDB-Backdrop- und Logo-Treffer protokollieren Kandidaten-ID, Medientyp und verwendete EPG-Dauer; primäre Treffer zusätzlich die Laufzeit-Präferenz. Regressionstests decken gleichnamige Filme/Serien, unbekannte Laufzeiten und Cache-Trennung ab. Die Sendedauer ist eine Heuristik, keine sichere Film-/Serienkennung.
- Android TV Details: Staffelbuttons übernehmen Fokusrahmen, Hintergrund- und Aktivzustände der Live-TV-Kategorien, behalten aber ihre abgerundete Rechteckform mit 8-dp-Eckenradius. Die Staffelreihe scrollt anhand der tatsächlichen Buttonbreiten nur bei Bedarf ins Sichtfeld statt jede Staffel am Kartenanker auszurichten. Auswahl per OK, Gesehen-Markierung und vertikale Fokusreihenfolge bleiben erhalten; Mobile, Home und Live-TV bleiben unverändert.

- Android-Version: `2.5.070` / Code `471`.

## [2.5.069] - 2026-10-17

- Android TV Home: Die bewährte Bottom-Verankerung und natürliche Metadatenhöhe des Home-/Continue-Watching-Heros sind wiederhergestellt. Die mit 2.5.068 eingeführte feste Logo-Oberkante entfällt; Performance-, Metadaten- und Profilfoto-Sync-Fixes bleiben erhalten.
- Android TV Details: Nur Details richtet seine Logo-Oberkante an einer tatsächlich gemessenen Home-Hero-Referenz aus, ohne zusätzliche Bildabrufe oder Synopsis-Animationen. Die Details-Metadaten erhalten ihre natürliche Höhe; lange Beschreibungen und Aktionen bleiben im separaten Scrollbereich. Mobile, Live-TV und die D-pad-Fokusreihenfolge bleiben unverändert.
- Android-Version: `2.5.069` / Code `470`.

## [2.5.068] - 2026-10-17

- Android IPTV: Backdrop- und Logo-Lookups teilen sich ein gemeinsames Limit von zwei gleichzeitigen Artwork-Ladevorgängen. Das Limit umfasst sichtbare Karten, Hero und vorsorgliche Vorladung; Cache-Treffer und die bestehende Request-Zusammenführung bleiben erhalten.
- Android TV Home: Vorsorgliche IPTV-Rail-Artwork-Vorladung beginnt erst nach der Start-Ruhephase und einer Sekunde ohne Fokusnavigation. Weitere Navigation verschiebt nachfolgende Warmup-Aufträge; sichtbare Karten und der fokussierte Hero behalten ihren direkten Ladepfad.
- Android TV: Film-/Serien-Heros in Home und Details verwenden denselben Logo-Anker und eine reservierte Metadatenhöhe. Die lange Details-Beschreibung und Aktionen scrollen unterhalb des Headers, ohne dessen Logohöhe zu verschieben. Beim Fokuswechsel zu den Rails steht wieder der größere Scrollbereich zur Verfügung; mobile Darstellung sowie IPTV-/Collection-Heros bleiben unverändert.
- Android Profile: Hochgeladene Fotos werden unabhängig vom Zeitpunkt der letzten Profilnutzung nach ihrem Avatar-Änderungsstand zusammengeführt. Inline-Bilddaten werden nur mit passender Bildversion übernommen; direkter Profil-Push und vollständiger Account-Sync verwenden dieselbe Merge-Regel.
- Android Profile: Avataränderungen und bewusstes Entfernen erhalten einen eigenen Zeitstempel. Ältere Snapshots ohne Avatarfelder löschen kein neueres Foto; ein neuerer Entfernen-Stand wird nicht durch ein altes Foto wieder aufgehoben. Beim Restore werden neuere lokale Avatarstände vor dem Schreiben/Bereinigen von Bilddateien berücksichtigt.
- Android Profile: Ein nachträglich aus der Cloud restauriertes Foto aktualisiert die betroffene Profilansicht und ihren Bildcache auch bei unveränderter Bildversion. Regressionstests decken stale-device Pushs, Entfernen, Legacy-Snapshots, Bildversionszuordnung und lokale Restore-Benachrichtigungen ab; keine Produktionsprofile im Test verändert.
- Profilfoto-Sync: Für einen verlässlichen Handy-/TV-Abgleich beide Geräte auf den korrigierten Stand aktualisieren. Kein neues Backend-Schema erforderlich; ein echter Zwei-Geräte-Abgleich mit Produktionsprofilen wurde lokal nicht durchgeführt.
- Android-Version: `2.5.068` / Code `469`.

## [2.5.067] - 2026-10-15

- Android TV Home: Die Layout-Einstellungen aller Katalogzeilen werden gemeinsam als profilbezogener Snapshot gelesen statt mit separaten DataStore-Collectorn pro Zeile. Individuelle Poster-/Landscape-Overrides und globale Fallbacks bleiben erhalten.
- Android Home: Fokus-Prefetching startet nur noch über den gemeinsamen Idle-Beobachter. Neue Navigation oder Sidebar-Fokus bricht den aktiven Fokus-Prefetch ab; Hero-Wechsel starten keinen zweiten Fokus-Prefetch mehr.
- Android TV Home: Bei deaktiviertem Smooth Scrolling erfolgt der vertikale Zeilenwechsel ohne Scrollanimation.
- Android Home: Das Ersetzen von Start-Platzhaltern und die Rückkehr aus der Sidebar lösen die Anreicherung der fokussierten Karte auch bei unverändertem Itemindex aus. Während der Startphase zurückgestellter Detail-Prefetch wird verzögert statt verworfen.
- Android Home: Ein gemeinsamer Hintergrund-Loader cached bis zu 64 Trailer-Ergebnisse pro Sprach-/Medienidentität, übernimmt keine Ergebnisse für einen inzwischen anderen Hero und versucht leere Abrufe einmal verzögert erneut. Weitere leere Abrufe erhalten eine Retry-Pause statt einer dauerhaften Sperre bis zum Neustart.
- Android Home: Die Bildvorladung markiert nur tatsächlich in den begrenzten Batch aufgenommene URLs als gestartet, damit weitere Bilder später noch geladen werden können.
- Android: Der fokussierte Abbrechen-Button im App-schließen-Dialog erhält einen Rahmen im aktiven Theme-Akzent; seine neutrale Füllung bleibt erhalten.
- Android Home: Inkrementelle Katalogergebnisse werden nach dem ersten echten Inhalt in 120-ms-Fenstern gemeinsam veröffentlicht. Pro Rail gilt das neueste Ergebnis; Load-Abbruch verwirft offene Updates, der finale Katalogzustand übernimmt sie vorher vollständig.
- Android IPTV: Artwork-Beobachtung und direkte Logo-/Backdrop-Lookups führen die Suche und Kandidatenaufbereitung auf dem IO-Dispatcher statt im aufrufenden UI-Kontext aus. Cache-, Retry- und Abbruchverhalten bleiben erhalten.
- Android Diagnose: Feste Perfetto-Marker kennzeichnen Home-/Rail-/IPTV-Karten-Komposition, gebündelte Rail-Veröffentlichung und Artwork-Kandidatenbewertung ohne Titel oder Zugangsdaten. Eine messbare Verbesserung wird erst anhand einer Vergleichsaufnahme bewertet.
- Android TV Details: Interner Startfokus und sichtbare Play-Markierung liegen beide auf den Aktionen. Die Beschreibung ist kein eigener D-Pad-Fokus-Stopp mehr; oberhalb der Aktionen liegt die obere Navigation. D-Pad-Abwärts wechselt bei Filmen direkt zur nächsten vorhandenen Rail. Auf TV zeigen Serien auch bei nur einer Staffel den Staffelbutton und verwenden konsistent Aktionen, Staffelzeile und Episoden als Fokus-Stops; die mobile Staffelanzeige bleibt unverändert. Der Rückweg zu den Aktionen setzt eine unterbrochene Scrollanimation zurück und positioniert den Hero neu, auch wenn er vorher noch teilweise sichtbar war.
- Android Home: Ein bereits sichtbarer Continue-Watching-Hero bleibt beim Eintreffen vorab geladener Katalogdaten erhalten, auch wenn sein Logo noch fehlt. Teilantworten für denselben Titel bewahren vorhandene Metadaten und übernehmen neue Fortschrittswerte ohne erneuten Titelwechsel. Die Hero-Hydration ergänzt jetzt auch Jahr und Artwork; der Titel bleibt sichtbar, bis das Clearlogo tatsächlich geladen ist.
- Android TV Home: Passende gespeicherte Metadaten werden sofort in den sichtbaren CW-Hero übernommen. Nur das erste CW-Item erhält einen priorisierten Hintergrund-Metadatenabruf vor der Wartephase für den vollständigen Listenrefresh; dessen neue Daten aktualisieren denselben Hero ohne Titelwechsel.
- Diagnose: Die gemeldete Absturzursache ist weiterhin nicht bestätigt. Einzelne Debug-/Emulator-Traces sind kein belastbarer Release-Performancebenchmark.
- Android-Version: `2.5.067` / Code `468`.

## [2.5.066] - 2026-10-13

- Franchises / Studios / Collections: Die Medienkarten in der Sammlungsübersicht zeigen wieder das vollständige Veröffentlichungsdatum (`releaseDate`, z. B. im Format `dd.MM.yyyy`) statt nur das Erscheinungsjahr (`releaseYear`). Fehlt ein genaues Datum, bleibt das Jahr als Fallback erhalten.
- Live-TV-Playeroverlay: Der SENDER-Button wird in der unteren Steuerleiste vertikal zentriert und liegt jetzt auf derselben Mittellinie wie Play/Pause, PROGRAMM und die übrigen Aktionen. Zuvor war er ohne explizite Ausrichtung am oberen Rand der Leiste platziert. Größe, Fokusverhalten und Aktionen bleiben unverändert.
- Live-TV-Playeroverlay: Play/Pause zeigt die orange Akzentfüllung nur bei tatsächlichem Fokus. Ohne Fokus verwendet der Button wie die übrigen Icons einen dunklen Hintergrund mit weißem Symbol, sodass der aktive D-pad-Fokus eindeutig erkennbar bleibt. Die größere Button-/Symbolgröße und die Fokusnavigation bleiben erhalten.
- Android mobil: Sprachkontexte überschreiben nur noch die Sprache statt eine komplette Bildschirmkonfiguration festzuhalten. Der lokalisierte Compose-Kontext wird bei Konfigurationsänderungen aktualisiert, damit Home und Live-TV nach einer Drehung aktuelle Quer-/Hochformat-Abmessungen verwenden.
- Live-TV mobil: Die Touch-Senderübersicht reicht den ermittelten Tablet-Querformatmodus an den Mini-Player weiter. Nach Vollbild → Zurück kann die laufende Übertragung wieder klein neben den Programminformationen stehen, während die Senderliste sichtbar bleibt; die bestehende Android-Ausrichtungsregel bleibt unverändert.
- Home mobil: Hero-Karten berechnen ihre tatsächliche Höhe aus verfügbarer Breite, Seitenverhältnis und Höhenlimit. Die Begrenzung schneidet nicht mehr lediglich eine größere Karte ab; Titel, Metadaten und nachfolgende Katalogzeilen bleiben im Querformat erreichbar.

## [2.5.065] - 2026-10-13

- Remote Config: Katalog-Konfigurationen erhalten `remoteManaged` und `remoteTitle`, damit global vergebene Namen und absichtlich ausgeblendete Kataloge beim Cloud-Sync erhalten bleiben.
- Standardkataloge übernehmen weiterhin aktuelle App-Vorgaben, behalten aber Remote-Namen und Verwaltungsmarker auch dann, wenn der Name dem bisherigen Standard entspricht.
- Add-on-Aktualisierungen behalten globale Katalognamen statt sie durch Manifestnamen zu ersetzen. Die automatische Sport-Katalog-Wiederherstellung respektiert Remote-Ausblendungen.
- Lokales Umbenennen aktualisiert einen vorhandenen Remote-Namen mit, damit spätere Synchronisierungen keine veraltete Bezeichnung wiederherstellen.
- Eine ausdrücklich leere Profil-Katalogliste aktiviert keine Legacy-Kataloge erneut. Ausgeblendete benutzerdefinierte IDs werden nicht durch die Legacy-Wiederherstellung erneut in den Cloud-Export aufgenommen.
- Kompatibilität: Ältere Kataloge ohne die neuen Felder behalten ihr bisheriges Verhalten.
- Release: APK-Version `2.5.065`, Android-Versionscode `466`. Veröffentlichung über den bestehenden Android-Publish-Workflow nach Push auf `main`.

## [Web 1.0.067] - 2026-10-13

- Remote Config: Globale Katalognamen bleiben bei Standardkatalog-Abgleich und deutscher Lokalisierung erhalten; Verwaltungsmarker werden beim Normalisieren weitergereicht.
- Cloud-Import: Eine ausdrücklich leere Profil-Katalogliste bleibt leer und reaktiviert keine alten benutzerdefinierten Kataloge aus dem Legacy-Bestand.
- Lokales Umbenennen eines Remote-Katalogs hält Name, Android-Titel und vorhandenen Remote-Namen konsistent.
- Katalog-Sichtbarkeit übernimmt auch Android-Ausblendelisten für Add-ons und benutzerdefinierte Quellen. Erneutes Aktivieren im Web bereinigt die passenden Cloud-Ausblendelisten, statt den Katalog auf Android weiterhin verborgen zu halten.
- Release: Web-Version `1.0.067`; Paketmanifest und Lockfile einschließlich Root-Paketversion sind synchron. Veröffentlichung über den bestehenden Web-Publish-Workflow nach Push auf `main`.

## [Backend 1.0.023] - 2026-10-13

- Remote Config: Kataloge global hinzufügen/aktualisieren, umbenennen, aktivieren/deaktivieren und ausgewählt entfernen/ausblenden.
- Quellen: Trakt- und MDBList-Listen per URL; eingebaute Kataloge aus vorhandenen Cloud-Konfigurationen und Add-on-Kataloge aus gespeicherten Konfigurationen bzw. installierten Manifesten.
- Add-on-Kataloge werden nur Accounts mit derselben installierten Add-on-Instanz zugeordnet. Das Add-on wird nicht automatisch installiert; Anbieter-Verbindungen und API-Schlüssel bleiben Voraussetzung.
- Entfernen löscht benutzerdefinierte Listen. System-, Add-on- und Heimserver-Kataloge erhalten eine deaktivierte Konfiguration samt passender Ausblendeliste, statt beim nächsten automatischen Abgleich erneut sichtbar zu werden.
- Katalogänderungen setzen die profilbezogenen Katalog-Sync-Zeitstempel. Umbenennen erhält Quelladressen und Collection-Metadaten; die Bestandsübersicht zeigt keine Katalog-URLs.
- Sicherheit und Geltungsbereich bleiben unverändert: Vorschau, Bestätigung mit `ALLE ACCOUNTS`, Konfliktprüfung, atomare Snapshot-/Audit-Updates, bestehende Profile und ausdrücklich übersprungene Accounts ohne Snapshot/Profile. Keine Vorgaben für zukünftige Accounts.
- Rollout: Aktualisierte APK, WebUI und Backend gemeinsam verteilen, bevor Remote-Namen und dauerhaft ausgeblendete automatisch erzeugte Kataloge genutzt werden. Keine Datenbankmigration erforderlich.
- Release: Backend-Version `1.0.023`; Paketmanifest und Lockfile sind synchron. Veröffentlichung über den bestehenden Backend-Publish-Workflow nach Push auf `main`; tatsächlicher Build-/Deployment-Erfolg wird separat durch die Workflows bestätigt.
- Validierung: 54 gezielte Backend-Tests, 31 Web-/Cloud-/Katalog-Tests und TypeScript-Prüfung sowie 7 Android-Katalogtests erfolgreich. Lokaler Browser-Test prüft alle vier Quelltypen und Hinzufügen, Umbenennen, Deaktivieren und Entfernen samt Vorschau/Bestätigung; keine Produktionsaccounts verändert.

## [2.5.064] - 2026-10-12

- Android: MDBList verwendet echte TV-Material-Buttons wie der Exitdialog statt manuell gezeichneter Fokuszustände; eine Fokusgruppe hält die D-pad-Navigation innerhalb des Dialoginhalts.

- Android: TV-Hero für Recently Watched TV und Favorite TV zeigt Sender-/Gruppentrenner in Theme-Akzent, einschließlich eingebetteter Texttrenner.
- Android: Fokussierte Abbrechen-Buttons bei Trakt/SIMKL/Heimserver und Discord verwenden jetzt volle Akzentfüllung mit kontrastierender Schrift auch beim initialen Fokus. MDBList-Aktionen übernehmen Höhe und neutralen/primären Fokuslook des Exitdialogs.

- Android: Marvel nutzt in Filme/Serien/Timeline ausschließlich die drei offiziellen Addon-Quellen. Alte beigemischte MCU-IDs werden auch in gespeicherten Profilkatalogen ersetzt; die falsche Agatha-ID `tv:202412` erzeugte den japanischen Fremdeintrag.
- Android: Alle Collection-/Franchise-Karten zeigen Release-Jahre statt kompletter Release-Daten in Theme-Akzent, einschließlich der Marvel-Timeline. Metadaten-Trenner auf Home und Details verwenden ebenfalls Theme-Akzent.
- Android: Discord-Pairing erhält den gemeinsamen Skin-/Gradient-/Button-Stil mit echtem Button-Fokus und Akzentrahmen.
- Android: Heimserver-Trennung entfernt zugehörige Kataloge auch bei leerer Kandidatenliste. Start-/Settings-Abgleich bereinigt verwaiste Heimserver-Kataloge; eine noch nicht geladene Bibliotheksliste bleibt geschützt. Andere Katalogquellen und Profile bleiben erhalten.

- Android: Ursache der veralteten Marvel-Timeline im Emulator nachgewiesen: HTTP-Cache enthielt eine Antwort vom 10. Oktober mit 69 statt aktuell 87 Einträgen; das Addon setzt 21 Tage Cache-Gültigkeit. Die Timeline revalidiert jetzt beim Öffnen per `Cache-Control: no-cache`, hält aber beim Nachladen denselben Snapshot. Regressionstest prüft den echten HTTP-Cache-Pfad von 69 auf 87 Einträge.
- Android: Marvel-IMDb-Auflösung berücksichtigt Filme und Serien unabhängig vom fehlerhaften Addon-Typ (z. B. „The Punisher: One Last Kill“). Fehlende Landschaftsbilder werden zusätzlich über TMDB-Bilder gesucht; die Timeline verwendet keine Hochformat-Poster mehr als Landscape-Fallback.
- Android Debug: Log-Tag `MarvelTimeline` zeigt revalidierten Snapshot, rohe Addon-Positionen, aufgelöste Identität, Landschaftsbildstatus, Seitenübergänge und tatsächlich fokussierte Karten.

- Android: Marvel-Addon-Timeline erhält pro Eintrag einen eigenen Kartenschlüssel, damit mehrere Staffeln derselben Serie beim Nachladen nicht zusammenfallen. Ein nicht auflösbarer Eintrag bleibt als gekennzeichnete Karte sichtbar statt die Seite abzubrechen; Details öffnen nur mit echter aufgelöster Identität.
- Android: Marvel-Landschaftsbilder werden separat aus Metadaten ergänzt, ohne Addon-Titel oder Reihenfolge zu ersetzen. Fehlende Landschaftsbilder zeigen das Hochformat-Poster eingepasst statt zugeschnitten. Der komplette Addon-Snapshot bleibt während des Nachladens stabil; ein Regressionstest verwendet die echte Antwort mit 87 Einträgen.
- Android: Trakt-/SIMKL-/Heimserver-Abbrechen und MDBList-Buttons zeigen den Fokus mit Akzentrahmen. MDBList kann per D-Pad zwischen Eingabefeld und Aktionen wechseln; Eingabe-OK und Links/Rechts werden nicht mehr vom Dialog abgefangen.

- Android: Marvel-Timeline rendert die echten Addon-Karten direkt aus dem vollständigen Katalog statt sie über TMDB-Details neu aufzubauen und bei Metadatenfehlern zu entfernen. Titel, Poster, Beschreibung und Position stammen vom Addon; echte aufgelöste TMDB-Identitäten bleiben für Navigation erhalten. Das camelCase-Feld tmdbId wird neben tmdb_id unterstützt.

- Android: Quellen aktualisieren und Beim Host bestellen verwenden beide den ursprünglichen neutralen Aktualisieren-Stil: helle Schrift, Akzent-Icon, graue Fokusfüllung und Akzentrahmen statt voller Akzentfüllung.
- Android: Addon-Kataloge behalten die ursprüngliche Reihenfolge auch bei gemischten direkten TMDB- und aufgelösten IMDb-IDs. Timeline-Erweiterungen hängen neu aufgelöste Einträge nicht mehr hinter alte Cache-Einträge. Die MyStreamNet-Marvel-Timeline wird im IPTV-only-Modus nicht auf bereits verfügbare Titel reduziert.

- Android: StreamNet TV unterstützt ausdrücklich per Remote Config gesetzte Server über das Playlist-Feld `streamNetHostOverride`. Ein eigener Remote-Host wird nicht mehr automatisch auf den im APK eingebauten Xtream-Server zurückgesetzt.
- Android: Der Remote-Host bleibt beim Cloud-Import, bei der Playlist-Normalisierung, beim lokalen JSON-Laden und beim erneuten Cloud-Export erhalten. Ohne Remote-Vorgabe bleibt die bisherige Host-Migration unverändert.
- Android: StreamNet TV behält die feste Playlist-ID `streamnet_tv`. Das Entfernen der Konfiguration lässt weiterhin den leeren, deaktivierten Systemeintrag bestehen; vorhandene Playlist-Limits bleiben unverändert.
- Rollout: Für eigene StreamNet-TV-Hosts muss die aktualisierte APK vor Nutzung dieser Remote-Konfiguration verteilt werden. Ältere Apps können den eingebauten Host beim nächsten Sync wiederherstellen.
- Validierung: 9 gezielte Android-Playlist-Tests erfolgreich, einschließlich Remote-Host-Erhalt, JSON-Kompatibilität und unveränderter Host-Migration ohne Override.
- Status: Noch nicht veröffentlicht; Versionsnummer und Versionscode wurden durch diese Änderungen nicht erhöht.

## [Web 1.0.066] - 2026-10-12

- WebUI: Playlist-Typen, Cloud-Einlesen und Laufzeit-Normalisierung erhalten das Feld `streamNetHostOverride`, damit eine per Remote Config gesetzte StreamNet-TV-Adresse beim Web-/Android-Sync nicht verloren geht.
- WebUI: Xtream-Konfigurationen aus Remote Config verwenden reguläre M3U-/EPG-Adressen und bleiben mit der bestehenden Playlist-Verarbeitung kompatibel.
- Validierung: 13 gezielte Web-/Cloud-Tests erfolgreich; TypeScript-Prüfung bestanden. Ein Regressionstest prüft den Erhalt der Remote-Host-Vorgabe.
- Status: Noch nicht veröffentlicht; die Web-Versionsnummer wurde nicht erhöht. Der neue Admin-Bereich wird vom Backend ausgeliefert, nicht von der separaten WebUI.

## [Backend 1.0.022] - 2026-10-12

- Adminpanel: Neuer Navigationsbereich **Remote Config** mit Regler-Icon für globale Playlist- und Add-on-Verwaltung über alle registrierten Accounts, unabhängig von Suche, Seitenaufteilung und Online-Filter.
- Remote Config: Playlists und Add-ons global hinzufügen bzw. anhand derselben ID aktualisieren, vorhandene Einträge bearbeiten, ausgewählte Einträge entfernen oder alle Playlists bzw. Add-ons leeren.
- Geltungsbereich: Hinzufügen erreicht alle bestehenden Profile konfigurierbarer Accounts. Bearbeiten und ausgewähltes Entfernen treffen nur vorhandene Einträge mit der gewählten ID. Accounts ohne Cloud-Snapshot oder Profile werden ausdrücklich als übersprungen gezählt. Keine automatischen Vorgaben für zukünftige Accounts oder Profile.
- Playlists: Bearbeiten erhält die Playlist-ID und zusätzliche profilbezogene Eigenschaften; Name, M3U-/EPG-Adressen sowie die angezeigten Aktivierungs-/Importoptionen werden ersetzt. Eine leere EPG-Adresse entfernt die EPG-Konfiguration. Entfernen bereinigt passende profilbezogene Legacy-URL-Felder; vollständiges Leeren entfernt auch die alten M3U-/EPG-Felder.
- Xtream Codes: Separate Eingabefelder für Server, Benutzername und Passwort erzeugen korrekt kodierte `get.php`- und `xmltv.php`-Adressen. Gemeinsame Zugangsdaten werden für alle Zielaccounts identisch gesetzt; dies ist keine individuelle Benutzerbereitstellung.
- StreamNet TV: Eigener Playlist-Typ konfiguriert die feste System-ID `streamnet_tv` statt einer zusätzlichen benutzerdefinierten Playlist und setzt eine ausdrückliche Remote-Host-Vorgabe.
- Xtream / StreamNet TV: Die Aktion **nur Host ändern** erhält individuelle Zugangsdaten, Playlist-ID, Name, Aktivierung und Importoptionen bestehender Einträge. Xtream-URLs und ältere Host-/Benutzer-/Passwort-Triplets werden unterstützt; vorhandene `type`-/`output`-Parameter bleiben erhalten. M3U-/EPG-Adressen werden neu aufgebaut und zwischengespeicherte Ablaufprüfungen zurückgesetzt.
- Validierung: Ungültige Serveradressen, fehlende Zugangsdaten oder ein unpassendes StreamNet-TV-Ziel werden ausdrücklich abgelehnt. Fehlende bzw. ungültige Xtream-Zugangsdaten eines betroffenen Eintrags brechen die gesamte Aktion ab, statt einzelne Fehler still zu überspringen.
- Add-ons: Manifest- bzw. Stremio-Links werden über den bestehenden Manifest-Lader verarbeitet. Eine Link-Änderung ersetzt die alte Instanz-ID und erhält bestehende profilbezogene Aktivierungswerte. Die Aktivierungsoption gilt für neue Profilzuordnungen.
- Absicherung: Eine schreibfreie Vorschau zeigt geänderte, unveränderte und übersprungene Accounts. Anwenden erfordert die genaue Bestätigung **ALLE ACCOUNTS**. Zwischenzeitliche Account-/Snapshot-Änderungen führen zu HTTP 409 und erfordern eine neue Vorschau; globale Aktionen werden nicht automatisch wiederholt.
- Speicherung: Alle Änderungen und Audit-Einträge laufen gemeinsam in einer PostgreSQL-Transaktion. Jeder tatsächlich geänderte Account erhält eine neue Cloud-Revision, aktualisierte Sync-Zeitstempel, `source = 'admin'` und einen `global_`-Audit-Eintrag mit gemeinsamer Batch-ID. Unveränderte und übersprungene Accounts erhalten keine neue Revision. Audit-/Validierungsfehler verhindern eine teilweise erfolgreiche Aktion.
- Sicherheit und Rückmeldung: Globale Endpunkte akzeptieren nur Admin-Tokens. Die Bestandsauswahl zeigt Namen, IDs und Account-Anzahlen ohne gespeicherte Playlist-URLs oder Zugangsdaten. Globale Requests erhalten eigene Log-Aktionsnamen; Formularstatus und Toast bleiben getrennt.
- API: `GET /admin-api/global`, `POST /admin-api/global/preview` und `PATCH /admin-api/global/snapshot`; zusätzliche Operation `change_xtream_host` für Host-Wechsel mit individuellen Zugangsdaten.
- Validierung: 46 gezielte Backend-/Admin-/Logging-Tests erfolgreich. Browserprüfung mit isolierten Testaccounts für Aktionswechsel, Xtream-/StreamNet-TV-Eingabe, Host-Wechsel, Vorschau, Bestätigung und Abbruch; keine echten Accounts verändert.
- Rollout: Backend und Adminoberfläche neu deployen; für den Erhalt der Host-Vorgabe auch die aktualisierte WebUI ausrollen. Eigene StreamNet-TV-Hosts benötigen zusätzlich die aktualisierte APK. Keine neue Datenbankmigration erforderlich. Geräte übernehmen Änderungen beim nächsten Cloud-Pull.
- Status: Noch nicht live deployed; die Backend-Versionsnummer wurde nicht erhöht. Bedienung und API sind zusätzlich im [Backend-Handbuch](backend-cloud/README.md#remote-config-global-playlists-and-add-ons) dokumentiert.

## [2.5.063] - 2026-10-12

- Android: Plex-, Jellyfin- und Emby-Überschriften in den Heimserver-Pairinghinweisen verwenden die aktive Akzentfarbe und eine stärkere Schrift.

- Android: Heimserver-Code-Dialog erklärt Plex-Erkennung und Netzwerkerreichbarkeit, Jellyfin Quick Connect und den separaten Emby-Anmeldeweg. Hinweise stehen vollständig im scrollbaren Formular.
- Android: Plex-Link-QR und Anmeldebutton belegen den kurzen Code über den von der Plex-Seite verwendeten token-Parameter vor; Bestätigung bleibt erforderlich. Scheitert nach der Kontofreigabe die Serververbindung, erscheint ein verständlicher Netzwerkhinweis mit erhaltener Fehlerursache.

- Android: Plex-Pairing verwendet kurze Link-Codes statt langer Auth-Codes; QR-Code und mobile Anmeldung führen zu plex.tv/link. Deutsche und englische Hinweise erklären die Code-Eingabe. Jellyfin Quick Connect bleibt unverändert.
- Android: Trakt und SIMKL zeigen während des laufenden Autorisierungs-Pollings denselben Ladeindikator wie Heimserver-Pairing.

- Android: Auch Trakt- und SIMKL-Aktivierungsdialoge verwenden den Exit-Stil: abgerundete Karte mit Akzentverlauf, Icon-Kopfzeile, hervorgehobener Aktivierungscode und neutraler Abbrechen-Button. QR-Code, Autorisierungsstatus sowie mobile Aktionen zum Öffnen der Anmeldeseite und Kopieren des Codes bleiben erhalten.

- Android: Oberfläche steht in der TV-Einstellungsnavigation an erster Stelle der Kategorie Profile. Addons aktualisieren und Addon hinzufügen stehen auf TV vor den installierten Addons; D-Pad-Fokus, Scrollziele und Aktionszuordnung folgen der neuen Reihenfolge.
- Android: MDBList-Verbindung und Katalogsuche verwenden den neuen Dialogstil mit Akzentverlauf, abgerundeter Karte, klarer Kopfzeile und neutralen bzw. akzentfarbenen Buttons. Der MDBList-Dialog bleibt auch auf TV auf eine kompakte Breite begrenzt; die Katalogsuche behält Platz für Ergebnisse und beide Eingabewege.

- Android: Gemeinsame Einstellungs-Eingabedialoge (unter anderem Addon, Heimserver, IPTV und Katalog) im neuen Exit-Dialog-Stil: kompaktere TV-Breite, weiche Ecken, dezenter Akzentverlauf, klarere Abstände und abgerundete Eingabefelder. Abbrechen und Einfügen verwenden neutrale Konturen, Bestätigen eine Akzentfüllung mit kontrastierender Fokusschrift. Tastatur-, Einfüge- und D-Pad-Verhalten bleiben unverändert.

- Android: Neuer profilbezogener Beschreibungsmodus unter Darstellung: Der TV-Home-Hero scrollt wahlweise langsam automatisch (bisheriger Standard) oder zeigt vier Zeilen mit Ellipsis. Die Einstellung wird live übernommen und per Cloud synchronisiert; ältere Backups überschreiben sie nicht.
- Android: Details zeigen den vollständigen Beschreibungstext direkt im Hero, auf TV mit breiterer Textfläche und ohne Ellipsis oder Text-Autoscrolling. Logo, Metadaten, Beschreibung und Aktionen bilden einen gemeinsamen Seitenabschnitt; bei sehr langen Texten bewegt das D-Pad die gesamte Seite. Der separate Beschreibungsblock entfällt, Home-Hero-Einstellungen bleiben unverändert.
- Android: Überarbeiteter Beenden-Dialog mit Akzentverlauf und klarer Titelhierarchie. Buttons verwenden den Stil des Discord-Dialogs: Abbrechen mit neutraler Kontur und grauer Fokusfüllung; App schließen mit dezenter Akzentfüllung und Akzentkontur, im Fokus vollflächig in Akzentfarbe mit kontrastierender Schrift. Kein Zoom; Abbrechen bleibt vorausgewählt.
- Android: Die vollständige Beschreibung im TV-Detail-Hero nutzt eine schmalere Textfläche (56 statt 68 Prozent), damit mehr vom Hintergrundmotiv sichtbar bleibt. Der volle Text und die Seitennavigation bleiben erhalten.

- Android: Beim Öffnen eines Suchergebnisses (auch KI-Suche und D-Pad-Auswahl) und beim Verlassen des aktiven Suchbildschirms werden Suchbearbeitung, Eingabefokus und Bildschirmtastatur beendet. Die Suche darf die Tastatur nur im aktiven Bildschirm öffnen, damit kein alter Eingabefokus bis in Details oder Wiedergabe erhalten bleibt.

- Android: Die JSON-Response-Absicherung gilt zentral für alle 15 Gson-basierten Retrofit-Konfigurationen, nicht nur TVDB (unter anderem TMDB, Kitsu/Stream-API, Trakt und Cloud-APIs). JSON-Parsingfehler werden mit ursprünglicher Ursache und Antwortmodell als IO-Anfragefehler weitergereicht; es werden keine leeren Erfolgsantworten erfunden. Gültige Antworten und Request-Serialisierung bleiben unverändert.

## [2.5.062] - 2026-10-10

- Android: Ungültige JSON-Antworten der TVDB-API werden bereits im Retrofit-Response-Converter in behandelbare IO-Anfragefehler umgewandelt, insbesondere ein Objekt statt einer Liste bei `data`. Die bestehende IPTV-Artwork-Fehlerbehandlung protokolliert den Fehler und kann erneut laden, statt die App zu beenden. Gültige Such-/Artwork-Listen und Login-Antworten bleiben unverändert.

- !!!! ES KANN SEIN DASS BEIM UPDATE EIN PARSING FEHLER PASSIERT. EINFACH NEU INSTALLIEREN UND CLOUD VERBINDEN !!!!!

- Android-Version `2.5.062` / Code `463`.

## [2.5.061] - 2026-10-10

- Android: Die JSON-Response-Absicherung gilt zentral für alle 15 Gson-basierten Retrofit-Konfigurationen, nicht nur TVDB (unter anderem TMDB, Kitsu/Stream-API, Trakt und Cloud-APIs). JSON-Parsingfehler werden mit ursprünglicher Ursache und Antwortmodell als IO-Anfragefehler weitergereicht; es werden keine leeren Erfolgsantworten erfunden. Gültige Antworten und Request-Serialisierung bleiben unverändert.

- Android: Marvel-Timeline-Unterrubriken verwenden die aktive Akzentfarbe. Fehlgeschlagene HTTP-/Netzwerk-Metadatenabfragen einzelner Einträge blockieren nicht mehr die ganze Seite: Die Karte bleibt mit exaktem Label, echtem Detail-Ziel und lokalisiertem Fehlerhinweis erhalten; spätere Phasen können weiter geladen werden. Fehlgeschlagene Metadaten werden nicht als erfolgreich geladen gecacht.

- Android: Marvel-Timeline-Unterrubriken verwenden deutsche bzw. englische Originaltexte der Website entsprechend der App-Sprache. Auch die Kartenbegriffe Film/Movie und Folgen/Episodes sind lokalisiert; Titel, Reihenfolge und Navigationsziele bleiben erhalten.

- Android: Die Marvel-Timeline zeigt zusätzlich alle 15 deutschen Unterrubriken der Website als thematisierte, vollbreite Abschnittsüberschriften. Die 168 Karten bleiben in derselben Reihenfolge; Pagination, sichtbare Karten und Fokuswiederherstellung berücksichtigen die zusätzlichen Überschriften. Andere Sammlungen bleiben unverändert.

- Android: Die Marvel-Timeline verwendet den geprüften Abruf der Story-Reihenfolge von marvelwatchlist.com/de/ vom 10.10.2026 mit 168 getrennten Karten und den Labels der Prüfliste, einschließlich Typ, Staffeln und Episodenblöcken. Abspannszenen führen zu den zugehörigen Film-/Seriendetails, nicht zu erfundenen eigenständigen Quellen. Diese Timeline wird auch im IPTV-only-Modus vollständig angezeigt; Quellenverfügbarkeit wird erst in den Details geprüft. Filme/Serien-Reiter und andere Timelines bleiben unverändert. Der Stand ist ein gebündelter Snapshot, kein Live-Scraping.

- Android: Nur die Franchise-Reiter Filme und Serien werden nach Veröffentlichungsdatum aufsteigend sortiert (älteste zuerst), bei Serien nach Erstausstrahlung. Die Sortierung erfolgt vor der Seiteneinteilung; fehlende Datumsangaben stehen am Ende. Timeline und andere Sammlungen behalten ihre bisherige Reihenfolge.
- Android: Die Harry-Potter-Franchise enthält zusätzlich die neue Serie über die feste TMDB-Referenz `tv:224377`. Die bisherigen Filmquellen bleiben erhalten; die Serienkarte verwendet reguläre TMDB-Metadaten und setzt keine verfügbaren Abspielquellen voraus.
- Android-Version `2.5.061` / Code `462`.

## [2.5.060] - 2026-10-10

- Android: Nur die Franchise-Reiter Filme und Serien werden nach Veröffentlichungsdatum aufsteigend sortiert (älteste zuerst), bei Serien nach Erstausstrahlung. Die Sortierung erfolgt vor der Seiteneinteilung; fehlende Datumsangaben stehen am Ende. Timeline und andere Sammlungen behalten ihre bisherige Reihenfolge.

- Android: Die Harry-Potter-Franchise enthält zusätzlich die neue Serie über die feste TMDB-Referenz `tv:224377`. Die bisherigen Filmquellen bleiben erhalten; die Serienkarte verwendet reguläre TMDB-Metadaten und setzt keine verfügbaren Abspielquellen voraus.

- Android TV: Beim Verlassen von Home erscheint eine Bestätigung zum Schließen der App. Das Popup verwendet Theme-Oberflächen, ein dezentes Schließen-Symbol und kompakte, gleich große abgerundete Buttons mit zentrierter Beschriftung und Akzentrahmen statt farbiger Fokusfüllung oder Zoom. „Abbrechen“ ist vorfokussiert und Zurück verwirft die Bestätigung.
- Android TV: In der gesamten TVUI-Navigation (auch Home, Mediathek, Suche, Details und Einstellungen) wird „Downloads“ nur angezeigt, solange die Download-Liste mindestens einen Eintrag enthält. Die Navigation aktualisiert sich live beim Hinzufügen oder Entfernen von Downloads; der fokussierte Navigationseintrag bleibt beim Ein-/Ausblenden erhalten. Die mobile Navigation bleibt unverändert.
- Android TV: IPTV-VOD-Titelsuche gibt bei Fallbacks keine Ergebnisse mehr nur wegen einzelner gemeinsamer Titelwörter aus. Titel müssen nach Normalisierung exakt übereinstimmen; bekannte Erscheinungsjahre dürfen höchstens ein Jahr abweichen. ID-Treffer bleiben bevorzugt, und derselbe strengere Titelabgleich gilt auch für Episoden-/Serien-Fallbacks.
- Android TV: Home-Skeletons verwenden jetzt die Oberflächenfarben des aktiven Themes statt einer fest codierten bläulich-violetten Palette. Der aktive Akzentton wird nur dezent zur Shimmer-Mitte gemischt; Poster- und Querformat-Rails behalten passende Kartenkonturen.
- Android TV: Beim Trakt-Abgleich der Merkliste wird der Repository-Cache nicht mehr vorübergehend geleert. Die synchronisierte Liste ersetzt den Cache direkt, damit die Merkliste beim Zurückkehren aus einer Detailansicht nicht kurzzeitig als leer erscheint.
- Android TV: Beim Öffnen des Netflix-TV-Layouts kann die Programmbild-Suche den TVDB-Such-/Artwork-Fallback aufrufen. Ungültiges JSON aus diesen IPTV-Artwork-Anfragen (unter anderem ein Objekt, wo `data` als Array erwartet wird) wird als wiederholbarer Antwortfehler behandelt statt als gültiger leerer Treffer oder ungefangene Gson-Ausnahme.
- Android-Version `2.5.060` / Code `461`.

## [2.5.059] - 2026-10-10

- Android TV: Der Quellendialog markiert fokussierte Quellen, Filter, Addon-Tabs und Aktualisieren-/Anfragen-/Download-Aktionen nur mit dem Akzentrahmen statt mit einer farbigen Fokusfüllung. Neutrale Grundflächen und Auswahlmarkierungen bleiben erhalten; Texte und Icons bleiben auf dunklem Hintergrund lesbar. Mobile Darstellung und Quellenbedienung bleiben unverändert.
- Android TV: Das Download-Symbol und sein Rahmen sind im Quellendialog ohne Fokus neutral grau; erst beim Fokus wird die Akzentfarbe verwendet. Die fokusabhängige Hintergrundfüllung bleibt entfernt.
- Android-Version `2.5.059` / Code `460`.

## [2.5.058] - 2026-10-10

- Android: Der Home-Hero zeigt beim Nachladen einer fehlenden Beschreibung keinen englischen Ersatztext mehr. Der Beschreibungsbereich bleibt stabil reserviert; vorhandene Beschreibungen werden auch bei leerem Hero-Override verwendet. Ersatztexte außerhalb des Heros verwenden die vorhandene Übersetzung.
- Android: Home veröffentlicht die erste TMDB-Seite und jeden fertigen Zusatzkatalog unabhängig von langsameren Reihen. Zusatzkataloge starten parallel zu TMDB mit begrenzter Parallelität und behalten die Profilreihenfolge; vorhandene Inhalte bleiben bedienbar.
- Android: TMDB-Reihen werden nach der ersten Seite auf bis zu 40 Einträge erweitert. Zusatzkataloge laden mit einem gleichzeitigen Kataloglauf auf Geräten mit wenig RAM und zwei auf anderen Geräten. Späte Anfangsergebnisse kürzen keine passenden Seiten, die beim Scrollen bereits nachgeladen wurden; fehlgeschlagene Zusatzkataloge behalten vorhandene Cache-Inhalte.
- Android: Lokale TV-Favoriten erscheinen bereits vor dem Addon-/Home-Server-Katalogabgleich. Der bisherige zusätzliche Startaufschub für gecachte Home-Inhalte entfällt; Artwork-Warmups bleiben verzögert.
- Android: Gleichzeitige Home-Reload-Auslöser werden zu einem Folgelauf zusammengefasst, statt laufende Kataloganfragen immer wieder abzubrechen. Profil- und Sprachwechsel verwerfen weiterhin alte Ergebnisse. Katalogänderungen außerhalb des laufenden Abgleichs starten das Laden neu, damit entfernte und umsortierte Reihen zeitnah berücksichtigt werden.
- Android: TV-Favoriten und zuletzt verwendete TV-Sender werden aus dem lokalen Snapshot vor den TMDB-/Zusatzkatalogen veröffentlicht. Späte Logo-Antworten ersetzen keine inzwischen aktualisierten Home-Reihen oder fokussierten Hero-Einträge mehr.
- Android: Sichtbare TV-Karten, der Home-Hintergrund und die Sendungsdetails beobachten gemeinsame Artwork-Ergebnisse. Später gefundene Bilder ersetzen den Fallback ohne vollständigen Home-Reload; vorübergehende Netzwerkfehler werden während der Anzeige nach einer Minute erneut versucht.
- Android: Fanart und Logo teilen die Sendungssuche. Fehlgeschlagene oder abgebrochene Suchen werden nicht als vollständige Suchergebnisse oder als zehnminütiger „kein Treffer“ gespeichert. Echte fehlende Treffer behalten ihre bisherige Cache-Dauer.
- Android: Lokale `HomePerf`-Diagnosen unterscheiden TV-Reihen, TMDB-Ergebnisse, Zusatzkataloge und die Veröffentlichung der Katalogreihen. Eine allgemeine Beschleunigung auf realen Geräten ist damit noch nicht nachgewiesen.
- Android: Bei einer noch nicht gestarteten Serie zeigt der Abspielbutton „Start S01 E01“. Das Nachladen der Episoden, die Rückkehr zur Detailseite und die Anime-Staffelzuordnung ersetzen den Start-Text nicht mehr fälschlich durch „Fortsetzen“. Vorhandene Wiedergabepositionen und spätere Episodenziele behalten die Fortsetzen-Beschriftung.
- Dokumentation: Der Android-Quellenabgleich für das NZB-Profil `cyb3rgh05t` (Profil 04) beschreibt Sortierung, Filter und Darstellung einschließlich der Grenzen des statischen Abgleichs; die aktive serverseitige Profilauswahl wurde nicht anhand einer Live-Antwort bestätigt. Die IPTV-Artwork-Dokumentation erläutert die progressive Home-Ladekette und den leeren Hero-Beschreibungsbereich beim Nachladen.
- Validierung am 10.10.2026: 67 gezielte Tests für Artwork, Sendungstitel, Home-Reihen, progressive Katalogveröffentlichung und Serien-Abspielbeschriftung bestanden. Nach der Hero-Korrektur bestanden zusätzlich die erneut ausgeführten 37 Home-Reihentests einschließlich zweier neuer Beschreibungsprüfungen. Debug-APK-Builds und Emulator-Updates waren erfolgreich; App-Daten wurden nicht gelöscht.
- Emulatorbeobachtung: Der Nutzer bestätigte nachladende Sendungsbilder sowie früh bedienbares Home mit funktionierendem Scrollen und Öffnen. Beobachtete cachegestützte Läufe veröffentlichten lokale TV-Reihen nach etwa 0,1–0,7 Sekunden und Katalogreihen nach etwa 0,4–0,94 Sekunden ab Beginn des Home-Laufs. Dies sind keine Zeiten bis zum Wiedergabestart und kein kontrollierter Vorher-/Nachher-Vergleich; Activity-Kaltstart und Frame-Messungen belegen bislang keine allgemeine Beschleunigung auf realen Geräten.
- Auslieferungsstand: Nur lokale Debug-Updates auf dem Emulator; Android-Version bleibt `2.5.058` / Code `459`. Kein Versionssprung, Commit, Push oder Produktionsrelease für diese Änderungen.

## [2.5.057] - 2026-10-07

- Android: Home („Favorite TV“ und „Recently Watched TV“) und das Netflix-Live-TV-Layout teilen den Cache für Sendungsfanarts und -logos. Gleichzeitige Anfragen für dieselbe Sendung werden zusammengefasst; Sprache und die Filmbewertung anhand der Laufzeit bleiben getrennt.
- Netflix-Live-TV verwendet dieselben senderbezogenen Ersatzbilder wie Home. Kategorie- und Länderfilter ändern die Senderauswahl, nicht mehr das Ersatzbild; Länderkennung aus Sendergruppe und -name wird auf beiden Screens gleich ausgewertet.
- Fehlende Artwork-Treffer werden gemeinsam zehn Minuten gespeichert und bei Daten-/Playlist-Refresh freigegeben. Fehlgeschlagene oder abgebrochene Anfragen werden nicht als erfolgreiche Cache-Ergebnisse gespeichert.
- Der gemeinsame Cache ist auf jeweils 256 Fanarts und Logos begrenzt. Bereits gefundene Bild-URLs werden beim Wechsel zwischen Home und Live TV wiederverwendet; eine Beschleunigung des gesamten Home-Starts wurde nicht gemessen. Unterschiedliche EPG-Aktualisierungsstände bei Sendungswechseln bleiben möglich.
- 46 Regressionstests prüfen unter anderem gemeinsame Treffer, parallele Anfragen, Sprache/Laufzeit, Ablauf fehlender Treffer, Refresh, Fehler/Abbruch, Cache-Begrenzung und senderbezogene Ersatzbilder.
- Android-Version: `2.5.057` / Code `458`.

## [2.5.056] - 2026-10-07

- Im Profilselector steht „StreamNet Cloud“ jetzt als gleich große Kachel direkt neben „Profil hinzufügen“. Die Cloud-Kachel behält ihre goldenen StreamNet-Akzente und bleibt nach erfolgreicher Verbindung ausgeblendet.
- Android-Version: `2.5.056` / Code `457`.

## [Web 1.0.065] - 2026-10-06

- IPTV-Fallback löst bereits vorhandene App-Relay-URLs derselben Origin vor dem Aufbau neuer Wiedergabeversuche zur ursprünglichen Provider-URL auf. Dadurch werden App-Proxy-Links nicht erneut als Media-Ziel an Proxy oder Resolver geschickt.
- Audio-Konvertierung erhält die Provider-URL statt eines verschachtelten App-Relay-Links. Bereits konvertierte Streams werden direkt abgespielt und nicht erneut durch die IPTV-Provider-Fallback-Kette geschickt.
- Der explizite MPEG-TS-Test bleibt TS-only; normaler STREAMNET-Live-Start behält HLS mit begrenztem TS-Fallback.
- Ungültige oder zu tief verschachtelte Relay-URLs melden einen Fehler; fremde Proxy-Origins werden nicht entpackt. Bestehende serverseitige Hostbeschränkungen bleiben unverändert.
- Regressionstests prüfen bestehende und verschachtelte App-Relay-Links, unveränderte Konvertierungs-/Fremd-URLs sowie ungültige Relay-Ziele. Die gekürzten Produktionsrequests allein belegen nicht die Ursache aller gemeldeten HTTP-502-Antworten.
- Web-Version: `1.0.065`. Android bleibt bei `2.5.055` / Code `456`.

## [2.5.055] - 2026-10-06

- Continue Watching ist zwischen Android und Web angeglichen: aktive Resume-Einträge werden vor abgeschlossenen Einträgen bevorzugt, Position und Fortschritt stammen aus demselben Datensatz. Anzeigegrenzen und Prozent-Rundung sind vereinheitlicht.
- Cloud-Verlauf ohne `user_id` wird dem authentifizierten Konto zugeordnet, statt beim Einlesen die gesamte Liste zu verwerfen. Episoden bleiben bis zur Zusammenführung erhalten; vorhandener Wiedergabefortschritt wird nicht wegen eines zukünftigen Metadaten-Ausstrahlungsdatums ausgeblendet.
- Einträge ohne Zeitstempel werden nur durch eine tatsächlich vorhandene spätere Entfernung ausgeblendet. Debug-Diagnosen für den Cloud-Verlauf enthalten nur Zähler und Fehlertypen.
- Franchise-Timelines laden über bisherige Seitengrenzen hinaus. Die Pagination berücksichtigt verbrauchte Katalogreferenzen statt nur erfolgreich aufgelöster Karten; das Quellenbudget wächst bei Bedarf.
- StreamNet-NZB-Quellen behalten die Addon-Reihenfolge. Smart Play steht in der manuellen Auswahl oben; automatisches Abspielen und dessen Vorladen verwenden konkrete Releases innerhalb der bisherigen Provider-Priorität. Ist nur Smart Play vorhanden, wird zur manuellen Auswahl aufgefordert.
- NZB-Karten zeigen mitgelieferte formatierte Angaben zu Audio, Codec, Gruppe, Bitrate, Sprache, Indexer, Dateianzahl, Datum und Health als umbrechende Detailfelder. Fehlende Angaben werden nicht erfunden; Cache-Status wird nicht als bestandener Health-Check dargestellt.
- TV-Quellenkarten zeigen links über den Badges den Katalogtitel und, sofern erkannt, das Erscheinungsjahr in Klammern. Rechts bleiben Release-Dateiname und Addon-Details erhalten.
- Der Ladezähler benennt abgeschlossene Addon-Abfragen statt einzelner Streams. Vor Beginn der Suche erscheint ein Vorbereitungsstatus ohne vorzeitige Prozentanzeige.
- Zurück und Escape schließen die im Player geöffnete Quellenauswahl, ohne die Wiedergabe zu verlassen; auch der übergeordnete Player-Keyhandler fängt diesen Fall ab. Das normale Zurück-Verhalten außerhalb der Auswahl bleibt unverändert.
- Untersucht, nicht behoben: Ein möglicherweise erst beim zweiten Zurück-Druck reagierender Detailscreen. Das Diagnose-Log belegt zwei Android-Back-Ereignisse, aber nicht den jeweils zuständigen App-Handler oder Fokuszustand.
- Android-Version: `2.5.055` / Code `456`.

## [Web 1.0.064] - 2026-10-06

- STREAMNET TV verwendet für Live TV, Catch-up und Xtream-VOD einen eingeschränkten App-Relay als primären Wiedergabepfad; der Resolver bleibt Fallback. Playlists, Segmente, Schlüssel und Redirects bleiben hostbeschränkt, mit begrenzter Playlist-Größe.
- App und Resolver erlauben die benötigten zusätzlichen Provider-Mediahosts; Audio-Konvertierung verwendet dieselben Standardhosts. Beliebige Fremdhosts werden nicht freigeschaltet.
- Live-Wiedergabe startet mit HLS. Bei geeigneten STREAMNET-Live-Mediafehlern wird MPEG-TS versucht; ein begrenzter Rückwechsel zu HLS verhindert endlose Decoder-Wechsel. Netzwerkfehler behalten die Resolver-Fallbacks.
- HLS-Media-Recovery verarbeitet doppelte Fehlerbenachrichtigungen nicht mehrfach, wartet länger auf Wiederherstellung und verhindert konkurrierende Watchdog-Wechsel. Ein manueller MPEG-TS-Test und bereinigte Wiedergabediagnosen erleichtern die Fehlersuche.
- Der Audio-Watchdog reagiert bei IPTV nach drei Sekunden tatsächlich fortschreitender Wiedergabe ohne neu dekodiertes Audio; andere Quellen behalten acht Sekunden. Audio-Initialisierungsfehler können die vorhandene AAC-Konvertierung auslösen.
- Interne Live-Quellenwechsel und Audio-Konvertierung erhalten Kanal-, Dock- und Layoutzustand, statt den Player neu einzuhängen oder die Ansicht ungewollt zu vergrößern.
- Cloud-Verlauf leitet `profile_id` unverändert an den Backend-Proxy weiter und verwirft fremde Profile auch im Client. Fortschritt erhält einen gültigen Zeitstempel; fehlende Entfernungsmarkierungen verwerfen keine alten Resume-Einträge.
- Wiedergabefortschritt wird unabhängig von einem Tracking-Dienst synchronisiert. Fehlgeschlagene externe Fortschrittsbestätigung zeigt einen Fehler und bleibt für erneute Bestätigung verfügbar; der Browser kann den VLC-Wiedergabestand nicht automatisch auslesen.
- Die manuelle NZB-Quellenauswahl erhält die Addon-Reihenfolge mit Smart Play oben. Browser-Kompatibilitätswarnungen und automatisches Fehler-Fallback behalten ihre bisherige Bewertung.
- Regressionstests für Relay, Media-Recovery, Audio-Watchdog, Cloud/Profile und NZB-Reihenfolge ergänzen die bestehenden Prüfungen.
- Web-Version: `1.0.064`.

## [2.5.054] - 2026-10-02

- IPTV-only bleibt aktiv und IPTV-VOD-Suche eingeschaltet, solange kein aktiviertes VOD-Streaming-Addon installiert ist. Der Schalter ist dann auf Touch-Geräten und TV deaktiviert; Subtitle-, Metadaten- und reine Katalog-Addons zählen nicht als Streaming-Addon.
- Das erstmalige Installieren eines Addons mit einer VOD-fähigen `stream`-Ressource kann IPTV-only wie vorgesehen ausschalten. Wird das letzte VOD-Streaming-Addon entfernt, werden IPTV-only und IPTV-VOD-Suche wieder eingeschaltet.
- Alte lokale und aus der Cloud wiederhergestellte IPTV-only-Werte werden mit den installierten Addon-Fähigkeiten abgeglichen und profilbezogen synchronisiert. Ein Cloud-Restore kann die Sperre ohne VOD-Streaming-Addon nicht mehr umgehen.
- Feste englische Status- und Toastmeldungen für Addons, IPTV, Cloud-Sync, Trakt und Profil-PIN sind in deutsche und englische Android-Ressourcen ausgelagert. Offline-Download-Systemmeldungen verwenden die vorhandenen Media3-Übersetzungen.
- Android-Version: `2.5.054` / Code `455`.

## [2.5.053] - 2026-10-01

- Das Quellenfenster zeigt den Leerzustand erst, wenn Addon-, Home-Server-, IPTV-VOD- und Plugin-Suche für dieselbe Anfrage abgeschlossen sind; bereits gefundene Quellen erscheinen weiterhin sofort. Ein alter Plugin-Job wird beim erneuten Laden abgebrochen.
- Leere Stream-Cache-Ergebnisse gelten nicht mehr als endgültiger Treffer für spätere Anfragen. Das StreamNet-NZB-Addon erhält für serverseitige Suchen die vorhandenen Aggregator-Timeouts (20 Sekunden für Filme, 25 Sekunden für Episoden), damit langsame Antworten nicht vorschnell als quellenlos gelten.
- Android übernimmt Indexernamen aus `meta.indexer` der Addon-Antwort und zeigt sie direkt neben dem Addonnamen in der Quellenliste an. Der Stream-Cache-Schlüssel ist einmalig versioniert, damit alte Einträge ohne Indexer nicht angezeigt werden.
- „Wer schaut gerade?“ ist im Profilselector auf Touch-Geräten und TV kleiner dargestellt.
- Android-Version: `2.5.053` / Code `454`.

## [2.5.052] - 2026-09-30

- Franchise-Tabs erhalten auf TV gleich große, zentrierte Schaltflächen; drei sichtbare Tabs teilen die Breite in Drittel, zwei Tabs in Hälften.
- Android-Version: `2.5.052` / Code `453`.

## [2.5.051] - 2026-09-30

- Das Quellenfenster zeigt während der Addon-Suche den Ladehinweis und einen Spinner; schnelle Antworten bleiben mindestens kurz sichtbar, bevor Treffer erscheinen.
- Der Empty-State mit Aktualisieren- und Anfrage-Aktionen erscheint erst, wenn die Suche beendet und die Ergebnisliste weiterhin leer ist.
- Quellen aktualisieren erzwingt einen neuen Addon-Abruf und verwendet nicht erneut ein frisches Stream-Cache-Ergebnis.
- Franchise-Tabs passen sich auf Touch-Geräten an die verfügbare Breite an und zentrieren ihre Beschriftungen.
- Wiedergabefehler bei fehlenden Quellen oder nicht eingerichteten Streaming-Add-ons sind auf Deutsch lokalisiert.
- Android-Version: `2.5.051` / Code `452`.

## [2.5.050] - 2026-09-29

- Kataloge bleiben in Android Settings sichtbar und lassen sich pro Zeile ein-/ausschalten; versteckte Konfigurationen bleiben fuer Reaktivierung und profilbezogenen CloudSync erhalten.
- Marvel-, DC- und Star-Wars-Collection-Addons werden auch beim Rekonstruieren der Settings-/Cloud-Katalogliste ausgefiltert; Sichtbarkeitstoggles zeigen nur das Auge.
- Franchise-Film-/Serienquellen werden bereits beim initialen Laden nach Tab gefiltert. Ein quellenuebergreifender TMDB-Popularitaets-Lookahead stabilisiert die erste Seite; Film-/Serientabs laden parallel, Timeline bleibt chronologisch. D-pad-Up aus der ersten Kartenreihe fokussiert den aktiven Tab.
- Android-Version: `2.5.050` / Code `451`.

## [Web 1.0.062] - 2026-09-29

- Decades-Rails werden nur ueber aktivierte Rail-Kataloge gerendert und koennen nicht durch Collection-Kacheln wieder erscheinen.
- Web-Version: `1.0.062`.

## [2.5.049] - 2026-09-29

- Decade-Cover verwenden jetzt die korrekten Asset-Pfade unter `artworks/decades/`.
- Die Decades-Home-Rail wird bei Neuinstallationen vorinstalliert und bei bestehenden Profilen automatisch ergänzt.
- Decade-Collections laden Filme direkt über öffentliche MDBList-JSON-Listen und benötigen dafür kein installiertes `aio-metadata`-Addon.
- Decades sind explizit als Filme typisiert; der nicht verfügbare Serien-Tab wird auf Android und Web ausgeblendet.
- Franchise-Film-/Serienquellen werden vor dem ersten Page-Slice quellenweise gemischt und ein 32-Titel-Lookahead nach TMDB-Popularität, Rating und Titel sortiert; Timeline-Reihenfolge bleibt unangetastet.
- Film- und Serientabs werden nach dem initialen Tab parallel nachgeladen. D-pad-Up aus der ersten Kartenreihe fokussiert wieder den ausgewählten Tab.
- Die Android-Katalogeinstellungen zeigen ausgeblendete Kataloge weiterhin an und schalten jeden Katalog einzeln; Aktivstatus und vollständige Katalogdefinitionen werden profilbezogen über CloudSync übertragen.
- Android-Version: `2.5.049` / Code `450`.

## [Web 1.0.061] - 2026-09-29

- Die Decades-Rail ist jetzt auch im Web vorinstalliert und steht hinter den Franchises.
- Alle sieben Jahrzehnt-Collections laden ihre Filme direkt von öffentlichen MDBList-JSON-Listen und benötigen kein `aio-metadata`-Addon.
- Web-Version: `1.0.061`.

## [2.5.048] - 2026-09-29

- Android-Collections verwenden jetzt wie Web drei Tabs in der Reihenfolge Timeline, Filme und Serien.
- Marvel-, DC- und Star-Wars-Timelines laden die direkten chronologischen MystreamNet-Manifeste und bewahren deren Reihenfolge.
- Film- und Serien-Tabs verwenden getrennte Quellen aus kombinierten Manifest-Catalogs und werden nach TMDB-Popularität, Rating und Titel sortiert.
- Collection-Artworks verwenden die neue Repository-Struktur; Franchise-Cover sind auf Asset-Commit `afacc40e5ab7202219749aaec497c5a4bdf3e27b` gepinnt und Service-/Genre-/Video-Assets auf `3b8094a6d97084a54dfbe7779f904886e801a3fb`.
- Starz verwendet jetzt das vorhandene Landscape-Cover aus dem Streaming-Service-Asset-Verzeichnis.
- Android-Version: `2.5.048` / Code `449`.

## [Web 1.0.060] - 2026-09-29

- Franchise-Cover verwenden den neuesten Asset-Commit `afacc40e5ab7202219749aaec497c5a4bdf3e27b`; allgemeine Collection-Artworks bleiben auf dem geprüften Asset-Commit `3b8094a6d97084a54dfbe7779f904886e801a3fb`.
- Web-Version: `1.0.060`.

## [Web 1.0.059] - 2026-09-29

- Marvel, DC Universe und Star Wars haben jetzt drei Collection-Tabs: Timeline, Filme und Serien. Timeline steht zuerst.
- Timeline verwendet ausschließlich die direkten chronologischen MystreamNet-Manifeste und bewahrt deren Reihenfolge. Filme und Serien verwenden getrennte Release-Order-/TMDB-/MDBList-/kuratierte Quellen.
- Film- und Serienkarten werden nach TMDB-Popularität sortiert; Timeline-Karten bleiben chronologisch. Laufzeit-/Minutenlabels werden in Serien- und Timeline-Tabs ausgeblendet.
- Der direkte Manifest-URL bleibt auch bei einem alten installierten Addon maßgeblich, damit ein veralteter Addon-Katalog die Collection nicht verkleinert.
- Web-Version: `1.0.059`.

## [Web 1.0.058] - 2026-09-28

- Marvel-, DC- und Star-Wars-Franchise-Kataloge lösen ihre IMDb-Manifest-IDs vor der Anzeige zu TMDB-IDs auf. TMDB liefert damit breite Backdrops und Beschreibungen in der eingestellten App-Sprache statt hochkantiger Addon-Poster oder englischer Platzhaltertexte.
- Der TMDB-Detailcache trennt Sprachen; alte Collection-Rail-Caches werden einmalig invalidiert. Falls TMDB nicht erreichbar ist, wird ein vorhandenes Hochkantposter vollständig statt beschnitten angezeigt und keine englische Manifest-Beschreibung als deutsche ausgegeben.
- Web-Version: `1.0.058`.

## [Web 1.0.057] - 2026-09-28

- Manuelles Auswählen einer anderen Quelle übernimmt jetzt immer die gespeicherte Fortschrittsposition des Titels, auch wenn dieser bereits als „gesehen“ markiert ist. Vorher wurde die Position bei bereits gesehenen Titeln verworfen und die neue Quelle startete bei 0.
- Web-Version: `1.0.057`.

## [2.5.046] - 2026-09-28

- Collection-only Add-ons für Marvel, DC Universe und Star Wars werden jetzt direkt an der gemeinsamen Add-on-Lese- und Persistenzschicht ausgefiltert.
- Alte Cloud-Snapshots können diese Add-ons dadurch nach dem Home-Startup-Cleanup nicht mehr erneut in die Add-on-Einstellungen eintragen.
- Die direkten MystreamNet-Manifestquellen der Franchise-Collections bleiben davon unberührt und funktionieren weiterhin ohne installierte Add-on-Karten.
- Android-Version: `2.5.046` / Code `447`.

## [2.5.045] - 2026-09-28

- Add-on-Installation, Konfiguration, Reihenfolge und Entfernung sind jetzt eindeutig accountweit; alle Profile verwenden dieselbe installierte Add-on-Bibliothek.
- Der Aktivierungsstatus eines installierten Add-ons wird getrennt pro Profil gespeichert. Ein Umschalten in einem Profil verändert die anderen Profile nicht.
- Android speichert Profilaktivierungen separat von der gemeinsamen Add-on-Konfiguration und exportiert beziehungsweise restauriert beide Ebenen über den Cloud-Snapshot.
- Android-Version: `2.5.045` / Code `446`.
- Technische Doku: `docs/superpowers/account-wide-addons-profile-activation-2026-09-28.md`.

## [Web 1.0.056] - 2026-09-28

- Im Web installierte Add-ons werden accountweit für alle bekannten Profile verfügbar; der Ein-/Aus-Schalter bleibt profilbezogen.
- Add-on-Updates bewahren die Aktivierungswerte aller anderen Profile. Entfernen löscht das Add-on ausdrücklich aus der globalen Bibliothek und allen Profilbereichen.
- Web-Version: `1.0.056`.
- Technische Doku: `docs/superpowers/account-wide-addons-profile-activation-2026-09-28.md`.

## [Backend 1.0.021] - 2026-09-28

- Add-ons können im Adminpanel ohne Profilauswahl accountweit hinzugefügt, aktualisiert und entfernt werden; Playlists bleiben profilbezogen.
- Admin-Mutationen aktualisieren den globalen Payload und alle Profilbereiche atomar, ohne unterschiedliche Profilaktivierungen bei einer Konfigurationsänderung zu überschreiben.
- Snapshot-Zeitstempel und Revision werden bei jeder Add-on-Mutation aktualisiert; Regressionstests decken Hinzufügen, Aktualisieren, Entfernen und den JSON-Payload-Editor ab.
- Backend-Version: `1.0.021`.
- Technische Doku: `docs/superpowers/account-wide-addons-profile-activation-2026-09-28.md`.

## [2.5.044] - 2026-09-28

- Marvel, DC Universe und Star Wars laden ihre chronologischen Kataloge direkt von den MystreamNet-Manifest-URLs; sie benötigen keine separaten Addon-Karten.
- Alte und aktuelle Manifest-IDs dieser Collection-only Addons werden beim Home-Start aus der Addon-Verwaltung bereinigt. Kuratierte, TMDB- und MDBList-Fallbacks bleiben verfügbar.
- Collection- und Franchise-Karten verwenden jetzt denselben profilbezogenen Watched-Cache wie die Android-Home-Rails. Filme zeigen den vollständigen Watched-Status; Serien werden anhand ihrer gesehenen Episoden und der bekannten TMDB-Episodenzahl als vollständig oder teilweise gesehen markiert.
- Nach einem vollständigen Home-Neuaufbau werden Watched-Marker sofort erneut angewendet und nicht mehr durch den 90-Sekunden-Cooldown übersprungen.
- Watched-/Partial-Watched-Marker bleiben auf normalen Home-Rails sichtbar. Die Rails „Zuletzt gesehene Filme“ und „Zuletzt gesehene Serien“ sowie Continue Watching zeigen bewusst keine zusätzlichen Watched-Marker.
- Android-Version: `2.5.044` / Code `445`.
- Technische Doku: `docs/superpowers/watched-state-and-franchise-catalogs-2026-09-28.md`.

## [Web 1.0.055] - 2026-09-28

- Marvel, DC Universe und Star Wars verwenden ihre direkten MystreamNet-Manifest-Quellen mit bestehenden kuratierten/TMDB/MDBList-Fallbacks.
- Die drei Collection-only Addons werden in der separaten Addon-Verwaltung ausgeblendet; Legacy-Manifest-IDs werden ebenfalls erkannt.
- Home-, Collection- und Franchise-Karten verwenden durchgehend den gemeinsamen profilbezogenen Watched-Key-Satz. Serien ohne geladene Staffelstruktur können über die TMDB-Gesamtzahl ihrer Episoden dennoch korrekt als vollständig oder teilweise gesehen erkannt werden.
- Watched-/Partial-Watched-Marker bleiben auf normalen Rails sichtbar und werden ausschließlich in „Zuletzt gesehene Filme“ und „Zuletzt gesehene Serien“ unterdrückt; Continue Watching behält seine Fortschrittsdarstellung.
- Web-Version: `1.0.055`.
- Technische Doku: `docs/superpowers/watched-state-and-franchise-catalogs-2026-09-28.md`.

## [Web 1.0.054] - 2026-09-27

- Marvel-, DC- und Star-Wars-Collections rufen ihre chronologischen MystreamNet-Manifeste direkt ab; diese Collection-only Add-ons werden aus der separaten Add-on-Liste ausgeblendet.
- Add-on-Schalter bleiben beim Aus- und Wiedereinschalten sowie beim Cloud-Wiederherstellen zwischen Web- und Android-Kompatibilitätsfeldern synchron.
- Quellenlisten im Detailsdialog und Playerpanel folgen der installierten Add-on-Reihenfolge; Xtream-IPTV-VOD steht bei vorhandenen Treffern immer zuerst. Die Qualitätsreihenfolge innerhalb eines Add-ons und der browserkompatible automatische Quellenwechsel bleiben erhalten.
- Web-Version: `1.0.054`.

## [Web 1.0.053] - 2026-09-26

- Poster-/Landscape-Einstellung liest Androids `Poster`/`Landscape` korrekt und schreibt die Android-Werte profilbezogen zurück.
- Watched-/Unwatched-Aktionen für Filme, Episoden, Staffeln und ganze Serien persistieren exakte Episoden-Keys samt Änderungszeitstempeln. Teilweise gesehene Staffeln markieren nicht die ganze Serie; andere Folgen behalten ihre Continue-Watching-Einträge.
- „Zuletzt gesehen“ sortiert nach Tracker-Watch-Zeit oder Android-Cloud-Änderungszeit, erhält Tracker-Metadaten und entfernt beim Leeren des Verlaufs auch die letzte alte Kategorie.
- Der Marvel-Franchise-Katalog lädt das erreichbare Marvel-Manifest direkt von `marvel.mystreamnet.club`, auch ohne separate Addon-Installation; kuratierte, TMDB- und MDBList-Fallbacks bleiben bestehen.
- Episodenkarten ohne eigenes Still zeigen jetzt das Serien-Backdrop und als letzten Fallback das Serien-Poster.
- Web-Version: `1.0.053`.

## [2.5.043] - 2026-09-26

- Marvel-, DC- und Star-Wars-Collections rufen ihre chronologischen MystreamNet-Manifeste direkt ab und behalten ihre Fallbacks; die zugehörigen Addon-Karten werden beim Home-Start bereinigt und nicht erneut installiert.
- Skip Intro/Recap/Credits/Preview folgt der gewählten App-Sprache; der Skip-Button wird wieder korrekt als Compose-Komponente kompiliert.
- „Zuletzt gesehene Filme/Serien“ nutzt vorhandene profilbezogene Watched-Änderungszeiten statt der nach ID sortierten Snapshot-Reihenfolge. Für ältere Einträge ohne Zeitstempel bleibt die bisherige Reihenfolge erhalten.
- Die Marvel-Collection verwendet jetzt die direkte Manifest-URL `https://marvel.mystreamnet.club/catalog/marvel-mcu/manifest.json` mit der neuen Manifest-ID; kuratierte MCU- und MDBList-Fallbacks bleiben erhalten, ohne Marvel als Addon zu installieren.
- Android-Version: `2.5.043` / Code `444`.

## [Web 1.0.052] - 2026-09-26

- Poster-/Landscape-Einstellung liest Androids `Poster`/`Landscape` korrekt und schreibt die Android-Werte profilbezogen zurück.
- Watched-/Unwatched-Aktionen für Filme, Episoden, Staffeln und ganze Serien persistieren exakte Episoden-Keys samt Änderungszeitstempeln. Teilweise gesehene Staffeln markieren nicht die ganze Serie; andere Folgen behalten ihre Continue-Watching-Einträge.
- „Zuletzt gesehen“ sortiert nach Tracker-Watch-Zeit oder Android-Cloud-Änderungszeit, erhält Tracker-Metadaten und entfernt beim Leeren des Verlaufs auch die letzte alte Kategorie.
- Der Marvel-Franchise-Katalog lädt das erreichbare Marvel-Manifest direkt von `marvel.mystreamnet.club`, auch ohne separate Addon-Installation; kuratierte, TMDB- und MDBList-Fallbacks bleiben bestehen.
- Episodenkarten ohne eigenes Still zeigen jetzt das Serien-Backdrop und als letzten Fallback das Serien-Poster.
- Web-Version: `1.0.052`.

## [2.5.042] - 2026-09-25

- Quellen-Dialog: IPTV-VOD wird nur dann als zusätzlich geprüfte Quelle gezählt, wenn die IPTV-VOD-Suche aktiviert ist. Deaktiviert bleibt die Anzeige bei `1/1`; aktiviert wird der VOD-Slot korrekt als `2/2` berücksichtigt.
- Die IPTV-VOD-Suche wird bei deaktivierter Einstellung nicht mehr als Hintergrundjob gestartet. Request-bezogene Abschlussmarker verhindern außerdem doppelte oder veraltete Fortschrittszählungen.
- Die bestehenden Quellen-, Continue-Watching-, Serienlabel- und UI-Akzentänderungen bleiben in diesem Android-Release enthalten.
- Android-Version: `2.5.042` / Code `443`.

## [Web 1.0.051] - 2026-09-25

- Quellenkarten zeigen bevorzugt den echten Dateinamen aus `behaviorHints.filename`; wenn dieser fehlt, wird der Quellentitel beziehungsweise der Medientitel verwendet, nicht der Addonname.
- Quellenkarten können bei echten Addon-Quellen ein Sprach-Badge mit Sprachkürzel und Flagge anzeigen. IPTV-VOD-Playlisten erhalten dieses Badge ausdrücklich nicht.
- Der Suchfeld-Fokus verwendet den aktiven Theme-Akzent über die gesamte Suchbox; der globale weiße Input-Fokusrahmen wird dort unterdrückt.
- Der Ladezustand der Suche ist im Viewport zentriert und zeigt Spinner sowie Label im aktiven Theme-Akzent.
- Web-Version: `1.0.051`.

## [2.5.041] - 2026-09-25

### Home-, Hero- und CloudSync-Performance

- Home-Rail-Metadaten und Logos laden lazy: zuerst der lokale Cache, danach das fokussierte Item nach ca. 320 ms Navigationsruhe und anschließend wenige benachbarte Karten. Trailer werden nur für den aktiven Hero geladen, wenn Trailer-Autoplay aktiviert ist.
- Details-Staffel-Tabs verwenden für den Fokus den aktiven Theme-Akzent, für inaktive Zustände einen dunkleren Hintergrund und eine dezente Akzent-Border.
- Der Profil-„+“-Button und die Profilverwaltung verwenden auch im inaktiven Zustand den aktiven Theme-Akzent für ihre Border.
- Unbegonnene Serien zeigen im Play-Button `S01 E01 starten`; Fortsetzen-Labels verwenden das Format `S01 E01 fortsetzen`.
- Nach vollständig abgespielten Episoden wird die nächste tatsächlich vorhandene Episode als Continue-Watching-Ziel gespeichert.
- Anime-/IPTV-Parsing-Experimente mit M3U- und Absolutnummern-Fallbacks wurden zurückgenommen; der bestehende Xtream-Resolver für normale Serien und Filme bleibt unverändert.
- Android-Version: `2.5.041` / Code `442`.

## [2.5.040] - 2026-09-24

### Home-, Hero- und CloudSync-Performance

- Home startet cache-first; Continue Watching bleibt im ersten Pass lokal und wird als initialer Hero bevorzugt.
- BigHero bewahrt Budget, FSK, Provider-Logo, Artwork und Trailer-Key bei Kategorie-, Watched- und Cloud-Refreshes.
- Hero-Trailer- und Watch-History-Requests werden zusammengeführt; IPTV-Favorite-/Recent-TV-Artwork wärmt die ersten sichtbaren Karten begrenzt vor.
- SSE-CloudSync-Pulls werden gebündelt; identische semantische Payloads werden nicht erneut angewendet.
- IntroDB-Post-Credits und Skip-Diagnose-Logs ergänzt.
- Android-Version: `2.5.040` / Code `441`.
- Technische Doku: `docs/superpowers/android-2.5.040-home-cloudsync-performance-2026-09-24.md`.

## [2.5.039] - 2026-09-24

### MDBList-Katalogquellen

- Der vorinstallierte Filmkatalog „Top 10 Movies Today“ verwendet jetzt die MDBList-Liste `most-popular-movies-on-rotten-tomatoes`.
- Der vorinstallierte Serienkatalog „Top 10 Shows Today“ verwendet jetzt die MDBList-Liste `most-popular-shows-on-rotten-tomatoes`.
- Android-Version: `2.5.039` / Code `440`.

## [Web 1.0.050] - 2026-09-24

### MDBList-Katalogquellen und Dokumentation

- Die Web-Defaults und die Packs `cinema-essentials.json` sowie `tv-binge.json` verwenden jetzt die neuen Rotten-Tomatoes-MDBList-Quellen für Filme und Serien.
- Die vollständige Quellenübersicht und der Self-Hosting-Plan wurden in `docs/superpowers/catalog-sources-and-self-hosting.md` dokumentiert.
- Web-Version: `1.0.050`.

## [2.5.038] - 2026-09-23

### Franchise-Serien und IPTV-Modus

- Gemischte Franchise-Quellen filtern kuratierte Film-/Serien-Refs jetzt pro Tab, sodass Marvel-, DC- und Star-Wars-Serien nicht mehr durch die vorherigen Film-Refs leer erscheinen.
- Die Marvel-TV-MDBList-Quelle ist explizit als Serienquelle markiert.
- Die Jurassic-Franchise nutzt zusätzlich die Web-kompatible MDBList-Fallbackquelle.
- Beim Start wird der IPTV-only-Modus beendet, wenn bereits ein Home Server vorhanden ist und die einmalige Umstellung bisher noch nicht erfasst wurde.
- Android-Version: `2.5.038` / Code `439`.

## [Web 1.0.049] - 2026-09-23

### Franchise-Ansichten und Artwork

- Home-Server-Continue-Watching-Sonderlogik aus dem Web entfernt; Continue Watching folgt wieder dem normalen StreamNet-/Cloud-/optionalen-Tracker-Vertrag wie Android.
- Franchise-Film-/Serien-Tabs bleiben sichtbar, wenn eine unterstützte Ansicht leer ist; die Auswahl springt nicht mehr automatisch zurück auf Filme.
- Leere Franchise-Ansichten zeigen jetzt einen gestalteten Empty State mit Franchise-Cover, Icon und erklärendem Text.
- Große Home-Hero- und Details-Backdrops laden die TMDB-Originalauflösung, während Karten weiterhin kleinere Bildvarianten verwenden.
- Web-Version: `1.0.049`.

## [Web 1.0.048] - 2026-09-23

### Home Server und Hero-Darstellung

- Home-Server-Watchlists werden im Web gelesen, mit Cloud- und optionalen Tracker-Watchlists gemerged und neue Einträge profilbezogen in StreamNet Cloud importiert.
- Plex, Jellyfin und Emby bleiben als separate browsebare Library-Quellen erhalten; die Home-Server-Library-Anzeige wird nicht als eigene Merkliste behandelt.
- Vordefinierte Franchise-Karten werden bei bestehenden Katalogzuständen wieder in die kanonische Android-Reihenfolge eingeordnet, damit neue Karten wie Fast & Furious nicht nur im Web hinten angehängt werden.
- Hero- und Details-Backdrops verwenden eine obere Bildausrichtung, damit wichtige Artwork-Bereiche am oberen Rand nicht durch das vertikale `cover`-Cropping verloren gehen.
- Web-Version: `1.0.048`.

## [2.5.037] - 2026-09-23

### Home Server, IPTV und Home-UI

- Home-Server-Watchlists werden profilbezogen in die StreamNet-Merkliste importiert und über die bestehende Cloud-Synchronisierung auf andere Geräte verteilt. Das Entfernen eines Titels auf Plex/Jellyfin/Emby löscht den bereits importierten StreamNet-Eintrag nicht automatisch.
- Home-Server-Bibliotheken bleiben als eigene Quellen verfügbar. Veraltete oder deaktivierte Home-Server-Kataloge werden beim nächsten erfolgreichen Library-Abgleich aus den Home-Katalogen entfernt.
- Das erstmalige Einbinden eines Home Servers beendet die IPTV-only-Projektion einmalig, sobald externe Home-Server-Inhalte verfügbar sind. Eine spätere manuelle IPTV-only-Auswahl bleibt erhalten.
- Plex-Code-Verbindungen bevorzugen bekannte öffentliche Server-URLs und warten nicht mehr zuerst auf unerreichbare interne Docker-`plex.direct`-Adressen. Die Plex-Suche verarbeitet zusätzlich Ergebnisse aus `MediaContainer.Hub`.
- Die Verbindung zeigt den Home Server nach erfolgreicher Authentifizierung und Erreichbarkeit sofort an; die Library-Erkennung und Katalogsynchronisierung laufen danach im Hintergrund.
- Home-Refreshes bewahren vorhandene Badge-, Artwork- und Metadaten während des asynchronen Neuaufbaus, wodurch Watched-Markierungen, Hero-Daten und Continue Watching nicht mehr kurzzeitig auf einen rohen Zwischenstand zurückfallen.
- Die Watchlist-Navigation folgt dem D-pad-Fokus jetzt automatisch in der Library-Seitenleiste.
- Watched- und Partial-Watched-Markierungen auf Media Cards verwenden die normalen Statusfarben und kleinere Marker statt des aktiven Theme-Akzents.
- Die StreamNet-TV-Einstellkarte richtet ihre Aktionsbuttons mittig am Textblock aus und reduziert doppelte Abstände zwischen den Buttons.
- Android-Version: `2.5.037` / Code `438`.

## [2.5.035] - 2026-09-23

### Scream-Franchise

- Neues Franchise „Scream“ ist verfügbar und nutzt die TMDB-Collection `2602`.
- Der gepinnte Franchise-Asset-Commit wurde auf `d6d01a462a006203757ae0e6afa6c839b32c458e` aktualisiert, damit `Scream.jpg` geladen wird.
- Android-Version: `2.5.035` / Code `436`.

## [Web 1.0.047] - 2026-09-23

### Scream-Franchise

- Neues Franchise „Scream“ ist verfügbar und nutzt die TMDB-Collection `2602`.
- Der gepinnte Franchise-Asset-Commit wurde auf `d6d01a462a006203757ae0e6afa6c839b32c458e` aktualisiert, damit `Scream.jpg` geladen wird.
- Web-Version: `1.0.047`.

## [Backend 1.0.020] - 2026-09-22

### Zentrierter Auth-Erfolgsdialog

- Überschrift, Checkmark, Nachricht und Countdown im Erfolgsdialog sind mittig ausgerichtet.
- Fehlerdialoge, Aktionsbuttons und Galerie bleiben unverändert.
- Backend-Version: `1.0.020`.

## [Backend 1.0.019] - 2026-09-22

### Auth-Portal-Erfolgsdialog

- Der Titel „Erfolgreich angemeldet“ nutzt jetzt eine neutrale Textfarbe statt der goldenen Akzentfarbe.
- Unter dem Titel erscheint im Erfolgsfall ein Checkmark-Icon.
- Vor dem automatischen Öffnen des Webplayers läuft ein sichtbarer 5-Sekunden-Countdown (DE/EN) anstelle der bisherigen festen Verzögerung.
- Die TV-Kopplung bleibt unverändert ohne Countdown, da dort keine Produktlinks angezeigt werden.
- Backend-Version: `1.0.019`.

## [Web 1.0.046] - 2026-09-22

### Franchise-Parität mit Android

- Web-Franchises verwenden jetzt die Android-kuratierten Reihenfolgen für Marvel, DC Universe und Star Wars.
- Kuratierte Quellen werden nicht mehr durch die chronologische Release-Sortierung überschrieben.
- Android-Legacy-Fallbacks für MDBList werden im Web über die öffentlichen MDBList-JSON-Listen geladen statt als Addon-Kataloge.
- Fehlende TMDB-/MDBList-Fallbacks für bestehende Franchises wurden ergänzt; leere Franchise-Rails bleiben sichtbar.
- Doppelte Home-Rail-Keys sowie der zugehörige Runtime-Fehler in `HomeScreen` wurden behoben.
- Web-Version: `1.0.046`.

## [2.5.034] - 2026-09-22

### Fast-&-Furious-Franchise und Live-TV

- Spinner bei Franchise laden, besser für User.
- Live-TV-Recovery, lokalisierte Fehlermeldungen und Surface-Shutter beim Mini-/Fullscreen-Wechsel sind enthalten.
- Android-Version: `2.5.034` / Code `435`.

## [2.5.033] - 2026-09-22

### Fast-&-Furious-Franchise und Live-TV

- Fast & Furious ist in der bestehenden Franchise-Rail verfügbar und nutzt die TMDB-Collection `9485`.
- Android und Web verwenden denselben gepinnten Franchise-Asset-Commit.
- Live-TV-Recovery, lokalisierte Fehlermeldungen und Surface-Shutter beim Mini-/Fullscreen-Wechsel sind enthalten.
- Android-Version: `2.5.033` / Code `434`.

## [Web 1.0.045] - 2026-09-22

### Chronologische Franchise-Reihenfolge

- Franchise-Collections werden nach Veröffentlichungsdatum sortiert, damit Filme in der vorgesehenen Release-Reihenfolge erscheinen.
- TMDB-Collection-Items und gemischte Franchise-Quellen werden vor dem Anzeigen chronologisch zusammengeführt.
- Web-Version: `1.0.045`.

## [Web 1.0.044] - 2026-09-22

### Fast-&-Furious-Franchise

- Fast & Furious ist in der bestehenden Franchise-Rail verfügbar.
- Die Filme werden über die TMDB-Collection `9485` geladen.
- Web verwendet dasselbe gepinnte Franchise-Cover wie Android.
- Web-Version: `1.0.044`.

## [2.5.032] - 2026-09-22

### Fast-&-Furious-Franchise und Live-TV

- Fast & Furious ist in der bestehenden Franchise-Rail verfügbar und nutzt die TMDB-Collection `9485`.
- Android und Web verwenden denselben gepinnten Franchise-Asset-Commit.
- Live-TV-Recovery, lokalisierte Fehlermeldungen und Surface-Shutter beim Mini-/Fullscreen-Wechsel sind enthalten.
- Android-Version: `2.5.032` / Code `433`.

## [Backend 1.0.018] - 2026-09-22

### Auth-Portal-Testpflege

- Backend-Version auf `1.0.018` erhöht.
- TV-Auth-Test an den aktuellen Self-Hosted-Auth-Portal-Flow angepasst.
- Backend-Version: `1.0.018`.

## [Backend 1.0.017] - 2026-09-22

### Auth-Portal-Dialoge und lokale Routen

- Auth-Portal zeigt thematisierte, vergrößerte Erfolgs- und Fehlerdialoge mit Produktlinks und App-Screenshots.
- Login-, Registrierungs-, Lösch- und TV-Kopplungsaktionen zeigen sichtbare Ladezustände.
- Veraltete Netlify-Weiterleitungen und Netlify-Function-Rewrites aus dem Self-Hosted-Backend entfernt.
- Backend-Version: `1.0.017`.

## [Web 1.0.043] - 2026-09-22

### Login- und Profilnavigation

- Authentifizierte Webplayer-Sessions wechseln zuverlässig zur Profilauswahl, auch wenn die Login-Ansicht nach einer Abmeldung noch aktiv war.
- Der Zurück-Button erscheint nicht mehr auf dem Login-Screen, wenn bereits eine gültige Session besteht.
- Login-Aktionen zeigen während der Anfrage einen Spinner und sind gegen Mehrfachklicks gesperrt.
- Web-Version: `1.0.043`.

## [Backend 1.0.016] - 2026-09-22

### Auth-Portal-Release

- Backend-Version auf `1.0.016` erhöht.
- Die Auth-Portal-Änderungen sind im separaten Web/Auth-Commit `b20b1038` enthalten.

## [Web 1.0.042] - 2026-09-22

### Cloud-Auth-Weiterleitung

- Erfolgreiche Anmeldung und Registrierung öffnen wieder direkt die Web-Profilauswahl, ohne dass die Cloud-Seite vorher geschlossen werden muss.
- Die Auth-Portal-Dialoge bleiben auf `auth.mystreamnet.club` konzentriert.
- Web-Version: `1.0.042`.

## [Android 2.5.030] - 2026-09-22

### Cloud-Login, Continue Watching und Touch-UI

- Cloud-Login-Fehler bleiben im Anmeldedialog sichtbar; erfolgreiche Anmeldungen stellen Cloud-Daten vor dem Profilwechsel wieder her.
- Während Anmeldung und Cloud-Restore zeigt der Dialog einen sichtbaren Ladezustand und verhindert versehentliche Mehrfachaktionen.
- Gemeinsame UI-Toasts verwenden einen einheitlichen Pill-Stil.
- Continue Watching berücksichtigt Wiedergabe ab einer Sekunde und zeigt auch sehr kleine Fortschritte sichtbar an.
- Continue-Watching-Labels im Touch-UI verwenden den aktiven Theme-Akzent.
- Realtime-Continue-Watching übernimmt Cloud-Zeitstempel und verhindert sichtbare Rücksprünge auf ältere Fortschrittsstände bei mehreren Geräten.
- Android-Version: `2.5.030` / Code `431`.

## [Web 1.0.041] - 2026-09-22

### Authentifizierungsdialoge im Cloud-Portal

- Die Cloud-Auth-Seite unter `auth.mystreamnet.club` zeigt für Anmeldung und Kontoerstellung eigene Erfolgs- und Fehlerdialoge statt generischer Statusmeldungen.
- Nach erfolgreicher Authentifizierung wird die StreamNet-Web-App direkt geöffnet; die Web-App navigiert anschließend wie vorgesehen zur Profilauswahl.
- Web-Version: `1.0.041`.

## [Backend 1.0.015] - 2026-09-22

### Passwort-Reset-Mail und Einmal-Token

- Passwort-Reset-E-Mails enthalten jetzt eine englische und eine deutsche Version in HTML und Plaintext.
- Reset-Tokens werden atomar als verwendet markiert und können auch bei parallelen Requests nur einmal erfolgreich eingelöst werden.
- Backend-Version: `1.0.015`.

## [Web 1.0.040] - 2026-09-22

### Android-Katalogparität und Web-UI

- Web übernimmt die 97 vorinstallierten Android-Katalogdefaults inklusive Collection-Rails, Reihenfolge, IDs, Quellen und Artwork-Metadaten.
- Featured- und Decade-Collections werden im Web-Home ausgeblendet; die sichtbaren Collection-Kinder werden im Katalogmanager nicht separat schaltbar.
- Collection-Rails können vollständig aktiviert oder deaktiviert werden.
- Recently Watched Movies und Recently Watched Series nutzen Trakt-Daten sowie Cloud-synchronisierte lokale Watched-Keys und werden auf maximal 20 Einträge je Rail begrenzt.
- IPTV-Einstellungen wurden um strukturiertes Playlist-Layout, Rail-Sortierung, responsive Navigation und verbesserte Button-/Hover-Zustände ergänzt.
- Web-Version: `1.0.040`.

## [2.5.029] - 2026-09-21

### Home-Server, Katalogreihenfolge und UI-Politur

- Android verwendet die profilbezogene, synchronisierte Katalogreihenfolge für gemischte Home-Server-, Standard- und Collection-Kataloge; fehlende Kataloge werden übersprungen, ohne vorhandene Reihenfolgen umzuschreiben.
- Home-Server-Kataloge behalten den echten Servernamen und vollständige Releasedates; Android zeigt diese als `TT.MM.JJJJ` im aktiven Theme-Akzent an.
- Home-Server-Bibliotheken sind nicht mehr an IPTV-only-VOD-Verfügbarkeit gekoppelt.
- Android-Home-Server-Karten, Bibliotheksauswahl und Fokuszustände entsprechen der lokalen Merkliste und verwenden den StreamNet-Akzent.
- Android-Loading-Spinner in Personen-, Collection-, Studio-, Franchise-, Genre- und Player-Ansichten verwenden ausschließlich den aktiven Theme-Akzent.
- Deutsche Android-Bezeichnungen verwenden für Library-Oberflächen „Mediathek“.
- Android-Version: `2.5.029` / Code `430`.

## [Web 1.0.039] - 2026-09-21

### Home-Server, Katalogreihenfolge und UI-Politur

- Web verwendet die profilbezogene, synchronisierte Katalogreihenfolge für normale Kataloge, Home-Server-Rails und Collection-Rails im Home.
- Home-Server-Kataloge werden über `sourceRef` mit gespeicherten Katalog-IDs verbunden, damit die Reihenfolge aus den Einstellungen im Home erhalten bleibt.
- Neue Home-Server-Kataloge werden in die kanonische `settings.catalogs`-Reihenfolge aufgenommen und mit der Cloud synchronisiert.
- Web lädt alle aktivierten Home-Server-Video-Bibliotheken; IPTV-only-VOD filtert Home-Server-Inhalte nicht aus.
- Home-Server-Karten, Bibliotheksauswahl, Sortiermenüs, aktive Pills, Suchfokus und Refresh-Animation verwenden den StreamNet-Akzent.
- Die manuellen Bibliotheksaktualisierungen zeigen den Ladezustand sichtbar an; Continue Watching bleibt beim gemeinsamen Home-Rail-Ordering erhalten.
- Web-Sortierdropdowns sind thematisierte Listboxen mit sichtbaren Optionen.

## [2.5.028] - 2026-09-20

### IPTV-only-Suche

- Discover-Rails, Textsuche, Smart-Suche und "Bekannt aus"-Treffer berücksichtigen im IPTV-only-Modus jetzt dieselbe Xtream-VOD-Verfügbarkeit wie der Home-Screen.
- Nicht im eigenen IPTV-VOD vorhandene Filme und Serien erscheinen dadurch auch im Suche-Screen nicht mehr.
- Android-Version: `2.5.028`.

## [Backend 1.0.014] - 2026-09-20

### Admin-Dashboard Geräte- und Session-Cleanup

- Account-Details haben einen Cleanup-Button, der Geräteevents auf den neuesten Eintrag je Gerät reduziert und ältere gültige Sessions je erkennbarem Client widerruft.
- Backend-Version: `1.0.014`.

## [Backend 1.0.013] - 2026-09-20

### Admin-Dashboard Web-Login-Widerruf

- Einzelne Web-Logins werden im Admin-Dashboard über einen expliziten Widerruf-Endpunkt abgemeldet und melden nicht gefundene Sessions klar zurück.
- Backend-Version: `1.0.013`.

## [Backend 1.0.012] - 2026-09-20

### Admin-Dashboard Geräte und Danger Zone

- Web-Login-Sessions können in Account-Details einzeln widerrufen werden.
- Die Geräteübersicht nutzt Badges für Plattform, Version, Build und Distribution und zeigt Profilnamen statt roher Profil-IDs, wenn der Snapshot sie enthält.
- Account-Details enthalten eine Danger Zone mit Sitzungen abmelden, Konto löschen und Offline-Geräteverlauf zurücksetzen; aktuell online gesehene Geräte bleiben beim Zurücksetzen erhalten.
- Backend-Version: `1.0.012`.

## [Backend 1.0.011] - 2026-09-20

### Admin-Dashboard Audit-Protokoll

- Bodylose Admin-Requests senden keinen JSON-Content-Type mehr, damit das Leeren des Audit-Protokolls nicht als `400 Bad Request` abgewiesen wird.
- Backend-Version: `1.0.011`.

## [Backend 1.0.010] - 2026-09-20

### Admin-Dashboard Account-Details

- Account-Details zeigen die Bereiche jetzt in der Reihenfolge Statuskarten, Profile, Remote-Konfiguration/Snapshot, Online-Geräte und Änderungen.
- Backend-Version: `1.0.010`.

## [Backend 1.0.009] - 2026-09-20

### Admin-Dashboard Web-Logins

- Aktive Web-Login-Sessions werden in Account-Details nicht mehr als grüne Online-Geräte angezeigt, sondern neutral als gültige Logins.
- Backend-Version: `1.0.009`.

## [Backend 1.0.008] - 2026-09-20

### Admin-Dashboard Online-Filter

- Die Statuskarte „Geräte online“ zählt nur noch account-verknüpfte Online-Geräte, damit Kartenwert und Account-Tabellenfilter übereinstimmen.
- Backend-Version: `1.0.008`.

## [Backend 1.0.007] - 2026-09-20

### Admin-Dashboard und Sitzungsmetadaten

- Admin-Accounts können per klickbarer Statuskarte auf aktuell online gesehene Geräte gefiltert werden.
- Das Admin-Dashboard listet aktive Login-Sessions als Web-/Login-Instanzen und unterstützt das Entfernen alter Gerätehistorien.
- Audit-Protokolle können im Dashboard nach Bestätigung geleert werden; Kommentare sind nur noch beim endgültigen Löschen eines Accounts verpflichtend.
- Neue Account-Sessions speichern optionale Client-, Gerätetyp-, IP- und User-Agent-Metadaten für künftige Admin-Anzeigen.
- Backend-Version: `1.0.007`.

## [Web 1.0.038] - 2026-09-20

### Admin-Sitzungsanzeige

- Web-Login, Registrierung und Token-Refresh melden künftig `client_type: web` und einen groben Gerätetyp an das Backend.
- Web-Version: `1.0.038`.

## [Backend 1.0.006] - 2026-09-20

### Continue-Watching-Synchronisation

- Profilbezogene Continue-Watching-Einträge und Lösch-Tombstones werden bei Cloud-Pushes nach Zeitstempel zusammengeführt und nicht mehr durch unvollständige Web-Payloads überschrieben.
- Backend-Version: `1.0.006`.

## [Web 1.0.037] - 2026-09-20

### Einheitliche Continue-Watching- und Cloud-Synchronisation

- Continue Watching nutzt im Web gemeinsam den profilbezogenen Cloud-Snapshot und die Backend-Watch-History; aktive Cloud-Resumes bleiben unabhängig von Trakt, Simkl oder anderen Anbietern sichtbar.
- Stale oder abgeschlossene Backend-History ersetzt keinen aktiven Snapshot-Resume mehr; aktuelle Cloud-Positionen werden nach dem Provider-Merge nochmals abgesichert.
- Cloud-Revision-Polling ergänzt SSE, damit Einstellungen und Wiedergabefortschritt auch bei einem abgebrochenen EventSource innerhalb weniger Sekunden auf anderen Geräten aktualisiert werden.
- Sehr frühe Resumes, etwa 8 Sekunden, zeigen auf Continue-Watching-Kacheln jetzt einen sichtbaren Minimal-Fortschrittsbalken.
- Web-Version: `1.0.037`.

## [2.5.027] - 2026-09-19

### TheIntroDB für Filme und Serien

- TheIntroDB ist die primäre, keyfreie Quelle für Überspring-Zeitstempel mit StreamNets nativen TMDB-IDs.
- Filme sowie Serienepisoden unterstützen Intro, Recap, Credits und Vorschau; IMDb-ID bleibt als alternative ID verfügbar.
- Offene Credits- und Vorschau-Segmente ohne Endzeit überspringen bis zum tatsächlichen Medienende.
- Das bisherige IntroDB und AniSkip bleiben für Serienepisoden als Fallback erhalten.
- Android-Version: `2.5.027`.

## [2.5.026] - 2026-09-19

### Profile und Wiedergabehinweise

- Die Profilauswahl zeigt wieder „Wer schaut gerade?“; die englische Oberfläche verwendet „Who’s watching?“.
- Continue-Watching-Karten zeigen ausschließlich Fortschritt oder „Up next“, nie ein Watched-Häkchen oder Teilstatus-Minus.
- Intro-, Recap- und Credits-Segmente werden nach einer temporär leeren Anbieterantwort erneut abgefragt, statt für die gesamte App-Sitzung auszufallen.
- Android-Version: `2.5.026`.

## [Web 1.0.036] - 2026-09-19

### Audio-Transcoder und Continue Watching

- Beim Audio-Transcoder-Neustart bleiben Staffel, Episode, Resume-Position, Fortschritt und gespeicherte Dauer erhalten.
- MPEG-TS-Transcoder-Ausgaben ohne eigene Endzeit verwenden die gespeicherte Continue-Watching-Dauer für Restzeit, Scrubber und Fortschritts-Speicherung.
- Web-Version: `1.0.036`.

## [Web 1.0.035] - 2026-09-18

### CSS- und Continue-Watching-Fix

- Einen beschädigten CSS-Block mit losgelösten Deklarationen repariert.
- Die Serienzeile `S… · E… · Titel` ist typografisch explizit an die Film-Titelzeile angeglichen; der Seriencode bleibt akzentfarben.
- Web-Version: `1.0.035`.

## [Web 1.0.034] - 2026-09-18

### Continue-Watching-Titel

- Die Serienzeile `S… · E… · Titel` verwendet jetzt exakt die responsive Schriftgröße und den normalen Schriftschnitt der Film-Titelzeile.
- Der Seriencode bleibt in der aktiven Akzentfarbe, der Episodentitel bleibt neutral.
- Web-Version: `1.0.034`.

## [Web 1.0.033] - 2026-09-18

### Continue-Watching-Titel

- Der Seriencode `S… · E…` verwendet die aktive StreamNet-Akzentfarbe.
- Schriftgröße und Schriftschnitt bleiben identisch zum Filmtitel; der Episodentitel bleibt neutral.
- Web-Version: `1.0.033`.

## [Web 1.0.032] - 2026-09-18

### Continue-Watching-Titel

- Die Serienzeile `S… · E…` verwendet jetzt denselben normalen Schriftschnitt wie Filmtitel.
- Web-Version: `1.0.032`.

## [Web 1.0.031] - 2026-09-18

### Continue-Watching-Titel

- Serienzeilen mit `S… · E…` verwenden jetzt dieselbe Schriftgröße wie Filmtitel in Continue Watching.
- Web-Version: `1.0.031`.

## [Web 1.0.030] - 2026-09-18

### IPTV-Wiedergabe und Genre-Fanart

- Xtream-VOD-HLS/MPEG-TS wird im Browser zuverlässiger direkt erkannt und abgespielt.
- IPTV-HLS nutzt Proxy- und Audio-Transcoding-Unterstützung für Manifest-, Segment- und AAC-Wiedergabe.
- Der Audio-Watchdog bleibt bei Live-MPEG-TS aus und greift gezielt bei Xtream-VOD ein; Playback blendet veraltete Fehlerzustände aus.
- Genre-Fanart liefert bei fehlender Konfiguration oder Upstream-Fehlern einen gecachten leeren Fallback statt eines 5xx-Fehlers.
- Der Standard-Resolver verwendet `https://resolve.streamnet.live`; bekannte IPTV-Playlisten werden über den eigenen Proxy umgeschrieben.
- Web-Version: `1.0.030`.

## [2.5.025] - 2026-09-18

### Continue Watching und Watched-Status

- Android erkennt bereits ab fünf Sekunden Wiedergabe eine bedeutungsvolle Continue-Watching-Position.
- Continue-Watching-Karten zeigen den partiellen Fortschrittsstatus zuverlässig; bei der ersten Episode erscheint weiterhin „Starten“ statt „Fortsetzen“.
- Die Trakt-/Cloud- und Episodenstatus-Zusammenführung wurde für diese Zustände angepasst und durch einen Regressionstest abgesichert.
- Android-Version: `2.5.025` (`versionCode` 426).

## [Web 1.0.029] - 2026-09-18

### Build-Release

- Neuer Web-Build für den aktuellen gemeinsamen Continue-Watching-Sync.
- Web-Version: `1.0.029`.

## [Backend 1.0.005] - 2026-09-18

### Build-Release

- Neuer Backend-Cloud-Build für den aktuellen gemeinsamen Continue-Watching-Sync.
- Backend-Cloud-Version: `1.0.005`.

## [Web 1.0.028] - 2026-09-18

### Gemeinsames Continue Watching

- Web und Android verwenden für Continue Watching nun dieselbe profilbezogene `watch_history` im StreamNet-Backend.
- Der Web-Snapshot bleibt nur noch Fallback bei einem echten Backend-Fehler; eine leere, erfolgreiche History-Antwort löscht veraltete Einträge korrekt.
- Web-Fortschritt wird zusätzlich in `watch_history` gespeichert und beim Entfernen dort gelöscht.
- Watch-History-Änderungen lösen über den bestehenden SSE-Kanal sofortige Aktualisierungen auf verbundenen Geräten aus.
- Web-Version: `1.0.028`.

## [Backend 1.0.004] - 2026-09-18

### Gemeinsames Continue Watching

- Watch-History-Änderungen lösen über den bestehenden SSE-Kanal sofortige Aktualisierungen auf verbundenen Geräten aus.
- Backend Cloud bleibt die gemeinsame profilbezogene Quelle für Continue Watching von Android und Web.
- Backend-Cloud-Version: `1.0.004`.

## [Web 1.0.027] - 2026-09-18

### Watched-Status und Merkliste

- Gesehene Episoden werden im Detailscreen wieder zuverlässig mit einem sichtbaren Checkmark über dem Episodenbild dargestellt.
- Trakt-Progress, StreamNet-Cloud-Watch-Keys und Tracker-History werden für den Episodenstatus zusammengeführt; vollständig gesehene Staffeln erhalten ein Checkmark in der Season-Pill.
- Das Staffel-Checkmark übernimmt die Textfarbe des jeweiligen Pills und bleibt dadurch in aktiven und inaktiven Zuständen lesbar.
- Merkliste hinzufügen und entfernen funktioniert lokal sowie über StreamNet Cloud auch ohne verbundene Trakt-, Simkl- oder MDBList-Integration; Tracker-Sync bleibt optional.
- Web-Version: `1.0.027`.

## [2.5.024] - 2026-09-17

### Watched-Status in Home-Rails

- Filme behalten ihr Gesehen-Häkchen auch nach Cloud-Push/Pull und beim Nachladen weiterer Elemente in langen Home-Rails.
- Pagination merged neue Seiten in den neuesten Home-State, sodass alte Item-Kopien bereits gesetzte Watched-Icons nicht mehr überschreiben.
- Serien zeigen auf Mobile, Tablet und TV ein Minus bei teilweise gesehenen Episoden und ein Häkchen erst bei vollständig gesehenen Serien.
- Fehlende Episodenzahlen werden im Hintergrund aufgelöst, ohne das sofortige Rendern der Home-Rails zu blockieren.
- Android-Version: `2.5.024`.

## [Web 1.0.026] - 2026-09-17

### Episodenstatus und nächste Folge

- Serienkarten zeigen ein Minus bei teilweise gesehenen Serien und ein Häkchen bei vollständigem Abschluss.
- Der Serien-Detailscreen zeigt Gesehen-Icons für die tatsächlich abgeschlossenen Episoden; Cloud-Episodenstände bleiben auch bei partiellen Tracker-Fehlern erhalten.
- Ab 90 Prozent Wiedergabefortschritt wird die laufende Episode sofort lokal und in StreamNet Cloud als gesehen markiert.
- Die nächste verfügbare und bereits ausgestrahlte Episode wird direkt als „Weiterschauen“-Eintrag gespeichert, einschließlich korrektem Wechsel in die nächste Staffel.
- Web-Version: `1.0.026`.

## [2.5.023] - 2026-09-17

### Watched-Checkmarks in Home-Rails

- Watched-Häkchen in normalen Home-Rails laden auf Mobile, Tablet und TV wieder vollständig nach, auch wenn der erste Watched-Cache-Aufbau leer oder zu früh abgeschlossen wurde.
- Die Android-App retryt leere Watched-State-Caches nach kurzer Zeit erneut, statt einen transienten leeren Zustand für die ganze Sitzung als final zu behandeln.
- Android-Version: `2.5.023` ; Backend-Cloud-Version: `1.0.003`.

## [Backend 1.0.003] - 2026-09-17

### Watched-State-Pagination

- Backend Cloud berücksichtigt bei Watched-State-Reads jetzt `offset` und `limit`, sodass Android alle Filme und Episoden über mehrere Seiten laden kann statt wiederholt denselben neuesten Block zu erhalten.
- Die Watched-State-Endpunkte liefern Seiten stabil sortiert nach letzter Änderung und ID aus.
- Backend-Cloud-Version: `1.0.003`.

## [Backend 1.0.002] - 2026-09-17

### Erstes Backend-Cloud-Image

- Der erste veröffentlichte `backend-cloud`-Build verwendet die umbenannte Ordnerstruktur und die korrigierte Versionsvergleichslogik.
- Nach erfolgreichem Container-Publish sendet der eigene Actions-Job diesen deutschen Changelog an das StreamNet-Telegram-Topic.

## [2.5.022] - 2026-09-17

### Gemeinsamer Cloud-Release

- Android-Version: `2.5.022` (`versionCode` 423). Der Release baut die aktuelle APK, Weboberfläche, den Mediaresolver und Backend Cloud erneut.
- Der Android-Publish-Workflow zeigt den Telegram-Versand künftig als eigenen, nachgelagerten Actions-Job an.

## [Web 1.0.025] - 2026-09-17

### Veröffentlichung und Navigation

- Web-Version für den gemeinsamen Cloud-Release erhöht; der versionsgesteuerte Publish-Workflow baut das Web-Image und den Mediaresolver erneut.
- Die aktuelle Desktop-Navigation und Live-TV-Infofeld-Ausrichtung sind Teil dieses Builds.

## [Backend 1.0.001] - 2026-09-17

### Backend Cloud und Veröffentlichung

- Der bisherige Ordner `self-hosted-backend/` heißt jetzt `backend-cloud/`; Docker-Build, GitHub Actions, lokale Befehle und Dokumentation verwenden den neuen Namen.
- Backend-Releases prüfen künftig die Paketversion, bauen und veröffentlichen das Container-Image nur bei einer neuen Version und senden den deutschen Changelog anschließend an das bestehende Telegram-Topic.

## [Web 1.0.024] - 2026-09-17

### Continue Watching und Live-TV-Feinschliff

- Staffel, Episode und Episodentitel in „Weiterschauen“ verwenden nun dieselbe Titeltypografie wie Filmkarten; die Staffel-/Episodenkennung behält den aktiven Akzent.
- Das Live-TV-Infofeld nutzt eine feste Grundhöhe passend zur Player-Vorschau und verdichtet Zeitangabe sowie Plot für eine ruhigere, einheitliche Kopfzeile.
- Profil, Navigation und Einstellungen wurden im festen Desktop-Header gemeinsam leicht nach oben versetzt, damit sie nicht mehr mit dem darunterliegenden Live-TV-Inhalt kollidieren.

## [Web 1.0.023] - 2026-09-17

### Home- und Live-TV-Oberfläche

- Continue-Watching-Episoden zeigen jetzt zuerst Staffel, Episode und Episodentitel; der Serienname steht darunter in derselben dezenten Meta-Schrift wie ein Film-Release-Datum.
- Das Live-TV-Info-Panel trennt Preview-Player sowie Sender- und Programminformationen klarer durch eigene Flächen.
- Live-TV-Aktionsbuttons behalten jetzt ihre natürliche Breite und umbrechen bei Bedarf sauber, statt das Info-Panel unnötig weit aufzuziehen.

## [Web 1.0.022] - 2026-09-16

### Xtream-VOD Mixed-Content-Hotfix

- Der Browser-Remux und die manuelle Audiospur-Probe laden StreamNet-Xtream-VOD jetzt über den eingeschränkten HTTPS-Relay, statt einem Anbieter-Redirect von `https://xui.streamnet.live` auf eine unverschlüsselte HTTP-IP direkt im Browser zu folgen.
- Normale Addon- und Debrid-Dateien bleiben auf ihrem bisherigen direkten Pfad; der Relay wird ausschließlich für `iptv_xtream_vod` vom konfigurierten StreamNet-Xtream-Ursprung verwendet.
- Der produktive Relay wurde mit einem MKV-Byte-Range geprüft: HTTP 206, `video/x-matroska`, `Accept-Ranges: bytes` und korrekter 1-KiB-Teilinhalt.
- Reine Web-Releases senden ihren deutschen Changelog nach erfolgreichem Container-Publish automatisch an das bestehende Telegram-Topic. Normale Web-/Resolver-Commits ohne neue Version lösen keine Nachricht aus.

## [Web 1.0.021] - 2026-09-16

### Webplayer-Audio für Live-TV und VOD

- Chromium erkennt jetzt laufendes Video ohne decodierte Audiobytes und wechselt nach acht Sekunden kontrolliert auf Anbieter-Transcoding, Browser-AAC-Remux oder die nächste Quelle.
- AC-3 und E-AC-3 werden im Browser-Remux nicht mehr aufgrund einer unzuverlässigen MSE-Passthrough-Meldung direkt durchgereicht, sondern zu AAC konvertiert.
- Live-TV kann stumme Audioformate über den neuen Self-hosted-FFmpeg-Endpunkt zu AAC Stereo konvertieren; Video wird ohne Re-Encoding übernommen.
- Der AAC-Endpunkt ist auf explizit erlaubte Hosts begrenzt; `usenetstreamer.mystreamnet.club` ist als zulässiger Ursprung eingetragen. Addon-VOD verwendet weiterhin den Browser-Remux und benötigt dafür CORS- sowie Range-Support der Quelle.
- Gleichzeitige Audio-Transcodes sind über `STREAMNET_MAX_AUDIO_TRANSCODES` von 1 bis 16 konfigurierbar; Standard ist 4. Die Slot-Reservierung erfolgt vor dem Upstream-Aufruf und verhindert paralleles Überschreiten des Limits.
- Das Produktionsimage enthält FFmpeg. Lokale End-to-End-Prüfung: AC-3 5.1 wurde zu AAC Stereo; bei fünf parallelen Anfragen ergaben sich viermal HTTP 200 und einmal HTTP 503, anschließend wurde der Slot wieder freigegeben.
- Produktivtest, Diagnose und Rollback: `docs/superpowers/web-audio-recovery-1.0.021-2026-09-16.md`.

## [2.5.021] - 2026-09-16

### Home-Rails, Hero und Live-TV-PiP

- Gesehen-Häkchen in normalen Home-Rails werden jetzt zuverlässig nach jedem vollständigen Neuaufbau der Kategorien (Katalog-/IPTV-/Cloud-Refresh) sofort wieder angezeigt, statt durch das bisherige 90-Sekunden-Cooldown des Badge-Refreshs übersprungen zu werden.
- Das Veröffentlichungsjahr im Mobile/Tablet-Hero blinkt nicht mehr unter dem Logo ein und aus: Der Hintergrund-Refresh von „Weiter ansehen“ durchläuft jetzt dieselbe Metadaten-Reparatur wie der Sofort-Pfad, bevor er veröffentlicht wird.
- Bild-in-Bild bei Live-TV pausiert den Stream nicht mehr sofort: Der Lifecycle-Handler unterscheidet jetzt zwischen echtem Pausieren und dem Wechsel in den PiP-Modus, analog zum bestehenden VOD-Player.
- Android-Version: `2.5.021` (`versionCode` 422).

## [2.5.020] - 2026-09-16

### Continue Watching bei sehr kurzen Sitzungen

- UI-Akzent-Sync wurde behoben und wird jetzt pro Profil zwischen WebUi und Android App gesynced. Der globale Wert dient nur noch
  als Fallback.
- Android-Version: `2.5.020` (`versionCode` 421); Web-Version: `1.0.020`.

## [2.5.018] - 2026-09-15

### Continue Watching bei sehr kurzen Sitzungen

- Kurz angespielte Filme/Episoden (ab ca. 10 Sekunden Position) erscheinen jetzt zuverlässig in „Weiter ansehen“ auf Android UND im Web, auch wenn die gerundete Prozentzahl bei langem Content noch 0 % anzeigt. Zuvor filterte das Web solche Einträge komplett aus der Kachelliste heraus, obwohl Android sie bereits lokal speicherte und synchronisierte.
- Ist die reale Fortschrittsprozentzahl unter 1 %, aber eine echte Wiedergabeposition vorhanden, zeigen beide Plattformen jetzt einen sichtbaren, minimalen Fortschrittsbalken (Sliver) statt eines leeren Balkens.
- Die Web-Detailansicht bietet in diesem Fall „Fortsetzen“ statt „Abspielen“ als Button-Beschriftung an.
- Sitzungen unter 10 Sekunden bleiben weiterhin als vermutlich unbeabsichtigter Tastendruck ausgeblendet.
- Doku: `docs/superpowers/continue-watching-sub-one-percent-2026-09-15.md`.
- Android-Version: `2.5.018` (`versionCode` 420); Web-Version: `1.0.018`.

## [2.5.017] - 2026-09-15

### Xtream-VOD-Quellenpriorität

- Xtream-VOD-Quellen werden in der manuellen Quellenliste auf Android und im Web vor anderen Quellen angezeigt, sobald mindestens eine solche Quelle vorhanden ist.
- Die automatische Wiedergabe priorisiert Xtream-VOD ebenfalls vor Qualität, Größe und Addon-Gesundheit der übrigen Quellen.
- Wenn kein Xtream-VOD verfügbar ist, bleibt die bisherige Sortierung unverändert. Die Reihenfolge innerhalb der Xtream-VOD-Quellen folgt weiterhin der bestehenden Qualitäts- und Größenlogik.
- Android-Version: `2.5.017` (`versionCode` 419); Web-Version: `1.0.2`.

## [2.5.016] - 2026-09-15

### Mobile Home und Weiterschauen

- Karten in „Weiter ansehen“ priorisieren jetzt ihre konkrete Fortsetzungsinformation unter dem Titel, etwa „S1E1 bei 00:21 fortsetzen“ oder „Ab 55:15 fortsetzen“, statt dort Veröffentlichungsdatum oder Jahr anzuzeigen.
- Das Badge „Neue Episode“ erscheint nur noch für ausdrücklich vom Anbieter als Up Next markierte Episoden. Der Status bleibt auch bei unmittelbaren In-App-Updates der Rail erhalten.
- Der Mobile-Hero zeigt für bereits veröffentlichte Titel nur das Jahr; kommende Titel zeigen stattdessen ein vollständiges Veröffentlichungsdatum.

## [2.5.015] - 2026-09-14

### Cloud-Synchronisierung via SSE

- Android aktiviert jetzt die bestehende SSE-Verbindung zum Self-Hosted Cloud-Backend. Änderungen an Cloud-Daten lösen dadurch auch ohne manuellen Reload einen Home-Refresh aus.
- SSE-Events aktualisieren Continue Watching, Recently Watched, Watchlist, Kataloge, Addons und Einstellungen über den bestehenden Cloud-Pull.
- Ein durch SSE ausgelöster Pull umgeht den normalen 30-Sekunden-Burst-Guard, damit ein vorheriger Startup-Pull keine echte neue Revision verschluckt.
- Die WebUI verwendet weiterhin ihren eigenen SSE-Listener. Beide Clients lesen den autoritativen Cloud-Stand; Revision/CAS sowie die bestehenden Feld-Zeitstempel- und Merge-Regeln verhindern gegenseitiges blindes Überschreiben.

## [2.5.014] - 2026-09-13

### Zuletzt gesehene Inhalte

- Die Reihenfolge der Rails „Zuletzt gesehene Filme“ und „Zuletzt gesehene Serien“ ist korrigiert. Neu als gesehen markierte Inhalte erscheinen jetzt vorne; ältere Inhalte folgen dahinter.
- Die Anzeige liest die letzten Einträge aus den profilbezogenen Watched-Caches, statt die ältesten Einträge mit `.take(20)` auszuwählen.
- Der normale VOD-Player, Continue Watching und die Wiedergabelogik bleiben unverändert.

## [2.5.013] - 2026-09-13

### Live-TV-Audio

- **Live-TV-Ton auf Android TV und Emulatoren**: Live TV verwendet jetzt den mitgelieferten FFmpeg-Audio-Renderer vor den Plattform-Decodern. Dadurch werden fehlerhafte Android-AAC-Zuordnungen bei IPTV-TS-Streams umgangen, die zuvor trotz gestarteten AudioTracks stumm blieben.
- **VOD unverändert**: Der normale Film-/Serien-Player behält Plattformdecoder zuerst, Audio-Passthrough und FFmpeg nur als Fallback. Der Live-TV-Fix verändert den VOD-Audiopfad nicht.
- Die Diagnose zeigte bei den betroffenen IPTV-Sendern `audio/mp4a-latm` und `c2.android.aac.decoder`; `out_standby` trat beim anschließenden Senderwechsel auf und war nicht selbst die Ursache.

## [2.5.012] - 2026-09-13

### StreamNet-Cloud-Portal und Echtzeit-Synchronisierung (SSE)

- **Cloud-Portal vor der WebUI**: Unangemeldete Nutzer werden beim Laden der WebUI direkt auf das StreamNet-Cloud-Portal geleitet (Login, Signup, Passwort-Reset & TV-Code-Kopplung).
- **Echtzeit-Sync via Server-Sent Events (SSE)**: Backend (`/account-sync-events`), WebUI (`subscribeCloudSyncEvents`) und Android-App (`RealtimeSyncManager`) halten authentifizierte SSE-Verbindungen. Revisionsänderungen durch Pushes lösen geräteübergreifend sofortige Hintergrund-Pulls aus.
- **Entfernung von Altlasten**: Veraltete Netlify- und Supabase-Referenzen in der WebUI wurden vollständig entfernt; alle Cloud-Funktionen laufen über das eigene Self-Hosted Backend (`https://auth.mystreamnet.club`).
- **Styling & Typografie**: Portal und Backend nutzen ein abgestimmtes warmes Farbverlaufs-Design ohne Gitterlinien und durchgehend die Inter-Schriftfamilie.
- **E-AC-3 / Audio-Fix**: `AudioCaptureProcessor` signalisiert bei komprimierten Audioformaten (E-AC-3, AC-3, DTS, TrueHD) korrekt `AudioFormat.NOT_SET`, sodass ExoPlayer `DefaultAudioSink` Passthrough- und FFmpeg-Fallback-Pfade nicht blockiert und Tonstille bei E-AC3-Streams behoben ist.

## [2.5.011] - 2026-09-12

### Geräteübergreifende Katalogreihenfolge

- Auf Android gewinnt eine ausdrücklich lokal geänderte Home-Katalogreihenfolge beim nächsten Cloud-Push auch dann, wenn ein anderes Gerät aufgrund einer abweichenden Systemuhr einen höheren Katalog-Zeitstempel gespeichert hat.
- Nach einem erfolgreichen Upload wird die lokale Änderungsmarkierung zurückgesetzt; fehlgeschlagene Uploads behalten sie für den nächsten Synchronisierungsversuch.
- Die WebUI versieht echte Katalogänderungen mit dem von Android verwendeten profilbezogenen Zeitstempel und bewahrt bei fachfremden Einstellungsänderungen einen neueren Cloud-Katalogstand.
- Web-spezifisch ausgeblendete Home-Rails wie TV-Favoriten bleiben Bestandteil der gemeinsamen Katalogreihenfolge und werden nicht allein durch die abweichende Web-Darstellung entfernt.
- Regressionstests decken Web-Katalogänderungen, unveränderte Web-Saves und Android-Pushes bei abweichenden Geräteuhren ab.

## [2.5.010] - 2026-09-12

### WebUI-Kataloge und Collections

- Die Web-Kataloge entsprechen dem aktuellen Android-Stand; veraltete Web-Kataloge sowie „Jahrzehnte“ und „Empfohlen“ werden aus bestehenden Einstellungen entfernt.
- „Kommende Filme“ und „Kommende Serien“ sind korrekt benannt und in der Android-Reihenfolge einsortiert.
- Services, Franchises sowie Film- und Seriengenres öffnen getrennte Film-/Serienansichten mit Fokus auf dem ersten Eintrag und sichtbarer Hero-Fanart.
- Collection-Rails liegen kompakter unter dem Hero, ohne dessen Breite oder Fanart zu verzerren; „Startseite“ schließt eine geöffnete Collection zuverlässig.
- Film- und Seriengenre-Karten zeigen ihre Bezeichnung wie Android zentriert direkt auf der Fanart.
- Laufzeit, Episodencode und Episodentitel auf Medienkarten verwenden die aktive Akzentfarbe; Continue-Watching-Fortschrittsbalken bleiben auch bei einem veralteten Watched-Status sichtbar.

### WebUI-Synchronisierung

- Allgemeine Cloud-Payload-Änderungen werden dauerhaft zwischengespeichert und nach Offline- oder Serverfehlern automatisch erneut synchronisiert.
- VODWisharr-Genre-Fanart wird über eine serverseitige Web-Route geladen, damit der API-Schlüssel nicht an den Browser ausgeliefert wird.

## [2.5.009] - 2026-09-12

### Geräteübergreifendes Weiterschauen

- Cloud-Wiedergabefortschritt wird auf Android auch bei verbundenem Trakt oder MDBList importiert und mit dem Tracker-Stand zusammengeführt.
- Die WebUI verwendet für Cloud- und IPTV-Fortschritt dieselbe 1-Prozent-Schwelle wie Android.

## [2.5.008] - 2026-09-12

### Continue Watching und Cloud-Sync

- Android zeigt angefangene Filme und Episoden bereits ab 1 Prozent Fortschritt in „Weiterschauen“ an.
- Die WebUI bereinigt ihren bereits sichtbaren Browser-Cache sofort anhand profilbezogener Cloud-Tombstones, damit entfernte Titel auch bei vorübergehenden Tracking-Provider-Fehlern nicht wieder erscheinen.
- Von der WebUI gespeicherte Continue-Watching-Einträge verwenden den Android-kompatiblen Medientyp `MOVIE` beziehungsweise `TV`; bestehende ältere Einträge bleiben weiterhin lesbar.
- Regressionstests sichern die 1-Prozent-Schwelle sowie Show- und Episoden-Tombstones ab.

## [2.5.007] - 2026-09-12

### Franchise-Rail

- Alle 20 Franchise-Karten laden ihr gebrandetes 16:9-Fanart aus dem eigenen, unveränderlich gepinnten Asset-Repository statt aus gemischten Legacy- und TMDB-Quellen.
- Separate Franchise-Logo-Overlays wurden entfernt, damit die bereits beschrifteten Fanarts nicht doppelt gebrandet werden.

## [2.5.006] - 2026-09-11

### Home-Karten und Watched-Status

- Watched-Häkchen in normalen Home-Rails werden nach lokalen Watch-Events und Cloud-Restores sofort aktualisiert, ohne durch den bisherigen 90-Sekunden-Cache verzögert zu werden.
- Cloud-importierte Film- und Episodenstände invalidieren den profilbezogenen Watched-Cache zuverlässig.
- Die Häkchen sind oben rechts besser sichtbar und verwenden die aktive Akzentfarbe; Continue Watching sowie die beiden „Zuletzt gesehen“-Rails bleiben weiterhin ohne Häkchen.

### Franchise-Rail

- Franchise-Karten ab „Lord of the Rings“ verwenden erreichbare, für 16:9-Karten geeignete Hintergründe statt der nicht mehr zuverlässig erreichbaren Postimg-Dateien oder stark beschnittener Poster.
- Franchises mit externem TMDB-Hintergrund zeigen ein transparentes Franchise-Logo; bereits gestaltete eigene Cover laden kein zusätzliches Logo.

## [2.5.005] - 2026-09-11

### Home und Profile

- Die Home-Rails „Zuletzt gesehene Filme“ und „Zuletzt gesehene Serien“ zeigen keine Watched-Häkchen mehr.
- Watched-Häkchen in allen übrigen Home-Rails sitzen nun oben rechts und verwenden eine neutrale weiße Darstellung statt Grün.
- In der Profilauswahl befindet sich der StreamNet-Cloud-Button jetzt direkt unter „Profile verwalten“.

### Einstellungen

- Telegram wurde aus den Touch- und TV-Einstellungen entfernt; die Discord-Navigation behält eine lückenlose D-Pad-Fokusreihenfolge.

## [2.5.004] - 2026-09-10

### Home-Kataloge und IPTV-only

- Neue preinstalled MDBList-Rail `upcoming_series` ergänzt: „Kommende Serien“ / „Upcoming Series“ nutzt `https://mdblist.com/lists/snoak/latest-tv-shows` und wird direkt unter der kommenden Filme-Rail einsortiert.
- Die bestehende `coming_soon`-Rail bleibt aus Kompatibilitätsgründen als ID erhalten, wird aber sichtbar als „Kommende Filme“ / „Upcoming Movies“ benannt.
- IPTV-only bleibt als Fresh-Install-Vertrag dokumentiert: neue Profile starten IPTV-only und schalten erst beim ersten installierten und aktivierten VOD-Streaming-Addon einmalig automatisch auf normale VOD-Discovery um.
- Ein Regressionstest stellt sicher, dass IPTV-only auch die neuen Recently-Watched-Film- und Serienrails auf IPTV-/Xtream-Verfügbarkeit filtert.

### Admin-Backend

- Der Admin-Button „Konto löschen“ und „Alle Sitzungen abmelden“ sichern ihr Button-Element jetzt vor asynchronen Bestätigungsdialogen, damit `setButtonBusy()` nicht mehr mit einem verlorenen `event.currentTarget` auf `null` läuft.

## [2.5.003] - 2026-09-10

### VOD-Requests und Quellen

- Neue VOD-Request-Funktion für Filme und Serien direkt aus dem Quellen-Empty-State: Wenn keine Quellen gefunden werden, kann das Medium mit seiner TMDB-ID beim eigenen VOD-Server angefragt werden.
- Serien werden aktuell mit allen Staffeln angefragt; Filme und Serien senden den korrekten Medientyp und nutzen einen Schutz gegen doppelte Anfragen.
- HTTP-Ergebnisse des Request-Portals werden als lokalisierte Erfolgs-, Bereits-angefragt-, Berechtigungs- und Fehlerzustände angezeigt.
- Quellen-Refresh und VOD-Request bleiben getrennte Aktionen; der Quellen-Refresh verändert den Request-Status nicht.
- Der Quellen-Empty-State nutzt den aktiven StreamNet-Akzent, responsive Buttons und funktionierende TV-D-pad-Navigation zwischen Aktualisieren und Anfragen.

### Secrets und Build-Konfiguration

- VODWisharr und VOD-Requests verwenden gemeinsam `VODWISHARR_API_KEY`; das Secret wird nicht doppelt als `VOD_REQUEST_API_KEY` geführt.
- Die VOD-Portal-URL kommt ausschließlich aus `VOD_REQUEST_BASE_URL` und ist in der App nicht mehr fest codiert.
- Lokale `secrets.properties`, `secrets.defaults.properties` und der GitHub-Workflow verwenden denselben Secret-Vertrag; der Workflow nutzt fuer die nicht sensible VOD-Portal-URL einen Default, wenn kein Repository-Secret gesetzt ist.

### Home, Continue Watching und Recently Watched

- Continue-Watching-Progress, Resume-Position und Laufzeit werden bei Start und Rückkehr aus dem lokalen Cache-/History-Fluss zuverlässig zusammengeführt.
- Die Continue-Watching-Karte blendet ihre Watched-Checkmark aus, während andere Home-Rails den Watched-Status weiterhin anzeigen.
- Neue profilbezogene Rails „Zuletzt gesehene Filme“ und „Zuletzt gesehene Serien“ sind als Preinstalled-Kataloge integriert, übersetzt, sortier-/versteckbar und werden bei bestehenden Installationen migriert.
- Recently-Watched-Rails laden cache-first, hydratisieren fehlende TMDB-Details im Hintergrund und aktualisieren sich bei Watched-Events debouncebar ohne vollständigen Home-Neuaufbau.
- Recently-Watched-Rails sind auf maximal 20 Filme beziehungsweise 20 Serien begrenzt.

### UI und Toasts

- Quellen- und Toast-Oberflächen verwenden responsive Größen, zentrierte Inhalte und aktive Akzentrahmen.
- Serienkarten in Continue Watching und „Zuletzt gesehene Serien“ zeigen Staffel-/Episodeninformationen direkt auf dem Cover.
- Der Playlist-Refresh-Button wurde aus Live-TV entfernt; Hintergrundaktualisierung und Refresh in den Einstellungen bleiben erhalten.

## [2.4.008] - 2026-09-09

### Player und Live-TV

- VOD- und Live-TV-Player bieten konsistente Bildformat-Modi: Automatisch, Einpassen, Strecken und Zuschneiden.
- Picture-in-Picture ist im VOD- und Live-TV-Player für Touch-Geräte und TV-D-Pad verfügbar.
- Die Player-Bedienung kann auf Touch-Geräten gesperrt werden; das mittige Entsperr-Icon nutzt den aktiven Akzent und blendet sich automatisch aus.
- Das Live-TV-HUD wurde an die VOD-Steuerungsleiste angeglichen: ohne sichtbare Seek-Kreisbuttons, mit sauber ausgerichteten Sender-/Programm-Aktionen und Streamdetails im Settings-Dialog.
- Live-TV-Qualitätsbadges zeigen kompakt UHD, FHD, HD oder SD; die detaillierte Auflösung bleibt in den Streaminformationen.

### Touch-UI und Theming

- Mobile Untertitel-/Audio-Popups, Settings-Dialoge und Texteingabe-Dialoge verwenden nun den aktiven StreamNet-Akzent für Rahmen, Tabs und Auswahlzustände.
- Live-TV-Kategorie-Pills behalten auch ohne Fokus einen dezenten Akzent-Rahmen; der Fokus bleibt für Touch und D-Pad deutlich hervorgehoben.

## [2.4.007] - 2026-09-09

### Metadaten und Details

- Filme laden fehlende deutsche Beschreibungen, Poster und Hintergründe automatisch aus dem englischen TMDB-Eintrag nach.
- Episoden ergänzen fehlende Namen, Beschreibungen und Vorschaubilder aus den englischen Staffelmetadaten.
- Die Detailansicht ersetzt leere oder unvollständige Beschreibungen durch die beste verfügbare Fassung und zeigt andernfalls einen lokalisierten Hinweis statt eines leeren Feldes.

### Mobile Player

- Das Bildformat kann zwischen Automatisch, Einpassen, Strecken und Zuschneiden gewechselt werden.
- Touch-Geräte können die Player-Bedienung sperren; im gesperrten Zustand blendet ein Tap nur die dezente Entsperraktion ein.
- Vertikales Wischen regelt links die Bildschirmhelligkeit und rechts die Lautstärke. Bei null Prozent Helligkeit folgt das Playerfenster wieder der Systemeinstellung.

### Bibliothek und Lokalisierung

- Die Provider- und Filterleiste der Bibliothek scrollt auf TV automatisch zum fokussierten Eintrag, damit D-Pad-Fokus sichtbar bleibt.
- Verbleibende Collection-Fehlertexte und EPG-Beispielwerte verwenden deutsche beziehungsweise englische Ressourcen statt fest codierter Texte.

## [2.4.006] - 2026-09-08

### TV UI und Kartenlayout

- Das globale Kartenlayout setzt beim Wechsel zwischen Landscape und Poster die individuellen Row-Overrides des aktiven Profils zurück; konfigurierbare Kataloge folgen dadurch direkt der neuen globalen Auswahl und können anschließend wieder einzeln angepasst werden.
- Favorite-TV und Recently-Watched-TV bleiben auch auf TV bei globalem Poster-Modus feste Landscape-Rails.
- Deaktivierte Katalog-Layout-Icons zeigen unabhängig vom gespeicherten Modus korrekt die feste Landscape-Ausrichtung; sichtbare Kataloge zeigen ein normales Auge statt eines durchgestrichenen Auges.
- Live-TV-Netflix aktualisiert Programm-Logo und Programmartwork zuverlässig gemeinsam bei wechselndem Titel, Ende oder Startzeitpunkt; Sendergruppe, Danach-Zeiten und Focusrings wurden visuell abgestimmt.

## [2.4.005] - 2026-09-08

### Live TV und Home

- Favorite-TV- und Recently-Watched-TV-Home-Rails nutzen für Programmartwork wieder denselben frischeren Guide-Window-Pfad wie das Live-TV-Netflix-Layout, damit Home und Live-TV nicht unterschiedliche Fanart-Hintergründe für dieselbe laufende Sendung wählen.
- IPTV-Homekarten dunkeln Programmartwork auf TV stärker ab, behalten Senderlogos aber voll deckend und zeigen Sendername sowie „Danach“ akzentbetont.
- Live-TV-Netflix-Karten übernehmen den Home-Look für Senderlogos und Favoritenstern, nutzen akzentbetonte Sendernamen und Danach-Labels sowie dünnere Focusrings.
- Im Live-TV-Netflix-Hero ist die Sendergruppe wieder neutral gefärbt; Danach-Zeilen zeigen das Label und relative Zeiten im Akzent, Startzeiten in normaler Textfarbe.

## [2.4.004] - 2026-09-08

### Mobile UI und Home

- Mobile-Bottom-Navigation zeigt nur noch Icons ohne Textlabels; Fokusfläche, Fokusrahmen und Auswahlpunkt verwenden den aktiven Theme-Akzent, während die Icons ihre normalen Farben behalten.
- Favorite-TV- und Recently-Watched-TV-Home-Rails bleiben immer im Landscape-Layout und der Layout-Umschalter ist in den Katalog-Einstellungen für diese festen Rails deaktiviert.
- IPTV-Homekarten zeigen Programm-Fanart deutlicher und behandeln das Senderlogo nur noch als kompakten Hinweis, damit Favorite-/Recent-TV-Rails visuell näher am korrekten Live-TV-Netflix-Layout liegen.

## [2.4.003] - 2026-09-08

### Live TV und Bibliothek

- Bibliotheks- und Offline-Empty-States verwenden nun dieselbe ungerahmte, accent-gethemte Center-Komponente.
- Live-TV-Layoutmodus sowie Netflix-/Classic-Infotextgrößen schreiben beim Ändern explizite profilbezogene Cloud-Feldzeitstempel, damit die Einstellungen zuverlässig zwischen Geräten und Profilen synchronisiert werden.
- Mobile-/Tablet-Live-TV rendert wieder den vollständigen Touch-Pfad mit MiniPlayer, Kategorien, Channels und EPG; die ClassicView-Auswahl ist ausschließlich für TV-Geräte aktiv.
- Der mobile MiniPlayer beansprucht nicht mehr die gesamte Parent-Höhe, sodass Kategorie-, Channel- und EPG-Bereich wieder sichtbar bleiben.
- Watchlist- und Library-Empty-States verwenden lokalisierte deutsche/englische Texte und den aktiven Accent für das gemeinsame Empty-State-Icon.

## [2.4.002] - 2026-09-07

### Offline-Downloads

- Erster VOD-/Serien-Download-Slice: Die Quellen-Auswahl bietet eine Download-Aktion, die die konkret aufgelöste Stream-Quelle an einen Media3-`DownloadService` übergibt.
- Im TV-Modus ist die Download-Aktion in der Quellenzeile per D-Pad erreichbar: Rechts wählt den Download-Button, OK startet den Download.
- Ein neues `OfflineDownloadRepository` verwaltet Media3-`DownloadManager`, `SimpleCache`, Download-IDs und MIME-Erkennung für MP4/HLS/DASH-nahe Quellen.
- Unter „Quellen“ gibt es eine eigene Rubrik „Offline-Downloads“ mit Status, Fortschritt, geladener Größe und Entfernen einzelner Downloads.
- Offline-Downloads haben nun zusätzlich eine eigene Hauptseite in TV-Topbar und Mobile-Bottom-Navigation, aufgebaut als nutzerfreundliche Download-Bibliothek.
- Die Offline-Hauptseite zeigt Downloads jetzt als bibliotheksartige Kacheln im Grid statt als breite Listenzeilen.
- Der Downloads-Screen startet auf TV kompakter unter der Topbar und nutzt wie die Bibliothek eine akzentgerahmte Titel-Pill statt eines freistehenden großen Headers.
- TV-Download-Kacheln verwenden nun ein 16:9-Landscape-Fanart-Layout mit seitlichem Fokus-Puffer, damit der Fokusrahmen nicht abgeschnitten wird.
- Neue Offline-Downloads speichern Poster- und Backdrop-URLs in den Download-Metadaten; die Offline-Hauptseite nutzt bevorzugt Backdrops als Fanart.
- Die Offline-Hauptseite repariert fehlende Fanart für ältere Downloads nachträglich über TMDB-Details, sofern MediaType und TMDB-ID in den Download-Metadaten vorhanden sind.
- Offline-Download-Kacheln und Download-Einstellungen zeigen nun neben Abspielen/Pause/Fortsetzen wieder eine sichtbare Löschen-Aktion.
- Auf der Offline-Hauptseite sind die Kachel-Aktionen per TV-D-Pad auswählbar: Links/Rechts wechselt zwischen Primäraktion und Löschen, OK führt die markierte Aktion aus.
- Die Links/Rechts-Navigation der Offline-Kachel-Aktionen folgt nun der sichtbaren Position der Chips: links zu Löschen, rechts zurück zur Primäraktion.
- In den Download-Einstellungen ist die Löschen-Aktion pro Download-Zeile nun ebenfalls per TV-D-Pad anwählbar.
- Offline-Download-Karten zeigen eine akzentfarbene Fortschrittsleiste und stärker akzentgebundene Aktionsflächen; das Progress-/Statuslabel nutzt normale Textfarben, damit die Kachel nicht überakzentuiert wirkt.
- Die Offline-Seite nutzt nun eine eigene TV-D-Pad-Fokuslogik mit sauberem Listenfokus, Scroll-Nachführung und ohne versehentlichen Sprung zur Profilauswahl beim Abspielen.
- Die Offline-Seite verwendet nun die gemeinsamen App-Typografie-Tokens statt eigener Fontgrößen, damit Header, Statuszeilen und Aktionen optisch zu den anderen Screens passen.
- Die Download-Einstellungen zeigen pro Offline-Download jetzt ebenfalls eine akzentfarbene Fortschrittsleiste.
- Download-Status wird zusätzlich aus Media3s DownloadIndex aktualisiert, damit Fortschritt und Fertig-/Fehlerzustände in der App weiterlaufen.
- Wenn ein Offline-Download fertig wird, zeigt die App nun screenübergreifend einen globalen Toast an.
- Fertige Offline-Downloads können aus der neuen Rubrik direkt abgespielt werden; der Player nutzt dafür den Media3-Downloadcache mit dem gespeicherten Download-Key.
- Offline-Playback prüft vor dem Player-Start, ob der gewählte Download noch existiert und wirklich abspielbereit ist; fehlende oder unvollständige Downloads landen nun im bestehenden Player-Fehlerdialog statt in einem kaputten Playback-Start.
- Offline-Playback-Fehler während des Player-Starts lösen keinen Online-Source-Failover mehr aus, sondern werden als Offline-Cache-/Download-Problem gemeldet.
- Aktive Offline-Downloads lassen sich in der Offline-Rubrik pausieren und pausierte Downloads wieder fortsetzen.
- Android-Manifest, Foreground-Service-Permission und Benachrichtigungskanal für Offline-Downloads wurden vorbereitet.
- Der leere Downloads-Screen nutzt nun wie die Bibliothek eine freie Center-Message ohne gerahmte Box.

### Cloud-Synchronisation

- Erzwungenes Cloud-Herunterladen überschreibt nun auch den lokalen Addon-Zeitstempel-Schutz, damit remote vorhandene Addons wie NZB Treasure auf TV-Geräten wieder übernommen werden.
- Automatisches Cloud-Sync ergänzt remote-only Addons nun auch dann, wenn der lokale Addon-Zeitstempel neuer ist; vorhandene lokale Addons behalten dabei ihre lokalen Aktivierungswerte.

## [2.4.001] - 2026-09-07

### Offline-Downloads

- Erster VOD-/Serien-Download-Slice: Die Quellen-Auswahl bietet eine Download-Aktion, die die konkret aufgelöste Stream-Quelle an einen Media3-`DownloadService` übergibt.
- Im TV-Modus ist die Download-Aktion in der Quellenzeile per D-Pad erreichbar: Rechts wählt den Download-Button, OK startet den Download.
- Ein neues `OfflineDownloadRepository` verwaltet Media3-`DownloadManager`, `SimpleCache`, Download-IDs und MIME-Erkennung für MP4/HLS/DASH-nahe Quellen.
- Unter „Quellen“ gibt es eine eigene Rubrik „Offline-Downloads“ mit Status, Fortschritt, geladener Größe und Entfernen einzelner Downloads.
- Offline-Downloads haben nun zusätzlich eine eigene Hauptseite in TV-Topbar und Mobile-Bottom-Navigation, aufgebaut als nutzerfreundliche Download-Bibliothek.
- Die Offline-Hauptseite zeigt Downloads jetzt als bibliotheksartige Kacheln im Grid statt als breite Listenzeilen.
- Der Downloads-Screen startet auf TV kompakter unter der Topbar und nutzt wie die Bibliothek eine akzentgerahmte Titel-Pill statt eines freistehenden großen Headers.
- TV-Download-Kacheln verwenden nun ein 16:9-Landscape-Fanart-Layout mit seitlichem Fokus-Puffer, damit der Fokusrahmen nicht abgeschnitten wird.
- Neue Offline-Downloads speichern Poster- und Backdrop-URLs in den Download-Metadaten; die Offline-Hauptseite nutzt bevorzugt Backdrops als Fanart.
- Die Offline-Hauptseite repariert fehlende Fanart für ältere Downloads nachträglich über TMDB-Details, sofern MediaType und TMDB-ID in den Download-Metadaten vorhanden sind.
- Offline-Download-Kacheln und Download-Einstellungen zeigen nun neben Abspielen/Pause/Fortsetzen wieder eine sichtbare Löschen-Aktion.
- Auf der Offline-Hauptseite sind die Kachel-Aktionen per TV-D-Pad auswählbar: Links/Rechts wechselt zwischen Primäraktion und Löschen, OK führt die markierte Aktion aus.
- Die Links/Rechts-Navigation der Offline-Kachel-Aktionen folgt nun der sichtbaren Position der Chips: links zu Löschen, rechts zurück zur Primäraktion.
- In den Download-Einstellungen ist die Löschen-Aktion pro Download-Zeile nun ebenfalls per TV-D-Pad anwählbar.
- Offline-Download-Karten zeigen eine akzentfarbene Fortschrittsleiste und stärker akzentgebundene Aktionsflächen; das Progress-/Statuslabel nutzt normale Textfarben, damit die Kachel nicht überakzentuiert wirkt.
- Die Offline-Seite nutzt nun eine eigene TV-D-Pad-Fokuslogik mit sauberem Listenfokus, Scroll-Nachführung und ohne versehentlichen Sprung zur Profilauswahl beim Abspielen.
- Die Offline-Seite verwendet nun die gemeinsamen App-Typografie-Tokens statt eigener Fontgrößen, damit Header, Statuszeilen und Aktionen optisch zu den anderen Screens passen.
- Die Download-Einstellungen zeigen pro Offline-Download jetzt ebenfalls eine akzentfarbene Fortschrittsleiste.
- Download-Status wird zusätzlich aus Media3s DownloadIndex aktualisiert, damit Fortschritt und Fertig-/Fehlerzustände in der App weiterlaufen.
- Wenn ein Offline-Download fertig wird, zeigt die App nun screenübergreifend einen globalen Toast an.
- Fertige Offline-Downloads können aus der neuen Rubrik direkt abgespielt werden; der Player nutzt dafür den Media3-Downloadcache mit dem gespeicherten Download-Key.
- Offline-Playback prüft vor dem Player-Start, ob der gewählte Download noch existiert und wirklich abspielbereit ist; fehlende oder unvollständige Downloads landen nun im bestehenden Player-Fehlerdialog statt in einem kaputten Playback-Start.
- Offline-Playback-Fehler während des Player-Starts lösen keinen Online-Source-Failover mehr aus, sondern werden als Offline-Cache-/Download-Problem gemeldet.
- Aktive Offline-Downloads lassen sich in der Offline-Rubrik pausieren und pausierte Downloads wieder fortsetzen.
- Android-Manifest, Foreground-Service-Permission und Benachrichtigungskanal für Offline-Downloads wurden vorbereitet.

### Cloud-Synchronisation

- Erzwungenes Cloud-Herunterladen überschreibt nun auch den lokalen Addon-Zeitstempel-Schutz, damit remote vorhandene Addons wie NZB Treasure auf TV-Geräten wieder übernommen werden.
- Automatisches Cloud-Sync ergänzt remote-only Addons nun auch dann, wenn der lokale Addon-Zeitstempel neuer ist; vorhandene lokale Addons behalten dabei ihre lokalen Aktivierungswerte.

## [2.3.013] - 2026-09-07

### IPTV

- Playlist-Karten in den Einstellungen zeigen fuer Xtream-Listen das Ablaufdatum aus `player_api.php` an; fehlende oder unbegrenzte Angaben erscheinen als „Unbegrenzt“.
- Das Playlist-Ablaufdatum steht nun als eigene akzentfarbene Zeile unter der Beschreibung statt inline im Beschreibungstext.

### Live TV

- Lange EPG-Balken zeigen den Sendungstitel im sichtbaren Teil ihres eigenen Balkens; wenn nur noch wenig Platz bleibt, wird der Titel sauber mit Ellipsis gekürzt.
- TV-Geräte können unter Oberfläche zwischen dem StreamNet-Live-TV-Layout und einem klassischen Layout mit Kategorie-Sidebar, Hero und EPG-Raster wechseln; die Auswahl sowie getrennte Schriftgrößen für Netflix- und Klassik-Infopanels werden profilbezogen über StreamNet Cloud synchronisiert.
- Das klassische Layout verwendet die TV-fähige Kategorie-Sidebar statt Touch-Pills, unterstützt stufige Zurück-Navigation bis zur Topbar und stabilisiert D-Pad-Fokus für Kategorien, Senderliste, EPG und Suche.
- Der klassische Hero wurde kompakter gestaltet, zeigt Programmartwork im gesamten Infopanel, verzichtet auf sichtbare Rahmen und lässt mehr Platz für das EPG-Raster.
- EPG-Programmbalken wurden beruhigt und zeigen nur noch den Programmtitel ohne Live-/Archiv-/Neu-Badges, Zeiten, Dauer oder Beschreibung.
- Das klassische Live-TV-Layout ist in eine eigene `LiveTvClassicLayout`-Komponente ausgelagert, damit Klassik- und StreamNet-/Netflix-Layout getrennt weiterentwickelt werden können.

### Merkliste und Details

- Long-Press auf Episoden öffnet auf Mobile/Tablet das vorhandene Episoden-Aktionsmenü; auf TV entscheidet OK-Halten zuverlässig zwischen Popup und Streamstart.
- Long-Press in der Merkliste und in Bibliotheken öffnet ein Kontextmenü statt sofort zu löschen; lokale Merkliste bietet zusätzlich „Von der Merkliste entfernen“.
- Kontextmenü-Aktionen sind deutsch und englisch lokalisiert.
- Das Episoden-Kontextmenü nutzt nun denselben dunklen, akzentgerahmten Popup-Stil wie die Home-Kontextmenüs.

### Admin-Backend

- Der Snapshot-Editor stempelt geänderte Add-ons, Profil- und IPTV-Felder mit den passenden Sync-Zeitstempeln; App-Pushes führen Add-ons und profilbezogene Felder serverseitig mit dem aktuellen DB-Snapshot zusammen, damit ein Gerät direkt nach einer Admin-Änderung nicht wieder alte lokale Werte speichern kann.
- Top-Level-Addon-Änderungen aus dem Snapshot-Editor werden in die profilbezogenen Addon-Snapshots gespiegelt, damit Geräte den geänderten Addon-Status beim nächsten Pull übernehmen.
- Das Admin-Dashboard kann große Cloud-Snapshots wieder mit kleinen Delta-Änderungen bearbeiten, ohne an zu niedrigen Snapshot-Größenlimits zu scheitern.
- Das neue Admin-Logo `streamnet-app-logo.svg` wird über die Self-hosted-Backend-Asset-Route ausgeliefert.
- Admin-Änderungen an profilbezogenen Feldern schreiben nun denselben `fieldUpdatedAt`-Zeitstempelvertrag wie die App, damit Geräte diese Änderungen nicht beim nächsten Push als stale überschreiben.

## [2.3.012] - 2026-09-07

### Live TV

- TV-Geräte können unter Oberfläche zwischen dem StreamNet-Live-TV-Layout und einem klassischen Layout mit Kategorie-Sidebar, Hero und EPG-Raster wechseln; die Auswahl sowie getrennte Schriftgrößen für Netflix- und Klassik-Infopanels werden profilbezogen über StreamNet Cloud synchronisiert.
- Das klassische Layout verwendet die TV-fähige Kategorie-Sidebar statt Touch-Pills, unterstützt stufige Zurück-Navigation bis zur Topbar und stabilisiert D-Pad-Fokus für Kategorien, Senderliste, EPG und Suche.
- Der klassische Hero wurde kompakter gestaltet, zeigt Programmartwork im gesamten Infopanel, verzichtet auf sichtbare Rahmen und lässt mehr Platz für das EPG-Raster.
- EPG-Programmbalken wurden beruhigt und zeigen nur noch den Programmtitel ohne Live-/Archiv-/Neu-Badges, Zeiten, Dauer oder Beschreibung.
- Das klassische Live-TV-Layout ist in eine eigene `LiveTvClassicLayout`-Komponente ausgelagert, damit Klassik- und StreamNet-/Netflix-Layout getrennt weiterentwickelt werden können.

### Merkliste und Details

- Long-Press auf Episoden öffnet auf Mobile/Tablet das vorhandene Episoden-Aktionsmenü; auf TV entscheidet OK-Halten zuverlässig zwischen Popup und Streamstart.
- Long-Press in der Merkliste und in Bibliotheken öffnet ein Kontextmenü statt sofort zu löschen; lokale Merkliste bietet zusätzlich „Von der Merkliste entfernen“.
- Kontextmenü-Aktionen sind deutsch und englisch lokalisiert.

### Admin-Backend

- Das Admin-Dashboard kann große Cloud-Snapshots wieder mit kleinen Delta-Änderungen bearbeiten, ohne an zu niedrigen Snapshot-Größenlimits zu scheitern.
- Das neue Admin-Logo `streamnet-app-logo.svg` wird über die Self-hosted-Backend-Asset-Route ausgeliefert.
- Admin-Änderungen an profilbezogenen Feldern schreiben nun denselben `fieldUpdatedAt`-Zeitstempelvertrag wie die App, damit Geräte diese Änderungen nicht beim nächsten Push als stale überschreiben.

## [2.3.011] - 2026-09-07

### Live TV

- TV-Geräte können unter Oberfläche zwischen dem StreamNet-Live-TV-Layout und einem klassischen Layout mit Kategorie-Sidebar, Hero und EPG-Raster wechseln; die Auswahl sowie getrennte Schriftgrößen für Netflix- und Klassik-Infopanels werden profilbezogen über StreamNet Cloud synchronisiert.
- Das klassische Layout verwendet die TV-fähige Kategorie-Sidebar statt Touch-Pills, unterstützt stufige Zurück-Navigation bis zur Topbar und stabilisiert D-Pad-Fokus für Kategorien, Senderliste, EPG und Suche.
- Der klassische Hero wurde kompakter gestaltet, zeigt Programmartwork im gesamten Infopanel, verzichtet auf sichtbare Rahmen und lässt mehr Platz für das EPG-Raster.
- EPG-Programmbalken wurden beruhigt und zeigen nur noch den Programmtitel ohne Live-/Archiv-/Neu-Badges, Zeiten, Dauer oder Beschreibung.

### Merkliste und Details

- Long-Press auf Episoden öffnet auf Mobile/Tablet das vorhandene Episoden-Aktionsmenü; auf TV entscheidet OK-Halten zuverlässig zwischen Popup und Streamstart.
- Long-Press in der Merkliste und in Bibliotheken öffnet ein Kontextmenü statt sofort zu löschen; lokale Merkliste bietet zusätzlich „Von der Merkliste entfernen“.
- Kontextmenü-Aktionen sind deutsch und englisch lokalisiert.

### Admin-Backend

- Das Admin-Dashboard kann große Cloud-Snapshots wieder mit kleinen Delta-Änderungen bearbeiten, ohne an zu niedrigen Snapshot-Größenlimits zu scheitern.
- Das neue Admin-Logo `streamnet-app-logo.svg` wird über die Self-hosted-Backend-Asset-Route ausgeliefert.

## [2.3.010] - 2026-09-07

### Trakt, Merkliste und Cloud-Routing

- Die Routing-Option „Automatisch“ heißt nun „Cloud“, damit klar ist, dass die App-eigene Merkliste, Wiedergabefortschritte und Gesehen-Markierungen lokal gespeichert und über StreamNet Cloud synchronisiert werden.
- Die Merkliste bleibt im Cloud-Modus die StreamNet-Merkliste; verbundene Dienste wie Trakt ersetzen sie nicht mehr beim Öffnen der Watchlist durch einen automatischen Pull.
- Die Quellen für Merkliste, Weiter ansehen und Gesehen-Verlauf lassen sich wieder zuverlässig zwischen Cloud, Trakt, Simkl, Trakt + Simkl und MDBList umschalten, abhängig von den verbundenen Diensten.
- Trakt-, Simkl- und Library-Schaltflächen in der Merkliste verwenden nun den aktiven App-Akzent statt fester Anbieterfarben oder weißer Fokusrahmen.

## [2.3.009] - 2026-09-07

### Gesehen-Status und Cloud-Synchronisation

- Manuell als gesehen oder ungesehen markierte Filme und Episoden behalten ihren Status nach dem Verlassen und erneuten Öffnen der Detailseite.
- Profilbezogene Änderungszeitpunkte sorgen dafür, dass beim Zusammenführen mehrerer Geräte die neueste Gesehen-/Ungesehen-Aktion gewinnt, statt entfernte grüne Haken aus einem älteren Cloud-Snapshot wiederherzustellen.
- Einzelne Episoden, Filme und vollständige Staffelaktionen verwenden denselben synchronisierten Statusvertrag; ältere Cloud-Snapshots bleiben kompatibel.

### Cloud-Anmeldung

- Eine gespeicherte Cloud-Anmeldung bleibt auf der Profilauswahl bei vorübergehenden Start-, Netzwerk- oder Prüfproblemen als verbunden sichtbar.
- Nur eine tatsächlich fehlende oder vom Backend mit `401` beziehungsweise `403` abgewiesene Session zeigt wieder den Cloud-Verbinden-Button.

## [2.3.008] - 2026-09-06

### Administration und Updates

- Der App-Update-Dialog zeigt statt des vollständigen Changelogs einen anklickbaren Link zum zugehörigen GitHub-Release.
- Das Self-hosted Backend enthält ein separates Admin-Dashboard für Datenbankkennzahlen, Accounts, Profile, maskierte Cloud-Snapshots und auditierte Remote-Änderungen an Add-ons, Playlists und Profilfeldern.

### Live TV und Programmführer

- XMLTV-Anfragen werden pro Anbieter begrenzt, bei Rate-Limits beziehungsweise Authentifizierungsfehlern abgekühlt und beim Verlassen des Screens zuverlässig abgebrochen.
- Der Programmführer rendert nur das sichtbare Zeitfenster, führt laufende Sendungen anhand der aktuellen Uhrzeit fort und kann Live-Wiedergabe nach einem Behind-live-window-Fehler kontrolliert wiederherstellen.
- Unbekannte Senderqualität bleibt ohne irreführendes SD-Badge und wird für den laufenden Stream anhand der tatsächlichen Videoauflösung ergänzt.
- Der Netflix-artige Live-TV-Infobereich verwendet dieselbe Artwork-Priorität wie die Senderkarten: Programm-Fanart, Kategorie beziehungsweise Länderflagge und zuletzt Senderlogo auf dem Senderfarbverlauf.

### Home, Suche und Wiedergabe

- Das initial fokussierte erste Home-Item startet nun ebenfalls die Detailauflösung, damit vorhandenes Fanart zuverlässig im großen Hero erscheint.
- Favorite-/Recent-TV-Logos werden ohne Clearlogo-Überlagerung eingepasst; Bildanfragen und Kartenübergänge wurden für stabileres Artwork verfeinert.
- Die TV-Suche verwendet einen eindeutigen D-Pad-Fokuspfad und semantische Tabs; Touch-Ergebnisse behalten natürliche, responsive Zeilen.
- Playerfehler, Quellenwechsel sowie Audio-, Sprach- und Untertitelabgleich sind vollständig auf Deutsch und Englisch lokalisiert und unterscheiden konkrete Netzwerk-, Format-, Codec- und Quellenfehler.
- Ein bestehendes Cloud-Profil bleibt während vorübergehender Authentifizierungsfehler als verbunden sichtbar; der Profilwechsel verwendet aus allen Screens denselben stabilen Navigationspfad.

## [2.3.007] - 2026-09-05

### Update-Dialog

- Aktionsbuttons behalten auf TV-Geräten eine lesbare Mindestgröße und sichtbare Beschriftungen, auch wenn umfangreiche Versionshinweise angezeigt werden.
- Der Changelog ist auf TV, Smartphone und Tablet kompakter und separat scrollbar, während die Aktionsleiste dauerhaft sichtbar bleibt.
- Mobile Dialoge berücksichtigen die sicheren Bildschirmränder, damit Buttons nicht mehr hinter der Android-Navigationsleiste liegen.

## [2.3.006] - 2026-09-05

### Branding

- App-, Cloudportal-, Datenschutz-, Diagnose- und Integrationsbezeichnungen verwenden einheitlich „StreamNet“ beziehungsweise „StreamNet Cloud“; der geschützte IPTV-Playlistname „StreamNet TV“ bleibt aus Kompatibilitätsgründen unverändert.

### IPTV

- Titel mit Umlauten und weiteren nicht-ASCII-Buchstaben werden bei Xtream-Film- und Serienabgleichen korrekt transliteriert; ausgeschriebene deutsche Umlaute wie „ue“ werden als zusätzlicher Provider-Alias berücksichtigt.

### Lokalisierung

- TMDB-Genres in Home-Heros und Suchfiltern verwenden nun die App-Sprache statt fest eingebauter englischer Bezeichnungen.

## [2.3.005] - 2026-09-05

### Metadaten

- Deutsche FSK-Freigaben werden, sofern bei TMDB verfügbar, neben IMDb und Budget in großen Home-Heros und auf Detailseiten angezeigt.
- FSK und Filmbudget lassen sich profilbezogen in den Einstellungen ein- oder ausblenden; die Optionen werden über den eigenen Cloud-Backend-Snapshot synchronisiert.

### Update-Dialog

- Lange Versionshinweise scrollen auf Smartphones und Tablets innerhalb des Update-Dialogs, während die Aktionsbuttons sichtbar und oberhalb der Systemleiste erreichbar bleiben.

### Neues App-Branding

- Der sichtbare Appname wurde von „StreamNet TV“ auf „StreamNet“ verkürzt.
- Launcher-Icons, Adaptive- und Monochrom-Icon, Android-TV-Banner sowie die Vektorlogos für Splashscreen, Ladeansicht, Profilauswahl und Bildschirmschoner verwenden das neue StreamNet-Design in allen benötigten Auflösungen.

## [2.3.004] - 2026-09-05

### Stabilität und Leistung

- Ein leerer Home-Bildschirm beginnt ohne den bisherigen pauschalen Startaufschub von bis zu einer Sekunde zu laden; erfolgreiche Home-Metadaten bleiben fünf Minuten im Speicher und bereits sichtbare Disk-Cache-Inhalte behalten den verzögerten Hintergrund-Refresh.
- Schnelle IPTV-Änderungen in den Einstellungen brechen veraltete Gruppen-Ladevorgänge ab und fangen Repository-Fehler an der Coroutine-Grenze ab, statt die App zu beenden.
- Der Home-IPTV-Kanalindex ist bei gleichzeitigen Hintergrund- und UI-Zugriffen threadsicher.
- Parallele Startabfragen für Watch-History und Cloud-Snapshots werden kurzzeitig zusammengeführt, damit Home, Einstellungen und Watchlist nicht denselben Backend-Payload mehrfach gleichzeitig laden.
- Gleichzeitige Detail- und IMDb-Rating-Abfragen für denselben Film oder dieselbe Serie teilen sich einen laufenden Request; fehlende Ratings werden kurzzeitig negativ gecacht und die zugehörigen In-Memory-Caches sind threadsicher.
- Debug-Netzwerklogs enthalten keine Query-Parameter oder API-Schlüssel mehr.
- Lokale Absturzberichte enthalten nun einen begrenzten Stacktrace, damit auch seltene Abstürze ohne verfügbaren Remote-Bericht untersucht werden können.

### Wartung

- Die veraltete Fastify-Option `disableRequestLogging` wurde durch den für Fastify 6 vorbereiteten `LogController` ersetzt, ohne das bestehende benutzerdefinierte Request-Logging zu verändern.
- GitHub Actions wurden auf die aktuellen Node-24-basierten Versionen `checkout@v7`, `setup-java@v6` und `upload-artifact@v7` aktualisiert.

## [2.3.003] - 2026-09-05

### TV-Oberfläche

- TV-Playlist-Karten wurden in separate Informations- und Aktionszeilen erweitert, damit die StreamNet TV-Voreinstellung in TV-Layouts lesbar bleibt.
- Beschreibungen in Kopfzeilen der TV-Settings können nun zweizeilig umgebrochen werden, statt nach einer Zeile abgeschnitten zu werden.
- Beschreibungen für Optionen, Kataloge, Add-ons und Kontexthilfen in den Settings wurden auf maximal zwei Zeilen vereinheitlicht.
- Diagnosetexte und Datenschutzdokumentation wurden korrigiert, um konfigurationsabhängige Absturzberichte von der eigenen Messung der App-Starts abzugrenzen.
- Der fehlende Favoriten-Chip in der Netflix-artigen Live TV-Kategorieleiste wurde wiederhergestellt; Search und alle Kategorien bleiben dabei in einer horizontal scrollbaren Zeile.
- Anbieter von Absturzberichten, Build-Bedingungen, Self-Hosting-Optionen, die Messung der App-Starts und der aktuelle Prüfstatus wurden dokumentiert.

### Automatisierung

- GitHub Releases und der eigenständige Telegram-Workflow verwenden automatisch den passenden deutschen Versionsabschnitt aus `CHANGELOG.md`; der Release-Build sendet ihn erst nach erfolgreicher APK-Erstellung und Release-Veröffentlichung an das konfigurierte Telegram-Thema. Vorschaumodus und automatische Aufteilung langer Changelogs bleiben verfügbar.

## [2.3.002] - 2026-09-04

### Sicherheit

- Eine unabhängige, profilbezogene Settings-PIN für Smartphone, Tablet und TV wurde hinzugefügt. Der gesamte Settings-Bereich bleibt bis zur PIN-Bestätigung gesperrt, während PIN-Hashes und Sperrstatus mit zeitstempelbasierter Konfliktbehandlung synchronisiert werden.
- Steuerelemente zum Festlegen, Ändern, Aktivieren und Deaktivieren der Settings-Sperre wurden hinzugefügt, ohne die PIN im Klartext zu speichern.

### Oberfläche

- Der doppelte Aktivierungsstatus wurde aus IPTV-Playlist-Karten auf Smartphone und Tablet entfernt und die Reihenfolge der Aktionen Bearbeiten, Aktivieren, Kategorie, Neu anordnen und Löschen verdeutlicht.
- Die Seitenleiste der TV-Settings wurde neu sortiert, sodass Profile, Cloud Sync und Accounts sowie Interface, Plugins, Network und Info & Updates jeweils in dieser Reihenfolge angezeigt werden.
- Der ausgewählte Profilakzent wird nun im gesamten Settings-PIN-Dialog verwendet und das Profilstatus-Badge zeigt den tatsächlichen Status der Settings-Sperre an.
- Das Namensfeld im Profileditor und die Steuerelemente auf der linken Seite erhielten einen sichtbaren Akzentfokus; kompakte Aktionen zum Abbrechen und Löschen bleiben in einer Zeile.

## [2.3.001] - 2026-09-04

### Zuverlässigkeit von Cloud und Konten

- Die Auswahl und Zugangsdaten der Anbieter Trakt, Simkl und MDBList wurden mit profilbezogenen Zeitstempeln geschützt, damit ältere Geräte und veraltete Cloud-Nutzdaten neuere Auswahlen oder das Entfernen von Zugangsdaten nicht überschreiben können.
- Der bevorzugte Tracking-Anbieter bleibt beim Verbinden eines anderen Anbieters erhalten; Lesemodi werden nur repariert, wenn ihr ausgewählter Anbieter nicht verfügbar ist.
- Schnell aufeinanderfolgende Cloud-Aktualisierungen in den Settings wurden entprellt und unerwartete Fehler beim Übertragen, Wiederherstellen und Authentifizieren an der Settings-Grenze abgefangen.
- Fehlgeschlagene HTTP-Antworten werden nicht mehr zwischengespeichert und das gemeinsame Netzwerk wird früh genug für Komponenten beim App-Start initialisiert.

### Home Server und Home

- Home-Kataloge von Plex, Jellyfin und Emby wurden auf echte Film- und Serienbibliotheken beschränkt; Sammlungen, Boxsets, Musik, Fotos und gemischte Ansichten werden ausgeschlossen.
- Profilsynchronisierte Steuerelemente für die Bibliothekssichtbarkeit je Server wurden zu den TV- und Touch-Settings hinzugefügt; veraltete oder deaktivierte Kataloge werden aus Home entfernt.
- Die Home Server-Settings wurden in Bereiche zum Hinzufügen, für verbundene Server, Bibliotheken und Serveraktionen neu gegliedert und das Status-Badge für verbundene Server korrigiert.
- Nutzbare zwischengespeicherte Home-Zeilen bleiben bei Aktualisierungen erhalten; statt geladene Inhalte wiederholt zu ersetzen, erfolgt nun nach sechs Stunden eine Aktualisierung veralteter Daten.

### IPTV und Live TV

- Die profilsynchronisierte Sichtbarkeit von StreamNet-Film- und Serienkategorien wurde hinzugefügt, ohne Search, Wiedergabequellen und andere Xtream-Playlists zu beeinflussen.
- Die IPTV-Settings wurden in einen Playlists-Bereich mit einem Unterbereich für jede Playlist sowie getrennten Steuerelementen für Live- und VOD-Kategorien neu gegliedert.
- Die ausgewählte Live TV-Gruppe und der ausgewählte Kanal bleiben bei Playlist-Aktualisierungen und der Navigation in den Settings erhalten.
- Grüne Vorschauartefakte nach dem Verlassen des Vollbildmodus wurden durch die Erzwingung exklusiver ExoPlayer-Surface-Zuständigkeit behoben.

### Oberfläche und Aktualisierungen

- Höhe und untere Platzierung von Toasts über den Navigationssteuerelementen wurden vereinheitlicht und die thematisierte Benachrichtigungsfläche für den IPTV-Fortschritt wiederverwendet.
- Das ausgewählte Akzentdesign wurde auf Plugin-Dialoge angewendet und Plugin-Statusmeldungen sowie Beschriftungen der Tracker-Liste wurden lokalisiert.
- GitHub-Versionshinweise bleiben im Aktualisierungsdialog während Download, erneutem Versuch und Installationsbereitschaft sichtbar.
- Der Android-Release-Workflow wurde aktualisiert, um Versionshinweise zu erzeugen und leere Beschreibungen bestehender Releases nachzutragen.
- Die Ausweichnavigation in Home und der englische Trailer-Fallback wurden verbessert, ohne ausdrücklich angeforderte Videosprachen zu überschreiben.

### Validierung

- Regressionstests für die Bibliotheksfilterung von Home Server, die Sichtbarkeit von IPTV-VOD-Kategorien, die Kompatibilität alter Kataloge und den zeitstempelbasierten Status des Synchronisierungsanbieters wurden hinzugefügt.
- Der Sideload-Kotlin-Build, die aktivierte Sideload-Unit-Test-Suite, die Erstellung der Debug APK, IDE-Diagnosen und Whitespace-Prüfungen wurden validiert.

### Visuelle Konsistenz der Settings

- In den gesamten TV-Settings wurden vorangestellte semantische Symbole hinzugefügt, darunter für Umschalter, Aktionen, Kontointegrationen, benutzerdefinierte Playlists, Kataloge und Steuerelemente für Plugin-Scraper.
- Symbolgröße, Abstände, neutrale Tönung und die Akzentdarstellung des ausgewählten Designs wurden in gemeinsamen und benutzerdefinierten Zeilen der TV-Settings vereinheitlicht.
- Das Styling von In-App-Toasts wurde mit dem aktiven Profilakzent, einem OLED-gerechten Hintergrund und einer Platzierung unten mittig vereinheitlicht; Treffer des Players sowie Telegram-/Aktualisierungsereignisse verwenden nun dieselbe Darstellung, solange die App sichtbar ist.
- Der überflüssige innere Fokusrahmen wurde von Addon-Umschaltern entfernt, während die Fokusmarkierung der gesamten Zeile und D-Pad-Aktionen erhalten bleiben.
- Der Akzent des ausgewählten Designs wurde auf Addon-Aktualisierungs-/Installationsaktionen und den Dialog zur Auswahl des AI-Modells angewendet.
- Platzhalter für StreamNet-Zugangsdaten und der standardmäßige Eingabeplatzhalter der Settings wurden auf Englisch und Deutsch lokalisiert.
- Die Android-Anwendung wurde auf `2.2.005` (`versionCode` 380) angehoben.
- Implementierungsverhalten und Validierung wurden in `docs/superpowers/settings-visual-consistency-2026-09-03.md` dokumentiert.

### Feinschliff für Wiedergabe, IPTV, Search und Portal

- Ein eingebetteter erzwungener Untertitel passend zur aktiven Audiosprache wird nun auch dann automatisch ausgewählt, wenn normale Untertitel auf Off stehen; ausdrückliche manuelle Untertitelauswahlen bleiben erhalten.
- Home-Logo-Caches werden bei einer Änderung der Inhaltssprache invalidiert, damit Home und Details dasselbe lokalisierte Artwork bevorzugen.
- Ein profilbezogener, cloud-synchronisierter Schalter für die IPTV-VOD-Suche wurde hinzugefügt, der die Suche nach Xtream-Film-/Serienquellen und das Vorwärmen des Caches steuert, ohne Live TV oder konfigurierte Playlists zu beeinflussen.
- Der Abgleich in IPTV-only Home wurde durch Prüfungen von TMDB ID, IMDb ID und Erscheinungsjahr verbessert, bevor auf normalisierte Titel zurückgegriffen wird.
- Geladene Home-Karten bleiben während der Seitennavigation sichtbar und die Fokuswiederherstellung landet nicht mehr auf Platzhaltern für weitere Seiten.
- Die Zuverlässigkeit des Xtream-Katalogs wurde durch Verwendung des langlebigen IPTV-HTTP-Clients und das Entfernen kurzer, verschachtelter Such-Timeouts aus vollständigen Katalog-Fallbacks verbessert.
- Aktivierung und dauerhafte Auswahl von TV-Search-Filtern, die Anime-Filterung sowie das Styling mit aktivem Akzent wurden für gängige Enter-Tastenvarianten von Fernbedienungen korrigiert.
- Die TV-Playlist-Settings wurden mit einer eigenen Bereichsüberschrift, einheitlichen Symbolen und Fokus-Styling neu gegliedert; die destruktive Aktion zum Löschen der Playlist steht nun zuletzt.
- Während der IPTV-Einrichtung wird Ladefeedback nun sofort angezeigt und Toast-Benachrichtigungen werden oberhalb der Einrückungen der Systemnavigation platziert.
- Die mobile Inhaltsreihenfolge auf den selbst gehosteten Seiten Privacy und Cloud-Konto wurde korrigiert, ohne den Ablauf der Kontolöschung zu verändern.
- Die Android-Anwendung wurde auf `2.2.004` (`versionCode` 379) angehoben.
- Implementierungsverhalten und Validierung wurden in `docs/superpowers/playback-iptv-search-polish-2026-09-03.md` dokumentiert.

### IPTV-only Home und Xtream VOD

- Ein profilbezogener IPTV-only-Modus für TV, Tablet und Smartphone wurde hinzugefügt, der die Home-Darstellung filtert, ohne konfigurierte Kataloge oder zwischengespeicherte Daten zu löschen.
- Nach Anbietern gruppierte Xtream-Film- und -Serienzeilen wurden hinzugefügt, einschließlich stabiler unaufgelöster Identitäten für Einträge ohne TMDB IDs und verzögerter Metadatenauflösung beim Fokussieren oder Öffnen von Karten.
- Continue Watching bleibt sichtbar, während der IPTV-only-Modus aktiv ist und während die Anbieterverfügbarkeit noch geladen wird.
- Die Klassifizierung der Wiedergabe und die Fortschrittsspeicherung für unaufgelöste Xtream VOD-Inhalte wurden korrigiert, damit negative lokale Identitäten nicht mit Live TV verwechselt werden.
- Die selbst gehostete Wiedergabeverlauf-API darf negative Identitäten nur für die vorgesehene Quelle `iptv_xtream_vod` synchronisieren; null und nicht zugehörige negative IDs werden weiterhin abgelehnt.
- Selektive IPTV-Playlist-Importe und das Aktivierungsverhalten älterer Playlists wurden robuster gemacht und mit gezielten Regressionstests abgedeckt.

### Touch- und Live TV-Erlebnis

- Eine größere Live TV-Vorschau für Tablets im Querformat und ein höhenangepasstes Panel im TV-Stil für das aktuelle und kommende Programm wurden hinzugefügt; Kategorien und EPG-Raster bleiben sichtbar.
- Das rote LIVE-Badge wurde aus EPG-Zellen auf Smartphone und Tablet entfernt, auf dem TV bleibt es erhalten.
- Das ausgewählte Akzentdesign wurde auf das Touch-Search-Feld, den Cursor, Ladeanzeigen und ausgewählte Filter-Chips angewendet.
- Das Verhalten von Sammlungen und Home wurde für die IPTV-only-Darstellung, das Vorladen beim Kartenfokus und den Artwork-Fallback von Anbietern verfeinert.

### Selbst gehostetes Kontoportal

- Bekannte browserseitige Fehler bei Authentifizierung, Kopplung, Passwort, Löschung und Discord wurden auf Deutsch lokalisiert, während der Vertrag der Backend-API sprachneutral bleibt.
- Die Seiten für Anmeldung, Datenschutz, Kontolöschung und Discord wurden mit dem dunkel-goldenen visuellen System von StreamNet und einer gemeinsamen Spracheinstellung vereinheitlicht.
- Die Seiten für Datenschutz und Kontolöschung wurden ohne Navigationsleisten mit demselben eigenständigen Sprachumschalter und derselben Logo-Struktur innerhalb der Oberfläche wie die Hauptkontoseite neu erstellt.
- Die Datenschutzerklärung wurde für Mobilgeräte optimiert, einschließlich begrenztem horizontalem Scrollen für breite Datentabellen und Überlaufprüfungen in Smartphone- und Desktop-Ansichten.
- Regressionstests öffentlicher Seiten für deutsche Fehler, responsives Styling und einheitliches StreamNet-Branding wurden hinzugefügt.

### Veröffentlichung

- Die Android-Anwendung wurde auf `2.2.003` (`versionCode` 378) angehoben.
- Implementierungsgrenzen, Validierung und Hinweise zur Beibehaltung bei Merges wurden in `docs/superpowers/iptv-only-vod-and-portal-2026-09-02.md` dokumentiert.

### Zuverlässigkeit von Cloud-Sitzungen

- Die Übermittlung von TV-Kopplungstokens erfolgt nun atomar, sodass sich überschneidende Statusabfragen nicht dasselbe Aktualisierungstoken erhalten können.
- Eine verzögerte Ablehnung der Aktualisierung kann keine neuere Sitzung mehr löschen, die bereits von einer anderen Anfrage gespeichert wurde.

### Live TV-Kategorie-Artwork und Settings-Fokus

- Für Live TV wurden 15 mitgelieferte Kategorie-Hintergründe und 255 SVG-Länderflaggen mit anbieter-/kategoriebezogenen Zuordnungen und Länderaliasen hinzugefügt.
- Kategorie-Artwork ohne Flaggen wurde auf Home-Karten für Favorite TV und Recently Watched TV, den Home-Hero und den IPTV-Programmdialog angewendet; externes Programm-Artwork bleibt die erste Wahl.
- Kategorie-Artwork wurde auf die Netflix-artigen Live TV-Senderkarten und das Info-Panel im TV-Modus angewendet; Länderflaggen bleiben auf Karten beschränkt und werden nie über Hero-/Info-Hintergründe gestreckt.
- `STREAMNET RELAX` bleibt beim Senderlogo-Fallback ohne Kategorie-Artwork oder Länderflaggen erhalten.
- Der Abgleich mit TMDB, TVDB und Fanart.tv wurde durch gestaffelte Titelabfragen, Spin-off-bewertete Gewichtung, die Kanonisierung von `Navy CIS` und wiederholbares negatives Artwork-Caching verbessert.
- Die Sortierung von TV-IPTV-Kategorien wurde überarbeitet, um den einzigen äußeren Settings-Scroller zu verwenden, den Fokus auf der verschobenen Kategorie zu halten, den übernommenen Scrollstatus zurückzusetzen und eine akzentfarbene Auswahlmarkierung der fokussierten Zeile ohne ausgeblendete Zeilen oder Seitensprünge anzuzeigen.
- Gezielte Regressionstests für die Auflösung von Kategorien/Flaggen, die Eignung von Home-Artwork, den IPTV-Titelabgleich, die Kategoriesortierung und die Fokusbewegung wurden hinzugefügt.

### Cloud-Sitzungen, TV-Metadaten und IPTV-Artwork

- Eine gespeicherte StreamNet Cloud-Sitzung bleibt bei vorübergehenden Fehlern der Token-Aktualisierung oder des Netzwerks bestehen; Sitzungen, die eindeutig abgelaufen oder abgelehnt sind oder kein Aktualisierungstoken besitzen, werden weiterhin abgemeldet.
- Die Lokalisierung von TV-Metadaten wurde verbessert, indem Felder in der App-Sprache beibehalten und nur fehlende Werte aus englischen TMDB-Details ergänzt werden.
- TV-Logos werden nach App-Sprache, Englisch und anschließend neutralem Artwork priorisiert; Hintergründe nach neutralem Artwork, App-Sprache und anschließend englischem Artwork.
- Episodensuffixe wurden bereinigt und diakritische Zeichen beim IPTV-Artwork-Abgleich beibehalten, damit lokalisierte EPG-Titel zuverlässiger aufgelöst werden.
- Für IPTV-Artwork werden sowohl Film- als auch TV-Ergebnisse von TMDB durchsucht und die EPG-Dauer als weicher Typhinweis verwendet. Programme mit langen, exakt übereinstimmenden Titeln bevorzugen nun ein Filmergebnis, damit Titel wie `Rambo` nicht einer gleichnamigen TV-Serie zugeordnet werden.
- EPG-Start-/Endzeiten werden an den Home-Hero, Home-IPTV-Karten und Live TV-Karten weitergegeben; filmartige Artwork-Cache-Einträge wurden von gemischten Suchen getrennt.

### App-Start, Aktualisierungen und Validierung

- Statt eines lediglich angesehenen Kanals wird wieder der aktuell wiedergegebene Live TV-Kanal hergestellt; der gemerkte Kanal bleibt erhalten, während asynchrone Playlists noch geladen werden.
- Das Wiedergabeziel einer Serie wird bei der ersten tatsächlichen Rückkehr vom Player aktualisiert, sodass nach Abschluss von Episode 9 der Details-Button auf Episode 10 aktualisiert wird, statt die veraltete Beschriftung für Episode 9 anzuzeigen.
- Eine neu ausgewählte, noch nicht gestartete Up Next-Episode bleibt in der Continue Watching-Zeile von Home, wenn noch ein veralteter entfernter Eintrag für die vorherige Episode vorhanden ist.
- Automatische signierte Android-Builds wurden auf Pushes beschränkt, die `versionCode` oder `versionName` ändern; manuelle Workflow-Ausführungen bleiben verfügbar.
- Automatische Aktualisierungsprüfungen öffnen neu verfügbare, nicht ignorierte Releases; manuelle Prüfungen können weiterhin ein ignoriertes Release erneut öffnen.
- Regressionstests für Cloud-Sitzungen beim App-Start, die Sortierung lokalisierter Artworks, mehrdeutige Film-/TV-IPTV-Titel, die Wiederherstellung von Live TV und das Verhalten des Aktualisierungsdialogs wurden hinzugefügt.
- Der offizielle Android-Build `2.1.105` wurde mit der vollständigen optionalen Sideload-Debug-Unit-Test-Aufgabe und der APK-Erstellung validiert.

### Evaluierung von Media3 1.10.1

- Der getestete Media3-Abhängigkeitssatz `1.10.1` wurde nach der Evaluierung auf `test/media3-1.10.1` in den offiziellen Build `2.1.107` übernommen.
- Die Media3-Module ExoPlayer, HLS, DASH, OkHttp-Datenquelle, UI, Sitzung und Common wurden auf `1.10.1` aktualisiert.
- Die FFmpeg-Erweiterung von Jellyfin bleibt auf `1.9.0+1`, da kein passendes Artefakt für `1.10.1` verfügbar ist; der benutzerdefinierte Dolby Vision-Matroska-Extractor auf Basis von Media3 `1.9.0` bleibt bis zur Validierung der Wiedergabe auf Geräten erhalten.
- Es wurde bestätigt, dass der Media3-Test-Branch die Sideload-Debug-Unit-Tests besteht und eine APK erstellt. Die Checkliste für Dolby Vision, DTS/TrueHD/Atmos, HLS, DASH, Spulen, Untertitel und Fallback auf echten Geräten bleibt zur Kompatibilitätsverfolgung dokumentiert.
- Branch-Matrix, Cloud-/Proxy-Feature-Flags, erwartete Vorteile von Media3, Kompatibilitätsgrenzen und Testcheckliste wurden in `docs/media3-1.10.1-evaluation.md` dokumentiert.

### APK-Größe und Build-Kompatibilität

- Die standardmäßige universelle APK wurde von 206.58 MB auf 115.25 MB verkleinert, indem 32-Bit- und 64-Bit-ARM-Bibliotheken paketiert wurden; optionale x86/x86_64-Emulator-Builds über `-PincludeX86Abis=true` bleiben verfügbar.
- 109 unveränderte Avatar-, Ranking- und Sportbilder wurden in WebP konvertiert, wobei beide benutzerdefinierten StreamNet-Launcher-Banner Byte für Byte erhalten blieben.
- Die Ressourcenverkleinerung für Releases wurde aktiviert; das validierte ARM-Sideload-Release ist 90.73 MB groß und enthält weiterhin die StreamNet-Banner sowie die referenzierten Avatar-, Ranking- und Sportressourcen.

### Settings, Aktualisierungen und Rückmeldungen

- Die TV-Settings wurden in eigene Bereiche `Profile > Cloud Sync` und `System > Info & Updates` aufgeteilt; Tracking-Anbieter bleiben unter Accounts.
- Aktualisierungsanzeigen spiegeln nun die tatsächliche GitHub-Release-Prüfung wider, statt lediglich die Unterstützung von Selbstaktualisierungen anzuzeigen.
- Sichtbare Phasen der Code-Kopplung für Home Server wurden für Genehmigung, Serversuche, Verbindung, Laden der Bibliothek und abschließende Einrichtung hinzugefügt.
- App-Toast-Benachrichtigungen wurden in ein nicht interaktives Overlay-Fenster verschoben, damit Status- und Fehlermeldungen über geöffneten Dialogen sichtbar bleiben, ohne Touch- oder D-Pad-Eingaben zu blockieren.
- Die unzuverlässige Einstellung für den Start nach dem Gerätestart sowie Receiver, Berechtigung, gespeicherte Präferenz und Cloud-Sync-Feld wurden entfernt.

### StreamNet Cloud, Profile und Kontosicherheit

- Wechselndes gemischtes Film- und Serien-Artwork wurde zum Ladebildschirm beim App-Start und zur Profilauswahl hinzugefügt und wechselt alle fünf Sekunden aus einem gemeinsamen Vorladepool.
- Die Profilauswahl wurde durch Entfernen der Überschrift und des äußeren Profilcontainers vereinfacht; unter dem StreamNet-Logo wurde eine kompakte, D-Pad-fokussierte Aktion `StreamNet Cloud` hinzugefügt.
- Sichtbare Verweise auf den Cloud-Dienst wurden in StreamNet Cloud umbenannt und das StreamNet Club-Logo auf den selbst gehosteten Seiten für Anmeldung, Datenschutz, Löschung und Erfolg eingeführt.
- Die Behandlung von Anmeldung und abgelaufenen Sitzungen wurde verbessert, sodass ungültige StreamNet Cloud-Zugangsdaten und widerrufene Sitzungen klarere Fehler erzeugen und veraltete lokale Authentifizierungen entfernt werden.
- Die dauerhafte Kontolöschung wurde robuster gemacht, sodass Kontositzungen, Snapshots, Kopplungssitzungen, Nutzungsereignisse, Wiedergabeverlauf und Wiedergabestatus transaktional entfernt werden; PostgreSQL-Kaskadenbedingungen und Regressionstests wurden hinzugefügt.

### Interaktion von Home und IPTV

- Ein thematisierter, vom D-Pad isolierter IPTV-Programminformationsdialog mit Hintergrund, Logo, Metadaten, Details zum aktuellen Programm sowie Wiedergabe- und Favoritenaktionen wurde hinzugefügt.
- IPTV-Programmdetails und das Umschalten von Favoriten wurden zu Medien-Kontextmenüs hinzugefügt; der Status der Home-Zeilen bleibt bei Änderungen der Programmdaten stabil.
- Die mobile Fehlerdarstellung wurde verfeinert und die Startauswahl von Home so aktualisiert, dass die erste sichtbare konfigurierte Zeile bevorzugt wird.

### Cloud-Migration und Lokalisierung

- Produktive Android-Release-Builds wurden auf das selbst gehostete StreamNet-Backend unter `auth.mystreamnet.club` umgestellt.
- Die verifizierte Migration von 10 Netlify-Konten und 5 selbst gehosteten Snapshots einschließlich Daten mehrerer Profile und ohne verwaiste Snapshots wurde dokumentiert.
- Fest codierte Android-Toast-Benachrichtigungen wurden mithilfe englischer und deutscher Ressourcenvarianten lokalisiert.

### Hinzugefügt

- Eine IPTV-Einstellung zum Ein- oder Ausblenden der Live TV-Sonderkategorien (All Channels und Recently Watched) wurde hinzugefügt, einschließlich Settings-Oberflächen für TV und Mobilgeräte sowie dauerhaftem profilbezogenem Verhalten.
- Eine geschützte StreamNet TV-Playlist-Voreinstellung wurde hinzugefügt, die bei neuen Profilen bereitsteht, ihren konfigurierten Host nicht in der Settings-Oberfläche anzeigt und sich mit dem persönlichen Benutzernamen und Passwort des jeweiligen Benutzers verbindet.
- Bestehende manuelle StreamNet TV-Anmeldungen wurden zur Voreinstellung migriert und das Playlist-Kapazitäts-Badge so korrigiert, dass nur konfigurierte Quellen in den drei verfügbaren Plätzen gezählt werden.

### Live TV, IPTV und Fokus

- Die Rahmenstärke der Live TV-Auswahl wurde in Kategorieseitenleiste, Senderliste, Suchergebnissen und EPG-Programmzellen des TV-Modus auf 1dp reduziert.
- Der Startfokus von Live TV wurde wiederhergestellt und robuster gemacht, sodass er auf der ausgewählten/gemerkten Kategorie landet, statt auf Search zurückzufallen.
- In der Kategorieseitenleiste wurde ein ausschließlich expliziter Search-Fokus erzwungen, sodass Search nur bei absichtlichem Öffnen den Fokus erhält.
- Die Netflix-artigen Kategorie- und Senderzeilen von Live TV werden nach einem Bildschirmwechsel oder Neustart der App wieder auf den aktuell wiedergegebenen Sender gesetzt.
- Die Reihenfolge der Playlist-Kategorien und Einstellungen für ausgeblendete Kategorien bleiben bei der Migration der StreamNet TV-Voreinstellung sowie profil- und cloud-synchronisiert geräteübergreifend erhalten.
- Der mobile Live TV-Programmführer verwendet beim Laden einer neu ausgewählten Kategorie nicht mehr ein kleineres vorheriges Kategoriefenster.
- Die seitlichen EPG-Informationen des Mini-Players folgen nun dem aktuell fokussierten Sender, während in der Senderliste nach oben/unten gescrollt wird.
- Xtream-EPG-Zuordnung, Beibehaltung von Beschreibungen, erneute Versuche für sichtbare Sender und authentifizierter XMLTV-Fallback wurden verbessert, damit Home und Live TV konsistente, umfangreiche Programmdaten anzeigen.
- Eine manuelle Playlist-Aktualisierung veröffentlicht Senderänderungen nun sofort und erzwingt eine vollständige EPG-Aktualisierung, während bestehende Daten bei vorübergehenden Fehlern erhalten bleiben.
- Der Live TV-Hero und die Senderkarten im TV-Modus wurden mit größeren Senderlogos, TMDB-bewussten Logo-Hintergründen, kompakten Zeilen für kommende Programme und einem klareren Aktualisierungsstatus verfeinert.

### Home und Watchlist

- Automatische Aktualisierungsdialoge für neu verfügbare, nicht ignorierte App-Releases wurden nach dem Verschieben der Aktualisierungseinstellung wiederhergestellt.
- Anbieter- und Aktionssteuerelemente der Library, einschließlich My Watchlist, wurden als akzentgestaltete Pillen-Buttons mit fokussiertem und ausgewähltem Status neu gestaltet.
- Die automatische Wiedergabe des Live TV-Heros wurde für die Zeilen Favorites und Recently Watched TV deaktiviert; Artwork, Programminformationen und manuelle Wiedergabe bleiben erhalten.
- Home-IPTV-Karten wurden an die Artwork-Darstellung von Live TV angeglichen und das MGM+-Dienst-Artwork mit einer gültigen Quelle im Querformat wiederhergestellt.
- Es wurde behoben, dass nach dem Entfernen des letzten Watchlist-Eintrags eine veraltete Karte sichtbar blieb, bis die Ansicht verlassen wurde.
- Hinzufügungen und Entfernungen in der Watchlist aus Home, Details und Watchlist werden als maßgebliche lokale Cloud-Snapshots synchronisiert, mit wiederholbarer Fehlermeldung.
- Filme und Episoden werden bei 90% Wiedergabefortschritt oder Abschluss automatisch als angesehen markiert; die lokale Synchronisierung sowie die Synchronisierung mit Supabase, Trakt, Simkl und MDBList bleiben erhalten.
- Manuell als angesehen markierte Filme und Episoden kehren nicht mehr mit veraltetem Fortschritt zu Continue Watching zurück. Exakte zeitgestempelte Entfernungsmarkierungen werden nun geräteübergreifend zusammengeführt, während die nächste Episode weiterhin für Up Next infrage kommt.
- Der Start von Home wurde mit profilbezogenen Katalogplatzhaltern verbessert, nachlaufende Skelette wurden aus statischen Sammlungszeilen entfernt und die mobile Profil-/Search-Kopfzeile bleibt auch ohne Continue Watching sichtbar.
- Verdeckte IPTV- und Sammlungsvorschau-Wiedergabe wurde auf Touch-Geräten deaktiviert und die Audio-/Video-Anzeige der TV-Vorschau bis zum ersten gerenderten Frame verzögert.
- Mitgeliefertes Sammlungs-Artwork und konvertierte H.264-Intro-Videos wurden für eine zuverlässige Cache-Invalidierung auf eine unveränderliche, StreamNet-eigene Asset-Revision verschoben.
- Episoden-/Fortsetzungs- und Restzeit-Badges von Continue Watching wurden auf Deutsch lokalisiert.

### Player und Untertitel

- Untertitel-Zeitprüfungen werden bei exakten Übereinstimmungen des Release-Namens übersprungen; Erkennung und Fallback für eingebettete PGS-, VobSub- und DVB-Bitmap-Untertitel zur Verwendung mit AI-Übersetzung wurden verbessert.
- Der Angesehen-Status von Filmen und Episoden wird lokal und im Konto-Snapshot gespeichert, bevor optionales Scrobbling bei externen Anbietern erfolgt.

### Lokalisierung

- Neue Beschriftungen für IPTV-Sortierung/Sonderkategorien wurden zu den String-Ressourcen hinzugefügt und die neuen Settings-Texte erhielten deutsche Übersetzungen.
- Deutsche Beschriftungen für die Restzeit und Episodenfortsetzung in Continue Watching wurden hinzugefügt.

### Gerätestart, Wiedergabe und Launcher-Integration

- Die automatische Wiedergabe der nächsten Episode wurde verhindert, wenn diese noch nicht ausgestrahlt wurde oder ihre TMDB-Metadaten zum Ausstrahlungsdatum nicht verfügbar sind; die manuelle Episodennavigation bleibt verfügbar.
- Der Abgleich von Originaltiteln wurde zu Telegram-Suchen nach Filmen und Serien hinzugefügt, damit fremdsprachige Dateinamen und Beschriftungen neben englischen und lokalisierten Titeln zuverlässig aufgelöst werden.
- Kompakte Querformat-Layouts für kleine Touch-Smartphones wurden hinzugefügt: Die untere Navigation und der Live TV-Mini-Player verwenden nun feste responsive Abmessungen, während Hochformat-, Tablet- und TV-Layouts unverändert bleiben.
- Untertitel von Continue Watching auf Google TV wurden an die In-App-Karte angeglichen, einschließlich der lokalisierten S1E1-Startbeschriftung; Launcher-Artwork, Fortschritt, Reihenfolge und Deep Links bleiben profilbezogen.
- Media3/ExoPlayer bleibt auf `1.9.0` festgesetzt; Aktualisierungen erfordern einen neuen APK-Build, da der mitgelieferte Dolby Vision-Matroska-Extractor bei jeder Anhebung von Media3 überprüft werden muss.
