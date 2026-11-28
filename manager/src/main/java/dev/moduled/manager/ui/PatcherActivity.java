package dev.moduled.manager.ui;

import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputLayout;
import dev.moduled.core.Hashing;
import dev.moduled.core.Result;
import dev.moduled.manager.AppExecutors;
import dev.moduled.manager.R;
import dev.moduled.patcher.AbiSupport;
import dev.moduled.patcher.ApkAnalysis;
import dev.moduled.patcher.ApkAnalyzer;
import dev.moduled.patcher.CompatibilityProfile;
import dev.moduled.patcher.PatchOutcome;
import dev.moduled.patcher.PatchPlan;
import dev.moduled.patcher.PatcherEngine;
import dev.moduled.patcher.RuntimePayload;
import dev.moduled.patcher.SigningKeys;
import dev.moduled.patcher.SigningProfile;
import dev.moduled.ui.Clipboard;
import dev.moduled.ui.Dialogs;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Экран патчера (ТЗ §7, §21.2 экран 2).
 *
 * <p>Порядок обязателен: выбор APK → анализ (исходный файл не изменяется) →
 * выбор ABI → план → подтверждение → патч и подпись → публикация готового APK
 * только после всех проверок. Ключ подписи создаётся один раз во внутреннем
 * хранилище; конфликт подписи показывается до установки.</p>
 */
public final class PatcherActivity extends BaseScreenActivity {

    private static final int REQUEST_PICK_APK = 4101;
    private static final int REQUEST_PICK_KEYSTORE = 4102;

    private LinearLayout column;
    private CheckBox abiArm64;
    private CheckBox abiArmV7;
    private CheckBox abiX86_64;
    private MaterialButton planButton;
    private MaterialButton patchButton;
    private android.widget.TextView signingStatus;

    private File selectedApk;
    private ApkAnalysis analysis;
    private PatchPlan plan;
    private File payloadDex;
    private File payloadNativeRoot;
    private SigningKeys.Loaded signingKey;
    private int signingGeneration;

    @Override
    protected void onCreateScreen(Bundle savedInstanceState) {
        toolbar.setTitle(R.string.screen_patcher);
        column = scrollContent();

        column.addView(body(getString(R.string.patcher_original_untouched)));
        column.addView(title(getString(R.string.patcher_signing_title)));
        signingStatus = body(getString(R.string.patcher_signing_loading));
        column.addView(signingStatus);
        column.addView(body(getString(R.string.patcher_signature_note)));
        column.addView(button(getString(R.string.patcher_signing_import), v -> pickSigningKeystore()));
        column.addView(button(getString(R.string.patcher_pick_apk), v -> pickApk()));

        column.addView(title(getString(R.string.patcher_abi_title)));
        abiArm64 = checkBox("arm64-v8a", true);
        abiArmV7 = checkBox("armeabi-v7a", false);
        abiX86_64 = checkBox("x86_64", false);
        column.addView(abiArm64);
        column.addView(abiArmV7);
        column.addView(abiX86_64);

        planButton = button(getString(R.string.patcher_plan), v -> buildPlan());
        planButton.setEnabled(false);
        column.addView(planButton);

        patchButton = button(getString(R.string.patcher_run), v -> confirmAndPatch());
        patchButton.setEnabled(false);
        column.addView(patchButton);

        column.addView(body(getString(R.string.patcher_output_note)));

        initializeDefaultSigningKey();
        AppExecutors.get().background(this::preparePayload);
    }

    private CheckBox checkBox(String label, boolean checked) {
        CheckBox box = new CheckBox(this);
        box.setText(label);
        box.setChecked(checked);
        box.setMinHeight(dp(48));
        box.setContentDescription(getString(R.string.patcher_abi_title) + ": " + label);
        return box;
    }

    /**
     * Полезная нагрузка платформы извлекается из assets один раз (§7.2 PAT-05).
     * Если runtime DEX не встроен в сборку, экран честно сообщает об этом:
     * тихий отказ недопустим (§22).
     */
    private void preparePayload() {
        File dir = new File(app().storageRoot(), "payload");
        File dex = new File(dir, "runtime-classes.dex");
        // Replace the cached payload on each manager launch so application
        // upgrades cannot keep an old runtime/native ABI pair in private files.
        boolean ok = copyAsset("tmoduled/runtime-classes.dex", dex);
        File nativeRoot = new File(dir, "native");
        copyAsset("tmoduled/native/arm64-v8a/libtmoduled-hook.so",
                new File(nativeRoot, "arm64-v8a/libtmoduled-hook.so"));
        copyAsset("tmoduled/native/armeabi-v7a/libtmoduled-hook.so",
                new File(nativeRoot, "armeabi-v7a/libtmoduled-hook.so"));
        boolean ready = ok;
        AppExecutors.get().main(() -> {
            if (ready) {
                payloadDex = dex;
                payloadNativeRoot = nativeRoot;
                updatePlanButton();
            } else {
                planButton.setEnabled(false);
                patchButton.setEnabled(false);
                Dialogs.showError(this, getString(R.string.state_error),
                        getString(R.string.patcher_payload_missing));
            }
        });
    }

