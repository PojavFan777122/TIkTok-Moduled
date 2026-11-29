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

  const $ = (s) => document.querySelector(s);
  const $$ = (s) => [...document.querySelectorAll(s)];
  const elements = {
    grid: $("#module-grid"),
    empty: $("#empty-state"),
    error: $("#load-error"),
    emptyTitle: $("#empty-title"),
    emptyDescription: $("#empty-description"),
    resultsSummary: $("#results-summary"),
    catalogCount: $("#catalog-count"),
    catalogCountLabel: $("#catalog-count-label"),
    statModules: $("#stat-modules"),
    search: $("#module-search"),
    clearSearch: $("#clear-search"),
    sort: $("#sort-modules"),
    reset: $("#reset-filters"),
    emptyReset: $("#empty-reset"),
    statusCount: $("#status-count"),
    listedCount: $("#listed-count"),
    archivedCount: $("#archived-count"),
    catalogUpdated: $("#catalog-updated"),
    typeFilters: $("#type-filters"),
    filters: $("#filters-panel"),
    mobileFilters: $("#mobile-filters"),
    navToggle: $("#nav-toggle"),
    nav: $("#main-nav"),
    themeToggle: $("#theme-toggle"),
    topbar: $("#topbar")
  };

  const icon = (name, cls = "icon") => {
    const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
    svg.setAttribute("class", cls);
    svg.setAttribute("aria-hidden", "true");
    const use = document.createElementNS("http://www.w3.org/2000/svg", "use");
    use.setAttribute("href", `#i-${name}`);
    svg.append(use);
    return svg;
  };

  const text = (v, fallback = "") => typeof v === "string" && v.trim() ? v.trim() : fallback;

  function safeUrl(value) {
    try { const u = new URL(value); return u.protocol === "https:" ? u.toString() : ""; } catch { return ""; }
  }
  function formatDate(value) {
    if (!value) return "дата не указана";
    const d = new Date(value);
    return Number.isNaN(d.getTime()) ? text(value) : new Intl.DateTimeFormat("ru-RU", { dateStyle: "medium" }).format(d);
  }
  function pluralize(n, one, few, many) {
    const m10 = n % 10, m100 = n % 100;
    if (m10 === 1 && m100 !== 11) return one;
    if (m10 >= 2 && m10 <= 4 && (m100 < 10 || m100 >= 20)) return few;
    return many;
  }
  function searchable(m) {
    return [m.name, m.summary, m.description, m.type, m.id, m.author?.name, ...(m.tags || []), ...(m.compatibility?.versions || []), ...(m.compatibility?.android || [])]
      .filter(Boolean).join(" ").toLocaleLowerCase("ru-RU");
  }

  // Theme
  function applyTheme(theme, persist = true) {
    const t = theme === "dark" ? "dark" : "light";
    document.documentElement.dataset.theme = t;
    const meta = document.querySelector('meta[name="theme-color"]');
    if (meta) meta.content = t === "dark" ? "#1d1b20" : "#fef7ff";
    if (elements.themeToggle) {
      elements.themeToggle.setAttribute("aria-label", t === "dark" ? "Переключить на светлую тему" : "Переключить на тёмную тему");
    }
    if (persist) try { localStorage.setItem("tm-theme", t); } catch {}
  }
  function initTheme() {
    let t = "light";
    try { t = localStorage.getItem("tm-theme") || (matchMedia("(prefers-color-scheme:dark)").matches ? "dark" : "light"); } catch {}
    applyTheme(t, false);

  }

  // Nav / scroll
  function initNav() {
    const closeNav = () => {
      elements.nav?.classList.remove("open");
      elements.navToggle?.setAttribute("aria-expanded", "false");
      elements.navToggle?.querySelector("use")?.setAttribute("href", "#i-menu");
      document.body.classList.remove("nav-open");
    };
    elements.navToggle?.addEventListener("click", () => {
      const open = !elements.nav.classList.contains("open");
      elements.nav.classList.toggle("open", open);
      elements.navToggle.setAttribute("aria-expanded", String(open));
      elements.navToggle.querySelector("use")?.setAttribute("href", open ? "#i-close" : "#i-menu");
      document.body.classList.toggle("nav-open", open);
    });
    elements.nav?.addEventListener("click", (e) => { if (e.target.closest("a")) closeNav(); });
    document.addEventListener("click", (e) => {
      if (elements.nav?.classList.contains("open") && !e.target.closest(".main-nav") && !e.target.closest(".nav-toggle")) closeNav();
    });

    const onScroll = () => elements.topbar?.classList.toggle("scrolled", window.scrollY > 8);
    window.addEventListener("scroll", onScroll, { passive: true });
    onScroll();

    const sections = ["hero", "catalog", "process", "safety"].map((id) => document.getElementById(id)).filter(Boolean);
    const navLinks = $$(".nav-link[data-nav]");
    if ("IntersectionObserver" in window && sections.length) {
      const obs = new IntersectionObserver((entries) => {
        const visible = entries.filter((e) => e.isIntersecting).sort((a, b) => b.intersectionRatio - a.intersectionRatio)[0];
        if (!visible) return;
        navLinks.forEach((l) => l.classList.toggle("active", l.dataset.nav === visible.target.id));
      }, { rootMargin: "-20% 0px -70% 0px", threshold: [0, 0.2, 0.5] });
      sections.forEach((s) => obs.observe(s));
    }
  }

  // Reveal animations
  function initReveal() {
    const items = $$(".reveal");
    if (!("IntersectionObserver" in window) || matchMedia("(prefers-reduced-motion:reduce)").matches) {
      items.forEach((el) => el.classList.add("visible"));
      return;
    }
    const obs = new IntersectionObserver((entries) => {
      entries.forEach((e) => { if (e.isIntersecting) { e.target.classList.add("visible"); obs.unobserve(e.target); } });
    }, { threshold: 0.12, rootMargin: "0px 0px -40px 0px" });
    items.forEach((el, i) => { el.style.transitionDelay = `${Math.min(i % 4, 3) * 60}ms`; obs.observe(el); });
  }

  // Catalog
  function getVisibleModules() {
    const q = state.query.toLocaleLowerCase("ru-RU").trim();
    const filtered = state.modules.filter((m) => {
      const statusOk = state.selectedStatuses.has(m.status);
      const typeOk = !state.selectedTypes.size || state.selectedTypes.has(m.type || "Без типа");
      return statusOk && typeOk && (!q || searchable(m).includes(q));
    });
    return filtered.sort((a, b) => {
      if (state.sort === "updated") return String(b.updatedAt || "").localeCompare(String(a.updatedAt || ""));
      return text(a.name).localeCompare(text(b.name), "ru-RU");
    });
  }

  function statusLabel(s) {
    return { listed: "Доступно", "example-not-live": "Пример · не live", archived: "Архив" }[s] || "Статус не указан";
  }

  function makeTag(textVal, cls = "module-tag") {
    const s = document.createElement("span");
    s.className = cls;
    s.textContent = textVal;
    return s;
  }

  function createCard(module, index) {
    const article = document.createElement("article");
    article.className = "module-card reveal";
    article.style.transitionDelay = `${Math.min(index, 8) * 50}ms`;

    const top = document.createElement("div");
    top.className = "module-card-top";
    const mIcon = document.createElement("div");
    mIcon.className = "module-icon";
    mIcon.append(icon(module.status === "example-not-live" ? "code" : "package"));
    top.append(mIcon);
    const badge = makeTag(statusLabel(module.status), `status-badge ${module.status}`);
    top.append(badge);
    article.append(top);

    const h3 = document.createElement("h3");
    h3.textContent = text(module.name, "Без названия");
    article.append(h3);

    const summary = document.createElement("p");
    summary.className = "module-summary";
    summary.textContent = text(module.summary, text(module.description, "Описание отсутствует."));
    article.append(summary);

    const details = document.createElement("ul");
    details.className = "module-details";
    if (module.author?.name) {
      const li = document.createElement("li"); li.textContent = `Автор: ${module.author.name}`; details.append(li);
    }
    if (module.version) {
      const li = document.createElement("li"); li.append(icon("tag"), document.createTextNode(` v${module.version}`)); details.append(li);
    }
    const compat = [...(module.compatibility?.android || []), ...(module.compatibility?.versions || [])];
    if (compat.length) {
      const li = document.createElement("li"); li.textContent = `Совместимость: ${compat.slice(0, 2).join(" · ")}`; details.append(li);
    }
    if (details.children.length) article.append(details);

    if (module.archiveSha256) {
      const hash = document.createElement("div");
      hash.className = "module-details module-hash";
      const li = document.createElement("li");
      const code = document.createElement("code");
      code.textContent = `SHA-256: ${module.archiveSha256.slice(0, 16)}…`;
      code.title = module.archiveSha256;
      li.append(code);
      hash.append(li);
      article.append(hash);
    }

    const tags = document.createElement("div");
    tags.className = "module-tags";
    [module.type, ...(module.tags || [])].filter(Boolean).slice(0, 4).forEach((t) => tags.append(makeTag(t)));
    if (tags.children.length) article.append(tags);

    const meta = document.createElement("div");
    meta.className = "module-meta";
    const id = document.createElement("span");
    id.className = "module-id";
    id.textContent = text(module.id, "id не указан");
    id.title = text(module.id, "");
    const updated = document.createElement("strong");
    updated.textContent = formatDate(module.updatedAt);
    meta.append(id, updated);
    article.append(meta);

    const actions = document.createElement("div");
    actions.className = "module-actions";
    const dl = safeUrl(module.downloadUrl);
    if (dl && module.status === "listed") {
      const a = document.createElement("a");
      a.className = "btn btn-filled btn-sm";
      a.href = dl; a.target = "_blank"; a.rel = "noopener noreferrer";
      a.append(icon("download"), document.createTextNode(" Скачать"));
      actions.append(a);
    }
    const repo = safeUrl(module.repository);
    if (repo) {
      const a = document.createElement("a");
      a.className = "btn btn-outlined btn-sm";
      a.href = repo; a.target = "_blank"; a.rel = "noopener noreferrer";
      a.append(icon("external"), document.createTextNode(" Исходники"));
      actions.append(a);
    }
    const manifest = safeUrl(module.manifestUrl);
    if (manifest) {
      const a = document.createElement("a");
      a.className = "btn btn-text btn-sm";
      a.href = manifest; a.target = "_blank"; a.rel = "noopener noreferrer";
      a.append(icon("code"), document.createTextNode(" Descriptor"));
      actions.append(a);
    }
    if (actions.children.length) article.append(actions);

    return article;
  }

  async function loadCatalog() {
    try {
      const resp = await fetch("data/catalog.json", { headers: { Accept: "application/json" } });
      if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
      const data = await resp.json();
      if (!data || !data.modules) throw new Error("invalid");
      state.catalog = data;
      state.modules = data.modules.map((m) => ({ ...m, status: m.status || "listed" }));
      elements.catalogCount.textContent = state.modules.length;
      if (elements.statModules) elements.statModules.textContent = state.modules.length;
      elements.catalogCountLabel.textContent = pluralize(state.modules.length, "модуль", "модуля", "модулей");
      elements.catalogUpdated.textContent = data.generatedAt ? `Индекс обновлён ${formatDate(data.generatedAt)}` : "Индекс ещё не публиковался";
      renderTypes();
      render();
    } catch (e) {
      elements.grid.replaceChildren();
      elements.empty.hidden = true;
      elements.error.hidden = false;
      elements.resultsSummary.textContent = "Каталог недоступен";
      elements.catalogCount.textContent = "—";
      elements.catalogCountLabel.textContent = "нет данных";
      elements.catalogUpdated.textContent = "Индекс недоступен";
      console.warn("Catalog load error:", e);
    }
  }

  function renderTypes() {
    if (!state.catalog) return;
    const counts = {};
    state.modules.forEach((m) => { counts[m.type || "Без типа"] = (counts[m.type || "Без типа"] || 0) + 1; });
    $$("#type-filters p.filter-muted").forEach((el) => el.remove());
    if (Object.keys(counts).length) {
      Object.entries(counts).sort(([a],[b]) => a.localeCompare(b)).forEach(([type, cnt]) => {
        const label = document.createElement("label");
        label.className = "filter-option";
        const input = document.createElement("input"); input.type = "checkbox"; input.name = "type"; input.value = type; input.checked = state.selectedTypes.has(type);
        input.addEventListener("change", () => { if (input.checked) state.selectedTypes.add(type); else state.selectedTypes.delete(type); render(); });
        label.append(input);
        const mark = document.createElement("span"); mark.className = "checkmark"; label.append(mark);
        label.append(document.createTextNode(type));
        label.append(document.createElement("span")).className = "filter-count";
        label.lastChild.textContent = cnt;
        $$("#type-filters")[0].appendChild(label);
      });
    } else {
      const p = document.createElement("p"); p.className = "filter-muted"; p.textContent = "Типы пока не добавлены"; $$("#type-filters")[0].appendChild(p);
    }
  }

  function render() {
    if (!state.catalog) return;
    const visible = getVisibleModules();
    elements.grid.replaceChildren(...visible.map((m, i) => createCard(m, i)));
    elements.grid.setAttribute("aria-busy", "false");
    elements.empty.hidden = Boolean(visible.length === 0);
    elements.error.hidden = true;
    if (visible.length === 0) {
      const hasFilters = state.query || state.selectedTypes.size || state.selectedStatuses.size !== 1 || !state.selectedStatuses.has("listed");
      elements.emptyTitle.textContent = hasFilters ? "Ничего не нашли" : "Каталог пока пуст";
      elements.emptyDescription.textContent = hasFilters ? "Попробуйте изменить запрос или снять один из фильтров." : "Когда появятся записи, они будут загружены из data/catalog.json.";
    }
    const total = state.modules.length;
    elements.resultsSummary.textContent = visible.length ? `${visible.length} ${pluralize(visible.length, "запись", "записи", "записей")} из ${total}` : "Нет подходящих записей";
    elements.catalogCount.textContent = total;
    elements.catalogCountLabel.textContent = pluralize(total, "модуль", "модуля", "модулей");
    elements.clearSearch.hidden = !state.query;
    $$("input[name='status']").forEach((inp) => { if (inp.checked) state.selectedStatuses.add(inp.value); else state.selectedStatuses.delete(inp.value); });
    updateCounts();
  }

  function updateCounts() {
    const counts = { listed:0, "example-not-live":0, archived:0 };
    state.modules.forEach((m) => { if (counts[m.status] !== undefined) counts[m.status] += 1; });
    elements.listedCount.textContent = String(counts.listed);
    elements.statusCount.textContent = String(counts["example-not-live"]);
    elements.archivedCount.textContent = String(counts.archived);
  }

  function resetFilters() {
    state.query = ""; elements.search.value = "";
    state.selectedStatuses = new Set(["listed"]);
    state.selectedTypes.clear();
    $$("input[name='status']").forEach((inp) => { if (inp.value === "listed") inp.checked = true; });
    renderTypes();
    render();
  }

  // Controls
  function wireControls() {
    elements.search.addEventListener("input", () => { state.query = elements.search.value; render(); });
    elements.clearSearch.addEventListener("click", () => { elements.search.value = ""; state.query = ""; render(); elements.search.focus(); });
    elements.sort.addEventListener("change", () => { state.sort = elements.sort.value; render(); });
    elements.reset.addEventListener("click", resetFilters);
    elements.emptyReset.addEventListener("click", resetFilters);
    elements.mobileFilters.addEventListener("click", () => { elements.filters.classList.add("open"); document.body.classList.add("nav-open"); document.getElementById("filters-overlay")?.classList.add("open"); });
    $$("input[name='status']").forEach((inp) => inp.addEventListener("change", () => { if (inp.checked) state.selectedStatuses.add(inp.value); else state.selectedStatuses.delete(inp.value); render(); }));

    // Theme + nav already done above

    // Scroll spy
    const closeFilters = () => { if (window.innerWidth <= 720) elements.filters.classList.remove("open"); document.body.classList.remove("nav-open"); document.getElementById("filters-overlay")?.classList.remove("open"); };
    window.addEventListener("resize", closeFilters);
    document.getElementById("filters-overlay")?.addEventListener("click", closeFilters);
    document.getElementById("filters-close")?.addEventListener("click", closeFilters);

    elements.themeToggle?.addEventListener("click", () => {
      applyTheme(document.documentElement.dataset.theme === "dark" ? "light" : "dark");
    });
  }

  // Initialize
  initTheme();
  initNav();
  initReveal();
  wireControls();
  loadCatalog();
})();
