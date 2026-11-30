public class RealMatchShimTest {
    static final String TARGET = """
            public class ShimTarget {
                public static StringBuilder log = new StringBuilder();

                public void run() {
                    log.append("a");
                    BootLoop.SDL_GL_UnloadLibrary();
                    log.append("c");
                }
            }
            """;

    static final String MIXIN = """
            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;
            import org.spongepowered.asm.mixin.injection.Inject;
            import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

            @Mixin(ShimTarget.class)
            public class ShimMixin {
                @Inject(method = "run", at = @At(value = "INVOKE", target = "Lorg/lwjgl/sdl/SDLVideo;SDL_GL_UnloadLibrary()V"))
                private void before(CallbackInfo ci) {
                    ShimTarget.log.append("b");
                }
            }
            """;

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("inject matches a loader shim call by its original owner", () -> {
            var w = MixinTestSupport.weave(MixinTestSupport.sources("ShimTarget", TARGET, "ShimMixin", MIXIN), "ShimTarget", "ShimMixin");
            w.call(w.newInstance(), "run");
            MixinTestSupport.eq("order", "abc", w.get(null, "log").toString());
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
