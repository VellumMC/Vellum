import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class MixinKinds {
    private MixinKinds() {
    }

    static final List<String> NAMES = List.of("InjectKind", "RedirectKind", "ModifyArgKind", "ModifyArgsKind", "ModifyVariableKind",
            "ModifyConstantKind", "ModifyReceiverKind", "WrapOperationKind", "ModifyExpressionValueKind", "ModifyReturnValueKind", "WrapWithConditionKind",
            "WrapMethodKind");

    private static List<InjectionKind> cached;

    static synchronized List<InjectionKind> all() {
        if (cached == null) {
            List<InjectionKind> out = new ArrayList<>();
            for (String n : NAMES) {
                try {
                    out.add((InjectionKind) Class.forName(n).getDeclaredConstructor().newInstance());
                } catch (ClassNotFoundException ignored) {
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException("cannot create " + n, e);
                }
            }
            out.sort(Comparator.comparingInt(InjectionKind::phase));
            cached = out;
        }
        return cached;
    }
}
