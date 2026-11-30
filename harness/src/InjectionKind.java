import java.lang.classfile.ClassBuilder;
import java.lang.classfile.CodeModel;
import java.lang.classfile.CodeTransform;
import java.util.List;

interface InjectionKind {
    int phase();

    boolean handles(String annotationDescriptor);

    CodeTransform transform(WeaveContext ctx, MixinSpec.TargetMethod target, CodeModel code, List<MixinSpec.Handler> handlers);

    default void addMembers(WeaveContext ctx, ClassBuilder cb, List<MixinSpec.Handler> handlers) {
    }
}
