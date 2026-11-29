(() => {
  "use strict";

  const state = {
    catalog: null,
    modules: [],
    query: "",
    selectedStatuses: new Set(["listed"]),
    selectedTypes: new Set(),
    sort: "name"
  };

  const elements = {
    grid: document.querySelector("#module-grid"),
    empty: document.querySelector("#empty-state"),
    error: document.querySelector("#load-error"),
    emptyTitle: document.querySelector("#empty-title"),
    emptyDescription: document.querySelector("#empty-description"),
    resultsSummary: document.querySelector("#results-summary"),
    catalogCount: document.querySelector("#catalog-count"),
    catalogCountLabel: document.querySelector("#catalog-count-label"),
    search: document.querySelector("#module-search"),
    clearSearch: document.querySelector("#clear-search"),
    sort: document.querySelector("#sort-modules"),
    reset: document.querySelector("#reset-filters"),
    emptyReset: document.querySelector("#empty-reset"),
    statusCount: document.querySelector("#status-count"),
    listedCount: document.querySelector("#listed-count"),
    archivedCount: document.querySelector("#archived-count"),
    catalogUpdated: document.querySelector("#catalog-updated"),
    typeFilters: document.querySelector("#type-filters"),
    filters: document.querySelector(".filters-panel"),
    mobileFilters: document.querySelector("#mobile-filters"),
    menu: document.querySelector(".menu-toggle"),
    nav: document.querySelector("#primary-nav")
  };

  const icon = (name) => {
    const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
    svg.classList.add("icon");
    svg.setAttribute("aria-hidden", "true");
    const use = document.createElementNS("http://www.w3.org/2000/svg", "use");
    use.setAttribute("href", `#icon-${name}`);
    svg.append(use);
    return svg;
  };

  const text = (value, fallback = "") => typeof value === "string" && value.trim() ? value.trim() : fallback;

  function safeUrl(value) {
    try {
      const url = new URL(value);
      return url.protocol === "https:" ? url.toString() : "";
    } catch {
      return "";
    }
  }

  function formatDate(value) {
    if (!value) return "дата не указана";
    const date = new Date(value);
    return Number.isNaN(date.getTime()) ? text(value) : new Intl.DateTimeFormat("ru-RU", { dateStyle: "medium" }).format(date);
  }

  function pluralize(number, one, few, many) {
    const mod10 = number % 10;
    const mod100 = number % 100;
    if (mod10 === 1 && mod100 !== 11) return one;
    if (mod10 >= 2 && mod10 <= 4 && (mod100 < 10 || mod100 >= 20)) return few;
    return many;
  }

  function searchable(module) {
     return [module.name, module.summary, module.description, module.type, module.id, module.author?.name, ...(module.tags || []), ...(module.compatibility?.versions || []), ...(module.compatibility?.android || [])]
      .filter(Boolean).join(" ").toLocaleLowerCase("ru-RU");
  }

  function getVisibleModules() {
    const query = state.query.toLocaleLowerCase("ru-RU").trim();
    const filtered = state.modules.filter((module) => {
      const statusMatches = state.selectedStatuses.has(module.status);
      const typeMatches = !state.selectedTypes.size || state.selectedTypes.has(module.type);
      return statusMatches && typeMatches && (!query || searchable(module).includes(query));
    });
    return filtered.sort((a, b) => {
      if (state.sort === "updated") return String(b.updatedAt || "").localeCompare(String(a.updatedAt || ""));
      return text(a.name).localeCompare(text(b.name), "ru-RU");
    });
  }

  function addText(parent, value, className) {
    const node = document.createElement("span");
    if (className) node.className = className;
    node.textContent = value;
    parent.append(node);
    return node;
  }

  function statusLabel(status) {
    const labels = { "example-not-live": "Пример · не live", listed: "Доступно", archived: "Архив" };
    return labels[status] || "Статус не указан";
  }

  function createModuleCard(module) {
    const article = document.createElement("article");
    article.className = "module-card";
    article.setAttribute("aria-label", text(module.name, "Без названия"));

    const top = document.createElement("div");
    top.className = "module-card-top";
    const moduleIcon = document.createElement("div");
    moduleIcon.className = "module-icon";
    moduleIcon.append(icon(module.status === "example-not-live" ? "code" : "database"));
    top.append(moduleIcon);
    addText(top, statusLabel(module.status), "status-badge");
    article.append(top);

    const heading = document.createElement("h3");
    heading.textContent = text(module.name, "Без названия");
    article.append(heading);
    const summary = document.createElement("p");
    summary.className = "module-summary";
    summary.textContent = text(module.summary, text(module.description, "Описание отсутствует."));
    article.append(summary);

    const details = document.createElement("div");
    details.className = "module-details";
    if (module.author?.name) addText(details, `Автор: ${module.author.name}`);
    if (module.version) addText(details, `Версия ${module.version}`);
    const compatibility = [...(module.compatibility?.android || []), ...(module.compatibility?.versions || [])];
    if (compatibility.length) addText(details, `Совместимость: ${compatibility.slice(0, 2).join(" · ")}`);
    if (module.archiveSha256) {
      const hash = addText(details, `SHA-256: ${module.archiveSha256}`);
      hash.className = "module-hash";
    }
    if (details.childElementCount) article.append(details);

    const tags = document.createElement("div");
    tags.className = "module-tags";
    [module.type, ...(module.tags || [])].filter(Boolean).slice(0, 4).forEach((tag) => addText(tags, tag, "module-tag"));
    article.append(tags);

    const meta = document.createElement("div");
    meta.className = "module-meta";
    addText(meta, text(module.id, "id не указан"), "module-id");
    const updated = document.createElement("strong");
    updated.textContent = `Обновлено · ${formatDate(module.updatedAt)}`;
    meta.append(updated);
    article.append(meta);

    const actions = document.createElement("div");
    actions.className = "module-actions";
    const downloadUrl = safeUrl(module.downloadUrl);
    if (downloadUrl && module.status === "listed") {
      const download = document.createElement("a");
      download.className = "button button-filled card-button";
      download.href = downloadUrl;
      download.target = "_blank";
      download.rel = "noopener noreferrer";
      download.textContent = "Скачать ZIP";
      actions.append(download);
    }
    const repositoryUrl = safeUrl(module.repository);
    if (repositoryUrl) {
      const source = document.createElement("a");
      source.className = "button button-text card-button";
      source.href = repositoryUrl;
      source.target = "_blank";
      source.rel = "noopener noreferrer";
      source.append(icon("external"));
      addText(source, "Исходники");
      actions.append(source);
    }
    const manifestUrl = safeUrl(module.manifestUrl);
    if (manifestUrl) {
      const manifest = document.createElement("a");
      manifest.className = "button button-text card-button";
      manifest.href = manifestUrl;
      manifest.target = "_blank";
      manifest.rel = "noopener noreferrer";
      manifest.append(icon("code"));
      addText(manifest, "Descriptor");
      actions.append(manifest);
    }
    if (actions.childElementCount) article.append(actions);
    return article;
  }

  function renderTypes() {
    elements.typeFilters.replaceChildren();
    const counts = new Map();
    state.modules.forEach((module) => counts.set(module.type || "Без типа", (counts.get(module.type || "Без типа") || 0) + 1));
    [...counts.keys()].sort((a, b) => a.localeCompare(b, "ru-RU")).forEach((type) => {
      const label = document.createElement("label");
      label.className = "filter-option";
      const input = document.createElement("input");
      input.type = "checkbox";
      input.name = "type";
      input.value = type;
      input.checked = state.selectedTypes.has(type);
      input.addEventListener("change", () => {
        if (input.checked) state.selectedTypes.add(type); else state.selectedTypes.delete(type);
        render();
      });
      label.append(input);
      const mark = document.createElement("span");
      mark.className = "checkbox-mark";
      label.append(mark);
      addText(label, type);
      addText(label, String(counts.get(type)), "filter-count").className = "filter-count";
      elements.typeFilters.append(label);
    });
    if (!counts.size) {
      const empty = document.createElement("p");
      empty.className = "filter-muted";
      empty.textContent = "Типы пока не добавлены";
      elements.typeFilters.append(empty);
    }
  }

  function render() {
    if (!state.catalog) return;
    const visible = getVisibleModules();
    elements.grid.replaceChildren(...visible.map(createModuleCard));
    elements.grid.setAttribute("aria-busy", "false");
    elements.empty.hidden = Boolean(visible.length);
    elements.error.hidden = true;
    if (!visible.length) {
      const hasFilters = state.query || state.selectedTypes.size || state.selectedStatuses.size !== 1 || !state.selectedStatuses.has("listed");
      elements.emptyTitle.textContent = hasFilters ? "Ничего не нашли" : "Каталог пока пуст";
      elements.emptyDescription.textContent = hasFilters ? "Попробуйте изменить запрос или снять один из фильтров." : "Когда появятся записи, они будут загружены из data/catalog.json.";
    }
    const total = state.modules.length;
    elements.resultsSummary.textContent = visible.length ? `${visible.length} ${pluralize(visible.length, "запись", "записи", "записей")} из ${total}` : "Нет подходящих записей";
    elements.catalogCount.textContent = total;
    elements.catalogCountLabel.textContent = pluralize(total, "модуль", "модуля", "модулей");
    elements.clearSearch.hidden = !state.query;

    const counts = { listed: 0, "example-not-live": 0, archived: 0 };
    state.modules.forEach((module) => { if (counts[module.status] !== undefined) counts[module.status] += 1; });
    elements.listedCount.textContent = String(counts.listed);
    elements.statusCount.textContent = String(counts["example-not-live"]);
    elements.archivedCount.textContent = String(counts.archived);
  }

  function resetFilters() {
    state.query = "";
    state.selectedStatuses = new Set(["listed"]);
    state.selectedTypes.clear();
    elements.search.value = "";
    document.querySelectorAll('input[name="status"]').forEach((input) => { input.checked = input.value === "listed"; });
    renderTypes();
    render();
  }

  function wireControls() {
    elements.search.addEventListener("input", () => { state.query = elements.search.value; render(); });
    elements.clearSearch.addEventListener("click", () => { elements.search.value = ""; state.query = ""; render(); elements.search.focus(); });
    elements.sort.addEventListener("change", () => { state.sort = elements.sort.value; render(); });
    document.querySelectorAll('input[name="status"]').forEach((input) => input.addEventListener("change", () => {
      if (input.checked) state.selectedStatuses.add(input.value); else state.selectedStatuses.delete(input.value);
      render();
    }));
    elements.reset.addEventListener("click", resetFilters);
    elements.emptyReset.addEventListener("click", resetFilters);
    elements.mobileFilters.addEventListener("click", () => {
      elements.filters.classList.add("is-open");
      document.body.classList.add("no-scroll");
      elements.reset.focus();
    });
    elements.reset.addEventListener("click", () => { if (window.innerWidth <= 720) closeFilters(); });
    function closeFilters() { elements.filters.classList.remove("is-open"); document.body.classList.remove("no-scroll"); }
    window.addEventListener("resize", () => { if (window.innerWidth > 720) closeFilters(); });

    elements.menu.addEventListener("click", () => {
      const open = elements.nav.classList.toggle("is-open");
      elements.menu.setAttribute("aria-expanded", String(open));
      elements.menu.querySelector(".icon").replaceWith(icon(open ? "close" : "menu"));
      elements.menu.querySelector(".sr-only").textContent = open ? "Закрыть навигацию" : "Открыть навигацию";
    });
    elements.nav.addEventListener("click", (event) => { if (event.target.closest("a")) { elements.nav.classList.remove("is-open"); elements.menu.setAttribute("aria-expanded", "false"); } });
  }

  async function loadCatalog() {
    try {
      const response = await fetch("data/catalog.json", { headers: { Accept: "application/json" } });
      if (!response.ok) throw new Error(`catalog ${response.status}`);
      const data = await response.json();
      if (!data || !Array.isArray(data.modules)) throw new Error("invalid catalog shape");
      state.catalog = data;
      state.modules = data.modules.map((module) => ({ ...module, status: module.status || "listed" }));
      elements.catalogUpdated.textContent = data.generatedAt ? `Индекс обновлён ${formatDate(data.generatedAt)}` : "Индекс ещё не публиковался";
      renderTypes();
      render();
    } catch (error) {
      elements.grid.replaceChildren();
      elements.grid.setAttribute("aria-busy", "false");
      elements.empty.hidden = true;
      elements.error.hidden = false;
      elements.resultsSummary.textContent = "Каталог недоступен";
      elements.catalogCount.textContent = "—";
      elements.catalogCountLabel.textContent = "нет данных";
      elements.catalogUpdated.textContent = "Индекс недоступен";
      console.warn("Catalog could not be loaded.", error);
    }
  }

  wireControls();
  loadCatalog();
})();
