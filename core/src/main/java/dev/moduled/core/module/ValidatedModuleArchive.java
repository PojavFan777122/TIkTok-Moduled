package dev.moduled.core.module;

import java.util.Arrays;

/** Validated contents; callers must still store and execute them only in private storage. */
public final class ValidatedModuleArchive {
    private final ModuleManifest manifest;
    private final byte[] manifestBytes;
    private final byte[] dexBytes;

    ValidatedModuleArchive(ModuleManifest manifest, byte[] manifestBytes, byte[] dexBytes) {
        this.manifest = manifest;
        this.manifestBytes = manifestBytes.clone();
        this.dexBytes = dexBytes.clone();
    }

    public ModuleManifest getManifest() { return manifest; }
    public byte[] getManifestBytes() { return manifestBytes.clone(); }
    public byte[] getDexBytes() { return dexBytes.clone(); }
}
