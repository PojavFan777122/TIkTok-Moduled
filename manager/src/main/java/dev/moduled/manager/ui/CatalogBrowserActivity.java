package dev.moduled.manager.ui;

/*
 * Полная реализация экрана каталога (репозитории, кэш, установка из источника).
 * Оставлена в коде, но временно НЕ подключена к навигации: вместо неё
 * показывается заглушка CatalogActivity «Скоро» (см. ТЗ §13 и запрос
 * пользователя — каталог не должен мешать проверке остального приложения).
 * Чтобы вернуть экран, достаточно указать на этот класс в BaseScreenActivity
 * и MainActivity и добавить его в AndroidManifest.
 */

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import dev.moduled.core.CatalogIndex;
import dev.moduled.core.RemoteDescriptor;
import dev.moduled.core.Result;
import dev.moduled.manager.AppExecutors;
import dev.moduled.manager.R;
import dev.moduled.manager.repo.CatalogClient;
import dev.moduled.manager.repo.UrlFetcher;
import dev.moduled.manager.storage.InstallOutcome;
import dev.moduled.manager.storage.InstallRequest;
import dev.moduled.manager.storage.ModuleRecord;
import dev.moduled.manager.storage.ModuleStore;
import dev.moduled.manager.storage.RepositoryStore;
import dev.moduled.manager.repo.OfficialRepository;
import dev.moduled.manager.storage.SettingsStore;
import dev.moduled.ui.Dialogs;
import dev.moduled.ui.Formatters;
import dev.moduled.ui.Md3;
import dev.moduled.ui.Motion;
import dev.moduled.ui.Widgets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Каталог и репозитории (ТЗ §13, §21.2 экран 6).
 *
 * <p>Экран спроектирован так, чтобы не падать и оставаться плавным:</p>
 * <ul>
 *   <li>локальный кеш читается в фоне; сеть — только по явному запросу (§13.2);</li>
 *   <li>результаты живут в RecyclerView: анимация появления карточек и плавная
 *       прокрутка при любом размере каталога;</li>
 *   <li>ошибка источника — это состояние экрана, а не сбой: показывается
 *       последний валидный кеш и текст ошибки (§13.1);</li>
 *   <li>дубль ID между источниками требует явного выбора пользователя;</li>
 *   <li>установка: descriptor → SHA-256 архива → проверка пакета → установка
 *       выключенным модулем (§11.8, §13.2).</li>
 * </ul>
 */
public final class CatalogBrowserActivity extends BaseScreenActivity {

    /** Адрес каталога первой поставки (ADR-0005). */
    public static final String DEFAULT_CATALOG_URL =
            OfficialRepository.CATALOG_URL;

    private static final String KEY_QUERY = "catalogQuery";
    private static final long SEARCH_DEBOUNCE_MS = 160L;

    /** Запись каталога вместе с источником: нужна для выбора при дублях ID. */
    private static final class SourceEntry {
        final RepositoryStore.Source source;
        final CatalogIndex.Entry entry;

        SourceEntry(RepositoryStore.Source source, CatalogIndex.Entry entry) {
            this.source = source;
            this.entry = entry;
        }
    }

    /** Строка каталога: модуль и все источники, в которых он найден. */
    private static final class CatalogItem {
        final String id;
        final String name;
        final String description;
        final List<SourceEntry> sources;
        boolean installed;

        CatalogItem(String id, String name, String description, List<SourceEntry> sources) {
            this.id = id;
            this.name = name;
            this.description = description;
            this.sources = sources;
        }
    }

    private EditText searchField;
    private ImageView clearIcon;
    private TextView countLabel;
    private TextView sourcesSummary;
    private TextView progressLabel;
    private LinearProgressIndicator progress;
    private LinearLayout progressContainer;
    private MaterialButton refreshButton;
    private RecyclerView list;
    private CatalogAdapter adapter;

    private final Map<String, List<SourceEntry>> merged = new LinkedHashMap<>();
    private final LinkedHashSet<String> notes = new LinkedHashSet<>();
    private final Set<String> installedIds = new HashSet<>();
    private final List<CatalogItem> items = new ArrayList<>();

    private final Handler searchHandler = new Handler(Looper.getMainLooper());
    private final Runnable searchTask = this::render;

    private volatile AtomicBoolean currentToken = new AtomicBoolean();
    private volatile boolean destroyed;
    private boolean busy;
    private String query = "";
    private int sourceCount;

    @Override
    protected boolean showsUpNavigation() {
        return false;
    }

    @Override
    protected int bottomNavigationSelection() {
        return R.id.navigation_catalog;
    }

