package dev.moduled.patcher;

import dev.moduled.core.Result;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import org.jf.dexlib2.AccessFlags;
import org.jf.dexlib2.Opcode;
import org.jf.dexlib2.Opcodes;
import org.jf.dexlib2.builder.MutableMethodImplementation;
import org.jf.dexlib2.builder.instruction.BuilderInstruction3rc;
import org.jf.dexlib2.builder.instruction.BuilderInstruction10x;
import org.jf.dexlib2.dexbacked.DexBackedDexFile;
import org.jf.dexlib2.iface.ClassDef;
import org.jf.dexlib2.iface.Method;
import org.jf.dexlib2.iface.MethodImplementation;
import org.jf.dexlib2.iface.debug.DebugItem;
import org.jf.dexlib2.iface.instruction.Instruction;
import org.jf.dexlib2.iface.instruction.ReferenceInstruction;
import org.jf.dexlib2.immutable.ImmutableClassDef;
import org.jf.dexlib2.immutable.ImmutableMethod;
import org.jf.dexlib2.immutable.ImmutableMethodImplementation;
import org.jf.dexlib2.immutable.ImmutableMethodParameter;
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction10x;
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction3rc;
import org.jf.dexlib2.immutable.reference.ImmutableMethodReference;
import org.jf.dexlib2.rewriter.DexRewriter;
import org.jf.dexlib2.rewriter.Rewriter;
import org.jf.dexlib2.rewriter.RewriterModule;
import org.jf.dexlib2.rewriter.Rewriters;
import org.jf.dexlib2.writer.io.MemoryDataStore;
import org.jf.dexlib2.writer.pool.DexPool;

/** Instruments the actual host Application, preserving its identity and lifecycle. */
public final class ApplicationDexEditor {
    public static final String ENTRY_CLASS = "Ldev/moduled/runtime/RuntimeEntryPoint;";
    private static final ImmutableMethodReference INIT = new ImmutableMethodReference(
            ENTRY_CLASS, "initialize", Collections.singletonList("Landroid/app/Application;"), "V");

    private ApplicationDexEditor() { }

