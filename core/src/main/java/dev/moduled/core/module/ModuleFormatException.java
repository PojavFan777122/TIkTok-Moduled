package dev.moduled.core.module;

import java.io.IOException;

public final class ModuleFormatException extends IOException {
    public ModuleFormatException(String message) { super(message); }
    public ModuleFormatException(String message, Throwable cause) { super(message, cause); }
}
