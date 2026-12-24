package com.usn.labhub.user.fabrication;

public final class FabricationStateMachine {
    public static final String BOM_DRAFT = "DRAFT";
    public static final String BOM_PUBLISHED = "PUBLISHED";

    public static final String ORDER_DRAFT = "DRAFT";
    public static final String ORDER_ORDERED = "ORDERED";
    public static final String ORDER_COMPLETED = "COMPLETED";
    public static final String ORDER_CANCELLED = "CANCELLED";

    public static final String RULE_RANGE = "RANGE";
    public static final String RULE_LIST = "LIST";

    public static final String BATCH_RECORDED = "RECORDED";

    private FabricationStateMachine() {
    }

    public static void requireBomTransition(String from, String to) {
        if (!BOM_DRAFT.equals(from) || !BOM_PUBLISHED.equals(to)) {
            throw new IllegalArgumentException("illegal BOM transition: " + from + " -> " + to);
        }
    }

    public static void requireOrderTransition(String from, String to) {
        boolean allowed = ORDER_DRAFT.equals(from) && ORDER_ORDERED.equals(to)
                || ORDER_DRAFT.equals(from) && ORDER_CANCELLED.equals(to);
        if (!allowed) {
            throw new IllegalArgumentException("illegal fabrication order transition: "
                    + from + " -> " + to);
        }
    }
}
