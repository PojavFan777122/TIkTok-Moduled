#!/usr/bin/env node
import { readFile, writeFile } from "node:fs/promises";
import { resolve } from "node:path";
import process from "node:process";
import {
  CatalogError,
  buildCatalog,
  fetchGitHubDescriptor,
  normalizeDescriptor,
  validateRepositoriesConfig
} from "./catalog-lib.mjs";

const root = resolve(new URL("..", import.meta.url).pathname);
const configPath = resolve(root, "site/data/repositories.json");
const outputPath = resolve(root, "site/data/catalog.json");
const checkOnly = process.argv.includes("--check");
const allowErrors = process.argv.includes("--allow-errors");

async function readJson(path) {
  try {
    return JSON.parse(await readFile(path, "utf8"));
  } catch (error) {
    throw new CatalogError(`cannot read ${path}: ${error.message}`);
  }
}

async function mapWithConcurrency(items, limit, callback) {
  const results = new Array(items.length);
  let next = 0;
  async function worker() {
    while (next < items.length) {
      const index = next++;
      results[index] = await callback(items[index], index);
    }
  }
  await Promise.all(Array.from({ length: Math.min(limit, items.length) }, worker));
  return results;
}

async function main() {
  const config = await readJson(configPath);
  const repositories = validateRepositoriesConfig(config);
  const token = process.env.GITHUB_TOKEN || process.env.GH_TOKEN;
  const modules = [];
  const errors = [];

  const results = await mapWithConcurrency(repositories, 6, async (repository) => {
    try {
      const remote = await fetchGitHubDescriptor(repository, { token });
      return {
        module: normalizeDescriptor(remote.descriptor, {
          repository: repository.url,
          updatedAt: remote.updatedAt,
          manifestUrl: remote.manifestUrl
        }),
        repository
      };
    } catch (error) {
      const message = error instanceof Error ? error.message : String(error);
      return { repository, error: message };
    }
  });

  for (const result of results) {
    if (result.error) {
      errors.push(`${result.repository.url}: ${result.error}`);
      console.error(`✗ ${result.repository.url}: ${result.error}`);
    } else {
      modules.push(result.module);
      console.log(`✓ ${result.repository.url}`);
    }
  }

  if (errors.length && !allowErrors) {
    throw new CatalogError(`${errors.length} repository source(s) failed; the previous Pages deployment was left untouched`);
  }

  const catalog = buildCatalog({ name: config.name, modules });
  if (!checkOnly) {
    await writeFile(outputPath, `${JSON.stringify(catalog, null, 2)}\n`, "utf8");
    console.log(`Wrote ${modules.length} module(s) to ${outputPath}`);
  } else {
    console.log(`Catalog configuration is valid (${repositories.length} source(s), ${modules.length} module(s))`);
  }
}

try {
  await main();
} catch (error) {
  console.error(error instanceof Error ? error.message : error);
  process.exitCode = 1;
}
