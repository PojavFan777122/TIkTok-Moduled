package dev.moduled.manager.ui;

import android.os.Bundle;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.lifecycle.Lifecycle;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import dev.moduled.core.CatalogIndex;
import dev.moduled.core.RemoteDescriptor;
import dev.moduled.core.Result;
import dev.moduled.manager.AppExecutors;
import dev.moduled.manager.R;
import dev.moduled.manager.repo.CatalogClient;
import dev.moduled.manager.repo.UrlFetcher;
import dev.moduled.manager.storage.InstallOutcome;
import dev.moduled.manager.storage.InstallRequest;
import dev.moduled.manager.storage.ModuleStore;
import dev.moduled.manager.storage.RepositoryStore;
import dev.moduled.manager.storage.SettingsStore;
import dev.moduled.ui.Dialogs;
import dev.moduled.ui.Formatters;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Каталог и репозитории (ТЗ §13, §21.2 экран 6).
 *
 * <ul>
 *   <li>обновление только по явному запросу пользователя, с прогрессом и
 *       отменой (§13.2);</li>
 *   <li>кеш последнего валидного каталога с датой: ошибка источника кеш не
 *       уничтожает (§13.1);</li>
 *   <li>дубли ID между источниками показываются пользователю для выбора;</li>
 *   <li>установка из репозитория — с подтверждением доверия, модуль
 *       устанавливается выключенным (§11.8);</li>
 *   <li>HTTPS-only, редиректы перепроверяются (UrlPolicy).</li>
 * </ul>
 */
public final class CatalogActivity extends BaseScreenActivity {

    private LinearLayout column;
    private LinearLayout resultsColumn;
    private LinearLayout notesColumn;
    private EditText searchField;
    private boolean screenDestroyed;
    private volatile AtomicBoolean currentCancelToken = new AtomicBoolean();
    private final Map<String, List<SourceEntry>> merged = new LinkedHashMap<>();

    @Override
    protected boolean showsUpNavigation() {
        return false;
    }

    @Override
    protected int bottomNavigationSelection() {
        return R.id.navigation_catalog;
    }

    /** Запись каталога с указанием источника: нужна для выбора при дублях ID. */
    private static final class SourceEntry {
        final RepositoryStore.Source source;
        final CatalogIndex.Entry entry;

        SourceEntry(RepositoryStore.Source source, CatalogIndex.Entry entry) {
            this.source = source;
            this.entry = entry;
        }
    }

