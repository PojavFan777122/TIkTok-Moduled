const ID_PATTERN = /^[a-z0-9._]{1,128}$/;
const JAVA_NAME_PATTERN = /^[A-Za-z_$][A-Za-z0-9_$]*(\.[A-Za-z_$][A-Za-z0-9_$]*)+$/;
const PACKAGE_PATTERN = /^[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z_][A-Za-z0-9_]*)+$/;
const SHA256_PATTERN = /^[a-f0-9]{64}$/i;
const MAX_DESCRIPTOR_BYTES = 256 * 1024;
const MAX_MODULES = 500;

export class CatalogError extends Error {
  constructor(message, details = {}) {
    super(message);
    this.name = "CatalogError";
    Object.assign(this, details);
  }
}

export function isPlainObject(value) {
  return value !== null && typeof value === "object" && !Array.isArray(value);
}

function requiredString(value, field, maxLength = 16_384) {
  if (typeof value !== "string" || !value.trim() || value.length > maxLength) {
    throw new CatalogError(`${field} must be a non-empty string of at most ${maxLength} characters`);
  }
  return value.trim();
}

function optionalString(value, field, maxLength = 16_384) {
  if (value === undefined || value === null || value === "") return undefined;
  return requiredString(value, field, maxLength);
}

function httpsUrl(value, field) {
  const string = requiredString(value, field, 2_048);
  let url;
  try {
    url = new URL(string);
  } catch {
    throw new CatalogError(`${field} must be a valid HTTPS URL`);
  }
  if (url.protocol !== "https:") throw new CatalogError(`${field} must use HTTPS`);
  return url.toString();
}

function optionalHttpsUrl(value, field) {
  if (value === undefined || value === null || value === "") return undefined;
  return httpsUrl(value, field);
}

function stringArray(value, field, maxItems, maxLength = 256) {
  if (value === undefined) return [];
  if (!Array.isArray(value) || value.length > maxItems) {
    throw new CatalogError(`${field} must be an array with at most ${maxItems} items`);
  }
  const result = value.map((item) => requiredString(item, `${field} item`, maxLength));
  if (new Set(result).size !== result.length) throw new CatalogError(`${field} must not contain duplicates`);
  return result;
}

function githubUrl(value) {
  const url = httpsUrl(value, "repository");
  const parsed = new URL(url);
  if (parsed.hostname.toLowerCase() !== "github.com") {
    throw new CatalogError("repository must be a github.com URL");
  }
  if (parsed.search || parsed.hash) throw new CatalogError("repository must not contain a query or fragment");
  const parts = parsed.pathname.split("/").filter(Boolean).map((part) => part.replace(/\.git$/, ""));
  if (parts.length !== 2 || parts.some((part) => !/^[A-Za-z0-9_.-]+$/.test(part))) {
    throw new CatalogError("repository must point to a GitHub repository");
  }
  return `https://github.com/${parts[0]}/${parts[1]}`;
}

export function parseGitHubRepository(value) {
  const normalized = githubUrl(value);
  const parts = new URL(normalized).pathname.split("/").filter(Boolean);
  return { url: normalized, owner: parts[0], name: parts[1] };
}

function author(value) {
  if (value === undefined) return undefined;
  if (!isPlainObject(value)) throw new CatalogError("author must be an object");
  const result = { name: requiredString(value.name, "author.name", 256) };
  const url = optionalHttpsUrl(value.url, "author.url");
  if (url) result.url = url;
  return result;
}

function compatibility(value) {
  if (value === undefined) return undefined;
  if (!isPlainObject(value)) throw new CatalogError("compatibility must be an object");
  const result = {};
  if (value.versions !== undefined) result.versions = stringArray(value.versions, "compatibility.versions", 64, 128);
  if (value.android !== undefined) result.android = stringArray(value.android, "compatibility.android", 32, 128);
  return Object.keys(result).length ? result : undefined;
}

/**
 * Validate and normalize an author's public descriptor.
 * The result deliberately contains only fields consumed by the web store.
 */
