package org.spongepowered.asm.service;

public interface IGlobalPropertyService {
    IPropertyKey resolveKey(String name);

    <T> T getProperty(IPropertyKey key);

    void setProperty(IPropertyKey key, Object value);

    <T> T getProperty(IPropertyKey key, T defaultValue);

    String getPropertyString(IPropertyKey key, String defaultValue);
}
