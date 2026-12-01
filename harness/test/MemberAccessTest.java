import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;

public class MemberAccessTest {
    static byte[] hidden() {
        return ClassFile.of().build(ClassDesc.of("demo.Hidden"), cb -> cb.withFlags(ClassFile.ACC_FINAL)
                .withMethodBody("run", MethodTypeDesc.of(ConstantDescs.CD_void), ClassFile.ACC_PRIVATE, c -> c.return_()));
    }

    static int classFlags(String directive) {
        AccessWidener aw = new AccessWidener();
        aw.parse("classTweaker\tv1\tofficial\n" + directive + "\n");
        return ClassFile.of().parse(aw.apply(hidden(), "demo/Hidden")).flags().flagsMask();
    }

    public static void main(String[] args) {
        int open = classFlags("accessible method demo/Hidden run ()V");
        MixinTestSupport.check("an accessible member opens its class", (open & ClassFile.ACC_PUBLIC) != 0);
        MixinTestSupport.check("and leaves it final", (open & ClassFile.ACC_FINAL) != 0);
        int extend = classFlags("transitive-extendable method demo/Hidden run ()V");
        MixinTestSupport.check("an extendable member lets its class be extended",
                (extend & ClassFile.ACC_PUBLIC) != 0 && (extend & ClassFile.ACC_FINAL) == 0);
        MixinTestSupport.eq("a mutable field leaves the class alone", ClassFile.ACC_FINAL,
                classFlags("mutable field demo/Hidden value I"));
        System.exit(MixinTestSupport.finish());
    }
}