    /** Returns null when this DEX does not define the requested Application. */
    public static Result<byte[]> instrument(byte[] bytes, String applicationName) {
        try {
            DexBackedDexFile dex = new DexBackedDexFile(Opcodes.getDefault(), bytes);
            String type = "L" + applicationName.replace('.', '/') + ";";
            List<ClassDef> classes = new ArrayList<>();
            boolean found = false;
            for (ClassDef cls : dex.getClasses()) {
                if (!type.equals(cls.getType())) {
                    classes.add(cls);
                    continue;
                }
                found = true;
                List<Method> methods = new ArrayList<>();
                boolean attached = false;
                for (Method method : cls.getMethods()) {
                    if (!"attachBaseContext".equals(method.getName())
                            || !method.getParameterTypes().equals(Collections.singletonList("Landroid/content/Context;"))
                            || !"V".equals(method.getReturnType())) {
                        methods.add(method);
                        continue;
                    }
                    if (method.getImplementation() == null || AccessFlags.STATIC.isSet(method.getAccessFlags())) {
                        return Result.fail("APPLICATION_ATTACH_UNSUPPORTED", "Host attachBaseContext has no instance implementation");
                    }
                    attached = true;
                    MutableMethodImplementation body = new MutableMethodImplementation(
                            boundedDebugInfo(method.getImplementation()));
                    boolean alreadyInjected = false;
                    for (org.jf.dexlib2.builder.BuilderInstruction instruction : body.getInstructions()) {
                        if (instruction instanceof ReferenceInstruction
                                && INIT.equals(((ReferenceInstruction) instruction).getReference())) {
                            alreadyInjected = true;
                        }
                    }
                    if (!alreadyInjected) {
                        // p0 is the Application, p1 is Context. No new registers are needed.
                        int self = body.getRegisterCount() - 2;
                        for (int i = body.getInstructions().size() - 1; i >= 0; i--) {
                            if (body.getInstructions().get(i).getOpcode() == Opcode.RETURN_VOID) {
                                body.replaceInstruction(i, new BuilderInstruction3rc(Opcode.INVOKE_STATIC_RANGE, self, 1, INIT));
                                body.addInstruction(i + 1, new BuilderInstruction10x(Opcode.RETURN_VOID));
                            }
                        }
                    }
                    methods.add(new ImmutableMethod(method.getDefiningClass(), method.getName(), method.getParameters(),
                            method.getReturnType(), method.getAccessFlags(), method.getAnnotations(),
                            method.getHiddenApiRestrictions(), body));
                }
                if (!attached) {
                    ImmutableMethodReference superAttach = new ImmutableMethodReference(cls.getSuperclass(),
                            "attachBaseContext", Collections.singletonList("Landroid/content/Context;"), "V");
                    methods.add(new ImmutableMethod(type, "attachBaseContext",
                            Collections.singletonList(new ImmutableMethodParameter("Landroid/content/Context;", null, null)),
                            "V", AccessFlags.PROTECTED.getValue(), null, null,
                            new ImmutableMethodImplementation(2, Arrays.asList(
                                    new ImmutableInstruction3rc(Opcode.INVOKE_SUPER_RANGE, 0, 2, superAttach),
                                    new ImmutableInstruction3rc(Opcode.INVOKE_STATIC_RANGE, 0, 1, INIT),
                                    new ImmutableInstruction10x(Opcode.RETURN_VOID)), null, null)));
                }
                classes.add(new ImmutableClassDef(type, cls.getAccessFlags(), cls.getSuperclass(),
                        cls.getInterfaces(), cls.getSourceFile(), cls.getAnnotations(), cls.getFields(), methods));
            }
            if (!found) {
                return Result.ok(null);
            }
            DexPool pool = new DexPool(dex.getOpcodes());
            DexRewriter debugRewriter = new DexRewriter(new RewriterModule() {
                @Override public Rewriter<MethodImplementation> getMethodImplementationRewriter(Rewriters rewriters) {
                    return ApplicationDexEditor::boundedDebugInfo;
                }
            });
            for (ClassDef cls : classes) {
                pool.internClass(debugRewriter.getClassDefRewriter().rewrite(cls));
            }
            MemoryDataStore store = new MemoryDataStore();
            pool.writeTo(store);
            return Result.ok(store.getData());
        } catch (Exception failure) {
            return Result.fail("APPLICATION_DEX_EDIT", "Could not instrument host Application: " + failure);
        }
    }

    private static MethodImplementation boundedDebugInfo(MethodImplementation implementation) {
        // R8 shares long PC-based debug streams between many short methods.
        // DexPool expands each stream per method. Keep all debug events within
        // the method (including end-of-code local events), but stop at the
        // unused tail, whose addresses cannot describe this method's code.
        int size = 0;
        for (Instruction instruction : implementation.getInstructions()) size += instruction.getCodeUnits();
        final int codeSize = size;
        return new MethodImplementation() {
            @Override public int getRegisterCount() { return implementation.getRegisterCount(); }
            @Override public Iterable<? extends Instruction> getInstructions() { return implementation.getInstructions(); }
            @Override public List<? extends org.jf.dexlib2.iface.TryBlock<? extends org.jf.dexlib2.iface.ExceptionHandler>>
                    getTryBlocks() { return implementation.getTryBlocks(); }
            @Override public Iterable<? extends DebugItem> getDebugItems() {
                return () -> new Iterator<DebugItem>() {
                    private final Iterator<? extends DebugItem> source = implementation.getDebugItems().iterator();
                    private DebugItem next;
                    private boolean ended;
                    @Override public boolean hasNext() {
                        if (next != null) return true;
                        if (ended || !source.hasNext()) return false;
                        DebugItem item = source.next();
                        if (item.getCodeAddress() > codeSize) {
                            ended = true;
                            return false;
                        }
                        next = item;
                        return true;
                    }
                    @Override public DebugItem next() {
                        if (!hasNext()) throw new NoSuchElementException();
                        DebugItem item = next;
                        next = null;
                        return item;
                    }
                };
            }
        };
    }
}