    private boolean copyAsset(String assetPath, File target) {
        try (InputStream in = getAssets().open(assetPath)) {
            File parent = target.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                return false;
            }
            try (OutputStream out = new FileOutputStream(target)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                }
            }
            return target.length() > 0;
        } catch (IOException e) {
            return false;
        }
    }

    private void pickApk() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/vnd.android.package-archive");
        try {
            startActivityForResult(intent, REQUEST_PICK_APK);
        } catch (android.content.ActivityNotFoundException e) {
            // Некоторые устройства не знают MIME APK: пробуем любой файл.
            Intent any = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            any.addCategory(Intent.CATEGORY_OPENABLE);
            any.setType("*/*");
            startActivityForResult(any, REQUEST_PICK_APK);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_PICK_KEYSTORE) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                importSigningKeystore(data.getData());
            } else if (signingKey == null) {
                initializeDefaultSigningKey();
            }
            return;
        }
        if (requestCode != REQUEST_PICK_APK || resultCode != RESULT_OK || data == null) {
            return;
        }
        Uri uri = data.getData();
        if (uri == null) {
            return;
        }
        AppExecutors.get().background(() -> {
            File work = new File(app().storageRoot(), "patcher-input");
            if (!work.isDirectory() && !work.mkdirs()) {
                AppExecutors.get().main(() -> Dialogs.showError(this,
                        getString(R.string.state_error), "Нет рабочего каталога"));
                return;
            }
            File copy = new File(work, "input-" + System.currentTimeMillis() + ".apk");
            String displayName = queryDisplayName(uri);
            try {
                copyUri(uri, copy);
            } catch (IOException e) {
                AppExecutors.get().main(() -> Dialogs.showError(this,
                        getString(R.string.state_error),
                        "Не удалось прочитать файл: " + e.getMessage()));
                return;
            }
            Result<ApkAnalysis> analyzed = ApkAnalyzer.analyze(copy);
            AppExecutors.get().main(() -> {
                if (!analyzed.isOk()) {
                    Dialogs.showError(this, getString(R.string.patcher_failed),
                            analyzed.errorCode() + ": " + analyzed.errorMessage());
                    return;
                }
                selectedApk = copy;
                analysis = analyzed.value();
                plan = null;
                patchButton.setEnabled(false);
                updatePlanButton();
                column.addView(title(displayName != null ? displayName : copy.getName()));
                column.addView(mono(analysis.toReportText()));
            });
        });
    }

    private String queryDisplayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    return cursor.getString(index);
                }
            }
        } catch (RuntimeException e) {
            // Имя не критично: покажем имя копии.
        }
        return null;
    }

    private void copyUri(Uri uri, File target) throws IOException {
        try (InputStream in = getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(target)) {
            if (in == null) {
                throw new IOException("content resolver вернул null");
            }
            byte[] buffer = new byte[65536];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
        }
    }

    private List<Integer> selectedAbis() {
        List<Integer> abis = new ArrayList<>();
        if (abiArm64.isChecked()) {
            abis.add(AbiSupport.ARM64_V8A);
        }
        if (abiArmV7.isChecked()) {
            abis.add(AbiSupport.ARMEABI_V7A);
        }
        if (abiX86_64.isChecked()) {
            abis.add(AbiSupport.X86_64);
        }
        return abis;
    }

    private CompatibilityProfile profileFor(ApkAnalysis analysis) {
        // Профиль первой поставки (§28): фактический вход и выбранные ABI.
        // versionName не фиксируется: пользователь сам выбирает версию APK.
        List<Integer> abis = selectedAbis();
        String abiName = AbiSupport.name(abis.isEmpty() ? AbiSupport.ARM64_V8A : abis.get(0));
        CompatibilityProfile.Builder builder = CompatibilityProfile
                .builder(analysis.packageId + "-" + abiName)
                .packageId(analysis.packageId)
                .versionCodes(analysis.versionCode)
                .abiName(abiName)
                .baseApkOnly(true)
                .note("Профиль создан по фактическому анализу выбранного APK");
        builder.supportedAbis(abis.toArray(new Integer[0]));
        return builder.build();
    }

    private void buildPlan() {
        SigningKeys.Loaded selectedSigningKey = signingKey;
        if (selectedApk == null || payloadDex == null || selectedSigningKey == null) {
            return;
        }
        List<Integer> abis = selectedAbis();
        if (abis.isEmpty()) {
            Dialogs.showError(this, getString(R.string.state_error),
                    "Выберите хотя бы один ABI");
            return;
        }
        AppExecutors.get().background(() -> {
            PatcherEngine engine = new PatcherEngine(payload(),
                    new File(app().storageRoot(), "patcher-work"));
            Result<PatchPlan> planned = engine.plan(selectedApk, profileFor(analysis), abis,
                    null, selectedSigningKey.fingerprint, null);
            AppExecutors.get().main(() -> {
                if (!planned.isOk()) {
                    Dialogs.showError(this, getString(R.string.patcher_failed),
                            planned.errorCode() + ": " + planned.errorMessage());
                    return;
                }
                plan = planned.value();
                column.addView(title(getString(R.string.patcher_plan)));
                column.addView(mono(plan.toText()));
                column.addView(button(getString(R.string.patcher_copy_report),
                        v -> Clipboard.copyText(this, "plan", plan.toText())));
                patchButton.setEnabled(plan.canProceed());
            });
        });
    }

    private RuntimePayload payload() {
        RuntimePayload.Builder builder = RuntimePayload.builder()
                .dex(payloadDex)
                .runtimeVersion(dev.moduled.manager.TModulesApplication.VERSION)
                .adapterName("tiktok-generic");
        if (payloadNativeRoot != null) {
            File arm64 = new File(payloadNativeRoot, "arm64-v8a/libtmoduled-hook.so");
            File armV7 = new File(payloadNativeRoot, "armeabi-v7a/libtmoduled-hook.so");
            if (arm64.isFile()) {
                builder.nativeLibrary("arm64-v8a", arm64);
            }
            if (armV7.isFile()) {
                builder.nativeLibrary("armeabi-v7a", armV7);
            }
        }
        return builder.build();
    }

    private void confirmAndPatch() {
        if (plan == null) {
            return;
        }
        Dialogs.confirmWithConsequences(this,
                getString(R.string.patcher_run),
                getString(R.string.patcher_original_untouched),
                "исходный APK не изменяется; готовый файл появится в каталоге публикации "
                        + "только если подпись и все проверки пройдены",
                getString(R.string.action_ok),
                this::runPatch);
    }

    private void runPatch() {
        SigningKeys.Loaded selectedSigningKey = signingKey;
        if (selectedSigningKey == null) {
            Dialogs.showError(this, getString(R.string.patcher_failed),
                    getString(R.string.patcher_signing_missing));
            return;
        }
        patchButton.setEnabled(false);
        planButton.setEnabled(false);
        column.addView(body(getString(R.string.patcher_running)));
        AppExecutors.get().background(() -> {
            PatcherEngine engine = new PatcherEngine(payload(),
                    new File(app().storageRoot(), "patcher-work"));
            File publicDir = publicOutputDir();
            String outputName = analysis.packageId + "-tmoduled-v"
                    + analysis.versionName + ".apk";
            Result<PatchOutcome> patched = engine.patch(plan, selectedApk, selectedSigningKey,
                    outputName, publicDir);
            AppExecutors.get().main(() -> {
                planButton.setEnabled(true);
                if (!patched.isOk()) {
                    Dialogs.showError(this, getString(R.string.patcher_failed),
                            patched.errorCode() + ": " + patched.errorMessage());
                    return;
                }
                PatchOutcome outcome = patched.value();
                saveLastPatchReport(outcome);
                patchButton.setEnabled(false);
                column.addView(title(outcome.succeeded()
                        ? getString(R.string.patcher_done, outputName)
                        : getString(R.string.patcher_failed)));
                column.addView(mono(outcome.toReportText()));
                column.addView(button(getString(R.string.patcher_copy_report),
                        v -> Clipboard.copyText(this, "patch-report", outcome.toReportText())));
                if (!outcome.succeeded()) {
                    Dialogs.showError(this, getString(R.string.patcher_failed),
                            String.join("\n", outcome.blockers));
                    return;
                }
                offerBundledRegionModule();
            });
        });
    }

    /** Creates the persistent first-run key, or loads the existing default key. */
    private void initializeDefaultSigningKey() {
        final int generation = signingGeneration;
        AppExecutors.get().background(() -> {
            File keyDir = new File(app().storageRoot(), "keys");
            Result<SigningKeys.Loaded> result = SigningKeys.loadOrCreate(
                    keyDir, SigningKeys.DEFAULT_ALIAS,
                    SigningProfile.Kind.DEVELOPMENT_SELF_SIGNED);
            AppExecutors.get().main(() -> {
                if (generation != signingGeneration || signingKey != null) {
                    return;
                }
                if (!result.isOk()) {
                    signingStatus.setText(result.errorCode() + ": " + result.errorMessage());
                    updatePlanButton();
                    Dialogs.showError(this, getString(R.string.patcher_failed),
                            result.errorCode() + ": " + result.errorMessage());
                    return;
                }
                signingKey = result.value();
                signingStatus.setText(getString(R.string.patcher_signing_default_status,
                        signingKey.fingerprint));
                patchButton.setEnabled(false);
                updatePlanButton();
            });
        });
    }

    private void updatePlanButton() {
        if (planButton != null) {
            planButton.setEnabled(payloadDex != null && selectedApk != null && signingKey != null);
        }
    }

    private void pickSigningKeystore() {
        signingGeneration++;
        signingKey = null;
        plan = null;
        if (signingStatus != null) {
            signingStatus.setText(R.string.patcher_signing_loading);
        }
        if (patchButton != null) {
            patchButton.setEnabled(false);
        }
        updatePlanButton();
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(intent, REQUEST_PICK_KEYSTORE);
        } catch (android.content.ActivityNotFoundException e) {
            Dialogs.showError(this, getString(R.string.state_error), e.getMessage());
        }
    }

    private void importSigningKeystore(Uri uri) {
        final int generation = signingGeneration;
        AppExecutors.get().background(() -> {
            File keyDir = new File(app().storageRoot(), "keys");
            File target = new File(keyDir, "imported-signing-keystore");
            File temporary = new File(keyDir, "imported-signing-keystore.tmp");
            try {
                if (!keyDir.isDirectory() && !keyDir.mkdirs()) {
                    throw new IOException("Не удалось создать внутренний каталог ключей");
                }
                copyUri(uri, temporary);
                if (target.isFile() && !target.delete()) {
                    throw new IOException("Не удалось заменить ранее импортированный keystore");
                }
                if (!temporary.renameTo(target)) {
                    throw new IOException("Не удалось сохранить keystore во внутреннем хранилище");
                }
                AppExecutors.get().main(() -> promptKeystorePasswords(target, generation));
            } catch (IOException e) {
                //noinspection ResultOfMethodCallIgnored
                temporary.delete();
                AppExecutors.get().main(() -> Dialogs.showError(this,
                        getString(R.string.patcher_failed), e.getMessage()));
            }
        });
    }

    private void promptKeystorePasswords(File keystore, int generation) {
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        int horizontal = dp(24);
        fields.setPadding(horizontal, dp(8), horizontal, 0);
        EditText storePassword = passwordField(fields,
                R.string.patcher_keystore_password, R.string.patcher_keystore_password);
        EditText keyPassword = passwordField(fields,
                R.string.patcher_key_password, R.string.patcher_key_password);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.patcher_keystore_password_title)
                .setMessage(R.string.patcher_keystore_password_note)
                .setView(fields)
                .setNegativeButton(R.string.action_cancel, (dialog, which) -> { })
                .setPositiveButton(R.string.action_ok, (dialog, which) -> {
                    char[] storeChars = storePassword.getText().toString().toCharArray();
                    char[] keyChars = keyPassword.getText().length() == 0
                            ? storeChars.clone() : keyPassword.getText().toString().toCharArray();
                    storePassword.setText("");
                    keyPassword.setText("");
                    loadImportedAliases(keystore, generation, storeChars, keyChars);
                })
                .show();
    }

    private EditText passwordField(LinearLayout parent, int hint, int contentDescription) {
        TextInputLayout layout = new TextInputLayout(this);
        layout.setHint(hint);
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setContentDescription(getString(contentDescription));
        layout.addView(input, new TextInputLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(8);
        parent.addView(layout, params);
        return input;
    }

    private void loadImportedAliases(File keystore, int generation,
                                     char[] storePassword, char[] keyPassword) {
        AppExecutors.get().background(() -> {
            Result<List<String>> aliases = SigningKeys.aliases(keystore, storePassword);
            AppExecutors.get().main(() -> {
                if (generation != signingGeneration) {
                    Arrays.fill(storePassword, '\0');
                    Arrays.fill(keyPassword, '\0');
                    return;
                }
                if (!aliases.isOk()) {
                    Arrays.fill(storePassword, '\0');
                    Arrays.fill(keyPassword, '\0');
                    Dialogs.showError(this, getString(R.string.patcher_failed),
                            aliases.errorCode() + ": " + aliases.errorMessage());
                    return;
                }
                List<String> names = aliases.value();
                if (names.size() == 1) {
                    loadImportedKey(keystore, names.get(0), generation,
                            storePassword, keyPassword);
                    return;
                }
                new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.patcher_keystore_alias_title)
                        .setItems(names.toArray(new String[0]), (dialog, which) ->
                                loadImportedKey(keystore, names.get(which), generation,
                                        storePassword, keyPassword))
                        .setOnCancelListener(dialog -> {
                            Arrays.fill(storePassword, '\0');
                            Arrays.fill(keyPassword, '\0');
                        })
                        .show();
            });
        });
    }

    private void loadImportedKey(File keystore, String alias, int generation,
                                 char[] storePassword, char[] keyPassword) {
        AppExecutors.get().background(() -> {
            Result<SigningKeys.Loaded> loaded;
            try {
                loaded = SigningKeys.loadExternal(keystore, storePassword, alias, keyPassword);
            } finally {
                Arrays.fill(storePassword, '\0');
                Arrays.fill(keyPassword, '\0');
            }
            AppExecutors.get().main(() -> {
                if (generation != signingGeneration) {
                    return;
                }
                if (!loaded.isOk()) {
                    Dialogs.showError(this, getString(R.string.patcher_failed),
                            loaded.errorCode() + ": " + loaded.errorMessage());
                    return;
                }
                signingKey = loaded.value();
                plan = null;
                patchButton.setEnabled(false);
                signingStatus.setText(getString(R.string.patcher_signing_external_status,
                        signingKey.alias, signingKey.fingerprint));
                updatePlanButton();
            });
        });
    }

    /** Отчёт последнего патча сохраняется для экрана доступов (§15.2, diff manifest). */
    private void saveLastPatchReport(PatchOutcome outcome) {
        try {
            java.nio.file.Files.write(
                    new File(app().storageRoot(), AccessActivity.LAST_PATCH_DIFF_FILE).toPath(),
                    outcome.toReportText().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (IOException e) {
            // Отчёт не критичен для результата патча: экран доступов покажет пустое состояние.
        }
    }

    /**
     * §16.1: после успешного патча предлагается комплектный модуль региона.
     * Установка выполняется обычным порядком — модуль ставится выключенным.
     */
    private void offerBundledRegionModule() {
        List<String> bundled = dev.moduled.manager.BundledModules.list(this);
        String region = null;
        for (String asset : bundled) {
            if (asset.contains("region")) {
                region = asset;
                break;
            }
        }
        if (region == null) {
            return;
        }
        final String assetName = region;
        Dialogs.confirmWithConsequences(this,
                getString(R.string.modules_install_bundled),
                getString(R.string.modules_bundled_offer_region),
                "модуль региона подменяет региональные параметры только на уровне "
                        + "приложения и не меняет IP, SIM, GPS и регион аккаунта (§16.4)",
                getString(R.string.catalog_install),
                () -> AppExecutors.get().background(() -> {
                    Result<dev.moduled.manager.storage.InstallOutcome> installed =
                            dev.moduled.manager.BundledModules.install(this, app(), assetName);
                    AppExecutors.get().main(() -> {
                        if (!installed.isOk()) {
                            Dialogs.showError(this, getString(R.string.state_error),
                                    installed.errorCode() + ": " + installed.errorMessage());
                        }
                    });
                }));
    }

    /**
     * Каталог публикации (§20.4): готовые артефакты — в
     * {@code /storage/emulated/0/tmoduled}. Если общего хранилища нет
     * (ограничения ОС), используется каталог внешнего хранилища приложения,
     * а путь честно показывается в отчёте.
     */
    private File publicOutputDir() {
        File shared = new File(Environment.getExternalStorageDirectory(), "tmoduled");
        if (shared.isDirectory() || shared.mkdirs()) {
            return shared;
        }
        File fallback = getExternalFilesDir("tmoduled");
        return fallback != null ? fallback : new File(app().storageRoot(), "out");
    }
}
