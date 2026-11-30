package dev.moduled.patcher;

import static org.junit.Assert.*;
import java.util.Arrays;
import java.util.Collections;
import org.jf.dexlib2.AccessFlags;
import org.jf.dexlib2.Opcode;
import org.jf.dexlib2.Opcodes;
import org.jf.dexlib2.dexbacked.DexBackedDexFile;
import org.jf.dexlib2.iface.Method;
import org.jf.dexlib2.iface.instruction.Instruction;
import org.jf.dexlib2.iface.instruction.ReferenceInstruction;
import org.jf.dexlib2.immutable.*;
import org.jf.dexlib2.immutable.instruction.*;
import org.jf.dexlib2.immutable.reference.ImmutableMethodReference;
import org.jf.dexlib2.writer.io.MemoryDataStore;
import org.jf.dexlib2.writer.pool.DexPool;
import org.junit.Test;

public class ApplicationDexEditorTest {
    static final String APP = "com.example.host.HostApplication";
    static final String TYPE = "Lcom/example/host/HostApplication;";

    static byte[] hostDex(boolean ownAttach) throws Exception {
        return hostDex(ownAttach, false);
    }

    static byte[] hostDex(boolean ownAttach, boolean multipleReturns) throws Exception {
        ImmutableMethod constructor = new ImmutableMethod(TYPE, "<init>", null, "V",
                AccessFlags.PUBLIC.getValue() | AccessFlags.CONSTRUCTOR.getValue(), null, null,
                new ImmutableMethodImplementation(1, Arrays.asList(
                        new ImmutableInstruction3rc(Opcode.INVOKE_DIRECT_RANGE, 0, 1,
                                new ImmutableMethodReference("Landroid/app/Application;", "<init>", null, "V")),
                        new ImmutableInstruction10x(Opcode.RETURN_VOID)), null, null));
        java.util.List<Instruction> attachBody = new java.util.ArrayList<>();
        attachBody.add(new ImmutableInstruction3rc(Opcode.INVOKE_SUPER_RANGE, 0, 2,
                new ImmutableMethodReference("Landroid/app/Application;", "attachBaseContext",
                        Collections.singletonList("Landroid/content/Context;"), "V")));
        if (multipleReturns) {
            attachBody.add(new ImmutableInstruction21t(Opcode.IF_EQZ, 1, 3));
            attachBody.add(new ImmutableInstruction10x(Opcode.RETURN_VOID));
        }
        attachBody.add(new ImmutableInstruction10x(Opcode.RETURN_VOID));
        ImmutableMethod attach = new ImmutableMethod(TYPE, "attachBaseContext",
                Collections.singletonList(new ImmutableMethodParameter("Landroid/content/Context;", null, null)),
                "V", AccessFlags.PROTECTED.getValue(), null, null,
                new ImmutableMethodImplementation(2, attachBody, null, null));
        DexPool pool = new DexPool(Opcodes.getDefault());
        pool.internClass(new ImmutableClassDef(TYPE, AccessFlags.PUBLIC.getValue(),
                "Landroid/app/Application;", null, null, null, null,
                ownAttach ? Arrays.asList(constructor, attach) : Collections.singletonList(constructor)));
        MemoryDataStore store = new MemoryDataStore();
        pool.writeTo(store);
        return store.getData();
    }

    @Test public void preservesApplicationAndInjectsBothInheritedAndOwnAttach() throws Exception {
        for (boolean ownAttach : new boolean[] {false, true}) {
            dev.moduled.core.Result<byte[]> result = ApplicationDexEditor.instrument(hostDex(ownAttach), APP);
            assertTrue(result.errorMessage(), result.isOk());
            byte[] bytes = result.value();
            DexBackedDexFile dex = new DexBackedDexFile(Opcodes.getDefault(), bytes);
            assertEquals(TYPE, dex.getClasses().iterator().next().getType());
            assertEquals("Landroid/app/Application;", dex.getClasses().iterator().next().getSuperclass());
            assertEquals(1, bootstrapCalls(bytes));
            byte[] repatched = ApplicationDexEditor.instrument(bytes, APP).value();
            assertEquals("Repatch must not run bootstrap twice", 1, bootstrapCalls(repatched));
        }
    }

    @Test public void missingApplicationIsNotInvented() throws Exception {
        assertNull(ApplicationDexEditor.instrument(hostDex(false), "com.example.Missing").value());
    }

    @Test public void invalidDexIsRejected() {
        assertFalse(ApplicationDexEditor.instrument(new byte[128], APP).isOk());
    }

