import assert from "node:assert/strict";
import { EventEmitter } from "node:events";
import { existsSync, readFileSync, writeFileSync } from "node:fs";
import test from "node:test";
import { createBackup, pgDumpVersion, pgEnvironment } from "../src/pg-backup.js";

function fakeSpawn({ code = 0, stdout = "", stderr = "", error = null, writeFile = true } = {}) {
  const calls = [];
  const spawn = (command, args, options) => {
    calls.push({ command, args, options });
    const child = new EventEmitter();
    child.stdout = new EventEmitter();
    child.stderr = new EventEmitter();
    child.kill = () => child.emit("close", null, "SIGKILL");
    setImmediate(() => {
      if (error) return child.emit("error", error);
      const fileIndex = args.indexOf("--file");
      if (writeFile && fileIndex !== -1 && code === 0) writeFileSync(args[fileIndex + 1], "PGDMP-fake");
      if (stdout) child.stdout.emit("data", stdout);
      if (stderr) child.stderr.emit("data", stderr);
      child.emit("close", code, null);
    });
    return child;
  };
  return { spawn, calls };
}

test("the connection comes from the URL through the environment, never the command line", () => {
  assert.deepEqual(pgEnvironment("postgres://stream:p%40ss@db.internal:5433/streamnet?sslmode=require"), {
    PGHOST: "db.internal", PGPORT: "5433", PGUSER: "stream", PGPASSWORD: "p@ss", PGDATABASE: "streamnet", PGSSLMODE: "require",
  });
  assert.equal(pgEnvironment("postgres://u:p@db/x").PGPORT, "5432");
});

test("a backup is written to a temporary file and cleaned up afterwards", async () => {
  const { spawn, calls } = fakeSpawn();
  const backup = await createBackup({ databaseUrl: "postgres://stream:secret@db:5432/streamnet", spawn });
  assert.equal(calls[0].command, "pg_dump");
  assert.ok(calls[0].args.includes("--format=custom"));
  assert.ok(!calls[0].args.join(" ").includes("secret"));
  assert.equal(calls[0].options.env.PGPASSWORD, "secret");
  assert.equal(calls[0].options.env.DATABASE_URL, undefined);
  assert.equal(calls[0].options.env.JWT_SECRET, undefined);
  assert.equal(backup.size, 10);
  assert.equal(readFileSync(backup.path, "utf8"), "PGDMP-fake");
  await backup.cleanup();
  assert.equal(existsSync(backup.path), false);
});

test("a failing pg_dump is reported with its last message and leaves no file behind", async () => {
  const { spawn, calls } = fakeSpawn({ code: 1, stderr: "pg_dump: error: connection to server failed\npg_dump: error: password authentication failed\n" });
  await assert.rejects(
    createBackup({ databaseUrl: "postgres://u:p@db/x", spawn }),
    /pg_dump ist fehlgeschlagen: pg_dump: error: password authentication failed/,
  );
  const target = calls[0].args[calls[0].args.indexOf("--file") + 1];
  assert.equal(existsSync(target), false);
});

test("a missing pg_dump gets an explanation instead of a stack trace", async () => {
  const { spawn } = fakeSpawn({ error: Object.assign(new Error("spawn pg_dump ENOENT"), { code: "ENOENT" }) });
  await assert.rejects(createBackup({ databaseUrl: "postgres://u:p@db/x", spawn }), /nicht vorhanden/);
});

test("the pg_dump version is read once and a missing tool means no backup", async () => {
  assert.equal(await pgDumpVersion({ spawn: fakeSpawn({ stdout: "pg_dump (PostgreSQL) 16.16\n" }).spawn }), "pg_dump (PostgreSQL) 16.16");
  assert.equal(await pgDumpVersion({ spawn: fakeSpawn({ error: Object.assign(new Error("x"), { code: "ENOENT" }) }).spawn }), null);
  assert.equal(await pgDumpVersion({ spawn: fakeSpawn({ code: 2 }).spawn }), null);
});
