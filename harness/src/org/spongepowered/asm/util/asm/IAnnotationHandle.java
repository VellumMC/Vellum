package org.spongepowered.asm.util.asm;

import java.util.List;
import org.objectweb.asm.Type;

public interface IAnnotationHandle {
    boolean exists();

    String getDesc();

    List<IAnnotationHandle> getAnnotationList(String key);

    Type getTypeValue(String key);

    List<Type> getTypeList(String key);

    IAnnotationHandle getAnnotation(String key);

    <T> T getValue(String key, T defaultValue);

    <T> T getValue();

    <T> T getValue(String key);

    boolean getBoolean(String key, boolean defaultValue);

    <T> List<T> getList();

    <T> List<T> getList(String key);
}
