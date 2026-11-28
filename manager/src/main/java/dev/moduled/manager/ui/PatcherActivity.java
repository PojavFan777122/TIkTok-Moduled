package dev.moduled.manager.ui;

import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputLayout;
import dev.moduled.core.Hashing;
import dev.moduled.core.Limits;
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
    private MaterialCheckBox abiArm64;
    private MaterialCheckBox abiArmV7;
    private MaterialCheckBox abiX86_64;
    private MaterialButton planButton;
    private MaterialButton patchButton;
    private TextView signingStatus;
    private TextView runningStatus;

    private ReportSection analysisReport;
    private ReportSection planReport;
    private ReportSection outcomeReport;
    private ReportSection errorReport;

    private File selectedApk;
    private ApkAnalysis analysis;
    private PatchPlan plan;
    private File payloadDex;
    private File payloadNativeRoot;
    private SigningKeys.Loaded signingKey;
    private volatile int signingGeneration;
    private volatile int apkSelectionGeneration;
    private volatile int planGeneration;
    private boolean screenDestroyed;

    @Override
    protected void onCreateScreen(Bundle savedInstanceState) {
        toolbar.setTitle(R.string.screen_patcher);
        column = scrollContent();

        LinearLayout apkSection = addPatcherSection(
                getString(R.string.patcher_section_apk));
        TextView originalNote = body(getString(R.string.patcher_original_untouched));
        originalNote.setTextColor(themeColor(
                com.google.android.material.R.attr.colorOnSurfaceVariant));
        apkSection.addView(originalNote);
        TextView apkFormatNote = body(getString(R.string.patcher_apk_format_note));
        apkFormatNote.setTextColor(themeColor(
                com.google.android.material.R.attr.colorOnSurfaceVariant));
        apkSection.addView(apkFormatNote);
        MaterialButton pickApkButton = patcherOutlinedButton(
                getString(R.string.patcher_pick_apk), v -> pickApk());
        apkSection.addView(pickApkButton);

        LinearLayout settingsSection = addPatcherSection(
                getString(R.string.patcher_section_settings));
        TextView settingsNote = body(getString(R.string.patcher_settings_note));
        settingsNote.setTextColor(themeColor(
                com.google.android.material.R.attr.colorOnSurfaceVariant));
        settingsSection.addView(settingsNote);
        abiArm64 = checkBox("arm64-v8a", true);
        abiArmV7 = checkBox("armeabi-v7a", false);
        abiX86_64 = checkBox("x86_64", false);
        settingsSection.addView(abiArm64);
        settingsSection.addView(abiArmV7);
        settingsSection.addView(abiX86_64);

        planButton = patcherOutlinedButton(getString(R.string.patcher_plan), v -> buildPlan());
        planButton.setEnabled(false);
        settingsSection.addView(planButton);

        LinearLayout signingSection = addPatcherSection(
                getString(R.string.patcher_section_signing));
        signingStatus = body(getString(R.string.patcher_signing_loading));
        signingStatus.setTextColor(themeColor(
                com.google.android.material.R.attr.colorOnSurface));
        signingStatus.setContentDescription(
                getString(R.string.patcher_signing_status_content_description));
        signingSection.addView(signingStatus);
        TextView signingNote = body(getString(R.string.patcher_signature_note));
        signingNote.setTextColor(themeColor(
                com.google.android.material.R.attr.colorOnSurfaceVariant));
        signingSection.addView(signingNote);
        signingSection.addView(patcherTextButton(
                getString(R.string.patcher_signing_import), v -> pickSigningKeystore()));

        patchButton = patcherFilledButton(getString(R.string.patcher_run), v -> confirmAndPatch());
        patchButton.setEnabled(false);
        signingSection.addView(patchButton);

        TextView outputNote = body(getString(R.string.patcher_output_note));
        outputNote.setTextColor(themeColor(
                com.google.android.material.R.attr.colorOnSurfaceVariant));
        signingSection.addView(outputNote);

        initializeDefaultSigningKey();
        AppExecutors.get().background(this::preparePayload);
    }

    @Override
    protected void onDestroy() {
        screenDestroyed = true;
        signingGeneration++;
        apkSelectionGeneration++;
        planGeneration++;
        super.onDestroy();
    }

    private boolean isScreenActive() {
        return !screenDestroyed && !isFinishing() && !isDestroyed();
    }

    private MaterialCheckBox checkBox(String label, boolean checked) {
        MaterialCheckBox box = new MaterialCheckBox(new ContextThemeWrapper(this,
                R.style.ThemeOverlay_Moduled_Patcher_CheckBox));
        box.setText(label);
        box.setChecked(checked);
        box.setUseMaterialThemeColors(true);
        box.setMinHeight(dp(48));
        box.setContentDescription(getString(R.string.patcher_abi_title) + ": " + label);
        return box;
    }

    private LinearLayout addPatcherSection(String heading) {
        MaterialCardView card = new MaterialCardView(this);
        card.setCardBackgroundColor(themeColor(
                com.google.android.material.R.attr.colorSurfaceContainerLow));
        card.setStrokeColor(themeColor(
                com.google.android.material.R.attr.colorOutlineVariant));
        card.setStrokeWidth(dp(1));
        card.setRadius(dp(12));
        card.setCardElevation(0);
        card.setUseCompatPadding(false);
        card.setContentPadding(dp(16), dp(12), dp(16), dp(12));

        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        TextView sectionTitle = title(heading);
        sectionTitle.setPadding(0, 0, 0, dp(8));
        section.addView(sectionTitle);
        card.addView(section, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardParams.bottomMargin = dp(12);
        column.addView(card, cardParams);
        return section;
    }

    private MaterialButton patcherFilledButton(String text, View.OnClickListener onClick) {
        return patcherButton(R.style.ThemeOverlay_Moduled_Button_Filled, text, onClick);
    }

    private MaterialButton patcherOutlinedButton(String text, View.OnClickListener onClick) {
        return patcherButton(R.style.ThemeOverlay_Moduled_Button_Outlined, text, onClick);
    }

    private MaterialButton patcherTextButton(String text, View.OnClickListener onClick) {
        return patcherButton(R.style.ThemeOverlay_Moduled_Button_Text, text, onClick);
    }

    private MaterialButton patcherButton(int themeOverlay, String text,
                                         View.OnClickListener onClick) {
        ContextThemeWrapper context = new ContextThemeWrapper(this, themeOverlay);
        MaterialButton button = new MaterialButton(context, null,
                com.google.android.material.R.attr.materialButtonStyle);
        button.setText(text);
        button.setAllCaps(false);
        button.setMinHeight(dp(52));
        button.setOnClickListener(onClick);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(8);
        button.setLayoutParams(params);
        return button;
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
            if (!isScreenActive()) {
                return;
            }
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
        selectedApk = null;
        analysis = null;
        plan = null;
        final int generation = ++apkSelectionGeneration;
        planGeneration++;
        clearReportSections();
        hideRunningStatus();
        patchButton.setEnabled(false);
        updatePlanButton();
        AppExecutors.get().background(() -> {
            File work = new File(app().storageRoot(), "patcher-input");
            if (!work.isDirectory() && !work.mkdirs()) {
                AppExecutors.get().main(() -> {
                    if (isScreenActive() && generation == apkSelectionGeneration) {
                        showPatcherError("WORKSPACE", "Нет рабочего каталога");
                    }
                });
                return;
            }
            File partial = null;
            File copy = null;
            try {
                partial = File.createTempFile("input-", ".apk.part", work);
                String partialName = partial.getName();
                copy = new File(work, partialName.substring(0,
                        partialName.length() - ".part".length()));
                copyUri(uri, partial, Limits.MAX_APK_FILE_BYTES);
                if (!partial.renameTo(copy)) {
                    throw new IOException("Не удалось завершить копирование APK "
                            + "во внутреннее хранилище");
                }
            } catch (IOException e) {
                if (partial != null) {
                    //noinspection ResultOfMethodCallIgnored
                    partial.delete();
                }
                if (copy != null) {
                    //noinspection ResultOfMethodCallIgnored
                    copy.delete();
                }
                AppExecutors.get().main(() -> {
                    if (isScreenActive() && generation == apkSelectionGeneration) {
                        showPatcherError("READ_APK",
                                "Не удалось прочитать файл: " + e.getMessage());
                    }
                });
                return;
            }
            Result<ApkAnalysis> analyzed = ApkAnalyzer.analyze(copy);
            File copiedApk = copy;
            AppExecutors.get().main(() -> {
                if (!isScreenActive() || generation != apkSelectionGeneration) {
                    //noinspection ResultOfMethodCallIgnored
                    copiedApk.delete();
                    return;
                }
                if (!analyzed.isOk()) {
                    //noinspection ResultOfMethodCallIgnored
                    copiedApk.delete();
                    showPatcherError(analyzed.errorCode(), analyzed.errorMessage());
                    return;
                }
                selectedApk = copiedApk;
                analysis = analyzed.value();
                plan = null;
                patchButton.setEnabled(false);
                updatePlanButton();
                analysisReport = addReport(
                        getString(R.string.patcher_report_analysis_title),
                        analysis.toReportText(), "analysis");
            });
        });
    }

    /** Copies a selected document and rejects providers that silently truncate it. */
    private void copyUri(Uri uri, File target, long maxBytes) throws IOException {
        long expectedSize = queryDocumentSize(uri);
        if (expectedSize > maxBytes) {
            throw new IOException("Файл больше допустимого размера " + maxBytes
                    + " байт (источник сообщает " + expectedSize + " байт)");
        }
        InputStream source;
        try {
            source = getContentResolver().openInputStream(uri);
        } catch (RuntimeException e) {
            throw new IOException("Нет доступа к выбранному документу: "
                    + e.getMessage(), e);
        }
        if (source == null) {
            throw new IOException("content resolver вернул null");
        }
        try (InputStream in = source; OutputStream out = new FileOutputStream(target)) {
            DocumentCopySupport.copy(in, out, expectedSize, maxBytes);
        } catch (RuntimeException e) {
            throw new IOException("Ошибка чтения выбранного документа: "
                    + e.getMessage(), e);
        }
    }

    /** Returns -1 when a document provider does not publish a reliable size. */
    private long queryDocumentSize(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri,
                new String[] {OpenableColumns.SIZE}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (index >= 0 && !cursor.isNull(index)) {
                    return cursor.getLong(index);
                }
            }
        } catch (RuntimeException ignored) {
            // Some cloud/document providers do not support metadata queries.
        }
        return -1;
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
        removeReport(planReport);
        planReport = null;
        removeReport(errorReport);
        errorReport = null;
        patchButton.setEnabled(false);
        planButton.setEnabled(false);
        final int generation = ++planGeneration;
        AppExecutors.get().background(() -> {
            PatcherEngine engine = new PatcherEngine(payload(),
                    new File(app().storageRoot(), "patcher-work"));
            Result<PatchPlan> planned = engine.plan(selectedApk, profileFor(analysis), abis,
                    null, selectedSigningKey.fingerprint, null);
            AppExecutors.get().main(() -> {
                if (!isScreenActive() || generation != planGeneration) {
                    return;
                }
                if (!planned.isOk()) {
                    updatePlanButton();
                    showPatcherError(planned.errorCode(), planned.errorMessage());
                    return;
                }
                plan = planned.value();
                planReport = addReport(getString(R.string.patcher_report_plan_title),
                        plan.toText(), "plan");
                patchButton.setEnabled(plan.canProceed());
                updatePlanButton();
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
            showPatcherError("SIGNING", getString(R.string.patcher_signing_missing));
            return;
        }
        patchButton.setEnabled(false);
        planButton.setEnabled(false);
        removeReport(outcomeReport);
        outcomeReport = null;
        removeReport(errorReport);
        errorReport = null;
        showRunningStatus();
        AppExecutors.get().background(() -> {
            PatcherEngine engine = new PatcherEngine(payload(),
                    new File(app().storageRoot(), "patcher-work"));
            File publicDir = publicOutputDir();
            String outputName = analysis.packageId + "-tmoduled-v"
                    + analysis.versionName + ".apk";
            Result<PatchOutcome> patched = engine.patch(plan, selectedApk, selectedSigningKey,
                    outputName, publicDir);
            AppExecutors.get().main(() -> {
                if (!isScreenActive()) {
                    return;
                }
                planButton.setEnabled(true);
                hideRunningStatus();
                if (!patched.isOk()) {
                    showPatcherError(patched.errorCode(), patched.errorMessage());
                    return;
                }
                PatchOutcome outcome = patched.value();
                saveLastPatchReport(outcome);
                patchButton.setEnabled(false);
                String resultTitle = outcome.succeeded()
                        ? getString(R.string.patcher_done, outputName)
                        : getString(R.string.patcher_failed);
                outcomeReport = addReport(resultTitle, outcome.toReportText(), "patch-report");
                if (!outcome.succeeded()) {
                    showPatcherError("VERIFY", String.join("\n", outcome.blockers));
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
                if (!isScreenActive() || generation != signingGeneration || signingKey != null) {
                    return;
                }
                if (!result.isOk()) {
                    signingStatus.setText(R.string.patcher_signing_unavailable);
                    updatePlanButton();
                    showPatcherError(result.errorCode(), result.errorMessage());
                    return;
                }
                signingKey = result.value();
                signingStatus.setText(R.string.patcher_signing_ready_default);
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
        planGeneration++;
        signingKey = null;
        plan = null;
        removeReport(planReport);
        planReport = null;
        removeReport(errorReport);
        errorReport = null;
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
            showPatcherError("KEYSTORE_PICKER", e.getMessage());
        }
    }

    private void importSigningKeystore(Uri uri) {
        final int generation = signingGeneration;
        AppExecutors.get().background(() -> {
            File keyDir = new File(app().storageRoot(), "keys");
            File target = new File(keyDir, "imported-signing-keystore");
            File temporary = null;
            try {
                if (!keyDir.isDirectory() && !keyDir.mkdirs()) {
                    throw new IOException("Не удалось создать внутренний каталог ключей");
                }
                temporary = File.createTempFile("imported-signing-keystore-", ".tmp", keyDir);
                copyUri(uri, temporary, 64L * 1024 * 1024);
                File copiedKeystore = temporary;
                AppExecutors.get().main(() -> {
                    if (!isScreenActive() || generation != signingGeneration) {
                        //noinspection ResultOfMethodCallIgnored
                        copiedKeystore.delete();
                        return;
                    }
                    if (target.isFile() && !target.delete()) {
                        //noinspection ResultOfMethodCallIgnored
                        copiedKeystore.delete();
                        showPatcherError("KEYSTORE_IMPORT",
                                "Не удалось заменить ранее импортированный keystore");
                        return;
                    }
                    if (!copiedKeystore.renameTo(target)) {
                        //noinspection ResultOfMethodCallIgnored
                        copiedKeystore.delete();
                        showPatcherError("KEYSTORE_IMPORT",
                                "Не удалось сохранить keystore во внутреннее хранилище");
                        return;
                    }
                    promptKeystorePasswords(target, generation);
                });
            } catch (IOException e) {
                if (temporary != null) {
                    //noinspection ResultOfMethodCallIgnored
                    temporary.delete();
                }
                AppExecutors.get().main(() -> {
                    if (isScreenActive() && generation == signingGeneration) {
                        showPatcherError("KEYSTORE_IMPORT", e.getMessage());
                    }
                });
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
                if (!isScreenActive() || generation != signingGeneration) {
                    Arrays.fill(storePassword, '\0');
                    Arrays.fill(keyPassword, '\0');
                    return;
                }
                if (!aliases.isOk()) {
                    Arrays.fill(storePassword, '\0');
                    Arrays.fill(keyPassword, '\0');
                    showPatcherError(aliases.errorCode(), aliases.errorMessage());
                    return;
                }
                List<String> names = aliases.value();
                if (names.size() == 1) {
                    loadImportedKey(keystore, names.get(0), generation,
                            storePassword, keyPassword);
                    return;
                }
                String[] safeLabels = new String[names.size()];
                for (int i = 0; i < safeLabels.length; i++) {
                    safeLabels[i] = getString(R.string.patcher_keystore_key_option, i + 1);
                }
                new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.patcher_keystore_key_title)
                        .setItems(safeLabels, (dialog, which) ->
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
                if (!isScreenActive() || generation != signingGeneration) {
                    return;
                }
                if (!loaded.isOk()) {
                    showPatcherError(loaded.errorCode(), loaded.errorMessage());
                    return;
                }
                signingKey = loaded.value();
                plan = null;
                removeReport(planReport);
                planReport = null;
                patchButton.setEnabled(false);
                signingStatus.setText(R.string.patcher_signing_ready_external);
                updatePlanButton();
            });
        });
    }

    private void showRunningStatus() {
        if (runningStatus == null) {
            runningStatus = body(getString(R.string.patcher_running));
            runningStatus.setContentDescription(
                    getString(R.string.patcher_running_content_description));
            column.addView(runningStatus, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            runningStatus.setText(R.string.patcher_running);
            runningStatus.setVisibility(View.VISIBLE);
        }
    }

    private void hideRunningStatus() {
        if (runningStatus != null) {
            column.removeView(runningStatus);
            runningStatus = null;
        }
    }

    private void clearReportSections() {
        removeReport(analysisReport);
        removeReport(planReport);
        removeReport(outcomeReport);
        removeReport(errorReport);
        analysisReport = null;
        planReport = null;
        outcomeReport = null;
        errorReport = null;
    }

    private void removeReport(ReportSection section) {
        if (section != null && section.card.getParent() == column) {
            column.removeView(section.card);
        }
    }

    private ReportSection addReport(String heading, String reportText, String clipboardLabel) {
        String safeReport = redactSensitiveDetail(reportText);
        ReportSection section = new ReportSection(heading, safeReport, clipboardLabel);
        if (clipboardLabel != null) {
            section.copy.setOnClickListener(v ->
                    Clipboard.copyText(this, clipboardLabel, safeReport));
        }
        column.addView(section.card);
        return section;
    }

    /** Shows a short actionable message while keeping technical details behind a disclosure. */
    private void showPatcherError(String code, String detail) {
        String safeDetail = redactSensitiveDetail(detail);
        String technical = code == null || code.isEmpty()
                ? safeDetail : code + (safeDetail.isEmpty() ? "" : ": " + safeDetail);
        Dialogs.showErrorWithDetails(this, getString(R.string.patcher_failed),
                localizedErrorSummary(code), technical);
        removeReport(errorReport);
        errorReport = null;
        if (!technical.isEmpty()) {
            errorReport = addReport(getString(R.string.patcher_error_details_title),
                    technical, null);
        }
    }

    private String localizedErrorSummary(String code) {
        if ("APK_CHANGED".equals(code)) {
            return getString(R.string.patcher_error_apk_changed);
        }
        if ("APK_ENTRY_UNREADABLE".equals(code)
                || "APK_UNSUPPORTED_COMPRESSION".equals(code)) {
            return getString(R.string.patcher_error_apk_entry_unreadable);
        }
        if ("APK_MANIFEST_UNREADABLE".equals(code)
                || "APK_NO_MANIFEST".equals(code)
                || "APK_NO_PACKAGE".equals(code)) {
            return getString(R.string.patcher_error_apk_manifest);
        }
        if (code != null && code.startsWith("APK_")) {
            return getString(R.string.patcher_error_apk_invalid);
        }
        return getString(R.string.patcher_failed);
    }

    private String redactSensitiveDetail(String detail) {
        if (detail == null) {
            return "";
        }
        StringBuilder safe = new StringBuilder(detail.length());
        boolean privateKey = false;
        for (String line : detail.split("\\r?\\n", -1)) {
            String lower = line.toLowerCase(java.util.Locale.ROOT);
            if (lower.contains("-----begin") && lower.contains("private key")) {
                privateKey = true;
                safe.append("[private key hidden]\n");
                continue;
            }
            if (privateKey) {
                if (lower.contains("-----end") && lower.contains("private key")) {
                    privateKey = false;
                }
                continue;
            }
            if (lower.contains("fingerprint") || lower.contains("alias")
                    || lower.contains("certificate") || lower.contains("sha-256")
                    || lower.contains("sha256") || lower.contains("signature")
                    || lower.contains("подпись") || lower.contains("private key")
                    || lower.contains("password") || lower.contains("passwd")
                    || lower.contains("passphrase") || lower.contains("secret")) {
                safe.append("[sensitive signing detail hidden]\n");
            } else {
                safe.append(line).append('\n');
            }
        }
        return safe.toString().trim();
    }

    private final class ReportSection {
        private final MaterialCardView card;
        private final MaterialButton toggle;
        private final TextView details;
        private final MaterialButton copy;
        private final String heading;
        private boolean expanded;

        ReportSection(String heading, String reportText, String clipboardLabel) {
            this.heading = heading;
            card = new MaterialCardView(PatcherActivity.this);
            card.setCardBackgroundColor(themeColor(
                    com.google.android.material.R.attr.colorSurfaceContainerLow));
            card.setStrokeColor(themeColor(
                    com.google.android.material.R.attr.colorOutlineVariant));
            card.setStrokeWidth(dp(1));
            card.setRadius(dp(12));
            card.setCardElevation(0);
            card.setUseCompatPadding(false);
            card.setContentPadding(dp(8), dp(4), dp(8), dp(8));

            LinearLayout inner = new LinearLayout(PatcherActivity.this);
            inner.setOrientation(LinearLayout.VERTICAL);

            toggle = patcherTextButton("", v -> setExpanded(!expanded));
            toggle.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            toggle.setMinHeight(dp(52));
            toggle.setInsetTop(0);
            toggle.setInsetBottom(0);
            toggle.setTextAppearance(R.style.TextAppearance_Moduled_CardTitle);
            toggle.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface));
            inner.addView(toggle, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            details = mono(reportText == null ? "" : reportText);
            details.setContentDescription(getString(
                    R.string.patcher_report_content_description));
            details.setPadding(dp(8), dp(12), dp(8), dp(4));
            details.setVisibility(View.GONE);
            inner.addView(details, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            copy = clipboardLabel == null ? null
                    : patcherTextButton(getString(R.string.patcher_copy_report),
                    v -> Clipboard.copyText(PatcherActivity.this, clipboardLabel, reportText));
            if (copy != null) {
                copy.setContentDescription(getString(
                        R.string.patcher_report_copy_description, heading));
                copy.setVisibility(View.GONE);
                inner.addView(copy);
            }

            card.addView(inner, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.bottomMargin = dp(10);
            card.setLayoutParams(params);
            setExpanded(false);
        }

        private void setExpanded(boolean expanded) {
            this.expanded = expanded;
            details.setVisibility(expanded ? View.VISIBLE : View.GONE);
            if (copy != null) {
                copy.setVisibility(expanded ? View.VISIBLE : View.GONE);
            }
            toggle.setSelected(expanded);
            toggle.setText(getString(expanded
                    ? R.string.patcher_report_header_expanded
                    : R.string.patcher_report_header_collapsed, heading));
            toggle.setContentDescription(getString(expanded
                    ? R.string.patcher_report_collapse_description
                    : R.string.patcher_report_expand_description, heading));
        }
    }

    /** Отчёт последнего патча сохраняется для экрана доступов (§15.2, diff manifest). */
    private void saveLastPatchReport(PatchOutcome outcome) {
        try {
            java.nio.file.Files.write(
                    new File(app().storageRoot(), AccessActivity.LAST_PATCH_DIFF_FILE).toPath(),
                    redactSensitiveDetail(outcome.toReportText())
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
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
