package org.spongepowered.asm.service;

import java.io.InputStream;
import org.spongepowered.asm.logging.ILogger;

public interface IMixinService {
    String getName();

    IClassBytecodeProvider getBytecodeProvider();

    boolean isValid();

    String getSideName();

    InputStream getResourceAsStream(String name);

    ILogger getLogger(String name);
}
