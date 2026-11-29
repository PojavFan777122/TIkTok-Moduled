import test from "node:test";
import assert from "node:assert/strict";
import { buildCatalog, CatalogError, normalizeDescriptor, parseGitHubRepository, validateRepositoriesConfig } from "./catalog-lib.mjs";

const validDescriptor = {
  schemaVersion: 1,
  id: "org.example.reader",
  name: "Reader",
  description: "A test module.",
  version: "1.0.0",
  versionCode: 1,
  apiVersion: 1,
  entrypoint: "org.example.reader.Main",
  targetPackages: ["com.example.host"],
  downloadUrl: "https://github.com/example/reader/releases/download/v1.0.0/reader.zip",
  archiveSha256: "a".repeat(64)
};

test("normalizes a valid author descriptor", () => {
  const module = normalizeDescriptor(validDescriptor, { repository: "https://github.com/example/reader" });
  assert.equal(module.id, "org.example.reader");
  assert.equal(module.repository, "https://github.com/example/reader");
  assert.equal(module.status, "listed");
});

test("rejects unsafe download URLs and hashes", () => {
  assert.throws(() => normalizeDescriptor({ ...validDescriptor, downloadUrl: "http://example.com/module.zip" }, { repository: "https://github.com/example/reader" }), CatalogError);
  assert.throws(() => normalizeDescriptor({ ...validDescriptor, archiveSha256: "not-a-hash" }, { repository: "https://github.com/example/reader" }), CatalogError);
});

test("does not allow a descriptor to change its configured source", () => {
  assert.throws(() => normalizeDescriptor({ ...validDescriptor, repository: "https://github.com/another/reader" }, { repository: "https://github.com/example/reader" }), /does not match/);
});

test("parses only a GitHub repository URL", () => {
  assert.deepEqual(parseGitHubRepository("https://github.com/Example/reader.git"), {
    url: "https://github.com/Example/reader",
    owner: "Example",
    name: "reader"
  });
  assert.throws(() => parseGitHubRepository("https://github.com/Example/reader/tree/main"), CatalogError);
});

test("rejects duplicate source module IDs", () => {
  const module = normalizeDescriptor(validDescriptor, { repository: "https://github.com/example/reader" });
  assert.throws(() => buildCatalog({ modules: [module, module] }), /duplicate module id/);
});

test("validates the repository list", () => {
  assert.deepEqual(validateRepositoriesConfig({ schemaVersion: 1, repositories: [{ url: "https://github.com/example/reader" }] }), [
    { url: "https://github.com/example/reader", owner: "example", name: "reader", descriptor: "moduled.json", label: undefined }
  ]);
});
