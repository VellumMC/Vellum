package org.spongepowered.asm.mixin.injection.selectors;

public interface ITargetSelector {
    enum Configure {
        SELECT_MEMBER(0),
        SELECT_LAMBDA(0),
        SELECT_INSTRUCTION(0),
        MOVE(1),
        ORPHAN(0),
        TRANSFORM(1),
        PERMISSIVE(0),
        CLEAR_LIMITS(0);

        private final int requiredArgs;

        Configure(int requiredArgs) {
            this.requiredArgs = requiredArgs;
        }

        public void checkArgs(String... args) throws IllegalArgumentException {
            if (args.length < requiredArgs) {
                throw new IllegalArgumentException("Configuration " + name() + " requires " + requiredArgs
                        + " argument(s) but " + args.length + " were supplied");
            }
        }
    }

    ITargetSelector next();

    default int getMinRecurseDepth() {
        return 0;
    }

    default int getMaxRecurseDepth() {
        return 0;
    }

    ITargetSelector configure(Configure request, String... args);

    ITargetSelector validate() throws InvalidSelectorException;

    default void validateNext() throws InvalidSelectorException {
        ITargetSelector next = next();
        if (next != null) {
            next.validate();
        }
    }

    ITargetSelector attach(ISelectorContext context) throws InvalidSelectorException;

    int getMinMatchCount();

    int getMaxMatchCount();

    <TNode> MatchResult match(ElementNode<TNode> node);
}