    @Test public void branchesToReturnCannotSkipBootstrapAndSuperCallIsPreserved() throws Exception {
        byte[] bytes = ApplicationDexEditor.instrument(hostDex(true, true), APP).value();
        assertEquals(2, bootstrapCalls(bytes));
        assertEquals(2, bootstrapCalls(ApplicationDexEditor.instrument(bytes, APP).value()));
        for (Method method : new DexBackedDexFile(Opcodes.getDefault(), bytes).getClasses().iterator().next().getMethods()) {
            if (!method.getName().equals("attachBaseContext")) continue;
            java.util.Map<Integer, Instruction> byAddress = new java.util.LinkedHashMap<>();
            int address = 0;
            Instruction previous = null;
            int superCalls = 0;
            for (Instruction instruction : method.getImplementation().getInstructions()) {
                byAddress.put(address, instruction);
                address += instruction.getCodeUnits();
                if (instruction.getOpcode() == Opcode.INVOKE_SUPER_RANGE) superCalls++;
                if (instruction.getOpcode() == Opcode.RETURN_VOID) {
                    assertNotNull(previous);
                    assertEquals(Opcode.INVOKE_STATIC_RANGE, previous.getOpcode());
                    assertTrue(((ReferenceInstruction) previous).getReference().toString()
                            .contains(ApplicationDexEditor.ENTRY_CLASS));
                }
                previous = instruction;
            }
            assertEquals(1, superCalls);
            for (java.util.Map.Entry<Integer, Instruction> entry : byAddress.entrySet()) {
                if (entry.getValue().getOpcode() == Opcode.IF_EQZ) {
                    int target = entry.getKey() + ((org.jf.dexlib2.iface.instruction.OffsetInstruction)
                            entry.getValue()).getCodeOffset();
                    assertEquals(Opcode.INVOKE_STATIC_RANGE, byAddress.get(target).getOpcode());
                }
            }
        }
    }

    @Test public void sharedPcDebugTailDoesNotExpandShortMethodsAndReachableLinesSurvive() throws Exception {
        org.jf.dexlib2.iface.ClassDef original = new DexBackedDexFile(Opcodes.getDefault(), hostDex(true))
                .getClasses().iterator().next();
        java.util.List<org.jf.dexlib2.iface.debug.DebugItem> sharedDebug = new java.util.ArrayList<>();
        for (int i = 0; i < 8192; i++) {
            sharedDebug.add(new org.jf.dexlib2.immutable.debug.ImmutableLineNumber(i, 100 + i));
        }
        java.util.List<Method> methods = new java.util.ArrayList<>();
        for (Method method : original.getMethods()) {
            org.jf.dexlib2.iface.MethodImplementation body = method.getImplementation();
            methods.add(new ImmutableMethod(method.getDefiningClass(), method.getName(), method.getParameters(),
                    method.getReturnType(), method.getAccessFlags(), method.getAnnotations(),
                    method.getHiddenApiRestrictions(), new ImmutableMethodImplementation(body.getRegisterCount(),
                            body.getInstructions(), body.getTryBlocks(), sharedDebug)));
        }
        DexPool pool = new DexPool(Opcodes.getDefault());
        pool.internClass(new ImmutableClassDef(TYPE, original.getAccessFlags(), original.getSuperclass(),
                original.getInterfaces(), original.getSourceFile(), original.getAnnotations(), original.getFields(), methods));
        MemoryDataStore store = new MemoryDataStore();
        pool.writeTo(store);
        dev.moduled.core.Result<byte[]> result = ApplicationDexEditor.instrument(store.getData(), APP);
        assertTrue(result.errorMessage(), result.isOk());
        assertTrue("Unused debug tails must not be expanded", result.value().length < store.getSize() / 2);
        assertEquals(1, bootstrapCalls(result.value()));
        for (Method method : new DexBackedDexFile(Opcodes.getDefault(), result.value())
                .getClasses().iterator().next().getMethods()) {
            int codeSize = 0;
            for (Instruction instruction : method.getImplementation().getInstructions()) codeSize += instruction.getCodeUnits();
            int count = 0;
            for (org.jf.dexlib2.iface.debug.DebugItem item : method.getImplementation().getDebugItems()) {
                assertTrue(item.getCodeAddress() <= codeSize);
                org.jf.dexlib2.iface.debug.LineNumber line = (org.jf.dexlib2.iface.debug.LineNumber) item;
                assertEquals(100 + count, line.getLineNumber());
                count++;
            }
            assertEquals("All original reachable lines, including end-of-code, survive", 5, count);
        }
    }

    private int bootstrapCalls(byte[] bytes) {
        int count = 0;
        for (Method method : new DexBackedDexFile(Opcodes.getDefault(), bytes).getClasses().iterator().next().getMethods()) {
            if (method.getImplementation() == null) continue;
            for (Instruction instruction : method.getImplementation().getInstructions()) {
                if (instruction instanceof ReferenceInstruction && ((ReferenceInstruction) instruction).getReference()
                        .toString().contains(ApplicationDexEditor.ENTRY_CLASS)) count++;
            }
        }
        return count;
    }
}