export function normalizeDescriptor(input, source = {}) {
  if (!isPlainObject(input)) throw new CatalogError("descriptor must be a JSON object");
  if (input.schemaVersion !== 1) throw new CatalogError("unsupported descriptor schemaVersion");

  const id = requiredString(input.id, "id", 128);
  if (!ID_PATTERN.test(id)) throw new CatalogError("id must contain only lowercase letters, digits, dots and underscores");
  const entrypoint = requiredString(input.entrypoint, "entrypoint", 512);
  if (!JAVA_NAME_PATTERN.test(entrypoint)) throw new CatalogError("entrypoint must be a fully-qualified Java class name");
  const targetPackages = stringArray(input.targetPackages, "targetPackages", 128, 256);
  if (!targetPackages.length || targetPackages.some((item) => !PACKAGE_PATTERN.test(item))) {
    throw new CatalogError("targetPackages must contain at least one valid package name");
  }
  if (!Number.isInteger(input.versionCode) || input.versionCode < 0) throw new CatalogError("versionCode must be a non-negative integer");
  if (input.apiVersion !== 1) throw new CatalogError("unsupported apiVersion");

  const repository = githubUrl(source.repository || input.repository);
  if (input.repository && githubUrl(input.repository).toLowerCase() !== repository.toLowerCase()) {
    throw new CatalogError("descriptor repository does not match its configured source");
  }
  const result = {
    schemaVersion: 1,
    id,
    name: requiredString(input.name, "name", 512),
    summary: optionalString(input.summary, "summary", 1_000),
    description: requiredString(input.description, "description"),
    version: requiredString(input.version, "version", 128),
    versionCode: input.versionCode,
    apiVersion: 1,
    entrypoint,
    targetPackages,
    type: optionalString(input.type, "type", 128) || "Модуль",
    tags: stringArray(input.tags, "tags", 16, 64),
    repository,
    manifestUrl: optionalHttpsUrl(input.manifestUrl, "manifestUrl") || optionalHttpsUrl(source.manifestUrl, "manifestUrl") || `${repository}/raw/refs/heads/main/module.json`,
    downloadUrl: httpsUrl(input.downloadUrl, "downloadUrl"),
    archiveSha256: requiredString(input.archiveSha256, "archiveSha256", 64).toLowerCase(),
    author: author(input.author),
    compatibility: compatibility(input.compatibility),
    iconUrl: optionalHttpsUrl(input.iconUrl, "iconUrl"),
    screenshots: stringArray(input.screenshots, "screenshots", 8, 2_048).map((url) => httpsUrl(url, "screenshots item")),
    permissions: stringArray(input.permissions, "permissions", 32, 128),
    updatedAt: optionalString(input.updatedAt, "updatedAt", 64) || source.updatedAt || null,
    status: "listed"
  };
  if (!SHA256_PATTERN.test(result.archiveSha256)) throw new CatalogError("archiveSha256 must be a 64-character SHA-256 hex digest");
  return removeUndefined(result);
}

function removeUndefined(value) {
  if (Array.isArray(value)) return value.map(removeUndefined);
  if (!isPlainObject(value)) return value;
  return Object.fromEntries(Object.entries(value).filter(([, item]) => item !== undefined).map(([key, item]) => [key, removeUndefined(item)]));
}

export function validateRepositoriesConfig(config) {
  if (!isPlainObject(config) || config.schemaVersion !== 1 || !Array.isArray(config.repositories)) {
    throw new CatalogError("repositories.json must contain schemaVersion 1 and a repositories array");
  }
  if (config.repositories.length > MAX_MODULES) throw new CatalogError(`no more than ${MAX_MODULES} repositories are allowed`);
  return config.repositories.map((entry, index) => {
    if (!isPlainObject(entry)) throw new CatalogError(`repository entry ${index + 1} must be an object`);
    const repository = parseGitHubRepository(entry.url);
    const descriptor = entry.descriptor === undefined ? "moduled.json" : requiredString(entry.descriptor, "descriptor", 256);
    if (descriptor.startsWith("/") || descriptor.split("/").some((part) => part === ".." || !part)) {
      throw new CatalogError(`repository entry ${index + 1} has an invalid descriptor path`);
    }
    return { ...repository, descriptor, label: optionalString(entry.label, "label", 256) };
  });
}

export async function fetchJson(url, { token, timeoutMs = 15_000 } = {}) {
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const headers = { Accept: "application/vnd.github+json", "User-Agent": "TikTok-Moduled-catalog" };
    if (token) headers.Authorization = `Bearer ${token}`;
    const response = await fetch(url, { headers, signal: controller.signal });
    if (!response.ok) throw new CatalogError(`GET ${url} returned HTTP ${response.status}`);
    const bytes = await response.arrayBuffer();
    if (bytes.byteLength > MAX_DESCRIPTOR_BYTES) throw new CatalogError(`descriptor is larger than ${MAX_DESCRIPTOR_BYTES} bytes`);
    try {
      return JSON.parse(new TextDecoder("utf-8", { fatal: true }).decode(bytes));
    } catch (error) {
      throw new CatalogError(`invalid JSON at ${url}: ${error.message}`);
    }
  } finally {
    clearTimeout(timeout);
  }
}

export async function fetchGitHubDescriptor(repository, { token } = {}) {
  const apiUrl = `https://api.github.com/repos/${encodeURIComponent(repository.owner)}/${encodeURIComponent(repository.name)}`;
  const metadata = await fetchJson(apiUrl, { token });
  if (!metadata.default_branch) throw new CatalogError(`${repository.url} has no default branch`);
  const path = repository.descriptor.split("/").map(encodeURIComponent).join("/");
  const contentsUrl = `${apiUrl}/contents/${path}?ref=${encodeURIComponent(metadata.default_branch)}`;
  const content = await fetchJson(contentsUrl, { token });
  if (content.type !== "file" || !content.download_url) throw new CatalogError(`${repository.descriptor} is not a regular file`);
  const descriptor = await fetchJson(content.download_url, { token });
  return {
    descriptor,
    updatedAt: metadata.pushed_at || null,
    branch: metadata.default_branch,
    manifestUrl: content.download_url
  };
}

export function buildCatalog({ name, modules, generatedAt = new Date().toISOString() }) {
  if (modules.length > MAX_MODULES) throw new CatalogError(`catalog cannot contain more than ${MAX_MODULES} modules`);
  const ids = new Set();
  for (const module of modules) {
    if (ids.has(module.id)) throw new CatalogError(`duplicate module id: ${module.id}`);
    ids.add(module.id);
  }
  return { schemaVersion: 1, name: name || "TikTok Moduled Modules", generatedAt, modules };
}

export { MAX_DESCRIPTOR_BYTES, MAX_MODULES };
