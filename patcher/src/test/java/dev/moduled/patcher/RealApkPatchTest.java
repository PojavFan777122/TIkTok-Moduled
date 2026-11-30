package dev.moduled.patcher;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import dev.moduled.core.Result;
import dev.moduled.patcher.xml.BinaryXmlReader;
import dev.moduled.patcher.xml.XmlElement;
import java.io.File;
import java.nio.file.Files;
import java.util.Collections;
import java.util.zip.ZipFile;
import org.jf.dexlib2.Opcodes;
import org.jf.dexlib2.dexbacked.DexBackedDexFile;
import org.jf.dexlib2.iface.ClassDef;
import org.jf.dexlib2.iface.Method;
import org.jf.dexlib2.iface.instruction.Instruction;
import org.jf.dexlib2.iface.instruction.ReferenceInstruction;
import org.junit.Test;

/** Optional static acceptance against a supplied APK; this does not execute ART hooks. */
public class RealApkPatchTest {
    @Test public void patchesAndRepatchesRealApkWithoutDuplicatingBootstrap() throws Exception {
        String inputPath = System.getenv("TMODULED_VERIFY_APK");
        String payloadPath = System.getenv("TMODULED_VERIFY_PAYLOAD");
        String outputPath = System.getenv("TMODULED_VERIFY_OUTPUT");
        assumeTrue("Set TMODULED_VERIFY_APK, TMODULED_VERIFY_PAYLOAD and TMODULED_VERIFY_OUTPUT",
                inputPath != null && payloadPath != null && outputPath != null);
        File input = new File(inputPath);
        File payloadDir = new File(payloadPath);
        File output = new File(outputPath);
        Files.createDirectories(output.toPath());
        RuntimePayload payload = RuntimePayload.builder()
                .dex(new File(payloadDir, "runtime-classes.dex"))
                .nativeLibrary("arm64-v8a", new File(payloadDir, "native/arm64-v8a/libtmoduled-hook.so"))
                .adapterName("tiktok-generic").build();
        PatcherEngine engine = new PatcherEngine(payload, new File(output, "work"));
        Result<ApkAnalysis> original = ApkAnalyzer.analyze(input);
        assertTrue(original.errorMessage(), original.isOk());
        assertFalse("Restart requires a launcher Activity or alias", original.value().launcherActivities.isEmpty());
        String sourceHash = original.value().sha256;
        File current = input;
        String expectedApplication = null;
        String expectedRuntimeDex = null;
        String expectedHostDex = null;
        int expectedDexCount = -1;
        int expectedBootstrapCalls = -1;
        for (int pass = 1; pass <= 2; pass++) {
            Result<PatchPlan> planned = engine.plan(current, null,
                    Collections.singletonList(AbiSupport.ARM64_V8A), null, null, null);
            assertTrue(planned.errorMessage(), planned.isOk());
            PatchPlan plan = planned.value();
            assertTrue(plan.toText(), plan.canProceed());
            assertEquals(EntryPointAnalysis.Strategy.INJECT_EXISTING_APPLICATION, plan.entryPoint.strategy);
            if (expectedApplication == null) expectedApplication = plan.entryPoint.originalApplicationName;
            assertEquals(expectedApplication, plan.entryPoint.originalApplicationName);
            Result<PatchOutcome> patched = engine.patch(plan, current, new File(output, "keys"),
                    SigningKeys.DEFAULT_ALIAS, pass == 1 ? "tiktok-fixed.apk" : "tiktok-repatched.apk", output);
            assertTrue(patched.errorCode() + ": " + patched.errorMessage(), patched.isOk());
            assertTrue(patched.value().toReportText(), patched.value().succeeded());
            Files.writeString(new File(output, "patch-pass-" + pass + ".txt").toPath(),
                    patched.value().toReportText());
            current = patched.value().output;
            ApkAnalysis analysis = ApkAnalyzer.analyze(current).value();
            assertEquals(original.value().packageId, analysis.packageId);
            assertEquals(original.value().versionCode, analysis.versionCode);
            assertEquals(expectedApplication, analysis.applicationName);
            assertEquals(original.value().providerAuthorities, analysis.providerAuthorities);
            assertEquals(original.value().launcherActivities, analysis.launcherActivities);
            if (expectedRuntimeDex == null) {
                expectedRuntimeDex = plan.runtimeDexEntry;
                expectedDexCount = analysis.dexEntries.size();
            }
            assertEquals(expectedRuntimeDex, plan.runtimeDexEntry);
            assertEquals(expectedDexCount, analysis.dexEntries.size());
            int hostClasses = 0;
            int runtimeClasses = 0;
            int calls = 0;
            String hostDex = null;
            try (ZipFile zip = new ZipFile(current)) {
                byte[] manifest = zip.getInputStream(zip.getEntry("AndroidManifest.xml")).readAllBytes();
                XmlElement root = BinaryXmlReader.parse(manifest).value().root;
                XmlElement app = root.firstChild("application");
                assertEquals(originalFactory(input), app.stringAttribute("appComponentFactory"));
                boolean managerVisible = false;
                for (XmlElement queries : root.childrenNamed("queries")) {
                    for (XmlElement pkg : queries.childrenNamed("package")) {
                        managerVisible |= "dev.moduled.manager".equals(pkg.stringAttribute("name"));
                    }
                }
                assertTrue("Android must be able to discover the manager bridge", managerVisible);
                int restartActivities = 0;
                for (XmlElement activity : app.childrenNamed("activity")) {
                    if (!ManifestEditor.RESTART_TRAMPOLINE.equals(activity.stringAttribute("name"))) continue;
                    restartActivities++;
                    assertEquals(":tmoduled_restart", activity.stringAttribute("process"));
                    assertEquals("false", activity.stringAttribute("exported"));
                    assertEquals(analysis.packageId + ".tmoduled.restart", activity.stringAttribute("taskAffinity"));
                }
                assertEquals(1, restartActivities);
                dev.moduled.patcher.xml.BinaryXmlWriter writer =
                        dev.moduled.patcher.xml.BinaryXmlWriter.read(manifest).value();
                assertEquals("taskAffinity", writer.stringAt(writer.attributeStringIndex(0x01010012)));
                for (String entry : analysis.dexEntries) {
                    byte[] bytes = zip.getInputStream(zip.getEntry(entry)).readAllBytes();
                    for (ClassDef cls : new DexBackedDexFile(Opcodes.getDefault(), bytes).getClasses()) {
                        if (ApplicationDexEditor.ENTRY_CLASS.equals(cls.getType())) runtimeClasses++;
                        if (!("L" + expectedApplication.replace('.', '/') + ";").equals(cls.getType())) continue;
                        hostClasses++;
                        hostDex = entry;
                        for (Method method : cls.getMethods()) {
                            if (method.getImplementation() == null) continue;
                            for (Instruction instruction : method.getImplementation().getInstructions()) {
                                if (instruction instanceof ReferenceInstruction && ((ReferenceInstruction) instruction)
                                        .getReference().toString().contains(ApplicationDexEditor.ENTRY_CLASS)) calls++;
                            }
                        }
                    }
                }
            }
            assertEquals(1, hostClasses);
            assertEquals(1, runtimeClasses);
            assertTrue("Host attachBaseContext must invoke bootstrap", calls > 0);
            if (expectedBootstrapCalls < 0) expectedBootstrapCalls = calls;
            assertEquals("Repatch must preserve the number of bootstrap calls", expectedBootstrapCalls, calls);
            if (expectedHostDex == null) expectedHostDex = hostDex;
            assertEquals(expectedHostDex, hostDex);
            System.out.println("Pass " + pass + ": " + current + "; host=" + hostDex
                    + "; runtime=" + plan.runtimeDexEntry + "; bootstrap calls=" + calls);
        }
        assertEquals("Source APK must be unchanged", sourceHash, ApkAnalyzer.analyze(input).value().sha256);
    }

    private String originalFactory(File input) throws Exception {
        try (ZipFile zip = new ZipFile(input)) {
            return BinaryXmlReader.parse(zip.getInputStream(zip.getEntry("AndroidManifest.xml"))
                    .readAllBytes()).value().root.firstChild("application").stringAttribute("appComponentFactory");
        }
    }
}
