const assert = require("node:assert/strict");
const test = require("node:test");
const { pathToFileURL } = require("node:url");
const path = require("node:path");

const moduleUrl = pathToFileURL(path.resolve(__dirname, "../lib/xtreamVod.ts")).href;

test("movie titles match across accents, umlaut spellings, articles, '&' and a trailing year", async () => {
  const { movieTitlesMatch } = await import(moduleUrl);

  assert.equal(movieTitlesMatch("Müller & Söhne (2019) [DE]", "Mueller and Soehne"), true);
  assert.equal(movieTitlesMatch("The Batman 2022", "Batman"), true);
  assert.equal(movieTitlesMatch("Amélie", "Amelie"), true);
  assert.equal(movieTitlesMatch("Die Hard - 1988 - 1080p", "Die Hard"), true);
  assert.equal(movieTitlesMatch("2012", "2012"), true);
});

test("movie titles keep sequels and different films apart, but accept a left-out inner sequel number", async () => {
  const { movieTitlesMatch } = await import(moduleUrl);

  assert.equal(movieTitlesMatch("The Equalizer 2", "The Equalizer"), false);
  assert.equal(movieTitlesMatch("Rocky 2 Rematch", "Rocky 3 Rematch"), false);
  assert.equal(movieTitlesMatch("Pacific Rim 2: Uprising", "Pacific Rim: Uprising"), true);
  assert.equal(movieTitlesMatch("Alien", "Aliens"), false);
});

test("a series with a subtitle matches only when the years agree", async () => {
  const { seriesTitlesMatch } = await import(moduleUrl);

  assert.equal(seriesTitlesMatch("Supernatural: Zur Hölle mit dem Bösen (2005)", "Supernatural", 2005, 2005), true);
  assert.equal(seriesTitlesMatch("Supernatural", "Supernatural: Zur Hölle mit dem Bösen", 2005, 2005), true);
  assert.equal(seriesTitlesMatch("Star Trek: Picard", "Star Trek", 2020, 1966), false);
  assert.equal(seriesTitlesMatch("Star Trek: Picard", "Star Trek", null, 1966), false);
  assert.equal(seriesTitlesMatch("Tracker", "Tracker", null, null), true);
});