    @Override
    protected void onCreateScreen(Bundle savedInstanceState) {
        toolbar.setTitle(R.string.screen_catalog);
        column = scrollContent();
        column.addView(actionPanel());

        TextInputLayout searchLayout = new TextInputLayout(this);
        searchLayout.setHint(getString(R.string.catalog_search_hint));
        searchLayout.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_OUTLINE);
        searchLayout.setBoxCornerRadii(dp(14), dp(14), dp(14), dp(14));
        searchField = new TextInputEditText(this);
        searchField.setMinHeight(dp(48));
        searchField.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        searchLayout.addView(searchField, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchParams.bottomMargin = dp(16);
        column.addView(searchLayout, searchParams);

        resultsColumn = new LinearLayout(this);
        resultsColumn.setOrientation(LinearLayout.VERTICAL);
        column.addView(resultsColumn);

        notesColumn = new LinearLayout(this);
        notesColumn.setOrientation(LinearLayout.VERTICAL);
        column.addView(notesColumn);

        // Install the watcher only after its target views are ready: changing the
        // field must never call renderResults() while resultsColumn is null.
        searchField.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                renderResults(s.toString());
            }
        });

        loadCaches();
    }

    @Override
    protected void onDestroy() {
        screenDestroyed = true;
        cancelCurrentOperation();
        super.onDestroy();
    }

    private boolean isScreenActive() {
        return !screenDestroyed && !isFinishing() && !isDestroyed();
    }

    /** Posts an asynchronous result only while this Activity can still update its UI. */
    private void onUiIfActive(Runnable action) {
        AppExecutors.get().main(() -> {
            if (isScreenActive()) {
                action.run();
            }
        });
    }

    private boolean isScreenStarted() {
        return isScreenActive()
                && getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED);
    }

    private void onUiIfStarted(Runnable action) {
        AppExecutors.get().main(() -> {
            if (isScreenStarted()) {
                action.run();
            }
        });
    }

    private void onUiIfStarted(AtomicBoolean operation, Runnable action) {
        AppExecutors.get().main(() -> {
            if (operation == currentCancelToken && isScreenStarted()) {
                action.run();
            }
        });
    }

    /** Starts a distinct operation and makes any previous operation observe cancellation. */
    private AtomicBoolean beginOperation() {
        AtomicBoolean previous = currentCancelToken;
        previous.set(true);
        AtomicBoolean token = new AtomicBoolean();
        currentCancelToken = token;
        return token;
    }

    private void cancelCurrentOperation() {
        AtomicBoolean token = currentCancelToken;
        if (token != null) {
            token.set(true);
        }
    }

    private MaterialCardView actionPanel() {
        MaterialCardView card = surfaceCard();
        LinearLayout inner = vertical();
        inner.setPadding(dp(16), dp(14), dp(16), dp(10));
        inner.addView(cardTitle(getString(R.string.screen_catalog)));
        inner.addView(body(getString(R.string.catalog_https_only)));
        inner.addView(button(getString(R.string.catalog_refresh), v -> refreshCatalogs()));
        inner.addView(textButton(getString(R.string.catalog_cancel),
                v -> cancelCurrentOperation()));
        inner.addView(textButton(getString(R.string.catalog_add_source),
                v -> addSourcePrompt()));
        card.addView(inner);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(16);
        card.setLayoutParams(params);
        return card;
    }

    private void addSourcePrompt() {
        if (!isScreenStarted()) {
            return;
        }
        EditText input = new EditText(this);
        input.setHint("https://…/catalog.json");
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_URI
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.catalog_add_source)
                .setView(input)
                .setPositiveButton(R.string.action_ok, (dialog, which) -> {
                    String url = input.getText().toString().trim();
                    AppExecutors.get().background(() -> {
                        RepositoryStore store = new RepositoryStore(app().repositoryRoot());
                        Result<Void> added = store.addSource(url, url);
                        onUiIfActive(() -> {
                            if (!added.isOk()) {
                                if (isScreenStarted()) {
                                    Dialogs.showError(this, getString(R.string.state_error),
                                            added.errorCode() + ": " + added.errorMessage());
                                }
                            } else {
                                loadCaches();
                            }
                        });
                    });
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    /** Загружает кеши источников (без сети) и показывает их возраст (§13.1). */
    private void loadCaches() {
        AppExecutors.get().background(() -> {
            RepositoryStore store = new RepositoryStore(app().repositoryRoot());
            List<RepositoryStore.Source> sources = store.sources();
            Map<String, List<SourceEntry>> result = new LinkedHashMap<>();
            List<String> notes = new ArrayList<>();
            long now = System.currentTimeMillis();
            for (RepositoryStore.Source source : sources) {
                Result<RepositoryStore.CachedCatalog> cached = store.cachedCatalog(source.url);
                if (cached.isOk()) {
                    for (CatalogIndex.Entry entry : cached.value().index.modules) {
                        result.computeIfAbsent(entry.id, key -> new ArrayList<>())
                                .add(new SourceEntry(source, entry));
                    }
                    notes.add(source.url + ": " + getString(R.string.catalog_cached,
                            Formatters.humanAge(now - cached.value().updatedMs)));
                } else {
                    notes.add(source.url + ": " + getString(R.string.catalog_not_updated));
                }
                if (source.lastError != null && !source.lastError.isEmpty()) {
                    notes.add(getString(R.string.catalog_error_keep_cache, source.lastError));
                }
            }
            onUiIfActive(() -> {
                merged.clear();
                merged.putAll(result);
                renderResults(searchField.getText().toString());
                notesColumn.removeAllViews();
                for (String note : notes) {
                    notesColumn.addView(body(note));
                }
            });
        });
    }

    /** Обновление только по явному запросу (§13.2): сеть, прогресс, отмена. */
    private void refreshCatalogs() {
        AtomicBoolean cancelToken = beginOperation();
        AppExecutors.get().background(() -> {
            RepositoryStore store = new RepositoryStore(app().repositoryRoot());
            CatalogClient client = new CatalogClient(new UrlFetcher());
            List<String> notes = new ArrayList<>();
            for (RepositoryStore.Source source : store.sources()) {
                if (!source.enabled) {
                    continue;
                }
                if (cancelToken.get() || cancelToken != currentCancelToken) {
                    notes.add(source.url + ": " + getString(R.string.catalog_cancel));
                    break;
                }
                Result<CatalogIndex> fetched = client.fetchCatalog(source.url, cancelToken);
                if (cancelToken.get()) {
                    break;
                }
                if (fetched.isOk()) {
                    // Кеш обновляется только валидным каталогом.
                    store.cacheCatalog(source.url,
                            dev.moduled.core.JsonWriter.writeValue(
                                    catalogToMap(fetched.value()))
                                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    notes.add(source.url + ": OK, модулей " + fetched.value().modules.size());
                } else {
                    // Ошибка источника не уничтожает кеш (§13.1).
                    store.recordError(source.url,
                            fetched.errorCode() + ": " + fetched.errorMessage());
                    notes.add(getString(R.string.catalog_error_keep_cache,
                            fetched.errorCode() + ": " + fetched.errorMessage()));
                }
            }
            onUiIfActive(() -> {
                if (cancelToken != currentCancelToken) {
                    return;
                }
                notesColumn.removeAllViews();
                for (String note : notes) {
                    notesColumn.addView(body(note));
                }
                loadCaches();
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

    private void renderResults(String query) {
        if (resultsColumn == null) {
            return;
        }
        resultsColumn.removeAllViews();
        for (Map.Entry<String, List<SourceEntry>> group : merged.entrySet()) {
            List<SourceEntry> entries = group.getValue();
            SourceEntry first = entries.get(0);
            if (query != null && !query.isEmpty()
                    && !matches(query, first.entry) && entries.size() < 2) {
                continue;
            }
            if (query != null && !query.isEmpty()) {
                boolean any = false;
                for (SourceEntry entry : entries) {
                    if (matches(query, entry.entry)) {
                        any = true;
                        break;
                    }
                }
                if (!any) {
                    continue;
                }
            }
            resultsColumn.addView(entryCard(group.getKey(), entries));
        }
        if (resultsColumn.getChildCount() == 0) {
            resultsColumn.addView(body(getString(R.string.modules_empty)));
        }
    }

    private boolean matches(String query, CatalogIndex.Entry entry) {
        String lower = query.toLowerCase(java.util.Locale.ROOT);
        return entry.id.toLowerCase(java.util.Locale.ROOT).contains(lower)
                || (entry.name != null && entry.name.toLowerCase(java.util.Locale.ROOT).contains(lower))
                || (entry.description != null
                && entry.description.toLowerCase(java.util.Locale.ROOT).contains(lower));
    }

    private MaterialCardView entryCard(String moduleId, List<SourceEntry> entries) {
        MaterialCardView card = surfaceCard();
        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(dp(16), dp(14), dp(16), dp(10));
        SourceEntry first = entries.get(0);
        inner.addView(cardTitle(first.entry.name != null ? first.entry.name : moduleId));
        inner.addView(body(moduleId));
        if (first.entry.description != null && !first.entry.description.isEmpty()) {
            inner.addView(body(first.entry.description));
        }
        if (entries.size() > 1) {
            // Дубль ID между источниками: выбор за пользователем (§13.1).
            inner.addView(body(getString(R.string.catalog_duplicate_id, moduleId)));
        }
        for (SourceEntry entry : entries) {
            inner.addView(textButton(getString(R.string.catalog_install) + " · " + entry.source.url,
                    v -> confirmInstall(entry)));
        }
        card.addView(inner, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(8);
        card.setLayoutParams(params);
        return card;
    }

    private MaterialCardView surfaceCard() {
        MaterialCardView card = new MaterialCardView(this);
        return card;
    }

    private LinearLayout vertical() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private TextView cardTitle(String text) {
        TextView view = title(text);
        view.setTextAppearance(R.style.TextAppearance_Moduled_CardTitle);
        view.setPadding(0, 0, 0, dp(4));
        return view;
    }

    private MaterialButton textButton(String text, View.OnClickListener listener) {
        MaterialButton action = new MaterialButton(new ContextThemeWrapper(this,
                R.style.ThemeOverlay_Moduled_Button_Text));
        action.setText(text);
        action.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        action.setMinHeight(dp(48));
        action.setInsetTop(0);
        action.setInsetBottom(0);
        action.setOnClickListener(listener);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(2);
        action.setLayoutParams(params);
        return action;
    }

    private void confirmInstall(SourceEntry entry) {
        if (!isScreenStarted()) {
            return;
        }
        Dialogs.confirmWithConsequences(this,
                getString(R.string.catalog_install),
                getString(R.string.catalog_install_confirm, entry.entry.id, entry.source.url),
                "будет скачан архив, проверен SHA-256 точных байтов и сопоставлен с descriptor'ом; "
                        + "при любом расхождении установка отменяется",
                getString(R.string.action_ok),
                () -> download(entry));
    }

    private void download(SourceEntry entry) {
        AtomicBoolean cancelToken = beginOperation();
        column.addView(body(getString(R.string.catalog_downloading)));
        AppExecutors.get().background(() -> {
            CatalogClient client = new CatalogClient(new UrlFetcher());
            Result<RemoteDescriptor> descriptor =
                    client.fetchDescriptor(entry.entry.manifestUrl, cancelToken);
            if (!descriptor.isOk()) {
                onUiIfStarted(cancelToken, () -> Dialogs.showError(this,
                        getString(R.string.state_error),
                        descriptor.errorCode() + ": " + descriptor.errorMessage()));
                return;
            }
            Result<CatalogClient.DownloadedModule> downloaded = client.downloadModule(
                    descriptor.value(), app().downloadsRoot(), cancelToken);
            if (!downloaded.isOk()) {
                onUiIfStarted(cancelToken, () -> Dialogs.showError(this,
                        getString(R.string.state_error),
                        downloaded.errorCode() + ": " + downloaded.errorMessage()));
                return;
            }
            if (cancelToken.get() || cancelToken != currentCancelToken) {
                //noinspection ResultOfMethodCallIgnored
                downloaded.value().archive.delete();
                return;
            }
            install(downloaded.value(), entry, cancelToken);
        });
    }

    private void install(CatalogClient.DownloadedModule downloaded, SourceEntry entry,
                         AtomicBoolean cancelToken) {
        if (cancelToken.get() || cancelToken != currentCancelToken) {
            //noinspection ResultOfMethodCallIgnored
            downloaded.archive.delete();
            return;
        }
        ModuleStore store = new ModuleStore(app().modulesRoot());
        InstallRequest.Builder request = InstallRequest
                .fromRepository(downloaded.archive, entry.source.url)
                .archiveSha256(downloaded.archiveSha256)
                .authorKeyFingerprint(downloaded.descriptor.authorKeyFingerprint);
        Result<InstallOutcome> result = store.install(request.build());
        onUiIfActive(() -> {
            if (cancelToken != currentCancelToken) {
                return;
            }
            if (result.isOk()) {
                if (isScreenStarted()) {
                    Dialogs.showError(this, getString(R.string.screen_catalog),
                            getString(R.string.modules_new_installed_disabled));
                }
                return;
            }
            if ("INSTALL_REQUIRES_CONFIRMATION".equals(result.errorCode())
                    || "INSTALL_KEY_CHANGED".equals(result.errorCode())) {
                if (isScreenStarted()) {
                    Dialogs.confirmReplaceModule(this, entry.entry.id, result.errorMessage(),
                            () -> {
                                if (cancelToken.get() || cancelToken != currentCancelToken) {
                                    return;
                                }
                                AppExecutors.get().background(() -> {
                                    if (cancelToken.get() || cancelToken != currentCancelToken) {
                                        return;
                                    }
                                    Result<InstallOutcome> confirmed = store.install(request
                                            .confirmReplace(true)
                                            .confirmNewKey("INSTALL_KEY_CHANGED".equals(
                                                    result.errorCode()))
                                            .build());
                                    onUiIfStarted(cancelToken, () -> {
                                        if (!confirmed.isOk()) {
                                            Dialogs.showError(this, getString(R.string.state_error),
                                                    confirmed.errorCode() + ": "
                                                            + confirmed.errorMessage());
                                        }
                                    });
                                });
                            });
                }
                return;
            }
            if (isScreenStarted()) {
                Dialogs.showError(this, getString(R.string.state_error),
                        result.errorCode() + ": " + result.errorMessage());
            }
        });
    }
}
