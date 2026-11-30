package vellum.link;

import java.lang.invoke.CallSite;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

public final class Linker {
    private Linker() {
    }

    public static CallSite bootstrap(MethodHandles.Lookup caller, String name, MethodType type, String key) throws Throwable {
        return LinkContext.of(caller.lookupClass().getClassLoader()).bind(caller, name, type, key);
    }
}
