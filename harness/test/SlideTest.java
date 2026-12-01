import vellum.auto.Slide;

public class SlideTest {
    public static void main(String[] args) {
        long ms = 1_000_000;
        Slide s = new Slide(200);
        MixinTestSupport.eq("closed at rest", 0.0, s.step(false, 5 * ms));
        s.start(1000 * ms);
        double half = s.step(true, 1100 * ms);
        MixinTestSupport.check("eases out", half > 0.8 && half < 0.9);
        MixinTestSupport.eq("stops fully open", 1.0, s.step(true, 5000 * ms));
        s.start(6000 * ms);
        MixinTestSupport.check("turns back from where it is", s.step(false, 6050 * ms) < 1 && s.step(true, 6100 * ms) == 1.0);
        s.start(7000 * ms);
        MixinTestSupport.eq("stops fully closed", 0.0, s.step(false, 9000 * ms));
        System.exit(MixinTestSupport.finish());
    }
}
