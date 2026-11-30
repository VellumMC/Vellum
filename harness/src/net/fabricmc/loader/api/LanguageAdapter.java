package net.fabricmc.loader.api;

import net.fabricmc.loader.vellum.DefaultLanguageAdapter;

public interface LanguageAdapter {
    static LanguageAdapter getDefault() {
        return DefaultLanguageAdapter.INSTANCE;
    }

    <T> T create(ModContainer mod, String value, Class<T> type) throws LanguageAdapterException;
}
