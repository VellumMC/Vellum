import java.util.List;

final class Counting {
    private Counting() {
    }

    static void add(WeaveContext ctx, MixinSpec.Handler h) {
        InjectKind.tally(ctx).add(h);
    }

    static int count(WeaveContext ctx, MixinSpec.Handler h) {
        return InjectKind.tally(ctx).count(h);
    }

    static void verify(WeaveContext ctx, List<MixinSpec.Handler> handlers) {
        InjectKind.verify(ctx, handlers);
    }
}