    @Override
    protected void onCreateScreen(Bundle savedInstanceState) {
        toolbar.setTitle(R.string.screen_catalog);
        if (savedInstanceState != null) {
            query = savedInstanceState.getString(KEY_QUERY, "");
        }

        LinearLayout root = Widgets.column(this);
        root.setPadding(dp(16), dp(4), dp(16), 0);
        content.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        root.addView(searchCard(), Widgets.matchWidth(this, 10));
        root.addView(actionRow(), Widgets.matchWidth(this, 10));
        root.addView(buildProgress(), Widgets.matchWidth(this, 6));
        root.addView(buildSummary(), Widgets.matchWidth(this, 4));

        list = new RecyclerView(this);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setItemAnimator(new DefaultItemAnimator());
        list.setClipToPadding(false);
        list.setPadding(0, dp(6), 0, dp(112));
        list.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        list.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        adapter = new CatalogAdapter();
        list.setAdapter(adapter);
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                View child = recyclerView.getChildAt(0);
                int offset = child == null ? 0 : Math.max(0, -child.getTop());
                onContentScrolled(offset);
            }
        });
        root.addView(list);

        loadLocalState(true);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(KEY_QUERY, query);
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        cancelCurrent();
        searchHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    // --- Поиск и действия ---------------------------------------------------

    private View searchCard() {
        MaterialCardView card = Widgets.filledCard(this);
        card.setRadius(dp(28));

        LinearLayout row = Widgets.row(this);
        row.setPadding(dp(14), dp(2), dp(4), dp(2));

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_search);
        Md3.tint(icon, themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(20), dp(20));
        iconParams.rightMargin = dp(10);
        row.addView(icon, iconParams);

        searchField = new EditText(this);
        searchField.setHint(R.string.catalog_search_hint);
        searchField.setText(query);
        searchField.setSingleLine(true);
        searchField.setBackground(null);
        searchField.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchField.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        searchField.setTextSize(16f);
        searchField.setHintTextColor(themeColor(
                com.google.android.material.R.attr.colorOnSurfaceVariant));
        searchField.setTextColor(themeColor(
                com.google.android.material.R.attr.colorOnSurface));
        searchField.setPadding(0, dp(12), 0, dp(12));
        searchField.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                query = s.toString();
                // Список не перестраивается на каждый символ: короткая пауза
                // сохраняет плавность ввода и прокрутки.
                searchHandler.removeCallbacks(searchTask);
                searchHandler.postDelayed(searchTask, SEARCH_DEBOUNCE_MS);
                if (clearIcon != null) {
                    clearIcon.setVisibility(query.isEmpty()
                            ? View.INVISIBLE : View.VISIBLE);
                }
            }
        });
        row.addView(searchField, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        clearIcon = new ImageView(this);
        clearIcon.setImageResource(R.drawable.ic_close);
        Md3.tint(clearIcon, themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant));
        clearIcon.setPadding(dp(10), dp(10), dp(10), dp(10));
        clearIcon.setContentDescription(getString(R.string.catalog_search_clear));
        clearIcon.setVisibility(query.isEmpty() ? View.INVISIBLE : View.VISIBLE);
        clearIcon.setOnClickListener(v -> {
            searchField.setText("");
            Motion.pulse(v);
        });
        row.addView(clearIcon, new LinearLayout.LayoutParams(dp(44), dp(44)));

        card.addView(row);
        return card;
    }

    private View actionRow() {
        LinearLayout row = Widgets.row(this);
        refreshButton = Widgets.tonalButton(this, getString(R.string.catalog_refresh),
                v -> refreshSources());
        refreshButton.setIconResource(R.drawable.ic_refresh);
        refreshButton.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        row.addView(refreshButton, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        MaterialButton sources = Widgets.outlinedButton(this,
                getString(R.string.catalog_sources), v -> showSourcesDialog());
        LinearLayout.LayoutParams sourceParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sourceParams.leftMargin = dp(8);
        row.addView(sources, sourceParams);
        return row;
    }

    private View buildProgress() {
        progressContainer = Widgets.column(this);
        progressContainer.setVisibility(View.GONE);

        progressLabel = Widgets.body(this, getString(R.string.catalog_refreshing));
        progressLabel.setTextSize(12f);

        LinearLayout row = Widgets.row(this);
        row.addView(progressLabel, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        MaterialButton cancel = Widgets.textButton(this,
                getString(R.string.catalog_cancel), v -> {
                    cancelCurrent();
                    snack(getString(R.string.catalog_cancelled));
                });
        row.addView(cancel);

        progress = Widgets.progress(this);
        progress.setIndeterminate(true);
        progressContainer.addView(row, Widgets.matchWidth(this, 0));
        progressContainer.addView(progress, Widgets.matchWidth(this, 6));
        return progressContainer;
    }

    private View buildSummary() {
        LinearLayout box = Widgets.column(this);
        countLabel = Widgets.subtitle(this, "");
        box.addView(countLabel);
        sourcesSummary = Widgets.body(this, "");
        sourcesSummary.setTextSize(12f);
        LinearLayout.LayoutParams params = Widgets.matchWidth(this, 0);
        params.topMargin = dp(2);
        box.addView(sourcesSummary, params);
        return box;
    }

    // --- Локальное состояние ------------------------------------------------

    private void loadLocalState(final boolean firstLoad) {
        AppExecutors.get().background(() -> {
            Map<String, List<SourceEntry>> result = new LinkedHashMap<>();
            List<String> notesLocal = new ArrayList<>();
            Set<String> installed = new HashSet<>();
            int total = 0;
            try {
                RepositoryStore store = new RepositoryStore(app().repositoryRoot());
                seedDefaultSourceIfNeeded(store);
                List<RepositoryStore.Source> sources = store.sources();
                total = sources.size();
                long now = System.currentTimeMillis();
                for (RepositoryStore.Source source : sources) {
                    String label = source.name != null && !source.name.isEmpty()
                            ? source.name : source.url;
                    Result<RepositoryStore.CachedCatalog> cached =
                            store.cachedCatalog(source.url);
                    if (cached.isOk()) {
                        for (CatalogIndex.Entry entry : cached.value().index.modules) {
                            result.computeIfAbsent(entry.id, key -> new ArrayList<>())
                                    .add(new SourceEntry(source, entry));
                        }
                        notesLocal.add(getString(R.string.catalog_source_cache, label,
                                Formatters.humanAge(Math.max(0, now - cached.value().updatedMs))));
                    } else {
                        notesLocal.add(getString(R.string.catalog_source_never, label));
                    }
                    if (source.lastError != null && !source.lastError.isEmpty()) {
                        notesLocal.add(getString(R.string.catalog_error_keep_cache,
                                source.lastError));
                    }
                }
                Result<List<ModuleRecord>> modules =
                        new ModuleStore(app().modulesRoot()).list();
                if (modules.isOk()) {
                    for (ModuleRecord record : modules.value()) {
                        installed.add(record.id());
                    }
                }
            } catch (RuntimeException e) {
                final String reason = e.toString();
                AppExecutors.get().main(() -> {
                    if (!isAlive()) {
                        return;
                    }
                    notes.clear();
                    notes.add(getString(R.string.catalog_local_error) + ": " + reason);
                    merged.clear();
                    installedIds.clear();
                    render();
                });
                return;
            }
            final Map<String, List<SourceEntry>> loaded = result;
            final List<String> loadedNotes = notesLocal;
            final Set<String> loadedInstalled = installed;
            final int loadedTotal = total;
            AppExecutors.get().main(() -> {
                if (!isAlive()) {
                    return;
                }
                merged.clear();
                merged.putAll(loaded);
                notes.clear();
                notes.addAll(loadedNotes);
                installedIds.clear();
                installedIds.addAll(loadedInstalled);
                sourceCount = loadedTotal;
                render();
                // Каскад появления задаётся в onBindViewHolder по позиции элемента:
                // анимировать дочерние view RecyclerView целиком нельзя —
                // контейнер переиспользует их на каждом layout-проходе, и такая
                // анимация приводила к падению при обновлении списка.

            });
        });
    }

    /** Первый запуск: официальный источник добавляется один раз (ADR-0005). */
    private void seedDefaultSourceIfNeeded(RepositoryStore store) {
        try {
            store.initializeOfficialSource(app().settings());
        } catch (RuntimeException ignored) {
            // Отсутствие начального источника не блокирует остальные функции.
        }
    }

    // --- Обновление по запросу (§13.2) --------------------------------------

    private void refreshSources() {
        if (busy) {
            snack(getString(R.string.catalog_busy));
            return;
        }
        final AtomicBoolean token = beginOperation();
        setBusy(true, getString(R.string.catalog_refreshing));
        AppExecutors.get().background(() -> {
            int ok = 0;
            String firstProblem = null;
            try {
                RepositoryStore store = new RepositoryStore(app().repositoryRoot());
                CatalogClient client = new CatalogClient(new UrlFetcher());
                for (RepositoryStore.Source source : store.sources()) {
                    if (!source.enabled || token.get()) {
                        continue;
                    }
                    Result<CatalogIndex> fetched = client.fetchCatalog(source.url, token);
                    if (token.get()) {
                        break;
                    }
                    if (fetched.isOk()) {
                        store.cacheCatalog(source.url, dev.moduled.core.JsonWriter
                                .writeValue(catalogToMap(fetched.value()))
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        ok++;
                    } else {
                        // Ошибка источника не уничтожает кеш (§13.1).
                        store.recordError(source.url, fetched.errorCode() + ": "
                                + fetched.errorMessage());
                        if (firstProblem == null) {
                            firstProblem = fetched.errorCode();
                        }
                    }
                }
            } catch (RuntimeException e) {
                if (firstProblem == null) {
                    firstProblem = e.toString();
                }
            }
            final int success = ok;
            final boolean cancelled = token.get();
            final String problem = firstProblem;
            AppExecutors.get().main(() -> {
                if (!isAlive()) {
                    return;
                }
                setBusy(false, null);
                if (cancelled) {
                    snack(getString(R.string.catalog_cancelled));
                } else if (success == 0 && problem != null) {
                    snack(getString(R.string.catalog_refresh_failed));
                } else {
                    snack(getString(R.string.catalog_refresh_done, success));
                }
                loadLocalState(false);
            });
        });
    }

    private Map<String, Object> catalogToMap(CatalogIndex index) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("schemaVersion", CatalogIndex.SCHEMA_VERSION);
        map.put("name", index.name);
        List<Object> modules = new ArrayList<>();
        for (CatalogIndex.Entry entry : index.modules) {
            Map<String, Object> module = new LinkedHashMap<>();
            module.put("id", entry.id);
            module.put("name", entry.name);
            module.put("description", entry.description);
            module.put("manifestUrl", entry.manifestUrl);
            modules.add(module);
        }
        map.put("modules", modules);
        return map;
    }

    private void setBusy(boolean value, String label) {
        busy = value;
        if (refreshButton != null) {
            refreshButton.setEnabled(!value);
            refreshButton.setText(value
                    ? getString(R.string.catalog_refreshing)
                    : getString(R.string.catalog_refresh));
        }
        if (progressLabel != null && label != null) {
            progressLabel.setText(label);
        }
        if (progress != null) {
            if (value) {
                progress.show();
            } else {
                progress.hide();
            }
        }
        if (progressContainer != null) {
            Motion.setVisibleAnimated(progressContainer, value);
        }
    }

    private boolean isAlive() {
        return !destroyed && !isFinishing() && !isDestroyed();
    }

    private AtomicBoolean beginOperation() {
        AtomicBoolean previous = currentToken;
        if (previous != null) {
            previous.set(true);
        }
        AtomicBoolean token = new AtomicBoolean();
        currentToken = token;
        return token;
    }

    private void cancelCurrent() {
        AtomicBoolean token = currentToken;
        if (token != null) {
            token.set(true);
        }
    }

    // --- Отрисовка ----------------------------------------------------------

    private void render() {
        if (list == null || adapter == null) {
            return;
        }
        try {
            List<CatalogItem> next = new ArrayList<>();
            String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
            for (Map.Entry<String, List<SourceEntry>> group : merged.entrySet()) {
                List<SourceEntry> sources = group.getValue();
                if (sources.isEmpty()) {
                    continue;
                }
                boolean matched = needle.isEmpty();
                for (int i = 0; !matched && i < sources.size(); i++) {
                    matched = matches(needle, sources.get(i).entry);
                }
                if (!matched) {
                    continue;
                }
                CatalogIndex.Entry first = sources.get(0).entry;
                CatalogItem item = new CatalogItem(first.id, first.name, first.description,
                        sources);
                item.installed = installedIds.contains(first.id);
                next.add(item);
            }
            next.sort((a, b) -> {
                if (a.installed != b.installed) {
                    return a.installed ? 1 : -1;
                }
                return a.name.compareToIgnoreCase(b.name);
            });
            items.clear();
            items.addAll(next);
            adapter.submit(new ArrayList<>(items), new ArrayList<>(notes), query);
            updateSummary();
        } catch (RuntimeException e) {
            notes.clear();
            notes.add(getString(R.string.catalog_local_error) + ": " + e);
            items.clear();
            adapter.submit(new ArrayList<CatalogItem>(), new ArrayList<>(notes), query);
        }
    }

    private boolean matches(String needle, CatalogIndex.Entry entry) {
        return contains(entry.id, needle) || contains(entry.name, needle)
                || contains(entry.description, needle);
    }

    private boolean contains(String value, String needle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(needle);
    }

    private void updateSummary() {
        if (countLabel == null) {
            return;
        }
        int total = merged.size();
        if (query != null && !query.trim().isEmpty()) {
            countLabel.setText(getString(R.string.catalog_found, items.size(), total));
        } else {
            countLabel.setText(getString(R.string.catalog_total, total));
        }
        sourcesSummary.setText(getString(R.string.catalog_sources_summary, sourceCount));
    }

    // --- Установка ----------------------------------------------------------

    private void installItem(CatalogItem item) {
        if (!isAlive() || item.sources.isEmpty()) {
            return;
        }
        if (item.sources.size() > 1) {
            // §13.2: дубль ID между источниками — только явный выбор пользователя.
            String[] labels = new String[item.sources.size()];
            for (int i = 0; i < labels.length; i++) {
                RepositoryStore.Source source = item.sources.get(i).source;
                labels[i] = source.name != null && !source.name.isEmpty()
                        ? source.name + " · " + source.url : source.url;
            }
            new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                    .setTitle(getString(R.string.catalog_choose_source))
                    .setItems(labels, (dialog, which) -> confirmInstall(item.sources.get(which)))
                    .setNegativeButton(R.string.action_cancel, null)
                    .show();
            return;
        }
        confirmInstall(item.sources.get(0));
    }

    private void confirmInstall(final SourceEntry entry) {
        if (OfficialRepository.isOfficial(entry.source.url)) {
            download(entry);
            return;
        }
        Dialogs.confirmWithConsequences(this,
                getString(R.string.catalog_install),
                getString(R.string.catalog_install_confirm, entry.entry.id, entry.source.url),
                "the archive will be downloaded, its exact bytes checked using SHA-256 "
                        + "and compared with the descriptor; any mismatch cancels installation",
                getString(R.string.catalog_install),
                () -> download(entry));
    }

    private void download(final SourceEntry entry) {
        final AtomicBoolean token = beginOperation();
        setBusy(true, getString(R.string.catalog_downloading));
        AppExecutors.get().background(() -> {
            CatalogClient client = new CatalogClient(new UrlFetcher());
            Result<RemoteDescriptor> descriptor =
                    client.fetchDescriptor(entry.entry.manifestUrl, token);
            if (!descriptor.isOk()) {
                fail(token, descriptor.errorCode(), descriptor.errorMessage());
                return;
            }
            if (!entry.entry.id.equals(descriptor.value().manifest.id)) {
                fail(token, "CATALOG_ID_MISMATCH", "Descriptor does not match the selected module");
                return;
            }
            Result<CatalogClient.DownloadedModule> downloaded = client.downloadModule(
                    descriptor.value(), app().downloadsRoot(), token);
            if (!downloaded.isOk()) {
                fail(token, downloaded.errorCode(), downloaded.errorMessage());
                return;
            }
            if (token.get() || token != currentToken) {
                //noinspection ResultOfMethodCallIgnored
                downloaded.value().archive.delete();
                AppExecutors.get().main(() -> {
                    if (isAlive()) {
                        setBusy(false, null);
                    }
                });
                return;
            }
            install(downloaded.value(), entry, token);
        });
    }

    private void install(CatalogClient.DownloadedModule downloaded, SourceEntry entry,
                         AtomicBoolean token) {
        ModuleStore store = new ModuleStore(app().modulesRoot());
        final InstallRequest.Builder request = InstallRequest
                .fromRepository(downloaded.archive, entry.source.url)
                .archiveSha256(downloaded.archiveSha256)
                .trustConfirmed(OfficialRepository.trustsDownload(entry.source.url, entry.entry.manifestUrl, downloaded))
                .authorKeyFingerprint(downloaded.descriptor.authorKeyFingerprint);
        final Result<InstallOutcome> first = store.install(request.build());
        final ModuleStore moduleStore = store;
        AppExecutors.get().main(() -> {
            if (!isAlive() || token != currentToken) {
                return;
            }
            setBusy(false, null);
            if (first.isOk()) {
                snack(getString(first.value().record.state.enabled
                        ? R.string.modules_updated_enabled : R.string.modules_new_installed_disabled));
                loadLocalState(false);
                return;
            }
            if ("INSTALL_REQUIRES_CONFIRMATION".equals(first.errorCode())
                    || "INSTALL_KEY_CHANGED".equals(first.errorCode())) {
                Dialogs.confirmReplaceModule(this, entry.entry.id, first.errorMessage(), () -> {
                    if (token.get() || token != currentToken) {
                        return;
                    }
                    AppExecutors.get().background(() -> {
                        Result<InstallOutcome> confirmed = moduleStore.install(request
                                .confirmReplace(true)
                                .confirmNewKey("INSTALL_KEY_CHANGED".equals(first.errorCode()))
                                .build());
                        AppExecutors.get().main(() -> {
                            if (!isAlive()) {
                                return;
                            }
                            if (confirmed.isOk()) {
                                snack(getString(confirmed.value().record.state.enabled
                                        ? R.string.modules_updated_enabled : R.string.modules_new_installed_disabled));
                                loadLocalState(false);
                            } else {
                                Dialogs.showError(this, getString(R.string.state_error),
                                        confirmed.errorCode() + ": "
                                                + confirmed.errorMessage());
                            }
                        });
                    });
                });
                return;
            }
            Dialogs.showError(this, getString(R.string.state_error),
                    first.errorCode() + ": " + first.errorMessage());
        });
    }

    private void fail(final AtomicBoolean token, final String code, final String message) {
        AppExecutors.get().main(() -> {
            if (!isAlive() || token != currentToken) {
                return;
            }
            setBusy(false, null);
            Dialogs.showError(this, getString(R.string.state_error), code + ": " + message);
        });
    }

    // --- Источники ----------------------------------------------------------

    private void showSourcesDialog() {
        if (!isAlive()) {
            return;
        }
        AppExecutors.get().background(() -> {
            final List<RepositoryStore.Source> sources =
                    new RepositoryStore(app().repositoryRoot()).sources();
            AppExecutors.get().main(() -> {
                if (!isAlive()) {
                    return;
                }
                LinearLayout body = Widgets.column(this);
                int padding = dp(20);
                body.setPadding(padding, dp(4), padding, 0);
                if (sources.isEmpty()) {
                    body.addView(Widgets.body(this, getString(R.string.catalog_no_sources)),
                            Widgets.matchWidth(this, 0));
                }
                for (RepositoryStore.Source source : sources) {
                    body.addView(sourceRow(source), Widgets.matchWidth(this, 4));
                }
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.catalog_sources)
                        .setView(body)
                        .setPositiveButton(R.string.catalog_add_source,
                                (dialog, which) -> addSourcePrompt())
                        .setNegativeButton(R.string.action_close, null)
                        .show();
            });
        });
    }

    private View sourceRow(final RepositoryStore.Source source) {
        MaterialCardView card = Widgets.softCard(this,
                com.google.android.material.R.attr.colorSurfaceContainerHigh);
        LinearLayout row = Widgets.row(this);
        row.setPadding(dp(12), dp(8), dp(4), dp(8));

        LinearLayout labels = Widgets.column(this);
        labels.addView(Widgets.subtitle(this, source.name != null && !source.name.isEmpty()
                ? source.name : source.url));
        TextView url = Widgets.body(this, source.url);
        url.setTextSize(11f);
        labels.addView(url);
        if (source.lastError != null && !source.lastError.isEmpty()) {
            TextView error = Widgets.body(this, source.lastError);
            error.setTextSize(11f);
            error.setTextColor(themeColor(com.google.android.material.R.attr.colorError));
            labels.addView(error);
        }
        row.addView(labels, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        MaterialSwitch toggle = new MaterialSwitch(this);
        toggle.setChecked(source.enabled);
        toggle.setContentDescription(source.url);
        toggle.setOnCheckedChangeListener((view, checked) ->
                AppExecutors.get().background(() -> {
                    new RepositoryStore(app().repositoryRoot())
                            .setEnabled(source.url, checked);
                    AppExecutors.get().main(() -> {
                        if (isAlive()) {
                            loadLocalState(false);
                        }
                    });
                }));
        row.addView(toggle);

        ImageView delete = new ImageView(this);
        delete.setImageResource(R.drawable.ic_delete);
        Md3.tint(delete, themeColor(com.google.android.material.R.attr.colorError));
        delete.setPadding(dp(12), dp(12), dp(12), dp(12));
        delete.setContentDescription(getString(R.string.catalog_remove_source));
        delete.setOnClickListener(v -> {
            v.setEnabled(false);
            AppExecutors.get().background(() -> {
                new RepositoryStore(app().repositoryRoot()).removeSource(source.url);
                AppExecutors.get().main(() -> {
                    if (isAlive()) {
                        snack(getString(R.string.catalog_source_removed));
                        loadLocalState(false);
                    }
                });
            });
        });
        row.addView(delete, new LinearLayout.LayoutParams(dp(44), dp(44)));
        card.addView(row);
        return card;
    }

    private void addSourcePrompt() {
        FrameLayout container = new FrameLayout(this);
        int padding = dp(20);
        container.setPadding(padding, dp(4), padding, 0);
        final EditText input = new EditText(this);
        input.setHint("https://example.org/catalog.json");
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_URI
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        container.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.catalog_add_source)
                .setMessage(R.string.catalog_add_source_note)
                .setView(container)
                .setPositiveButton(R.string.action_ok, (dialog, which) -> {
                    String url = input.getText().toString().trim();
                    AppExecutors.get().background(() -> {
                        Result<Void> added = new RepositoryStore(app().repositoryRoot())
                                .addSource(url, url);
                        AppExecutors.get().main(() -> {
                            if (!isAlive()) {
                                return;
                            }
                            if (!added.isOk()) {
                                Dialogs.showError(this, getString(R.string.state_error),
                                        added.errorCode() + ": " + added.errorMessage());
                            } else {
                                snack(getString(R.string.catalog_source_added));
                                loadLocalState(false);
                            }
                        });
                    });
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void openDescriptor(SourceEntry entry) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(entry.entry.manifestUrl)));
        } catch (ActivityNotFoundException e) {
            Dialogs.showError(this, getString(R.string.state_error),
                    getString(R.string.catalog_no_browser));
        }
    }

    // --- Список -------------------------------------------------------------

    private final class CatalogAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

        private static final int TYPE_MODULE = 0;
        private static final int TYPE_NOTES = 1;
        private static final int TYPE_EMPTY = 2;

        private final List<CatalogItem> data = new ArrayList<>();
        private final List<String> noteData = new ArrayList<>();
        private String activeQuery = "";
        private int lastAnimated = -1;

        void submit(List<CatalogItem> modules, List<String> notesLocal, String queryText) {
            data.clear();
            data.addAll(modules);
            noteData.clear();
            noteData.addAll(notesLocal);
            activeQuery = queryText == null ? "" : queryText;
            lastAnimated = -1;
            notifyDataSetChanged();
        }

        @Override
        public int getItemViewType(int position) {
            if (data.isEmpty()) {
                return position == 0 ? TYPE_EMPTY : TYPE_NOTES;
            }
            return position < data.size() ? TYPE_MODULE : TYPE_NOTES;
        }

        @Override
        public int getItemCount() {
            int notesCount = noteData.isEmpty() ? 0 : 1;
            return data.isEmpty() ? 1 + notesCount : data.size() + notesCount;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            if (viewType == TYPE_EMPTY) {
                return new EmptyHolder(createEmptyView());
            }
            if (viewType == TYPE_NOTES) {
                return new NotesHolder(createNotesCard());
            }
            return createModuleHolder();
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            if (holder instanceof ModuleHolder) {
                ((ModuleHolder) holder).bind(data.get(position));
                animateItem(holder.itemView, position);
            } else if (holder instanceof NotesHolder) {
                ((NotesHolder) holder).bind(noteData);
            } else if (holder instanceof EmptyHolder) {
                ((EmptyHolder) holder).bind(activeQuery);
            }
        }

        private void animateItem(View view, int position) {
            if (position <= lastAnimated) {
                return;
            }
            lastAnimated = position;
            view.setAlpha(0f);
            view.setTranslationY(Md3.dp(CatalogBrowserActivity.this, 18));
            view.animate().alpha(1f).translationY(0f)
                    .setDuration(Motion.MEDIUM_2)
                    .setStartDelay(Math.min(position, 5) * Motion.STAGGER)
                    .setInterpolator(Motion.decelerate())
                    .start();
        }
    }

    private View createEmptyView() {
        boolean searching = query != null && !query.trim().isEmpty();
        LinearLayout host = Widgets.column(this);
        host.setPadding(0, dp(20), 0, dp(20));
        host.addView(Widgets.emptyState(this,
                searching ? R.drawable.ic_search : R.drawable.ic_explore,
                getString(searching ? R.string.catalog_empty_search_title
                        : R.string.catalog_empty_title),
                getString(searching ? R.string.catalog_empty_search_body
                        : R.string.catalog_empty_body),
                getString(searching ? R.string.catalog_clear_search
                        : R.string.catalog_refresh),
                v -> {
                    if (searching) {
                        if (searchField != null) {
                            searchField.setText("");
                        }
                    } else {
                        refreshSources();
                    }
                }));
        return host;
    }

    private MaterialCardView createNotesCard() {
        MaterialCardView card = Widgets.card(this);
        LinearLayout content = Widgets.content(card);
        content.addView(Widgets.eyebrow(this, getString(R.string.catalog_sources_state)));
        LinearLayout.LayoutParams params = Widgets.matchWidth(this, 24);
        params.topMargin = dp(8);
        card.setLayoutParams(params);
        return card;
    }

    private final class NotesHolder extends RecyclerView.ViewHolder {
        private final LinearLayout content;

        NotesHolder(MaterialCardView card) {
            super(card);
            content = (LinearLayout) card.getChildAt(0);
        }

        void bind(List<String> lines) {
            int firstNote = 1;
            while (content.getChildCount() > firstNote) {
                content.removeViewAt(firstNote);
            }
            for (String line : lines) {
                TextView view = Widgets.body(CatalogBrowserActivity.this, line);
                view.setTextSize(12f);
                LinearLayout.LayoutParams params = Widgets.matchWidth(CatalogBrowserActivity.this, 0);
                params.topMargin = dp(6);
                content.addView(view, params);
            }
        }
    }

    private final class EmptyHolder extends RecyclerView.ViewHolder {
        EmptyHolder(View view) {
            super(view);
        }

        void bind(String activeQuery) {
            // Состояние уже собрано в createEmptyView(): текст зависит от запроса.
        }
    }

    private ModuleHolder createModuleHolder() {
        MaterialCardView card = Widgets.card(this);
        card.setLayoutParams(Widgets.matchWidth(this, 10));

        LinearLayout content = Widgets.column(this);
        content.setPadding(dp(14), dp(12), dp(14), dp(8));

        LinearLayout header = Widgets.row(this);
        LinearLayout iconSlot = Widgets.column(this);
        header.addView(iconSlot, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout labels = Widgets.column(this);
        TextView name = Widgets.title(this, "");
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(name);
        TextView meta = Widgets.label(this, "");
        meta.setMaxLines(1);
        meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(meta);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        labelParams.leftMargin = dp(12);
        header.addView(labels, labelParams);

        Chip badge = Widgets.statusChip(this, "",
                com.google.android.material.R.attr.colorSurfaceContainerHighest,
                com.google.android.material.R.attr.colorOnSurfaceVariant);
        header.addView(badge);
        content.addView(header, Widgets.matchWidth(this, 0));

        TextView description = Widgets.body(this, "");
        description.setMaxLines(3);
        description.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams descriptionParams = Widgets.matchWidth(this, 0);
        descriptionParams.topMargin = dp(8);
        content.addView(description, descriptionParams);

        LinearLayout actions = Widgets.row(this);
        MaterialButton install = Widgets.filledButton(this,
                getString(R.string.catalog_install), null);
        install.setInsetTop(0);
        install.setInsetBottom(0);
        actions.addView(install, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        MaterialButton descriptor = Widgets.textButton(this,
                getString(R.string.catalog_descriptor), null);
        LinearLayout.LayoutParams descriptorParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        descriptorParams.leftMargin = dp(4);
        actions.addView(descriptor, descriptorParams);
        LinearLayout.LayoutParams actionParams = Widgets.matchWidth(this, 0);
        actionParams.topMargin = dp(6);
        content.addView(actions, actionParams);

        card.addView(content);
        return new ModuleHolder(card, iconSlot, name, meta, description, badge, install,
                descriptor);
    }

    private final class ModuleHolder extends RecyclerView.ViewHolder {
        private final MaterialCardView card;
        private final LinearLayout iconSlot;
        private final TextView name;
        private final TextView meta;
        private final TextView description;
        private final Chip badge;
        private final MaterialButton install;
        private final MaterialButton descriptor;

        ModuleHolder(MaterialCardView card, LinearLayout iconSlot, TextView name, TextView meta,
                     TextView description, Chip badge, MaterialButton install,
                     MaterialButton descriptor) {
            super(card);
            this.card = card;
            this.iconSlot = iconSlot;
            this.name = name;
            this.meta = meta;
            this.description = description;
            this.badge = badge;
            this.install = install;
            this.descriptor = descriptor;
        }

        void bind(final CatalogItem item) {
            name.setText(item.name);
            String host;
            try {
                host = new java.net.URI(item.sources.get(0).source.url).getHost();
            } catch (java.net.URISyntaxException | RuntimeException e) {
                host = item.sources.get(0).source.url;
            }
            meta.setText(item.sources.size() > 1
                    ? getString(R.string.catalog_meta_multiple, item.id, item.sources.size())
                    : item.id + (host != null ? " · " + host : ""));
            description.setText(item.description == null ? "" : item.description);
            description.setVisibility(item.description == null || item.description.isEmpty()
                    ? View.GONE : View.VISIBLE);

            iconSlot.removeAllViews();
            iconSlot.addView(Widgets.iconBadge(CatalogBrowserActivity.this,
                    item.installed ? R.drawable.ic_check : R.drawable.ic_download,
                    item.installed
                            ? com.google.android.material.R.attr.colorSecondaryContainer
                            : com.google.android.material.R.attr.colorPrimaryContainer,
                    item.installed
                            ? com.google.android.material.R.attr.colorOnSecondaryContainer
                            : com.google.android.material.R.attr.colorOnPrimaryContainer,
                    40));

            badge.setText(item.installed
                    ? getString(R.string.catalog_installed)
                    : getString(R.string.catalog_not_installed));
            badge.setTextColor(themeColor(item.installed
                    ? com.google.android.material.R.attr.colorOnSecondaryContainer
                    : com.google.android.material.R.attr.colorOnSurfaceVariant));
            badge.setChipBackgroundColor(ColorStateList.valueOf(themeColor(item.installed
                    ? com.google.android.material.R.attr.colorSecondaryContainer
                    : com.google.android.material.R.attr.colorSurfaceContainerHighest)));

            install.setText(item.installed
                    ? getString(R.string.catalog_reinstall)
                    : getString(R.string.catalog_install));
            install.setOnClickListener(v -> installItem(item));
            descriptor.setOnClickListener(v -> openDescriptor(item.sources.get(0)));
            card.setContentDescription(item.name + ", " + badge.getText());
        }
    }
}
