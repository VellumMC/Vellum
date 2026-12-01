import java.lang.classfile.ClassBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class WrapOperationKind implements InjectionKind {
    static final String SITES = "wrapoperation.sites";

    @Override
    public int phase() {
        return 23;
    }

    @Override
    public boolean handles(String annotationDescriptor) {
        return annotationDescriptor.equals(MixinSpec.WRAP_OPERATION);
    }

    record Synth(String name, OperationSupport.Info info, MixinSpec.TargetMethod target, MixinSpec.Handler handler, String inner,
                 boolean innerIsLink, List<ClassDesc> extras, int extraFrom, int extraTo, List<ClassDesc> captured) {
    }

    @Override
    public CodeTransform transform(WeaveContext ctx, MixinSpec.TargetMethod target, CodeModel code, List<MixinSpec.Handler> handlers) {
        List<CodeElement> els = code.elementList();
        Map<Integer, List<MixinSpec.Handler>> byIndex = new HashMap<>();
        Map<Integer, OperationSupport.Info> infos = new HashMap<>();
        Set<Integer> drop = new HashSet<>();
        Sugar.Session session = Sugar.session(ctx, target, code);
        Map<Integer, List<Sugar.Plan>> plans = new HashMap<>();
        Map<Integer, List<ClassDesc>> extras = new HashMap<>();
        Map<Integer, List<ClassDesc>> captured = new HashMap<>();
        for (MixinSpec.Handler h : handlers) {
            for (MixinSpec.At at : h.ats()) {
                List<Integer> found = CallSites.find(code, h, at);
                if (found.isEmpty()) {
                    ctx.log.println("  wrapoperation " + h.method().methodName().stringValue() + ": no " + at.value() + " site in " + target.name());
                }
                for (int idx : found) {
                    OperationSupport.Info info = OperationSupport.describe(els, idx);
                    if (info.element() instanceof BranchInstruction && !infos.containsKey(info.index())) {
                        info = info.negated(ExpressionMatcher.negatesJump(code, h, at, idx));
                    }
                    List<MixinSpec.Handler> atSite = byIndex.computeIfAbsent(info.index(), k -> new ArrayList<>());
                    if (!atSite.contains(h)) {
                        atSite.add(h);
                        Counting.add(ctx, h);
                    }
                    infos.put(info.index(), info);
                    drop.addAll(info.drop());
                }
            }
        }
        if (byIndex.isEmpty()) {
            return null;
        }
        @SuppressWarnings("unchecked")
        List<Synth> synths = (List<Synth>) ctx.scratch.computeIfAbsent(SITES, k -> new ArrayList<Synth>());
        String prefix = "vellum$operation$" + target.name().replaceAll("[^A-Za-z0-9]", "_") + "$";
        Map<Integer, String> outerOperation = new HashMap<>();
        Map<Integer, Boolean> outerIsLink = new HashMap<>();
        for (Map.Entry<Integer, List<MixinSpec.Handler>> e : byIndex.entrySet()) {
            int idx = e.getKey();
            OperationSupport.Info info = infos.get(idx);
            List<MixinSpec.Handler> hs = e.getValue();
            List<Sugar.Plan> sitePlans = new ArrayList<>();
            List<ClassDesc> siteExtras = new ArrayList<>();
            int[] from = new int[hs.size()];
            int[] to = new int[hs.size()];
            for (int k = 0; k < hs.size(); k++) {
                sitePlans.add(session.plan(hs.get(k), hs.get(k).method(), idx));
                from[k] = siteExtras.size();
                if (k < hs.size() - 1) {
                    siteExtras.addAll(OperationSupport.sugarTypes(hs.get(k)));
                }
                to[k] = siteExtras.size();
            }
            plans.put(idx, sitePlans);
            extras.put(idx, siteExtras);
            // A wrapped redirect: the operation keeps the redirect's sugar to itself, the wrapper sees only the call's arguments.
            List<ClassDesc> kept = List.of();
            if (OperationSupport.viaThis(info, target.owner()) && info.element() instanceof InvokeInstruction call) {
                kept = redirectSugar(ctx, call);
                if (!kept.isEmpty()) {
                    if (hs.size() > 1) {
                        throw ctx.error(hs.get(1), "cannot stack two wrappers on a redirect that uses @Local or @Share");
                    }
                    info = new OperationSupport.Info(info.index(), info.operands().subList(0, info.operands().size() - kept.size()),
                            info.result(), info.element(), info.drop(), info.negate(), info.prefix());
                    infos.put(idx, info);
                }
            }
            captured.put(idx, kept);
            String inner = prefix + synths.size();
            synths.add(new Synth(inner, info, target, null, null, false, List.of(), 0, 0, kept));
            boolean innerIsLink = false;
            for (int k = 0; k < hs.size() - 1; k++) {
                String link = prefix + synths.size();
                synths.add(new Synth(link, info, target, hs.get(k), inner, innerIsLink, siteExtras, from[k], to[k], List.of()));
                inner = link;
                innerIsLink = true;
            }
            outerOperation.put(idx, inner);
            outerIsLink.put(idx, innerIsLink);
        }
        int[] counter = {0};
        return InsnOps.wrap(session, (cb, ce) -> {
            int i = counter[0]++;
            if (drop.contains(i)) {
                return;
            }
            List<MixinSpec.Handler> hs = byIndex.get(i);
            if (hs == null) {
                cb.with(ce);
                return;
            }
            OperationSupport.Info info = infos.get(i);
            MixinSpec.Handler h = hs.get(hs.size() - 1);
            List<Sugar.Plan> sitePlans = plans.get(i);
            List<ClassDesc> kept = captured.get(i);
            int[] keptSlots = InsnOps.spill(cb, kept);
            if (outerIsLink.get(i)) {
                OperationSupport.pushLink(cb, target, outerOperation.get(i), extras.get(i), () -> {
                    for (int k = 0; k < sitePlans.size() - 1; k++) {
                        Sugar.push(cb, sitePlans.get(k));
                    }
                });
            } else {
                if (OperationSupport.viaThis(info, target.owner())) {
                    OperationSupport.pushOperation(cb, target.owner(), outerOperation.get(i), true, kept, () -> InsnOps.reload(cb, kept, keptSlots));
                } else {
                    OperationSupport.pushOperation(cb, target.owner(), outerOperation.get(i), false);
                }
            }
            List<ClassDesc> operands = new ArrayList<>(info.operands());
            operands.add(OperationSupport.OPERATION);
            if (OperationSupport.viaThis(info, target.owner())) {
                InsnOps.invokeHandlerDroppingFirst(cb, h, target, operands, sitePlans.get(sitePlans.size() - 1));
            } else {
                InsnOps.invokeHandler(cb, h, target, operands, sitePlans.get(sitePlans.size() - 1));
            }
            for (int k = 0; k < sitePlans.size() - 1; k++) {
                Sugar.finish(cb, sitePlans.get(k));
            }
            ClassDesc handlerResult = h.method().methodTypeSymbol().returnType();
            if (info.element() instanceof BranchInstruction br) {
                if (!handlerResult.isPrimitive()) {
                    InsnOps.unbox(cb, ConstantDescs.CD_boolean);
                }
                OperationSupport.branchJump(cb, br, info.negate());
                return;
            }
            if (!info.result().equals(ConstantDescs.CD_void) && !info.result().isPrimitive() && !handlerResult.equals(info.result())) {
                cb.checkcast(info.result());
            }
        });
    }

    private static List<ClassDesc> redirectSugar(WeaveContext ctx, InvokeInstruction call) {
        for (MixinSpec.Handler r : ctx.handlers()) {
            if (r.annotation().equals(MixinSpec.REDIRECT) && call.name().equalsString(r.newName())) {
                return OperationSupport.sugarTypes(r);
            }
        }
        return List.of();
    }

    @Override
    @SuppressWarnings("unchecked")
    public void addMembers(WeaveContext ctx, ClassBuilder cb, List<MixinSpec.Handler> handlers) {
        List<Synth> synths = (List<Synth>) ctx.scratch.get(SITES);
        if (synths != null) {
            for (Synth s : synths) {
                if (s.handler() == null) {
                    OperationSupport.defineSiteMethod(cb, s.name(), s.info(), ctx.targetDesc, s.captured());
                } else {
                    OperationSupport.defineLinkMethod(cb, s.name(), s.target(), s.handler(), s.info(), s.inner(), s.innerIsLink(), s.extras(),
                            s.extraFrom(), s.extraTo());
                }
            }
        }
        Counting.verify(ctx, handlers);
    }
}
